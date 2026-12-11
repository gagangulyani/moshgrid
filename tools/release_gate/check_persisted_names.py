#!/usr/bin/env python3
"""Release gate: saved data must stay readable after an update.

Some MoshGrid stores are written with Gson, which uses field names. Release builds are shrunk by R8,
which renames fields (Group.roster -> "a"). If a new release renames a saved field differently, every
phone that updates can no longer read what it saved (groups, broadcasts, seen messages vanish).

    python3 tools/release_gate/check_persisted_names.py OLD_mapping.txt NEW_mapping.txt

Fails (exit 1) when a saved class's field from the last release is missing or has a different stored
name in the new build, or a new field took a name an old field used.
"""
import re
import sys

# Classes written to disk with Gson (keep in step with the code; nested classes count too).
SAVED = [
    "com.bitchat.android.mosh.GroupSnapshot", "com.bitchat.android.mosh.Group", "com.bitchat.android.mosh.GroupRoster",
    "com.bitchat.android.mosh.GroupMember", "com.bitchat.android.mosh.GroupMessage", "com.bitchat.android.mosh.StoredGroupMessage",
    "com.bitchat.android.mosh.MemberStatus",
    "com.bitchat.android.services.OutboxRecord",  # saved outbox (1.8.0)
    "com.bitchat.android.services.DeleteBookRecord", "com.bitchat.android.services.DeleteRecord",
    "com.bitchat.android.services.EarlyDeleteRecord",  # delete for everyone (1.8.0)
    "kotlin.Pair",  # GroupSnapshot.orphans is a list of pairs
]
PREFIXES = ["com.bitchat.android.mosh.BroadcastBook",
            "com.bitchat.android.mosh.Announcements$Announcement",  # AnnouncementHistory (1.7.5)
            "com.bitchat.android.services.SeenMessageStore"]
# Runtime objects never saved themselves; only their nested classes are.
NESTED_ONLY = ["com.bitchat.android.mosh.MoshAnnouncements"]

HEADER = re.compile(r"^(\S+) -> (\S+):$")
FIELD = re.compile(r"^    (\S+) (\w+) -> (\w+)$")


def fields(path):
    out, cls = {}, None
    for line in open(path, encoding="utf-8"):
        line = line.rstrip("\n")
        m = HEADER.match(line)
        if m:
            cls = m.group(1)
            out.setdefault(cls, {})
            continue
        f = FIELD.match(line)
        if f and cls:
            out[cls][f.group(2)] = f.group(3)
    return out


def main(old_path, new_path):
    old, new = fields(old_path), fields(new_path)
    wanted = [c for c in old if c in SAVED or any(c == p or c.startswith(p + "$") for p in PREFIXES)
              or any(c.startswith(p + "$") for p in NESTED_ONLY)]
    problems = []
    if not wanted:
        problems.append("no saved classes found in the old mapping (wrong file?)")
    for c in SAVED:
        if c not in old and c in new and new[c]:
            print(f"WARN {c}: not in the old mapping (kept or new); its stored names start now")
    for c in wanted:
        before, after = old[c], new.get(c)
        if after is None:
            problems.append(f"{c}: class gone or renamed")
            continue
        for name, stored in before.items():
            if after.get(name) != stored:
                problems.append(f"{c}.{name}: stored as '{stored}' before, '{after.get(name)}' now")
        taken = set(before.values())
        for name, stored in after.items():
            if name not in before and stored in taken:
                problems.append(f"{c}.{name}: new field takes old stored name '{stored}'")
    for p in problems:
        print("FAIL", p)
    print(f"checked {len(wanted)} saved classes: {'OK' if not problems else str(len(problems)) + ' problem(s)'}")
    return 1 if problems else 0


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    sys.exit(main(sys.argv[1], sys.argv[2]))
