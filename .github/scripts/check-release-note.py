#!/usr/bin/env python3
"""Release-note rule of a pull request (#1589): one fragment per change, assembled at release time (see CONTRIBUTING.md).

Runs on pull_request events only; any other event exits 0. Reads the title and the labels from the event payload
(GITHUB_EVENT_PATH) and the changed files from git: the checkout of a pull request is its merge commit, so HEAD^1 is the base and
HEAD is the merge (the workflow fetches two commits of history for it). Fails when:
  1. the title starts with `fix` or `feat` (conventional commit, optional scope and `!`) and the pull request adds no fragment or
     more than one, unless it has the label `no-release-notes`;
  2. any other pull request adds more than one fragment under release-notes/unreleased/ (zero or one is allowed);
  3. the pull request changes a line of the `== Unreleased` section of releaseHistory.adoc: that section takes its bullets from the
     fragments, so a pull request edits a fragment instead.
A fragment is a new file under release-notes/unreleased/ (`<issue>.adoc`, one bullet line; the release task checks its content).

Usage: check-release-note.py [BASE HEAD]   (defaults: HEAD^1 HEAD). Prints `::error::` lines and exits 1 on a problem.
"""
import json
import os
import re
import subprocess
import sys

FRAGMENT_DIR = "src/main/docs/guide/release-notes/unreleased/"
HISTORY = "src/main/docs/guide/releaseHistory.adoc"
UNRELEASED = "== Unreleased"
NO_NOTES_LABEL = "no-release-notes"
# A line of the pull request body that waives the fragment. A body edit fires `edited`, which re-runs this check at once; a label
# does not trigger a run (the workflow has no `labeled` type, so that a label change does not cost a full CI run).
NO_NOTES_LINE = re.compile(r"(?im)^No release notes:[ \t]*\S")
REQUIRED_TITLE = re.compile(r"(fix|feat)(\([^()\n]*\))?!?:")
HUNK = re.compile(r"^@@ -(\d+)(?:,(\d+))? \+\d+(?:,\d+)? @@")


def requires_fragment(title):
    return REQUIRED_TITLE.match(title) is not None


def section_bounds(lines):
    """1-based (heading, last) line numbers of the Unreleased section; None when there is no such heading."""
    if UNRELEASED not in lines:
        return None
    heading = lines.index(UNRELEASED)
    nxt = next((i for i in range(heading + 1, len(lines)) if lines[i].startswith("== ")), len(lines))
    return heading + 1, nxt


def changes_unreleased(base_text, diff):
    """True when the diff (`git diff -U0`) changes a line of the Unreleased section of the base text.

    A hunk with old lines [a, a+b-1] changes them; a hunk with no old line (b == 0) inserts before old line a+1, which is inside
    the section when that line is after the heading and at or before the section's last line.
    """
    bounds = section_bounds(base_text.splitlines())
    if bounds is None:
        return False
    heading, last = bounds
    for line in diff.splitlines():
        match = HUNK.match(line)
        if match is None:
            continue
        start = int(match.group(1))
        count = 1 if match.group(2) is None else int(match.group(2))
        if count == 0:
            if heading < start + 1 <= last:
                return True
        elif start <= last and start + count - 1 >= heading:
            return True
    return False


def waived(labels, body):
    return NO_NOTES_LABEL in labels or NO_NOTES_LINE.search(body or "") is not None


def problems(title, labels, added, edits_unreleased, body=""):
    """The error messages for one pull request; empty when it passes."""
    found = []
    if requires_fragment(title) and not waived(labels, body) and len(added) != 1:
        found.append(
            f"The title `{title}` is a fix or a feature, so the pull request adds exactly one release-note fragment "
            f"under {FRAGMENT_DIR} (found {len(added)}). Add <issue>.adoc with the bullet of the release notes, or, when the change has no "
            f"user-visible effect, a line `No release notes: <reason>` in the pull request body (or the label `{NO_NOTES_LABEL}` before the next run)."
        )
    elif not requires_fragment(title) and len(added) > 1:
        found.append(
            f"The pull request adds {len(added)} release-note fragments under {FRAGMENT_DIR}; it may add at most one."
        )
    if edits_unreleased:
        found.append(
            f"The pull request changes the `{UNRELEASED}` section of {HISTORY}. Do not edit that section: write a fragment "
            f"under {FRAGMENT_DIR} instead, and the release task assembles it."
        )
    return found


def git(*args):
    return subprocess.run(["git", *args], check=True, capture_output=True, text=True).stdout


def main(argv):
    if os.environ.get("GITHUB_EVENT_NAME") != "pull_request":
        print("The release-note check runs on pull requests only: nothing to check.")
        return 0
    with open(os.environ["GITHUB_EVENT_PATH"], encoding="utf-8") as event:
        pull_request = json.load(event)["pull_request"]
    title = pull_request["title"]
    labels = [label["name"] for label in pull_request.get("labels", [])]
    body = pull_request.get("body") or ""
    if len(argv) not in (0, 2):
        print("Usage: check-release-note.py [BASE HEAD]", file=sys.stderr)
        return 2
    base, head = argv if argv else ("HEAD^1", "HEAD")
    added = [name for name in git("diff", "--name-only", "--no-renames", "--diff-filter=A", base, head, "--", FRAGMENT_DIR).splitlines() if name]
    base_history = git("show", f"{base}:{HISTORY}")
    diff = git("diff", "-U0", "--no-color", base, head, "--", HISTORY)
    found = problems(title, labels, added, changes_unreleased(base_history, diff), body)
    for message in found:
        print(f"::error title=release note::{message}")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
