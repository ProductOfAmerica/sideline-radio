# /// script
# requires-python = ">=3.11"
# dependencies = ["faster-whisper>=1.2,<2"]
# ///
"""Measures whether a live score shows before the listener hears the play.

    uv run tools/score_sync.py --list                  # games on air now that the feed has
    uv run tools/score_sync.py                         # up to four of them, for 20 minutes
    uv run tools/score_sync.py --minutes 40 --games 6 [UID ...]
    uv run tools/score_sync.py --report DIR            # report a recording again; delete words.json to transcribe anew

For each game it records, at once and on one clock: the live score feed's changes as the app's socket gets
them, and the broadcast's stream as one listener would get it (ad_watch.py's recorder), with when each
piece of audio arrived. After recording, the audio is transcribed with faster-whisper, which uv installs
into an environment of its own; the model is downloaded once, into the Hugging Face cache.

The report plays each recording through a model of the app's player (it starts with 1 s held, 2 s after it
ran dry, and measures how far it is behind the newest audio as EarLagMeter does) and prints for each score
change:
    today    the audio playing when the app shows the change now: as soon as it arrives
    design   the audio playing when the app shows it once the audio that was newest at its arrival is heard
    call     found in the transcript: the first time the new score is said, from 30 s before "today" to 120 s
             after it, and the last scoring word in the 20 s before that
with the words from 30 s before "today" to 30 s past the latest of those three, each line starting with its
seconds from "today". A positive "early by" means the score showed before the words were heard. The call found
is a guess: read the words.

A game on two topics (football) is read from the first current one, as the app reads it. What a checkpoint and
its replay bring, after a reconnect or a missed message, happened earlier than it arrived: it is not measured,
and the report says where.

The model of the player is not ExoPlayer: expect about a second of error, and more on a poor connection.
The PC's arrivals stand for the phone's.

Writes into the output directory (default score_sync-<date>-<time>):
    games.json        the games, their broadcasts and streams
    feed.jsonl        each change of a game's score, clock or phase, with when it arrived
    report.txt        what was printed
    <n>/              each stream's events.log and audio (ad_watch.py), arrivals.jsonl and words.json
Ctrl+C ends the recording early; what was recorded is reported. Needs Python 3.11, ffmpeg and uv.
"""

import argparse
import base64
import datetime
import json
import math
import pathlib
import re
import shutil
import statistics
import subprocess
import sys
import threading
import time
import traceback
import urllib.parse
import zlib

import ad_watch
import channel_check
import fastcast_capture

# The scoreboard topics by sport, as Topics.kt has them.
TOPICS = {
    "mbball": ["scoreboard-basketball-mens-college-basketball-50"],
    "wbball": ["scoreboard-basketball-womens-college-basketball-50"],
    "football": ["scoreboard-football-college-football-80", "scoreboard-football-college-football-81"],
    "mhockey": ["scoreboard-hockey-mens-college-hockey"],
    "whockey": ["scoreboard-hockey-womens-college-hockey"],
}
START_WINDOW = datetime.timedelta(hours=1)  # as GameMatch.kt
RANK = re.compile(r"^(?:(?:#|\()\S+|no\.? \d+\S*|\d+/\d+|\d+-seed) ")  # "No. 6 Duke", "#14/15 UCLA"
MAX_MINUTES = 45

# The app's player and its measure of itself: DefaultLoadControl's two thresholds, then EarLagMeter's three times.
START_HELD = 1.0
RESTART_HELD = 2.0
SAMPLE = 1.0
SETTLE = 8.0
SPAN = 30.0
STEP = 0.1

STOPPING = threading.Event()  # set to end the recording before its time

SCORING_WORDS = re.compile(
    r"^(score[sd]?|good|bucket|basket|three|triple|layup|dunks?|jumper|jams?|hits?|drills?|drains?|buries|"
    r"buried|knocks|makes?|touchdown|goal)$")
NUMBER_WORDS = {word: value for value, word in enumerate(
    "zero one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen sixteen "
    "seventeen eighteen nineteen".split())}
