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


def expect_class(name, cls, paths, affected):
    got, why = classify.affected(cls, paths)
    if got != affected:
        failures.append(f"{name} ({cls}): affected={got} ({why}), expected {affected}")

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


# The heavy-job classes. Each row: paths, then the verdict of native, library, buildtools and docs.
CLASS_CASES = [
    ("a guide page", ["src/main/docs/guide/errors.adoc"], (False, False, False, True)),   # docs-only: runs the docs build, not the library jobs
    ("the root documents", ["README.md", "AGENTS.md", "MAINTAINING.md"], (False, False, False, False)),
    ("a module readme", ["graphql-tools/README.md"], (False, False, False, False)),
    ("design notes", ["docs/design/code-generator.md"], (False, False, False, False)),
    ("a gate script and its test", [".github/scripts/check-gate.py", ".github/scripts/test-check-gate.py"], (False, False, False, False)),
    ("the port ledger script (not on the native allowlist: unchanged)", [".github/scripts/port-ledger.py"], (True, False, False, False)),
    ("the templates", [".github/ISSUE_TEMPLATE/decision.yaml", ".github/PULL_REQUEST_TEMPLATE.md", ".github/renovate.json"], (False, False, False, False)),
    ("the download wrapper every heavy job runs", [".github/scripts/retry-on-download-failure.sh"], (True, True, True, True)),
    ("the classifier itself", [".github/scripts/classify-changes.py"], (True, True, True, True)),
    ("the workflow", [".github/workflows/gradle.yml"], (True, True, True, True)),
    ("the setup action", [".github/actions/setup-build/action.yml"], (True, True, True, True)),
    ("an init script of the cache seed", [".github/gradle/resolve-all-dependencies.init.gradle.kts"], (True, True, True, True)),
    ("a library main source", ["graphql-tools/src/main/java/io/x/Y.java"], (True, True, True, True)),
    ("a unit test of a library module", ["graphql-tools/src/test/groovy/io/x/YSpec.groovy"], (False, True, False, False)),
    ("a unit test of the plugin (build tools keeps it: conservative)", ["graphql-tools-gradle-plugin/src/test/groovy/io/x/YSpec.groovy"], (False, True, True, False)),
    ("a functional scenario of the plugin", ["graphql-tools-gradle-plugin/src/functionalTest/groovy/XSpec.groovy"], (False, True, True, True)),
    ("a build tools sample", ["test-suite-build/samples/java-gradle/build.gradle.kts"], (False, True, True, True)),
    ("a test suite source", ["test-suite-java/src/test/java/io/x/YTest.java"], (True, True, True, True)),
    ("the codegen golden inputs", ["graphql-tools-codegen/src/test/resources/golden/a/A.java"], (True, True, True, True)),
    ("a build file", ["graphql-tools-binding/build.gradle.kts"], (True, True, True, True)),
]
for name, paths, verdicts in CLASS_CASES:
    for cls, want in zip(("native", "library", "buildtools", "docs"), verdicts):
        expect_class(name, cls, paths, want)
expect_class("an empty list runs every class", "library", [], True)
expect_class("a docs-only change does not run the library jobs", "library", ["src/main/docs/guide/a.adoc", "README.md"], False)
expect_class("a docs-only change runs the docs job", "docs", ["src/main/docs/guide/a.adoc", "README.md"], True)
# check-library runs the docs specs of the modules (readmes, the guide): a docs-only change runs it, a CI-script change does not.
expect_class("CONTRIBUTING.md runs the library jobs (the root check reads its native coverage table)", "library", ["CONTRIBUTING.md"], True)
expect_class("another root document does not run the library jobs", "library", ["MAINTAINING.md"], False)
expect_class("a guide page runs check-library", "librarydocs", ["src/main/docs/guide/errors.adoc"], True)
expect_class("a module readme runs check-library", "librarydocs", ["graphql-tools-security/README.md"], True)
expect_class("a root document runs check-library", "librarydocs", ["CONTRIBUTING.md"], True)
expect_class("a CI script does not run check-library", "librarydocs", [".github/scripts/check-gate.py"], False)
expect_class("a design note does not run check-library", "librarydocs", ["docs/notes.md"], False)
expect_class("a library main source runs check-library", "librarydocs", ["graphql-tools/src/main/java/A.java"], True)
expect_class("a library main source among documents runs the library jobs", "library", ["README.md", "graphql-tools/src/main/java/A.java"], True)

# The default leg of `build` leaves the library tests to `check-library` (check-gate.py, rule 10), so on a pull request `check-library` must run
# wherever `build` runs its steps. A job skips only when EVERY path is on its allowlist, so it is enough that the allowlist of `librarydocs` is a subset
# of the allowlist of `library` (one path that `librarydocs` does not skip is then not skipped by `library` either, and RUN_ALWAYS is common to both).
extra = [p.pattern for p in classify.SKIP["librarydocs"] if p.pattern not in {q.pattern for q in classify.SKIP["library"]}]
if extra:
    failures.append(f"the allowlist of librarydocs (check-library) has patterns that library (build) does not: {extra}; build would run its steps on a pull request where check-library is skipped, and the library tests would run nowhere")
for path in ["graphql-tools/src/main/java/A.java", "graphql-tools-processor/src/test/groovy/ASpec.groovy", "graphql-tools-codegen/src/test/resources/golden/A.java",
             "graphql-tools-client/README.md", "README.md", "CONTRIBUTING.md", "MAINTAINING.md", "src/main/docs/guide/a.adoc", "docs/notes.md", "build.gradle.kts",
             "gradle/libs.versions.toml", ".github/workflows/gradle.yml", ".github/scripts/check-gate.py", ".github/scripts/classify-changes.py", "test-suite-java/src/main/java/A.java",
             "unknown/file.txt", ".github/renovate.json"]:
    if classify.affected("library", [path])[0] and not classify.affected("librarydocs", [path])[0]:
        failures.append(f"{path} runs the library jobs (build) but not check-library, which owns the library tests of the default leg")

# The heavy jobs read the scripts that the workflow runs, and no allowlist may skip one of them. The names come from gradle.yml itself.
workflow = (root / ".github" / "workflows" / "gradle.yml").read_text().splitlines()
heavy = ("build", "allocation", "check-library", "graphql-java-compat", "build-tools", "kotlin-corpus", "post-compile-corpus", "docs")
job, bodies = None, {}
for line in workflow:
    if m := re.match(r"^  ([a-z-]+):\s*$", line):
        job = m.group(1)
        bodies[job] = []
    elif job:
        bodies[job].append(line)
script_names = {m for name in heavy for line in bodies.get(name, []) for m in re.findall(r"\.github/scripts/[A-Za-z0-9_.-]+", line)}
if not script_names:
    failures.append("no heavy job names a script: the parse of gradle.yml is broken")
for name in sorted(script_names):
    for cls in ("library", "buildtools", "docs"):
        expect_class(f"the heavy jobs run {name}", cls, [name], True)


def run(stdin, cls="native"):
    return subprocess.run([sys.executable, str(scripts / "classify-changes.py"), cls], input=stdin, capture_output=True, text=True)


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
