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


def requires_fragment(title):
    return REQUIRED_TITLE.match(title) is not None


def section_bounds(lines):
    """1-based (heading, last) line numbers of the Unreleased section; None when there is no such heading."""
    if UNRELEASED not in lines:
        return None
    heading = lines.index(UNRELEASED)
    nxt = next((i for i in range(heading + 1, len(lines)) if lines[i].startswith("== ")), len(lines))
    return heading + 1, nxt


def unreleased_bullets(text):
    """The bullet lines (`* `) of the Unreleased section; empty when there is no such heading."""
    lines = text.splitlines()
    bounds = section_bounds(lines)
    if bounds is None:
        return set()
    heading, last = bounds
    return {line.rstrip() for line in lines[heading:last] if line.startswith("* ")}


def adds_unreleased_bullet(base_text, head_text):
    """True when the head has a bullet in the Unreleased section that the base has not: an added or an edited bullet.

    Removing a bullet (moving it into a fragment) and editing the section's other text pass, so the migration of #1589 passes.
    """
    return bool(unreleased_bullets(head_text) - unreleased_bullets(base_text))


def moved_bullets(base_text, head_text):
    """The bullets that the head removes from the Unreleased section: the migration of #1589 moves each into a fragment."""
    return unreleased_bullets(base_text) - unreleased_bullets(head_text)


def new_fragments(contents, base_text, head_text):
    """The added or modified fragments (name -> text) that are not a bullet moved out of the Unreleased section.

    A fragment whose text equals a bullet that the same pull request removes from the section is a move, not a new change,
    so moving the list into fragments (#1589) does not count against the one-fragment rule.
    """
    moved = moved_bullets(base_text, head_text)
    return [name for name, text in contents.items() if text.strip() not in moved]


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
            f"The pull request adds or edits a bullet of the `{UNRELEASED}` section of {HISTORY}. Write a fragment "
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
    added = [name for name in git("diff", "--name-only", "--no-renames", "--diff-filter=AM", base, head, "--", FRAGMENT_DIR).splitlines() if name]
    base_history = git("show", f"{base}:{HISTORY}")
    head_history = git("show", f"{head}:{HISTORY}")
    contents = {name: git("show", f"{head}:{name}") for name in added}
    found = problems(title, labels, new_fragments(contents, base_history, head_history),
                     adds_unreleased_bullet(base_history, head_history), body)
    for message in found:
        print(f"::error title=release note::{message}")
    return 1 if found else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
