#!/usr/bin/env python3
"""Tests the release tag pattern. Run by the actionlint job; needs no network and no Gradle.

The same pattern guards three places: the tag check of the `verify` job and the check of the `publish` step in
`.github/workflows/release.yml` (Bash `[[ =~ ]]`), and `versionPattern` in `.github/gradle/publish-github-packages.init.gradle.kts`
(Kotlin Regex). This script reads the pattern out of each place, fails when they differ, and runs the fixtures below
against it. The line-branch rule lives in `.github/scripts/check-release-line.py`, which the workflow runs and this test imports;
it is tested with fixtures below. Accepted: X.Y.Z, X.Y.Z-M<n> and X.Y.Z-RC<n> (n from 1, no leading zero). Everything else is refused.
"""
import os
import importlib.util
import re
import subprocess
import sys
import tempfile
from pathlib import Path

sys.dont_write_bytecode = True

root = Path(__file__).resolve().parents[2]

ACCEPTED = [
    "1.0.0", "2.0.0", "10.20.30",
    "1.0.0-M1", "1.0.0-M5", "1.0.0-M12", "2.0.0-M1",
    "1.0.0-RC1", "1.0.0-RC2", "1.0.0-RC10", "2.0.0-RC1",
]
REFUSED = [
    "", "1", "1.0", "v1.0.0", "1.0.0.0", "1.0", "1.0.0-", "1.0.0-M", "1.0.0-RC",
    "1.0.0-rc1", "1.0.0-Rc1", "1.0.0-m1", "1.0.0-RC0", "1.0.0-RC01", "1.0.0-RC1a", "1.0.0-RC1.1", "1.0.0-RC-1",
    "1.0.0-RC1-RC2", "1.0.0-M1-RC1", "1.0.0-RC1-M1", "1.0.0RC1", "1.0.0_RC1",
    "1.0.0-SNAPSHOT", "1.0.0-M1-SNAPSHOT", "1.0.0-RC1-SNAPSHOT", "1.0.0-beta1", "1.0.0-alpha1", "1.0.0-CR1", "1.0.0-final",
    "1.0.0+build", "1.0.0 ", " 1.0.0", "latest", "master",
    "1.0.0\nBAD", "BAD\n1.0.0", "1.0.0-M5\nBAD", "1.0.0-RC1\nBAD",
    "1.0.0\n1.0.0", "\n1.0.0", "1.0.0\n", "1.0.0\r\nBAD",
]

# (tag, branches that contain the tagged commit, projectVersion at that commit, expected accepted)
LINE_CASES = [
    ("1.0.0-RC1", {"1.0.x"}, "1.0.0-SNAPSHOT", True),
    ("1.0.1", {"1.0.x"}, "1.0.1-SNAPSHOT", True),
    ("2.0.0-M1", {"2.0.x"}, "2.0.0-SNAPSHOT", True),
    ("2.0.0-RC1", {"2.0.x"}, "2.0.0-SNAPSHOT", True),
    ("2.0.1", {"2.0.x"}, "2.0.1-SNAPSHOT", True),
    ("1.0.0-RC1", {"master"}, "1.0.0-SNAPSHOT", True),
    ("1.0.1", {"master"}, "1.0.1-SNAPSHOT", True),
    ("2.0.0-M1", {"master"}, "2.0.0-SNAPSHOT", True),
    ("2.0.0-RC1", {"master"}, "2.0.0-SNAPSHOT", True),
    ("1.0.1", {"2.0.x"}, "1.0.0-SNAPSHOT", False),
    ("2.0.0-RC1", {"1.0.x"}, "2.0.0-SNAPSHOT", False),
    ("1.0.1", {"1.1.x"}, "1.0.0-SNAPSHOT", False),
    ("1.0.1", set(), "1.0.0-SNAPSHOT", False),
    ("1.1.0", {"1.0.x"}, "1.0.0-SNAPSHOT", False),
    ("2.0.0-RC1", {"2.0.x", "master"}, "1.0.0-SNAPSHOT", False),
    ("1.0.0-RC1", {"1.0.x", "master"}, "2.0.0-SNAPSHOT", False),
    ("1.0.0-RC1", {"1.0.x"}, "", False),
]
DISPATCH_ACCEPTED = ["refs/heads/master", "refs/heads/1.0.x", "refs/heads/2.0.x", "refs/heads/10.20.x"]
DISPATCH_REFUSED = [
    "", "refs/heads/main", "refs/heads/1.0.y", "refs/heads/1.x", "refs/heads/1.0.x-fix", "refs/heads/feature/1.0.x",
    "refs/heads/master2", "refs/tags/1.0.0", "refs/heads/1.0.x\nBAD", "master", "1.0.x",
]


