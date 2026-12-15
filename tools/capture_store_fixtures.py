"""Puts the app on a connected phone into a known shape of state, and copies its store files out.

The shape: two teams starred (so tip-off reminders are set for their upcoming broadcasts, and the
reminders file holds them), one replay played for about half a minute and paused (one history entry),
and the live-scores switch turned off. It stars the first two teams the Live screen offers and plays
the first replay Listen offers, so it works on whatever is listed that day; the values differ from
day to day, the shape does not.

    python tools/capture_store_fixtures.py <output folder>

The app's data is cleared first (`pm clear`), so a run never carries anything from an earlier one and
the files hold nothing of the phone's owner. The app must already be installed, and the phone awake
and unlocked by a swipe. If the app asks for the notification permission, the script allows it.

Copies five files with `adb exec-out run-as <package> cat`, which needs a debuggable build:
favorites.preferences_pb, settings.preferences_pb, reminders.preferences_pb, listening_history.json
and reminders.json. Standard library only.

--adb names the adb executable when it is not on the PATH.
"""

import argparse
import os
import pathlib
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PACKAGE = "app.sideline.radio"
FILES = {
    "favorites.preferences_pb": "files/datastore/favorites.preferences_pb",
    "settings.preferences_pb": "files/datastore/settings.preferences_pb",
    "reminders.preferences_pb": "files/datastore/reminders.preferences_pb",
    "listening_history.json": "files/datastore/listening_history.json",
    "reminders.json": "files/reminders.json",
}
BOUNDS = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")
# A replay's title carries both scores, as in "Washington 78, UCLA 91".
SCORE_TITLE = re.compile(r"\d+, .*\d+$")
LISTEN_SECONDS = 25


class Phone:
    def __init__(self, adb):
        self.adb = adb

    def run(self, *args, check=True):
        # MSYS_NO_PATHCONV stops Git Bash from rewriting /sdcard paths when this runs from there.
        env = {**os.environ, "MSYS_NO_PATHCONV": "1"}
        done = subprocess.run([self.adb, *args], capture_output=True, env=env)
        if check and done.returncode != 0:
            sys.exit(f"adb {' '.join(args)} failed: {done.stderr.decode(errors='replace')}")
        return done.stdout

    def shell(self, *args):
        return self.run("shell", *args)

    def tap(self, node):
        x, y = node["center"]
        self.shell("input", "tap", str(x), str(y))

    def screen(self):
        """The nodes of the screen with a text or a content description, top to bottom."""
        self.shell("uiautomator", "dump", "/sdcard/ui.xml")
        root = ET.fromstring(self.run("exec-out", "cat", "/sdcard/ui.xml"))
        nodes = []
        for element in root.iter("node"):
            label = element.get("text") or element.get("content-desc")
            if not label:
                continue
            left, top, right, bottom = map(int, BOUNDS.match(element.get("bounds")).groups())
            nodes.append(
                {
                    "label": label,
                    "described": not element.get("text"),
                    "top": top,
                    "bottom": bottom,
                    "center": ((left + right) // 2, (top + bottom) // 2),
                }
            )
        return sorted(nodes, key=lambda n: n["top"])

    def wait_for(self, find, what, tries=15):
        for _ in range(tries):
            found = find(self.screen())
            if found is not None:
                return found
            time.sleep(1)
        sys.exit(f"Timed out waiting for {what}")


def labelled(label):
    return lambda nodes: next((n for n in nodes if n["label"] == label), None)


def star_first_team(phone, taken):
    """Stars the first team on the Live screen not starred by this run, and returns its name."""

    def find(nodes):
        for node in nodes:
            match = re.fullmatch(r"Add (.+) to my teams", node["label"])
            if node["described"] and match and match.group(1) not in taken:
                return node, match.group(1)
        return None

    # The list reorders as stars and reminders land, so a tap is made only on a target seen twice in a row.
    previous = None
    for _ in range(20):
        found = find(phone.screen())
        if found is not None and previous is not None and found[1] == previous[1] and found[0]["center"] == previous[0]["center"]:
            phone.tap(found[0])
            return found[1]
        previous = found
        time.sleep(1.5)
    sys.exit("Timed out waiting for a team to star")


def allow_notifications_if_asked(phone):
    for _ in range(4):
        time.sleep(1)
        button = next((n for n in phone.screen() if n["label"] in ("Allow", "While using the app")), None)
        if button:
            phone.tap(button)
            return


def play_first_replay(phone):
    phone.tap(phone.wait_for(labelled("Listen"), "the Listen tab"))

    def find(nodes):
        for play in nodes:
            if play["label"] != "Play" or not play["described"]:
                continue
            titles = [n for n in nodes if n["described"] is False and play["top"] - 120 < n["top"] <= play["top"] and SCORE_TITLE.search(n["label"])]
            if titles:
                return play
        return None

    phone.tap(phone.wait_for(find, "a replay to play"))


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("output", type=pathlib.Path)
    parser.add_argument("--adb", default="adb")
    args = parser.parse_args()
    phone = Phone(args.adb)

    phone.shell("pm", "clear", PACKAGE)
    phone.shell("input", "keyevent", "KEYCODE_WAKEUP")
    phone.shell("input", "swipe", "540", "1800", "540", "600")
    phone.shell("monkey", "-p", PACKAGE, "-c", "android.intent.category.LAUNCHER", "1")

    phone.wait_for(labelled("Live"), "the Live screen", tries=30)
    starred = []
    for _ in range(2):
        starred.append(star_first_team(phone, starred))
        allow_notifications_if_asked(phone)
        time.sleep(2)
    print("Starred:", ", ".join(starred))

    play_first_replay(phone)
    time.sleep(LISTEN_SECONDS)
    phone.shell("input", "keyevent", "KEYCODE_MEDIA_PAUSE")
    time.sleep(3)

    phone.tap(phone.wait_for(labelled("Settings"), "the Settings button"))
    scores = phone.wait_for(labelled("Scores"), "the Scores switch")
    # The switch is not in the accessibility tree, so it is tapped at the right edge of its row.
    phone.shell("input", "tap", "950", str(scores["center"][1]))
    time.sleep(3)

    args.output.mkdir(parents=True, exist_ok=True)
    for name, path in FILES.items():
        data = phone.run("exec-out", "run-as", PACKAGE, "cat", path)
        if not data:
            sys.exit(f"{path} is missing or empty on the phone")
        (args.output / name).write_bytes(data)
        print(f"{name}: {len(data)} bytes")


if __name__ == "__main__":
    main()
