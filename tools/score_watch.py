"""Watches one broadcast's game result in the content API, to see how it changes while on air.

What it measures, before any live refresh of scores is built: does an item's game.result change
while its game is on air, how often, and does the API answer 304 to If-None-Match for one item.
Run it during a live game, with the contentUid of that game's broadcast:

    python tools/score_watch.py <contentUid>                 # one request a minute for 30 minutes
    python tools/score_watch.py <contentUid> --minutes 90
    python tools/score_watch.py <contentUid> --interval 120  # 60 seconds is the least it accepts

It asks for /content/<contentUid>?includeParentContent=1, the request the app's player page makes,
at most once per --interval, and sends If-None-Match with the last ETag it was given. Every request
prints one line: time, status, bytes received, ETag, then the game's result fields and any field
named like a clock or a period. A line that starts with "*" has a field that changed since the
last body, and the changed value carries a "*" too. A 304 has no body, so it shows the last fields.
Errors and other statuses are printed and the watch goes on; Ctrl+C ends it early.

--base points it at another host, such as a local stub. Without it, it asks the real API.
Standard library only.
"""

import argparse
import collections
import gzip
import http.client
import json
import math
import re
import time
import urllib.parse
import zlib

API ="https://orange-content-api-staging.sidearmsports.com"
MIN_INTERVAL = 60  # seconds

# Names that may carry a game clock or period, matched anywhere in a field's path so that
# game.clock.minutes counts too. None was in the saved responses, which were not taken during a
# game; game.status (seen as "A" and "O") is the one that matches there.
CLOCK_LIKE = re.compile(r"clock|period|quarter|half|inning|elapsed|remaining|situation|status", re.IGNORECASE)

# Other content items carried inside this one. Their fields are not this game's.
OTHER_ITEMS = {"parentContent", "alternates"}


def interval_seconds(text: str) -> int:
    seconds = int(text)
    if seconds < MIN_INTERVAL:
        raise argparse.ArgumentTypeError(f"{seconds} s is under the minimum of {MIN_INTERVAL} s")
    return seconds


def positive_minutes(text: str) -> float:
    minutes = float(text)
    if not (math.isfinite(minutes) and minutes > 0):
        raise argparse.ArgumentTypeError("must be a number more than 0")
    return minutes


def base_url(text: str) -> str:
    base = urllib.parse.urlsplit(text)
    if base.scheme not in ("http", "https") or not base.netloc:
        raise argparse.ArgumentTypeError(f"{text!r} is not an http or https URL with a host")
    return text


def leaves(value, path=""):
    """Every scalar in [value], with its path such as "game.result.teamScore"."""
    if isinstance(value, dict):
        for key, child in value.items():
            if key not in OTHER_ITEMS:
                yield from leaves(child, f"{path}.{key}" if path else key)
    elif isinstance(value, list):
        for index, child in enumerate(value):
            yield from leaves(child, f"{path}[{index}]")
    else:
        yield path, value


def watched_fields(item: dict) -> dict[str, str]:
    """The game's result fields as the API sends them, then every other field named like a clock or period."""
    game = item.get("game")
    if not isinstance(game, dict):
        return {"game": json.dumps(game)}
    result = game.get("result")
    if isinstance(result, dict):
        fields = {f"result.{key}": json.dumps(value) for key, value in result.items()}
    else:
        fields = {"result": json.dumps(result)}
    for path, value in leaves(item):
        if not path.startswith("game.result") and CLOCK_LIKE.search(path):
            fields[path] = json.dumps(value)
    return fields


def fetch(base: urllib.parse.SplitResult, path: str, etag: str | None) -> http.client.HTTPResponse:
    """One GET on its own connection, read to the end. Any status comes back; only the network raises."""
    kind = http.client.HTTPSConnection if base.scheme == "https" else http.client.HTTPConnection
    connection = kind(base.netloc, timeout=30)
    headers = {"Accept": "application/json", "Accept-Encoding": "gzip"}
    if etag is not None:
        headers["If-None-Match"] = etag
    try:
        connection.request("GET", path, headers=headers)
        response = connection.getresponse()
        response.body = response.read()
        return response
    finally:
        connection.close()


