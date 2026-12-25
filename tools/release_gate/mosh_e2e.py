#!/usr/bin/env python3
"""MoshGrid end-to-end scenarios on two emulators or phones (debug builds).

Covers what Mesh Lab does not: the internet path (against a local relay, never public ones),
network switching, notifications, the real UI (Help, Find, Friends, banners, back button), and
destructive flows (remove friend, panic wipe). Synthetic data only.

Prerequisites: both devices paired with `mesh_lab.py setup` (debug APK installed), unlocked and
awake. The script starts its own relay on 127.0.0.1 (emulators reach it as 10.0.2.2); on physical
phones use `adb reverse tcp:<port> tcp:<port>` and `--relay-url ws://127.0.0.1:<port>`.

    python3 tools/release_gate/mosh_e2e.py --serial-a emulator-5554 --serial-b emulator-5556 all
    python3 tools/release_gate/mosh_e2e.py ... --list

Destructive scenarios (remove_friend, wipe) run last; run `mesh_lab.py setup` again afterwards.
Results are printed and written to --out as JSON. Keep that output local.
"""
from __future__ import annotations

import argparse
import json
import os
import re
import sqlite3
import subprocess
import sys
import tempfile
import time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from mesh_lab import Device, run_adb  # noqa: E402

PKG = "com.moshgrid.android"
ACTIVITY = f"{PKG}/com.bitchat.android.MainActivity"
REPO = Path(__file__).resolve().parents[2]


# --- device helpers ----------------------------------------------------------------------------

class DeviceLost(RuntimeError):
    """An emulator or phone disappeared mid-run; nothing after it can be trusted."""


class Phone:
    def __init__(self, serial: str, alias: str, name: str):
        self.serial, self.alias, self.name = serial, alias, name
        self.dev = Device(serial, alias)
        self.peer_id = ""

    def sh(self, cmd: str, timeout: int = 60) -> str:
        r = subprocess.run(["adb", "-s", self.serial, "shell", cmd], capture_output=True, text=True, timeout=timeout)
        if r.returncode != 0 and ("not found" in r.stderr or "offline" in r.stderr or "no devices" in r.stderr):
            # A vanished device makes "absence" checks (no notification, app not in front) pass by accident.
            raise DeviceLost(f"{self.alias} ({self.serial}) is gone: {r.stderr.strip()[:120]}")
        return r.stdout

    def is_emulator(self) -> bool:
        return self.serial.startswith("emulator-") or self.sh("getprop ro.kernel.qemu").strip() == "1"

    def alive(self) -> bool:
        r = subprocess.run(["adb", "-s", self.serial, "get-state"], capture_output=True, text=True, timeout=20)
        return r.stdout.strip() == "device"

    def hook(self, cmd: str, **extras) -> dict:
        try:
            return self.dev.cmd(cmd, timeout_ms=30_000, **extras)
        except Exception as e:  # noqa: BLE001 - report, do not crash the run
            return {"status": "error", "error": str(e)[:200]}

    def launch(self, wait: float = 4.0):
        # -W returns once the activity is drawn; a short settle instead of a fixed 4 s.
        self.sh(f"am start -W -n {ACTIVITY}")
        time.sleep(min(wait, 1.0))

    def stop(self):
        self.sh(f"am force-stop {PKG}")

    def nodes(self) -> list[tuple[str, list[int], str]]:
        # One adb round trip: dump, then print it (was two).
        # The old file is removed first, so a failed dump can never be read as the current screen.
        xml = self.sh("rm -f /sdcard/mosh_e2e.xml; uiautomator dump /sdcard/mosh_e2e.xml >/dev/null && cat /sdcard/mosh_e2e.xml")
        out = []
        for n in re.findall(r"<node [^>]*>", xml):
            t = (re.search(r' text="([^"]*)"', n) or [0, ""])[1] or (re.search(r'content-desc="([^"]*)"', n) or [0, ""])[1]
            b = list(map(int, re.findall(r"\d+", re.search(r'bounds="([^"]+)"', n).group(1))))
            out.append((t, b, n))
        return out

    def texts(self) -> list[str]:
        return [t for t, _, _ in self.nodes() if t]

    def tap_bounds(self, b: list[int], wait: float = 0.8):
        self.sh(f"input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}")
        time.sleep(wait)

    def tap(self, label: str, last: bool = False, starts: bool = False, within: float = 4.0) -> bool:
        # Wait for the label to appear (up to [within]) instead of sleeping a fixed time before each tap.
        end = time.time() + within
        while True:
            hits = [b for t, b, _ in self.nodes() if (t.startswith(label) if starts else t == label)]
            if hits or time.time() >= end:
                break
            time.sleep(0.4)
        if not hits:
            return False
        self.tap_bounds(hits[-1] if last else hits[0])
        return True

    def type_text(self, text: str):
        """`input text` once the keyboard is up: typed before it shows, the first letters are lost."""
        end = time.time() + 3
        while "mInputShown=true" not in self.sh("dumpsys input_method") and time.time() < end:
            time.sleep(0.3)
        self.sh(f"input text {text}")

    def long_press(self, label: str, contains: bool = False, mine: bool = False) -> bool:
        hits = [b for t, b, _ in self.nodes() if (label in t if contains else t == label)]
        if not hits:
            return False
        if mine:  # my bubbles sit on the right; a quote of the same text inside a friend's reply sits on the left
            hits.sort(key=lambda b: -b[2])
        x, y = (hits[0][0] + hits[0][2]) // 2, (hits[0][1] + hits[0][3]) // 2
        self.sh(f"input swipe {x} {y} {x} {y} 900")
        return True

    def tab(self, label: str):
        """Bottom navigation item (the lowest node with that label)."""
        ns = self.nodes()
        if not any(t == "Find" for t, _, _ in ns):
            self.launch()
            ns = self.nodes()
        hits = [b for t, b, _ in ns if t == label]
        if hits:
            self.tap_bounds(max(hits, key=lambda b: b[1]))

    def top_activity(self) -> str:
        return self.sh("dumpsys activity activities | grep -m1 topResumedActivity").strip()

    def help_notification(self) -> bool:
        """A friend's alert is showing (the alarm channels; not the quiet "is OK now" one)."""
        return re.search(r"channel=mosh_help(?:_dnd)?(?![_a-z])", self.sh("dumpsys notification --noredact")) is not None

    def crashes(self) -> int:
        return run_adb(self.serial, ["logcat", "-b", "crash", "-d"]).count("FATAL EXCEPTION")

    def network(self, on: bool):
        for s in ("wifi", "data"):
            self.sh(f"svc {s} {'enable' if on else 'disable'}")

    def bluetooth(self, on: bool):
        self.sh(f"cmd bluetooth_manager {'enable' if on else 'disable'}")
        time.sleep(4)

    def bluetooth_on(self) -> bool:
        return self.sh("settings get global bluetooth_on").strip() == "1"

    def location(self, on: bool):
        self.sh(f"cmd location set-location-enabled {'true' if on else 'false'}")
        time.sleep(2)

    def online(self) -> bool:
        return self.hook("net").get("online") is True

    def state_of(self, other: "Phone") -> dict:
        return self.hook("mosh_state", peer=other.peer_id)


def wait(fn, timeout: float, step: float = 1.5):
    # Poll often: a 5-10 s step lost up to that much after the thing already happened.
    step = min(step, 1.5)
    end = time.time() + timeout
    last = None
    while time.time() < end:
        last = fn()
        if last:
            return last
        time.sleep(step)
    return last


# --- relay -------------------------------------------------------------------------------------

class Relay:
    def __init__(self, port: int, log: Path):
        self.port, self.log, self.proc = port, log, None

    def start(self, no_ok: bool = False):
        """[no_ok]: a relay that keeps the socket open but drops every event without an OK."""
        if self.proc and self.proc.poll() is None:
            return
        self.proc = subprocess.Popen([sys.executable, str(REPO / "tools/release_gate/local_relay.py"), "--port", str(self.port)]
                                     + (["--no-ok"] if no_ok else []),
                                     stdout=open(self.log, "a"), stderr=subprocess.STDOUT)
        time.sleep(2)
        # A relay left over from an earlier run keeps the port: then stopping "ours" stops nothing.
        if self.proc.poll() is not None:
            raise SystemExit(f"test relay could not start on port {self.port} (in use by a leftover relay?): see {self.log}")

    def stop(self):
        if self.proc and self.proc.poll() is None:
            self.proc.terminate()
            self.proc.wait(10)
        time.sleep(2)


# --- run context -------------------------------------------------------------------------------

class Run:
    def __init__(self, a: Phone, b: Phone, relay: Relay, relay_url: str):
        self.a, self.b, self.relay, self.relay_url = a, b, relay, relay_url
        self.results: list[dict] = []
        self.scenario = ""

    def check(self, name: str, ok, detail="") -> bool:
        ok = bool(ok)
        self.results.append({"scenario": self.scenario, "check": name, "ok": ok, "detail": str(detail)[:300]})
        print(f"  {'PASS' if ok else 'FAIL'} {name}" + (f"  [{str(detail)[:160]}]" if detail and not ok else ""), flush=True)
        return ok

    def skip(self, name: str, reason: str):
        """The scenario cannot be exercised here (say, an emulator limit). Recorded, never counted as a pass."""
        self.results.append({"scenario": self.scenario, "check": name, "ok": True, "skipped": True, "detail": reason[:300]})
        print(f"  SKIP {name}  [{reason[:160]}]", flush=True)


def keep_on(p: Phone, on: bool = True):
    """1.8.2: set-up waits for "keep MoshGrid on". The emulator has no maker switch; these are Android's two:
    battery Unrestricted (the Doze allow-list) and the unused-apps switch (its app op)."""
    p.sh(f"dumpsys deviceidle whitelist {'+' if on else '-'}{PKG}")
    p.sh(f"appops set {PKG} AUTO_REVOKE_PERMISSIONS_IF_UNUSED {'ignore' if on else 'default'}")


def onboard(p: Phone):
    """Walk first-run screens, entering the name once, until the MoshGrid tabs show."""
    keep_on(p)
    p.launch(6)
    typed = False
    for _ in range(22):
        tx = p.texts()
        if "Chats" in tx and "Find" in tx:
            return True
        if "Get started" in tx:
            p.tap("Get started")
            continue
        if "Your name" in tx and not typed:
            p.tap("Your name")
            p.sh("input keyevent 123")
            for _ in range(40):
                p.sh("input keyevent 67")
            p.type_text(f"{p.name}")
            time.sleep(1)
            p.sh("input keyevent 4")
            time.sleep(1)
            typed = True
            continue
        # Last step (1.9 board SetFriend): "Later" finishes set-up.
        if "Later" in tx and typed and "Add your first friend" in tx:
            p.tap("Later")
            continue
        # Step 2 (1.9 board SetAllow): one Allow per permission, then Next.
        if "Next" in tx and typed:
            if any(t.startswith("Allow ") for t in tx):
                p.tap("Allow ", starts=True); time.sleep(1.5)
                for label in ("While using the app", "Allow"):
                    if label in p.texts():
                        p.tap(label); break
            else:
                p.tap("Next")
            continue
        for label in ("Wait", "Grant Permissions", "Skip for Now", "Allow", "While using the app"):
            if label in tx:
                p.tap(label)
                break
        else:
            p.sh("input swipe 540 1800 540 400 300")
            time.sleep(1.5)
    return "Chats" in p.texts()


def prepare(r: Run):
    """Local relay only (network off while switching), names, friends with internet keys."""
    r.relay.start()
    for p in (r.a, r.b):
        # Start from a fresh install: an emulator image can carry an old, already set-up MoshGrid, and two
        # read-only copies of one image would otherwise share one identity.
        p.sh(f"pm clear {PKG}")
        for perm in ("POST_NOTIFICATIONS", "ACCESS_FINE_LOCATION", "BLUETOOTH_SCAN", "BLUETOOTH_CONNECT", "BLUETOOTH_ADVERTISE"):
            p.sh(f"pm grant {PKG} android.permission.{perm}")
        p.network(False)
        p.bluetooth(True)
        p.location(True)
        p.hook("test_relay", url=r.relay_url)
        p.stop()
        time.sleep(1)
        p.launch(6)
        relays = [x.get("url") for x in p.hook("net").get("relays", [])]
        if relays != [r.relay_url]:
            # Right after `pm clear` the first broadcast can time out while the app cold-starts; with it running,
            # set the test relay once more (network is still off, so nothing has gone online yet).
            p.hook("test_relay", url=r.relay_url)
            p.stop()
            time.sleep(1)
            p.launch(6)
            relays = [x.get("url") for x in p.hook("net").get("relays", [])]
        if relays != [r.relay_url]:
            raise SystemExit(f"[{p.alias}] refusing to go online: relays are {relays}, not the local test relay")
    for p in (r.a, r.b):
        p.network(True)
        r.check(f"{p.alias} onboarded as {p.name}", onboard(p))
        # Friends see this name in the QR code; a random "anon1234" left behind would be a bug.
        nick = p.hook("whoami").get("nickname")
        r.check(f"{p.alias} name saved", nick == p.name, nick)
    r.check("both online via the local relay", wait(lambda: r.a.online() and r.b.online(), 120))
    r.a.peer_id = r.a.hook("whoami").get("peer_id", "")
    r.b.peer_id = r.b.hook("whoami").get("peer_id", "")
    befriend(r)


def close_ready_page(p: Phone):
    """1.9: the one-time battery page after the first friend is gone (board LeftOut); Phone check says what's left."""
    return


def befriend(r: Run):
    r.a.hook("handshake", peer=r.b.peer_id)
    r.b.hook("handshake", peer=r.a.peer_id)
    time.sleep(5)
    fa = r.a.hook("mosh_befriend", peer=r.b.peer_id, name=r.b.name, exchange_key="true").get("is_friend")
    fb = r.b.hook("mosh_befriend", peer=r.a.peer_id, name=r.a.name, exchange_key="true").get("is_friend")
    r.check("friends both ways", fa and fb)
    time.sleep(10)
    # The one-time battery page opens within half a minute of the first friend: close it here, not in a scenario's way.
    both(r, close_ready_page)


def both(r: Run, fn):
    """Run [fn] on both phones at once (each phone is its own adb target); errors are re-raised."""
    with ThreadPoolExecutor(max_workers=2) as pool:
        for f in [pool.submit(fn, p) for p in (r.a, r.b)]:
            f.result()


def reset_screens(r: Run):
    """Each scenario starts on Find with nothing open (sheets, dialogs and the shade closed)."""
    def one(p: Phone):
        p.sh("cmd statusbar collapse; input keyevent 4; sleep 0.4; input keyevent 4; sleep 0.4; input keyevent 4")
        p.launch(3)
        p.tab("Find")
    both(r, one)


def cancel_all(r: Run):
    both(r, lambda p: p.hook("mosh_help", action="cancel"))
    # 1.8: a search outlives the Finding page; stop it so the next scenario starts clean.
    both(r, lambda p: p.hook("session_stop"))



def help_seen(r: Run, receiver: Phone, sender: Phone):
    return receiver.state_of(sender).get("help_active")


def open_help(p: Phone):
    """Find tab, then the Help button ('Help. Call your friends for help', or 'Help. Your call for help is on' while it is on)."""
    p.launch()
    p.tab("Find")
    time.sleep(1)
    return p.tap("Help. Your call for help is on", starts=True) or p.tap("Help. Call your friends for help")


def open_chat(p: Phone, friend: Phone):
    p.launch()
    p.tab("Chats")
    time.sleep(1)
    p.tap(friend.name)
    time.sleep(2)


def open_friend_page(p: Phone, friend: Phone) -> bool:
    """1.9: no Friends tab. Chats row, then the name in the chat's header opens the friend page."""
    open_chat(p, friend)
    hits = [b for t, b, _ in p.nodes() if t == friend.name]
    if not hits:
        return False
    p.tap_bounds(min(hits, key=lambda b: b[1]))  # the header is the top one
    # 1.9 friend page (boards Profile, ProfileWaiting): "Remove" and "Block", or "Cancel request" while waiting.
    # The name too: "Block" alone also shows on other pages.
    return bool(wait(lambda: friend.name in p.texts() and any(t in ("Remove", "Block", "Cancel request") or
                                 t.startswith(f"{friend.name} can see where I am") for t in p.texts()), 6, 1))


def on_chats(tx: list[str]) -> bool:
    """1.9 Chats home: its title and the New button (search only shows past 10 chats)."""
    return "Chats" in tx and "New" in tx and "Find" in tx


def open_requests(r: Run, p: Phone) -> bool:
    """1.9 (board Main): Chats has no request rows. The bell has a dot ("Notifications, N need you"); its page lists up to
    three requests as rows with their own Accept ("Friend request"), more as one "N want to be friends" row that opens
    the Requests page. Either way Accept is on screen at the end. Checks Chats shows no Accept on the way."""
    p.launch(); p.tab("Chats"); time.sleep(1.5)
    tx = p.texts()
    r.check("no request rows on Chats (board Main)", "Accept" not in tx, tx[:12])
    if not r.check("the bell says a request needs you", wait(lambda: p.tap("Notifications, ", starts=True, within=1), 30, 2), p.texts()[:8]):
        return False
    row = wait(lambda: next(((t, b) for t, b, _ in p.nodes() if "to be friends" in t or t == "Friend request"), None), 10, 1)
    if not r.check("Notifications lists the request", row, p.texts()[:12]):
        return False
    if row[0] == "Friend request":
        return r.check("the request row offers Accept", "Accept" in p.texts(), p.texts()[:12])
    p.tap_bounds(row[1])
    return r.check("the Requests page offers Accept", wait(lambda: "Accept" in p.texts(), 10, 1), p.texts()[:12])


def new_menu(p: Phone, row: str) -> bool:
    """1.9: Chats > New > [row] (Add a friend, New group, Message several friends)."""
    p.launch(); p.tab("Chats"); time.sleep(1)
    return p.tap("New") and p.tap(row)


# --- scenarios ---------------------------------------------------------------------------------

def sc_internet_only(r: Run):
    """Sender's Bluetooth off: Help, cancel and meeting point go over the internet."""
    a, b = r.a, r.b
    a.bluetooth(False)
    routes = a.hook("mosh_help", action="raise").get("routes", {})
    r.check("route is internet", routes.get(b.peer_id) == "NOSTR", routes)
    r.check("B gets Help over internet", wait(lambda: help_seen(r, b, a), 90))
    r.check("B's phone rings (Help notification)", wait(b.help_notification, 60))
    a.hook("mosh_help", action="cancel")
    r.check("B sees cancel over internet", wait(lambda: not help_seen(r, b, a), 90))
    r.check("B's notification removed", wait(lambda: not b.help_notification(), 60))
    a.hook("mosh_send", peer=b.peer_id, kind="meeting", token="e2e1")
    r.check("meeting point over internet", wait(lambda: b.state_of(a).get("meeting_label") == "test e2e1", 90))
    a.bluetooth(True)


def sc_no_signal_queues(r: Run):
    """No Bluetooth and no signal: Help says 'waiting for signal', then goes when signal returns."""
    a, b = r.a, r.b
    a.bluetooth(False)
    a.network(False)
    r.check("A notices it is offline", wait(lambda: not a.online(), 120))
    routes = a.hook("mosh_help", action="raise").get("routes", {})
    r.check("route is QUEUED, not sent", routes.get(b.peer_id) == "QUEUED", routes)
    open_help(a)
    tx = a.texts()
    r.check("Help screen says waiting for signal, not sent", any("Waiting for signal" in t for t in tx) and "Not sent yet" in tx
            and "No answer yet" not in tx,
            [t for t in tx if "sent" in t.lower() or "Waiting" in t])
    a.tap("Close")
    time.sleep(15)
    r.check("nothing reached B while offline", not help_seen(r, b, a))
    a.network(True)
    r.check("queued Help arrives once signal returns", wait(lambda: help_seen(r, b, a), 180))
    a.hook("mosh_help", action="cancel")
    wait(lambda: not help_seen(r, b, a), 120)
    a.bluetooth(True)

def sc_receiver_offline(r: Run):
    """Receiver has no signal and no Bluetooth link: the relay holds Help until it is back."""
    a, b = r.a, r.b
    a.bluetooth(False)
    b.network(False)
    wait(lambda: not b.online(), 120)
    a.hook("mosh_help", action="raise")
    time.sleep(20)
    r.check("offline receiver gets nothing yet", not help_seen(r, b, a))
    b.network(True)
    r.check("receiver gets Help after coming online", wait(lambda: help_seen(r, b, a), 180))
    a.hook("mosh_help", action="cancel")
    wait(lambda: not help_seen(r, b, a), 120)
    a.bluetooth(True)


def sc_relay_outage(r: Run):
    """Relay down while sending: queued, then delivered when it is back."""
    a, b = r.a, r.b
    a.bluetooth(False)
    r.relay.stop()
    r.check("A sees the relay gone", wait(lambda: not a.online(), 120))
    routes = a.hook("mosh_help", action="raise").get("routes", {})
    r.check("route is QUEUED while relay is down", routes.get(b.peer_id) == "QUEUED", routes)
    r.relay.start()
    r.check("delivered after the relay returns", wait(lambda: help_seen(r, b, a), 240))
    a.hook("mosh_help", action="cancel")
    wait(lambda: not help_seen(r, b, a), 120)
    a.bluetooth(True)


def sc_back_to_bluetooth(r: Run):
    """Bluetooth comes back: sends go over Bluetooth again."""
    a, b = r.a, r.b

    def mesh():
        rt = a.hook("mosh_help", action="raise").get("routes", {}).get(b.peer_id)
        return rt if rt in ("MESH", "MESH_AND_NOSTR") else None
    r.check("sends go over Bluetooth again", wait(mesh, 240, 30))
    a.hook("mosh_help", action="cancel")
    wait(lambda: not help_seen(r, b, a), 120)


def sc_no_false_alarm_after_replay(r: Run):
    """Help raised then cancelled; receiver restarts, the relay replays everything: no alarm."""
    a, b = r.a, r.b
    a.hook("mosh_help", action="raise")
    wait(lambda: help_seen(r, b, a), 90)
    a.hook("mosh_help", action="cancel")
    r.check("cancel reached B", wait(lambda: not help_seen(r, b, a), 120))
    b.stop()
    time.sleep(2)
    b.launch(6)
    r.check("B online again", wait(b.online, 90))
    time.sleep(30)
    r.check("no Help notification after replay", not b.help_notification())
    r.check("no active Help after replay", not help_seen(r, b, a))


def sc_friend_phone_dies(r: Run):
    """A friend's phone goes dark (app killed, radios off): their last Help and location stay; it catches up when back."""
    a, b = r.a, r.b
    b.hook("mosh_send", peer=a.peer_id, kind="location")
    r.check("A has B's location before", wait(lambda: a.state_of(b).get("has_location"), 60))
    b.hook("mosh_help", action="raise")
    r.check("A has B's Help before", wait(lambda: help_seen(r, a, b), 90))
    # B's phone "dies": no radios, app killed. adb still sees the emulator, so the test can watch.
    b.stop()
    b.sh("cmd connectivity airplane-mode enable")
    b.bluetooth(False)
    time.sleep(60)
    r.check("A keeps B's Help while B is dark", help_seen(r, a, b))
    r.check("A keeps B's last location while B is dark", a.state_of(b).get("has_location"))
    a.stop()
    a.launch(6)
    r.check("A still has both after A restarts", help_seen(r, a, b) and a.state_of(b).get("has_location"))
    routes = a.hook("mosh_help", action="raise").get("routes", {})
    r.check("A's Help to dark B is not reported as sent", routes.get(b.peer_id) not in ("MESH", "MESH_AND_NOSTR"), routes)
    # B comes back.
    b.sh("cmd connectivity airplane-mode disable")
    b.bluetooth(True)
    b.launch(6)
    r.check("B gets A's Help after coming back", wait(lambda: help_seen(r, b, a), 240))
    b.hook("mosh_help", action="cancel")
    r.check("A sees B's cancel", wait(lambda: not help_seen(r, a, b), 180))


