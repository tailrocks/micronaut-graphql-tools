#!/usr/bin/env python3
"""Tests classify-changes.py: documentation-only, CI-only, test-only, mixed and code changes, and the build files that justify the allowlist.
Run by the actionlint job; needs no network, no Gradle and no git."""
import importlib.util
import re
import subprocess
import sys
from pathlib import Path

scripts = Path(__file__).resolve().parent
root = scripts.parent.parent
spec = importlib.util.spec_from_file_location("classify_changes", scripts / "classify-changes.py")
classify = importlib.util.module_from_spec(spec)
spec.loader.exec_module(classify)
failures = []


def expect(name, paths, affected):
    got, why = classify.native_affected(paths)
    if got != affected:
        failures.append(f"{name}: native_affected={got} ({why}), expected {affected}")


# Documentation only
expect("the guide", ["src/main/docs/guide/errors.adoc"], False)
expect("root documents", ["README.md", "AGENTS.md", "MAINTAINING.md", "CONTRIBUTING.md"], False)
expect("a module readme", ["test-suite-java/README.md", "graphql-tools-client/README.md"], False)
expect("design notes", ["docs/design/code-generator.md"], False)
# CI only
expect("issue and pull request templates", [".github/ISSUE_TEMPLATE/decision.yaml", ".github/PULL_REQUEST_TEMPLATE.md", ".github/instructions/docs.instructions.md"], False)
expect("the gate scripts and their tests", [".github/scripts/check-gate.py", ".github/scripts/test-check-gate.py", ".github/scripts/mirror-real-run.sh"], False)
expect("the renovate config", [".github/renovate.json"], False)
expect("the workflow itself", [".github/workflows/gradle.yml"], True)
expect("the setup action", [".github/actions/setup-build/action.yml"], True)
expect("the download retry wrapper", [".github/scripts/retry-on-download-failure.sh"], True)
expect("the canary (checkNativeCoverage reads it)", [".github/workflows/canary.yml"], True)
expect("the publishing init script", [".github/gradle/publish-github-packages.init.gradle.kts"], True)
# Tests of a library module
expect("a library spec", ["graphql-tools/src/test/groovy/io/x/YSpec.groovy"], False)
expect("a corpus case of the processor", ["graphql-tools-processor/src/test/resources/corpus/binding/a/case.yaml"], False)
expect("the build tools samples", ["test-suite-build/samples/java-gradle/build.gradle.kts", "test-suite-build/src/test/groovy/ASpec.groovy"], False)
expect("a functional scenario", ["graphql-tools-gradle-plugin/src/functionalTest/groovy/XSpec.groovy"], False)
expect("codegen test resources are compiled into test-suite-java", ["graphql-tools-codegen/src/test/resources/golden/input-omission-java/A.java"], True)
expect("codegen test sources are not", ["graphql-tools-codegen/src/test/groovy/io/x/KotlinEmitterSpec.groovy"], False)
# Code and build files
expect("a library main source", ["graphql-tools-processor/src/main/java/io/x/Y.java"], True)
expect("a native hint", ["graphql-tools/src/main/resources/META-INF/native-image/io.x/reflect-config.json"], True)
expect("a test suite source", ["test-suite-java/src/test/java/io/x/YTest.java"], True)
expect("a test suite schema", ["test-suite-java/src/main/resources/schema.graphqls"], True)
expect("the shared codegen schemas", ["config/codegen-suites/resources/schema.graphqls"], True)
expect("the root build file", ["build.gradle.kts"], True)
expect("a project build file", ["graphql-tools/build.gradle.kts"], True)
expect("the build file of the build tools project", ["test-suite-build/build.gradle.kts"], True)
expect("the version catalog", ["gradle/libs.versions.toml"], True)
expect("buildSrc", ["buildSrc/src/main/kotlin/x.gradle.kts"], True)
expect("gradle.properties", ["gradle.properties"], True)
expect("a tool version file", ["mise.jdk25.toml"], True)
expect("an unknown top-level file", ["osv-scanner.toml"], True)
# Mixed: one native path decides
expect("docs and one main source", ["README.md", "graphql-tools/src/main/java/io/x/Y.java"], True)
expect("tests and one build file", ["graphql-tools/src/test/groovy/io/x/YSpec.groovy", "graphql-tools-binding/build.gradle.kts"], True)
expect("an empty list (an unreadable diff) runs the images", [], True)
expect("blank lines only", ["", "  "], True)


def run(stdin):
    return subprocess.run([sys.executable, str(scripts / "classify-changes.py"), "native"], input=stdin, capture_output=True, text=True)


out = run("README.md\n")
if (out.returncode, out.stdout.strip()) != (0, "false"):
    failures.append(f"command line, docs only: {out.returncode} {out.stdout!r} {out.stderr!r}")
out = run("README.md\ngraphql-tools/src/main/java/A.java\n")
if (out.returncode, out.stdout.strip()) != (0, "true"):
    failures.append(f"command line, mixed: {out.returncode} {out.stdout!r}")
if subprocess.run([sys.executable, str(scripts / "classify-changes.py")], input="", capture_output=True, text=True).returncode == 0:
    failures.append("a missing argument must fail")

# The allowlist rests on one fact: no build file of the native suites names a test directory of a library module, except the codegen test
# resources. A new reference fails here until the allowlist is changed with it.
named = re.compile(r"graphql-tools[a-z-]*/src/(test|functionalTest)[^\"')\s]*")
suites = [p for p in root.glob("test-suite-*") if p.name not in ("test-suite-build", "test-suite-benchmarks", "test-suite-benchmarks-client", "test-suite-tck")]
build_files = [root / "build.gradle.kts", root / "settings.gradle.kts"] + [f for d in suites + [root / "buildSrc"] for f in d.rglob("*.kts") if "/build/" not in str(f)]
for f in build_files:
    for line in f.read_text().splitlines():
        if line.lstrip().startswith("//"):
            continue
        for m in named.finditer(line):
            if not m.group(0).startswith("graphql-tools-codegen/src/test/resources"):
                failures.append(f"{f.relative_to(root)} names {m.group(0)}: a native suite reads a library test directory, so classify-changes.py must treat it as native")

if failures:
    for f in failures:
        print(f"FAIL {f}", file=sys.stderr)
    sys.exit(1)
print("test-classify-changes: all cases pass")
