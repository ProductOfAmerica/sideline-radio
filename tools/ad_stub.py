"""A local stand-in for a live radio stream with ad markers and a louder ad, for testing ad_watch.py.

Makes its test audio with ffmpeg at start: a 48 s loop of pink noise, 19.2 s of "game", the same
noise 10 dB louder for 9.6 s of "ad", then 19.2 s of game again. Serves it at real-time speed:

    python tools/ad_stub.py            # listens on 127.0.0.1:8098

    /icy.mp3          Icecast-style MP3, 128 kbit/s, icy-metaint 16000. StreamTitle is 'Stub game'
                      or 'Stub ad break', sent when it changes and again every tenth block.
    /hls/master.m3u8  master playlist shaped like JW Player's: an audio-only rendition (aac.m3u8)
                      and two video variants that answer 404
    /hls/aac.m3u8     live media playlist of 3.2 s packed AAC segments with an ID3 PRIV timestamp
    /hls/ts.m3u8      the same audio as MPEG-TS segments with an ID3 stream

In both media playlists the three ad segments carry EXT-X-CUE-OUT, EXT-X-CUE-OUT-CONT and
EXT-X-CUE-IN, and each holds an ID3 TXXX frame. The segment before the ad carries an EXT-X-DATERANGE
with SCTE35-OUT whose START-DATE and DURATION cover the ad exactly, as an announcement ahead of the
splice. Every loop after the first starts with EXT-X-DISCONTINUITY and a 60 s jump in program
date time, and the first segment of each loop has a tag no player knows. A playlist holds one whole
loop, so the first one a listener loads always shows cues from before its recording starts.
Every request is logged.
"""

import http.server
import pathlib
import subprocess
import sys
import tempfile
import time
import urllib.parse

SEGMENT_SECONDS = 3.2
SEGMENT_FRAMES = 150  # AAC frames of 1024 samples at 48 kHz
LOOP = ("game",) * 6 + ("ad",) * 3 + ("game",) * 6
LOOP_SECONDS = len(LOOP) * SEGMENT_SECONDS
AD_START, AD_END = 6 * SEGMENT_SECONDS, 9 * SEGMENT_SECONDS
WINDOW = len(LOOP)  # segments in the live playlist
ON_AIR = WINDOW + 5  # segments already published when the stub starts
PDT_JUMP = 60
METAINT = 16000
MP3_BYTES_PER_SECOND = 16000  # 128 kbit/s
AUDIO_PID, ID3_PID, PMT_PID = 0x100, 0x101, 0x1000


def log(text):
    print(time.strftime("%H:%M:%S"), text, flush=True)


def make_audio(folder):
    """The loop as ADTS frames and as MP3 bytes."""
    noise = "anoisesrc=color=pink:amplitude=0.15:seed=7:sample_rate=48000:duration=48"
    graph = (f"{noise},aformat=channel_layouts=stereo,asplit=3[a][b][c];"
             f"[a]atrim=0:{AD_START}[game1];"
             f"[b]atrim={AD_START}:{AD_END},asetpts=PTS-STARTPTS,volume=10dB[ad];"
             f"[c]atrim={AD_END}:{LOOP_SECONDS},asetpts=PTS-STARTPTS[game2];"
             f"[game1][ad][game2]concat=n=3:v=0:a=1")
    wav, aac, mp3 = folder / "loop.wav", folder / "loop.aac", folder / "loop.mp3"
    ffmpeg = ["ffmpeg", "-hide_banner", "-loglevel", "error", "-y"]
    subprocess.run(ffmpeg + ["-filter_complex", graph, str(wav)], check=True)
    subprocess.run(ffmpeg + ["-i", str(wav), "-c:a", "aac", "-b:a", "96k", "-f", "adts", str(aac)], check=True)
    subprocess.run(ffmpeg + ["-i", str(wav), "-ar", "44100", "-c:a", "libmp3lame", "-b:a", "128k",
                             "-write_xing", "0", "-id3v2_version", "0", "-f", "mp3", str(mp3)], check=True)
    data, frames, i = aac.read_bytes(), [], 0
    while i < len(data):
        length = ((data[i + 3] & 0x03) << 11) | (data[i + 4] << 3) | (data[i + 5] >> 5)
        frames.append(data[i:i + length])
        i += length
    needed = len(LOOP) * SEGMENT_FRAMES
    if len(frames) < needed:
        raise SystemExit(f"ffmpeg made {len(frames)} AAC frames, {needed} needed")
    return frames[:needed], mp3.read_bytes()


