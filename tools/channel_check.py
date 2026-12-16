"""Find streams that would play in one ear: record each one briefly and measure the level of each channel.

    python tools/channel_check.py [URL ...] [--seconds 60] [--out DIR]

With no URL, checks every broadcast on air now: asks the content API for today's live broadcasts, as the
app's Live list does with no filter, keeps those whose window (publishDate to expireDate) holds the
present, and takes the stream the app would play (HLSDVR, then MobileH264, then mp3). A URL given or
listed twice is checked once.

Streams are recorded one after another, each over one connection as a listener's would be, by
ad_watch.py's recorder: Icecast-style streams with their ICY metadata taken out, HLS from its audio-only
rendition. Each recording is then measured with ffmpeg's astats filter. Verdicts:
    mono       one channel, which Android plays in both ears
    both ears  two channels, neither far below the other
    ONE EAR    two channels, one of them silent or at least ONE_SIDED_DB below the other
    silent     the louder channel is below SILENT_DB, so nothing can be told (a pause, or off air)
A recording whose audio format changes partway is measured per part, each with its own verdict.

Writes into the output directory (default channel_check-<date>-<time>):
    summary.txt    one line per stream: verdict, each channel's RMS level, name and URL
    <n>/           each stream's events.log and audio, as ad_watch.py writes them
Ctrl+C stops the run; the streams already measured are still written to summary.txt.
Needs Python 3.11 and ffmpeg on PATH.
"""

import argparse
import datetime
import json
import pathlib
import re
import shutil
import subprocess
import sys
import time
import traceback
import urllib.parse

import ad_watch

API = "https://orange-content-api-staging.sidearmsports.com/content"
PREFERRED_STREAMS = ("HLSDVR", "MobileH264", "mp3")  # the app's order: preferredStream in ContentModels.kt
TODAY_SINCE = datetime.timedelta(hours=12)  # as liveAndUpcomingRequest in ScheduleRequests.kt
TAKE = 200
ONE_SIDED_DB = 20.0  # a choice, not a standard: a channel this far below the other counts as missing
SILENT_DB = -60.0
ASTATS_LINE = re.compile(r"^\[Parsed_astats_\d+ @ [^\]]+\] (Channel|RMS level dB): (\S+)$", re.MULTILINE)


def iso(moment):
    return moment.strftime("%Y-%m-%dT%H:%M:%SZ")


def instant(text):
    return datetime.datetime.fromisoformat(text.replace("Z", "+00:00")) if text else None


def stream_of(item):
    formats = item.get("playbackFormats") or {}
    return next((formats[key] for key in PREFERRED_STREAMS if (formats.get(key) or "").startswith("http")), None)


def on_air(now):
    """(name, stream URL) of each broadcast whose window holds now, each URL once."""
    hour = now.replace(minute=0, second=0, microsecond=0)
    query = urllib.parse.urlencode({
        "includeParentContent": "1", "type": "av", "streamType": "audio", "order": "publishDate",
        "orderDirection": "ASC", "isLive": "true", "dateAfter": iso(hour - TODAY_SINCE),
        "dateBefore": iso(hour + datetime.timedelta(hours=1)), "take": str(TAKE), "contexts": "",
    })
    with ad_watch.open_url(f"{API}?{query}", {"Accept": "application/json"}) as response:
        items = json.load(response)
    if len(items) >= TAKE:
        print(f"The API returned a full page of {TAKE}: broadcasts after the last of them are not checked.")
    streams = {}
    for item in items:
        url, closes = stream_of(item), instant(item.get("expireDate"))
        if url and instant(item["publishDate"]) <= now and (closes is None or now < closes):
            schools = ", ".join(source["name"] for source in item.get("sources") or [])
            streams.setdefault(url, f"{schools}: {item.get('title') or item['contentUid']}")
    return [(name, url) for url, name in streams.items()]


def channel_levels(path):
    """Each channel's RMS level in dB, one list per part: ffmpeg starts the filter again where the format changes."""
    run = subprocess.run(["ffmpeg", "-hide_banner", "-nostats", "-i", str(path), "-af",
                          "astats=measure_overall=none:measure_perchannel=RMS_level", "-f", "null", "-"],
                         capture_output=True, encoding="utf-8", errors="replace")
    parts = []
    for name, value in ASTATS_LINE.findall(run.stderr):
        if name == "Channel" and value == "1":
            parts.append([])
        elif name != "Channel" and parts:
            parts[-1].append(float(value))
    if run.returncode != 0 or not parts or not all(parts):
        raise ad_watch.MeasureFailed(f"ffmpeg could not measure {path.name}: {run.stderr.strip()[-300:]}")
    return parts