def sc_own_help_banner(r: Run):
    """Own Help shows in the bell and on the Help button; cancelling in the UI clears it for the friend."""
    a, b = r.a, r.b
    a.hook("mosh_help", action="raise")
    a.launch()
    a.tab("Find")
    time.sleep(1)
    tx = a.texts()
    r.check("Find shows 'Your call for help is on' on its button", any("Your call for help is on" in t for t in tx),
            [t for t in tx if "help" in t.lower()][:4])
    a.tab("Chats")
    time.sleep(1)
    tx = a.texts()
    # The red dot on the Friends tab has words only for TalkBack, which uiautomator doesn't read: the bell says it in text.
    r.check("the bell on Chats says Help is on", a.tap("Notifications", starts=True)
            and wait(lambda: "Help is on" in a.texts(), 10, 1), tx[:6])
    a.sh("input keyevent 4")
    r.check("receiver banner names the friend", wait(lambda: (b.launch(2) or True) and any(t.startswith(f"{a.name} needs help") for t in b.texts()), 90),
            [t for t in b.texts() if "help" in t.lower()][:3])
    # Open item (Phase 3): the strip's Find, tapped while already on Find, must open A's arrow page.
    b.launch(); b.tab("Find"); time.sleep(1.5)
    nodes = b.nodes()
    strip = [bb for t, bb, _ in nodes if t.startswith(f"{a.name} needs help")]
    finds = [bb for t, bb, _ in nodes if t == "Find"]
    btn = min(finds, key=lambda f: abs(f[1] - strip[0][1])) if strip and finds else None
    r.check("on Find, the strip's Find opens A's arrow page", btn is not None and (b.tap_bounds(btn) or True) and
            wait(lambda: "I'm on my way" in b.texts() or any(t.startswith("Needs help") for t in b.texts()), 10, 1), b.texts()[:10])
    b.sh("input keyevent 4"); time.sleep(1)
    open_help(a)
    r.check("A's page says B's phone has it", wait(lambda: any("Reached their phone" in t for t in a.texts()), 60), a.texts()[:8])
    r.check("A's page: Help is on, I'm OK now", "Help is on" in a.texts() and a.tap("I'm OK now"))
    r.check("it asks first: Are you OK?", wait(lambda: "Your friends are told you are." in a.texts(), 5, 1), a.texts()[:8])
    a.tap("Yes, I'm OK")
    time.sleep(2)
    r.check("'I'm OK now' stops Help", a.hook("mosh_help", action="status").get("alert_id") is None)
    r.check("receiver Help cleared", wait(lambda: not help_seen(r, b, a), 120))

def sc_alert_over_keep_on(r: Run):
    """1.8.1, 1.9: B has the one-time "Keep MoshGrid on in your pocket" dialog open when A's Help comes in: the dialog
    steps aside (KeepOnDialog waits while a Help is on), and is back once it is over."""
    a, b = r.a, r.b
    page = "Keep MoshGrid on in your pocket"
    b.sh(f"am force-stop {PKG}")
    b.sh(f"run-as {PKG} sh -c \"sed -i '/keep_on_asked/d;/keep_on_confirmed/d' shared_prefs/moshgrid_prefs.xml\"")
    # The dialog only asks when something is left to set: prepare set both of the emulator's, so undo them here.
    keep_on(b, False)
    try:
        b.launch()
        if not r.check("B has the keep-on dialog open", wait(lambda: page in b.texts(), 60, 3), b.texts()[:8]):
            return
        a.hook("mosh_help", action="raise")
        try:
            r.check("A's Help shows instead of the dialog", wait(lambda: any(t.startswith(f"{a.name} needs help") for t in b.texts())
                                                               and page not in b.texts(), 90, 3), b.texts()[:10])
        finally:
            a.hook("mosh_help", action="cancel")
        r.check("the dialog is back once Help is over", wait(lambda: page in b.texts(), 150, 3), b.texts()[:10])
        b.tap("Later") or b.tap("Done"); time.sleep(1)
        r.check("Later closes it", page not in b.texts())
    finally:
        keep_on(b, True)


def sc_notification_opens_find(r: Run):
    """Tapping 'X needs help' opens Find on that friend, from any screen."""
    a, b = r.a, r.b
    b.hook("mosh_help", action="raise")
    r.check("A's phone rings", wait(a.help_notification, 120))
    for start in ("You", "Share", "Chats"):
        a.launch()
        a.tab(start)
        a.sh("cmd statusbar expand-notifications")
        time.sleep(2)
        hits = [bb for t, bb, _ in a.nodes() if t.endswith("needs help")]
        if hits:
            a.tap_bounds(hits[0], 3)
        tx = a.texts()
        r.check(f"from {start}: opens Find on {b.name}", wait(lambda: on_arrow_page(a, b.name), 6, 1), tx[:8])
    b.hook("mosh_help", action="cancel")
    wait(lambda: not help_seen(r, a, b), 120)


def sc_back_navigation(r: Run):
    """Back closes Help, returns other tabs to Chats, and only then leaves the app."""
    a = r.a
    open_help(a)
    a.sh("input keyevent 4")
    time.sleep(2)
    r.check("back closes Help screen, app stays", PKG in a.top_activity() and "Get help. Hold for 3 seconds." not in a.texts())
    tabs = [t for t, _, _ in a.nodes() if t in ("Chats", "Find", "You", "Friends", "Socials")]
    r.check("three tabs: Chats, Find, You (no Friends, no Socials)", {"Chats", "Find", "You"} <= set(tabs)
            and "Friends" not in tabs and "Socials" not in tabs, tabs)
    for t in ("Find", "You"):
        a.launch()
        a.tab(t)
        time.sleep(1)
        a.sh("input keyevent 4")
        time.sleep(2)
        r.check(f"back on {t} returns to Chats", PKG in a.top_activity() and on_chats(a.texts()), a.texts()[:10])
    a.sh("input keyevent 4")
    time.sleep(2)
    r.check("back on Chats leaves the app", PKG not in a.top_activity())

def sc_radios_off_never_block(r: Run):
    """Bluetooth or Location off never blocks the app or the Help screen; the bell offers to turn them on."""
    a = r.a
    a.bluetooth(False)
    a.stop()
    a.launch(7)
    tx = a.texts()
    r.check("Bluetooth off: app opens on its tabs", "Chats" in tx and "Find" in tx and "Bluetooth Recommended" not in tx, tx[:4])
    def in_bell(title: str, folded: str | None = None) -> bool:
        """1.8.1: what needs you is behind the bell on Chats, not a banner over every tab. 1.9: two or more fixes fold
        into one "N things to fix" row whose line names them: [folded] is the word it must name then."""
        a.launch(2); a.tab("Chats"); time.sleep(1)
        if not a.tap("Notifications", starts=True):
            return False
        time.sleep(1.5)
        tx = a.texts()
        seen = any(t.startswith(title) for t in tx) or (folded is not None and any(t.endswith("things to fix") for t in tx)
                                                         and any(folded in t.lower() for t in tx if t != title))
        a.sh("input keyevent 4"); time.sleep(1)
        return seen
    r.check("the bell says Bluetooth is off", wait(lambda: in_bell("Bluetooth is off"), 60, 3), a.texts()[:10])
    r.check("Help screen opens with Bluetooth off", open_help(a) and any("Hold for 3 seconds" in t for t in a.texts()))
    a.location(False)
    a.sh("input keyevent 3")
    time.sleep(2)
    a.launch(5)
    r.check("Location off on resume: still on Help screen", any("Hold for 3 seconds" in t for t in a.texts()))
    a.tap("Back")
    r.check("the bell says Location is off", wait(lambda: in_bell("Location is off", folded="location"), 60, 3), a.texts()[:10])
    a.location(True)
    a.bluetooth(True)
    a.launch(2)
    r.check("the bell drops both once they are on", wait(lambda: not in_bell("Bluetooth is off") and not in_bell("Location is off"), 60, 3))

def sc_messages_both_ways(r: Run):
    """Private messages through the UI both ways; a message to a backgrounded app notifies without crashing."""
    a, b = r.a, r.b

    def send(p: Phone, to: Phone, text: str):
        open_chat(p, to)
        p.tap("Message")
        p.type_text(f"{text}")
        time.sleep(1)
        p.tap("Send")
        time.sleep(1)
        p.sh("input keyevent 4")
        time.sleep(1)

    def has(p: Phone, frm: Phone, text: str):
        open_chat(p, frm)
        ok = any(text in t for t in p.texts())
        p.sh("input keyevent 4")
        return ok
    def arrived(p: Phone, text: str) -> bool:   # a signal from the app, not a screen read
        return p.hook("dm_has", contains=text).get("has") is True
    send(a, b, "e2e_from_a")
    r.check("B receives A's message", wait(lambda: arrived(b, "e2e_from_a"), 120) and has(b, a, "e2e_from_a"))
    send(b, a, "e2e_from_b")
    r.check("A receives B's reply", wait(lambda: arrived(a, "e2e_from_b"), 120) and has(a, b, "e2e_from_b"))
    b.sh("input keyevent 3")
    time.sleep(2)
    pid = b.sh(f"pidof {PKG}").strip()
    send(a, b, "e2e_bg")
    def notified():
        out = b.sh("dumpsys notification --noredact")
        return "e2e_bg" in out or "channel=bitchat_dm_notifications" in out
    r.check("backgrounded B gets a message notification", wait(notified, 30))
    r.check("B did not crash", b.sh(f"pidof {PKG}").strip() == pid and b.crashes() == 0)

def sc_meeting_point_ui(r: Run):
    """1.9 (2.5, 2.6): Meet me here asks where you are (chips), says who gets it, and sends the chip word as the label;
    an old fix asks to wait or pick on the map; Find's button becomes Meet-up; my spot's page ends it for everyone after
    asking. Synthetic point only (mosh_me)."""
    a, b = r.a, r.b
    a.launch()
    a.tab("Find")
    # Not sure where I am (board MeetWait) is MeetHereTest's: with Find open the emulator's GPS sends a fresh fix at
    # once, and with location off Find shows its own "Your location is off" page instead of the sheet.
    a.hook("mosh_me")  # a fresh, sure fix at the synthetic point
    time.sleep(4)
    r.check("Meet me here asks where you are", a.tap("Meet me here") and wait(lambda: "Where are you?" in a.texts(), 6, 1), a.texts()[:14])
    tx = a.texts()
    r.check("it names who gets it and until when", any(t.startswith(f"{b.name} sees this spot until") for t in tx), tx)
    r.check("near-chips and the pin picker are offered", all(c in tx for c in ("Main stage", "Bar", "Food", "Toilets", "Entrance"))
            and "Pick another spot on the map" in tx, tx)
    a.tap("Bar"); time.sleep(0.5)
    r.check("Send names the friend", a.tap(f"Send to {b.name}"), a.texts()[-8:])
    r.check("friend receives it with the chip word", wait(lambda: b.state_of(a).get("meeting_label") == "Bar", 120))
    r.check("Find shows the spot and Meet-up", wait(lambda: any(t.startswith("Bar · ") for t in a.texts()) and "Meet-up" in a.texts(), 10, 1),
            a.texts()[:16])
    a.tap("Meet-up"); time.sleep(2)
    tx = a.texts()
    r.check("its page says it's mine and offers End, Move it, Map", any(t.startswith("Yours, until") for t in tx)
            and all(x in tx for x in ("End the meet-up", "Move it", "Map")), tx[-12:])
    a.tap("End the meet-up")
    r.check("End asks first and names who loses it", wait(lambda: "End the meet-up?" in a.texts(), 4, 1)
            and f"The spot disappears for {b.name} too." in a.texts(), a.texts()[-8:])
    a.tap("Keep it"); time.sleep(1)
    r.check("'Keep it' keeps it", "End the meet-up" in a.texts() and b.state_of(a).get("meeting_label") == "Bar")
    a.tap("End the meet-up")
    a.tap("End it")
    r.check("ended for the friend", wait(lambda: b.state_of(a).get("meeting_label") is None, 120))
    r.check("Find offers Meet me here again", wait(lambda: "Meet me here" in a.texts(), 10, 1), a.texts()[-8:])
    a.tab("Chats")  # Find closed: no reason left for At a gig but the 10-minute tail


def sc_remove_friend(r: Run):
    """Destructive: A removes B. Friendship is restored afterwards for later scenarios."""
    a, b = r.a, r.b
    r.check("A opens B's page from Chats", open_friend_page(a, b), a.texts()[:12])
    a.tap("Remove")
    r.check("confirm dialog names the friend", any(t.startswith(f"Remove {b.name}?") for t in a.texts()))
    a.tap("Cancel")
    r.check("Cancel keeps the friend", a.state_of(b).get("is_friend"))
    a.tap("Remove")
    a.tap(f"Remove {b.name}", last=True)
    r.check("removed on A", wait(lambda: not a.state_of(b).get("is_friend"), 15))
    b.hook("mosh_help", action="raise")
    time.sleep(20)
    r.check("B's Help no longer reaches A", not help_seen(r, a, b))
    b.hook("mosh_help", action="cancel")
    befriend(r)

def sc_block_and_unblock(r: Run):
    """1.8 (W5.4). Destructive, restores friendship: A blocks B from B's profile; Preferences lists B under Blocked;
    Unblock takes B off the list."""
    a, b = r.a, r.b
    try:
        r.check("A opens B's page from Chats", open_friend_page(a, b), a.texts()[:12])
        r.check("A blocks B", a.tap("Block") and a.tap(f"Block {b.name}", last=True))
        r.check("B is no longer A's friend", wait(lambda: not a.state_of(b).get("is_friend"), 15))
        open_you_page(a, "Settings")
        r.check("Settings counts one blocked person", "1 person" in a.texts(), a.texts()[:20])
        a.tap("Blocked"); time.sleep(1.5)
        r.check("Blocked lists B, with no date", b.name in a.texts() and f"Unblock {b.name}" in a.texts()
                and not any(t.startswith("Blocked ") for t in a.texts()), a.texts()[:12])
        r.check("A unblocks B (one tap, as on the board)", a.tap(f"Unblock {b.name}"))
        time.sleep(1)
        r.check("B is off the Blocked list", f"Unblock {b.name}" not in a.texts(), a.texts()[:12])
        a.sh("input keyevent 4")
    finally:
        a.sh("input keyevent 4")
        befriend(r)


def sc_nearby_alert(r: Run):
    """1.9 task 6.8 (boards ProfileNearby, NearbyShade, NearbyIn): A asks to hear when B is nearby; B's Bluetooth goes off
    for over 10 minutes and comes back; A gets one quiet, private notification and a strip on Find. Emulators do link
    over Bluetooth (netsim). Takes about 14 minutes. Mesh Lab on two physical phones is still needed before release."""
    a, b = r.a, r.b
    label = f"Tell me when {b.name} is nearby"
    try:
        r.check("A opens B's page from Chats", open_friend_page(a, b), a.texts()[:12])
        if label not in a.texts():
            a.sh("input swipe 540 1600 540 900 300"); time.sleep(1)
        r.check("the page offers the switch", a.tap(label), a.texts()[:16])
        # Leave B's page and the chat it was opened from: each has its own Find button, the lowest "Find" on screen,
        # which tab("Find") would tap instead of the tab.
        a.sh("input keyevent 4"); time.sleep(1)
        if "Back to chats" in a.texts():
            a.sh("input keyevent 4"); time.sleep(1)
        time.sleep(70)  # one minute tick sees B in range: no news
        r.check("no notification while B was in range all along", f"{b.name} is nearby" not in a.sh("dumpsys notification --noredact"))
        b.bluetooth(False)
        time.sleep(11 * 60 + 30)
        b.bluetooth(True)
        shade = lambda: (lambda d: d if f"{b.name} is nearby" in d else None)(a.sh("dumpsys notification --noredact"))
        got = wait(shade, 240, 10)
        r.check("A is told B is nearby", got is not None)
        # dumpsys may not print the public version: check the private one here; LockedCopyTest checks the public words.
        r.check("the notification is private, on the quiet nearby channel",
                got is not None and "channel=mosh_nearby" in got and "vis=PRIVATE" in got and f"{b.name} is nearby" in got)
        a.launch(); a.tab("Find"); time.sleep(2)
        r.check("Find shows the strip", f"{b.name} is nearby" in a.texts(), a.texts()[:12])
    finally:
        b.bluetooth(True)
        open_friend_page(a, b)
        if label in a.texts():
            nodes = [n for t, _, n in a.nodes() if t == label]
            if any('checked="true"' in n for n in nodes):
                a.tap(label)
        a.sh("input keyevent 4")


def sc_wipe(r: Run):
    """Destructive: Erase everything with Help on sends a final cancel and clears MoshGrid data."""
    a, b = r.a, r.b
    a.hook("mosh_help", action="raise")
    r.check("friend has A's Help before wipe", wait(lambda: help_seen(r, b, a), 120))
    a.launch()
    r.check("my Help counts toward At a gig before the wipe", (a.hook("power") and a.hook("mosh_prefs").get("auto_gig_day") or 0) > 0,
            a.hook("mosh_prefs"))
    r.check("Looking for B is saved before the wipe", a.hook("looking_start", peer=b.peer_id).get("started") is True
            and a.hook("mosh_prefs").get("looking_for") == 1, a.hook("mosh_prefs"))
    # 1.9 (5.2): "Until 06:00" is a MoshPrefs key too.
    r.check("Until 06:00 is set before the wipe", (a.hook("mosh_prefs", share_until="six").get("share_until_ms") or 0) > 0, a.hook("mosh_prefs"))
    # 1.9 (5.4): Erase everything is the last row of Settings.
    open_you_page(a, "Settings")
    if not a.tap("Erase everything", within=2):
        a.sh("input swipe 540 1800 540 600 300"); time.sleep(1)
    if not r.check("Erase row found", "Erase everything?" in a.texts() or a.tap("Erase everything")):
        return
    time.sleep(1)
    r.check("asks to confirm", "Erase everything?" in a.texts())
    a.tap("Erase everything", last=True)
    r.check("setup shows again", wait(lambda: "Get started" in a.texts(), 30))
    r.check("A's Help stopped", a.hook("mosh_help", action="status").get("alert_id") is None)
    # 1.9 keys in MoshPrefs (meet_audience, auto_gig_day, auto_gig_used_ms, share_until_ms, nearby_watch, looking_for) are back to their defaults.
    pr = a.hook("mosh_prefs")
    r.check("1.9 settings wiped", pr.get("meet_audience") == -1 and pr.get("auto_gig_used_ms") == 0
            and (pr.get("auto_gig_day") or 0) < 0 and pr.get("share_until_ms") == 0 and not pr.get("nearby_watch")
            and pr.get("looking_for") == 0, pr)
    r.check("friend got the final cancel", wait(lambda: not help_seen(r, b, a), 150))

# --- scenarios added for 1.4 (groups, sharing and internet switches, invites) ------------------

def open_you_page(p: Phone, row: str):
    p.launch()
    # A page left open (Back from Report a problem lands on Help and about) hides the tabs: back out to them first.
    for _ in range(3):
        if "You" in p.texts():
            break
        p.sh("input keyevent 4"); time.sleep(1)
    p.tab("You")
    time.sleep(1)
    # 1.7.5: You is grouped; the lower rows can sit below the fold on a small screen.
    if not p.tap(row, within=2):
        p.sh("input swipe 500 1500 500 500 400"); time.sleep(1)
        p.tap(row)
    time.sleep(1.5)


def set_switch(p: Phone, page: str, label: str, on: bool, key: str, other: Phone):
    """Flip a switch in You > page through the UI until the app reports [key] == on."""
    open_you_page(p, page)
    if p.state_of(other).get(key) != on:
        p.tap(label, last=True)
        time.sleep(2)
    p.sh("input keyevent 4")
    return p.state_of(other).get(key) == on


def group_of(p: Phone, other: Phone, name: str):
    return next((g for g in p.state_of(other).get("groups") or [] if g.get("name") == name), None)


def make_group(a: Phone, b: Phone, name: str) -> bool:
    """1.9 (board NewGroup): New > New group, tick B, "Make group with 1". There is no name field: the group is named
    after its members, so the test renames it in Group info (Rename) to find it again by `name`."""
    if not new_menu(a, "New group"):
        return False
    time.sleep(1.5)
    a.tap(b.name); a.tap("Make group with 1")
    if not wait(lambda: group_of(a, b, b.name), 15):
        return False
    time.sleep(1.5)
    hits = [bd for t, bd, _ in a.nodes() if t == b.name]
    if hits:
        a.tap_bounds(min(hits, key=lambda bd: bd[1]))  # the header opens Group info
    if not a.tap("Rename"):
        return False
    a.tap(b.name, last=True)
    a.sh("input keyevent 123")  # end of the field
    for _ in range(len(b.name) + 2):
        a.sh("input keyevent 67")
    a.type_text(name); a.tap("Save"); time.sleep(1)
    a.sh("input keyevent 4"); time.sleep(1)  # back to the group chat
    return bool(wait(lambda: group_of(a, b, name), 10))


def sc_group_draft(r: Run):
    """1.8 (W5.4): text typed in a group chat and not sent is still there after leaving the chat and after a restart."""
    a, b = r.a, r.b
    name, tok = "E2Edraft", run_token()
    text = f"e2edraft{tok}"

    def open_group():
        a.launch(); a.tab("Chats"); time.sleep(1)
        return a.tap(name, starts=True) and (time.sleep(2) or True)

    if not group_of(a, b, name):
        r.check("A has the group", make_group(a, b, name))
        a.sh("input keyevent 4"); time.sleep(1)
    r.check("A opens the group", open_group())
    a.tap("Message"); a.type_text(text); time.sleep(1)
    a.sh("input keyevent 4"); time.sleep(0.5)  # keyboard
    a.sh("input keyevent 4"); time.sleep(1)    # leave the chat
    r.check("the draft is there after leaving and coming back", open_group() and text in a.texts(), a.texts()[-6:])
    a.stop(); a.launch(6)
    r.check("the draft survives a restart", open_group() and text in a.texts(), a.texts()[-6:])
    a.tap("Send"); time.sleep(2)
    r.check("sending clears it", text not in [t for t, b_, n in a.nodes() if "EditText" in n])
    a.sh("input keyevent 4")


def sc_location_sharing(r: Run):
    """Location sharing: the friend gets updates while it is on, none while off, and again when on."""
    a, b = r.a, r.b
    for p in (a, b):
        p.sh("true")
        run_adb(p.serial, ["emu", "geo", "fix", "0.25", "0.5"])  # synthetic point (lon, lat)
    r.check("B's sharing is on", set_switch(b, "Who can see me", "Share where I am", True, "sharing", a))
    # 1.9 (5.2): "Until 06:00" keeps a time in MoshPrefs, "Until I stop" clears it.
    open_you_page(b, "Who can see me")
    r.check("B picks Until 06:00", b.tap("Until 06:00") and (time.sleep(1) or True)
            and (b.hook("mosh_prefs").get("share_until_ms") or 0) > int(time.time() * 1000), b.hook("mosh_prefs"))
    r.check("You says until 06:00", (b.sh("input keyevent 4") or True) and (time.sleep(1) or True)
            and any(t.endswith("until 06:00") for t in b.texts()), b.texts()[:16])
    open_you_page(b, "Who can see me")
    r.check("Until I stop clears it", b.tap("Until I stop") and (time.sleep(1) or True)
            and b.hook("mosh_prefs").get("share_until_ms") == 0, b.hook("mosh_prefs"))
    b.sh("input keyevent 4")
    b.hook("mosh_me", n="5", e="5")
    first = wait(lambda: a.state_of(b).get("location_at"), 180, 10)
    r.check("A sees B's location while sharing is on", first)
    r.check("B switches sharing off in the app", set_switch(b, "Who can see me", "Share where I am", False, "sharing", a))
    time.sleep(20)
    before = a.state_of(b).get("location_at")
    b.hook("mosh_me", n="80", e="80")
    # Sharing sends every 15 s (LocationSharer.UPDATE_INTERVAL_MS): three intervals prove it stopped (was 150 s).
    time.sleep(45)
    after = a.state_of(b).get("location_at")
    r.check("no new location reaches A while sharing is off", after == before, (before, after))
    r.check("B switches sharing on again", set_switch(b, "Who can see me", "Share where I am", True, "sharing", a))
    b.hook("mosh_me", n="120", e="120")
    r.check("updates reach A again", wait(lambda: (a.state_of(b).get("location_at") or 0) > (before or 0), 240, 10))