# ID3 and MPEG-TS, written by hand because ffmpeg cannot add timed ID3.

def syncsafe(n):
    return bytes([(n >> 21) & 0x7F, (n >> 14) & 0x7F, (n >> 7) & 0x7F, n & 0x7F])


def id3(timestamp, ad):
    frames = b""
    if timestamp is not None:
        body = b"com.apple.streaming.transportStreamTimestamp\0" + timestamp.to_bytes(8, "big")
        frames += b"PRIV" + syncsafe(len(body)) + b"\0\0" + body
    if ad:
        body = b"\x03stub\0ad break"
        frames += b"TXXX" + syncsafe(len(body)) + b"\0\0" + body
    return b"ID3\x04\0\0" + syncsafe(len(frames)) + frames


def crc32_mpeg(data):
    crc = 0xFFFFFFFF
    for byte in data:
        crc ^= byte << 24
        for _ in range(8):
            crc = ((crc << 1) ^ 0x04C11DB7 if crc & 0x80000000 else crc << 1) & 0xFFFFFFFF
    return crc


def psi(table_id, extension, body):
    length = 5 + len(body) + 4
    section = bytes([table_id, 0xB0 | (length >> 8), length & 0xFF, extension >> 8, extension & 0xFF, 0xC1, 0, 0]) + body
    return b"\0" + section + crc32_mpeg(section).to_bytes(4, "big")


# metadata_descriptor for ID3 from Apple's "Timed Metadata for HTTP Live Streaming".
ID3_DESCRIPTOR = bytes([0x26, 13, 0xFF, 0xFF]) + b"ID3 " + b"\xff" + b"ID3 " + bytes([0x00, 0x0F])
PAT = psi(0x00, 1, bytes([0, 1, 0xE0 | (PMT_PID >> 8), PMT_PID & 0xFF]))
PMT = psi(0x02, 1, bytes([0xE0 | (AUDIO_PID >> 8), AUDIO_PID & 0xFF, 0xF0, 0])
          + bytes([0x0F, 0xE0 | (AUDIO_PID >> 8), AUDIO_PID & 0xFF, 0xF0, 0])
          + bytes([0x15, 0xE0 | (ID3_PID >> 8), ID3_PID & 0xFF, 0xF0, len(ID3_DESCRIPTOR)]) + ID3_DESCRIPTOR)


def pes(stream_id, pts, data):
    stamp = bytes([0x21 | ((pts >> 29) & 0x0E), (pts >> 22) & 0xFF, ((pts >> 14) & 0xFE) | 1,
                   (pts >> 7) & 0xFF, ((pts << 1) & 0xFE) | 1])
    length = 3 + len(stamp) + len(data)
    return b"\0\0\x01" + bytes([stream_id]) + length.to_bytes(2, "big") + b"\x80\x80\x05" + stamp + data


def packets(pid, payload, counters):
    out = bytearray()
    first = True
    while first or payload:
        chunk, payload = payload[:184], payload[184:]
        header = bytes([0x47, (0x40 if first else 0) | (pid >> 8), pid & 0xFF])
        cc = counters.get(pid, 0)
        counters[pid] = (cc + 1) & 0x0F
        if len(chunk) == 184:
            out += header + bytes([0x10 | cc]) + chunk
        else:
            fill = 183 - len(chunk)  # the adaptation field's length byte takes one more
            out += header + bytes([0x30 | cc, fill]) + (b"\0" + b"\xff" * (fill - 1) if fill else b"") + chunk
        first = False
    return bytes(out)