def verdict(levels):
    if len(levels) == 1:
        return "mono"
    if max(levels) < SILENT_DB:
        return "silent"
    if len(levels) == 2 and max(levels) - min(levels) >= ONE_SIDED_DB:
        return "ONE EAR"
    return "both ears" if len(levels) == 2 else f"{len(levels)} channels"


def levels_text(levels):
    if len(levels) == 1:
        return f"{levels[0]:.1f} dB"
    names = ("L", "R") if len(levels) == 2 else [str(n) for n in range(1, len(levels) + 1)]
    return " / ".join(f"{name} {level:.1f}" for name, level in zip(names, levels)) + " dB"


def check(name, url, folder, seconds):
    """The summary line of url, recorded into folder for seconds and measured. name is None for a URL given."""
    shown = f"{name}  {url}" if name else url
    folder.mkdir()
    rec = ad_watch.Recording(folder, url, echo=False)
    try:
        ad_watch.record(url, rec, time.monotonic() + seconds)
    except ad_watch.CouldNotOpen as error:
        return f"{'NOT READ':<10} {shown}  ({error})"
    except ad_watch.Unsupported as error:
        rec.stop(str(error))
    except Exception as error:
        # A bug must not cost the other streams: log it, and measure what was recorded.
        rec.stop(f"recording failed: {error!r}")
        traceback.print_exc()
    finally:
        rec.close()
    stopped = "" if rec.stop_reason == "time limit reached" else f"  (stopped: {rec.stop_reason})"
    if rec.audio_path is None or rec.audio_path.stat().st_size == 0:
        return f"{'NO AUDIO':<10} {shown}{stopped}"
    try:
        parts = channel_levels(rec.audio_path)
    except ad_watch.MeasureFailed as error:
        return f"{'UNREAD':<10} {shown}  ({error}){stopped}"
    verdicts = " then ".join(verdict(levels) for levels in parts)
    levels = " then ".join(levels_text(levels) for levels in parts)
    return f"{verdicts:<10} {levels}  {shown}{stopped}"


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("urls", nargs="*", metavar="URL", help="streams to check (default: every broadcast on air now)")
    parser.add_argument("--seconds", type=float, default=60, help="how long to record each stream (default 60)")
    parser.add_argument("--out", type=pathlib.Path, help="output directory (default channel_check-<date>-<time>)")
    args = parser.parse_args()
    if args.seconds <= 0:
        parser.error("--seconds must be more than 0")
    if shutil.which("ffmpeg") is None:
        parser.error("ffmpeg is not on PATH; the measurement needs it")
    sys.stdout.reconfigure(errors="backslashreplace")
    started = datetime.datetime.now(datetime.timezone.utc)
    streams = [(None, url) for url in dict.fromkeys(args.urls)] or on_air(started)
    if not streams:
        raise SystemExit("Nothing is on air now. Pass stream URLs to check those instead.")
    folder = args.out or pathlib.Path(time.strftime("channel_check-%Y%m%d-%H%M%S"))
    folder.mkdir(parents=True)
    lines = [f"channel_check {iso(started)}, {args.seconds:g} s of each stream. ONE EAR: one channel silent "
             f"or at least {ONE_SIDED_DB:g} dB below the other. Silent: below {SILENT_DB:g} dB.", ""]
    try:
        for n, (name, url) in enumerate(streams, start=1):
            print(f"[{n}/{len(streams)}] {args.seconds:g} s of {name or url}", flush=True)
            line = check(name, url, folder / f"{n:02d}", args.seconds)
            print("    " + line, flush=True)
            lines.append(f"{n:02d}  {line}")
    except KeyboardInterrupt:
        lines.append(f"Stopped by Ctrl+C after {len(lines) - 2} of {len(streams)} streams.")
    finally:
        (folder / "summary.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")
        print(f"\nWritten to {folder / 'summary.txt'}")


if __name__ == "__main__":
    main()