def sc_internet_switch(r: Run):
    """The app's Internet switch: off disconnects the relay and Help waits; on again delivers it."""
    a, b = r.a, r.b
    a.bluetooth(False)  # emulators do link over Bluetooth (netsim): switch it off so the internet is the only route
    r.check("A switches Internet off in the app", set_switch(a, "Phone check", "Use internet", False, "internet", b))
    r.check("A reports offline", wait(lambda: not a.online(), 90))
    routes = a.hook("mosh_help", action="raise").get("routes", {})
    r.check("Help is queued, not sent", routes.get(b.peer_id) in ("QUEUED", None) or routes.get(b.peer_id) != "NOSTR", routes)
    time.sleep(30)
    r.check("B has not got Help while A's Internet is off", not help_seen(r, b, a))
    r.check("A switches Internet on again", set_switch(a, "Phone check", "Use internet", True, "internet", b))
    r.check("A back online", wait(lambda: a.online(), 120))
    r.check("queued Help reaches B", wait(lambda: help_seen(r, b, a), 150))
    a.hook("mosh_help", action="cancel")
    r.check("cancel reaches B", wait(lambda: not help_seen(r, b, a), 120))
    a.bluetooth(True)


def sc_group_both_ways(r: Run):
    """Group made in the UI: the friend gets it, messages go both ways, ticks reach delivered/read."""
    a, b = r.a, r.b
    name = "E2Egang"
    r.check("A has the group (New > New group, no name field, Make group with 1)", make_group(a, b, name))
    r.check("B gets the group", wait(lambda: group_of(b, a, name), 150, 10))
    a.tap("Message")
    a.type_text("e2e_group_hello")
    time.sleep(1)
    a.tap("Send")
    time.sleep(2)
    r.check("B gets A's group message", wait(lambda: any(m["text"] == "e2e_group_hello" for m in (group_of(b, a, name) or {}).get("messages", [])), 150, 10))
    def a_states():
        g = group_of(a, b, name) or {}
        m = next((m for m in g.get("messages", []) if m["text"] == "e2e_group_hello"), {})
        return set(m.get("states", []))
    r.check("A's message reaches delivered", wait(lambda: a_states() & {"DELIVERED", "READ"}, 150, 10), a_states())
    b.launch()
    b.tab("Chats")
    time.sleep(1)
    b.tap(name, starts=True)
    time.sleep(2)
    r.check("A's message shows read once B opens the chat", wait(lambda: "READ" in a_states(), 150, 10), a_states())
    b.tap("Message")
    b.type_text("e2e_group_reply")
    time.sleep(1)
    b.tap("Send")
    r.check("A gets B's reply", wait(lambda: any(m["text"] == "e2e_group_reply" and not m["mine"] for m in (group_of(a, b, name) or {}).get("messages", [])), 150, 10))
    b.sh("input keyevent 4")


def sc_invite_link(r: Run):
    """Destructive-ish: A removes B, B opens A's invite link, sends a request, A accepts: friends again."""
    a, b = r.a, r.b
    link = a.hook("mosh_link").get("link")
    if not r.check("A has an invite link", link and "/add#" in link, link):
        return
    open_friend_page(a, b)
    a.tap("Remove")
    a.tap(f"Remove {b.name}", last=True)
    r.check("not friends before the invite", wait(lambda: not a.state_of(b).get("is_friend"), 15))
    b.sh(f"am start -a android.intent.action.VIEW -d '{link}' -p {PKG}")
    r.check("B is asked to add A", wait(lambda: any(t.startswith(f"Add {a.name}") for t in b.texts()), 15), b.texts()[:12])
    b.tap(f"Ask {a.name}")  # 1.9 board InviteOpened
    r.check("A is not friends until A accepts", not a.state_of(b).get("is_friend"))
    for _ in range(3):
        a.sh("input keyevent 4")
        time.sleep(0.5)
    r.check("A's phone shows a notification for B's request",
            wait(lambda: f"{b.name} wants to be friends" in a.sh("dumpsys notification --noredact"), 150, 10))
    r.check("the request notification has See who it is (board Shade)", "See who it is" in a.sh("dumpsys notification --noredact"))
    r.check("A gets B's request behind the bell", open_requests(r, a))
    r.check("still not friends before Accept", not a.state_of(b).get("is_friend"))
    r.check("the request names B", b.name in a.texts(), a.texts()[:12])
    r.check("A accepts once", accept_once(r, a, b.name, how="used your link"))
    r.check("friends again on A", wait(lambda: a.state_of(b).get("is_friend"), 60))
    r.check("friends again on B", wait(lambda: b.state_of(a).get("is_friend"), 150, 10))


def sc_share_and_report_ui(r: Run):
    """Swap socials (1.9 board SwapSocials: New > Add a friend, the Socials side of the switch) and Report a problem open
    on both phones; with Internet off the report says why it can't send."""
    for p, other in ((r.a, r.b), (r.b, r.a)):
        new_menu(p, "Add a friend"); time.sleep(1.5)
        p.tap("Socials"); time.sleep(1.5)
        tx = p.texts()
        r.check(f"{p.alias} Swap socials shows", "Swap socials" in tx and ("Only your links. Never where you are." in tx or "Add my links" in tx), tx[:10])
        p.tap("Friend"); time.sleep(1)
        r.check(f"{p.alias} Friend side is back on the same page", "Your friend code" in p.texts() and "Send a link instead" in p.texts(), p.texts()[:10])
        p.sh("input keyevent 4")
        open_you_page(p, "Help and about"); p.tap("Report a problem"); time.sleep(1)
        r.check(f"{p.alias} Report a problem opens", "Send" in p.texts() and "Add a screenshot" in p.texts(), p.texts()[:12])
        p.sh("input keyevent 4")
    set_switch(r.a, "Phone check", "Use internet", False, "internet", r.b)
    open_you_page(r.a, "Help and about"); r.a.tap("Report a problem"); time.sleep(1)
    # The line sits under "Send": wait for the page to settle, and scroll only if it is below the fold.
    tries = [0]
    def says_off():
        tx = r.a.texts()
        if any("Internet is off for MoshGrid" in t for t in tx):
            return True
        tries[0] += 1
        if tries[0] > 2 and "Send" in tx:
            r.a.sh("input swipe 540 1600 540 900 300")
        return False
    r.check("Report says Internet is off", wait(says_off, 12), r.a.texts())
    r.a.sh("input keyevent 4")
    set_switch(r.a, "Phone check", "Use internet", True, "internet", r.b)


def heartbeat_exists(p: Phone) -> bool:
    return "heartbeat" in p.sh(f"run-as {PKG} ls files/diagnostics")


def sc_friend_name_over_internet(r: Run):
    """Bluetooth off on both: a friend's message arrives over the internet under their name, never "anon"."""
    a, b = r.a, r.b
    a.bluetooth(False)
    b.bluetooth(False)
    try:
        open_chat(a, b)
        a.tap("Message")
        a.type_text("e2e_name_check")
        time.sleep(1)
        a.tap("Send")
        time.sleep(1)
        a.sh("input keyevent 4")

        def bubble():
            open_chat(b, a)
            hits = [t for t in b.texts() if "e2e_name_check" in t]
            names = [t for t in b.texts() if t.lower().startswith("anon")]
            b.sh("input keyevent 4")
            return (hits, names) if hits else None
        got = wait(bubble, 150, 10)
        r.check("B receives A's message over the internet", got, got)
        if got:
            hits, names = got
            r.check("sender is not shown as anon", not names and not any("anon" in t.lower() for t in hits), (hits, names))
    finally:
        a.bluetooth(True)
        b.bluetooth(True)


def sc_add_friend_invite(r: Run):
    """1.9 Add a friend (boards AddFriend, SendLink, Scan): my code, Scan their code, Send a link instead opens Your link
    with Send it and Make a new link; one scanner takes any code and offers Paste a link and Show my code."""
    p = r.a
    r.check("New > Add a friend opens", new_menu(p, "Add a friend"))
    time.sleep(2)
    tx = p.texts()
    r.check("one page: my code, the switch, scan, link", all(x in tx for x in ("Your friend code", "Friend", "Socials", "Scan their code",
            "Send a link instead")), tx[:16])
    r.check("no together / not together chooser", not any(x in t for t in tx for x in ("Standing together", "Not together yet")), tx[:16])
    p.tap("Send a link instead"); time.sleep(1.5)
    r.check("Your link sheet says what a link does", "Your link" in p.texts() and "Make a new link" in p.texts(), p.texts()[:16])
    p.tap("Send it")
    sheet = lambda t: "Chooser" in t or "Resolver" in t or "intentresolver" in t.lower()
    wait(lambda: sheet(p.top_activity()), 10)
    top = p.top_activity()
    r.check("Send it opens the share sheet", sheet(top), top)
    p.sh("input keyevent 4"); time.sleep(1)
    p.tap("Scan their code"); time.sleep(1.5)
    tx = p.texts()
    r.check("one scanner for every code", "Any MoshGrid code" in tx or "MoshGrid can't use the camera" in tx, tx[:12])
    if "Paste a link" not in tx:
        p.sh("input swipe 540 1600 540 600 300"); time.sleep(1); tx = p.texts()
    r.check("Scan offers paste and my code", "Paste a link" in tx and "Show my code" in tx, tx[:12])
    p.sh("input keyevent 4"); time.sleep(1.5)
    r.check("Back from the scanner returns to my code", "Your friend code" in p.texts(), p.texts()[:12])
    p.sh("input keyevent 4"); time.sleep(1.5)
    tx = p.texts()
    r.check("one Back returns to Chats", on_chats(tx) and "Send a link instead" not in tx, tx[:12])


def sc_add_friend_one_screen(r: Run):
    """W6.1, 1.9: every way in (Chats New sheet, the first-day Chats button, Find ⋮) opens the same Add a friend page with
    Send a link instead, and one Back returns to where it was opened."""
    p = r.a

    def check(entry: str, opened: bool, back_ok, scan: bool = False):
        time.sleep(2)
        tx = p.texts()
        want = ("Any MoshGrid code", "MoshGrid can't use the camera") if scan else ("Send a link instead",)
        r.check(f"{entry}: opens Add a friend", opened and "Add a friend" in tx and "Your friend code" in tx
                and any(w in tx for w in want), tx[:14])
        r.check(f"{entry}: no chooser page", not any("Standing together" in t or "Not together yet" in t for t in tx))
        p.sh("input keyevent 4"); time.sleep(1.5)
        tx = p.texts()
        r.check(f"{entry}: Back returns to where it was opened", "Send a link instead" not in tx and "Your friend code" not in tx and back_ok(tx), tx[:14])

    p.launch(); p.tab("Chats"); time.sleep(1)
    r.check("New sheet lists its three rows", p.tap("New") and wait(lambda: all(x in p.texts() for x in (
        "Add a friend", "New group", "Message several friends")), 5, 1), p.texts()[:14])
    check("New > Add a friend", p.tap("Add a friend"), on_chats)
    p.tab("Find"); time.sleep(1.5)
    r.check("Find has no menu (board Find)", "More options" not in p.texts(), p.texts()[:10])
    p.tab("You"); time.sleep(1)
    r.check("You opens your name and photo", p.tap("Edit name and photo") and wait(lambda: "Your name" in p.texts() and "Save" in p.texts(), 5, 1), p.texts()[:12])
    p.sh("input keyevent 4")


def sc_clean_stop_no_report(r: Run):
    """Stopping MoshGrid on purpose clears the heartbeat (no stop report next start); a kill keeps it."""
    p = r.a
    p.launch()
    r.check("heartbeat written while running", wait(lambda: heartbeat_exists(p), 90, 10))
    p.hook("stop")
    r.check("clean stop clears the heartbeat", wait(lambda: not heartbeat_exists(p), 15))
    p.hook("start")
    r.check("heartbeat back after restart", wait(lambda: heartbeat_exists(p), 120, 10))
    p.stop()
    time.sleep(2)
    r.check("a kill leaves the heartbeat (so real stops are still caught)", heartbeat_exists(p))
    p.launch(6)


def mesh_service_up(p: Phone) -> bool:
    # Running in the foreground: a start Android refused still leaves a record (startRequested, code:DENIED).
    out = p.sh(f"dumpsys activity services {PKG}")
    return "MeshForegroundService" in out and "isForeground=true" in out


def watchdog_armed(p: Phone) -> bool:
    """The 15-minute check is pending (the alarm list's own line, not its history or stats)."""
    return re.search(r"^\s+tag=\*walarm\*:" + re.escape(PKG) + r"/com\.bitchat\.android\.service\.WatchdogReceiver\s*$",
                     p.sh("dumpsys alarm"), re.M) is not None


def sc_watchdog_restart(r: Run):
    """1.8.2: the 15-minute check. Armed after start; it restarts a stopped service when battery is Unrestricted, and
    leaves it alone when it isn't (Android would refuse). Sends the alarm's broadcast directly (adb root)."""
    p = r.a
    keep_on(p)
    p.launch()
    r.check("service running", wait(lambda: mesh_service_up(p), 30, 2))
    r.check("15-minute check armed", watchdog_armed(p))
    fire = f"am broadcast -n {PKG}/com.bitchat.android.service.WatchdogReceiver"
    stop = f"am stopservice -n {PKG}/com.bitchat.android.service.MeshForegroundService"
    p.sh("input keyevent 3")
    p.sh(stop)
    r.check("service stopped", wait(lambda: not mesh_service_up(p), 15, 1))
    p.sh(fire)
    r.check("the check restarts it", wait(lambda: mesh_service_up(p), 20, 2))
    keep_on(p, on=False)
    p.sh(stop)
    wait(lambda: not mesh_service_up(p), 15, 1)
    # Android lets an app start a service for a few seconds after it was on screen: wait that out, like a real check.
    time.sleep(20)
    p.sh(fire)
    time.sleep(8)
    r.check("without Unrestricted Android refuses the start", not mesh_service_up(p))
    # A battery stop saved at 5 minutes by the first wake, still going after 30 (the process stayed alive): the check
    # can't restart it, brings its length up to date and tells the person, once, then stops checking.
    beat = (int(p.sh("date +%s").strip()) - 30 * 60) * 1000
    diag = f"/data/data/{PKG}/files/diagnostics"
    p.sh(f"echo {beat} > {diag}/heartbeat; echo '{beat} 5 BATTERY' > {diag}/last_stop")
    p.sh(fire)
    notes = lambda: p.sh("dumpsys notification --noredact")
    r.check("phone says MoshGrid is off", wait(lambda: "MoshGrid is off" in notes(), 15, 2))
    r.check("the stop's length is brought up to date", p.sh(f"cat {diag}/last_stop").split()[1:2] == ["30"], p.sh(f"cat {diag}/last_stop"))
    r.check("checks stop once told (no waking for nothing)", not watchdog_armed(p))
    p.sh("cmd statusbar expand-notifications"); time.sleep(2)
    p.tap("MoshGrid is off")
    r.check("tapping it turns MoshGrid back on", wait(lambda: mesh_service_up(p), 20, 2))
    r.check("checks start again once it runs", wait(lambda: watchdog_armed(p), 10, 2))
    p.sh("cmd statusbar collapse"); time.sleep(1)
    p.sh(stop); wait(lambda: not mesh_service_up(p), 15, 1)
    p.sh(fire); time.sleep(6)
    r.check("the same stop isn't told twice", "MoshGrid is off" not in notes())
    keep_on(p)
    p.sh("input keyevent 3"); time.sleep(1)
    p.launch(6)
    r.check("service back after opening", wait(lambda: mesh_service_up(p), 30, 2))


def sc_keep_on_setup(r: Run):
    """1.8.2, destructive (clears A; run last, then prepare again): set-up's keep-running step blocks Continue until
    every row is done or passed, and a phone without the settings can still finish."""
    p = r.a
    keep_on(p, on=False)
    p.sh(f"pm clear {PKG}")
    p.launch(6)
    typed = False
    for _ in range(20):
        tx = p.texts()
        if any(t.startswith("Keep MoshGrid on") for t in tx):
            break
        if "Get started" in tx:
            p.tap("Get started"); continue
        if "Your name" in tx and not typed:
            p.tap("Your name"); p.type_text(p.name); time.sleep(1); p.sh("input keyevent 4"); time.sleep(1)
            typed = True; continue
        # Not "Keep running" (1.9 board SetAllow): this test needs the battery row left for the keep-running step.
        asks = [t for t in tx if t.startswith("Allow ") and t != "Allow Keep running"]
        if asks:
            p.tap(asks[0]); time.sleep(1.5)
            for label in ("While using the app", "Allow"):
                if label in p.texts():
                    p.tap(label); break
            continue
        for label in ("Next", "While using the app", "Allow"):
            if label in tx:
                p.tap(label); break
        time.sleep(1)
    tx = p.texts()
    r.check("set-up reaches the keep-running step", any(t.startswith("Keep MoshGrid on") for t in tx), tx[:12])
    r.check("it says what's left", "2 left before you can go on" in tx, tx[:16])
    p.tap("Next"); time.sleep(1.5)
    r.check("Next does nothing while rows are left", any(t.startswith("Keep MoshGrid on") for t in p.texts()))
    for row in range(2):
        p.tap("Fix"); time.sleep(3)
        p.sh("input keyevent 4"); time.sleep(2)  # Android's dialog or page, left without changing anything
        r.check(f"row {row + 1}: a way out after Fix", p.tap("My phone doesn't allow this"), p.texts()[:16])
        time.sleep(1)
    r.check("nothing left", "2 left before you can go on" not in p.texts() and "1 left before you can go on" not in p.texts())
    p.tap("Next")
    r.check("set-up goes on to the last step", wait(lambda: "Add your first friend" in p.texts() and "Later" in p.texts(), 10), p.texts()[:12])
    p.tap("Later")
    r.check("set-up finishes", wait(lambda: "Chats" in p.texts(), 15), p.texts()[:12])
    r.check("the 15-minute check is armed after set-up", wait(lambda: watchdog_armed(p), 15, 2))
    keep_on(p)


def confirm_bluetooth_add_back(r: Run, p: Phone):
    """1.7: a Bluetooth "added you" carries no proof they saw my code, so Accept asks first (1.9: every Accept asks once,
    board AcceptMaya; over Bluetooth it says "Only if you just showed ...")."""
    time.sleep(1)
    tx = p.texts()
    r.check("Accept asks first (Bluetooth request)", any("Only if you just showed" in t for t in tx), tx[:12])
    # The dialog's own button: its title is "Add <name>?", the button "Add <name>" (not any text that starts with "Add ").
    title = next((t for t in tx if t.startswith("Add ") and t.endswith("?")), None)
    r.check("the ask-once dialog has its Add button", title is not None and p.tap(title[:-1]), tx[:12])


def accept_once(r: Run, p: Phone, name: str, how: str | None = None) -> bool:
    """1.9 (board AcceptMaya): Accept in the row, then "Add <name>" in the ask-once dialog, which says why it asks.
    [how]: how the request came, as the dialog says it ("used your link", "scanned your code")."""
    if not p.tap("Accept"):
        return False
    r.check(f"Accept asks once: Add {name}?", wait(lambda: f"Add {name}?" in p.texts(), 5), p.texts()[:12])
    if how:
        r.check(f"the dialog says {name} {how}", any(f"{name} {how}" in t for t in p.texts()), p.texts()[:12])
    r.check("the dialog says friends see where you are", any("Friends see where you are" in t for t in p.texts()), p.texts()[:12])
    return p.tap(f"Add {name}", last=True)


def sc_added_in_person(r: Run):
    """Someone who scanned my code and added me shows as a request with their name; Add back makes them a friend."""
    p = r.b
    p.launch()
    res = p.hook("mosh_added", name="Rhea", nameless="true")
    r.check("request created", res.get("requests", 0) >= 1, res)
    r.check("phone shows a notification: Rhea wants to be friends",
            wait(lambda: "Rhea wants to be friends" in p.sh("dumpsys notification --noredact"), 20, 2))
    p.tab("Chats")
    time.sleep(2)
    r.check("no settings or request strip on Chats", "View" not in p.texts(), p.texts()[:12])
    open_requests(r, p)
    tx = p.texts()
    # How they came is in the ask-once dialog (confirm_bluetooth_add_back: "Only if you just showed Rhea your code").
    r.check("the request names Rhea", "Rhea" in tx, tx[:16])
    r.check("Accept is offered", p.tap("Accept"))
    confirm_bluetooth_add_back(r, p)
    time.sleep(2)
    tx = p.texts()
    r.check("request is gone after Accept", "Friend request" not in tx and "Accept" not in tx, tx[:16])
    p.sh("input keyevent 4")
    time.sleep(1)
    p.tab("Chats")
    r.check("Rhea is now in Chats", wait(lambda: "Rhea" in p.texts(), 20))


def sc_added_back_before_name(r: Run):
    """Add back tapped while only a nameless note had arrived: their name, arriving later, replaces "Friend 1a2b"."""
    p = r.b
    p.launch()
    res = p.hook("mosh_added", nameless="true", added="false")
    r.check("nameless request created", res.get("requests", 0) >= 1, res)
    open_requests(r, p)
    r.check("Accept is offered", p.tap("Accept"))
    confirm_bluetooth_add_back(r, p)
    time.sleep(2)
    p.sh("input keyevent 4")
    time.sleep(1)
    late = p.hook("mosh_added", noise=res.get("noise", ""), nostr=res.get("nostr", ""), name="Tavi")
    r.check("late name accepted", late.get("status") == "ok", late)
    p.tab("Find")
    p.tab("Chats")
    wait(lambda: "Tavi" in p.texts(), 20)
    tx = p.texts()
    r.check("friend shows their name, not Friend xxxx", "Tavi" in tx, tx[:16])


def sc_chat_long_press(r: Run):
    """1.9 (board ChatMenu): holding a chat on Chats opens no menu; the chat's ⋮ has only Mute and Clear chat."""
    p = r.a
    p.launch()
    p.tab("Chats")
    time.sleep(2)
    p.long_press(r.b.name)
    time.sleep(1.5)
    tx = p.texts()
    r.check("holding a chat opens no menu", "Delete chat" not in tx and "Clear chat" not in tx, tx[:12])
    p.sh("input keyevent 4"); time.sleep(1)
    open_chat(p, r.b)
    r.check("chat ⋮ opens", p.tap("More options"))
    time.sleep(1)
    tx = p.texts()
    r.check("chat ⋮ has Mute and Clear chat only", ("Mute" in tx or "Unmute" in tx) and "Clear chat" in tx
            and not any(x in tx for x in ("Delete chat", "View profile", "Alert your friends")), tx[:14])
    p.sh("input keyevent 4"); time.sleep(0.5)
    p.sh("input keyevent 4"); time.sleep(1)


def sc_chat_page(r: Run):
    """1.5.0: a chat opens as a full page with Ring at the top right; the name opens the profile; back returns."""
    a, b = r.a, r.b
    open_chat(a, b)
    tx = a.texts()
    r.check("chat header has Ring", f"Ring {b.name}" in tx, tx)
    r.check("chat header has a back arrow", "Back to chats" in tx, tx[:14])
    r.check("name opens the profile", a.tap(b.name, last=True))  # the header comes after any sender label in the list
    time.sleep(2)
    tx = a.texts()
    r.check("profile shows the location switch", any(t == f"{b.name} can see where I am" for t in tx), tx)
    a.sh("input keyevent 4"); time.sleep(1)
    r.check("back from the profile returns to the chat", f"Ring {b.name}" in a.texts())
    a.sh("input keyevent 4"); time.sleep(1)
    r.check("back from the chat returns to Chats", on_chats(a.texts()), a.texts()[:10])