class Stream:
    def __init__(self, frames, mp3):
        self.frames = frames
        self.mp3 = mp3
        self.started = time.monotonic()
        self.base = time.time() - ON_AIR * SEGMENT_SECONDS

    def published(self):
        """Sequence numbers of the segments the live playlist lists now."""
        last = ON_AIR + int((time.monotonic() - self.started) / SEGMENT_SECONDS)
        return range(max(0, last - WINDOW), last)

    def date(self, sequence):
        stamp = self.base + sequence * SEGMENT_SECONDS + (sequence // len(LOOP)) * PDT_JUMP
        return time.strftime("%Y-%m-%dT%H:%M:%S", time.gmtime(stamp)) + f".{int(stamp % 1 * 1000):03d}Z"

    def playlist(self, suffix):
        window = self.published()
        lines = ["#EXTM3U", "#EXT-X-VERSION:4", f"#EXT-X-TARGETDURATION:{round(SEGMENT_SECONDS + 0.5)}",
                 f"#EXT-X-MEDIA-SEQUENCE:{window.start}"]
        for sequence in window:
            loop, index = divmod(sequence, len(LOOP))
            if index == 0:
                if loop:
                    lines.append("#EXT-X-DISCONTINUITY")
                lines.append(f"#EXT-X-STUB-VENDOR:loop={loop}")
            lines.append(f"#EXT-X-PROGRAM-DATE-TIME:{self.date(sequence)}")
            if index + 1 < len(LOOP) and LOOP[index + 1] == "ad" and LOOP[index] != "ad":
                # Announced one segment early: its START-DATE, not its place, says where the break begins.
                lines.append(f'#EXT-X-DATERANGE:ID="ad-{loop}",START-DATE="{self.date(sequence + 1)}",'
                             f"DURATION={AD_END - AD_START:.1f},SCTE35-OUT=0xFC302000000000000000FFF00F05")
            if LOOP[index] == "ad":
                if LOOP[index - 1] != "ad":
                    lines.append(f"#EXT-X-CUE-OUT:DURATION={AD_END - AD_START:.1f}")
                else:
                    elapsed = SEGMENT_SECONDS * (index - LOOP.index("ad"))
                    lines.append(f"#EXT-X-CUE-OUT-CONT:ElapsedTime={elapsed:.1f},Duration={AD_END - AD_START:.1f}")
            elif LOOP[index - 1] == "ad":
                lines.append("#EXT-X-CUE-IN")
            lines += [f"#EXTINF:{SEGMENT_SECONDS:.3f},", f"seg/{sequence}.{suffix}"]
        return "\n".join(lines) + "\n"

    def segment(self, sequence, suffix):
        index = sequence % len(LOOP)
        frames = self.frames[index * SEGMENT_FRAMES:(index + 1) * SEGMENT_FRAMES]
        pts = int(sequence * SEGMENT_SECONDS * 90000)
        ad = LOOP[index] == "ad"
        if suffix == "aac":
            return id3(pts, ad) + b"".join(frames)
        counters = {}
        out = packets(0, PAT, counters) + packets(PMT_PID, PMT, counters)
        if ad:
            out += packets(ID3_PID, pes(0xBD, pts, id3(None, True)), counters)
        for k, frame in enumerate(frames):
            out += packets(AUDIO_PID, pes(0xC0, pts + k * 1024 * 90000 // 48000, frame), counters)
        return out

    def title(self, sent):
        second = sent % len(self.mp3) / len(self.mp3) * LOOP_SECONDS
        return "Stub ad break" if AD_START <= second < AD_END else "Stub game"


MASTER = """#EXTM3U
#EXT-X-VERSION:4
#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="audio",LANGUAGE="en",NAME="English",DEFAULT=YES,AUTOSELECT=YES,CHANNELS="2",URI="aac.m3u8"
#EXT-X-STREAM-INF:BANDWIDTH=1098000,CODECS="mp4a.40.2,avc1.64001E",RESOLUTION=640x360,AUDIO="audio"
video_lo.m3u8
#EXT-X-STREAM-INF:BANDWIDTH=7686000,CODECS="mp4a.40.2,avc1.640028",RESOLUTION=1920x1080,AUDIO="audio"
video_hi.m3u8
"""


class Handler(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.0"

    def log_message(self, *args):
        pass

    def reply(self, body, content_type):
        self.send_response(200)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        stream = self.server.stream
        path = urllib.parse.urlparse(self.path).path
        if path == "/icy.mp3":
            self.icy()
            return
        if path == "/hls/master.m3u8":
            log(f"GET {path} -> 200")
            self.reply(MASTER.encode(), "application/vnd.apple.mpegurl")
            return
        if path in ("/hls/aac.m3u8", "/hls/ts.m3u8"):
            text = stream.playlist(path[5:-5])
            log(f"GET {path} -> 200, segments {stream.published().start} to {stream.published().stop - 1}")
            self.reply(text.encode(), "application/vnd.apple.mpegurl")
            return
        name = path.removeprefix("/hls/seg/")
        sequence, _, suffix = name.partition(".")
        if path.startswith("/hls/seg/") and sequence.isdigit() and suffix in ("aac", "ts") \
                and int(sequence) in stream.published():
            log(f"GET {path} -> 200 ({LOOP[int(sequence) % len(LOOP)]})")
            self.reply(stream.segment(int(sequence), suffix), "audio/aac" if suffix == "aac" else "video/MP2T")
            return
        log(f"GET {path} -> 404")
        self.send_error(404)

    def icy(self):
        stream = self.server.stream
        wants_metadata = self.headers.get("Icy-MetaData") == "1"
        log(f"GET /icy.mp3 -> 200 streaming, Icy-MetaData {'1' if wants_metadata else 'absent'}")
        self.send_response(200)
        self.send_header("Content-Type", "audio/mpeg")
        self.send_header("icy-name", "Stub radio")
        self.send_header("icy-br", "128")
        if wants_metadata:
            self.send_header("icy-metaint", str(METAINT))
        self.end_headers()
        started = time.monotonic()
        sent = 0
        blocks = 0
        last = None
        try:
            while True:
                at = sent % len(stream.mp3)
                chunk = stream.mp3[at:at + METAINT]
                if len(chunk) < METAINT:
                    chunk += stream.mp3[:METAINT - len(chunk)]
                self.wfile.write(chunk)
                sent += METAINT
                if wants_metadata:
                    title = stream.title(sent)
                    blocks += 1
                    if title != last or blocks % 10 == 0:
                        text = f"StreamTitle='{title}';".encode()
                        text += b"\0" * (-len(text) % 16)
                        self.wfile.write(bytes([len(text) // 16]) + text)
                        last = title
                    else:
                        self.wfile.write(b"\0")
                # Two seconds of head start, then real time, like a station's burst on connect.
                ahead = sent / MP3_BYTES_PER_SECOND - (time.monotonic() - started) - 2
                if ahead > 0:
                    time.sleep(ahead)
        except OSError:
            log(f"icy listener went away after {sent / MP3_BYTES_PER_SECOND:.0f}s of audio")


class Server(http.server.ThreadingHTTPServer):
    daemon_threads = True


if __name__ == "__main__":
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8098
    with tempfile.TemporaryDirectory() as folder:
        frames, mp3 = make_audio(pathlib.Path(folder))
    server = Server(("127.0.0.1", port), Handler)
    server.stream = Stream(frames, mp3)
    log(f"ad stub on http://127.0.0.1:{port}: /icy.mp3, /hls/master.m3u8, /hls/aac.m3u8, /hls/ts.m3u8")
    server.serve_forever()
