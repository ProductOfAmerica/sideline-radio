"""Record one stream the way a single listener would and measure how loud its marked stretches are.

    python tools/ad_watch.py URL [--minutes 20] [--out DIR]

Icecast or other progressive stream: one connection with Icy-MetaData: 1. The audio, with the ICY
metadata taken out, goes to a file. Every metadata block whose text differs from the last one is
logged with the wall-clock time and its offset into the audio. A dropped connection is retried at
most three times, at least five seconds apart.

HLS: follows the audio-only rendition (else the lowest one) like a player: starts three segments
from the live edge, reloads the media playlist no sooner than its target duration after the last
reload began, and downloads each new segment once. Logs every tag that could mark an ad (cue tags,
EXT-X-DATERANGE, SCTE-35 tags, discontinuities, program date time jumps, anything it does not
recognise), including those still in the playlist from before the recording started, and the timed
metadata inside segments (ID3 in packed audio and MPEG-TS, SCTE-35 sections in MPEG-TS, emsg boxes
in fMP4). A failed playlist reload starts again from URL, at most three times, five seconds apart.
A playlist that stops bringing new segments is logged as a stall and reloaded as before.

Stops after --minutes (default 20, at most 45), when the stream ends, or on Ctrl+C, then measures
the recording with ffmpeg's ebur128 filter. Writes into the output directory
(default ad_watch-<date>-<time>):
    events.log     every line printed while recording
    audio.<ext>    the recording
    loudness.csv   momentary and short-term loudness every 100 ms, with the markers as rows
    summary.txt    integrated loudness of the whole; loudness and length of each marked break
                   (cue-out to cue-in, date range start to end) and of each stretch between markers
Needs Python 3.11 and ffmpeg on PATH. tools/ad_stub.py serves local test streams.
"""

import argparse
import csv
import dataclasses
import datetime
import gzip
import http.client
import math
import pathlib
import re
import shutil
import subprocess
import sys
import time
import urllib.parse
import urllib.request
import zlib

MAX_MINUTES = 45
RECONNECTS = 3
RECONNECT_GAP = 5.0
READ_TIMEOUT = 15
LIVE_EDGE_SEGMENTS = 3  # a player starts this many segments back from the end of a live playlist
STALL_LOADS = 4  # loads in a row, each at least a target duration apart, without a new segment: a stall
USER_AGENT = "ad_watch/1.0"
CHUNK = 16384
BLOCK = 0.1  # ebur128 metadata frames are 100 ms

# What a failed connection or request raises (urllib's HTTPError and URLError are OSErrors).
NETWORK_ERRORS = (OSError, http.client.HTTPException)
ICY = {"Icy-MetaData": "1"}


class Unsupported(Exception):
    """The stream uses something ad_watch cannot read."""


class BadPlaylist(Exception):
    """A playlist body that cannot be read; treated like a failed request."""


class MeasureFailed(Exception):
    """ffmpeg could not measure the recording."""


class CouldNotOpen(Exception):
    """The stream's first request failed."""


# Audio frames (MPEG audio and ADTS): offsets of ICY blocks, and walking packed HLS audio.

MPEG_RATES = {3: (44100, 48000, 32000), 2: (22050, 24000, 16000), 0: (11025, 12000, 8000)}
MPEG_KBPS = {
    (True, 1): (32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448),
    (True, 2): (32, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384),
    (True, 3): (32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320),
    (False, 1): (32, 48, 56, 64, 80, 96, 112, 128, 144, 160, 176, 192, 224, 256),
    (False, 2): (8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160),
    (False, 3): (8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160),
}
ADTS_RATES = (96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)


@dataclasses.dataclass(frozen=True)
class Frame:
    length: int
    seconds: float
    format: str


