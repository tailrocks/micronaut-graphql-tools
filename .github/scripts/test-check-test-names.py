#!/usr/bin/env python3
"""Tests check-test-names.py in a throwaway git repository: a Groovy *Test class fails even when the guide includes it with snippet::."""
import subprocess
import sys
import tempfile
from pathlib import Path

script = Path(__file__).resolve().parent / "check-test-names.py"
failures = []


def run(files):
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        for name, text in files.items():
            path = root / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text)
        subprocess.run(["git", "init", "-q"], cwd=root, check=True)
        subprocess.run(["git", "add", "-A"], cwd=root, check=True)
        result = subprocess.run([sys.executable, str(script)], cwd=root, capture_output=True, text=True)
        return result.returncode, result.stdout + result.stderr


def expect(label, files, code, needle=""):
    got, out = run(files)
    if got != code or needle not in out:
        failures.append(f"{label}: exit {got} (wanted {code}), output: {out.strip()}")


GROOVY = "m/src/test/groovy/io/example/"
expect("a Spec class passes", {GROOVY + "QuickStartSpec.groovy": "class QuickStartSpec {}"}, 0)
expect("a Test class fails", {GROOVY + "QuickStartTest.groovy": "class QuickStartTest {}"}, 1, "QuickStartTest.groovy")
expect(
    "a Test class included with snippet:: still fails",
    {
        GROOVY + "QuickStartTest.groovy": "class QuickStartTest {}",
        "src/main/docs/guide.adoc": 'snippet::io.example.QuickStartTest[source="test"]\n',
    },
    1,
    "QuickStartTest.groovy",
)
expect("serdeTest is outside the check", {"m/src/serdeTest/groovy/io/example/XTest.groovy": "class XTest {}"}, 0)
expect("a testX Java method fails", {"m/src/test/java/XTest.java": "class XTest { void testFoo() {} }"}, 1, "testFoo")

if failures:
    print("\n".join(failures))
    sys.exit(1)
print("test-check-test-names: ok")
