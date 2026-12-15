"""Records one topic of ESPN's Fastcast live score socket, and Varsity Network's Live list of the same moment.

    python tools/fastcast_capture.py                       # picker-basketball-mens-college-basketball-50
    python tools/fastcast_capture.py --topic picker-basketball-womens-college-basketball-50
    python tools/fastcast_capture.py --out research/fastcast/tonight
    python tools/fastcast_capture.py --at-least 600     # past the first I frame, to span a tip-off

What it does, as the owner's trial client (test.js, not in the repository) and the app do it: asks
/public/websockethost for a host and token, opens wss://{ip}:{securePort}/FastcastService/pubsub/
profiles/12000, sends {"op":"C"}, subscribes to the topic with the sid it is given, fetches the
checkpoint the topic's first H frame points to, and keeps every text message that arrives until an
I frame does (the first after --at-least seconds, or Ctrl+C), then fetches the checkpoint kept at that
I frame's mid. Pings are answered
with pongs and logged, not kept. Then it asks the content API for today's Live list, the request the
app makes for Live (ContentApi.liveAndUpcoming).

Writes into the output directory (default research/fastcast/<UTC date and time>):
    host.json            the host reply, with its token replaced by "TOKEN" so no session is saved
    checkpoint.json      the body at the H frame's URL
    frames.jsonl         one line per text message: {"at": arrival in UTC, "text": the message as sent}
    checkpoint-end.json  the checkpoint at the I frame's mid, which ends the capture
    live.json            the Live list
Every line printed while recording also goes to events.log.

The standard library has no WebSocket client, so the opening handshake and the framing
(RFC 6455) are done here. Header names go out capitalised as written below. Standard library only.
"""

import argparse
import base64
import datetime
import gzip
import hashlib
import http.client
import json
import os
import pathlib
import socket
import ssl
import struct
import sys
import time
import urllib.parse
import zlib

HOST_URL = "https://fastcast.semfs.engsvc.go.com/public/websockethost"
SOCKET_PATH = "/FastcastService/pubsub/profiles/12000"
CONTENT_API = "https://orange-content-api-staging.sidearmsports.com"
DEFAULT_TOPIC = "picker-basketball-mens-college-basketball-50"

# As the trial sends them.
HEADERS = {
    "Origin": "https://www.espn.com",
    "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36",
}

# RFC 6455, section 1.3.
ACCEPT_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
TEXT, BINARY, CLOSE, PING, PONG, CONTINUATION = 0x1, 0x2, 0x8, 0x9, 0xA, 0x0
READ_TIMEOUT = 60  # seconds with nothing at all, pings included, before the capture gives up


class Log:
    """Prints a line with the time and keeps it for events.log."""

    def __init__(self):
        self.lines = []

    def __call__(self, text: str):
        line = f"{time.strftime('%H:%M:%S')} {text}"
        self.lines.append(line)
        print(line, flush=True)


def utc_now() -> str:
    return datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="milliseconds").replace("+00:00", "Z")


def get(url: str, headers: dict[str, str]) -> bytes:
    """One GET read to the end and unzipped. A status other than 200 raises."""
    parts = urllib.parse.urlsplit(url)
    kind = http.client.HTTPSConnection if parts.scheme == "https" else http.client.HTTPConnection
    connection = kind(parts.netloc, timeout=30)
    path = parts.path + (f"?{parts.query}" if parts.query else "")
    try:
        connection.request("GET", path, headers={**headers, "Accept-Encoding": "gzip"})
        response = connection.getresponse()
        body = response.read()
    finally:
        connection.close()
    if response.status != 200:
        raise OSError(f"GET {parts.netloc}{parts.path} returned {response.status}")
    return gzip.decompress(body) if response.headers.get("Content-Encoding") == "gzip" else body


def live_list_url(now: datetime.datetime) -> str:
    """ContentApi.liveAndUpcoming's request: from 12 hours ago, on the hour, to the end of the local day."""
    after = (now - datetime.timedelta(hours=12)).replace(minute=0, second=0, microsecond=0)
    local = now.astimezone()
    end_of_day = (local + datetime.timedelta(days=1)).replace(hour=0, minute=0, second=0, microsecond=0)
    query = urllib.parse.urlencode({
        "includeParentContent": "1",
        "type": "av",
        "streamType": "audio",
        "order": "publishDate",
        "orderDirection": "ASC",
        "isLive": "true",
        "dateAfter": instant(after),
        "dateBefore": instant(end_of_day),
        "take": "200",
        "contexts": "",
    })
    return f"{CONTENT_API}/content?{query}"