TENS = {word: 20 + 10 * value for value, word in enumerate(
    "twenty thirty forty fifty sixty seventy eighty ninety".split())}


def log(text):
    print(f"{time.strftime('%H:%M:%S')} {text}", flush=True)


class Stopped(Exception):
    """A recording is to end now."""


# The feed.

class Feed:
    """The topics wanted, followed over one socket as the app follows them: a checkpoint, then each change in order."""

    def __init__(self, topics):
        self.topics = topics
        self.events = {topic: {} for topic in topics}  # topic -> uid -> the event's JSON
        self.mids = {}  # topic -> the last message applied
        self.current = set()
        self.tracked = set()
        self.seen = {}  # uid -> the last state written for it
        self.changes = []
        self.file = None
        self.socket = None
        self.sid = None

    def connect(self):
        host = json.loads(fastcast_capture.get(fastcast_capture.HOST_URL, fastcast_capture.HEADERS))
        path = f"{fastcast_capture.SOCKET_PATH}?TrafficManager-Token={urllib.parse.quote(host['token'], safe='')}"
        self.socket = fastcast_capture.WebSocket(host["ip"], int(host["securePort"]), path, fastcast_capture.HEADERS)
        self.mids.clear()
        self.current.clear()
        self.send(op="C")

    def send(self, **message):
        self.socket.send_text(json.dumps(message, separators=(",", ":")))

    def read(self):
        """Takes one message, stamped as it came."""
        text = self.socket.receive(lambda _: None)
        at = time.monotonic()
        if text is None:
            raise OSError("the feed closed the connection")
        message = json.loads(text)
        op, topic = message.get("op"), message.get("tc")
        if op == "C":
            self.sid = message["sid"]
            for wanted in self.topics:
                self.send(op="S", sid=self.sid, tc=wanted)
        elif op == "H" and topic in self.events:
            body = json.loads(fastcast_capture.get(message["pl"], fastcast_capture.HEADERS))
            self.events[topic] = {event["uid"]: event for event in body["events"]}
            self.mids[topic] = message["mid"]
            self.current.add(topic)
            self.note(topic, time.monotonic(), replayed=True)
        elif op in ("R", "P", "I") and topic in self.mids:
            if message["mid"] != self.mids[topic] + 1:
                log(f"feed: {topic} missed a message, subscribing again")
                del self.mids[topic]
                self.current.discard(topic)
                self.send(op="S", sid=self.sid, tc=topic)
                return
            self.mids[topic] = message["mid"]
            if op != "I":
                self.apply(topic, message["pl"])
                self.note(topic, at, replayed=op == "R")

    def apply(self, topic, payload):
        wrapped = json.loads(payload)
        ops = wrapped["pl"]
        if wrapped["~c"] == 1:
            ops = json.loads(zlib.decompress(base64.b64decode(ops + "=" * (-len(ops) % 4))))
        events = self.events[topic]
        for op in ops:
            # RFC 6902 over the events by uid, as FeedTree.kt applies it: "/" alone splits a path.
            if op["op"] in ("copy", "move"):
                source = op["from"].split("/")
                value = lookup(events, source)
                if op["op"] == "move":
                    change(events, "remove", source, None)
                change(events, "add", op["path"].split("/"), value)
            else:
                change(events, op["op"], op["path"].split("/"), op.get("value"))

    def source(self, uid):
        """The topic a game is read from: the first current one holding it, in the app's order; None for none."""
        return next((topic for topic in self.topics if topic in self.current and uid in self.events[topic]), None)

    def note(self, topic, at, replayed=False):
        for uid, event in self.events[topic].items():
            if uid not in self.tracked or self.source(uid) != topic:
                continue
            state = game_state(event)
            if state != self.seen.get(uid):
                self.seen[uid] = state
                wall = datetime.datetime.now().isoformat(timespec="milliseconds")
                row = {"at": at, "wall": wall, "uid": uid, "replayed": replayed, **state}
                self.changes.append(row)
                if self.file is not None:
                    self.file.write(json.dumps(row) + "\n")
                    self.file.flush()

    def track(self, uids, path):
        """From now on, writes each change of these games to path, their state now first."""
        self.tracked = set(uids)
        self.file = open(path, "w", encoding="utf-8")
        for topic in self.topics:
            self.note(topic, time.monotonic())

    def follow(self, deadline):
        while time.monotonic() < deadline and not STOPPING.is_set():
            try:
                if self.socket is None:
                    self.connect()
                self.read()
            except Exception as error:
                log(f"feed: {error!r}, connecting again")
                self.socket = None
                time.sleep(2)

    def wait_current(self, seconds=30):
        deadline = time.monotonic() + seconds
        self.connect()
        while self.current != set(self.topics) and time.monotonic() < deadline:
            self.read()
        missing = set(self.topics) - self.current
        if missing:
            log(f"feed: no checkpoint for {', '.join(sorted(missing))}")


