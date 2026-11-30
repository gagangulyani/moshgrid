#!/usr/bin/env python3
"""Does MoshGrid update itself without a tap? One emulator or phone, debug builds.

Installs --from-apk fresh, lets it install --to-apk through its own updater (the same
PackageInstaller session the website update uses; only the download is skipped), then reports
whether Android showed a confirm screen and whether the new version is installed.

    python3 tools/release_gate/self_update_e2e.py --serial emulator-5554 \
        --from-apk old.apk --to-apk new.apk [--allow-unknown-sources]

--allow-unknown-sources turns on "Install unknown apps" for MoshGrid first, as the person does the
first time MoshGrid updates. Without it Android must ask. Both APKs must share a signing key and
the new one needs a higher versionCode.
"""
from __future__ import annotations

import argparse
import hashlib
import os
import re
import subprocess
import sys
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from mesh_lab import Device  # noqa: E402

PKG = "com.moshgrid.android"


def adb(serial: str, *args: str, timeout: int = 120) -> str:
    return subprocess.run(["adb", "-s", serial, *args], capture_output=True, text=True, timeout=timeout).stdout


def version_code(serial: str) -> int:
    m = re.search(r"versionCode=(\d+)", adb(serial, "shell", "dumpsys", "package", PKG))
    return int(m.group(1)) if m else -1


def installer_ui(serial: str) -> bool:
    top = adb(serial, "shell", "dumpsys activity activities | grep -m1 topResumedActivity")
    return "packageinstaller" in top.lower() or "unknown" in top.lower()


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--serial", required=True)
    ap.add_argument("--from-apk", required=True)
    ap.add_argument("--to-apk", required=True)
    ap.add_argument("--allow-unknown-sources", action="store_true")
    a = ap.parse_args()
    s = a.serial
    to_apk = Path(a.to_apk)
    to_vc = int(re.search(r"versionCode='(\d+)'", subprocess.run(
        [str(sorted((Path.home() / "Library/Android/sdk/build-tools").iterdir())[-1] / "aapt2"), "dump", "badging", str(to_apk)],
        capture_output=True, text=True).stdout).group(1))
    sha = hashlib.sha256(to_apk.read_bytes()).hexdigest()

    adb(s, "uninstall", PKG)
    adb(s, "install", "-g", a.from_apk)
    before = version_code(s)
    adb(s, "shell", "appops", "set", PKG, "REQUEST_INSTALL_PACKAGES", "allow" if a.allow_unknown_sources else "default")
    adb(s, "shell", "am", "start", "-n", f"{PKG}/com.bitchat.android.MainActivity")
    time.sleep(5)
    adb(s, "push", str(to_apk), "/data/local/tmp/mosh_update.apk")
    subprocess.run(["adb", "-s", s, "shell",
                    f"run-as {PKG} mkdir -p cache/update && cat /data/local/tmp/mosh_update.apk | run-as {PKG} sh -c 'cat > cache/update/MoshGrid-{to_vc}.apk'"],
                   check=True, timeout=120)
    print(f"installed {before}, updating to {to_vc}, unknown sources {'allowed' if a.allow_unknown_sources else 'not allowed'}")
    try:
        print("hook:", Device(s, "dut").cmd("self_update", timeout_ms=60_000, version_code=str(to_vc), sha256=sha))
    except Exception as e:  # noqa: BLE001 - the app is replaced mid-call when the update is silent
        print("hook ended:", str(e)[:120])

    asked, after = False, before
    for _ in range(30):
        asked = asked or installer_ui(s)
        after = version_code(s)
        if after == to_vc or asked:
            break
        time.sleep(2)
    silent = after == to_vc and not asked
    print(f"result: version {after}, Android asked to confirm: {asked}, silent update: {silent}")
    adb(s, "shell", "input", "keyevent", "4")
    return 0 if silent else 1


if __name__ == "__main__":
    os.environ["PATH"] = os.path.expanduser("~/Library/Android/sdk/platform-tools") + os.pathsep + os.environ.get("PATH", "")
    sys.exit(main())
