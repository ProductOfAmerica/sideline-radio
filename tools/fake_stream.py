"""A local stand-in for an Icecast radio stream, for testing reconnects.

Serves silent MP3 at real-time speed on /live.mp3 and misbehaves on request:

    python tools/fake_stream.py            # listens on 0.0.0.0:8099
    curl "http://localhost:8099/ctl?mode=404"

Modes (each also applies to connections already open):
    ok      stream normally
    close   end the stream cleanly, as a station going off air does
    reset   cut the connection abruptly, as a network drop does
    stall   keep the connection open but send nothing
    burst   let every connection play a moment, then cut it (add &seconds=5 to change the 0.5 s default)
    <code>  answer new requests with that HTTP status (400 to 599), for example 404 or 503

"close" and "reset" hit the current listeners once and leave the mode as it is.
Any other value is refused with 400.
Every request is logged with a timestamp, which is how retry pacing is measured.
The emulator reaches this as http://10.0.2.2:8099, a phone through `adb reverse tcp:8099 tcp:8099`.
"""

import dataclasses
import enum
import http.server
import socket
import struct
import sys
import threading
import time
import typing
import urllib.parse

# One silent MPEG-1 Layer III frame: 128 kbit/s, 44.1 kHz, stereo. 417 bytes, 26.12 ms.
FRAME = bytes.fromhex("fffb9064") + bytes(413)
FRAME_SECONDS = 1152 / 44100



@dataclasses.dataclass(frozen=True)
class Streaming:
    """Send audio."""


@dataclasses.dataclass(frozen=True)
class Stalled:
    """Hold connections open and send nothing."""


@dataclasses.dataclass(frozen=True)
class Failing:
    """Answer new requests with an HTTP error and end the streams that are open."""

    status: int


@dataclasses.dataclass(frozen=True)
class Bursting:
    """Give every connection this much audio, then cut it abruptly."""

    seconds: float


Mode = Streaming | Stalled | Failing | Bursting


class Cut(enum.Enum):
    """A one-off blow to the listeners connected right now. The mode stays as it is."""

    CLOSE = "close"
    RESET = "reset"


def parse_command(text: str, seconds: float = 0.5) -> Mode | Cut:
    """The one place a /ctl value becomes a mode or a cut. Anything else is rejected."""
    if text == "ok":
        return Streaming()
    if text == "stall":
        return Stalled()
    if text == "burst":
        return Bursting(seconds)
    if text in ("close", "reset"):
        return Cut(text)
    if text.isdigit() and 400 <= int(text) <= 599:
        return Failing(int(text))
    raise ValueError(f"unknown mode {text!r}: use ok, stall, burst, close, reset or an HTTP status from 400 to 599")


mode: Mode = Streaming()
generation = 0  # bumped by each cut so open streams notice
lock = threading.Lock()


def log(text):
    print(time.strftime("%H:%M:%S"), text, flush=True)


class Handler(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.0"

    def log_message(self, *args):
        pass

    def do_GET(self):
        global mode, generation
        url = urllib.parse.urlparse(self.path)
        if url.path == "/ctl":
            query = urllib.parse.parse_qs(url.query)
            text = query.get("mode", [""])[0]
            try:
                command = parse_command(text, float(query.get("seconds", ["0.5"])[0]))
            except ValueError as error:
                log(f"ctl rejected: {error}")
                self.send_error(400, str(error))
                return
            with lock:
                match command:
                    case Cut():
                        generation += 1
                        self.server.cut = command
                    case Streaming() | Stalled() | Failing() | Bursting():
                        mode = command
                    case _:
                        typing.assert_never(command)
            log(f"ctl mode={text}")
            self.send_response(200)
            self.end_headers()
            self.wfile.write(f"{text}\n".encode())
            return

        current = mode
        if isinstance(current, Failing):
            log(f"GET {url.path} -> {current.status}")
            self.send_error(current.status)
            return

        log(f"GET {url.path} -> 200 streaming")
        self.send_response(200)
        self.send_header("Content-Type", "audio/mpeg")
        self.send_header("icy-name", "Fake stream")
        self.end_headers()
        mine = generation
        started = time.monotonic()
        sent = 0
        try:
            while True:
                if generation != mine:
                    cut = self.server.cut
                    match cut:
                        case Cut.RESET:
                            # Linger 0 makes close() send a reset instead of a clean end of stream.
                            self.connection.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, struct.pack("ii", 1, 0))
                            self.server.aborting.add(self.connection)
                        case Cut.CLOSE:
                            pass
                        case _:
                            typing.assert_never(cut)
                    log(f"stream ended by {cut.value} after {sent * FRAME_SECONDS:.0f}s of audio")
                    return
                current = mode
                match current:
                    case Failing():
                        log(f"stream ended by mode {current.status} after {sent * FRAME_SECONDS:.0f}s of audio")
                        return
                    case Stalled():
                        time.sleep(0.2)
                    case Bursting() if sent * FRAME_SECONDS >= current.seconds:
                        self.connection.setsockopt(socket.SOL_SOCKET, socket.SO_LINGER, struct.pack("ii", 1, 0))
                        self.server.aborting.add(self.connection)
                        log(f"burst over after {sent * FRAME_SECONDS:.1f}s of audio")
                        return
                    case Streaming() | Bursting():
                        self.wfile.write(FRAME)
                        sent += 1
                        # Two seconds of head start, then real time, like a station's burst on connect.
                        ahead = sent * FRAME_SECONDS - (time.monotonic() - started) - 2
                        if ahead > 0:
                            time.sleep(ahead)
                    case _:
                        typing.assert_never(current)
        except OSError:
            log(f"listener went away after {sent * FRAME_SECONDS:.0f}s of audio")


class Server(http.server.ThreadingHTTPServer):
    daemon_threads = True
    cut = Cut.CLOSE
    aborting = set()

    def shutdown_request(self, request):
        if request in self.aborting:
            # Skip the polite half-close, which would turn the reset into a clean end.
            self.aborting.discard(request)
            self.close_request(request)
        else:
            super().shutdown_request(request)


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8099
    log(f"fake stream on port {port}")
    Server(("0.0.0.0", port), Handler).serve_forever()
