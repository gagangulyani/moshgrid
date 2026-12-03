#!/usr/bin/env python3
"""Copy field-test recordings off the phone when it is plugged in, and summarise each step.

The field-test build (`./gradlew :app:assembleDebug -PfieldTest=true`) records a spoken walk on the phone
(debug hook `field_record_start`, or the "Start field test" notification) to files/fieldtest/session-*.jsonl.
This script waits for the phone, copies finished sessions it hasn't copied yet into --out, and prints, per step
and per phone heard: readings with signal, median raw and corrected signal, readings per second, bands seen,
and whether a walking direction showed. Everything stays on this computer; the recordings hold no location.

    python3 tools/release_gate/field_pull.py --out <dir>            # keep waiting (run in the background)
    python3 tools/release_gate/field_pull.py --out <dir> --once     # copy what's there now and stop
"""
from __future__ import annotations

import argparse
import json
import statistics
import subprocess
import sys
import time
from collections import Counter, OrderedDict
from pathlib import Path

PKG = "com.moshgrid.android.fieldtest"


def adb(serial: str | None, *args: str, timeout: int = 30) -> subprocess.CompletedProcess:
    cmd = ["adb"] + (["-s", serial] if serial else []) + list(args)
    return subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)


def devices() -> list[str]:
    out = subprocess.run(["adb", "devices"], capture_output=True, text=True).stdout.splitlines()[1:]
    return [l.split()[0] for l in out if l.strip().endswith("device")]


def sessions_on(serial: str) -> list[str]:
    r = adb(serial, "shell", f"run-as {PKG} ls files/fieldtest")
    return sorted(n for n in r.stdout.split() if n.endswith(".jsonl"))


def pull(serial: str, name: str, out: Path) -> Path:
    r = subprocess.run(["adb", "-s", serial, "exec-out", f"run-as {PKG} cat files/fieldtest/{name}"],
                       capture_output=True, timeout=120)
    dest = out / name
    dest.write_bytes(r.stdout)
    return dest


def summarise(path: Path) -> str:
    every = [json.loads(l) for l in path.read_text().splitlines() if l.strip()]
    rows = [r for r in every if "k" not in r]
    kinds = Counter(r["k"] for r in every if "k" in r)
    by = OrderedDict()
    for r in rows:
        by.setdefault((r["step"], r["peer"]), []).append(r)
    lines = [f"== {path.name}: {len(rows)} rows, raw {dict(kinds)}"]
    for (step, peer), rs in by.items():
        sm = [r["smoothed"] for r in rs if r.get("smoothed") is not None]
        raw = [r["raw"] for r in rs if r.get("raw") is not None]
        rate = [r["per_s"] for r in rs if r.get("per_s") is not None]
        bands = Counter(r.get("band") for r in rs)
        tx = Counter(r.get("tx") for r in rs if r.get("tx") is not None)
        src = Counter(r.get("src") for r in rs if r.get("src"))
        link = [r["link_raw"] for r in rs if r.get("link_raw") is not None]
        ans = sum(1 for r in rs if r.get("walk_answer") or str(r.get("result", "")).startswith("Found"))
        lines.append(
            f"  {step:<10} {peer}  signal {len(sm)}/{len(rs)}s"
            f"  raw {statistics.median(raw) if raw else '-'}  corrected {round(statistics.median(sm), 1) if sm else '-'}"
            f"  {round(statistics.mean(rate), 2) if rate else 0}/s  src {dict(src)}  link {statistics.median(link) if link else '-'}  tx {dict(tx)}  bands {dict(bands)}  direction {ans}s")
    return "\n".join(lines)


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", required=True)
    ap.add_argument("--once", action="store_true")
    args = ap.parse_args()
    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    print("waiting for the phone (plug it in with USB debugging on)...", flush=True)
    while True:
        for serial in devices():
            try:
                for name in sessions_on(serial):
                    if (out / name).exists():
                        continue
                    print(summarise(pull(serial, name, out)), flush=True)
            except subprocess.TimeoutExpired:
                pass
        if args.once:
            return
        time.sleep(5)


if __name__ == "__main__":
    main()