def walk(node, key):
    return node[int(key)] if isinstance(node, list) else node[key]


def lookup(events, path):
    node = events
    for key in path:
        node = walk(node, key)
    return json.loads(json.dumps(node))


def change(events, op, path, value):
    parent = events
    for key in path[:-1]:
        parent = walk(parent, key)
    key = path[-1]
    if isinstance(parent, list):
        index = len(parent) if key == "-" else int(key)
        if op == "add":
            parent.insert(index, value)
        elif op == "remove":
            parent.pop(index)
        else:
            parent[index] = value
    elif op == "remove":
        parent.pop(key, None)
    else:
        parent[key] = value


def game_state(event):
    competitors = event["competitions"][0]["competitors"]
    status = event["status"]["type"]
    return {
        "state": status["state"],
        "detail": status["shortDetail"],
        "teams": [team["team"]["location"] for team in competitors],
        "scores": [str(team.get("score", "0")) for team in competitors],
    }


# Which broadcasts have a game in the feed.

def on_air():
    """The content API's broadcasts whose window holds now, asked as channel_check.py asks."""
    now = datetime.datetime.now(datetime.timezone.utc)
    hour = now.replace(minute=0, second=0, microsecond=0)
    query = urllib.parse.urlencode({
        "includeParentContent": "1", "type": "av", "streamType": "audio", "order": "publishDate",
        "orderDirection": "ASC", "isLive": "true", "dateAfter": channel_check.iso(hour - channel_check.TODAY_SINCE),
        "dateBefore": channel_check.iso(hour + datetime.timedelta(hours=1)), "take": str(channel_check.TAKE),
        "contexts": "",
    })
    with ad_watch.open_url(f"{channel_check.API}?{query}", {"Accept": "application/json"}) as response:
        items = json.load(response)
    opened = []
    for item in items:
        closes = channel_check.instant(item.get("expireDate"))
        if channel_check.instant(item["publishDate"]) <= now and (closes is None or now < closes):
            opened.append(item)
    return opened


def bare(name):
    text = RANK.sub("", (name or "").lower())
    text = re.sub(r"[^a-z0-9 ]", " ", text)
    text = re.sub(r"\b(university of|university|college|the)\b", " ", text)
    return " ".join(text.split())


def names(name, team):
    """2 when name is the team's, 1 when it only begins with its location, else 0."""
    given = bare(name)
    if not given:
        return 0
    if given in (bare(team.get("location")), bare(team.get("shortDisplayName")), bare(team.get("abbreviation"))):
        return 2
    return 1 if given.startswith(bare(team.get("location")) + " ") else 0