def sc_message_status(r: Run):
    """1.8: ticks sit in the bubble; a tap opens no pop-up; long-press > Who has it (1.9) shows the steps."""
    a, b = r.a, r.b
    open_chat(a, b)
    a.tap("Message"); a.type_text("e2e_status"); time.sleep(1); a.tap("Send"); time.sleep(8)
    # The tick icon carries "Delivered" for screen readers (content-desc); a visible word would be text=.
    shown = [n for _, _, n in a.nodes() if re.search(r' text="(Delivered|Sent|Read)"', n)]
    r.check("no status word under the bubble", not shown, shown[:3])
    r.check("delivered message has no status line", not any(t in a.texts() for t in
            ("Not delivered yet · still trying", "Not sent · Tap to try again")))
    r.check("tap my message", a.tap("e2e_status", starts=True))
    time.sleep(1.5)
    tx = a.texts()
    r.check("a tap opens no pop-up", "Sent" not in tx and not any("phone" in t or "Read by" in t for t in tx), tx[-14:])
    r.check("long-press opens the actions", a.long_press("e2e_status"))
    time.sleep(1.5)
    r.check("no Try again on a sent message", "Try again" not in a.texts())
    a.tap("Who has it")
    steps = lambda: (lambda tx: tx if "Sent" in tx and any("phone" in t or "Read by" in t for t in tx) else None)(a.texts())
    ok = wait(steps, 10)
    if not ok:
        a.sh("screencap -p /sdcard/mosh_info.png"); subprocess.run(["adb", "-s", a.serial, "pull", "/sdcard/mosh_info.png", os.environ.get("MOSH_E2E_OUT", "/sdcard/..") + "/message_info_fail.png"], capture_output=True)
    r.check("Who has it shows the steps", ok, a.texts()[-14:])
    a.sh("input keyevent 4"); time.sleep(1)


def _internet_only(r: Run, on: bool):
    for p in (r.a, r.b):
        p.bluetooth(not on)


def sc_photo_over_internet(r: Run):
    """1.5.0: a photo with GPS EXIF goes over the relay as WebP <= 100 KB with no EXIF, and is delivered."""
    a, b = r.a, r.b
    _internet_only(r, True)
    try:
        src = a.hook("make_test_jpeg")
        r.check("test photo carries GPS", src.get("gps") is True, src)
        out = a.hook("chat_send_image", peer=b.peer_id, path=src.get("path", ""))
        r.check("sent photo is WebP", out.get("webp") is True, out)
        r.check("sent photo is at most 100 KB", 0 < out.get("bytes", 0) <= 100_000, out)
        r.check("sent photo has no GPS", out.get("gps") is False, out)

        def got():
            m = [x for x in b.hook("chat_media", peer=a.peer_id).get("messages", []) if x.get("type") == "Image"]
            return m[-1] if m else None
        m = wait(got, 120, 5)
        r.check("B receives the photo over the internet", m, m)
        r.check("received photo has no GPS", m and m.get("gps") is False, m)

        def delivered():
            mine = [x for x in a.hook("chat_media", peer=b.peer_id).get("messages", []) if x.get("type") == "Image"]
            return mine and mine[-1].get("status") in ("Delivered", "Read")
        r.check("A's photo shows delivered", wait(delivered, 90, 5))
    finally:
        _internet_only(r, False)


def sc_voice_over_internet(r: Run):
    """1.5.0: a 20 s voice note (synthetic tone) reaches B over the relay."""
    a, b = r.a, r.b
    import tempfile
    tone = Path(tempfile.gettempdir()) / "mosh_e2e_tone.m4a"
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-f", "lavfi", "-i", "sine=frequency=440:duration=20",
                    "-c:a", "aac", "-b:a", "16k", "-ar", "16000", "-ac", "1", str(tone)], check=True)
    a.sh("rm -f /data/local/tmp/e2e_tone.m4a")
    run_adb(a.serial, ["push", str(tone), "/data/local/tmp/e2e_tone.m4a"])
    a.sh(f"cat /data/local/tmp/e2e_tone.m4a | run-as {PKG} sh -c 'cat > cache/e2e_tone.m4a'")
    path = f"/data/user/0/{PKG}/cache/e2e_tone.m4a"
    _internet_only(r, True)
    try:
        r.check("voice note sent", a.hook("chat_send_voice", peer=b.peer_id, path=path).get("status") == "ok")
        got = wait(lambda: [x for x in b.hook("chat_media", peer=a.peer_id).get("messages", []) if x.get("type") == "Audio" and x.get("bytes", 0) > 0], 120, 5)
        r.check("B receives the voice note over the internet", got, got)
    finally:
        _internet_only(r, False)


def sc_ring_over_internet(r: Run):
    """1.5.0: A rings B; B's phone rings; B answers On my way; A sees it."""
    a, b = r.a, r.b
    _internet_only(r, True)
    try:
        b.sh("input keyevent 3"); time.sleep(1)
        res = a.hook("ring", peer=b.peer_id)
        r.check("ring sent", res.get("result") == "Sent", res)
        r.check("B's phone rings", wait(lambda: b.hook("ring_state").get("ringing") is True, 90, 3))
        r.check("A sees it ringing on B's phone", wait(lambda: a.hook("ring_state", peer=b.peer_id).get("received") is True, 60, 3),
                a.hook("ring_state", peer=b.peer_id))
        b.hook("ring_answer", reply="2")
        r.check("A sees On my way", wait(lambda: a.hook("ring_state", peer=b.peer_id).get("answered") == 2, 90, 3))
        r.check("B's ring stops after answering", not b.hook("ring_state").get("ringing"))
    finally:
        _internet_only(r, False)


def _top_activity(p) -> str:
    out = p.sh("dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity'")
    return out or ""


def _screen_on(p) -> bool:
    return "mWakefulness=Awake" in (p.sh("dumpsys power | grep -m1 mWakefulness") or "")


def _ring_record(p: "Phone") -> str:
    """The ring notification's entry in the notification dump ('' if none). Skips the group summary Android
    adds once an app shows several notifications (it is on the same channel but is not the ring)."""
    out = p.sh("dumpsys notification --noredact")
    first = ""
    i = out.find("channel=mosh_ring")
    while i >= 0:
        rec = out[i:i + 3000]
        if "GROUP_SUMMARY" not in rec.split("\n", 1)[0]:
            return rec
        first = first or rec
        i = out.find("channel=mosh_ring", i + 1)
    return first


def sc_ring_in_use(r: Run):
    """1.7.2: B is using another app and has NOT allowed "over other apps" (greyed out for APK installs).
    Like WhatsApp, the ring is a call notification that stays on top with its buttons, not a takeover."""
    a, b = r.a, r.b
    b.sh(f"appops set {PKG} SYSTEM_ALERT_WINDOW deny")
    b.sh("svc power stayon true"); b.sh("input keyevent KEYCODE_WAKEUP")
    try:
        b.sh("am start -W -a android.settings.SETTINGS")
        res = a.hook("ring", peer=b.peer_id)
        r.check("ring sent", res.get("result") == "Sent", res)
        r.check("B gets the ring as a call notification with a full-screen intent",
                wait(lambda: "category=call" in _ring_record(b) and "fullscreenIntent=PendingIntent" in _ring_record(b), 60),
                _ring_record(b)[:400])
        time.sleep(12)   # an ordinary heads-up is gone by now; a call one stays
        r.check("12 s later it is still there", "category=call" in _ring_record(b), _ring_record(b)[:200])
        r.check("MoshGrid did not open over the other app", "Settings" in _top_activity(b), _top_activity(b))
    finally:
        wait(lambda: b.hook("ring_state").get("ringing") is False, 60)   # a ring ends by itself after 30 s
        b.sh("svc power stayon false"); b.sh(f"appops set {PKG} SYSTEM_ALERT_WINDOW default"); b.sh("input keyevent 3")


def sc_full_screen_alerts(r: Run):
    """1.7.1: with B's screen off, a ring and an Alert take over B's screen like a call (lock screen too)."""
    a, b = r.a, r.b
    _internet_only(r, True)
    b.sh("locksettings set-disabled false")   # the test image has no lock screen: use the swipe one
    try:
        b.sh("input keyevent 223"); time.sleep(2)   # screen off (locks)
        res = a.hook("ring", peer=b.peer_id)
        # A ring scenario just before (ring_over_internet) leaves A's once-a-minute limit on B: wait it out, ring again.
        m = re.search(r"TooSoon\(atMs=(\d+)\)", str(res.get("result", "")))
        if m:
            time.sleep(min(70, max(0, int(m.group(1)) / 1000 - time.time())) + 2)   # device clock follows the host
            res = a.hook("ring", peer=b.peer_id)
        r.check("ring sent", res.get("result") == "Sent", res)
        r.check("B's screen turns on with the ring screen",
                wait(lambda: "AlertScreenActivity" in _top_activity(b) and _screen_on(b), 90, 3), _top_activity(b))
        r.check("it says who is ringing", wait(lambda: any(t == f"{a.name} is ringing" for t in b.texts()), 15, 2), b.texts())
        r.check("I'm OK answers from the lock screen", b.tap("I'm OK"))
        r.check("A sees I'm OK", wait(lambda: a.hook("ring_state", peer=b.peer_id).get("answered") == 1, 90, 3),
                a.hook("ring_state", peer=b.peer_id))
        r.check("the ring screen closes", wait(lambda: "AlertScreenActivity" not in _top_activity(b), 15, 2))

        b.sh("input keyevent 223"); time.sleep(2)
        a.hook("mosh_send", peer=b.peer_id, kind="help", token="fs1")
        r.check("B's screen turns on with the Alert screen",
                wait(lambda: "AlertScreenActivity" in _top_activity(b) and _screen_on(b), 90, 3), _top_activity(b))
        t = b.texts()
        r.check("it says who needs help", any("needs help" in x for x in t), t)
        r.check("locked: no note shown", not any("test fs1" in x for x in t), t)
        # Lock screen rule (board InHelpLocked): the name only, no distance or direction.
        r.check("locked: only 'Unlock to see where'", "Unlock to see where" in t and not any(" m away" in x for x in t), t)
        r.check("locked: I'm coming, See where, Silence", all(x in t for x in ("I'm coming", "See where", "Silence")), t)
        a.hook("mosh_send", peer=b.peer_id, kind="help_cancel", token="fs1")
        r.check("the Alert screen closes when they cancel", wait(lambda: "AlertScreenActivity" not in _top_activity(b), 90, 3),
                _top_activity(b))
    finally:
        b.sh("input keyevent 224"); b.sh("wm dismiss-keyguard"); b.sh("locksettings set-disabled true")
        _internet_only(r, False)


def _chat_send(p, to, text: str):
    open_chat(p, to)
    # Only type once the message box has focus (typing elsewhere lands in Chats search).
    if not p.tap("Message"):
        raise AssertionError(f"{p.alias}: no message box in the chat with {to.name}")
    p.type_text(f"{text}")
    time.sleep(1)
    p.tap("Send")
    time.sleep(1)
    p.sh("input keyevent 4")
    time.sleep(1)


def sc_mute_chat(r: Run):
    """1.8 (W5.4), 1.9 (board MuteFor): ⋮ Mute (8 hours) on a 1:1 chat: the chat says so, Chats shows the muted icon, a
    message to backgrounded A doesn't notify; Unmute brings notifications back."""
    a, b = r.a, r.b
    tok = run_token()
    muted_text, back_text = f"e2emuted{tok}", f"e2eunmuted{tok}"

    def notified(text: str) -> bool:
        return text in a.sh("dumpsys notification --noredact")

    try:
        open_chat(a, b)
        r.check("chat ⋮ offers Mute", a.tap("More options") and a.tap("Mute"))
        tx = a.texts()
        r.check("the mute sheet says rings and calls for help still come", f"Mute {b.name}" in tx
                and "Rings and calls for help still come through." in tx and "Until I turn it back on" in tx, tx[-10:])
        r.check("A picks 8 hours", a.tap("For 8 hours"))
        r.check("the chat says it is muted", wait(lambda: any(t.startswith("Muted until ") for t in a.texts()), 5), a.texts()[:12])
        a.sh("input keyevent 4"); time.sleep(1)
        r.check("Chats shows the muted icon", "Muted" in a.texts())
        a.sh("input keyevent 3"); time.sleep(2)
        _chat_send(b, a, muted_text)
        r.check("A gets the message", wait(lambda: a.hook("dm_has", contains=muted_text).get("has") is True, 120))
        time.sleep(5)
        r.check("no notification for the muted chat", not notified(muted_text))
    finally:
        open_chat(a, b)
        unmuted = a.tap("More options") and a.tap("Unmute")
        a.sh("input keyevent 4"); time.sleep(1)
    r.check("A unmutes", unmuted)
    a.sh("input keyevent 3"); time.sleep(2)
    _chat_send(b, a, back_text)
    r.check("after unmuting the message notifies again", wait(lambda: notified(back_text), 120, 3))


def sc_jump_to_latest(r: Run):
    """1.8 (W5.4): scrolled up in a 1:1 chat, new messages don't move the list; a round button says how many came
    in below and jumps back to the latest."""
    a, b = r.a, r.b
    tok = run_token()
    for i in range(30):
        b.hook("dm_send_routed", peer=a.peer_id, content=f"e2ejump{tok} {i}", msg_id=f"e2ejump{tok}-{i}")
    r.check("A gets 30 messages", wait(lambda: a.hook("dm_has", contains=f"e2ejump{tok} 29").get("has") is True, 180))
    open_chat(a, b)
    for _ in range(3):
        a.sh("input swipe 540 700 540 1700 300"); time.sleep(0.5)
    time.sleep(1)
    r.check("scrolled up, the jump button shows", "Jump to latest" in a.texts(), a.texts()[-8:])
    for i in (30, 31):
        b.hook("dm_send_routed", peer=a.peer_id, content=f"e2ejump{tok} {i}", msg_id=f"e2ejump{tok}-{i}")
    r.check("A gets 2 more", wait(lambda: a.hook("dm_has", contains=f"e2ejump{tok} 31").get("has") is True, 120))
    r.check("the button counts them", wait(lambda: "2 new messages. Jump to latest" in a.texts(), 10), a.texts()[-8:])
    r.check("the list didn't jump while reading", f"e2ejump{tok} 31" not in " ".join(a.texts()))
    r.check("tapping it jumps to the latest", a.tap("2 new messages. Jump to latest") and
            wait(lambda: f"e2ejump{tok} 31" in " ".join(a.texts()), 5))
    r.check("the button goes at the latest", not any("Jump to latest" in t for t in a.texts()))
    a.sh("input keyevent 4")


def _home_chats(p):
    p.launch()
    p.tap("Chats")
    time.sleep(2)
    # A leftover search filters the list to nothing: clear it.
    if p.tap("Search chats"):
        p.sh("input keyevent KEYCODE_MOVE_END"); p.sh("input keyevent " + " ".join(["67"] * 20)); p.sh("input keyevent 4")
        time.sleep(1)


def _unread_badge(p, name: str) -> str | None:
    """The number on the friend's row in Chats, if any (a short all-digit text on the row's line)."""
    nodes = p.nodes()
    row = next((b for t, b, _ in nodes if t == name), None)
    if not row:
        return None
    top, bottom = row[1] - 60, row[3] + 90
    for t, b, _ in nodes:
        if t.isdigit() and len(t) <= 3 and top <= b[1] <= bottom and b[0] > 700:
            return t
    return None


def sc_unread_counts(r: Run):
    """1.7.1: messages that arrive while you're on Chats (or the app is closed) show an unread number; opening clears it."""
    a, b = r.a, r.b
    for label, internet in (("nearby", False), ("over the internet", True)):
        _internet_only(r, internet)
        try:
            _home_chats(a)
            a.sh("input keyevent 3"); time.sleep(1)      # A is closed when they arrive
            _chat_send(b, a, f"u1{int(internet)}")
            _chat_send(b, a, f"u2{int(internet)}")
            time.sleep(10)
            _home_chats(a)
            r.check(f"{label}: Chats shows 2 unread from B", wait(lambda: _unread_badge(a, b.name) == "2", 90, 5),
                    [t for t in a.texts()][:30])
            open_chat(a, b); time.sleep(2); a.sh("input keyevent 4"); time.sleep(2)
            r.check(f"{label}: opening the chat clears it", _unread_badge(a, b.name) is None)
            # A read them: B's last message shows Seen (green double tick).
            def seen_on_b():
                open_chat(b, a)
                texts = b.texts()
                if "Remove" in texts and "Message" in texts:   # landed on their profile, not the chat
                    b.tap("Message"); time.sleep(2); texts = b.texts()
                    b.sh("input keyevent 4")
                ok = any(t == "Read" for t in texts)
                b.sh("input keyevent 4")
                return ok
            r.check(f"{label}: B sees Read", wait(seen_on_b, 90, 10))
            # While A sits on Chats (app open), a new message counts too.
            _chat_send(b, a, f"u3{int(internet)}")
            r.check(f"{label}: a message while on Chats shows 1 unread", wait(lambda: _unread_badge(a, b.name) == "1", 90, 5),
                    [t for t in a.texts()][:30])
            open_chat(a, b); time.sleep(2); a.sh("input keyevent 4")
        finally:
            _internet_only(r, False)


def sc_site_shots(r: Run):
    """Website screenshots in dark and light (tools/site_shots.py); not part of `all`."""
    sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
    import site_shots
    only = [x for x in os.environ.get("SITE_SHOTS_ONLY", "").split(",") if x] or None
    site_shots.run(r.a, r.b, only)
    r.check("site screenshots written", True)


def sc_find_flash(r: Run):
    """1.7: close-range Find. A asks B to flash; B is asked; B says yes; A sees it flashing; B stops; A sees it stopped."""
    a, b = r.a, r.b
    _internet_only(r, True)
    try:
        res = a.hook("flash_ask", peer=b.peer_id)
        r.check("flash ask sent", res.get("sent") is True, res)
        r.check("B is asked to flash", wait(lambda: b.hook("flash_state").get("asked") is True, 90, 3))
        r.check("B's ask rings like a call (1.7.5)", wait(lambda: "mosh_find_flash_call" in b.sh("dumpsys notification --noredact"), 15, 1))
        acc = b.hook("flash_accept", peer=a.peer_id)
        r.check("B accepts and flashes", acc.get("accepted") is True and b.hook("flash_state").get("flashing_here") is True, acc)
        r.check("A sees B flashing", wait(lambda: a.hook("flash_state", peer=b.peer_id).get("out") == "FLASHING", 90, 3),
                a.hook("flash_state", peer=b.peer_id))
        b.hook("flash_stop")
        r.check("B stops flashing", b.hook("flash_state").get("flashing_here") is False)
        r.check("A sees B stopped", wait(lambda: a.hook("flash_state", peer=b.peer_id).get("out") == "STOPPED", 90, 3),
                a.hook("flash_state", peer=b.peer_id))
    finally:
        _internet_only(r, False)


def sc_find_found(r: Run):
    """1.7.5: Found them. A's Finding page for B is close (stand-in readings); A lights up B's phone; B accepts;
    A taps "Found B": the page closes and B's light goes off."""
    a, b = r.a, r.b
    _internet_only(r, True)
    try:
        # Tapping the row opens the Finding page (1.8.1: no separate button on it).
        opened = open_find_on(a, b, tell=False)
        r.check("B's row opens from Find's list", opened, a.texts()[:20])
        if not opened:
            return
        a.hook("close_demo", name=b.name, seconds="60")
        # 1.9 (boards FindClose, FindNext): close, "Light up B's phone"; right beside B, "Light up their phone" and "Found B".
        r.check("A's arrow page is close range", wait(lambda: any(x in a.texts() for x in (f"Light up {b.name}'s phone", "Light up their phone")),
                20, 1), a.texts()[:20])
        a.tap(f"Light up {b.name}'s phone") or a.tap("Light up their phone")
        r.check("A sees Found B right beside B", wait(lambda: f"Found {b.name}" in a.texts(), 70, 2), a.texts()[:20])
        r.check("B is asked to flash", wait(lambda: b.hook("flash_state").get("asked") is True, 90, 3))
        acc = b.hook("flash_accept", peer=a.peer_id)
        r.check("B flashes", acc.get("accepted") is True and b.hook("flash_state").get("flashing_here") is True, acc)
        r.check("A taps Found B", a.tap(f"Found {b.name}"))
        r.check("A's Finding page closes", wait(lambda: f"Found {b.name}" not in a.texts(), 10, 1))
        r.check("B's light goes off", wait(lambda: b.hook("flash_state").get("flashing_here") is False, 90, 3),
                b.hook("flash_state"))
    finally:
        b.hook("flash_stop")
        _internet_only(r, False)


def sc_improve_sends(r: Run):
    """1.7.6: Help improve MoshGrid sends Find results to the receiver (a local copy of server/improve) after a
    yes; a 1.7.5 yes is asked again first; turning it off deletes what's kept and waiting."""
    a, b = r.a, r.b
    port = 7778
    db = Path(tempfile.mkdtemp()) / "improve.db"
    server = subprocess.Popen([sys.executable, str(REPO / "server/improve/improve.py")],
                              env={**os.environ, "PORT": str(port), "IMPROVE_DB": str(db)},
                              stdout=subprocess.DEVNULL, stderr=subprocess.STDOUT)
    time.sleep(1.5)
    page, switch = "Settings", "How searches went"

    def rows():
        if not db.exists():
            return []
        with sqlite3.connect(db) as c:
            return c.execute("SELECT * FROM find_results").fetchall()

    try:
        if server.poll() is not None:
            r.check("receiver started", False, f"port {port} in use?")
            return
        a.hook("improve_endpoint", url=f"http://10.0.2.2:{port}/v1/find")
        # A phone that said yes in 1.7.5 is asked before anything is sent.
        a.hook("improve_legacy")
        open_you_page(a, page)
        r.check("a 1.7.5 yes is asked about sending", wait(lambda: a.tap("Send them"), 10, 1), a.texts()[:20])
        st = a.hook("improve_state")
        r.check("yes to sending is saved", st.get("send") is True and st.get("asked") is True, st)
        a.sh("input keyevent 4"); time.sleep(1)
        # A search is kept, queued, and waits hours before it goes.
        before = int(a.hook("improve_state").get("unsent") or 0)
        r.check("A opens Find on B", open_find_on(a, b))
        a.sh("input keyevent 4"); time.sleep(2)
        st = a.hook("improve_state")
        r.check("the search waits to be sent", int(st.get("unsent") or 0) == before + 1, st)
        wait_ms = int(st.get("send_at") or 0) - int(time.time() * 1000)
        r.check("it waits 2 to 8 hours", 115 * 60_000 <= wait_ms <= 8 * 3_600_000, wait_ms)
        a.hook("improve_send_now")
        r.check("the batch is sent", wait(lambda: a.hook("improve_state").get("unsent") == 0, 30, 2), a.hook("improve_state"))
        got = rows()
        r.check("the receiver stored it", len(got) >= 1 and got[-1][0] == "stopped", got[-3:])
        r.check("only words and a date are stored", all(len(row) == 8 and ":" not in row[-1] for row in got), got[-3:])
        # Off deletes what's kept and waiting.
        open_you_page(a, page)
        a.tap(switch, last=True); time.sleep(2)
        st = a.hook("improve_state")
        r.check("turning it off deletes what was kept", st.get("opt_in") is False and st.get("kept") == 0 and st.get("unsent") == 0, st)
        a.sh("input keyevent 4")
    finally:
        a.hook("improve_endpoint")
        server.terminate()
        server.wait(10)


