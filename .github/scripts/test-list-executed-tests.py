#!/usr/bin/env python3
"""Tests list-executed-tests.py on result files that are written here: what is listed, what is left out, and that it never fails."""
import subprocess
import sys
import tempfile
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent / "list-executed-tests.py"
failures = []


def suite(cases):
    body = "".join(f'<testcase classname="{c}" name="{n}">{inner}</testcase>' for c, n, inner in cases)
    return f'<?xml version="1.0" encoding="UTF-8"?><testsuite name="s" tests="{len(cases)}">{body}</testsuite>'


def run(root):
    out = root / "out" / "executed-tests.txt"
    done = subprocess.run([sys.executable, str(SCRIPT), str(root), str(out)], capture_output=True, text=True)
    return done, out.read_text(encoding="utf-8") if out.exists() else None


def expect(label, ok, detail=""):
    if not ok:
        failures.append(f"{label} {detail}".strip())


with tempfile.TemporaryDirectory() as tmp:
    root = Path(tmp)
    (root / "a/build/test-results/test").mkdir(parents=True)
    (root / "b/build/test-results/serdeTest").mkdir(parents=True)
    (root / "c/src/test-results").mkdir(parents=True)
    (root / "a/build/test-results/test/TEST-x.A.xml").write_text(suite([("x.A", "b case", ""), ("x.A", "a case", ""), ("x.A", "skipped case", "<skipped/>"),
                                                                       ("x.A", "failed case", "<failure message='m'/>")]))
    # the retry plugin writes a case again when it ran it again; the other module has its own classes
    (root / "a/build/test-results/test/TEST-x.B.xml").write_text(suite([("x.B", "twice", ""), ("x.B", "twice", "")]))
    (root / "b/build/test-results/serdeTest/TEST-y.C.xml").write_text(suite([("y.C", "serde case", "")]))
    # a file outside build/test-results is not a result of this job
    (root / "c/src/test-results/TEST-z.D.xml").write_text(suite([("z.D", "elsewhere", "")]))
    done, text = run(root)
    expect("exits 0", done.returncode == 0, done.stderr)
    expect("sorts and keeps a failed case, drops a skipped one and repeats", text == "x.A\ta case\nx.A\tb case\nx.A\tfailed case\nx.B\ttwice\ny.C\tserde case\n", repr(text))
    expect("the summary counts lines and files", "5 executed tests from 3 result files" in done.stdout, done.stdout)

with tempfile.TemporaryDirectory() as tmp:
    root = Path(tmp)
    (root / "a/build/test-results/test").mkdir(parents=True)
    (root / "a/build/test-results/test/TEST-broken.xml").write_text("<testsuite><testcase")
    (root / "a/build/test-results/test/TEST-ok.xml").write_text(suite([("x.A", "fine", "")]))
    done, text = run(root)
    expect("an unreadable file is a warning, not a failure", done.returncode == 0 and "::warning::" in done.stderr and text == "x.A\tfine\n", f"{done.stderr!r} {text!r}")

with tempfile.TemporaryDirectory() as tmp:
    done, text = run(Path(tmp))
    expect("a job without results writes an empty list", done.returncode == 0 and text == "" and "0 executed tests from 0 result files" in done.stdout, repr(text))

if failures:
    print("test-list-executed-tests.py FAILED:\n  " + "\n  ".join(failures))
    sys.exit(1)
print("test-list-executed-tests.py: all checks passed")
