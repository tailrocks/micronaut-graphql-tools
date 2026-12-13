#!/usr/bin/env python3
"""Tests port-ledger.py against throwaway git repositories, one case each. Run by the actionlint job; needs no network and no Gradle."""
import subprocess
import sys
import tempfile
from pathlib import Path

scripts = Path(__file__).resolve().parent
LEDGER = scripts / "port-ledger.py"
GIT = ["git", "-c", "user.name=ledger", "-c", "user.email=ledger@example.invalid", "-c", "commit.gpgsign=false"]
failures = []


def git(repo, *args):
    return subprocess.run([*GIT, *args], cwd=repo, capture_output=True, text=True, check=True).stdout.strip()


def commit(repo, name, message):
    (repo / name).write_text(message)
    git(repo, "add", name)
    git(repo, "commit", "-q", "-m", message)
    return git(repo, "rev-parse", "HEAD")


def new_repo(tmp, name):
    repo = Path(tmp) / name
    repo.mkdir()
    git(repo, "init", "-q", "-b", "master")
    commit(repo, "base.txt", "base")
    git(repo, "branch", "1.0.x")
    return repo


def ledger(repo):
    result = subprocess.run([sys.executable, str(LEDGER), "--source", "1.0.x", "--target", "master"],
                            cwd=repo, capture_output=True, text=True)
    return result.returncode, result.stdout + result.stderr


def expect(name, repo, passes, needle=""):
    code, out = ledger(repo)
    if (code == 0) != passes or (needle and needle not in out):
        failures.append(f"{name}: exit {code}, expected {'pass' if passes else 'failure'}{' with ' + needle if needle else ''}\n{out}")


with tempfile.TemporaryDirectory() as tmp:
    repo = new_repo(tmp, "missing")
    git(repo, "checkout", "-q", "1.0.x")
    commit(repo, "fix.txt", "fix: a 1.0 defect")
    git(repo, "checkout", "-q", "master")
    expect("a commit missing on the target fails and is listed", repo, False, "fix: a 1.0 defect")

    repo = new_repo(tmp, "cherry-picked")
    git(repo, "checkout", "-q", "1.0.x")
    fix = commit(repo, "fix.txt", "fix: a 1.0 defect")
    git(repo, "checkout", "-q", "master")
    git(repo, "cherry-pick", "-x", fix)
    expect("a commit cherry-picked with -x on the target passes", repo, True)

    repo = new_repo(tmp, "backport")
    fix = commit(repo, "fix.txt", "fix: a 2.0 defect")
    git(repo, "checkout", "-q", "1.0.x")
    git(repo, "cherry-pick", "-x", fix)
    expect("a backport of a commit of the target passes", repo, True)

    repo = new_repo(tmp, "not-applicable")
    git(repo, "checkout", "-q", "1.0.x")
    commit(repo, "legacy.txt", "fix: only the 1.0 API\n\nPort: not-applicable")
    git(repo, "checkout", "-q", "master")
    expect("a commit with the Port: not-applicable trailer passes", repo, True)

    repo = new_repo(tmp, "listed")
    git(repo, "checkout", "-q", "1.0.x")
    listed = commit(repo, "legacy.txt", "chore: a 1.0 version bump")
    unlisted = commit(repo, "other.txt", "fix: another 1.0 defect")
    git(repo, "checkout", "-q", "master")
    (repo / ".github").mkdir()
    commit(repo, ".github/port-ledger.txt", f"# exempt\n{listed} the version of the 1.0 line\n")
    expect("a commit listed in .github/port-ledger.txt on the target passes, an unlisted one fails", repo, False,
           "fix: another 1.0 defect")
    code, out = ledger(repo)
    if "a 1.0 version bump" in out:
        failures.append(f"listed commit still reported\n{out}")

if failures:
    for f in failures:
        print(f"FAIL {f}", file=sys.stderr)
    sys.exit(1)
print("test-port-ledger: all cases pass")