def find_face(a: Phone, b: Phone):
    """B on A's Find page (1.9, no List): B's face on the compass ("B · 40 m", "B needs help"), the "B is with you" chip,
    or B's row in the "not showing" sheet. Returns the bounds to tap, or None."""
    ns = a.nodes()
    hit = next((bx for t, bx, _ in ns if t.startswith(f"{b.name} · ") or t in (f"{b.name} is with you", f"{b.name} needs help")), None)
    if hit is not None:
        return hit
    line = next((bx for t, bx, _ in ns if t.endswith("isn't showing") or t.endswith("aren't showing")), None)
    if line is None:
        return None
    a.tap_bounds(line, 1.5)
    # The sheet's row reads "B" (or B's name and its line merged into one node).
    return next((bx for t, bx, _ in a.nodes() if t == b.name or (t.startswith(b.name) and "showing" not in t and t[len(b.name):][:1] in (",", "\n", " "))), None)


def on_arrow_page(p: Phone, name: str) -> bool:
    """The arrow page for [name] (1.9: the header is their name, not "Finding X"), in any of its states."""
    tx = p.texts()
    return name in tx and any(x in tx for x in ("Ring", "Message", f"Ring {name}", f"Message {name}", f"Found {name}"))


def apart(r: "Run", on: bool = True) -> bool:
    """1.9: within 20 m the arrow page is the close one (board FindClose: Light up, no Stop), and both emulators sit at
    the same synthetic point. [on]: B's emulator moves about 80 m north of A's (synthetic points only), and A waits for
    a newer place from B. Off: B is back at A's point."""
    a, b = r.a, r.b
    if not (a.is_emulator() and b.is_emulator()):
        return False
    before = a.state_of(b).get("location_at") or 0
    run_adb(a.serial, ["emu", "geo", "fix", "0.25", "0.5"])
    run_adb(b.serial, ["emu", "geo", "fix", "0.25", "0.5007" if on else "0.5"])
    if wait(lambda: (a.state_of(b).get("location_at") or 0) > before, 30, 3):
        return True
    # Over the internet only (Bluetooth off) a place goes at most every 5 minutes: B sends its new one now.
    b.hook("mosh_send", peer=a.peer_id, kind="location", lat="0.5007" if on else "0.5", lon="0.25")
    return bool(wait(lambda: (a.state_of(b).get("location_at") or 0) > before, 60, 3))


def open_find_on(a: Phone, b: Phone, tell: bool = True) -> bool:
    """A: Find, then B's face (the arrow page for B). [tell]: then "Tell B I'm coming", which is what asks B to
    stay put (1.8.1). Both test phones can be at the same spot, where the button gives way to "look up": then by hook.
    No fix on A shows "Finding where you are" and no faces: A gets the synthetic point by hook first."""
    a.launch(); a.tab("Find"); time.sleep(1.5)
    if "Finding where you are" in a.texts():
        a.hook("mosh_me"); time.sleep(4)
    face = wait(lambda: find_face(a, b), 12, 2)
    if face is None:
        return False
    a.tap_bounds(face); time.sleep(3)
    if not on_arrow_page(a, b.name):
        return False
    if tell and not (f"Tell {b.name} I'm coming" in a.texts() and a.tap(f"Tell {b.name} I'm coming")):
        a.hook("session_start", peer=b.peer_id)
    return True


def sc_friend_battery(r: Run):
    """1.8 (W5.4): a friend's battery from their location update shows on their arrow page (1.9; was Find's list) and on their
    profile; low in amber words."""
    a, b = r.a, r.b

    def level(pct: int):
        # The phone's real level: B's own sharing sends it too and would overwrite a made-up one.
        subprocess.run(["adb", "-s", b.serial, "emu", "power", "capacity", str(pct)], capture_output=True)
    if not b.is_emulator():
        r.skip("friend's battery", "needs an emulator to set the battery level")
        return
    level(9)
    try:
        apart(r)  # B's own sharing may be quiet here; the made-up place below is 80 m off too
        time.sleep(3)
        before = a.state_of(b).get("location_at") or 0
        b.hook("mosh_send", peer=a.peer_id, kind="location", battery="9", lat="0.5007", lon="0.25")  # where apart() put B
        # A newer one than A already had, not an old one left by an earlier scenario.
        r.check("A has B's new location", wait(lambda: (a.state_of(b).get("location_at") or 0) > before, 60))
        # 1.9 (R14): the arrow page shows it (Find's List is gone).
        r.check("A opens B's arrow page", open_find_on(a, b, tell=False), a.texts()[:12])
        r.check("B's arrow page shows the low battery", wait(lambda: any("battery low, 9%" in t.lower() for t in a.texts()), 30), a.texts())
        a.sh("input keyevent 4"); time.sleep(1)
        r.check("B's profile shows the battery", open_friend_page(a, b) and wait(lambda: "Battery low, 9%" in a.texts(), 10), a.texts())
        # (A level of 0, "couldn't read it", showing nothing is a unit test.)
        a.sh("input keyevent 4"); a.sh("input keyevent 4")
    finally:
        level(100)
        apart(r, False)


def sc_find_stay_put(r: Run):
    """1.8.1: "Tell B I'm coming" (not opening Find) asks B to stay put; B says yes; A sees it; B's phone sends fast until A leaves Find."""
    a, b = r.a, r.b
    _internet_only(r, True)
    try:
        r.check("A looks at B's compass", open_find_on(a, b, tell=False))
        time.sleep(15)
        r.check("looking alone tells B nothing", f"{a.name} is coming to you" not in b.sh("dumpsys notification --noredact")
                and not a.hook("session_state", peer=b.peer_id).get("finding"))
        a.tab("Find"); time.sleep(1.5)
        r.check("tapping Find again leaves B's arrow page", wait(lambda: any(t.startswith("Compass: friends around you") for t in a.texts())
                and not on_arrow_page(a, b.name), 6, 1), a.texts()[:8])
        r.check("A tells B", open_find_on(a, b))
        r.check("B is asked to stay put", wait(lambda: f"{a.name} is coming to you" in b.sh("dumpsys notification --noredact"), 90, 3))
        b.hook("session_answer", peer=a.peer_id, stay="true")
        r.check("B is staying put", b.hook("session_state").get("being_found") is True, b.hook("session_state"))
        r.check("A knows B is staying put", wait(lambda: a.hook("session_state", peer=b.peer_id).get("mine") == 1, 90, 3), a.hook("session_state", peer=b.peer_id))
        # 1.7.7: over the internet too, B's position keeps coming during the search (was once per 5 minutes).
        def b_fix_at():
            return a.hook("mosh_state", peer=b.peer_id).get("location_at") or 0
        first = b_fix_at(); seen = {first}
        def two_newer():
            seen.add(b_fix_at())
            return len([t for t in seen if t and t > first]) >= 2
        r.check("A gets B's position again and again over the internet", wait(two_newer, 90, 3), sorted(seen))
        a.sh("input keyevent 4"); time.sleep(2)
        # 1.8: leaving the page keeps the search; Stop on "Finding B" ends it.
        time.sleep(10)
        r.check("A leaving Find keeps B staying put", b.hook("session_state").get("being_found") is True, b.hook("session_state"))
        a.hook("session_stop", peer=b.peer_id)
        r.check("A's Stop frees B", wait(lambda: b.hook("session_state").get("being_found") is False, 90, 3), b.hook("session_state"))
    finally:
        _internet_only(r, False)


def sc_find_alert_resend(r: Run):
    """1.8 (W3): A's first ask to B is lost (debug hook drops it) and A leaves the Finding page at once. B still gets
    "A is coming to find you" from a later copy, A's page shows it reached B's phone, B is alerted once, and only
    A's "Stop" (1.9; was "Stop finding") takes B's alert away. B's alert outlives the 2-minute ring while A searches."""
    a, b = r.a, r.b
    ask = f"{a.name} is coming to you"
    def b_asked():
        return ask in b.sh("dumpsys notification --noredact")
    _internet_only(r, True)
    try:
        r.check("B is 80 m from A (the close page has no Stop)", apart(r))
        a.hook("session_drop_starts", count="1")
        r.check("A opens Find on B", open_find_on(a, b))
        a.sh("input keyevent 4"); time.sleep(2)
        r.check("A's search goes on after leaving the page", a.hook("session_state", peer=b.peer_id).get("finding") is True,
                a.hook("session_state", peer=b.peer_id))
        r.check("A has the Finding B notification", f"Finding {b.name}" in a.sh("dumpsys notification --noredact"))
        # Internet copies go at most once a minute (Bluetooth is off here): the next one leaves ~60 s after the first.
        r.check("B is asked although the first ask was lost", wait(b_asked, 120, 3))
        asked_at = time.time()
        r.check("A learns the alert reached B", wait(lambda: a.hook("session_state", peer=b.peer_id).get("reached") is True, 60, 3),
                a.hook("session_state", peer=b.peer_id))
        sends = a.hook("session_state", peer=b.peer_id).get("sends")
        time.sleep(70)
        r.check("A stops resending once B confirmed", a.hook("session_state", peer=b.peer_id).get("sends") == sends,
                (sends, a.hook("session_state", peer=b.peer_id)))
        r.check("B's alert is still there (leaving the page sent no stop)", b_asked())
        # 1.8: the alert outlives the 2-minute ring while A still searches (it calms to a quiet notification).
        time.sleep(max(0.0, 130 - (time.time() - asked_at)))
        r.check("B's alert is still there after 2 minutes", b_asked())
        open_find_on(a, b)
        r.check("A's page says it reached B's phone", wait(lambda: f"{b.name}'s phone got it" in a.texts(), 10, 1), a.texts()[:10])
        r.check("A taps Stop", a.tap("Stop"))
        r.check("A's arrow page closes", wait(lambda: not on_arrow_page(a, b.name), 10, 1))
        r.check("Stop takes B's alert away", wait(lambda: not b_asked(), 20, 2))
        r.check("A's Finding B notification is gone", f"Finding {b.name}" not in a.sh("dumpsys notification --noredact"))
    finally:
        a.hook("session_drop_starts", count="0")
        a.hook("session_stop")
        apart(r, False)
        _internet_only(r, False)


def sc_find_walk_direction(r: Run):
    """1.7.4: direction from walking. A's Find compass is open; a stand-in compass and walk (debug hook, synthetic
    friend 4 m E, 14 m N of the start) feed B's signal; A finds a direction after the walk and drops it once B's signal stops."""
    a, b = r.a, r.b
    _internet_only(r, True)   # no real Bluetooth readings mixed into the stand-in's
    a.tab("Find")
    time.sleep(2)
    try:
        res = a.hook("walk_demo", name=b.name, fx="4", fy="14", legs="0:8,90:8,200:7")
        r.check("walk stand-in started", res.get("status") == "ok", res)
        key = str(res.get("peer", ""))[:8]
        def walk_state():
            v = a.hook("close_trace").get(key)
            return v if isinstance(v, dict) else {}
        r.check("A sees it walking", wait(lambda: walk_state().get("walking") is True, 15, 1), walk_state())
        r.check("a direction after the walk", wait(lambda: walk_state().get("walk_answer") is True, 40, 1), walk_state())
        st = walk_state()
        r.check("the path is about the walk's length", 18 <= (st.get("walked_m") or 0) <= 40, st)
        r.check("the trace holds no path, only yes/no and metres",
                not any(k in st for k in ("x", "y", "path", "points")), sorted(st))
        r.check("no direction once B's signal stops", wait(lambda: a.hook("close_trace").get("status") == "ok" and
                not walk_state().get("walk_answer"), 60, 2), walk_state())
    finally:
        a.hook("compass_set")
        _internet_only(r, False)


def sc_qr_add_over_internet(r: Run):
    """1.6: B scans A's friend code with Bluetooth off; A gets "B added you" over the internet; Add back makes them friends."""
    a, b = r.a, r.b
    a.hook("favorite_set", peer=b.peer_id, enabled=False)
    b.hook("favorite_set", peer=a.peer_id, enabled=False)
    r.check("not friends before the scan", wait(lambda: not a.state_of(b).get("is_friend") and not b.state_of(a).get("is_friend"), 15))
    _internet_only(r, True)
    try:
        qr = a.hook("my_qr").get("qr", "")
        r.check("A has a friend code", qr.startswith("bitchat://") or "verify" in qr, qr[:40])
        res = b.hook("scan_qr", qr=qr)
        r.check("B's scan adds A with no Bluetooth", res.get("added") is True, res)
        r.check("A's phone shows a notification: B wants to be friends",
                wait(lambda: f"{b.name} wants to be friends" in a.sh("dumpsys notification --noredact"), 120, 5))
        r.check("A opens the request from the bell", open_requests(r, a))
        r.check("A accepts once", accept_once(r, a, b.name))
        r.check("friends again on A", wait(lambda: a.state_of(b).get("is_friend"), 60))
        # The row says "Added. ..." only with no messages yet; after earlier scenarios it shows the last one. Either
        # way it must be scrolled into view on a long list.
        r.check("A lands on Chats with B's row in view (1.7.5)", wait(lambda: (lambda tx: any(t.startswith("Added. ") for t in tx)
                or (b.name in tx and "Back to chats" not in tx and "Chats" in tx))(a.texts()), 15, 1), a.texts()[:15])
        r.check("friends again on B", wait(lambda: b.state_of(a).get("is_friend"), 150, 10))
        r.check("no Verified notification on either phone",
                not any(x in p.sh("dumpsys notification --noredact") for p in (a, b) for x in ("Mutual verification", "You verified")))
    finally:
        _internet_only(r, False)
        a.sh("input keyevent 4")


def _safety_words(p: Phone, friend: Phone) -> list[str]:
    open_friend_page(p, friend); time.sleep(1)
    p.tap("Check it's really", starts=True); time.sleep(2)  # 1.9 friend page row
    tx = p.texts()
    i = tx.index("Compare 6 words") if "Compare 6 words" in tx else -1
    words = [t for t in tx[i + 1:] if t.isalpha() and t.islower()][:6] if i >= 0 else []
    for _ in range(4):
        p.sh("input keyevent 4"); time.sleep(0.5)
    return words


def sc_safety_and_about(r: Run):
    """1.6: Safety code explains itself and both phones show the same 6 words; About is short rows."""
    a, b = r.a, r.b
    wa, wb = _safety_words(a, b), _safety_words(b, a)
    r.check("safety code shows 6 words", len(wa) == 6, wa)
    r.check("both phones show the same 6 words", wa == wb and len(wa) == 6, (wa, wb))
    open_you_page(a, "Help and about")
    tx = a.texts()
    r.check("Help and about shows the board's rows", all(x in tx for x in ("Report a problem", "Share MoshGrid", "Privacy", "Terms",
            "Source code", "Who makes this")) and any(t.startswith("MoshGrid ") for t in tx), tx[:24])
    r.check("Help and about hides the maker's links until tapped", "LinkedIn" not in tx)
    a.sh("input keyevent 4")


def sc_short_invite_link(r: Run):
    """1.6: A's short invite link (/add#8 letters) opens on B, B's request reaches A, A accepts: friends again."""
    a, b = r.a, r.b
    link = a.hook("mosh_short_link").get("link", "")
    r.check("A has a short invite link", link.startswith("https://moshgrid.vercel.app/add#") and len(link) <= 41, link)
    a.hook("favorite_set", peer=b.peer_id, enabled=False)
    b.hook("favorite_set", peer=a.peer_id, enabled=False)
    r.check("not friends before the invite", wait(lambda: not a.state_of(b).get("is_friend"), 15))
    b.sh(f"am start -a android.intent.action.VIEW -d '{link}' -p {PKG}")
    r.check("B is asked to add A (looked up on the relay)", wait(lambda: any(t.startswith(f"Add {a.name}") for t in b.texts()), 30, 3),
            b.texts()[:12])
    b.tap(f"Ask {a.name}")  # 1.9 board InviteOpened
    r.check("A's phone shows a notification for B's request",
            wait(lambda: f"{b.name} wants to be friends" in a.sh("dumpsys notification --noredact"), 150, 10))
    r.check("A opens the request from the bell", open_requests(r, a))
    r.check("A accepts once", accept_once(r, a, b.name))
    r.check("friends again on A", wait(lambda: a.state_of(b).get("is_friend"), 60))
    r.check("friends again on B", wait(lambda: b.state_of(a).get("is_friend"), 150, 10))


def sc_find_one_ring(r: Run):
    """1.7.7: A opens Find on B (B rings: stay put?), then asks B to light up; B lighting up answers both: one ring."""
    a, b = r.a, r.b
    _internet_only(r, True)
    try:
        r.check("A opens Find on B", open_find_on(a, b))
        r.check("B is asked to stay put", wait(lambda: f"{a.name} is coming to you" in b.sh("dumpsys notification --noredact"), 90, 3))
        a.hook("flash_ask", peer=b.peer_id)
        r.check("B is asked to light up", wait(lambda: b.hook("flash_state").get("asked") is True, 90, 3))
        b.hook("flash_accept", peer=a.peer_id)
        r.check("lighting up means staying put", wait(lambda: b.hook("session_state").get("being_found") is True, 15, 1), b.hook("session_state"))
        r.check("the stay-put ring is gone", wait(lambda: f"{a.name} is coming to you" not in b.sh("dumpsys notification --noredact"), 15, 1))
        r.check("B's lit-up screen shows where A is", wait(lambda: any(a.name in t and ("here" in t or "·" in t or "close" in t or "way" in t) for t in b.texts()), 20, 2), b.texts()[-8:])
        b.hook("flash_stop")
    finally:
        a.sh("input keyevent 4"); time.sleep(2)
        _internet_only(r, False)


def sc_find_ring_again(r: Run):
    """1.8 (W3.4): a minute after the search started, the arrow page's Ring (1.9: one Ring button in the row; it was
    "Ring again") starts a new search (new id) and B is asked again. Inside the next minute it is a plain ring."""
    a, b = r.a, r.b
    try:
        r.check("B is 80 m from A (the close page has no Stop)", apart(r))
        r.check("A opens Find on B", open_find_on(a, b))
        r.check("B is asked to stay put", wait(lambda: f"{a.name} is coming to you" in b.sh("dumpsys notification --noredact"), 90, 3))
        first = a.hook("session_state", peer=b.peer_id).get("session", "")
        r.check("A has a search", bool(first))
        r.check("the row has Ring while telling B", "Ring" in a.texts() and "Stop" in a.texts(), a.texts()[-8:])
        time.sleep(62)
        r.check("A taps Ring a minute in", a.tap("Ring")); time.sleep(2)
        second = a.hook("session_state", peer=b.peer_id).get("session", "")
        r.check("it is a new search", bool(second) and second != first, (first, second))
        r.check("B is asked again, for the new search", wait(lambda: b.hook("session_state", peer=a.peer_id).get("pending_ask") == second, 90, 3),
                b.hook("session_state", peer=a.peer_id))
    finally:
        if "Stop" in a.texts():
            a.tap("Stop"); time.sleep(2)
        else:
            a.sh("input keyevent 4"); time.sleep(2)
        apart(r, False)


def sc_message_long_press(r: Run):
    """1.6: long-press a message: Reply quotes it, Copy, Delete for me removes it from this phone only.
    1.8: on my own text message the row is "Delete", which then offers Delete for everyone and Delete for me."""
    a, b = r.a, r.b
    open_chat(a, b)
    a.tap("Message"); a.type_text("e2elong"); time.sleep(1); a.tap("Send")
    wait(lambda: any("e2elong" in t for t in a.texts()), 15)
    r.check("long-press opens the actions", a.long_press("e2elong"))
    # The sheet slides in; under load 1.5 s wasn't enough to see its rows.
    def sheet():
        rows = a.texts()
        return rows if "Delete" in rows else None
    tx = wait(sheet, 10) or a.texts()
    r.check("actions: Reply, Copy, Who has it, Delete", all(x in tx for x in ("Reply", "Copy", "Who has it", "Delete")), tx[-12:])
    a.tap("Reply"); time.sleep(1)
    r.check("reply bar quotes the message", any(t.startswith("↩ You: e2elong") for t in a.texts()))
    a.tap("Message"); a.type_text("e2eanswer"); time.sleep(1); a.tap("Send"); time.sleep(4)
    tx = a.texts()
    # 1.7: the quote is a box (name + snippet) above the reply, not a "↩" line.
    r.check("the reply shows a quote box, not the raw line", has_text(tx, "e2eanswer") and "You" in tx
            and sum("e2elong" in t for t in tx) >= 2 and not any(t.startswith("↩") for t in tx), tx[-14:])

    def b_sees():
        t = chat_texts(b, a)
        return t if has_text(t, "e2eanswer") and sum("e2elong" in x for x in t) >= 2 and not any(x.startswith("↩") for x in t) else None
    got = wait(b_sees, 60, 10)
    # The chat title is A's name too, so the quote box naming A shows as a second node with that name (or merged with the snippet).
    r.check("B gets the reply with its quote box, naming A", got and (sum(t == a.name for t in got) >= 2 or
            any(a.name in t and "e2elong" in t for t in got)), (got or [])[-14:])
    a.long_press("e2eanswer", contains=True)
    time.sleep(1.5); a.tap("Delete"); time.sleep(1); a.tap("Delete only for me"); time.sleep(2)
    r.check("Delete for me removes it here", not any("e2eanswer" in t for t in a.texts()))
    a.sh("input keyevent 4")


def sc_alert_shortcut(r: Run):
    """1.8 (W5.4): the app icon's "Alert friends" shortcut / Quick Settings tile intent opens the Alert screen, also
    from inside a chat, and sends nothing by itself (the hold is still needed)."""
    a, b = r.a, r.b
    open_chat(a, b)
    a.sh(f"am start -a com.moshgrid.action.ALERT -n {PKG}/com.bitchat.android.MainActivity"); time.sleep(3)
    r.check("the Get help screen opens over the chat", "Get help. Hold for 3 seconds." in a.texts() and "From friends, not the police" in a.texts(),
            a.texts()[:10])
    time.sleep(5)
    r.check("nothing was sent without the hold", not help_seen(r, b, a))
    a.tap("Back"); time.sleep(1)
    a.sh("input keyevent 4")


def sc_alert_hold_to_send(r: Run):
    """1.7: the Alert button through the UI. Letting go after 1 s sends nothing; holding 3 s alerts B."""
    a, b = r.a, r.b
    label = "Get help. Hold for 3 seconds."

    def hold(ms: int) -> bool:
        hits = [bb for t, bb, _ in a.nodes() if t == label]
        if not hits:
            return False
        x, y = (hits[0][0] + hits[0][2]) // 2, (hits[0][1] + hits[0][3]) // 2
        a.sh(f"input swipe {x} {y} {x} {y} {ms}")
        return True
    r.check("Find has the Alert button and it opens the hold screen", open_help(a) and wait(lambda: label in a.texts(), 10, 1),
            a.texts()[:12])
    r.check("a 1 s hold can be done", hold(1000))
    time.sleep(1)
    st = a.hook("mosh_help", action="status")
    r.check("letting go early sends nothing (no alert on A)", st.get("status") == "ok" and not st.get("alert_id"), st)
    r.check("a 3.6 s hold can be done", hold(3600))
    r.check("holding 3 s turns A's alert on", wait(lambda: a.hook("mosh_help", action="status").get("alert_id"), 10, 1))
    r.check("B gets A's alert", wait(lambda: help_seen(r, b, a), 90, 3))
    a.hook("mosh_help", action="cancel")
    r.check("B sees it end", wait(lambda: not help_seen(r, b, a), 120, 5))


