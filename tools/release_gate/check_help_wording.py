#!/usr/bin/env python3
"""Release gate: the app says "Help", never "alert" (1.9.0, task 3.1).

Reads every Kotlin string literal under app/src/main (plain and raw, comments skipped), drops the
${...} and $name template parts, and fails on alert, alerts, alerted or alerting in any case, unless
the file plus the literal (as written in the source) is in help_wording_allow.txt. It also reads the
values in res/values/strings.xml.

    python3 tools/release_gate/check_help_wording.py

IDs keep their old names (shortcut id, action, channel ids, notice keys, pref keys): only those
belong in the allowlist.
"""
import re
import sys
from pathlib import Path

WORD = re.compile(r"\balert(s|ed|ing)?\b", re.IGNORECASE)
ROOT = Path(__file__).resolve().parents[2]
MAIN = "app/src/main"
STRINGS = "app/src/main/res/values/strings.xml"
ALLOW = Path(__file__).with_name("help_wording_allow.txt")


class _Lexer:
    def __init__(self, src):
        self.s, self.i, self.out = src, 0, []

    def line(self, at):
        return self.s.count("\n", 0, at) + 1

    def code(self, stop_at_brace=False):
        """Reads code until the end, or until the } closing a ${...} template when [stop_at_brace]."""
        s, depth = self.s, 0
        while self.i < len(s):
            c, nxt = s[self.i], s[self.i:self.i + 2]
            if nxt == "//":
                end = s.find("\n", self.i)
                self.i = len(s) if end < 0 else end
            elif nxt == "/*":
                self.block_comment()
            elif s.startswith('"""', self.i):
                self.string(raw=True)
            elif c == '"':
                self.string(raw=False)
            elif c == "'":
                self.char()
            elif c == "{":
                depth += 1
                self.i += 1
            elif c == "}":
                self.i += 1
                if stop_at_brace:
                    if depth == 0:
                        return
                    depth -= 1
            else:
                self.i += 1

    def block_comment(self):
        s, depth = self.s, 0
        while self.i < len(s):
            if s.startswith("/*", self.i):
                depth += 1
                self.i += 2
            elif s.startswith("*/", self.i):
                depth -= 1
                self.i += 2
                if depth == 0:
                    return
            else:
                self.i += 1

    def char(self):
        s = self.s
        self.i += 1
        if self.i < len(s) and s[self.i] == "\\":
            self.i += 2
        else:
            self.i += 1
        end = s.find("'", self.i)
        self.i = len(s) if end < 0 else end + 1

    def string(self, raw):
        s, quote = self.s, '"""' if raw else '"'
        start = self.i
        self.i += len(quote)
        body_start, text = self.i, []
        while self.i < len(s):
            if s.startswith(quote, self.i):
                # A raw string may end in more quotes than three: the extra ones are text.
                if raw:
                    while s.startswith('""""', self.i):
                        text.append('"')
                        self.i += 1
                body = s[body_start:self.i]
                self.i += len(quote)
                self.out.append((self.line(start), body, "".join(text)))
                return
            c = s[self.i]
            if not raw and c == "\\":
                text.append(s[self.i:self.i + 2])
                self.i += 2
            elif s.startswith("${", self.i):
                self.i += 2
                text.append(" ")
                self.code(stop_at_brace=True)
            elif c == "$" and self.i + 1 < len(s) and (s[self.i + 1].isalpha() or s[self.i + 1] == "_"):
                self.i += 1
                while self.i < len(s) and (s[self.i].isalnum() or s[self.i] == "_"):
                    self.i += 1
                text.append(" ")
            elif not raw and c == "\n":
                break  # unclosed: not a literal
            else:
                text.append(c)
                self.i += 1
        self.out.append((self.line(start), s[body_start:self.i], "".join(text)))


def literals(source):
    """(line, literal as written, its text without template parts) for every string literal."""
    lx = _Lexer(source)
    lx.code()
    return sorted(lx.out, key=lambda t: t[0])


def hits(path, source, allow):
    """(line, literal) for every literal in [path] that says alert and isn't allowed."""
    return [(line, raw) for line, raw, text in literals(source) if WORD.search(text) and (path, raw) not in allow]


def xml_hits(xml):
    out = []
    for m in re.finditer(r"<string\b[^>]*>(.*?)</string>", xml, re.S):
        if WORD.search(m.group(1)):
            out.append((xml.count("\n", 0, m.start()) + 1, m.group(1)))
    return out


def load_allow(path=ALLOW):
    allow = set()
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.strip() and not line.startswith("#"):
            file, _, raw = line.partition(" :: ")
            allow.add((file.strip(), raw))
    return allow


def main():
    allow, bad, files, count = load_allow(), [], 0, 0
    for f in sorted((ROOT / MAIN).rglob("*.kt")):
        rel = f.relative_to(ROOT).as_posix()
        src = f.read_text(encoding="utf-8")
        files += 1
        count += len(literals(src))
        bad += [(rel, line, raw) for line, raw in hits(rel, src, allow)]
    bad += [(STRINGS, line, raw) for line, raw in xml_hits((ROOT / STRINGS).read_text(encoding="utf-8"))]
    for rel, line, raw in bad:
        print(f"{rel}:{line}: \"{raw}\"")
    if bad:
        print(f"help wording: FAIL, {len(bad)} literals say alert (say Help, or allow an ID in {ALLOW.name})")
        return 1
    print(f"help wording: ok, {count} literals in {files} Kotlin files and strings.xml say no alert")
    return 0


if __name__ == "__main__":
    sys.exit(main())
