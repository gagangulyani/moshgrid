#!/usr/bin/env python3
"""Field test for close-range Find on two real phones: once a second, print what the seeker's
Finding page sees for the friend (raw and corrected signal, reading rate, band, compass headings,
directions covered, the direction estimate).

Runs against the field-test build (`./gradlew :app:assembleDebug -PfieldTest=true`), which installs
next to the real MoshGrid with its own data. Output stays on this computer; it holds no location.

    python3 tools/release_gate/close_trace.py --serial <seeker-serial> [--seconds 300] [--csv out.csv]
"""
from __future__ import annotations

import argparse
import csv
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from mesh_lab import Device  # noqa: E402

PKG = "com.moshgrid.android.fieldtest"
FIELDS = ["raw", "tx", "per_s", "smoothed", "band", "headings", "paired", "sectors_ok", "sector_means", "result", "found", "walking", "walked_m", "walk_answer"]


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--serial", required=True, help="the phone with the Finding page open")
    ap.add_argument("--seconds", type=int, default=300)
    ap.add_argument("--csv")
    args = ap.parse_args()
    dev = Device(args.serial, "seeker", package=PKG,
                 hook_component=f"{PKG}/com.bitchat.android.testhook.TestHookReceiver",
                 activity_component=f"{PKG}/com.bitchat.android.MainActivity")
    out = csv.writer(open(args.csv, "w", newline="")) if args.csv else None
    if out:
        out.writerow(["t"] + FIELDS)
    start = time.time()
    while time.time() - start < args.seconds:
        res = dev.cmd("close_trace", timeout_ms=10_000)
        friends = {k: v for k, v in res.items() if isinstance(v, dict)}
        t = round(time.time() - start)
        if not friends:
            print(f"{t:4d}s  no friend watched (open Find on the friend)", flush=True)
        for m in friends.values():
            row = [m.get(f) for f in FIELDS]
            if out:
                out.writerow([t] + row)
            sm = m.get("smoothed")
            print(f"{t:4d}s  raw {m.get('raw')} tx {m.get('tx')} -> {sm and round(sm, 1)} {m.get('band'):<10} "
                  f"{m.get('per_s')}/s  headings {m.get('headings')} paired {m.get('paired')} "
                  f"dirs {m.get('sectors_ok')}/8 {m.get('sector_means')}  {m.get('result')}  "
                  f"walk {m.get('walking')} {m.get('walked_m')}m ans {m.get('walk_answer')}", flush=True)
        time.sleep(1)


if __name__ == "__main__":
    main()