def sc_offline_light_map(r: Run):
    """1.7.2: a saved street map also gets a light copy, so light mode draws a light map with no signal.
    Saves a tiny synthetic box in open ocean (0.5, 0.25) from OpenFreeMap."""
    a = r.a
    a.hook("theme", value="light")
    try:
        a.hook("maps_save", south="0.4985", west="0.2485", north="0.5015", east="0.2515", name="e2e_light")
        def mine():
            return next((m for m in a.hook("maps_list").get("maps", []) if m.get("name") == "e2e_light"), {})
        r.check("the map saves", wait(lambda: mine() and mine().get("percent") is None, 240), mine())
        r.check("a map saved now doesn't need an update (planet/latest tiles, 1.8)", mine().get("needs_update") is False, mine())
        r.check("its light copy is saved too", wait(lambda: mine().get("light_ready") is True, 120), mine())
        a.sh(f"am force-stop {PKG}"); a.launch(2)
        a.hook("maps_refresh")
        r.check("the light copy is still there after a restart", wait(lambda: mine().get("light_ready") is True, 30), mine())
        r.check("one saved map in the list, not two", len([m for m in a.hook("maps_list").get("maps", []) if m.get("name") == "e2e_light"]) == 1)
        # 1.9 (board Maps): You shows it, and Offline maps lists it with its size and day, and "Add a map".
        a.launch(); a.tab("You"); time.sleep(1)
        r.check("You's Offline maps row names the map", any(t.startswith("e2e_light") for t in a.texts()), a.texts()[:16])
        open_you_page(a, "Offline maps")
        tx = a.texts()
        r.check("Offline maps: size and the day it was saved", "e2e_light" in tx and any(" MB · saved " in t for t in tx) and "Add a map" in tx, tx[:12])
        a.sh("input keyevent 4")
    finally:
        a.hook("theme", value="dark")


def sc_chat_formatting(r: Run):
    """1.7: *bold* and _italic_ are drawn, not shown as stars, on both phones."""
    a, b = r.a, r.b
    tok = run_token()
    open_chat(a, b)
    a.tap("Message"); a.type_text(f"'*e2ebold{tok}*%s_e2eit{tok}_'"); time.sleep(1); a.tap("Send"); time.sleep(4)
    a.sh("input keyevent 4")

    def shown():
        t = chat_texts(b, a)
        return t if has_text(t, f"e2ebold{tok}") else None
    got = wait(shown, 60, 10) or []
    r.check("B sees the words", has_text(got, f"e2ebold{tok}") and has_text(got, f"e2eit{tok}"), got[-8:])
    r.check("no raw markers", not any(f"*e2ebold{tok}" in t or f"_e2eit{tok}" in t for t in got), got[-8:])


def sc_group_ring(r: Run):
    """1.6, 1.9 (board RingGroup): ring a whole group from its Find page (Ring all) with one of the board's three words;
    B's alert names the group and the word; A sees who it reached back in the chat."""
    a, b = r.a, r.b
    a.launch(); a.tab("Chats"); time.sleep(1.5)
    if not a.tap("E2Egang"):
        r.check("group E2Egang exists (group_both_ways first)", False)
        return
    time.sleep(2)
    b.sh("input keyevent 3"); time.sleep(1)
    r.check("group header has Find", a.tap("Find people in this group"))
    time.sleep(2)
    r.check("the group's Find has Ring all", a.tap("Ring all"))
    time.sleep(1.5)
    r.check("the three words offered", all(x in a.texts() for x in ("Come to me", "Where are you?", "We're leaving")), a.texts()[-10:])
    a.tap("Come to me")
    r.check("B's phone rings", wait(lambda: b.hook("ring_state").get("ringing") is True, 90, 3))
    shade = b.sh("dumpsys notification --noredact")
    # Exact words: the title (NoteCopy.ring) and its line (RingBook.ringLine: group · “word”).
    r.check("B's ring names the ringer, the group and the word", f"{a.name} is ringing" in shade
            and "E2Egang · “Come to me”" in shade, [l for l in shade.splitlines() if "android.t" in l][:6])
    a.sh("input keyevent 4"); time.sleep(1.5)  # back to the group chat, where the ring's status shows
    r.check("A sees it ringing on B's phone", wait(lambda: any(t.startswith(f"Ringing on {b.name}'s phone") for t in a.texts()), 60, 3),
            a.texts()[:16])
    b.hook("ring_answer", reply="2")
    r.check("A sees B: On my way", wait(lambda: f"{b.name}: On my way" in a.texts(), 60, 3))
    a.sh("input keyevent 4")


def sc_group_compass(r: Run):
    """1.9 (2.7, board FindGroup): the group's Find icon opens the Find page with only the group, titled with it, with
    Meet me here, Ring all and Map; a member opens their arrow page and Back returns to the group's Find, then the chat."""
    a, b = r.a, r.b
    for p in (a, b):
        p.sh("true")
        run_adb(p.serial, ["emu", "geo", "fix", "0.25", "0.5"])  # synthetic point (lon, lat)
    b.hook("mosh_me", n="5", e="5")
    wait(lambda: a.state_of(b).get("location_at"), 120, 10)
    a.launch(); a.tab("Chats"); time.sleep(1.5)
    if not a.tap("E2Egang"):
        r.check("group E2Egang exists (group_both_ways first)", False)
        return
    time.sleep(2)
    r.check("group header has Find people", a.tap("Find people in this group"))
    time.sleep(2)
    if "Finding where you are" in a.texts():
        a.hook("mosh_me"); time.sleep(4)
    tx = a.texts()
    r.check("the group's Find opens, titled with the group", "E2Egang" in tx and "Ring all" in tx
            and any(x in tx for x in ("Map", "Compass")), tx[:16])
    r.check("no member list sheet", "Only friends who added you share where they are." not in tx)
    face = wait(lambda: find_face(a, b), 12, 2)
    r.check("B is on the group's Find", face is not None, a.texts()[:20])
    if face is None:
        a.sh("input keyevent 4"); return
    a.tap_bounds(face); time.sleep(2)
    r.check("arrow page for B", wait(lambda: on_arrow_page(a, b.name), 10, 2), a.texts()[:10])
    a.sh("input keyevent 4"); time.sleep(1.5)
    r.check("Back returns to the group's Find", "Ring all" in a.texts(), a.texts()[:10])
    a.tap("Ring all"); time.sleep(1.5)
    r.check("Ring all opens the group ring", "Ring E2Egang" in a.texts(), a.texts()[:10])
    a.sh("input keyevent 4"); time.sleep(1)
    a.sh("input keyevent 4"); time.sleep(1.5)
    r.check("Back again returns to the group chat", "Ring all" not in a.texts() and "E2Egang" in a.texts(), a.texts()[:10])
    a.sh("input keyevent 4")


def sc_help_list(r: Run):
    """1.6: two friends need help at once: the banner says so and opens a list with both, each with Find."""
    a = r.a
    res = a.hook("fake_help_two")
    try:
        r.check("two alerts active", res.get("active", 0) >= 2, res)
        a.launch(); a.tab("Chats"); time.sleep(2)
        tx = a.texts()
        r.check("banner: 2 friends need help", any(t.startswith("2 friends need help") for t in tx), tx[:10])
        r.check("banner opens the list", a.tap("See all"))
        time.sleep(1.5)
        tx = a.texts()
        r.check("page title: 2 friends need help", "2 friends need help" in tx, tx[:6])
        r.check("list shows both notes and Find", any("E2E note 0" in t for t in tx) and any("E2E note 1" in t for t in tx)
                and sum(t == "Find" for t in tx) >= 2, tx[:20])
        a.sh("input keyevent 4")
    finally:
        a.hook("fake_help_two", clear="true")


def sc_announcement(r: Run):
    """1.6: an announcement signed by the maker key reaches a phone over the relay: notification once ("News from
    MoshGrid", 1.9 board Shade), the bell lights up, Good to know has it, the row opens it whole (board NoteLong) and
    All news opens News from MoshGrid (board News)."""
    a, b = r.a, r.b
    pub = a.hook("announce_test", action="make").get("pub", "")
    r.check("test maker key made", len(pub) == 64, pub)
    b.hook("announce_test", action="trust", pub=pub)
    time.sleep(3)
    a.hook("announce_test", action="send", text="E2E gates open at 6")
    r.check("B gets the announcement", wait(lambda: b.hook("announce_test").get("current") == "E2E gates open at 6", 90, 5))
    shade = b.sh("dumpsys notification --noredact")
    r.check("B's phone shows it as a notification", "E2E gates open at 6" in shade and "News from MoshGrid" in shade)
    b.launch(); b.tab("Chats"); time.sleep(2)
    r.check("nothing on Chats itself", "E2E gates open at 6" not in b.texts(), b.texts()[:12])
    bell = next((t for t in b.texts() if t.startswith("Notifications")), "")
    r.check("the bell says there is news", bell.startswith("Notifications,"), bell)
    r.check("Good to know lists it", b.tap(bell) and wait(lambda: "Good to know" in b.texts() and "News from MoshGrid" in b.texts()
                                                            and "E2E gates open at 6" in b.texts(), 12, 1), b.texts()[:15])   # one dump takes seconds
    r.check("the row opens it whole, with All news", b.tap("News from MoshGrid") and wait(lambda: "All news" in b.texts(), 5, 1), b.texts()[:15])
    r.check("All news opens News from MoshGrid", b.tap("All news") and
            wait(lambda: "E2E gates open at 6" in b.texts() and "Nothing yet." not in b.texts() and "Today" in " ".join(b.texts()), 5, 1),
            b.texts()[:15])
    b.sh("input keyevent 4")


def open_broadcast(p: Phone) -> bool:
    """1.9 (board Several): Chats > New > Message several friends. Stays if already open."""
    say = "Each friend gets it in their own chat. Nobody sees who else did."
    if say in p.texts():
        return True
    if new_menu(p, "Message several friends"):
        time.sleep(2)
        return "Message several" in p.texts() and say in p.texts()
    return False


def _broadcast_rows(p: Phone) -> list[tuple[str, bool, list[int]]]:
    """The tick list: (name, ticked, bounds) per friend row."""
    nodes = p.nodes()
    rows = [(bd, 'checked="true"' in n) for _, bd, n in nodes if 'checkable="true"' in n]
    out = []
    for bd, on in rows:
        # The row holds the avatar's initials ("B") before the name ("Ben"): the name is the longest text in it.
        inside = [t for t, b2, _ in nodes if t and b2 != bd and bd[0] <= b2[0] and b2[2] <= bd[2] and bd[1] <= b2[1] and b2[3] <= bd[3]]
        name = max(inside, key=len, default="")
        out.append((name, on, bd))
    return out


def pick_on_broadcast(p: Phone, names: list[str] | None) -> int:
    """Ticks exactly [names] on the page's own list (everyone when None). Returns how many are ticked."""
    for name, on, bd in _broadcast_rows(p):
        want = names is None or name in names
        if on != want:
            p.tap_bounds(bd, wait=0.5)
    time.sleep(0.5)
    send = [t for t in p.texts() if t.startswith("Send to ")]
    m = re.match(r"Send to (\d+) friend", send[0]) if send else None
    return int(m.group(1)) if m else -1


def type_broadcast(p: Phone, text: str):
    p.tap("Message to ", starts=True)
    p.type_text(f"{text}"); time.sleep(1)
    # Back closes the keyboard while it shows; with no keyboard it would leave the Broadcast page.
    if "mInputShown=true" in p.sh("dumpsys input_method"):
        p.sh("input keyevent 4"); time.sleep(0.8)


def has_text(tx: list[str], s: str) -> bool:
    """Chat bubbles can merge their text with the time or label, so match inside a node."""
    return any(s in t for t in tx)


def run_token() -> str:
    """Makes this run's message texts unique, so a copy left by an earlier run can't pass a check."""
    return str(int(time.time()))


def chat_texts(p: Phone, friend: Phone) -> list[str]:
    return [t for t, _ in chat_nodes(p, friend)]


def chat_nodes(p: Phone, friend: Phone) -> list[tuple[str, list[int]]]:
    open_chat(p, friend)
    nodes = [(t, b) for t, b, _ in p.nodes() if t]
    p.sh("input keyevent 4")
    return nodes


def same_bubble(nodes: list[tuple[str, list[int]]], text: str, other: str, other_below: bool, gap: int = 200) -> bool:
    """[other] sits in the same bubble as [text]: in the same node, or the node right above (label) or below (meta) it.
    Only the nearest node counts: a bubble just above has its own label, which isn't this one's."""
    for t, b in nodes:
        if text not in t:
            continue
        if other in t:
            return True
        near = [(((b2[1] - b[3]) if other_below else (b[1] - b2[3])), t2) for t2, b2 in nodes if t2 != t]
        near = [(d, t2) for d, t2 in near if 0 <= d <= gap]
        if near and other in min(near)[1]:
            return True
    return False


def sc_message_friends(r: Run):
    """1.7 Broadcast (1.9: New > Message several friends): one friend gets a plain message, everyone gets "Broadcast to N friends"."""
    a, b = r.a, r.b
    tok = run_token()
    only, to_all = f"e2eonlyben{tok}", f"e2etoall{tok}"
    # Synthetic friends (made-up names, synthetic coordinates) so A has more than one friend to pick from.
    a.hook("mosh_demo", lat="0.5", lon="0.25")
    time.sleep(2)
    r.check("New shows Message several friends, which opens its page", open_broadcast(a), a.texts()[:16])
    r.check("the page lists friends to tick", len(_broadcast_rows(a)) > 1, a.texts()[:12])
    n = pick_on_broadcast(a, [b.name])
    tx = a.texts()
    r.check("only Ben ticked", n == 1 and "Message to 1 friend" in tx and "Send to 1 friend" in tx, (n, tx[-12:]))
    type_broadcast(a, only)
    a.tap("Send to 1 friend")
    r.check("Ben's phone has the plain message", wait(lambda: b.hook("dm_has", contains=only).get("has") is True, 60))
    got = wait(lambda: (lambda ns: ns if has_text([t for t, _ in ns], only) else None)(chat_nodes(b, a)), 60, 10)
    r.check("Ben gets a plain message (no Broadcast label)", got and not same_bubble(got, only, "Broadcast", other_below=False),
            [t for t, _ in (got or [])][-10:])
    open_broadcast(a)
    n = pick_on_broadcast(a, None)
    tx = a.texts()
    r.check("everyone ticked", n > 1 and f"Message to {n} friends" in tx and f"Send to {n} friends" in tx, (n, tx[-12:]))
    type_broadcast(a, to_all)
    a.tap(f"Send to {n} friends"); time.sleep(3)
    got = wait(lambda: (lambda ns: ns if has_text([t for t, _ in ns], to_all) else None)(chat_nodes(b, a)), 60, 10)
    r.check(f"Ben sees it as Broadcast to {n} friends, text without the prefix",
            got and same_bubble(got, to_all, f"Broadcast to {n} friends", other_below=False)
            and not has_text([t for t, _ in got], f"friends: {to_all}"),
            [t for t, _ in (got or [])][-10:])
    a.sh("input keyevent 4")


def sc_broadcast_to_two(r: Run):
    """Smart network: A sends to Ben and one more; Ben sees the Broadcast bubble; A's own chat with Ben has it (1.9: the
    page keeps no history, board Several)."""
    a, b = r.a, r.b
    text = f"e2ebcasttwo{run_token()}"
    a.hook("mosh_demo", lat="0.5", lon="0.25")  # synthetic second friend ("Priya")
    time.sleep(2)
    if not r.check("Broadcast opens", open_broadcast(a), a.texts()[:16]):
        return
    n = pick_on_broadcast(a, [b.name, "Priya"])
    tx = a.texts()
    r.check("two ticked", n == 2 and "Message to 2 friends" in tx and "Send to 2 friends" in tx, (n, tx[-12:]))
    type_broadcast(a, text)
    a.tap("Send to 2 friends")
    r.check("the box empties once sent", wait(lambda: "Send to 2 friends" in a.texts() and not has_text(a.texts(), text), 30, 2), a.texts()[-12:])
    got = wait(lambda: (lambda ns: ns if has_text([t for t, _ in ns], text) else None)(chat_nodes(b, a)), 90, 10)
    r.check("Ben gets it with the Broadcast label, text without the prefix",
            got and same_bubble(got, text, "Broadcast to 2 friends", other_below=False)
            and not has_text([t for t, _ in got], f"friends: {text}"), [t for t, _ in (got or [])][-10:])
    a.sh("input keyevent 4")
    r.check("A's chat with Ben has it", wait(lambda: has_text(chat_texts(a, b), text), 30, 5))
    # 1.9 dropped the page's "1 got it": the chat's tick says it instead (content-desc Delivered or Read under the bubble).
    r.check("A's chat shows it delivered to Ben", wait(lambda: delivered_tick(a, b, text), 90, 5))


def delivered_tick(p: Phone, friend: Phone, text: str) -> bool:
    open_chat(p, friend)
    nodes = p.nodes()
    p.sh("input keyevent 4")
    mine = [b for t, b, _ in nodes if t and text in t]
    ticks = [b for _, b, raw in nodes if re.search(r'content-desc="(Delivered|Read)"', raw)]
    return any(0 <= tb[1] - mb[1] <= 300 for mb in mine for tb in ticks)


def sc_invite_picture_share(r: Run):
    """Smart network: Send a link instead > Send it shares a PNG code picture plus the link text; the picture's QR is the same link."""
    a = r.a
    new_menu(a, "Add a friend"); time.sleep(1.5)
    a.tap("Send a link instead"); time.sleep(1); a.tap("Send it")
    sheet = lambda t: "Chooser" in t or "Resolver" in t or "intentresolver" in t.lower()
    wait(lambda: sheet(a.top_activity()), 10)
    top = a.top_activity()
    r.check("Send it opens the share sheet", sheet(top), top)
    for _ in range(3):
        a.sh("input keyevent 4"); time.sleep(0.5)
    # The share sheet's own preview differs by Android version, so read what the app hands it.
    out = a.hook("invite_share")
    text = out.get("text", "")
    m = re.search(r"https://moshgrid\.vercel\.app/add#\S+", text)
    link = m.group(0) if m else ""
    r.check("share is a chooser", out.get("chooser") == "android.intent.action.CHOOSER", out.get("chooser"))
    r.check("share type is image/png", out.get("type") == "image/png", out.get("type"))
    r.check("share text carries the invite link", bool(link) and text.startswith("Add me on MoshGrid"), text[:120])
    r.check("picture attached, readable by the target app", out.get("has_stream") is True and out.get("grants_read") is True, out)
    r.check("picture is a PNG", out.get("png") is True and out.get("bytes", 0) > 1000, out.get("bytes"))
    r.check("picture's QR holds the same link", bool(link) and out.get("qr") == link, (out.get("qr"), link))


def sc_fallback_to_internet(r: Run):
    """Smart network: B's Bluetooth goes off after A lists B nearby; A's message still reaches B within 30 s."""
    a, b = r.a, r.b

    def order():
        return a.hook("route_state", peer=b.peer_id).get("order", [])
    first = wait(lambda: (lambda o: o if o[:1] == ["BLUETOOTH"] else None)(order()), 120, 5)
    if not first:
        r.skip("fallback over the relay", f"A never listed B over Bluetooth (no Bluetooth link between these devices): {order()}")
        return
    b.bluetooth(False)
    try:
        if b.bluetooth_on():
            r.skip("fallback over the relay", "this emulator could not turn Bluetooth off")
            return
        at_send = order()
        r.check("internet is a path to B", "INTERNET" in at_send, at_send)
        text = f"e2efallback{run_token()}"

        def my_ids() -> set[str]:
            return {x.get("id") for x in a.hook("chat_media", peer=b.peer_id).get("messages", []) if x.get("type") == "Message"}
        # The chat's history loads when it opens, so take "before" with the chat open.
        open_chat(a, b)
        before = my_ids()
        a.tap("Message"); a.type_text(f"{text}"); time.sleep(0.5); a.tap("Send")
        sent_at = time.time()
        a.sh("input keyevent 4")
        # Race exercised only if A still had B on Bluetooth at send time; otherwise A went straight to the internet.
        print(f"  NOTE A's paths at send: {at_send} ({'race' if at_send[:1] == ['BLUETOOTH'] else 'direct to internet'})", flush=True)

        def arrived():
            return has_text(chat_texts(b, a), text)
        got = wait(arrived, 30, 3)
        # Which path carried it can't be read without a release-code hook; with B's Bluetooth off (and no Wi-Fi Aware
        # on emulators) the relay is the only way left, but the check claims only what it sees.
        r.check("B receives it within 30 s with its Bluetooth off", got, f"{time.time() - sent_at:.0f} s")
        new = my_ids() - before
        r.check("A's message is identified", len(new) == 1, new)

        def delivered():
            return any(x.get("id") in new and x.get("status") in ("Delivered", "Read")
                       for x in a.hook("chat_media", peer=b.peer_id).get("messages", []))
        r.check("A's message shows delivered", new and wait(delivered, 60, 5))
    finally:
        b.bluetooth(True)


def _my_status(a: Phone, b: Phone, msg_id: str) -> str:
    return next((x.get("status", "") for x in a.hook("chat_media", peer=b.peer_id).get("messages", [])
                 if x.get("id") == msg_id), "")


def sc_send_again_no_duplicate(r: Run):
    """1.8: Send again re-sends the same message (same id): B gets it once and A's chat shows it once."""
    a, b = r.a, r.b
    text = f"e2eagain{run_token()}"
    # Over the relay only, with B offline, so the copies pile up until B is back.
    a.bluetooth(False)
    b.network(False)
    try:
        r.check("B is offline", wait(lambda: not b.online(), 120))
        open_chat(a, b)
        a.tap("Message"); a.type_text(text); time.sleep(0.5); a.tap("Send"); time.sleep(2)
        a.sh("input keyevent 4")
        first = a.hook("dm_send_again", peer=b.peer_id, contains=text)
        second = a.hook("dm_send_again", peer=b.peer_id, contains=text)
        msg_id = first.get("msg_id", "")
        r.check("Send again keeps the same id", bool(msg_id) and second.get("msg_id") == msg_id, (first, second))
        r.check("A's chat shows the message once", a.hook("dm_has", contains=text).get("count") == 1)
        b.network(True)
        r.check("B receives it", wait(lambda: b.hook("dm_has", contains=text).get("has") is True, 180))
        time.sleep(20)  # every copy the relay held has arrived by now
        r.check("B has it once", b.hook("dm_has", contains=text).get("count") == 1, b.hook("dm_has", contains=text))
        r.check("A's chat still shows it once", a.hook("dm_has", contains=text).get("count") == 1)
        r.check("A's message shows delivered", wait(lambda: _my_status(a, b, msg_id) in ("Delivered", "Read"), 60, 5),
                _my_status(a, b, msg_id))
        r.check("A's outbox is empty", wait(lambda: a.hook("outbox").get("size") == 0, 30, 3), a.hook("outbox"))
    finally:
        b.network(True)
        a.bluetooth(True)


def sc_clear_and_delete_chat(r: Run):
    """1.8 (W5.2), 1.9: Clear chat (chat ⋮) empties the chat and keeps it on Chats. 1.9 has no Delete chat for a person
    (board ChatMenu, Ruling R1): neither the chat ⋮ nor holding the row offers it."""
    a, b = r.a, r.b
    tok = run_token()
    first = f"e2eclear{tok}"

    def send_from_b(text: str):
        open_chat(b, a)
        b.tap("Message"); b.type_text(text); time.sleep(0.5); b.tap("Send"); time.sleep(1)
        b.sh("input keyevent 4"); time.sleep(1)

    def arrived(text: str) -> bool:
        return a.hook("dm_has", contains=text).get("has") is True

    def listed() -> bool:
        a.launch(); a.tab("Chats"); time.sleep(1.5)
        return b.name in a.texts()

    send_from_b(first)
    r.check("A gets B's message", wait(lambda: arrived(first), 120))
    open_chat(a, b)
    r.check("chat ⋮ offers Clear chat", a.tap("More options") and "Delete chat" not in a.texts() and a.tap("Clear chat"))
    time.sleep(1)
    tx = a.texts()
    r.check("clear asks first, in plain words",
            f"Clear chat with {b.name}?" in tx and "Messages are removed from this phone only." in tx, tx[:12])
    a.tap("Clear chat", last=True)
    time.sleep(1.5)
    r.check("the chat is empty", not arrived(first) and "No messages here. Say hi." in a.texts(), a.texts()[:12])
    a.sh("input keyevent 4"); time.sleep(1)
    r.check("a cleared chat stays on Chats", listed(), a.texts()[:16])
    a.long_press(b.name); time.sleep(1.5)
    r.check("holding the row offers no Delete chat", "Delete chat" not in a.texts(), a.texts()[:12])
    a.sh("input keyevent 4"); time.sleep(1)