def stamp() -> str:
    return time.strftime("%H:%M:%S")


def show(fields: dict[str, str], previous: dict[str, str] | None) -> tuple[bool, str]:
    """Whether a field differs from [previous], and the fields as printed, changed ones marked."""
    if previous is None:
        return False, " ".join(f"{path}={value}" for path, value in fields.items())
    changed = {path for path in fields.keys() | previous.keys() if fields.get(path) != previous.get(path)}
    shown = [f"{path}={value}{'*' if path in changed else ''}" for path, value in fields.items()]
    shown += [f"{path}=gone*" for path in previous if path not in fields]
    return bool(changed), " ".join(shown)


def watch(content_uid: str, base_url: str, minutes: float, interval: int):
    base = urllib.parse.urlsplit(base_url)
    path = f"{base.path.rstrip('/')}/content/{urllib.parse.quote(content_uid, safe=':')}?includeParentContent=1"
    total = math.ceil(minutes * 60 / interval)
    print(f"GET {base.scheme}://{base.netloc}{path}", flush=True)
    print(f"{total} requests, one every {interval} s, for {minutes:g} min", flush=True)
    print(f"  {'time':<8}  {'status':<6}  {'bytes':>6}  {'ETag':<40}  fields", flush=True)

    etag = None  # the ETag of the body [fields] came from, sent as If-None-Match
    fields = None  # the fields of the last body that was one item
    statuses = collections.Counter()
    changes = 0
    next_at = time.monotonic()
    try:
        for _ in range(total):
            time.sleep(max(0.0, next_at - time.monotonic()))
            next_at = time.monotonic() + interval
            sent = etag
            try:
                response = fetch(base, path, sent)
            except (OSError, http.client.HTTPException) as error:
                statuses["error"] += 1
                print(f"  {stamp():<8}  {'error':<6}  {'':>6}  {'':<40}  {type(error).__name__}: {error}", flush=True)
                continue
            statuses[response.status] += 1
            given = response.headers.get("ETag")
            notes = []
            changed = False
            if response.status == 304:
                etag = given or etag
                shown = show(fields, None)[1] if fields is not None else ""
                notes.append("not modified")
            elif response.status == 200:
                if sent is not None and given == sent:
                    notes.append("200 with the ETag it was sent")
                try:
                    body = gzip.decompress(response.body) if response.headers.get("Content-Encoding") == "gzip" else response.body
                    item = json.loads(body)
                except (OSError, EOFError, zlib.error, ValueError) as error:
                    item = None
                    notes.append(f"body not read: {type(error).__name__}: {error}")
                if isinstance(item, dict):
                    now = watched_fields(item)
                    changed, shown = show(now, fields)
                    fields = now
                    # Only with the fields it belongs to, so a later 304 shows what that ETag stands for.
                    etag = given
                else:
                    shown = ""
                    if item is not None:
                        notes.append("body is not one item")
            else:
                shown = ""
            changes += changed
            mark = "*" if changed else " "
            parts = [f"{mark} {stamp():<8}  {response.status:<6}  {len(response.body):>6}  {given or '-':<40}", shown]
            if notes:
                parts.append(f"({'; '.join(notes)})")
            print("  ".join(part for part in parts if part).rstrip(), flush=True)
    except KeyboardInterrupt:
        print("stopped", flush=True)
    counted = ", ".join(f"{status} x{count}" for status, count in statuses.items())
    print(f"{sum(statuses.values())} requests ({counted}); fields changed on {changes} of them", flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Watch one item's game result in the content API.")
    parser.add_argument("content_uid", help="the broadcast's contentUid, for example libertyuni:allaccess-Live-772")
    parser.add_argument("--minutes", type=positive_minutes, default=30, help="how long to watch (default 30)")
    parser.add_argument("--interval", type=interval_seconds, default=MIN_INTERVAL, help=f"seconds between requests, at least {MIN_INTERVAL} (default {MIN_INTERVAL})")
    parser.add_argument("--base", type=base_url, default=API, help=f"API base URL (default {API})")
    arguments = parser.parse_args()
    watch(arguments.content_uid, arguments.base, arguments.minutes, arguments.interval)
