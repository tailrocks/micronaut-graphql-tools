#!/usr/bin/env python3
"""Lists the fixes of the 1.0.x line that the 2.0 line does not have (see MAINTAINING.md, "Porting fixes between 1.0.x and the 2.0 line").

Every non-merge commit of --source after --since is checked against --target. It is ported when:
  1. a commit of --target says `cherry picked from commit <its full sha>` (`git cherry-pick -x`);
  2. it says `cherry picked from commit <X>` itself, and X is an ancestor of --target (a backport of a fix of the other line);
  3. its message has the trailer `Port: not-applicable` (the fix does not apply to the other line);
  4. --target lists its full sha in .github/port-ledger.txt (`<sha> <reason>` per line), for a commit of a
     protected branch whose message can no longer take the trailer.

Prints each missing commit as `<short sha> <subject>` and exits 1 when there is one, 0 otherwise. Pure git, no network.
--since defaults to the merge-base of --source and --target, which is the cut of the line branch.
"""
import argparse
import re
import subprocess
import sys

CHERRY_PICK = re.compile(r"cherry picked from commit ([0-9a-f]{40})")
NOT_APPLICABLE = re.compile(r"^Port: not-applicable\s*$", re.MULTILINE)
EXEMPTIONS = ".github/port-ledger.txt"


def git(*args):
    return subprocess.run(["git", *args], capture_output=True, text=True, check=True).stdout


def is_ancestor(ancestor, rev):
    return subprocess.run(["git", "merge-base", "--is-ancestor", ancestor, rev], capture_output=True).returncode == 0


def exemptions(target):
    listed = subprocess.run(["git", "show", f"{target}:{EXEMPTIONS}"], capture_output=True, text=True)
    if listed.returncode != 0:
        return set()
    return {line.split()[0] for line in listed.stdout.splitlines() if line.strip() and not line.startswith("#")}


def is_ported(sha, ported_from_target, target):
    if sha in ported_from_target:
        return True
    body = git("log", "-1", "--format=%B", sha)
    if NOT_APPLICABLE.search(body):
        return True
    origin = CHERRY_PICK.search(body)
    return origin is not None and is_ancestor(origin.group(1), target)


def main():
    parser = argparse.ArgumentParser(description="List the commits of --source that --target does not have.")
    parser.add_argument("--source", default="origin/1.0.x", help="the line whose fixes must reach the target")
    parser.add_argument("--target", default="origin/master", help="the line that must have them (2.0.x once master is renamed)")
    parser.add_argument("--since", help="check only commits after this revision (default: the merge-base of source and target)")
    args = parser.parse_args()

    since = args.since or git("merge-base", args.source, args.target).strip()
    shas = git("rev-list", "--no-merges", "--reverse", f"{since}..{args.source}").split()
    ported_from_target = set(CHERRY_PICK.findall(git("log", "--format=%B", args.target))) | exemptions(args.target)

    missing = [sha for sha in shas if not is_ported(sha, ported_from_target, args.target)]
    for sha in missing:
        print(git("log", "-1", "--format=%h %s", sha).strip())
    if missing:
        print(f"{len(missing)} of {len(shas)} commits of {args.source} since {since[:10]} are not on {args.target}")
        return 1
    print(f"all {len(shas)} commits of {args.source} since {since[:10]} are on {args.target}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