def match(item, events):
    """The uid of the one event this broadcast names within START_WINDOW of its start: by both its names, or by one
    with the same start. Without the app's alias table, so it finds fewer games than the app does."""
    game = item.get("game") or {}
    start = channel_check.instant((game.get("dateInfo") or {}).get("startDateTime"))
    school = (game.get("school") or {}).get("name")
    opponent = (game.get("opponent") or {}).get("name")
    if start is None or opponent is None:
        return None
    fits = []
    for uid, event in events.items():
        began = channel_check.instant(event["date"])
        if abs(began - start) > START_WINDOW:
            continue
        first, second = (team["team"] for team in event["competitions"][0]["competitors"])
        pairs = ((names(school, first), names(opponent, second)), (names(school, second), names(opponent, first)))
        fit = max(10 + a + b if a and b else (max(a, b) if began == start and max(a, b) == 2 else 0) for a, b in pairs)
        if fit:
            fits.append((fit, uid))
    best = max(fits, default=(0, None))
    return best[1] if [fit for fit, _ in fits].count(best[0]) == 1 else None


def games_on_air(feed, items):
    """One broadcast for each game the feed holds and has not ended: in play first, then by start."""
    games = {}
    for item in items:
        sport = (item.get("game") or {}).get("sportGlobalShortname")
        url = channel_check.stream_of(item)
        if sport not in TOPICS or url is None:
            continue
        # The last one written wins, so the app's first topic goes last.
        events = {uid: event for topic in reversed(TOPICS[sport]) if topic in feed.current
                  for uid, event in feed.events[topic].items()}
        uid = match(item, events)
        if uid is None:
            continue
        state = game_state(events[uid])
        if state["state"] != "post" and uid not in games:
            games[uid] = {"uid": uid, "item": item["contentUid"], "title": item.get("title"), "url": url,
                          "teams": state["teams"], "state": state["state"], "detail": state["detail"]}
    return sorted(games.values(), key=lambda game: game["state"] != "in")


# The streams.

class Timed(ad_watch.Recording):
    """A recording that keeps when each piece of its audio arrived, as seconds of audio received by then."""

    def __init__(self, folder, url):
        super().__init__(folder, url, echo=False)
        self.clock = ad_watch.AudioClock()
        self.segments = 0.0
        self.arrivals = open(folder / "arrivals.jsonl", "w", encoding="utf-8")

    def write(self, data, suffix):
        # The one thing every kind of recording does again and again, so where a thread can be ended.
        if STOPPING.is_set():
            raise Stopped
        super().write(data, suffix)
        if suffix == "ts":
            self.segments += ad_watch.inspect_ts(data).seconds or 0.0
            self.note(self.segments)
        else:
            self.clock.feed(data)
            self.note(self.clock.seconds)

    def marker(self, offset, kind, text, began_before=False):
        super().marker(offset, kind, text, began_before)
        if kind == "connection" and text.startswith("reconnected"):
            self.note(self.clock.seconds, reconnected=True)

    def note(self, seconds, reconnected=False):
        self.arrivals.write(json.dumps({"at": time.monotonic(), "seconds": seconds, "reconnected": reconnected}) + "\n")
        self.arrivals.flush()


def record(game, folder, deadline):
    folder.mkdir()
    rec = Timed(folder, game["url"])
    try:
        ad_watch.record(game["url"], rec, deadline)
    except (ad_watch.CouldNotOpen, ad_watch.Unsupported) as error:
        rec.stop(str(error))
    except Stopped:
        rec.stop("stopped early")
    except Exception as error:
        rec.stop(f"recording failed: {error!r}")
        traceback.print_exc()
    finally:
        rec.close()
        rec.arrivals.close()
        log(f"{folder.name}: recording over, {rec.stop_reason}")


# The app's player, modelled.

class Meter:
    """EarLagMeter: the most seen in the last SPAN, rounded up to a second; None until SETTLE has been sampled."""

    def __init__(self):
        self.reset()

    def reset(self):
        self.first, self.samples = None, []

    def read(self, at, lag):
        self.first = at if self.first is None else self.first
        self.samples = [(when, value) for when, value in self.samples if when >= at - SPAN] + [(at, lag)]
        return math.ceil(max(value for _, value in self.samples) - 1e-6) if at - self.first >= SETTLE else None