def sc_delete_for_everyone(r: Run):
    """1.8 (W5.3): A long-presses its own message > Delete > Delete for everyone. A's bubble says "You deleted this
    message" and, once B's phone acks, "Deleted for B"; B's says "This message was deleted" and the text is gone.
    A late copy of the original (same id, sent again) doesn't bring the text back on B."""
    a, b = r.a, r.b
    text = f"e2edel{run_token()}"
    open_chat(a, b)
    a.tap("Message"); a.type_text(text); time.sleep(0.5); a.tap("Send")
    r.check("B gets A's message", wait(lambda: b.hook("dm_has", contains=text).get("has") is True, 120))
    msg_id = a.hook("dm_has", contains=text).get("msg_id", "")
    r.check("A knows the message id", bool(msg_id))
    r.check("long-press opens the actions", wait(lambda: a.long_press(text, contains=True), 15))
    def sheet():
        rows = a.texts()
        return rows if "Delete" in rows else None
    wait(sheet, 10)
    a.tap("Delete")  # it asks which
    time.sleep(1)
    tx = a.texts()
    r.check("Delete offers Delete for both and Delete only for me", "Delete for both" in tx and "Delete only for me" in tx, tx[-10:])
    r.check("asks first, in plain words", "Delete this message?" in tx and any(
        t.startswith(f"{b.name} may have read it already") for t in tx), tx[-10:])
    a.tap("Delete for both"); time.sleep(2)
    tx = a.texts()
    r.check("A's text is gone and the bubble says so", not has_text(tx, text) and has_text(tx, "You deleted this message"), tx[-12:])
    r.check("B's phone acks the delete", wait(lambda: a.hook("delete_state", msg_id=msg_id).get("state") == "DONE", 120, 3),
            a.hook("delete_state", msg_id=msg_id))
    r.check(f"A's bubble says Deleted for {b.name}", wait(lambda: has_text(a.texts(), f"Deleted for {b.name}"), 15, 2), a.texts()[-12:])
    a.sh("input keyevent 4")
    r.check("B's copy lost its text", wait(lambda: b.hook("dm_deleted", msg_id=msg_id).get("deleted") is True, 30, 3),
            b.hook("dm_deleted", msg_id=msg_id))
    r.check("B's text is nowhere", b.hook("dm_has", contains=text).get("has") is False)
    tx = chat_texts(b, a)
    r.check("B's bubble says This message was deleted", has_text(tx, "This message was deleted") and not has_text(tx, text), tx[-12:])
    # A late copy of the original (same id): acked, never shown.
    a.hook("dm_send_routed", peer=b.peer_id, content=text, msg_id=msg_id)
    r.check("B answers the late copy (A's outbox empties)", wait(lambda: a.hook("outbox").get("size") == 0, 120, 3), a.hook("outbox"))
    time.sleep(5)
    r.check("the late copy doesn't bring the text back", b.hook("dm_has", contains=text).get("has") is False
            and b.hook("dm_deleted", msg_id=msg_id).get("deleted") is True)


def sc_notices(r: Run):
    """1.8.1, 1.9 (boards Notifications, Update, Updating, UpdateFail): the bell, the Notifications page (Needs you /
    Good to know) and the Update page. Every update state shows itself and its View opens the Update page; a failed
    update has Later. Bluetooth off is listed (folded with what else needs fixing into "N things to fix")."""
    p = r.a
    sections = lambda: "Needs you" in p.texts() or "Good to know" in p.texts()
    try:
        for state, title in (("available", "MoshGrid 9.9.9 is out"), ("downloading", "Downloading 9.9.9"), ("ready", "MoshGrid 9.9.9 is ready"),
                             ("installing", "Installing 9.9.9"), ("confirm", "Android needs your OK"), ("failed", "The update didn't install")):
            p.launch(); p.tab("Chats")
            p.hook("update_show", state=state)
            time.sleep(1)
            r.check(f"{state}: no strip on Chats", "View" not in p.texts(), p.texts()[:12])
            p.tap("Notifications", starts=True)
            r.check(f"{state}: Notifications has View", wait(lambda: "View" in p.texts(), 10), p.texts()[:12])
            p.tap("View")
            r.check(f"{state}: opens the Update page", wait(lambda: title in p.texts(), 10), p.texts()[:12])
            if state == "failed":
                r.check("failed: Try again and Later", "Try again" in p.texts() and "Later" in p.texts(), p.texts()[:12])
            p.sh("input keyevent 4"); time.sleep(1)
            r.check(f"{state}: Back returns to Notifications", sections(), p.texts()[:12])
            p.sh("input keyevent 4"); time.sleep(1)
        p.hook("update_show", state="downloading"); time.sleep(1)
        bell = next((t for t in p.texts() if t.startswith("Notifications")), "")
        r.check("the bell opens Notifications, which still lists it", p.tap(bell) and
                wait(lambda: "Downloading 9.9.9" in p.texts(), 5), p.texts()[:12])
        p.hook("update_show", state="idle")
        p.sh("svc bluetooth disable")
        # Exact copy: the row "Bluetooth is off", or the fold "N things to fix" whose line names Bluetooth ("Bluetooth and battery").
        fold_names_bt = lambda: any(t.endswith("things to fix") for t in p.texts()) and any(
            "Bluetooth" in re.split(r", | and ", t) for t in p.texts() if t[:1].isupper() and (" and " in t or t == "Bluetooth"))
        bt = lambda: "Bluetooth is off" in p.texts() or fold_names_bt()
        r.check("Bluetooth off is listed (alone, or in N things to fix)", wait(bt, 20), p.texts()[:12])
        if any(t.endswith("things to fix") for t in p.texts()):
            # 1.9 merge: the fold's Fix opens Phone check, where each thing has its one button.
            r.check("the fold opens Phone check with Bluetooth on top", p.tap("Fix") and
                    wait(lambda: "Phone check" in p.texts() and "Bluetooth is off" in p.texts(), 5), p.texts()[:12])
            p.sh("input keyevent 4"); time.sleep(1)
        p.sh("svc bluetooth enable")
        r.check("and goes once it's on again", wait(lambda: "Bluetooth is off" not in p.texts()
                                                    and not any("Bluetooth" in t and " and " in t for t in p.texts()), 30), p.texts()[:12])
    finally:
        p.sh("svc bluetooth enable"); p.hook("update_show", state="idle"); p.sh("input keyevent 4")


def sc_looking_for(r: Run):
    """1.9 Phase 8 (boards QuietJo, QuietWait, Looking, FoundRing): A looks for B, B's phone stops (force-stop), a debug hook
    shortens the quiet rule, B starts again and A rings with the found page: first over the internet (Bluetooth off),
    then, looking again, with Bluetooth on (netsim). While it is on, A's service notification says "Looking for B"."""
    a, b = r.a, r.b
    found = lambda route=None: (lambda st: st.get("ringing") is True and (route is None or st.get("route") in route))(
        a.hook("looking_state", peer=b.peer_id))
    try:
        a.hook("quiet_ms", ms="20000")
        a.launch()
        # Round 1: over the internet. B goes quiet first (as on the QuietJo page), then A starts looking.
        _internet_only(r, True)
        b.stop(); time.sleep(35)
        r.check("A starts looking for B", a.hook("looking_start", peer=b.peer_id).get("started") is True)
        st = a.hook("looking_state", peer=b.peer_id)
        r.check("it is saved (outlives the app)", st.get("looking") is True and st.get("saved") == 1, st)
        r.check("A's service notification says Looking for B",
                wait(lambda: f"Looking for {b.name}" in a.sh("dumpsys notification --noredact"), 20, 2))
        time.sleep(10)
        r.check("no ring while B is quiet", not found(), a.hook("looking_state", peer=b.peer_id))
        a.launch()
        b.launch()
        r.check("A rings when B is heard again over the internet", wait(lambda: found(("HEARD",)), 150, 3), a.hook("looking_state", peer=b.peer_id))
        r.check("A's found page says so", wait(lambda: f"{b.name} is found" in a.texts() and "Show me the way" in a.texts(), 15, 1), a.texts()[:10])
        r.check("its words say how it was found", any(t.startswith("Heard again") for t in a.texts()), a.texts()[:10])
        r.check("Stop ringing closes it", a.tap("Stop ringing") and wait(lambda: f"{b.name} is found" not in a.texts(), 10, 1), a.texts()[:10])
        r.check("Looking stays on after a find (R15)", a.hook("looking_state", peer=b.peer_id).get("looking") is True)
        # Round 2: looking again (a new start, so the 30-minute cap doesn't apply), with Bluetooth on.
        a.hook("looking_stop", peer=b.peer_id)
        b.stop()
        _internet_only(r, False)
        time.sleep(35)
        a.hook("looking_start", peer=b.peer_id); time.sleep(10)
        r.check("no ring while B is quiet again", not found(), a.hook("looking_state", peer=b.peer_id))
        a.sh("locksettings set-disabled false")   # the test image has no lock screen: use the swipe one
        a.sh("input keyevent 223"); time.sleep(1)
        b.launch()
        r.check("A rings when B's phone is back, Bluetooth on", wait(lambda: found(("BLUETOOTH", "HEARD")), 180, 3),
                a.hook("looking_state", peer=b.peer_id))
        r.check("the ring turns A's screen on", wait(lambda: _screen_on(a), 15, 1))
        r.check("the found page shows over the lock screen", wait(lambda: f"{b.name} is found" in a.texts(), 15, 1), a.texts()[:10])
        # Lock screen rule: who only, no distance (" m", " km") and no direction words.
        locked = a.texts()
        r.check("locked, the found page says no distance or direction",
                not any(re.search(r"\d\s?k?m\b", t) or re.search(r"\b(ahead|behind|left|right|north|south|east|west)\b", t, re.I)
                        for t in locked), locked[:10])
        a.tap("Stop ringing")
    finally:
        a.sh("input keyevent 224"); a.sh("wm dismiss-keyguard"); a.sh("locksettings set-disabled true"); a.sh("input keyevent 82")
        a.hook("looking_stop", peer=b.peer_id); a.hook("quiet_ms")
        _internet_only(r, False)
        b.launch()


def sc_sheet_over_keyboard(r: Run):
    """1.8: long-press with the keyboard up always shows the menu (it could open invisible and eat every touch)."""
    a, b = r.a, r.b
    open_chat(a, b)
    a.tap("Message"); a.type_text("e2e_sheet"); time.sleep(1); a.tap("Send"); time.sleep(3)
    for i in range(8):
        a.tap("Message")
        up = wait(lambda: "mInputShown=true" in a.sh("dumpsys input_method"), 10)
        a.long_press("e2e_sheet", mine=True)
        r.check(f"menu shows over the keyboard ({i + 1})", up and wait(lambda: "Who has it" in a.texts(), 8), a.texts()[-8:])
        a.sh("input keyevent 4"); time.sleep(1.5)


def sc_deleted_reply_quote(r: Run):
    """1.8: B replied to A's message, then A deletes it for everyone. B's reply keeps its own text but its quote
    reads "Deleted message", never the deleted text; same on A."""
    a, b = r.a, r.b
    tok = run_token()
    text, answer = f"e2eqdel{tok}", f"e2eqans{tok}"
    open_chat(a, b)
    a.tap("Message"); a.type_text(text); time.sleep(0.5); a.tap("Send")
    r.check("B gets A's message", wait(lambda: b.hook("dm_has", contains=text).get("has") is True, 120))
    # B replies in the app itself: the send hook skips B's own chat, so B would have no reply to look at.
    open_chat(b, a)
    r.check("B long-presses A's message", wait(lambda: b.long_press(text, contains=True), 15))
    b.tap("Reply"); time.sleep(1)
    b.tap("Message"); b.type_text(answer); time.sleep(0.5); b.tap("Send")
    r.check("A gets B's reply", wait(lambda: a.hook("dm_has", contains=answer).get("has") is True, 120))
    # Exact match: B's reply bubble also contains the text (in its quote line); only A's own message can go for everyone.
    r.check("long-press opens the actions", wait(lambda: a.long_press(text, mine=True), 15))
    wait(lambda: "Delete" in a.texts(), 10)
    a.tap("Delete"); time.sleep(1)
    a.tap("Delete for both"); time.sleep(2)
    tx = a.texts()
    r.check("A: the reply quotes Deleted message, not the text", has_text(tx, answer) and has_text(tx, "Deleted message")
            and not any(text in t for t in tx), tx[-12:])
    a.sh("input keyevent 4")
    msg_id = a.hook("dm_has", contains=answer).get("msg_id", "")
    def b_sees():
        t = chat_texts(b, a)
        return t if has_text(t, answer) and has_text(t, "Deleted message") and not any(text in x for x in t) else None
    r.check("B: the reply quotes Deleted message, not the text", wait(b_sees, 120, 10), chat_texts(b, a)[-12:])
    b.sh("input keyevent 4")


def sc_group_tap_no_popup(r: Run):
    """1.8: like 1:1, tapping my own group message opens nothing; long-press > Who has it still lists who has it."""
    a, b = r.a, r.b
    name, tok = "E2Etap", run_token()
    text = f"e2egtap{tok}"

    def open_group():
        a.launch(); a.tab("Chats"); time.sleep(1)
        return a.tap(name, starts=True) and (time.sleep(2) or True)

    if not group_of(a, b, name):
        r.check("A has the group", make_group(a, b, name))
        a.sh("input keyevent 4"); time.sleep(1)
    r.check("A opens the group", open_group())
    a.tap("Message"); a.type_text(text); time.sleep(1); a.tap("Send"); time.sleep(2)
    a.sh("input keyevent 4"); time.sleep(0.5)  # keyboard
    before = a.texts()
    a.tap(text); time.sleep(1.5)
    after = a.texts()
    r.check("a tap opens no sheet", not any(t in after for t in ("Who has it", "Delivered", "Waiting")) or after == before,
            after[-10:])
    r.check("long-press offers Who has it", a.long_press(text) and wait(lambda: "Who has it" in a.texts(), 10), a.texts()[-10:])
    a.sh("input keyevent 4"); time.sleep(1)
    a.sh("input keyevent 4")


def sc_delete_before_message(r: Run):
    """1.8 (W5.3): the delete gets to B before its message (debug hook: A deletes an id B never had, then the message
    with that id goes). B remembers the id and drops the message when it comes, acking it; nothing shows."""
    a, b = r.a, r.b
    tok = run_token()
    text, msg_id = f"e2eearly{tok}", f"E2E-EARLY-{tok}"
    queued = a.hook("dm_delete_for_everyone", peer=b.peer_id, msg_id=msg_id)
    r.check("A sends the delete first", queued.get("queued") is True, queued)
    r.check("B's phone acks the early delete", wait(lambda: a.hook("delete_state", msg_id=msg_id).get("state") == "DONE", 120, 3),
            a.hook("delete_state", msg_id=msg_id))
    r.check("B has nothing yet", b.hook("dm_deleted", msg_id=msg_id).get("present") is False)
    a.hook("dm_send_routed", peer=b.peer_id, content=text, msg_id=msg_id)
    r.check("B answers the message (A's outbox empties)", wait(lambda: a.hook("outbox").get("size") == 0, 120, 3), a.hook("outbox"))
    time.sleep(5)
    r.check("B dropped it: not in B's chats", b.hook("dm_has", contains=text).get("has") is False
            and b.hook("dm_deleted", msg_id=msg_id).get("present") is False)
    r.check("B marked it seen (a later copy is refused too)", b.hook("dm_deleted", msg_id=msg_id).get("seen") is True)
    r.check("B shows no chat line for it", not has_text(chat_texts(b, a), text))


def sc_retry_after_reconnect(r: Run):
    """1.8: a message with no route waits in the outbox, survives A's app restart, and goes once the relay is back."""
    a, b = r.a, r.b
    text = f"e2eretry{run_token()}"
    a.bluetooth(False)
    r.relay.stop()
    try:
        r.check("A sees the relay gone", wait(lambda: not a.online(), 120))
        open_chat(a, b)
        a.tap("Message"); a.type_text(text); time.sleep(0.5); a.tap("Send"); time.sleep(2)
        a.sh("input keyevent 4")
        r.check("the message waits in A's outbox", (a.hook("outbox").get("size") or 0) >= 1, a.hook("outbox"))
        a.stop()
        a.launch()
        r.check("it is still waiting after A restarts", wait(lambda: (a.hook("outbox").get("size") or 0) >= 1, 60, 3),
                a.hook("outbox"))
        time.sleep(10)
        r.check("nothing reached B while the relay was down", b.hook("dm_has", contains=text).get("has") is not True)
        r.relay.start()
        r.check("B receives it after the relay returns", wait(lambda: b.hook("dm_has", contains=text).get("has") is True, 240))
        r.check("B has it once", b.hook("dm_has", contains=text).get("count") == 1)
        r.check("A's outbox empties once B confirms", wait(lambda: a.hook("outbox").get("size") == 0, 120, 5), a.hook("outbox"))
    finally:
        r.relay.start()
        a.bluetooth(True)


def sc_bluetooth_rejoin(r: Run):
    """1.8: A leaves Bluetooth range for 15 s, so B drops their session while A keeps its own. Back in range, with the
    relay connected but silent, A's message must still arrive over Bluetooth soon (it took 27-75 s before)."""
    a, b = r.a, r.b

    def order():
        return a.hook("route_state", peer=b.peer_id).get("order", [])
    if not wait(lambda: order()[:1] == ["BLUETOOTH"], 120, 5):
        r.skip("bluetooth rejoin", f"no Bluetooth link between these devices: {order()}")
        return
    r.relay.stop()
    r.relay.start(no_ok=True)
    try:
        for i in (1, 2):
            a.bluetooth(False)
            time.sleep(15)  # longer than the 10 s grace after which B drops the session
            a.bluetooth(True)
            r.check(f"drop {i}: B is back on Bluetooth", wait(lambda: order()[:1] == ["BLUETOOTH"], 120, 2), order())
            text = f"e2erejoin{i}{run_token()}"
            open_chat(a, b)
            a.tap("Message"); a.type_text(text); time.sleep(0.5); a.tap("Send")
            sent_at = time.time()
            a.sh("input keyevent 4")
            r.check(f"drop {i}: B gets the message within 15 s of rejoining",
                    wait(lambda: b.hook("dm_has", contains=text).get("has") is True, 15, 1), f"{time.time() - sent_at:.0f} s")
            r.check(f"drop {i}: it arrives once", b.hook("dm_has", contains=text).get("count") == 1)
    finally:
        r.relay.stop()
        r.relay.start()


def sc_bluetooth_off_at_start(r: Run):
    """1.8: the app starts while Bluetooth is off; turning it on later must bring the friend back over Bluetooth
    (the scanner and advertiser were looked up once at start, so the mesh stayed dead until a restart)."""
    a, b = r.a, r.b

    def order():
        return a.hook("route_state", peer=b.peer_id).get("order", [])
    if not wait(lambda: order()[:1] == ["BLUETOOTH"], 120, 5):
        r.skip("bluetooth off at start", f"no Bluetooth link between these devices: {order()}")
        return
    try:
        a.bluetooth(False); time.sleep(3)
        a.sh("am force-stop com.moshgrid.android"); a.launch(8)
        r.check("no Bluetooth path while it is off", "BLUETOOTH" not in order(), order())
        a.bluetooth(True)
        r.check("B is back over Bluetooth without restarting the app", wait(lambda: order()[:1] == ["BLUETOOTH"], 120, 3), order())
    finally:
        a.bluetooth(True)


def sc_internet_not_answering(r: Run):
    """1.8: the relay stays connected but never answers. While A still thinks the internet works, a message to B
    (in Bluetooth range) goes over Bluetooth first and arrives within ~10 s (W1.1 path rule). Then the Network
    page says "Internet is slow here" and a 1:1 message still reaches the friend over Bluetooth within ~10 s."""
    a, b = r.a, r.b

    def order():
        return a.hook("route_state", peer=b.peer_id).get("order", [])
    if not wait(lambda: (lambda o: o if o[:1] == ["BLUETOOTH"] else None)(order()), 120, 5):
        r.skip("internet not answering", f"A never listed B over Bluetooth (no Bluetooth link between these devices): {order()}")
        return
    r.relay.stop()
    r.relay.start(no_ok=True)
    try:
        r.check("A reconnects to the silent relay", wait(a.online, 120))
        # The relay "feels connected": no gift wrap has gone unanswered yet, so A still counts the internet as working.
        state = a.hook("route_state", peer=b.peer_id)
        print(f"  NOTE A's route to B with the silent relay: {state}", flush=True)
        first = f"e2esilentbt{run_token()}"
        open_chat(a, b)
        a.tap("Message"); a.type_text(first); time.sleep(0.5); a.tap("Send")
        sent_at = time.time()
        a.sh("input keyevent 4")
        # The relay drops everything, so only Bluetooth can deliver it; Bluetooth must not wait behind the internet.
        r.check("B gets it over Bluetooth within ~10 s while the relay looks connected",
                wait(lambda: b.hook("dm_has", contains=first).get("has") is True, 10, 1), f"{time.time() - sent_at:.0f} s")
        # Gift wraps go to the relay only when Bluetooth can't take them: two unanswered ones mark it "not answering".
        a.bluetooth(False)
        open_chat(a, b)
        for i in (1, 2):
            a.tap("Message"); a.type_text(f"e2eslow{i}{run_token()}"); time.sleep(0.5); a.tap("Send"); time.sleep(2)
        a.sh("input keyevent 4")
        time.sleep(20)  # 8 s per missed OK, two in a row

        def slow():
            open_you_page(a, "Phone check")
            tx = a.texts()
            a.sh("input keyevent 4")
            return "Internet is slow here" in tx
        r.check("Phone check says Internet is slow here", wait(slow, 90, 10))
        a.bluetooth(True)
        text = f"e2eslowbt{run_token()}"
        r.check("B is back on Bluetooth", wait(lambda: order()[:1] == ["BLUETOOTH"], 120, 5), order())
        open_chat(a, b)
        a.tap("Message"); a.type_text(text); time.sleep(0.5); a.tap("Send")
        sent_at = time.time()
        a.sh("input keyevent 4")
        # The relay drops everything, so Bluetooth is the only way this can arrive.
        r.check("B gets the message over Bluetooth within ~10 s",
                wait(lambda: b.hook("dm_has", contains=text).get("has") is True, 10, 1), f"{time.time() - sent_at:.0f} s")
    finally:
        a.bluetooth(True)
        r.relay.stop()
        r.relay.start()


def sc_turn_off_stays_off(r: Run):
    """Turn off MoshGrid: no service after a kill, a boot broadcast or reopening the app; Turn on brings it back."""
    p = r.a

    def service_running() -> bool:
        return "MeshForegroundService" in p.sh(f"dumpsys activity services {PKG}")

    try:
        p.launch()
        r.check("mesh service running before", wait(service_running, 30, 2))
        p.tab("You"); time.sleep(1)
        if not p.tap("Turn MoshGrid off", within=2):
            p.sh("input swipe 540 1800 540 600 300"); time.sleep(1)
            r.check("You has Turn MoshGrid off", p.tap("Turn MoshGrid off"))
        tx = p.texts()
        r.check("asks first, in plain words", "Turn MoshGrid off?" in tx and any("Friends can't find, message or ring you" in t for t in tx), tx[:12])
        r.check("Turn off is tapped", p.tap("Turn off", last=True))
        r.check("service gone after Turn off", wait(lambda: not service_running(), 15, 1))
        r.check("no MoshGrid notification left", wait(lambda: f"pkg={PKG}" not in p.sh("dumpsys notification --noredact"), 10, 1))
        p.sh(f"am kill {PKG}")
        out = p.sh(f"am broadcast -a android.intent.action.BOOT_COMPLETED -p {PKG}")
        if "Permission Denial" in out or "SecurityException" in out:
            r.skip("boot broadcast leaves it off", "shell may not send BOOT_COMPLETED on this device (needs adb root)")
        else:
            time.sleep(5)
            r.check("boot broadcast leaves it off", not service_running())
        p.launch()
        time.sleep(3)
        tx = p.texts()
        r.check("opening the app shows MoshGrid is off", "MoshGrid is off" in tx and "Nobody can find or reach you." in tx and "Turn on" in tx, tx[:12])
        r.check("opening the app starts nothing", not service_running())
        r.check("Turn on is tapped", p.tap("Turn on"))
        r.check("service back after Turn on", wait(service_running, 30, 2))
        r.check("home is back after Turn on", wait(lambda: "Find" in p.texts(), 20, 2))
    finally:
        # Never leave A off for the scenarios after this one.
        if "MoshGrid is off" in p.texts() or not service_running():
            p.launch()
            p.tap("Turn on")
            wait(service_running, 30, 2)


