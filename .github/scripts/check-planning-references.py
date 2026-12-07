#!/usr/bin/env python3
"""Keeps the maintainers' planning notes out of the repository (see CONTRIBUTING.md, "Pull requests").

Comments, docs and build files do not cite a decision id, a design rule id or a path into the planning folder. A reader of the repository
cannot resolve those ids, so the reason is written out in place, or an issue or pull request number is given. The check reads every text
file that git tracks or would track (ignored local content such as an IDE folder or a log is not scanned) and fails with file:line for each hit.
"""
import re
import subprocess
import sys

# Each form is split in two, so that this file does not contain the text it looks for.
FORBIDDEN = [
    re.compile(r"\bD-" + r"[0-9]{2}\b"),
    re.compile(r"\bDD-" + r"[0-9]+"),
    re.compile(r"opus" + r"-design"),
    re.compile(r"\.plan" + r"ning/"),
]
# Not repository content: build output, VCS and Gradle state, and the local notes folders that git excludes.
SKIPPED_DIRECTORIES = {"build", ".git", ".gradle", ".planning", ".claude"}

listed = subprocess.run(["git", "ls-files", "-z", "--cached", "--others", "--exclude-standard"],
                        check=True, capture_output=True).stdout.split(b"\0")
findings = []
for name in sorted({n.decode() for n in listed if n}):
    if SKIPPED_DIRECTORIES.intersection(name.split("/")[:-1]):
        continue
    try:
        with open(name, "rb") as handle:
            data = handle.read()
    except (FileNotFoundError, IsADirectoryError):
        continue
    if b"\0" in data:
        continue
    for number, line in enumerate(data.decode("utf-8", errors="replace").split("\n"), 1):
        if any(p.search(line) for p in FORBIDDEN):
            findings.append((name, number, line.strip()))

for name, number, line in findings:
    print(f"::error file={name},line={number},title=check-planning-references::{line}")
if findings:
    sys.exit("check-planning-references: write the reason out, or cite an issue or pull request instead")
print("check-planning-references: no decision id, design rule id or planning file is cited")