def instant(moment: datetime.datetime) -> str:
    """As java.time.Instant.toString writes a whole second: 2026-12-12T04:00:00Z."""
    return moment.astimezone(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


class WebSocket:
    """A client end of one WebSocket over TLS: the opening handshake, masked sends, and whole messages read."""

    def __init__(self, host: str, port: int, path: str, headers: dict[str, str]):
        raw = socket.create_connection((host, port), timeout=READ_TIMEOUT)
        self.sock = ssl.create_default_context().wrap_socket(raw, server_hostname=host)
        self.buffer = b""
        key = base64.b64encode(os.urandom(16)).decode()
        request = [
            f"GET {path} HTTP/1.1",
            f"Host: {host}:{port}",
            "Upgrade: websocket",
            "Connection: Upgrade",
            f"Sec-WebSocket-Key: {key}",
            "Sec-WebSocket-Version: 13",
            *(f"{name}: {value}" for name, value in headers.items()),
        ]
        self.sock.sendall(("\r\n".join(request) + "\r\n\r\n").encode())
        head = self.read_until(b"\r\n\r\n").decode("latin-1")
        status, *lines = head.split("\r\n")
        fields = {name.strip().lower(): value.strip() for name, _, value in (line.partition(":") for line in lines if line)}
        if status.split(" ")[1:2] != ["101"]:
            raise OSError(f"handshake refused: {status}")
        expected = base64.b64encode(hashlib.sha1((key + ACCEPT_GUID).encode()).digest()).decode()
        if fields.get("sec-websocket-accept") != expected:
            raise OSError(f"handshake answered with the wrong Sec-WebSocket-Accept:\n{head}")

    def read_exactly(self, count: int) -> bytes:
        while len(self.buffer) < count:
            chunk = self.sock.recv(65536)
            if not chunk:
                raise OSError("the server closed the connection")
            self.buffer += chunk
        taken, self.buffer = self.buffer[:count], self.buffer[count:]
        return taken

    def read_until(self, marker: bytes) -> bytes:
        while marker not in self.buffer:
            chunk = self.sock.recv(65536)
            if not chunk:
                raise OSError("the server closed the connection during the handshake")
            self.buffer += chunk
        head, _, self.buffer = self.buffer.partition(marker)
        return head

    def read_frame(self) -> tuple[bool, int, bytes]:
        first, second = self.read_exactly(2)
        length = second & 0x7F
        if length == 126:
            length = struct.unpack("!H", self.read_exactly(2))[0]
        elif length == 127:
            length = struct.unpack("!Q", self.read_exactly(8))[0]
        mask = self.read_exactly(4) if second & 0x80 else None
        payload = self.read_exactly(length)
        if mask is not None:
            payload = bytes(byte ^ mask[index % 4] for index, byte in enumerate(payload))
        return bool(first & 0x80), first & 0x0F, payload

    def send(self, opcode: int, payload: bytes):
        mask = os.urandom(4)
        if len(payload) < 126:
            header = struct.pack("!BB", 0x80 | opcode, 0x80 | len(payload))
        elif len(payload) < 65536:
            header = struct.pack("!BBH", 0x80 | opcode, 0x80 | 126, len(payload))
        else:
            header = struct.pack("!BBQ", 0x80 | opcode, 0x80 | 127, len(payload))
        self.sock.sendall(header + mask + bytes(byte ^ mask[index % 4] for index, byte in enumerate(payload)))

    def send_text(self, text: str):
        self.send(TEXT, text.encode())

    def receive(self, log: Log) -> str | None:
        """The next whole text message, answering pings on the way. None when the server closes."""
        parts = []
        while True:
            fin, opcode, payload = self.read_frame()
            if opcode == PING:
                log(f"ping ({len(payload)} bytes), answered")
                self.send(PONG, payload)
            elif opcode == PONG:
                log("pong")
            elif opcode == CLOSE:
                code = struct.unpack("!H", payload[:2])[0] if len(payload) >= 2 else None
                log(f"close from the server: code {code}, reason {payload[2:].decode(errors='replace')!r}")
                return None
            elif opcode in (TEXT, BINARY, CONTINUATION):
                parts.append(payload)
                if fin:
                    return b"".join(parts).decode()
            else:
                raise OSError(f"unknown opcode {opcode}")

    def close(self):
        try:
            self.send(CLOSE, struct.pack("!H", 1000))
        except OSError:
            pass
        self.sock.close()


def summary(message: dict) -> str:
    """One line for a frame: its op, topic, mid, and what its payload holds."""
    parts = [f"op={message.get('op')}"]
    for key in ("tc", "mid", "sid", "rc"):
        if key in message:
            parts.append(f"{key}={message[key]}")
    pl = message.get("pl")
    if isinstance(pl, str) and pl.startswith("{"):
        try:
            inner = json.loads(pl)
            parts.append(f"~c={inner.get('~c')} ts={inner.get('ts')} inner={len(str(inner.get('pl')))} chars")
        except ValueError:
            parts.append(f"pl={len(pl)} chars")
    elif isinstance(pl, str):
        parts.append(f"pl={pl[:120]}")
    return " ".join(parts)


def capture(topic: str, out: pathlib.Path, at_least: float):
    out.mkdir(parents=True, exist_ok=True)
    log = Log()
    started = datetime.datetime.now(datetime.timezone.utc)
    ends_after = time.monotonic() + at_least

    host = json.loads(get(HOST_URL, HEADERS))
    log(f"host {host.get('ip')} securePort {host.get('securePort')}, reply fields {sorted(host)}")
    (out / "host.json").write_text(json.dumps({**host, "token": "TOKEN"}, indent=1) + "\n")

    path = f"{SOCKET_PATH}?TrafficManager-Token={urllib.parse.quote(host['token'], safe='')}"
    socket_ = WebSocket(host["ip"], int(host["securePort"]), path, HEADERS)
    log("handshake done")
    frames = []
    ended = "interrupted"
    try:
        socket_.send_text(json.dumps({"op": "C"}, separators=(",", ":")))
        checkpoint_url = None
        first_mid = None
        while True:
            text = socket_.receive(log)
            if text is None:
                ended = "closed by the server"
                break
            frames.append({"at": utc_now(), "text": text})
            message = json.loads(text)
            log(summary(message))
            op = message.get("op")
            if op == "C" and "sid" in message:
                socket_.send_text(json.dumps({"op": "S", "sid": message["sid"], "tc": topic}, separators=(",", ":")))
                log(f"subscribed to {topic}")
            elif op == "H" and checkpoint_url is None and isinstance(message.get("pl"), str) and message["pl"].startswith("http"):
                checkpoint_url = message["pl"]
                first_mid = message["mid"]
                body = get(checkpoint_url, HEADERS)
                (out / "checkpoint.json").write_bytes(body)
                log(f"checkpoint {len(body)} bytes from {checkpoint_url}")
            elif op == "I" and checkpoint_url is not None and time.monotonic() >= ends_after:
                # The server keeps a checkpoint at each I frame's mid: the first checkpoint with every
                # frame between applied to it should equal this one.
                end_url = checkpoint_url.replace(f"/message/{first_mid}/", f"/message/{message['mid']}/")
                body = get(end_url, HEADERS)
                (out / "checkpoint-end.json").write_bytes(body)
                log(f"end checkpoint {len(body)} bytes from {end_url}")
                ended = "I frame"
                break
    except KeyboardInterrupt:
        log("stopped")
    finally:
        socket_.close()
        with (out / "frames.jsonl").open("w", encoding="utf-8") as file:
            for frame in frames:
                file.write(json.dumps(frame, separators=(",", ":")) + "\n")
        log(f"{len(frames)} messages kept, ended by {ended}")

        live_url = live_list_url(started)
        live = get(live_url, {"Accept": "application/json"})
        (out / "live.json").write_bytes(live)
        log(f"Live list {len(live)} bytes from {live_url}")
        (out / "events.log").write_text("\n".join(log.lines) + "\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Record one Fastcast topic and the Live list of the same moment.")
    parser.add_argument("--topic", default=DEFAULT_TOPIC, help=f"the topic to subscribe to (default {DEFAULT_TOPIC})")
    parser.add_argument("--out", type=pathlib.Path, help="output directory (default research/fastcast/<UTC date and time>)")
    parser.add_argument("--at-least", type=float, default=0, metavar="SECONDS", help="end at the first I frame after this long (default 0), to span a tip-off")
    arguments = parser.parse_args()
    folder = arguments.out or pathlib.Path("research", "fastcast", time.strftime("%Y%m%d-%H%M%SZ", time.gmtime()))
    try:
        capture(arguments.topic, folder, arguments.at_least)
    except (OSError, http.client.HTTPException, ValueError, zlib.error) as error:
        sys.exit(f"capture failed: {type(error).__name__}: {error}")
