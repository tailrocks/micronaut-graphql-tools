#!/usr/bin/env python3
"""Tests check-release-note.py. Run by the actionlint job; needs no network and no Gradle.

The rule is tested with the pure functions (titles, labels, added files, hunks of `git diff -U0`) and once end to end on a
throwaway repository, where the script reads the two commits itself.
"""
import importlib.util
import os
import subprocess
import sys
import tempfile
from pathlib import Path

sys.dont_write_bytecode = True
scripts = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("check_release_note", scripts / "check-release-note.py")
check = importlib.util.module_from_spec(spec)
spec.loader.exec_module(check)

FRAGMENT = check.FRAGMENT_DIR + "1550.adoc"
FRAGMENT_2 = check.FRAGMENT_DIR + "1565.adoc"
HISTORY = "\n".join([
    "Intro.",
    "",
    "== Unreleased",
    "",
    "Changes on master.",
    "",
    "=== What this release changes",
    "",
    "include::{unreleased-notes}[]",
    "",
    "== 1.0.0-RC1",
    "",
    "* Old (#1500): text.",
    "",
]) + "\n"
failures = []


def expect(name, actual, expected):
    if actual != expected:
        failures.append(f"{name}: got {actual!r}, expected {expected!r}")


def hunk_at(line, old_count, new_count=1):
    return f"@@ -{line},{old_count} +{line},{new_count} @@\n"


# 1 and 2: the fragment count of a fix, a feature and other pull requests
expect("fix without a fragment fails", len(check.problems("fix(cache): drop stale entries", [], [], False)), 1)
expect("fix with one fragment passes", check.problems("fix(cache): drop stale entries", [], [FRAGMENT], False), [])
expect("feat with one fragment passes", check.problems("feat: add a directive", [], [FRAGMENT], False), [])
expect("breaking fix with one fragment passes", check.problems("fix!: drop an option", [], [FRAGMENT], False), [])
expect("fix with a No release notes line in the body passes", check.problems("fix: typo", [], [], False, "Some text\nNo release notes: comment only\n"), [])
expect("fix with an empty No release notes line fails", len(check.problems("fix: typo", [], [], False, "No release notes:\n")), 1)
expect("fix with the words in a sentence fails", len(check.problems("fix: typo", [], [], False, "There are no release notes: none")), 1)
expect("fix with the label passes", check.problems("fix: typo in a comment", ["no-release-notes"], [], False), [])
expect("fix with the label and one fragment passes", check.problems("fix: typo", ["no-release-notes"], [FRAGMENT], False), [])
expect("fix with two fragments fails", len(check.problems("fix: two things", [], [FRAGMENT, FRAGMENT_2], False)), 1)
expect("docs pull request passes", check.problems("docs: explain the release flow", [], [], False), [])
expect("docs pull request with one fragment passes", check.problems("docs: note a change", [], [FRAGMENT], False), [])
expect("docs pull request with two fragments fails", len(check.problems("refactor: split", [], [FRAGMENT, FRAGMENT_2], False)), 1)
expect("a title that only mentions fix is not a fix", check.requires_fragment("fixture: add a sample"), False)
expect("a scope with a bracket is a fix", check.requires_fragment("fix(graphql-tools-client): retry"), True)

# 3: a change to the Unreleased section
inside_bullet = "@@ -5,0 +6 @@\n"
expect("a line of the Unreleased list is a change", check.changes_unreleased(HISTORY, hunk_at(5, 1)), True)
expect("an insertion inside the Unreleased section is a change", check.changes_unreleased(HISTORY, inside_bullet), True)
expect("the heading of the section is a change", check.changes_unreleased(HISTORY, hunk_at(3, 1)), True)
expect("an insertion after the include line of the section is a change", check.changes_unreleased(HISTORY, "@@ -9,0 +10 @@\n"), True)
expect("an insertion right before the next release is not", check.changes_unreleased(HISTORY, "@@ -10,0 +11 @@\n"), False)
expect("a change of a released section is not", check.changes_unreleased(HISTORY, hunk_at(13, 1)), False)
expect("an insertion before the heading is not", check.changes_unreleased(HISTORY, "@@ -2,0 +3 @@\n"), False)
expect("an insertion of a new section above is not", check.changes_unreleased(HISTORY, "@@ -1,0 +2,3 @@\n"), False)
expect("an edit of the released section is not a change", check.changes_unreleased(HISTORY, "@@ -12,0 +13 @@\n"), False)
expect("a PR that edits the list fails", len(check.problems("fix: x", [], [FRAGMENT], True)), 1)
expect("a PR that edits the list fails even with a fragment and the label", len(check.problems("docs: x", ["no-release-notes"], [FRAGMENT], True)), 1)

# end to end: a throwaway repository with a base commit and a head commit
def repo_with(changes):
    directory = tempfile.mkdtemp(prefix="check-release-note-")
    env = dict(os.environ, GIT_AUTHOR_NAME="t", GIT_AUTHOR_EMAIL="t@example.invalid",
               GIT_COMMITTER_NAME="t", GIT_COMMITTER_EMAIL="t@example.invalid")

    def git(*args):
        return subprocess.run(["git", "-C", directory, *args], check=True, capture_output=True, text=True, env=env).stdout

    git("init", "-q")
    for path, text in {"src/main/docs/guide/releaseHistory.adoc": HISTORY}.items():
        Path(directory, path).parent.mkdir(parents=True, exist_ok=True)
        Path(directory, path).write_text(text)
    git("add", "-A")
    git("commit", "-q", "-m", "base")
    base = git("rev-parse", "HEAD").strip()
    for path, text in changes.items():
        Path(directory, path).parent.mkdir(parents=True, exist_ok=True)
        Path(directory, path).write_text(text)
    git("add", "-A")
    git("commit", "-q", "-m", "head")
    return directory, base, git("rev-parse", "HEAD").strip()


def run_script(directory, base, head, title, labels=()):
    event = Path(directory, "event.json")
    import json
    event.write_text(json.dumps({"pull_request": {"title": title, "labels": [{"name": n} for n in labels]}}))
    env = dict(os.environ, GITHUB_EVENT_NAME="pull_request", GITHUB_EVENT_PATH=str(event))
    result = subprocess.run([sys.executable, str(scripts / "check-release-note.py"), base, head],
                            cwd=directory, env=env, capture_output=True, text=True)
    return result.returncode


directory, base, head = repo_with({FRAGMENT: "* Fix (#1550): text.\n"})
expect("end to end: fix with a fragment passes", run_script(directory, base, head, "fix: x"), 0)
expect("end to end: fix without a fragment fails", run_script(*repo_with({"README.md": "x\n"}), "fix: x"), 1)
edited = HISTORY.replace("Changes on master.", "Changes on master, edited.")
directory, base, head = repo_with({"src/main/docs/guide/releaseHistory.adoc": edited})
expect("end to end: an edit of the Unreleased section fails", run_script(directory, base, head, "docs: x"), 1)
directory, base, head = repo_with({"README.md": "x\n"})
expect("end to end: a docs pull request with no fragment passes", run_script(directory, base, head, "docs: x"), 0)

if failures:
    print("\n\n".join(failures))
    sys.exit(1)
print("check-release-note tests passed.")
