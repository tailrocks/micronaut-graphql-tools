#!/usr/bin/env python3
"""Line-branch rule of the release workflow (.github/workflows/release.yml), kept in a script so that
.github/scripts/test-release-tag.py runs the same code as the workflow.

A release tag X.Y.Z[-M<n>|-RC<n>] is publishable when its commit is an ancestor of the line branch named by the tag
(`1.0.x` for 1.0.Z and 1.0.0-RC1, `2.0.x` for 2.0.0-M1 and 2.0.0-RC1) or of master, and when the major and minor of the tag
equal the major and minor of the `projectVersion` in gradle.properties at the tagged commit. A commit that is only on another
line is refused.

Usage, from the checkout of the tagged sources: check-release-line.py TAG
Prints an `::error::` line and exits 1 when the tag is refused; changes nothing and publishes nothing.
"""
import re
import subprocess
import sys

# The default branch before the rename of #632. A 2.0.Z tag is covered by its line branch `2.0.x`, so after the rename nothing else
# is needed: the fetch of the vanished `master` fails and counts as "not an ancestor". 1.0.Z tags must come from `1.0.x` then.
DEFAULT_BRANCH = "master"
TAG_PATTERN = re.compile(r"(\d+)\.(\d+)\.\d+(?:-(?:M[1-9][0-9]*|RC[1-9][0-9]*))?")
VERSION_PATTERN = re.compile(r"(\d+)\.(\d+)\.\d+(?:-\S+)?")


def line_branch(tag):
    """The line branch named by the tag: `1.0.x` for `1.0.1` and `1.0.0-RC1`."""
    match = TAG_PATTERN.fullmatch(tag)
    if match is None:
        raise ValueError(f"not a release tag: {tag!r}")
    return f"{match.group(1)}.{match.group(2)}.x"


def major_minor(version):
    match = VERSION_PATTERN.fullmatch(version)
    return None if match is None else (match.group(1), match.group(2))


def check_tag_commit(tag, project_version, is_on_branch):
    """Returns an error message, or None when the tag may be published.

    project_version: `projectVersion` from gradle.properties at the tagged commit.
    is_on_branch: function(branch name) -> True when the tagged commit is an ancestor of that branch.
    """
    try:
        line = line_branch(tag)
    except ValueError as error:
        return str(error)
    if major_minor(tag) != major_minor(project_version):
        return f"The major and minor of tag {tag} differ from the project version {project_version} of its commit."
    if is_on_branch(line) or is_on_branch(DEFAULT_BRANCH):
        return None
    return f"The commit of tag {tag} is on neither {line} nor {DEFAULT_BRANCH}."


def _git_ancestor(branch):
    fetched = subprocess.run(
        ["git", "fetch", "--no-tags", "origin", f"{branch}:refs/remotes/origin/{branch}"],
        check=False, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
    )
    if fetched.returncode != 0:
        return False
    return subprocess.run(
        ["git", "merge-base", "--is-ancestor", "HEAD", f"refs/remotes/origin/{branch}"], check=False
    ).returncode == 0


def _project_version():
    text = open("gradle.properties", encoding="utf-8").read()
    found = re.findall(r"^projectVersion=(.*)$", text, flags=re.MULTILINE)
    return found[0].strip() if len(found) == 1 else ""


def main(argv):
    if len(argv) != 2:
        print("usage: check-release-line.py TAG", file=sys.stderr)
        return 2
    error = check_tag_commit(argv[1], _project_version(), _git_ancestor)
    if error:
        print(f"::error::{error} Nothing is published.", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