def play(arrivals):
    """(time, audio position, lag as the app knows it or None, playing) each STEP from the first audio on."""
    at, position, received, playing, started, next_sample, lag = arrivals[0]["at"], 0.0, 0.0, False, False, 0.0, None
    meter, i, steps = Meter(), 0, []
    while i < len(arrivals) or playing:
        while i < len(arrivals) and arrivals[i]["at"] <= at:
            received = arrivals[i]["seconds"]
            if arrivals[i]["reconnected"]:
                # A new item to the player: it plays what the new connection sends.
                position, playing, lag = received, False, None
                meter.reset()
            i += 1
        if not playing and received - position >= (RESTART_HELD if started else START_HELD):
            playing, started, next_sample = True, True, at + SAMPLE
            meter.reset()
        elif playing and received - position < STEP:
            playing, lag = False, None
            meter.reset()
        if playing and at >= next_sample:
            lag = meter.read(at, received - position)
            next_sample += SAMPLE
        steps.append((at, position, lag, playing))
        if playing:
            position = min(position + STEP, received)
        at += STEP
    return steps


def shows(steps, arrived):
    """(position today, position with the design, the lag then) for a change that arrived then; None where never."""
    today = design = used = None
    for at, position, lag, playing in steps:
        if at < arrived:
            continue
        if today is None and playing:
            today = position
        if lag is not None and at - arrived >= lag:
            design, used = position, lag
            break
    return today, design, used


# The transcript.

def transcribe(folder, model_name):
    """[(start, word)] of the recording in folder, kept in words.json."""
    saved = folder / "words.json"
    if saved.exists():
        return json.loads(saved.read_text(encoding="utf-8"))
    # Imported here, so that --list loads neither.
    import numpy
    from faster_whisper import WhisperModel
    # Decoded by ffmpeg, not by faster-whisper's PyAV, whose newer releases it cannot open a file with.
    decoded = subprocess.run(["ffmpeg", "-hide_banner", "-loglevel", "fatal", "-i", str(next(folder.glob("audio.*"))),
                              "-ac", "1", "-ar", "16000", "-f", "f32le", "-"], capture_output=True, check=True)
    samples = numpy.frombuffer(decoded.stdout, numpy.float32)
    log(f"{folder.name}: transcribing {len(samples) / 16000:.0f} s with {model_name}")
    model = WhisperModel(model_name, device="cpu", compute_type="int8")
    segments, _ = model.transcribe(samples, language="en", word_timestamps=True, vad_filter=True,
                                   condition_on_previous_text=False)
    words = [[word.start, word.word.strip()] for segment in segments for word in segment.words or []]
    log(f"{folder.name}: {len(words)} words")
    saved.write_text(json.dumps(words), encoding="utf-8")
    return words


def numbers(words):
    """(index of the word, number) for each number said, "54-50" and "fifty four" among them."""
    found, i = [], 0
    while i < len(words):
        parts = re.findall(r"\d+|[a-z]+", words[i][1].lower())
        following = re.sub(r"[^a-z]", "", words[i + 1][1].lower()) if i + 1 < len(words) else ""
        if len(parts) == 1 and parts[0] in TENS and NUMBER_WORDS.get(following, 0) in range(1, 10):
            found.append((i, TENS[parts[0]] + NUMBER_WORDS[following]))
            i += 2
            continue
        for part in parts:
            if part.isdigit():
                found.append((i, int(part)))
            elif part in TENS:
                found.append((i, TENS[part]))
            elif part in NUMBER_WORDS:
                found.append((i, NUMBER_WORDS[part]))
        i += 1
    return found


def score_said(words, scores, around):
    """When the new score is first said within two minutes of around: both numbers within eight words."""
    said = [(i, n) for i, n in numbers(words) if around - 30 <= words[i][0] <= around + 120]
    first, second = (int(score) for score in scores)
    for k, (i, n) in enumerate(said):
        rest = [m for j, m in said[k + 1:] if j - i <= 8]
        if (n == first and second in rest) or (n == second and first in rest):
            return words[i][0]
    return None


