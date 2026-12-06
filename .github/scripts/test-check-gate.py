#!/usr/bin/env python3
"""Tests check-gate.py against copies of the real workflows with one mutation each. Run by the actionlint job; needs no network and no Gradle."""
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

scripts = Path(__file__).resolve().parent
workflows = scripts.parent / "workflows"
SKIP = "(github.event.action != 'edited' || github.event.changes.base != null)"
failures = []


def run(mutate):
    with tempfile.TemporaryDirectory() as tmp:
        copy = Path(tmp) / "workflows"
        shutil.copytree(workflows, copy)
        gradle = copy / "gradle.yml"
        gradle.write_text(mutate(gradle.read_text()))
        result = subprocess.run([sys.executable, str(scripts / "check-gate.py"), str(copy)], capture_output=True, text=True)
        return result.returncode, result.stdout + result.stderr


def insert_step(job, step):
    def mutate(text):
        start = text.index(f"\n  {job}:\n")
        at = text.index("\n    steps:\n", start) + len("\n    steps:\n")
        return text[:at] + step + text[at:]
    return mutate


def expect(name, mutate, passes, needle=""):
    code, out = run(mutate)
    if (code == 0) != passes or (needle and needle not in out):
        failures.append(f"{name}: exit {code}, expected {'pass' if passes else 'failure'}{' with ' + needle if needle else ''}\n{out}")


expect("the real workflow passes", lambda t: t, True)
expect("a new step without the skip condition fails", insert_step("build", "      - run: echo new\n"), False, "must have `if:")
expect("a new named step without the skip condition fails", insert_step("docs", "      - name: New step\n        run: echo new\n"), False, "New step")
expect("only the old edited condition fails", insert_step("build", "      - run: echo new\n        if: github.event.action != 'edited'\n"), False, "must have `if:")
expect("the skip condition inline in the step line is accepted", insert_step("build", f"      - if: {SKIP}\n        run: echo new\n"), True)
expect("the skip condition alone is accepted", insert_step("build", f"      - run: echo new\n        if: {SKIP}\n"), True)
expect("the skip condition combined with && is accepted", insert_step("build", f"      - run: echo new\n        if: {SKIP} && (failure())\n"), True)
expect("a different condition combined with && fails", insert_step("build", f"      - run: echo new\n        if: failure() && {SKIP}\n"), False, "must have `if:")
expect("a step of consumer-name-guard needs no condition", insert_step("consumer-name-guard", "      - run: echo new\n"), True)
expect("a step of required needs no condition", insert_step("required", "      - run: echo new\n"), True)


def drop_mirror_step(text):
    start = text.index("\n  required:\n")
    at = text.index("      - name: Mirror the real run", start)
    end = text.index("      - name: Fail unless every gated job succeeded", at)
    return text[:at] + text[end:]


expect("removing the mirror step from required fails", drop_mirror_step, False, "mirror-real-run.sh")

if failures:
    for f in failures:
        print(f"FAIL {f}", file=sys.stderr)
    sys.exit(1)
print("test-check-gate: all cases pass")
