"""Report weekly Git activity by TicketFlow team member (Python 3.9+)."""

import argparse
from collections import defaultdict
from dataclasses import dataclass, field
from datetime import datetime, timedelta, timezone
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
TEAM_TIMEZONE = timezone(timedelta(hours=5))
ALIASES = {
    "dilshat": "A / rDilshat",
    "rdilshat": "A / rDilshat",
    "rakhmatulin dilshat": "A / rDilshat",
    "darya bashar": "B / dariabashar",
    "bashar darya": "B / dariabashar",
    "dariabashar": "B / dariabashar",
    "zhanek": "C / zhnelka",
    "azimbay zhanel": "C / zhnelka",
    "zhnelka": "C / zhnelka",
    "amrayev ruslan": "D / AmrayevRRtr",
    "amrayevrrtr": "D / AmrayevRRtr",
}


@dataclass
class Activity:
    commits: int = 0
    added: int = 0
    deleted: int = 0
    files: set = field(default_factory=set)


def git(*args):
    return subprocess.check_output(
        ["git", "-C", str(ROOT), *args], encoding="utf-8", errors="surrogateescape"
    )


def weekly_activity(revision):
    rows = defaultdict(Activity)
    commits = git("log", "--no-merges", "--format=%H%x09%aN%x09%aI", revision, "--")
    for line in commits.splitlines():
        commit, author, timestamp = line.split("\t", 2)
        day = datetime.fromisoformat(timestamp).astimezone(TEAM_TIMEZONE).date()
        monday = day - timedelta(days=day.weekday())
        member = ALIASES.get(author.casefold(), f"Unmapped / {author}")
        activity = rows[monday, member]
        activity.commits += 1

        changes = git("diff-tree", "--root", "--no-commit-id", "--numstat", "--no-renames", "-r", "-z", commit)
        for record in changes.split("\0"):
            if not record:
                continue
            added, deleted, path = record.split("\t", 2)
            activity.files.add(path)
            if added != "-":
                activity.added += int(added)
                activity.deleted += int(deleted)
    return rows


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("revision", nargs="?", default="HEAD", help="Git ref or range, e.g. origin/main")
    args = parser.parse_args()
    print("Week starting | Member | Commits | Added | Deleted | Distinct files")
    for (week, member), values in sorted(weekly_activity(args.revision).items()):
        print(f"{week} | {member} | {values.commits} | {values.added} | {values.deleted} | {len(values.files)}")


if __name__ == "__main__":
    main()