def scoring_word(words, before):
    hits = [(start, word) for start, word in words
            if before - 20 <= start <= before and SCORING_WORDS.match(re.sub(r"[^a-z]", "", word.lower()))]
    return hits[-1] if hits else (None, None)


def excerpt(words, today, design, said):
    """The words around the moments, a line every few words, each line led by its seconds from today."""
    end = max(moment for moment in (today, design, said) if moment is not None) + 30
    marks = [(today, ">>TODAY")] + ([(design, ">>DESIGN")] if design is not None else [])
    window = [(start, word) for start, word in words
              if today - 30 <= start <= end]
    stream = sorted(window + marks, key=lambda pair: pair[0])
    lines = []
    for k in range(0, len(stream), 12):
        chunk = stream[k:k + 12]
        lines.append(f"      {chunk[0][0] - today:+6.1f} | " + " ".join(word for _, word in chunk))
    return lines


# The report.

def load(path):
    return [json.loads(line) for line in path.read_text(encoding="utf-8").splitlines() if line]


def report(out, model_name):
    games = json.loads((out / "games.json").read_text(encoding="utf-8"))
    changes = load(out / "feed.jsonl")
    lines = []

    def emit(text):
        print(text, flush=True)
        lines.append(text)

    def one(n, game):
        folder = out / f"{n}"
        emit(f"\n=== {n}: {game['teams'][0]} / {game['teams'][1]}  ({game['title']})  {game['url']}")
        arrivals = load(folder / "arrivals.jsonl") if (folder / "arrivals.jsonl").exists() else []
        if not arrivals or not any(folder.glob("audio.*")):
            emit("  no audio recorded")
            return
        emit("  " + (next(folder.glob("events.log")).read_text(encoding="utf-8").splitlines() or [""])[0][:150])
        steps = play(arrivals)
        words = transcribe(folder, model_name)
        lags = [lag for _, _, lag, _ in steps if lag is not None]
        if lags:
            emit(f"  behind the newest audio as the app would know it: median {statistics.median(lags):.0f} s, "
                 f"{min(lags)} to {max(lags)} s")
        else:
            emit("  the modelled player never measured its lag: too little audio, or a format it cannot count")
        early = {"today": [], "design": []}
        previous, before_replay = None, None

        def emit_replay(before, after):
            emit(f"\n  {after['wall'][11:19]}  {'-'.join(before['scores'])} -> {'-'.join(after['scores'])}  "
                 f"({after['detail']}) replayed by the feed, not measured")

        for row in (row for row in changes if row["uid"] == game["uid"]):
            last, previous = previous, row
            if last is None:
                continue
            if row.get("replayed"):
                before_replay = before_replay or last
                continue
            if before_replay is not None:
                emit_replay(before_replay, last)
                before_replay = None
            if row["scores"] == last["scores"] and (row["state"], last["state"]) != ("post", "in"):
                continue
            # Before the player has settled there is nothing to compare.
            if row["at"] < arrivals[0]["at"] + 15:
                continue
            today, design, lag = shows(steps, row["at"])
            if today is None:
                continue
            emit(f"\n  {row['wall'][11:19]}  {'-'.join(last['scores'])} -> {'-'.join(row['scores'])}  "
                 f"({row['detail']})")
            later = "not before the recording ends" if design is None else f"+{design - today:.1f} s (lag {lag} s)"
            emit(f"    shows at: today +0.0 s, design {later}")
            # A final with the score unchanged has no new score to listen for: only the words are printed.
            scored = row["scores"] != last["scores"]
            said = score_said(words, row["scores"], today) if scored else None
            if said is None:
                emit("    call: " + ("the new score was not heard said" if scored else "the final, read the words"))
            else:
                when, word = scoring_word(words, said)
                for label, call in (("score said", said), (f"'{word}' before it", when)):
                    if call is not None:
                        ahead = "" if design is None else f", design early by {call - design:+.1f} s"
                        emit(f"    {label}: today early by {call - today:+.1f} s{ahead}")
                if design is not None:
                    early["today"].append(said - today)
                    early["design"].append(said - design)
            for line in excerpt(words, today, design, said):
                emit(line)
        if before_replay is not None:
            emit_replay(before_replay, previous)
        if early["design"]:
            emit(f"\n  {len(early['design'])} changes whose score was said: median early by today "
                 f"{statistics.median(early['today']):+.1f} s, design {statistics.median(early['design']):+.1f} s; "
                 f"design still early for {sum(value > 0 for value in early['design'])}")

    try:
        for n, game in enumerate(games, start=1):
            try:
                one(n, game)
            except Exception as error:
                emit(f"  not reported: {error!r}; --report {out} tries again")
                traceback.print_exc()
    finally:
        (out / "report.txt").write_text("\n".join(lines) + "\n", encoding="utf-8")
        print(f"\nWritten to {out / 'report.txt'}")


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("uids", nargs="*", metavar="UID", help="contentUids to record (default: games on air)")
    parser.add_argument("--list", action="store_true", help="list the games on air that the feed holds, then stop")
    parser.add_argument("--minutes", type=float, default=20,
                        help=f"how long to record (default 20, at most {MAX_MINUTES})")
    parser.add_argument("--games", type=int, default=4, help="how many games at once (default 4)")
    parser.add_argument("--model", default="small.en", help="faster-whisper model (default small.en)")
    parser.add_argument("--out", type=pathlib.Path, help="output directory (default score_sync-<date>-<time>)")
    parser.add_argument("--report", type=pathlib.Path, metavar="DIR", help="report a directory recorded before")
    args = parser.parse_args()
    if not 0 < args.minutes <= MAX_MINUTES:
        parser.error(f"--minutes must be more than 0 and at most {MAX_MINUTES}")
    if args.games < 1:
        parser.error("--games must be at least 1")
    if shutil.which("ffmpeg") is None:
        parser.error("ffmpeg is not on PATH")
    sys.stdout.reconfigure(errors="backslashreplace")
    if args.report:
        report(args.report, args.model)
        return

    items = on_air()
    sports = {(item.get("game") or {}).get("sportGlobalShortname") for item in items} & TOPICS.keys()
    if not sports:
        raise SystemExit("No broadcast on air has a sport the feed follows.")
    feed = Feed([topic for sport in sorted(sports) for topic in TOPICS[sport]])
    feed.wait_current()
    games = games_on_air(feed, [item for item in items if not args.uids or item["contentUid"] in args.uids])
    for game in games if args.list else games[:args.games]:
        log(f"{game['item']}  {game['teams'][0]} / {game['teams'][1]}  {game['detail']}  {game['url']}")
    if args.list:
        return
    games = games[:args.games]
    if not games:
        raise SystemExit("No game on air matched the feed.")

    out = args.out or pathlib.Path(time.strftime("score_sync-%Y%m%d-%H%M%S"))
    out.mkdir(parents=True)
    (out / "games.json").write_text(json.dumps(games, indent=1), encoding="utf-8")
    feed.track([game["uid"] for game in games], out / "feed.jsonl")
    deadline = time.monotonic() + args.minutes * 60
    ad_watch.CHUNK = 2048  # a read waits for a whole chunk: 16 KB is 4 s of a 32 kbit/s stream
    recorders = [threading.Thread(target=record, args=(game, out / f"{n}", deadline), daemon=True)
                 for n, game in enumerate(games, start=1)]
    for thread in [*recorders, threading.Thread(target=feed.follow, args=(deadline,), daemon=True)]:
        thread.start()
    log(f"recording {len(games)} games for {args.minutes:g} min into {out}; Ctrl+C ends it early")
    try:
        # Not join, which Ctrl+C cannot interrupt on Windows.
        while time.monotonic() < deadline and any(thread.is_alive() for thread in recorders):
            time.sleep(1)
    except KeyboardInterrupt:
        log("stopped early")
        STOPPING.set()
    for thread in recorders:
        thread.join(timeout=30)
    STOPPING.set()  # the feed has nothing left to be compared with
    report(out, args.model)


if __name__ == "__main__":
    main()
