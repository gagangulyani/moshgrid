#!/usr/bin/env python3
"""Save the screenshots in a problem report (Report a problem, 1.8.1) as image files.

In GlitchTip, open the report and save its JSON. Then: python3 tools/report_pictures.py report.json out/
The pictures are in the report as text, because GlitchTip drops attachments (see Monitoring.userReport).
"""
import base64
import json
import re
import sys
from pathlib import Path

TYPES = ((b"RIFF", ".webp"), (b"\x89PNG", ".png"))


def pictures(node):
    """Every screenshot_N text in the report, wherever GlitchTip put it."""
    if isinstance(node, dict):
        for k, v in node.items():
            if isinstance(v, str) and re.fullmatch(r"screenshot_[1-3]", k):
                yield k, base64.b64decode(v, validate=True)
            else:
                yield from pictures(v)
    elif isinstance(node, list):
        for v in node:
            yield from pictures(v)


def main(report, out):
    found = dict(pictures(json.loads(Path(report).read_text())))
    Path(out).mkdir(parents=True, exist_ok=True)
    for name, data in sorted(found.items()):
        ext = next((e for magic, e in TYPES if data.startswith(magic)), None)
        if ext is None:
            print(f"{name}: not a picture, skipped")
            continue
        path = Path(out) / (name + ext)
        path.write_bytes(data)
        print(path)
    if not found:
        print("No screenshots in this report.")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(*sys.argv[1:])