def workflow_patterns():
    text = (root / ".github/workflows/release.yml").read_text()
    return re.findall(r'\[\[ "\$(?:tag|TAG)" =~ (.+?) \]\]', text)


def verify_runs_before_checkout():
    text = (root / ".github/workflows/release.yml").read_text()
    validation = text.find('if ! [[ "$tag" =~ ')
    checkout = text.find("uses: actions/checkout@")
    return validation >= 0 and checkout >= 0 and validation < checkout


def dispatch_ref_patterns():
    text = (root / ".github/workflows/release.yml").read_text()
    return re.findall(r'\[\[ "\$REF" =~ (.+?) \]\]', text)


def release_line_module():
    spec = importlib.util.spec_from_file_location("check_release_line", root / ".github/scripts/check-release-line.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def init_script_pattern():
    text = (root / ".github/gradle/publish-github-packages.init.gradle.kts").read_text()
    found = re.findall(r'val versionPattern = Regex\("([^"]*)"\)', text)
    return [p.replace("\\\\", "\\") for p in found]


def bash_matches(pattern, tag):
    result = subprocess.run(
        ["bash", "-c", f'[[ "$TAG" =~ {pattern} ]]'],
        env={**os.environ, "TAG": tag},
        check=False,
    )
    return result.returncode == 0


failures = []
workflow = workflow_patterns()
init = init_script_pattern()
if not verify_runs_before_checkout():
    failures.append("the verify tag check must run before the first checkout")
if len(workflow) != 2:
    failures.append(f"release.yml must check the tag in exactly two places (verify and publish), found {len(workflow)}")
if len(init) != 1:
    failures.append(f"the init script must define versionPattern exactly once, found {len(init)}")
patterns = set(workflow + init)
if len(patterns) != 1:
    failures.append(f"the tag patterns differ: {sorted(patterns)}")

if not failures:
    for check_number, pattern in enumerate(workflow, start=1):
        for tag in ACCEPTED:
            if not bash_matches(pattern, tag):
                failures.append(f"workflow check {check_number}: '{tag}' must be accepted")
        for tag in REFUSED:
            if bash_matches(pattern, tag):
                failures.append(f"workflow check {check_number}: {tag!r} must be refused")

    init_pattern = re.compile(init[0])
    for tag in ACCEPTED:
        if not init_pattern.fullmatch(tag):
            failures.append(f"init script: '{tag}' must be accepted")
    for tag in REFUSED:
        if init_pattern.fullmatch(tag):
            failures.append(f"init script: {tag!r} must be refused")


# The line-branch rule: the workflow must run the script this test imports, and the script must decide the fixtures.
workflow_text = (root / ".github/workflows/release.yml").read_text()
if 'check-release-line.py" "$TAG"' not in workflow_text:
    failures.append("release.yml must run .github/scripts/check-release-line.py on the tag")
if "merge-base --is-ancestor" in workflow_text:
    failures.append("release.yml must not carry its own ancestry check; it belongs in check-release-line.py")
dispatch = dispatch_ref_patterns()
if len(dispatch) != 1:
    failures.append(f"release.yml must check the manual-run ref in exactly one place, found {len(dispatch)}")
else:
    for ref in DISPATCH_ACCEPTED:
        if not bash_matches(dispatch[0].replace("$REF", "$TAG"), ref):
            failures.append(f"manual run from '{ref}' must be accepted")
    for ref in DISPATCH_REFUSED:
        if bash_matches(dispatch[0].replace("$REF", "$TAG"), ref):
            failures.append(f"manual run from {ref!r} must be refused")

line = release_line_module()
for tag, branches, project_version, accepted in LINE_CASES:
    error = line.check_tag_commit(tag, project_version, lambda branch, branches=branches: branch in branches)
    if accepted and error:
        failures.append(f"line rule: {tag} on {sorted(branches)} with project version '{project_version}' must be accepted: {error}")
    if not accepted and error is None:
        failures.append(f"line rule: {tag} on {sorted(branches)} with project version '{project_version}' must be refused")


def git(cwd, *args):
    subprocess.run(["git", "-c", "user.name=t", "-c", "user.email=t@example.invalid", *args], cwd=cwd, check=True,
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)


def run_script_in_clone(tag_version_on, tag, default="master"):
    """Real git: a remote with `default` (master, or 2.0.x once renamed), 1.0.x and 2.0.x; the clone is checked out at a commit made on `tag_version_on`."""
    with tempfile.TemporaryDirectory() as tmp:
        remote, clone = Path(tmp, "remote"), Path(tmp, "clone")
        remote.mkdir()
        git(remote, "init", "-q", "-b", default)
        (remote / "gradle.properties").write_text(f"projectVersion={'2.0.0' if default == '2.0.x' else '1.0.0'}-SNAPSHOT\n")
        git(remote, "add", ".")
        git(remote, "commit", "-q", "-m", "base")
        for branch in ("1.0.x", "2.0.x"):
            if branch == default:
                continue
            git(remote, "checkout", "-q", "-b", branch, default)
            (remote / "gradle.properties").write_text(f"projectVersion={branch[:-1]}0-SNAPSHOT\n")
            git(remote, "commit", "-q", "--allow-empty", "-am", branch)
        git(remote, "checkout", "-q", default)
        subprocess.run(["git", "clone", "-q", str(remote), str(clone)], check=True)
        git(clone, "checkout", "-q", "--detach", f"origin/{tag_version_on}")
        return subprocess.run([sys.executable, "-I", str(root / ".github/scripts/check-release-line.py"), tag],
                              cwd=clone, check=False, capture_output=True).returncode


for tag, on_branch, accepted in [
    ("1.0.1", "1.0.x", True), ("2.0.0-RC1", "2.0.x", True), ("1.0.0-RC1", "master", True),
    ("1.0.1", "2.0.x", False), ("2.0.0-M1", "1.0.x", False),
]:
    if (run_script_in_clone(on_branch, tag) == 0) != accepted:
        failures.append(f"script in a real clone: {tag} on {on_branch} must be {'accepted' if accepted else 'refused'}")

# After the rename of #632 there is no `master`: 2.0.x is the default branch, and its tags still need `2.0.x` only.
for tag, on_branch, accepted in [
    ("1.0.1", "1.0.x", True), ("2.0.0-RC1", "2.0.x", True), ("2.0.1", "2.0.x", True),
    ("1.0.1", "2.0.x", False), ("2.0.0-M1", "1.0.x", False),
]:
    if (run_script_in_clone(on_branch, tag, default="2.0.x") == 0) != accepted:
        failures.append(f"script in a real clone with 2.0.x as the default branch: {tag} on {on_branch} must be {'accepted' if accepted else 'refused'}")

for failure in failures:
    print(f"::error title=test-release-tag::{failure}")
if failures:
    sys.exit(1)
print(f"test-release-tag: {len(ACCEPTED)} tags accepted, {len(REFUSED)} refused by both workflow checks and the init script; "
      f"{len(LINE_CASES)} line-rule cases, {len(DISPATCH_ACCEPTED) + len(DISPATCH_REFUSED)} manual-run refs and 10 real-clone cases (master and 2.0.x as default branch) pass")
