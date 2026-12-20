#!/usr/bin/env python3
"""Writes the sorted list of the tests that a job executed, so that two full runs of gradle.yml can be diffed.

  list-executed-tests.py [ROOT] [OUTPUT]

Reads every `build/test-results/**/TEST-*.xml` (the JUnit XML of Gradle) under ROOT (default: the current directory) and writes one line,
`<classname><TAB><test name>`, for every test case that ran, sorted and without repeats, to OUTPUT (default: `executed-tests.txt`). A case
that was skipped did not execute and is left out, so a test that starts to be skipped shows up in a diff as a missing line. A test that the
retry plugin ran twice is one line. The summary (the number of lines and of result files) goes to standard output.

It never fails a job: an unreadable file is reported on standard error and left out, and a job without test results writes an empty file
(an empty list is also a fact that a diff shows).
"""
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def result_files(root):
    return sorted(p for p in root.rglob("TEST-*.xml") if "build" in p.parts and "test-results" in p.parts)


def executed(path):
    """The (classname, name) pairs of the test cases of one result file that ran."""
    cases = []
    for case in ET.parse(path).getroot().iter("testcase"):
        if case.find("skipped") is not None:
            continue
        cases.append((case.get("classname") or "", case.get("name") or ""))
    return cases


def main(argv):
    root = Path(argv[1] if len(argv) > 1 else ".")
    output = Path(argv[2] if len(argv) > 2 else "executed-tests.txt")
    tests, files = set(), result_files(root)
    for path in files:
        try:
            tests.update(executed(path))
        except (ET.ParseError, OSError) as error:
            print(f"::warning::list-executed-tests: {path}: {error}", file=sys.stderr)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text("".join(f"{classname}\t{name}\n" for classname, name in sorted(tests)), encoding="utf-8")
    print(f"{len(tests)} executed tests from {len(files)} result files written to {output}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