def sc_wifi_distance_off(r: Run):
    """W6.2: no "Precise distance" switch on Phone check (1.9: the Network page's switches live there), and Wi-Fi
    distance (RTT ranging) is off."""
    p = r.a
    open_you_page(p, "Phone check")
    seen = list(p.texts())
    p.sh("input swipe 540 1800 540 400 300"); time.sleep(1)
    seen += p.texts()
    r.check("Phone check has no Precise distance switch", not any("Precise distance" in t for t in seen), seen[:24])
    r.check("Wi-Fi distance is off", p.hook("ranging").get("on") is False, p.hook("ranging"))
    p.sh("input keyevent 4")


def sc_at_a_gig(r: Run):
    """1.9 (2.8): At a gig by itself. Find on screen turns it on (continuous scanning, 20 s announces), with no switch;
    leaving Find keeps it 10 minutes (R11); the "power" hook's gig=off ends that tail; back to the normal schedule."""
    p = r.a
    try:
        p.launch(); p.tab("Find"); time.sleep(2)
        r.check("no At a gig switch on Find", not any(t.startswith("At a gig") for t in p.texts()), p.texts()[:16])
        r.check("Find on screen turns it on", wait(lambda: p.hook("power").get("at_a_gig") is True, 10, 1), p.hook("power"))
        st = p.hook("power")
        r.check("because Find is on screen", st.get("gig_find") is True, st)
        r.check("scan never pauses and announces every 20 s",
                st.get("continuous_scan") is True and st.get("announce_ms") == 20000, st)
        p.tab("Chats"); time.sleep(2)
        st = p.hook("power")
        r.check("leaving Find keeps it for the 10-minute tail", st.get("gig_find") is False and st.get("at_a_gig") is True, st)
        p.sh("input keyevent 3")  # background: still continuous
        time.sleep(3)
        st = p.hook("power")
        r.check("background keeps the gig schedule",
                st.get("background") is True and st.get("continuous_scan") is True and st.get("announce_ms") == 20000, st)
        r.check("today's budget is counted", (p.hook("mosh_prefs").get("auto_gig_day") or 0) > 0, p.hook("mosh_prefs"))
        p.hook("power", gig="off")
        time.sleep(2)
        st = p.hook("power")
        r.check("tail over: off and back to the normal schedule", st.get("at_a_gig") is False and st.get("announce_ms") != 20000, st)
    finally:
        # Never leave A at a gig for the scenarios after this one.
        p.launch(); p.tab("Chats"); time.sleep(1)
        p.hook("power", gig="off")


def sc_wake_on_contact(r: Run):
    """Wake on contact (W2.2): when two friends meet again over Bluetooth, at least one phone runs a 60 s
    continuous scan, it ends by itself, and the same friend doesn't start another within 3 minutes.
    Emulators can't show the radio gain (real phones); this checks the wiring through the "power" hook."""
    a, b = r.a, r.b

    def starts(p):
        return p.hook("power").get("wake_starts") or 0

    def meet_again():
        a.bluetooth(False)
        time.sleep(10)
        a.bluetooth(True)

    # 1.9: At a gig (continuous already) blocks the boost, and a phone that had Find open in an earlier scenario is in
    # its 10-minute tail. End it on both (the "power" hook's gig=off) with no reason left.
    for p in (a, b):
        p.launch(); p.tab("Chats"); time.sleep(1)
        p.hook("power", gig="off", meetup="hide")
    r.check("neither phone is at a gig", all(p.hook("power").get("at_a_gig") is False for p in (a, b)),
            [p.hook("power") for p in (a, b)])
    a0, b0 = starts(a), starts(b)
    meet_again()
    r.check("a boost starts when they meet again",
            wait(lambda: starts(a) > a0 or starts(b) > b0, 90), (starts(a), starts(b)))
    boosted = [p for p, n in ((a, a0), (b, b0)) if starts(p) > n]
    for p in boosted:
        st = p.hook("power")
        r.check("boost lasts at most 60 s", (st.get("wake_left_ms") or 0) <= 60000, st)
    r.check("boost ends by itself", wait(lambda: all(not p.hook("power").get("wake_on") for p in boosted), 75))
    counts = {id(p): starts(p) for p in boosted}
    meet_again()
    time.sleep(45)
    r.check("same friend: no second boost within 3 minutes",
            all(starts(p) == counts[id(p)] for p in boosted), [starts(p) for p in boosted])
    r.check("Bluetooth back on", wait(a.bluetooth_on, 30))


SCENARIOS = {
    "internet_only": sc_internet_only,
    "no_signal_queues": sc_no_signal_queues,
    "receiver_offline": sc_receiver_offline,
    "relay_outage": sc_relay_outage,
    "back_to_bluetooth": sc_back_to_bluetooth,
    "no_false_alarm_after_replay": sc_no_false_alarm_after_replay,
    "friend_phone_dies": sc_friend_phone_dies,
    "own_help_banner": sc_own_help_banner,
    "alert_over_keep_on": sc_alert_over_keep_on,
    "notification_opens_find": sc_notification_opens_find,
    "back_navigation": sc_back_navigation,
    "messages_both_ways": sc_messages_both_ways,
    "meeting_point_ui": sc_meeting_point_ui,
    "location_sharing": sc_location_sharing,
    "improve_sends": sc_improve_sends,
    "internet_switch": sc_internet_switch,
    "group_both_ways": sc_group_both_ways,
    "group_draft": sc_group_draft,
    "share_and_report_ui": sc_share_and_report_ui,
    "friend_name_over_internet": sc_friend_name_over_internet,
    "add_friend_invite": sc_add_friend_invite,
    "add_friend_one_screen": sc_add_friend_one_screen,
    "clean_stop_no_report": sc_clean_stop_no_report,
    "watchdog_restart": sc_watchdog_restart,
    "added_in_person": sc_added_in_person,
    "added_back_before_name": sc_added_back_before_name,
    "chat_long_press": sc_chat_long_press,
    "chat_page": sc_chat_page,
    "message_status": sc_message_status,
    "photo_over_internet": sc_photo_over_internet,
    "voice_over_internet": sc_voice_over_internet,
    "ring_over_internet": sc_ring_over_internet,
    "full_screen_alerts": sc_full_screen_alerts,
    "ring_in_use": sc_ring_in_use,
    "unread_counts": sc_unread_counts,
    "mute_chat": sc_mute_chat,
    "jump_to_latest": sc_jump_to_latest,
    "site_shots": sc_site_shots,
    "find_flash": sc_find_flash,
    "find_found": sc_find_found,
    "find_stay_put": sc_find_stay_put,
    "find_one_ring": sc_find_one_ring,
    "find_alert_resend": sc_find_alert_resend,
    "friend_battery": sc_friend_battery,
    "find_walk_direction": sc_find_walk_direction,
    "chat_formatting": sc_chat_formatting,
    "offline_light_map": sc_offline_light_map,
    "alert_hold_to_send": sc_alert_hold_to_send,
    "alert_shortcut": sc_alert_shortcut,
    "qr_add_over_internet": sc_qr_add_over_internet,
    "safety_and_about": sc_safety_and_about,
    "short_invite_link": sc_short_invite_link,
    "message_long_press": sc_message_long_press,
    "group_ring": sc_group_ring,
    "group_compass": sc_group_compass,
    "help_list": sc_help_list,
    "announcement": sc_announcement,
    "invite_link": sc_invite_link,       # removes and re-adds the friend through an invite link
    "remove_friend": sc_remove_friend,   # destructive, restores friendship
    "block_and_unblock": sc_block_and_unblock,  # destructive, restores friendship
    "nearby_alert": sc_nearby_alert,  # 1.9 task 6.8, about 14 minutes
    "radios_off_never_block": sc_radios_off_never_block,
    "invite_picture_share": sc_invite_picture_share,
    "fallback_to_internet": sc_fallback_to_internet,
    "send_again_no_duplicate": sc_send_again_no_duplicate,
    "retry_after_reconnect": sc_retry_after_reconnect,
    "clear_and_delete_chat": sc_clear_and_delete_chat,
    "delete_for_everyone": sc_delete_for_everyone,
    "deleted_reply_quote": sc_deleted_reply_quote,
    "sheet_over_keyboard": sc_sheet_over_keyboard,
    "notices": sc_notices,
    "looking_for": sc_looking_for,
    "group_tap_no_popup": sc_group_tap_no_popup,
    "find_ring_again": sc_find_ring_again,
    "delete_before_message": sc_delete_before_message,
    "internet_not_answering": sc_internet_not_answering,
    "bluetooth_rejoin": sc_bluetooth_rejoin,
    "bluetooth_off_at_start": sc_bluetooth_off_at_start,
    "turn_off_stays_off": sc_turn_off_stays_off,
    "at_a_gig": sc_at_a_gig,
    "wake_on_contact": sc_wake_on_contact,
    "wifi_distance_off": sc_wifi_distance_off,
    "message_friends": sc_message_friends,  # adds synthetic demo friends, so it runs late
    "broadcast_to_two": sc_broadcast_to_two,  # adds synthetic demo friends too
    "wipe": sc_wipe,                     # destructive, needs mesh_lab setup afterwards
    "keep_on_setup": sc_keep_on_setup,   # destructive (clears A), run last
}


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--serial-a", required=False)
    ap.add_argument("--serial-b", required=False)
    ap.add_argument("--relay-port", type=int, default=7777)
    ap.add_argument("--relay-url", default=None, help="URL the devices use (default ws://10.0.2.2:<port> for emulators)")
    ap.add_argument("--out", default="/tmp/mosh-e2e")
    ap.add_argument("--list", action="store_true")
    ap.add_argument("--skip-prepare", action="store_true", help="devices already on the local relay and befriended")
    ap.add_argument("--changed", metavar="GIT_REF", help="run only the scenarios for files changed since GIT_REF")
    ap.add_argument("scenarios", nargs="*", default=["all"])
    args = ap.parse_args()
    if args.list:
        for k, f in SCENARIOS.items():
            print(f"{k:30s} {(f.__doc__ or '').strip().splitlines()[0] if f.__doc__ else ''}")
        return
    if not args.serial_a or not args.serial_b:
        ap.error("--serial-a and --serial-b are required")
    # "none": prepare only (onboard, befriend), e.g. before tools/site_shots.py.
    names = ([] if args.scenarios == ["none"] else [n for n in SCENARIOS if n != "site_shots"] if args.scenarios == ["all"]
             else [n for n in QUICK if n in SCENARIOS] if args.scenarios == ["quick"] else args.scenarios)
    if args.changed:
        names = scenarios_for_change(args.changed)
        print(f"changed since {args.changed}: {len(names)} scenarios: {' '.join(names)}", flush=True)
    unknown = [n for n in names if n not in SCENARIOS]
    if unknown:
        ap.error(f"unknown scenarios: {unknown}")
    out = Path(args.out)
    os.environ["MOSH_E2E_OUT"] = str(out)
    out.mkdir(parents=True, exist_ok=True)
    relay = Relay(args.relay_port, out / "relay.log")
    r = Run(Phone(args.serial_a, "A", "Ana"), Phone(args.serial_b, "B", "Ben"), relay,
            args.relay_url or f"ws://10.0.2.2:{args.relay_port}")
    missing = [p.serial for p in (r.a, r.b) if not p.alive()]
    if missing:
        raise SystemExit(f"Not connected: {', '.join(missing)}. Boot the emulators (or plug in phones) and check `adb devices`.")
    for p in (r.a, r.b):
        run_adb(p.serial, ["logcat", "-b", "crash", "-c"])
    timings: dict[str, float] = {}
    try:
        r.scenario = "prepare"
        print("== prepare", flush=True)
        if args.skip_prepare:
            r.a.peer_id = r.a.hook("whoami").get("peer_id", "")
            r.b.peer_id = r.b.hook("whoami").get("peer_id", "")
        else:
            prepare(r)
        for name in names:
            r.scenario = name
            print(f"== {name}", flush=True)
            started = time.time()
            for p in (r.a, r.b):
                if not p.alive():
                    raise DeviceLost(f"{p.alias} ({p.serial}) is not connected")
            try:
                reset_screens(r)
                SCENARIOS[name](r)
            except DeviceLost:
                raise
            except Exception as e:  # noqa: BLE001 - one scenario failing must not stop the rest
                r.check("scenario ran without error", False, repr(e))
            finally:
                try:
                    cancel_all(r)
                except DeviceLost:
                    pass
                timings[name] = round(time.time() - started, 1)
                print(f"   ({timings[name]} s)", flush=True)
        r.scenario = "crashes"
        for p in (r.a, r.b):
            r.check(f"{p.alias} no crashes", p.crashes() == 0)
    except DeviceLost as e:
        r.check("devices stayed connected", False, str(e))
        print(f"\nSTOPPED: {e}. Results after this point would be meaningless; reboot the device and rerun.", flush=True)
    finally:
        relay.stop()
    failed = [x for x in r.results if not x["ok"]]
    (out / "results.json").write_text(json.dumps(r.results, indent=2))
    (out / "timings.json").write_text(json.dumps(dict(sorted(timings.items(), key=lambda kv: -kv[1])), indent=2))
    skipped = [x for x in r.results if x.get("skipped")]
    print(f"\n{len(r.results) - len(failed) - len(skipped)}/{len(r.results)} checks passed, {len(skipped)} skipped; "
          f"results in {out / 'results.json'}")
    sys.exit(1 if failed else 0)


# Run on every change (about 15 minutes): the core paths of each feature. `all` runs before a release.
# Changed source files -> the scenarios that exercise them (`--changed <git-ref>`). A changed file that
# matches nothing (build files, manifest, shared mesh code) runs the QUICK tier as well, so nothing slips.
AREAS = [
    (("MoshRings", "Ring", "AlertScreen", "TakeOver", "MoshShell"), ["ring_over_internet", "group_ring", "full_screen_alerts",
                                                                     "ring_in_use"]),
    (("Help", "Alert", "HelpNotifier", "shortcuts.xml", "NeedPages"), ["alert_shortcut", "alert_hold_to_send", "own_help_banner", "notification_opens_find", "help_list",
                                          "no_false_alarm_after_replay", "full_screen_alerts", "back_navigation", "no_signal_queues"]),
    (("MessageComponents", "ReplyUi", "ChatUIUtils", "MessageMarkup", "ReplyQuote", "MeshPeerListSheet", "MessageActions",
      "AnnotatedClickableText", "media/"), ["messages_both_ways", "message_long_press", "chat_formatting", "chat_long_press",
                                            "chat_page", "message_status", "unread_counts", "photo_over_internet", "voice_over_internet",
                                            "send_again_no_duplicate", "clear_and_delete_chat", "delete_for_everyone",
                                            "jump_to_latest", "deleted_reply_quote"]),
    (("JumpToLatest",), ["jump_to_latest", "group_both_ways"]),
    (("PrivateChatManager", "MeshDelegateHandler", "AppStateStore", "ReadReceipts", "ChatFocus", "ConversationSummary",
      "NotificationManager"), ["messages_both_ways", "unread_counts", "message_status", "receiver_offline"]),
    (("Group",), ["group_both_ways", "group_ring", "group_compass", "group_draft", "group_tap_no_popup"]),
    (("HiddenChats", "ConversationListPreferences", "HomeScreens"), ["clear_and_delete_chat", "chat_long_press", "mute_chat"]),
    (("MuteCopy", "NotificationManager"), ["mute_chat"]),
    (("BubbleColors",), ["chat_formatting", "messages_both_ways", "group_both_ways", "photo_over_internet"]),
    (("OfflineMaps", "SavedMapPairs", "OpenFreeMapHttp", "OfflineMapMath", "CitySave"), ["offline_light_map"]),
    (("FindScreen", "CloseRange", "MoshFlash", "Flash", "LabelStack", "Location", "Meeting", "FindSession", "FindResults", "MoshImprove"),
     ["friend_battery", "improve_sends", "location_sharing", "meeting_point_ui", "find_flash", "find_found", "find_stay_put", "find_one_ring", "find_alert_resend", "find_walk_direction", "notification_opens_find", "group_compass",
      "find_ring_again", "at_a_gig", "add_friend_one_screen"]),
    # 1.9 Phase 2: the Find page's faces and the arrow page's buttons.
    (("FindFaces", "FindActions"), ["find_found", "find_stay_put", "find_alert_resend", "find_ring_again", "friend_battery",
                                    "notification_opens_find", "group_compass", "meeting_point_ui"]),
    (("nostr/", "MessageRouter", "Outbox", "Relay", "Network", "SendRule", "InternetHealth", "PathChooser", "LinkQuality"),
     ["internet_only", "fallback_to_internet", "relay_outage", "back_to_bluetooth", "no_signal_queues", "unread_counts",
      "internet_switch", "send_again_no_duplicate", "retry_after_reconnect", "internet_not_answering", "bluetooth_rejoin"]),
    (("MessageInfo",), ["message_status", "send_again_no_duplicate"]),
    (("BitchatBottomSheet", "MessageActions"), ["sheet_over_keyboard"]),
    (("MessageDeletes", "DeleteOutbox", "DeleteStore", "DeletedMessage", "MessageDelete", "ConversationRepository"),
     ["delete_for_everyone", "delete_before_message", "deleted_reply_quote"]),
    (("mesh/", "wifi-aware/", "Bluetooth", "PowerManager", "CrossTransportNoise"),
     ["bluetooth_rejoin", "bluetooth_off_at_start", "messages_both_ways", "radios_off_never_block", "friend_phone_dies", "back_to_bluetooth", "no_signal_queues",
      "at_a_gig", "wake_on_contact"]),
    (("FriendBattery", "ProfilePage"), ["friend_battery"]),
    (("AtAGig", "SignalCutoff"), ["at_a_gig", "messages_both_ways", "wake_on_contact"]),
    # 1.9 Phase 2: automatic At a gig, Meet me here, a meet-up, group meet-ups.
    (("AutoGig", "MoshTicker"), ["at_a_gig", "wake_on_contact", "wipe"]),
    (("MeetHere", "SpotLines", "MeetAudience"), ["meeting_point_ui", "group_compass", "internet_only"]),
    (("MoshPrefs",), ["wipe"]),
    # 1.9 Phase 5: You, Who can see me (Until 06:00), Phone check, Settings, Help and about, set-up.
    (("PhoneCheck", "ShareUntil", "YouLines", "YouPages", "TurnOffUi", "OfflineMapsUi", "AllowUi", "MoshOnboarding", "LocationSharer"),
     ["location_sharing", "internet_switch", "internet_not_answering", "wifi_distance_off", "safety_and_about", "block_and_unblock",
      "share_and_report_ui", "improve_sends", "turn_off_stays_off", "wipe", "keep_on_setup", "offline_light_map"]),
    (("PreciseDistance", "WifiAwareController", "CloseRange"), ["wifi_distance_off"]),
    (("Invite", "ShortLinks", "Friend", "QR", "Scan"),
     ["invite_link", "short_invite_link", "qr_add_over_internet", "add_friend_invite", "add_friend_one_screen", "added_in_person",
      "added_back_before_name", "remove_friend", "friend_name_over_internet", "invite_picture_share"]),
    (("Broadcast",), ["broadcast_to_two", "message_friends"]),
    # 1.9 Phase 6.
    (("RingAnswer", "CallCopy"), ["full_screen_alerts", "group_ring", "find_stay_put"]),
    (("NearbyWatch", "MoshNearby"), ["nearby_alert", "looking_for"]),
    (("GroupLines", "GroupInfoActions"), ["group_both_ways", "group_tap_no_popup", "group_draft"]),
    (("ProfileCopy", "ProfilePage", "SafetyCodePage"), ["remove_friend", "block_and_unblock", "safety_and_about"]),
    (("Announcement",), ["announcement"]),
    (("BlockedNames", "ProfilePage", "PrivateChatManager", "DataManager"), ["block_and_unblock"]),
    (("Wipe", "Erase"), ["wipe"]),
    (("TurnOff", "BootCompleted", "MeshForegroundService", "BitchatApplication", "AppShutdown", "MainActivity"),
     ["turn_off_stays_off", "clean_stop_no_report", "watchdog_restart"]),
    (("Watchdog", "KeepOn", "KeepRunning", "Heartbeat", "MoshTicker", "MoshOnboarding", "StopAlert"), ["watchdog_restart", "clean_stop_no_report", "notices", "alert_over_keep_on"]),
    (("MoshUpdater", "Notices", "MoshMenu", "MoshShell"), ["notices"]),
    (("MoshShell", "HomeScreens", "Theme", "Safety", "About", "Report"), ["back_navigation", "safety_and_about", "share_and_report_ui"]),
    (("PeopleScreen", "MoshShell", "ShareUi", "VerificationSheet"), ["add_friend_one_screen", "add_friend_invite"]),
    # 1.9 Phase 1: three tabs, Friends in Chats, New sheet (NewSheet in HomeScreens), old ways in (ShellRoute).
    (("ShellRoute", "ChatsListRules", "HomeScreens", "MoshShell", "PeopleScreen", "TestHookDriver"),
     ["back_navigation", "add_friend_one_screen", "add_friend_invite", "share_and_report_ui", "group_both_ways",
      "message_friends", "invite_link", "short_invite_link", "added_in_person", "qr_add_over_internet", "remove_friend",
      "chat_long_press", "clear_and_delete_chat", "mute_chat", "chat_page", "friend_battery", "turn_off_stays_off"]),
    (("MeshPeerListSheet",), ["mute_chat"]),
    # 1.9 Phase 4: short phone notifications, the Notifications page, accept-once.
    (("NoteCopy", "AcceptCopy", "NoticesUi", "InviteUi", "InviteCopy", "UpdateCopy"),
     ["notices", "announcement", "invite_link", "short_invite_link", "added_in_person", "added_back_before_name",
      "qr_add_over_internet", "find_stay_put", "find_one_ring", "find_alert_resend"]),
    # 1.9 Phase 8: Looking for Jo (the rule, the watcher in the service, the quiet page, the ask, the found ring).
    (("LookingFor", "MoshLooking", "QuietFriend", "QuietAsk", "FoundCopy", "LookingUi"), ["looking_for", "wipe"]),
]


def scenarios_for_change(ref: str) -> list[str]:
    files = subprocess.run(["git", "diff", "--name-only", ref, "--", "app/src", "tools/release_gate"],
                           capture_output=True, text=True, check=True).stdout.split()
    picked, unmatched = [], False
    for f in files:
        hit = [names for keys, names in AREAS if any(k in f for k in keys)]
        if not hit and "/test/" not in f:
            unmatched = True
        for names in hit:
            picked += names
    if unmatched:
        picked += QUICK
    return [n for n in SCENARIOS if n in set(picked)]


QUICK = [
    "alert_hold_to_send", "internet_only", "messages_both_ways", "qr_add_over_internet", "invite_link",
    "group_both_ways", "location_sharing", "no_signal_queues", "photo_over_internet", "ring_over_internet",
    "find_flash", "chat_formatting", "message_long_press", "full_screen_alerts", "unread_counts",
]


if __name__ == "__main__":
    os.environ["PATH"] = os.path.expanduser("~/Library/Android/sdk/platform-tools") + os.pathsep + os.environ.get("PATH", "")
    main()