def audio_frame(data, i):
    """The MPEG audio or ADTS frame whose header starts at data[i], or None. Needs 7 bytes."""
    b0, b1, b2, b3 = data[i], data[i + 1], data[i + 2], data[i + 3]
    if b0 != 0xFF or b1 & 0xE0 != 0xE0:
        return None
    if b1 & 0x06 == 0:  # layer bits 00: ADTS, whose sync word is 12 bits
        rate_index = (b2 >> 2) & 0x0F
        length = ((b3 & 0x03) << 11) | (data[i + 4] << 3) | (data[i + 5] >> 5)
        if b1 & 0xF0 != 0xF0 or rate_index >= len(ADTS_RATES) or length < 7:
            return None
        rate = ADTS_RATES[rate_index]
        channels = ((b2 & 0x01) << 2) | (b3 >> 6)
        blocks = (data[i + 6] & 0x03) + 1
        return Frame(length, blocks * 1024 / rate, f"ADTS AAC object type {(b2 >> 6) + 1}, {rate} Hz, {channels} ch")
    version = (b1 >> 3) & 0x03
    layer = 4 - ((b1 >> 1) & 0x03)
    bitrate_index, rate_index, padding = b2 >> 4, (b2 >> 2) & 0x03, (b2 >> 1) & 0x01
    if version == 1 or bitrate_index in (0, 15) or rate_index == 3:
        return None
    mpeg1 = version == 3
    kbps = MPEG_KBPS[(mpeg1, layer)][bitrate_index - 1]
    rate = MPEG_RATES[version][rate_index]
    # No bit rate in the name: it changes every frame in VBR streams and is not a change of source.
    name = f"MPEG audio layer {layer}, {rate} Hz, {1 if b3 >> 6 == 3 else 2} ch"
    if layer == 1:
        return Frame((12 * kbps * 1000 // rate + padding) * 4, 384 / rate, name)
    samples = 1152 if layer == 2 or mpeg1 else 576
    return Frame(samples // 8 * kbps * 1000 // rate + padding, samples / rate, name)


class AudioClock:
    """Seconds of MPEG audio or ADTS fed so far, counted frame by frame across chunk boundaries."""

    def __init__(self):
        self.seconds = 0.0
        self.format = None
        self.changes = []  # (seconds, format) at each change of format not yet taken by the caller
        self.pending = b""
        self.synced = False

    @property
    def offset(self):
        """Seconds so far, or None while no frame has been recognised."""
        return self.seconds if self.format is not None else None

    def resync(self):
        """A new connection starts: the partial frame left over from the old one is lost."""
        self.pending = b""
        self.synced = False

    def feed(self, data):
        buf = self.pending + data
        i = 0
        while len(buf) - i >= 7:
            frame = audio_frame(buf, i)
            if frame is not None and not self.synced:
                # Out of sync, a header only counts when another one follows it.
                after = i + frame.length
                if len(buf) - after < 7:
                    break
                if audio_frame(buf, after) is None:
                    frame = None
            if frame is None:
                self.synced = False
                found = buf.find(b"\xff", i + 1)
                i = found if found >= 0 else len(buf)
                continue
            if len(buf) - i < frame.length:
                break
            self.synced = True
            if frame.format != self.format:
                self.changes.append((self.seconds, frame.format))
                self.format = frame.format
            self.seconds += frame.seconds
            i += frame.length
        self.pending = buf[i:]


# ID3, MPEG-TS and fMP4: the timed metadata inside an HLS segment.

APPLE_TIMESTAMP = "PRIV com.apple.streaming.transportStreamTimestamp"  # every packed-audio segment has it
ID3_TEXT_CODECS = {0: "latin-1", 1: "utf-16", 2: "utf-16-be", 3: "utf-8"}
SPLICE_COMMANDS = {0x04: "splice_schedule", 0x05: "splice_insert", 0x06: "time_signal",
                   0x07: "bandwidth_reservation", 0xFF: "private_command"}


def syncsafe(data):
    return (data[0] << 21) | (data[1] << 14) | (data[2] << 7) | data[3]


def id3_size(data, i):
    """Length of the ID3v2 tag starting at data[i], header and footer included."""
    return 10 + syncsafe(data[i + 6:i + 10]) + (10 if data[i + 5] & 0x10 else 0)


def id3_frames(tag):
    """One readable line per frame of an ID3v2.3 or v2.4 tag."""
    version, flags = tag[3], tag[5]
    if version not in (3, 4):
        return [f"ID3v2.{version} tag, frames not read"]
    end = min(len(tag), 10 + syncsafe(tag[6:10]))
    i = 10
    if flags & 0x40:
        i += syncsafe(tag[10:14]) if version == 4 else 4 + int.from_bytes(tag[10:14], "big")
    lines = []
    while i + 10 <= end and tag[i] != 0:
        frame_id = tag[i:i + 4].decode("latin-1")
        size = syncsafe(tag[i + 4:i + 8]) if version == 4 else int.from_bytes(tag[i + 4:i + 8], "big")
        body = tag[i + 10:i + 10 + size]
        if frame_id == "PRIV":
            owner, _, rest = body.partition(b"\0")
            lines.append(f"PRIV {owner.decode('latin-1')} ({len(rest)} bytes)")
        elif frame_id[0] == "T" and body:
            text = body[1:].decode(ID3_TEXT_CODECS.get(body[0], "latin-1"), "replace")
            lines.append(f"{frame_id} {'='.join(part for part in text.split(chr(0)) if part)}")
        else:
            lines.append(f"{frame_id} ({size} bytes)")
        i += 10 + size
    return lines


def id3_in(data):
    """Frames of every ID3 tag found in data, without the packed-audio timestamp."""
    lines = []
    k = data.find(b"ID3")
    while k >= 0 and len(data) - k >= 10:
        size = id3_size(data, k)
        lines += [line for line in id3_frames(data[k:k + size]) if not line.startswith(APPLE_TIMESTAMP)]
        k = data.find(b"ID3", k + size)
    return lines


@dataclasses.dataclass(frozen=True)
class Inspection:
    container: str
    audio: bytes  # what goes into the recording
    format: str
    metadata: tuple  # timed metadata found, one readable line each
    blind: str | None  # why timed metadata cannot be told for this segment, if it cannot
    seconds: float | None = None  # audio duration counted from the frames, when they could be walked


def inspect_packed(data):
    audio, metadata, formats = bytearray(), [], []
    seconds = 0.0
    i = 0
    while len(data) - i >= 10:
        if data[i:i + 3] == b"ID3":
            size = id3_size(data, i)
            metadata += id3_in(data[i:i + size])
            i += size
            continue
        frame = audio_frame(data, i)
        if frame is None:
            audio += data[i:]
            return Inspection("packed audio", bytes(audio), ", ".join(formats), tuple(metadata),
                              f"frame walk lost sync at byte {i} of {len(data)}, ID3 tags after it would be missed")
        if frame.format not in formats:
            formats.append(frame.format)
        audio += data[i:i + frame.length]
        seconds += frame.seconds
        i += frame.length
    audio += data[i:]
    return Inspection("packed audio", bytes(audio), ", ".join(formats), tuple(metadata), None, seconds)


def psi_section(payload):
    """A PSI section without its pointer field, and the index where its CRC starts."""
    section = payload[1 + payload[0]:]
    return section, 3 + (((section[1] & 0x0F) << 8) | section[2]) - 4


TS_STREAMS = {0x03: "MPEG audio", 0x04: "MPEG audio", 0x0F: "AAC", 0x1B: "H.264", 0x24: "HEVC", 0x86: "SCTE-35"}
TS_AUDIO = ("MPEG audio", "AAC")  # both carry frames that audio_frame reads


def inspect_ts(data):
    pmt_pids, streams, pes, metadata = set(), {}, {}, []
    audio, audio_pid = AudioClock(), None
    blind = None
    for at in range(0, len(data) - 187, 188):
        packet = data[at:at + 188]
        if packet[0] != 0x47:
            blind = f"lost TS sync at byte {at} of {len(data)}"
            break
        start = bool(packet[1] & 0x40)
        pid = ((packet[1] & 0x1F) << 8) | packet[2]
        control = (packet[3] >> 4) & 0x03
        offset = 5 + packet[4] if control & 0x02 else 4
        if not control & 0x01 or offset >= 188:
            continue
        payload = packet[offset:]
        if pid == 0 and start:
            section, end = psi_section(payload)
            for j in range(8, end, 4):
                if section[j:j + 2] != b"\0\0":  # program 0 points at the network table
                    pmt_pids.add(((section[j + 2] & 0x1F) << 8) | section[j + 3])
        elif pid in pmt_pids and start:
            section, end = psi_section(payload)
            j = 12 + (((section[10] & 0x0F) << 8) | section[11])
            while j + 5 <= end:
                kind = section[j]
                es_length = ((section[j + 3] & 0x0F) << 8) | section[j + 4]
                descriptors = section[j + 5:j + 5 + es_length]
                streams[((section[j + 1] & 0x1F) << 8) | section[j + 2]] = (
                    "ID3" if kind == 0x15 or b"ID3 " in descriptors else TS_STREAMS.get(kind, f"type 0x{kind:02x}"))
                j += 5 + es_length
            # The frames of the first audio stream give the segment's real duration.
            audio_pid = min((p for p, k in streams.items() if k in TS_AUDIO), default=None)
        elif streams.get(pid) == "ID3":
            if start:
                pes.setdefault(pid, []).append(bytearray())
            if pid in pes:
                pes[pid][-1] += payload
        elif pid == audio_pid:
            audio.feed(payload[9 + payload[8]:] if start and payload[:3] == b"\0\0\x01" else payload)
        elif streams.get(pid) == "SCTE-35" and start:
            section, _ = psi_section(payload)
            command = section[13]
            if command == 0x05 and not section[18] & 0x80:
                metadata.append(f"SCTE-35 splice_insert {'out' if section[19] & 0x80 else 'in'}")
            elif command != 0x00:  # splice_null is a heartbeat
                metadata.append(f"SCTE-35 {SPLICE_COMMANDS.get(command, f'command 0x{command:02x}')}")
    for packets in pes.values():
        for packet in packets:
            if packet[:3] == b"\0\0\x01" and len(packet) > 9:
                metadata += id3_in(bytes(packet[9 + packet[8]:]))
    if not streams and blind is None:
        blind = "no program map table in the segment"
    layout = ", ".join(f"{kind} on PID 0x{pid:x}" for pid, kind in sorted(streams.items()))
    return Inspection("MPEG-TS", data, f"MPEG-TS with {layout or 'no streams found'}", tuple(metadata), blind,
                      audio.offset)


def inspect_fmp4(data):
    metadata = []
    i = 0
    while len(data) - i >= 8:
        size, kind, header = int.from_bytes(data[i:i + 4], "big"), data[i + 4:i + 8], 8
        if size == 1:
            size, header = int.from_bytes(data[i + 8:i + 16], "big"), 16
        elif size == 0:
            size = len(data) - i
        if size < header:
            return Inspection("fMP4", data, "fMP4", tuple(metadata), f"bad box size at byte {i}")
        if kind == b"emsg":
            body = data[i + header:i + size]
            # Version 0 starts with the two strings, version 1 with 20 bytes of numbers.
            scheme, value, rest = (body[4:] if body[0] == 0 else body[24:]).split(b"\0", 2)
            message = rest[16:] if body[0] == 0 else rest
            scheme = scheme.decode("utf-8", "replace")
            line = f"emsg {scheme} value={value.decode('utf-8', 'replace')}"
            if message[:3] == b"ID3":
                line += ": " + "; ".join(id3_frames(message))
            metadata.append(line)
        i += size
    return Inspection("fMP4", data, "fMP4", tuple(metadata), None)


def inspect_segment(data):
    if len(data) >= 376 and data[0] == 0x47 and data[188] == 0x47:
        inspect, container = inspect_ts, "MPEG-TS"
    elif len(data) >= 10 and (data[:3] == b"ID3" or audio_frame(data, 0) is not None):
        inspect, container = inspect_packed, "packed audio"
    elif data[4:8] in (b"ftyp", b"styp", b"moof", b"sidx", b"emsg", b"prft", b"moov"):
        inspect, container = inspect_fmp4, "fMP4"
    else:
        return Inspection("unknown", data, "unknown", (),
                          f"segment format not recognised ({len(data)} bytes starting {data[:8].hex()})")
    try:
        return inspect(data)
    except (IndexError, ValueError) as error:
        # Malformed bytes from the server: record the audio as it came and say why nothing was read.
        return Inspection(container, data, container, (), f"could not parse the {container} segment: {error!r}")


CONTENT_TYPES = {"audio/mpeg": "mp3", "audio/mp3": "mp3", "audio/aac": "aac", "audio/aacp": "aac",
                 "audio/x-aac": "aac", "audio/ogg": "ogg", "application/ogg": "ogg"}


def extension(found):
    if found.container == "packed audio":
        return "aac" if found.format.startswith("ADTS") else "mp3"
    return {"MPEG-TS": "ts", "fMP4": "mp4", "unknown": "bin"}[found.container]


# The recording: log, markers, audio file.

@dataclasses.dataclass(frozen=True)
class Marker:
    offset: float | None  # seconds into the recorded audio; None when it cannot be told
    wall: str
    kind: str
    text: str
    began_before: bool = False  # an end whose break the playlist dates to before the recording started

    @property
    def label(self):
        return label(self.kind, self.text)


def label(kind, text):
    return f"{kind}: {text}" if text else kind


class Recording:
    def __init__(self, folder, url, echo=True):
        """echo: print each events.log line as it is written."""
        self.folder = folder
        self.url = url
        self.echo = echo
        self.log = open(folder / "events.log", "w", encoding="utf-8")
        self.markers = []
        self.outside = {}  # tag -> times seen on playlist segments that were not recorded
        self.audio = None
        self.audio_path = None
        self.description = ""
        self.stop_reason = "time limit reached"
        self.started = datetime.datetime.now()
        self.notes = []  # extra lines for the summary

    def line(self, text, offset=None):
        wall = datetime.datetime.now().isoformat(sep=" ", timespec="milliseconds")
        where = f"{offset:9.1f} s" if offset is not None else " " * 11
        out = f"{wall}  {where}  {text}"
        if self.echo:
            print(out, flush=True)
        self.log.write(out + "\n")
        self.log.flush()
        return wall

    def marker(self, offset, kind, text, began_before=False):
        self.markers.append(Marker(offset, self.line(label(kind, text), offset), kind, text, began_before))

    def stop(self, reason):
        self.stop_reason = reason
        self.line(f"stopping: {reason}")

    def headers(self, response):
        self.line(f"HTTP {response.status} {response.reason} from {response.url}")
        for name, value in response.headers.items():
            self.line(f"    {name}: {value}")

    def write(self, data, suffix):
        if self.audio is None:
            self.audio_path = self.folder / f"audio.{suffix}"
            self.audio = open(self.audio_path, "wb")
        self.audio.write(data)

    def close(self):
        if self.audio is not None:
            self.audio.close()
        self.log.close()


def open_url(url, headers):
    return urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": USER_AGENT} | headers),
                                  timeout=READ_TIMEOUT)


def fetch(url):
    with open_url(url, {}) as response:
        return response.read(), response.url


def fetch_playlist(url):
    """Text and final URL of a playlist, asked for gzipped as ExoPlayer does."""
    with open_url(url, {"Accept-Encoding": "gzip"}) as response:
        body, final = response.read(), response.url
        if response.headers["Content-Encoding"] == "gzip":
            try:
                body = gzip.decompress(body)
            except (EOFError, zlib.error, gzip.BadGzipFile) as error:
                raise BadPlaylist(f"the gzipped playlist could not be unpacked: {error!r}")
    return body.decode("utf-8", "replace"), final


def sleep_until(moment, deadline):
    """Sleep until moment. False when the deadline comes first."""
    time.sleep(max(0.0, min(moment, deadline) - time.monotonic()))
    return moment < deadline


class Retries:
    """At most RECONNECTS new attempts over the whole run, each at least `gap` seconds after the failure."""

    def __init__(self, rec, deadline, what):
        self.rec = rec
        self.deadline = deadline
        self.what = what
        self.gap = RECONNECT_GAP
        self.used = 0

    def attempt(self, action):
        """action() until it succeeds. None when the attempts or the time run out."""
        while self.used < RECONNECTS:
            if not sleep_until(time.monotonic() + self.gap, self.deadline):
                return None
            self.used += 1
            try:
                result = action()
            except (*NETWORK_ERRORS, BadPlaylist) as error:
                self.rec.line(f"{self.what} {self.used} of {RECONNECTS} failed: {error}")
                continue
            self.rec.line(f"{self.what} {self.used} of {RECONNECTS} succeeded")
            return result
        self.rec.stop(f"gave up after {RECONNECTS} attempts to {self.what}")
        return None


# Progressive streams.

class Body:
    """A response body with the bytes already read put back in front."""

    def __init__(self, response, head):
        self.response = response
        self.head = head

    def read(self, n):
        out, self.head = self.head[:n], self.head[n:]
        if len(out) < n:
            out += self.response.read(n - len(out))
        return out


def read_progressive(body, response, rec, clock, last, suffix, deadline):
    """Read one connection until the deadline or its end. Returns why it stopped."""
    metaint = int(response.headers["icy-metaint"]) if response.headers["icy-metaint"] else None
    until_meta = metaint
    while time.monotonic() < deadline:
        data = body.read(min(until_meta, CHUNK) if metaint else CHUNK)
        if not data:
            return "finished" if response.length == 0 else "ended by the server"
        rec.write(data, suffix)
        clock.feed(data)
        for at, change in clock.changes:
            rec.marker(at, "format", change)
        clock.changes.clear()
        if metaint is None:
            continue
        until_meta -= len(data)
        if until_meta:
            continue
        until_meta = metaint
        length = body.read(1)
        block = body.read(length[0] * 16) if length else b""
        if not length or len(block) < length[0] * 16:
            return "ended by the server inside a metadata block"
        text = block.rstrip(b"\0").decode("utf-8", "backslashreplace")
        if text and text != last[0]:
            last[0] = text
            rec.marker(clock.offset, "metadata", text)
    return "deadline"


def record_progressive(url, response, head, rec, deadline):
    content_type = response.headers.get_content_type()
    suffix = CONTENT_TYPES.get(content_type, "bin")
    metaint = response.headers["icy-metaint"]
    rec.description = f"progressive, {content_type}, " + (f"icy-metaint {metaint}" if metaint else "no ICY metadata")
    rec.line(rec.description)
    clock, last = AudioClock(), [None]
    retries = Retries(rec, deadline, "reconnect")
    body = Body(response, head)
    try:
        while True:
            try:
                outcome = read_progressive(body, response, rec, clock, last, suffix, deadline)
            except NETWORK_ERRORS as error:
                outcome = f"dropped: {error!r}"
            finally:
                response.close()
            if outcome == "deadline":
                break
            if outcome == "finished":
                rec.stop("the stream ended (whole file received)")
                break
            rec.marker(clock.offset, "connection", outcome)
            response = retries.attempt(lambda: open_url(url, ICY))
            if response is None:
                break
            clock.resync()
            body = Body(response, b"")
            metaint = response.headers["icy-metaint"]
            rec.marker(clock.offset, "connection",
                       f"reconnected: HTTP {response.status}" + (f", icy-metaint {metaint}" if metaint else ""))
    finally:
        rec.notes.append(f"Reconnect attempts: {retries.used} of {RECONNECTS}")
        if clock.format is None:
            rec.notes.append("The audio is not MPEG audio or ADTS, so metadata offsets are unknown.")


# HLS.

ATTRIBUTE = re.compile(r'([A-Z0-9-]+)=("[^"]*"|[^,]*)')
AUDIO_CODECS = ("mp4a", "ac-3", "ec-3", "ac-4", "mp3", "opus", "flac", "alac", "dts")
# Tags a player needs that say nothing about ads.
QUIET_TAGS = {
    "EXTM3U", "EXT-X-VERSION", "EXT-X-TARGETDURATION", "EXT-X-MEDIA-SEQUENCE", "EXT-X-DISCONTINUITY-SEQUENCE",
    "EXT-X-INDEPENDENT-SEGMENTS", "EXT-X-PLAYLIST-TYPE", "EXT-X-ENDLIST", "EXT-X-START", "EXT-X-ALLOW-CACHE",
    "EXT-X-SERVER-CONTROL", "EXT-X-PART-INF", "EXT-X-PART", "EXT-X-PRELOAD-HINT", "EXT-X-RENDITION-REPORT",
    "EXT-X-SKIP", "EXT-X-DEFINE", "EXT-X-I-FRAMES-ONLY", "EXT-X-BITRATE", "EXTINF", "EXT-X-PROGRAM-DATE-TIME",
    "EXT-X-KEY", "EXT-X-BYTERANGE",
}
# Logged once per segment they sit on.
SEGMENT_TAGS = {"EXT-X-CUE-OUT", "EXT-X-CUE-OUT-CONT", "EXT-X-CUE-IN", "EXT-X-CUE", "EXT-OATCLS-SCTE35",
                "EXT-X-SCTE35", "EXT-X-SPLICEPOINT-SCTE35", "EXT-X-ASSET", "EXT-X-DISCONTINUITY", "EXT-X-GAP"}
# Logged once per distinct text, wherever they sit: their position can move as the window slides.
TEXT_TAGS = {"EXT-X-DATERANGE", "EXT-X-MAP"}
UNRECOGNISED_SHOWN = 3  # distinct values printed per unrecognised tag name


def tag_name(line):
    return line[1:].split(":", 1)[0]


def is_tag(line):
    # Spec tags start with #EXT; vendors also write tag-shaped comments such as #USP-X-TIMESTAMP-MAP.
    return re.match(r"#[A-Z][A-Z0-9-]*(:|$)", line) is not None


@dataclasses.dataclass
class Segment:
    sequence: int
    uri: str
    duration: float
    tags: list
    init: str | None  # the EXT-X-MAP in force
    date: datetime.datetime | None
    jump: float | None  # program date time minus the one the segment before implied


@dataclasses.dataclass
class MediaPlaylist:
    target: float
    segments: list
    ended: bool


def read_date(text):
    # The spec requires a time zone; one that is missing is read as UTC so all dates stay comparable.
    date = datetime.datetime.fromisoformat(text.replace("Z", "+00:00"))
    return date if date.tzinfo is not None else date.replace(tzinfo=datetime.timezone.utc)


def parse_media(text, base):
    if not text.lstrip("\ufeff").startswith("#EXTM3U"):
        raise BadPlaylist(f"not a playlist: {text[:60]!r}")
    try:
        return parse_media_lines(text, base)
    except (IndexError, KeyError, TypeError, ValueError) as error:
        raise BadPlaylist(f"could not parse the media playlist: {error!r}")


def parse_media_lines(text, base):
    target, sequence, ended = None, 0, False
    segments, pending, duration, init, expected = [], [], None, None, None
    for raw in text.splitlines():
        line = raw.strip()
        if not line:
            continue
        if line.startswith("#"):
            if not is_tag(line):
                continue
            name = tag_name(line)
            value = line.split(":", 1)[1] if ":" in line else ""
            if name == "EXT-X-TARGETDURATION":
                target = float(value)
            elif name == "EXT-X-MEDIA-SEQUENCE":
                sequence = int(value)
            elif name == "EXT-X-ENDLIST":
                ended = True
            elif name == "EXTINF":
                duration = float(value.split(",", 1)[0])
            elif name == "EXT-X-MAP":
                init = urllib.parse.urljoin(base, dict(ATTRIBUTE.findall(value))["URI"].strip('"'))
            elif name == "EXT-X-BYTERANGE":
                raise Unsupported("the playlist uses EXT-X-BYTERANGE")
            elif name == "EXT-X-KEY" and "METHOD=NONE" not in value:
                raise Unsupported(f"the segments are encrypted: {line}")
            if name not in QUIET_TAGS or name == "EXT-X-PROGRAM-DATE-TIME":
                pending.append(line)
            continue
        dates = [read_date(t.split(":", 1)[1]) for t in pending if tag_name(t) == "EXT-X-PROGRAM-DATE-TIME"]
        date = dates[-1] if dates else expected
        jump = (date - expected).total_seconds() if dates and expected is not None else None
        segments.append(Segment(sequence, urllib.parse.urljoin(base, line), duration or 0.0,
                                [t for t in pending if tag_name(t) != "EXT-X-PROGRAM-DATE-TIME"], init, date,
                                jump if jump is not None and abs(jump) > 0.5 else None))
        expected = date + datetime.timedelta(seconds=duration or 0.0) if date is not None else None
        sequence += 1
        pending, duration = [], None
    if target is None:
        raise BadPlaylist("the media playlist has no EXT-X-TARGETDURATION")
    return MediaPlaylist(target, segments, ended)


def choose_rendition(text, base):
    """The audio-only rendition of a master playlist, else its lowest variant: (url, why)."""
    variants, audio_media = [], []
    lines = [line.strip() for line in text.splitlines() if line.strip()]
    for k, line in enumerate(lines):
        if line.startswith("#EXT-X-STREAM-INF:"):
            attributes = dict(ATTRIBUTE.findall(line.split(":", 1)[1]))
            codecs = [c.strip() for c in attributes.get("CODECS", "").strip('"').split(",") if c.strip()]
            audio_only = bool(codecs) and all(c.startswith(AUDIO_CODECS) for c in codecs)
            variants.append((int(attributes.get("BANDWIDTH", "0")), not audio_only, lines[k + 1]))
        elif line.startswith("#EXT-X-MEDIA:"):
            attributes = dict(ATTRIBUTE.findall(line.split(":", 1)[1]))
            if attributes.get("TYPE") == "AUDIO" and "URI" in attributes:
                audio_media.append((attributes.get("DEFAULT") != "YES", attributes["URI"].strip('"'),
                                    attributes.get("NAME", "").strip('"')))
    audio_variants = sorted(v for v in variants if not v[1])
    if audio_variants:
        bandwidth, _, uri = audio_variants[0]
        return urllib.parse.urljoin(base, uri), f"audio-only variant {uri} ({bandwidth} bit/s)"
    if audio_media:
        _, uri, name = sorted(audio_media)[0]
        return urllib.parse.urljoin(base, uri), f"audio rendition {uri} ({name})"
    bandwidth, _, uri = sorted(variants)[0]
    return urllib.parse.urljoin(base, uri), f"lowest variant {uri} ({bandwidth} bit/s); there is no audio-only rendition"


def resolve(url, text, final_url, rec):
    """(URL to reload, its text if already loaded, base URL of that text) for the media playlist behind url.

    Reloads use the URL the master playlist names, or url itself, never a redirect target: those can be
    signed and expire.
    """
    if not text.lstrip("\ufeff").startswith("#EXTM3U"):
        raise BadPlaylist(f"not a playlist: {text[:60]!r}")
    if "#EXT-X-STREAM-INF" not in text:
        return url, text, final_url
    try:
        media_url, why = choose_rendition(text, final_url)
    except (IndexError, KeyError, ValueError) as error:
        raise BadPlaylist(f"could not read the master playlist: {error!r}")
    count = sum(1 for line in text.splitlines() if line.startswith(("#EXT-X-STREAM-INF", "#EXT-X-MEDIA:TYPE=AUDIO")))
    rec.line(f"master playlist with {count} variants and audio renditions; following the {why}")
    return media_url, None, None


class HlsWatch:
    def __init__(self, rec, deadline):
        self.rec = rec
        self.deadline = deadline
        self.next_sequence = None
        self.recorded = 0.0  # seconds of audio written so far
        self.offsets = {}  # sequence -> offset of each recorded segment
        self.timeline = []  # (date, offset, seconds) of each recorded segment that has a date
        self.start_date = None  # date of the first segment recorded
        self.pending = []  # (date, kind, text, began_before): date range edges the recording has not reached yet
        self.seen = set()
        self.runs = {}  # (sequence, run key) -> whether that segment was recorded
        self.unrecognised = {}  # name -> distinct texts seen
        self.shown_outside = {}  # unrecognised tag name -> lines printed for segments not recorded
        self.format = None
        self.metadata = ()
        self.blind = set()
        self.inits = set()
        self.segments = 0
        self.with_metadata = 0
        self.missing = 0
        self.stale = 0
        self.stale_noted = False
        self.idle = 0  # loads in a row that brought no new segment
        self.stalls = 0

    def carried_before(self, segment, key, recorded):
        """Note that segment carries key. True when the segment before did too, on the same side of the
        recording start, so the run is already marked; a recording that starts inside a run marks it again."""
        mine = self.runs.setdefault((segment.sequence, key), recorded)
        return self.runs.get((segment.sequence - 1, key)) == mine

    def note_tags(self, segment, offset):
        """Log the tags of one segment that could mark an ad. offset None: the segment is not recorded."""
        recorded = offset is not None
        if segment.jump is not None:
            self.tag(segment, offset, "EXT-X-PROGRAM-DATE-TIME jump", f"{segment.jump:+.1f} s", ("jump", segment.sequence))
        for line in segment.tags:
            name = tag_name(line)
            value = line.split(":", 1)[1] if ":" in line else ""
            key = (segment.sequence, line)
            if name == "EXT-X-DATERANGE":
                if line not in self.seen:
                    self.seen.add(line)
                    self.date_range(segment, offset, value)
            elif name == "EXT-X-MAP":
                self.tag(segment, offset, name, value, line)
            elif name in SEGMENT_TAGS or "CUE" in name or "SCTE" in name:
                if name in ("EXT-X-CUE-OUT", "EXT-X-CUE-OUT-CONT"):
                    if self.carried_before(segment, "cue-out", recorded) and name == "EXT-X-CUE-OUT-CONT":
                        continue
                self.tag(segment, offset, name, value, key)
            elif key not in self.seen:
                self.unrecognised.setdefault(name, set()).add(line)
                if self.carried_before(segment, line, recorded):
                    continue
                if recorded:
                    self.tag(segment, offset, "unrecognised", line, key)
                    continue
                # The playlist window can hold hours of segments: print only the first few outside the recording.
                shown = self.shown_outside.get(name, 0)
                self.shown_outside[name] = shown + 1
                if shown < UNRECOGNISED_SHOWN:
                    self.tag(segment, offset, "unrecognised", line, key)
                elif shown == UNRECOGNISED_SHOWN:
                    self.rec.line(f"further values of the unrecognised tag {name} outside the recording are counted, "
                                  f"not printed")

    def tag(self, segment, offset, kind, text, key):
        if key in self.seen:
            return
        self.seen.add(key)
        if offset is not None:
            self.rec.marker(offset, kind, text)
            return
        self.rec.outside[kind] = self.rec.outside.get(kind, 0) + 1
        when = f" of {segment.date.isoformat(timespec='seconds')}" if segment.date else ""
        self.rec.line(f"[not recorded: segment {segment.sequence}{when}] {label(kind, text)}")

    def date_range(self, segment, offset, value):
        """Place a date range by its dates, which need not match where the tag sits in the playlist."""
        attributes = {name: text.strip('"') for name, text in ATTRIBUTE.findall(value)}
        end_kind = "EXT-X-DATERANGE end"
        try:
            start = read_date(attributes["START-DATE"]) if "START-DATE" in attributes else None
            if "DURATION" in attributes:
                end = start + datetime.timedelta(seconds=float(attributes["DURATION"]))
            elif "END-DATE" in attributes:
                end = read_date(attributes["END-DATE"])
            elif "PLANNED-DURATION" in attributes:
                end = start + datetime.timedelta(seconds=float(attributes["PLANNED-DURATION"]))
                end_kind = "EXT-X-DATERANGE planned end"
            else:
                end = None
        except (TypeError, ValueError):
            start = end = None
        # Its kind says whether it opens a break (report's role): an SCTE-35 return point closes one, and a
        # range with neither an out point nor an end marks a moment only.
        returns = "SCTE35-IN" in attributes and "SCTE35-OUT" not in attributes
        if returns:
            kind = "EXT-X-DATERANGE in"
        elif "SCTE35-OUT" in attributes or {"DURATION", "END-DATE", "PLANNED-DURATION"} & attributes.keys():
            kind = "EXT-X-DATERANGE"
        else:
            kind = "EXT-X-DATERANGE point"
        if start is None or segment.date is None:
            self.tag(segment, offset, kind, value + " (placed where it sits: no usable dates)", value)
            return
        slack = datetime.timedelta(seconds=BLOCK)
        # An end the playlist itself dates (not a plan) to a break that began before the recording.
        began_before = (end is not None and end_kind == "EXT-X-DATERANGE end" and self.start_date is not None
                        and start < self.start_date - slack)
        if returns:
            # Tags sharing an ID share START-DATE (RFC 8216 4.3.2.7.1), so an in tag that repeats its out's ID
            # starts where the break starts; the return is its end when it has one, else its start.
            self.at_date(end if end is not None else start, kind, value, began_before)
            return
        self.at_date(start, kind, value)
        if end is not None:
            self.at_date(end, end_kind, f"ID={attributes.get('ID', '')}", began_before)

    def at_date(self, when, kind, text, began_before=False):
        # One block of slack: an edge at the very end of the recorded audio still belongs to it.
        slack = datetime.timedelta(seconds=BLOCK)
        for date, offset, seconds in self.timeline:
            if date - slack <= when <= date + datetime.timedelta(seconds=seconds) + slack:
                self.rec.marker(offset + min(seconds, max(0.0, (when - date).total_seconds())), kind, text,
                                began_before)
                return
        if not self.timeline or when > self.timeline[-1][0] + datetime.timedelta(seconds=self.timeline[-1][2]) + slack:
            self.pending.append((when, kind, text, began_before))
            self.rec.line(f"{kind} at {when.isoformat(timespec='seconds')} is ahead of the recording, "
                          f"placed when that audio arrives: {text}")
            return
        self.rec.outside[kind] = self.rec.outside.get(kind, 0) + 1
        self.rec.line(f"[not recorded: {when.isoformat(timespec='seconds')} is outside the recorded audio] "
                      f"{label(kind, text)}")

    def process(self, playlist):
        """Record what is new in the playlist."""
        segments = playlist.segments
        # How many segments this playlist ends before the last one already taken; None on the first load.
        behind = self.next_sequence - 1 - segments[-1].sequence if segments and self.next_sequence is not None else None
        if behind is not None and behind > len(segments):
            self.rec.marker(self.recorded, "sequence", f"media sequence went back from {self.next_sequence - 1} "
                                                       f"to {segments[-1].sequence}; starting again at the live edge")
            self.next_sequence = None
        elif not segments or behind is not None and behind >= 0:
            # Nothing new: an empty or unchanged playlist, or an older copy as a cache can serve. A player waits.
            self.idle += 1
            if behind is not None and behind > 0:
                self.stale += 1
                if not self.stale_noted:
                    self.stale_noted = True
                    self.rec.line(f"an older copy of the playlist (ending {behind} segments before the last one "
                                  f"recorded) was ignored")
            if self.idle == STALL_LOADS and not playlist.ended:
                self.stalls += 1
                self.rec.marker(self.recorded, "stalled",
                                f"no new segment in {self.idle} playlist loads in a row; still reloading")
            return
        if self.idle >= STALL_LOADS:
            self.rec.marker(self.recorded, "stalled", f"new segments again after {self.idle} loads without one")
        self.idle = 0
        self.stale_noted = False
        if self.next_sequence is None:
            start = 0 if playlist.ended else max(0, len(segments) - LIVE_EDGE_SEGMENTS)
            self.next_sequence = segments[start].sequence
            if self.start_date is None:
                self.start_date = segments[start].date
            self.rec.line(f"playlist holds {len(segments)} segments ({sum(s.duration for s in segments):.0f} s, "
                          f"target duration {playlist.target:g} s); recording from segment {self.next_sequence}")
        elif segments[0].sequence > self.next_sequence:
            self.missing += segments[0].sequence - self.next_sequence
            self.rec.marker(self.recorded, "missing", f"segments {self.next_sequence} to {segments[0].sequence - 1} "
                                                      f"left the playlist before they were fetched")
            self.next_sequence = segments[0].sequence
        for segment in segments:
            if segment.sequence < self.next_sequence:
                continue
            if time.monotonic() >= self.deadline:
                break
            self.offsets[segment.sequence] = self.recorded
            self.note_tags(segment, self.recorded)
            self.next_sequence = segment.sequence + 1
            if not any(tag_name(t) == "EXT-X-GAP" for t in segment.tags):
                self.download(segment)
        # Then the rest of the window: tags from before the recording, and tags added late to recorded segments.
        for segment in segments:
            if segment.sequence < self.next_sequence:
                self.note_tags(segment, self.offsets.get(segment.sequence))

    def download(self, segment):
        try:
            if segment.init is not None and segment.init not in self.inits:
                self.rec.write(fetch(segment.init)[0], "mp4")
                self.inits.add(segment.init)
            data, _ = fetch(segment.uri)
        except NETWORK_ERRORS as error:
            self.missing += 1
            self.rec.marker(self.recorded, "missing", f"segment {segment.sequence} not recorded: {error}")
            return
        found = inspect_segment(data)
        self.segments += 1
        if found.format != self.format:
            self.rec.marker(self.recorded, "format", f"{found.container}, {found.format}")
            self.format = found.format
        if found.blind and found.blind not in self.blind:
            self.blind.add(found.blind)
            self.rec.line(f"cannot tell the timed metadata of segment {segment.sequence}: {found.blind}")
        if found.metadata:
            self.with_metadata += 1
        if found.metadata != self.metadata:
            self.rec.marker(self.recorded, "timed metadata", "; ".join(found.metadata) or "none any more")
            self.metadata = found.metadata
        self.rec.write(found.audio, extension(found))
        # The frames give the real length; EXTINF can be rounded, which would drift the offsets.
        seconds = found.seconds if found.seconds is not None else segment.duration
        if segment.date is not None:
            self.timeline.append((segment.date, self.recorded, seconds))
        self.recorded += seconds
        if self.timeline:
            end = self.timeline[-1][0] + datetime.timedelta(seconds=self.timeline[-1][2] + BLOCK)
            due = [edge for edge in self.pending if edge[0] <= end]
            self.pending = [edge for edge in self.pending if edge[0] > end]
            for edge in due:
                self.at_date(*edge)


def record_hls(url, text, final_url, rec, deadline):
    media_url, media_text, media_base = resolve(url, text, final_url, rec)
    rec.description = f"HLS, media playlist {media_url}"
    watch = HlsWatch(rec, deadline)
    retries = Retries(rec, deadline, "start again from the URL")
    loads = 0

    def restart():
        return resolve(url, *fetch_playlist(url), rec)

    try:
        while time.monotonic() < deadline:
            began = time.monotonic()
            try:
                if media_text is None:
                    media_text, media_base = fetch_playlist(media_url)
                playlist = parse_media(media_text, media_base)
            except (*NETWORK_ERRORS, BadPlaylist) as error:
                media_text = None
                rec.marker(watch.recorded, "connection", f"playlist reload failed: {error}")
                resolved = retries.attempt(restart)
                if resolved is None:
                    break
                media_url, media_text, media_base = resolved
                continue
            media_text = None
            loads += 1
            retries.gap = max(RECONNECT_GAP, playlist.target)
            watch.process(playlist)
            if playlist.ended and playlist.segments and watch.next_sequence > playlist.segments[-1].sequence:
                rec.stop("the playlist ended")
                break
            sleep_until(began + playlist.target, deadline)
    finally:
        rec.notes.append(f"Media playlist loads: {loads} ({watch.stale} older copies ignored, {watch.stalls} stalls), "
                         f"segments recorded: {watch.segments}, segments missed: {watch.missing}, "
                         f"restarts from the URL: {retries.used}")
        if watch.blind:
            rec.notes.append("Timed metadata could not be told for some segments: " + "; ".join(sorted(watch.blind)))
        rec.notes.append(f"Segments with timed metadata (ID3 other than the packed-audio timestamp, SCTE-35 "
                         f"sections, emsg): {watch.with_metadata} of {watch.segments}")
        if watch.unrecognised:
            rec.notes.append("Unrecognised tags (distinct values): "
                             + ", ".join(f"{name} {len(texts)}" for name, texts in sorted(watch.unrecognised.items())))
        if watch.pending:
            rec.notes.append("Date range edges after the end of the recording: "
                             + "; ".join(f"{label(kind, text)} at {when.isoformat(timespec='seconds')}"
                                         for when, kind, text, _ in watch.pending))


# Loudness.

def measure(path):
    """Momentary and short-term loudness per 100 ms block, and the integrated value of each ffmpeg summary.

    ffmpeg restarts its meter where the audio format changes inside the file and prints one summary per part.
    """
    run = subprocess.run(["ffmpeg", "-hide_banner", "-nostats", "-i", str(path), "-af",
                          "ebur128=metadata=1,ametadata=mode=print:file=-", "-f", "null", "-"],
                         capture_output=True, encoding="utf-8", errors="replace")
    momentary = [float(line[13:]) for line in run.stdout.splitlines() if line.startswith("lavfi.r128.M=")]
    short = [float(line[13:]) for line in run.stdout.splitlines() if line.startswith("lavfi.r128.S=")]
    summaries = re.findall(r"Integrated loudness:\s+I:\s+(\S+) LUFS", run.stderr)
    if run.returncode != 0 or not momentary or len(momentary) != len(short):
        raise MeasureFailed(f"ffmpeg could not measure {path.name}:\n{run.stderr[-3000:]}")
    return momentary, short, [float(value) for value in summaries]


def mean_lufs(energies):
    return -0.691 + 10 * math.log10(sum(energies) / len(energies))


def gated(momentary, start, end):
    """BS.1770 integrated loudness of the 400 ms blocks lying wholly inside [start, end], or None.

    Block k is ebur128's momentary value for the 400 ms ending at (k + 1) * 100 ms.
    """
    first = max(3, math.ceil(round((start + 0.4) / BLOCK, 6)) - 1)
    blocks = [m for m in momentary[first:math.floor(round(end / BLOCK, 6))] if m > -70]
    if not blocks:
        return None
    energies = [10 ** ((m + 0.691) / 10) for m in blocks]
    threshold = mean_lufs(energies) - 10
    return mean_lufs([e for e, m in zip(energies, blocks) if m > threshold])


def loudest_short_term(short, start, end):
    """Highest 3 s loudness wholly inside [start, end], or None."""
    first = max(29, math.ceil(round((start + 3) / BLOCK, 6)) - 1)
    return max(short[first:math.floor(round(end / BLOCK, 6))], default=None)


def clock(seconds):
    return f"{int(seconds // 60)}:{seconds % 60:04.1f}"


BREAK_STARTS = {"EXT-X-CUE-OUT", "EXT-X-CUE-OUT-CONT", "EXT-X-DATERANGE"}
BREAK_ENDS = {"EXT-X-CUE-IN", "EXT-X-DATERANGE in", "EXT-X-DATERANGE end", "EXT-X-DATERANGE planned end"}


def role(marker):
    """Whether a marker opens or closes a marked break, or neither."""
    splice = marker.text if marker.kind == "timed metadata" else ""
    if marker.kind in BREAK_STARTS or "splice_insert out" in splice:
        return "start"
    if marker.kind in BREAK_ENDS or "splice_insert in" in splice:
        return "end"
    return None


def stated_end(marker):
    """Where a cue-out's own duration ("DURATION=30" or "30") ends its break, or None."""
    found = re.match(r"(?:DURATION=)?(\d+(?:\.\d+)?)", marker.text) if marker.kind == "EXT-X-CUE-OUT" else None
    return marker.offset + float(found.group(1)) if found else None


def pair_breaks(placed, duration):
    """(start, end, opened by, closed by) of each marked break."""
    breaks, opened, any_role = [], None, False
    # At one offset an end belongs to the break before it: take ends before starts.
    for m in sorted(placed, key=lambda m: (round(m.offset, 2), role(m) != "end")):
        kind = role(m)
        cut = stated_end(opened) if opened is not None else None
        if kind == "start" and cut is not None and cut <= m.offset + BLOCK:  # segment lengths carry float residue
            breaks.append((opened.offset, cut, opened.label, "its stated duration"))
            opened = None
        if kind == "start" and opened is None:
            opened = m
        elif kind == "end" and opened is not None:
            breaks.append((opened.offset, m.offset, opened.label, m.label))
            opened = None
        elif kind == "end" and not any_role and m.began_before:
            breaks.append((0.0, m.offset, "the start of the recording (the playlist dates the break earlier)", m.label))
        any_role = any_role or kind is not None
    if opened is not None:
        cut = stated_end(opened)
        if cut is not None and cut < duration:
            breaks.append((opened.offset, cut, opened.label, "its stated duration"))
        else:
            breaks.append((opened.offset, duration, opened.label, "the end of the recording"))
    return breaks


def report(rec):
    lines = [f"ad_watch {rec.url}", rec.description,
             f"Started {rec.started.isoformat(sep=' ', timespec='seconds')}, stopped: {rec.stop_reason}"]
    lines += rec.notes
    if rec.audio_path is None or rec.audio_path.stat().st_size == 0:
        write_summary(rec, lines + ["No audio was recorded."])
        return
    placed = sorted((m for m in rec.markers if m.offset is not None), key=lambda m: m.offset)
    try:
        momentary, short, summaries = measure(rec.audio_path)
    except MeasureFailed as error:
        write_summary(rec, lines + ["", str(error), "", "Markers:"]
                      + [f"  {m.offset:9.1f} s  {m.label}" for m in placed])
        raise SystemExit(1)
    duration = len(momentary) * BLOCK
    write_csv(rec, momentary, short)
    whole = gated(momentary, 0, duration)
    # The median 3 s loudness stands for the game: ads fill a minority of the airtime.
    audible = sorted(s for s in short[29:] if s > -70)
    typical = audible[len(audible) // 2] if audible else None
    reference = typical if typical is not None else whole
    check = (f"ffmpeg's own summary: {summaries[0]:.1f} LUFS" if len(summaries) == 1 else
             f"ffmpeg restarted its meter {len(summaries) - 1} times where the audio format changed, "
             f"so its own summaries each cover a part")
    counts = {}
    for m in placed:
        counts[m.kind] = counts.get(m.kind, 0) + 1
    lines += ["", f"Audio recorded: {duration:.1f} s in {rec.audio_path.name}",
              "Integrated loudness, whole recording: "
              + (f"{whole:.1f} LUFS ({check})" if whole is not None else "n/a, below -70 LUFS throughout"),
              "Typical level (median 3 s loudness): "
              + (f"{typical:.1f} LUFS; 'vs typical' below is relative to it" if typical is not None else "n/a"),
              "Markers in the recording: " + (", ".join(f"{k} {v}" for k, v in counts.items()) or "none")]
    if rec.outside:
        lines.append("Seen in the playlist outside the recorded audio: "
                     + ", ".join(f"{k} {v}" for k, v in rec.outside.items()))
    if len(placed) < len(rec.markers):
        lines.append(f"Markers without an audio offset: {len(rec.markers) - len(placed)}")
    header = f"  {'start':>8}  {'length':>8}  {'loudness':>11}  {'vs typical':>10}  {'max 3 s':>11}  "

    def row(start, end, text):
        level, peak = gated(momentary, start, end), loudest_short_term(short, start, end)
        return (f"  {clock(start):>8}  {max(0.0, end - start):6.1f} s  "
                + (f"{level:6.1f} LUFS  {level - reference:+7.1f} LU" if level is not None else f"{'n/a':>11}  {'':10}")
                + (f"  {peak:6.1f} LUFS" if peak is not None else f"  {'':11}") + f"  {text[:110]}")

    breaks = pair_breaks(placed, duration)
    lines += ["", "Marked breaks (cue-out to cue-in, date range start to end, SCTE-35 out to in): "
              + (f"{len(breaks)}" if breaks else "none")]
    if breaks:
        lines.append(header + "opened by / closed by")
        lines += [row(start, end, f"{opener} / {closer}") for start, end, opener, closer in breaks]
    bounds = []
    for m in placed:
        if bounds and m.offset - bounds[-1][0] < 0.05:
            bounds[-1][1].append(m.label)
        else:
            bounds.append((m.offset, [m.label]))
    if not bounds or bounds[0][0] >= 0.05:
        bounds.insert(0, (0.0, ["start of the recording"]))
    lines += ["", "Stretches between markers (BS.1770 gating over the 400 ms blocks inside each):", header + "opened by"]
    lines += [row(start, end, " | ".join(labels))
              for (start, labels), end in zip(bounds, [b[0] for b in bounds[1:]] + [duration])]
    windows = [(gated(momentary, k * 30, k * 30 + 30), k * 30) for k in range(int(duration // 30))]
    windows = sorted((w for w in windows if w[0] is not None), reverse=True)[:5]
    if windows:
        lines += ["", "Loudest 30 s windows (to find loud stretches that carry no marker):"]
        lines += [f"  {clock(start):>8}  {level:6.1f} LUFS  {level - reference:+7.1f} LU" for level, start in windows]
    write_summary(rec, lines)


def write_csv(rec, momentary, short):
    rows = [((k + 1) * BLOCK, 1, [f"{(k + 1) * BLOCK:.1f}", f"{m:.2f}", f"{s:.2f}", "", ""])
            for k, (m, s) in enumerate(zip(momentary, short))]
    rows += [(m.offset, 0, [f"{m.offset:.1f}", "", "", m.label, m.wall]) for m in rec.markers if m.offset is not None]
    with open(rec.folder / "loudness.csv", "w", newline="", encoding="utf-8") as f:
        out = csv.writer(f)
        out.writerow(["window_end_s", "momentary_lufs", "short_term_lufs", "marker", "wall_clock"])
        out.writerows(row for _, _, row in sorted(rows, key=lambda r: (r[0], r[1])))


def write_summary(rec, lines):
    text = "\n".join(lines) + "\n"
    print("\n" + text, end="")
    (rec.folder / "summary.txt").write_text(text, encoding="utf-8")


def record(url, rec, deadline):
    """Record url into rec as one listener would, until the deadline or the stream's end.

    Raises CouldNotOpen when the first request fails; later failures are retried and logged in rec.
    """
    try:
        response = open_url(url, ICY)
        rec.headers(response)
        head = response.read(7)
        text = (head + response.read()).decode("utf-8", "replace") if head == b"#EXTM3U" else None
    except NETWORK_ERRORS as error:
        raise CouldNotOpen(f"could not read {url}: {error}") from error
    if text is not None:
        response.close()
        record_hls(url, text, response.url, rec, deadline)
    else:
        record_progressive(url, response, head, rec, deadline)


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("url")
    parser.add_argument("--minutes", type=float, default=20, help=f"how long to record (default 20, at most {MAX_MINUTES})")
    parser.add_argument("--out", type=pathlib.Path, help="output directory (default ad_watch-<date>-<time>)")
    args = parser.parse_args()
    if not 0 < args.minutes <= MAX_MINUTES:
        parser.error(f"--minutes must be more than 0 and at most {MAX_MINUTES}")
    if shutil.which("ffmpeg") is None:
        parser.error("ffmpeg is not on PATH; the loudness measurement needs it")
    sys.stdout.reconfigure(errors="backslashreplace")
    folder = args.out or pathlib.Path(time.strftime("ad_watch-%Y%m%d-%H%M%S"))
    folder.mkdir(parents=True)
    rec = Recording(folder, args.url)
    deadline = time.monotonic() + args.minutes * 60
    failure = None
    try:
        try:
            record(args.url, rec, deadline)
        except CouldNotOpen as error:
            raise SystemExit(str(error))
    except KeyboardInterrupt:
        rec.stop("Ctrl+C")
    except Unsupported as error:
        rec.stop(str(error))
    except Exception as error:
        # A bug must not cost the recording: report what was recorded, then fail with the traceback.
        rec.stop(f"ad_watch failed: {error!r}")
        failure = error
    finally:
        rec.close()
    try:
        report(rec)
    finally:
        if failure is not None:
            raise failure


if __name__ == "__main__":
    main()
