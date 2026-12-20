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


def expect_push(name, cls, paths, affected):
    got, why = classify.affected(cls, paths, push=True)
    if got != affected:
        failures.append(f"{name} (push, {cls}): affected={got} ({why}), expected {affected}")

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
expect("the push gate script (every gate step runs it)", [".github/scripts/push-gate.sh"], True)
expect("the list of the executed tests (every job that runs tests runs it)", [".github/scripts/list-executed-tests.py"], True)
expect("the test of the list of the executed tests is a script test", [".github/scripts/test-list-executed-tests.py"], False)
expect("the push gate test is a gate script test", [".github/scripts/test-push-gate.sh"], False)
expect("the tested tree script (every gate step runs it on a push)", [".github/scripts/tested-tree.sh"], True)
expect("the tested tree test is a gate script test", [".github/scripts/test-tested-tree.sh"], False)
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
    ("the push gate script every gate step runs", [".github/scripts/push-gate.sh"], (True, True, True, True)),
    ("the list of the executed tests every job runs", [".github/scripts/list-executed-tests.py"], (True, True, True, True)),
    ("the tested tree script every gate step runs on a push", [".github/scripts/tested-tree.sh"], (True, True, True, True)),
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


# A push (`--push`): a path is skipped only when the class skips it AND it is a document or a CI file outside workflows, actions and init scripts.
# Each row: paths, then the verdict of native, library, librarydocs, buildtools, docs and compiletime on a push.
PUSH_CASES = [
    ("design notes", ["docs/design/code-generator.md"], (False, False, False, False, False, False)),
    # check-library (librarydocs) runs for a readme or a root document on a pull request, so it does on a push: its docs specs read them
    ("root documents", ["README.md", "AGENTS.md", "MAINTAINING.md"], (False, False, True, False, False, False)),
    ("a module readme", ["graphql-tools/README.md", "test-suite-java/README.md"], (False, False, True, False, False, False)),
    ("an issue template", [".github/ISSUE_TEMPLATE/decision.yaml"], (False, False, False, False, False, False)),
    ("the other templates and the renovate config", [".github/PULL_REQUEST_TEMPLATE.md", ".github/renovate.json", ".github/instructions/docs.instructions.md"], (False, False, False, False, False, False)),
    ("a gate script and its test", [".github/scripts/check-gate.py", ".github/scripts/test-check-gate.py"], (False, False, False, False, False, False)),
    ("design notes and a template together", ["docs/a.md", ".github/ISSUE_TEMPLATE/b.yaml", "README.md"], (False, False, True, False, False, False)),
    # CONTRIBUTING.md: the root `check` reads it, so the library class (and check-library) keep running for it
    ("CONTRIBUTING.md", ["CONTRIBUTING.md"], (False, True, True, False, False, False)),
    ("the port ledger script (the native class does not skip it)", [".github/scripts/port-ledger.py"], (True, False, False, False, False, False)),
    # the guide lives under src/: a push runs it everywhere that a pull request runs it, and the library jobs too
    ("a guide page", ["src/main/docs/guide/errors.adoc"], (True, True, True, True, True, True)),
    ("the guide next to a root document", ["README.md", "src/main/docs/guide/errors.adoc"], (True, True, True, True, True, True)),
    # a test of a library module: a pull request skips it for the native, build tools and docs classes, a push never does
    ("a unit test of a library module", ["graphql-tools/src/test/groovy/io/x/YSpec.groovy"], (True, True, True, True, True, True)),
    ("a test resource of the processor corpus", ["graphql-tools-processor/src/test/resources/corpus/binding/a/case.yaml"], (True, True, True, True, True, True)),
    ("a functional scenario of the plugin", ["graphql-tools-gradle-plugin/src/functionalTest/groovy/XSpec.groovy"], (True, True, True, True, True, True)),
    ("a build tools sample", ["test-suite-build/samples/java-gradle/build.gradle.kts"], (True, True, True, True, True, True)),
    ("a test suite test", ["test-suite-java/src/test/java/io/x/YTest.java"], (True, True, True, True, True, True)),
    ("a library main source", ["graphql-tools/src/main/java/io/x/Y.java"], (True, True, True, True, True, True)),
    ("the workflow", [".github/workflows/gradle.yml"], (True, True, True, True, True, True)),
    ("another workflow", [".github/workflows/canary.yml"], (True, True, True, True, True, True)),
    ("the setup action", [".github/actions/setup-build/action.yml"], (True, True, True, True, True, True)),
    ("an init script", [".github/gradle/resolve-all-dependencies.init.gradle.kts"], (True, True, True, True, True, True)),
    ("the classifier and the download wrapper", [".github/scripts/classify-changes.py", ".github/scripts/retry-on-download-failure.sh"], (True, True, True, True, True, True)),
    ("the push gate script", [".github/scripts/push-gate.sh"], (True, True, True, True, True, True)),
    ("the push gate script next to a document", ["README.md", ".github/scripts/push-gate.sh"], (True, True, True, True, True, True)),
    ("the test of the push gate script", [".github/scripts/test-push-gate.sh"], (False, False, False, False, False, False)),
    ("the tested tree script", [".github/scripts/tested-tree.sh"], (True, True, True, True, True, True)),
    ("the tested tree script next to a document", ["README.md", ".github/scripts/tested-tree.sh"], (True, True, True, True, True, True)),
    ("the test of the tested tree script", [".github/scripts/test-tested-tree.sh"], (False, False, False, False, False, False)),
    ("a build file", ["graphql-tools-binding/build.gradle.kts"], (True, True, True, True, True, True)),
    ("the version catalog", ["gradle/libs.versions.toml"], (True, True, True, True, True, True)),
    ("gradle.properties", ["gradle.properties"], (True, True, True, True, True, True)),
    ("a path that no allowlist names", ["osv-scanner.toml"], (True, True, True, True, True, True)),
    ("documents and one main source", ["README.md", "docs/a.md", "graphql-tools/src/main/java/io/x/Y.java"], (True, True, True, True, True, True)),
    ("documents and one unit test", ["README.md", "graphql-tools/src/test/groovy/io/x/YSpec.groovy"], (True, True, True, True, True, True)),
    # src/README.md matches the module readme pattern, but it is under src/: a push never skips it
    ("src/README.md", ["src/README.md"], (True, True, True, True, True, True)),
    ("src/README.md next to a document", ["README.md", "src/README.md"], (True, True, True, True, True, True)),
    ("a nested readme is no module readme", ["graphql-tools/src/main/docs/README.md", "a/b/README.md"], (True, True, True, True, True, True)),
]
for name, paths, verdicts in PUSH_CASES:
    for cls, want in zip(("native", "library", "librarydocs", "buildtools", "docs", "compiletime"), verdicts):
        expect_push(name, cls, paths, want)
expect_push("an empty list runs on a push", "library", [], True)
expect_push("blank lines only run on a push", "native", ["", "  "], True)
expect_push("an empty list runs the compile-time budget on a push", "compiletime", [], True)
# CONTRIBUTING.md is a root document that the library class does not skip on a pull request either (it stays true above); the budget has no allowlist of its own
expect_push("CONTRIBUTING.md skips the compile-time budget", "compiletime", ["CONTRIBUTING.md"], False)
expect_push("a module readme skips the compile-time budget on a push (the pull request grep of gradle.yml runs first and keeps it)", "compiletime", ["graphql-tools/README.md"], False)
expect_push("a main source runs the compile-time budget", "compiletime", ["graphql-tools/src/main/java/A.java"], True)

# A push is never less strict than a pull request: whatever a pull request runs, a push runs. The paths are those of every case above and of the allowlists.
every_path = [p for _, paths, _ in CLASS_CASES + PUSH_CASES for p in paths] + [
    "docs/a.md", "README.md", "a/README.md", ".github/ISSUE_TEMPLATE/x.yaml", ".github/dependabot.yml", ".github/CODEOWNERS", ".github/scripts/new-script.py",
    "src/main/docs/a.adoc", "src/README.md", "src/test/java/A.java", ".github/scripts/push-gate.sh", ".github/scripts/tested-tree.sh", "graphql-tools/src/test/java/A.java", "x/src/test/java/A.java", "x/y/src/main/z.txt"]
for cls in ("native", "library", "librarydocs", "buildtools", "docs"):
    for path in every_path:
        if classify.affected(cls, [path])[0] and not classify.affected(cls, [path], push=True)[0]:
            failures.append(f"{path} ({cls}): a pull request runs it and a push skips it")
        if not classify.affected(cls, [path], push=True)[0] and not any(rx.search(path) for rx in classify.PUSH_ALLOWED):
            failures.append(f"{path} ({cls}): a push skips a path that is not on PUSH_ALLOWED")
        if ("/src/" in path or path.startswith("src/")) and not classify.affected(cls, [path], push=True)[0]:
            failures.append(f"{path} ({cls}): a push skips a path under src/")
# Without push the verdict is the one that the pull request has always had: push=False is the default and changes nothing.
for cls in ("native", "library", "librarydocs", "buildtools", "docs"):
    for path in every_path:
        if classify.affected(cls, [path]) != classify.affected(cls, [path], push=False):
            failures.append(f"{path} ({cls}): push=False differs from the default")


# the compiletime class has no pull request rule: asking for it without push is an error, never "skip everything"
try:
    classify.affected("compiletime", ["docs/a.md"], push=False)
    failures.append("affected(compiletime, push=False) must raise ValueError: it would skip every path")
except ValueError:
    pass
try:
    classify.affected("compiletime", ["docs/a.md"])
    failures.append("affected(compiletime) without push must raise ValueError")
except ValueError:
    pass
try:
    classify.affected("compiletime", [], push=False)
    failures.append("affected(compiletime, []) without push must raise ValueError too")
except ValueError:
    pass


def run(stdin, cls="native", *flags):
    return subprocess.run([sys.executable, str(scripts / "classify-changes.py"), cls, *flags], input=stdin, capture_output=True, text=True)


out = run("README.md\n")
if (out.returncode, out.stdout.strip()) != (0, "false"):
    failures.append(f"command line, docs only: {out.returncode} {out.stdout!r} {out.stderr!r}")
out = run("README.md\ngraphql-tools/src/main/java/A.java\n")
if (out.returncode, out.stdout.strip()) != (0, "true"):
    failures.append(f"command line, mixed: {out.returncode} {out.stdout!r}")
out = run("graphql-tools/src/test/groovy/io/x/YSpec.groovy\n", "native")
if (out.returncode, out.stdout.strip()) != (0, "false"):
    failures.append(f"command line, a unit test on a pull request: {out.returncode} {out.stdout!r} {out.stderr!r}")
out = run("graphql-tools/src/test/groovy/io/x/YSpec.groovy\n", "native", "--push")
if (out.returncode, out.stdout.strip()) != (0, "true"):
    failures.append(f"command line, a unit test on a push: {out.returncode} {out.stdout!r} {out.stderr!r}")
out = run("docs/a.md\n", "--push", "library")
if (out.returncode, out.stdout.strip()) != (0, "false"):
    failures.append(f"command line, the flag before the class: {out.returncode} {out.stdout!r} {out.stderr!r}")
out = run("", "library", "--push")
if (out.returncode, out.stdout.strip()) != (0, "true"):
    failures.append(f"command line, an empty push list: {out.returncode} {out.stdout!r} {out.stderr!r}")
if run("docs/a.md\n", "compiletime").returncode == 0:
    failures.append("compiletime without --push must fail: its pull request gate is not this classifier")
if run("docs/a.md\n", "library", "--bogus").returncode == 0:
    failures.append("an unknown flag must fail")
if subprocess.run([sys.executable, str(scripts / "classify-changes.py")], input="", capture_output=True, text=True).returncode == 0:
    failures.append("a missing argument must fail")

# The cache inputs: a push that changes a path that is hashed into a cache key must run its jobs, because the caches are written from a push to 2.0.x or 1.0.x only (tested-tree.sh asks
# `classify-changes.py --cache-inputs`). Everything RUN_ALWAYS matches is one; so are the rest of the inputs of the keys; documents, sources and tests are not.
def expect_cache(name, paths, touches):
    got, why = classify.touches_cache_input(paths)
    if got != touches:
        failures.append(f"{name}: touches_cache_input={got} ({why}), expected {touches}")


for name, path in [
    ("the version catalog", "gradle/libs.versions.toml"), ("the wrapper properties", "gradle/wrapper/gradle-wrapper.properties"), ("the root build file", "build.gradle.kts"),
    ("the settings file", "settings.gradle.kts"), ("a module build file", "graphql-tools-client/build.gradle.kts"), ("gradle.properties", "gradle.properties"),
    ("a buildSrc script", "buildSrc/src/main/kotlin/a.gradle.kts"), ("a buildSrc source", "buildSrc/src/main/kotlin/io/A.kt"), ("a config script", "config/checkstyle.gradle.kts"),
    ("mise.toml", "mise.toml"), ("a mise overlay", "mise.jdk25.toml"), (".tool-versions", ".tool-versions"), ("a mise lock file", "mise.lock"), ("a mise overlay lock file", "mise.jdk25.lock"), ("a mise directory config", "mise/config.toml"), ("a .config mise config", ".config/mise/config.toml"), ("a .config mise conf.d file", ".config/mise/conf.d/a.toml"), ("a .config mise lock", ".config/mise.jdk25.lock"), ("a root versions.properties", "versions.properties"), ("a module versions.properties", "graphql-tools/versions.properties"),
    ("the seed init script", ".github/gradle/resolve-all-dependencies.init.gradle.kts"), ("the workflow", ".github/workflows/gradle.yml"), ("the setup action", ".github/actions/setup-build/action.yml"),
    ("a sample pom", "test-suite-build/samples/maven/pom.xml"), ("a sample build file", "test-suite-build/samples/gradle/build.gradle.kts"), ("a sample settings file", "test-suite-build/samples/gradle/settings.gradle.kts"),
    ("a groovy sample build file", "test-suite-build/samples/g/build.gradle"), ("a sample gradle.properties", "test-suite-build/samples/g/gradle.properties"), ("a sample property file", "test-suite-build/samples/g/type-mappings.properties"),
    ("a sample catalog", "test-suite-build/samples/g/libs.versions.toml"), ("the corpus batch compiler", "graphql-tools-processor/src/test/groovy/io/micronaut/graphql/tools/corpus/KotlinBatchCompiler.groovy"),
    ("the corpus dependency list", "graphql-tools-processor/src/test/resources/kotlin-corpus-dependencies.txt"), ("the classifier", ".github/scripts/classify-changes.py"), ("the tested tree script", ".github/scripts/tested-tree.sh"),
]:
    expect_cache(f"{name} is a cache input", [path], True)
    expect_cache(f"{name} among documents is a cache input", ["README.md", "docs/a.md", path], True)
for name, path in [
    ("a root document", "README.md"), ("a module readme", "graphql-tools-client/README.md"), ("a design note", "docs/design/a.md"), ("the guide", "src/main/docs/guide/a.adoc"),
    ("a main source", "graphql-tools-client/src/main/java/A.java"), ("a test source", "graphql-tools/src/test/java/ATest.java"), ("a sample source", "test-suite-build/samples/g/src/main/java/A.java"),
    ("a sample document", "test-suite-build/samples/g/README.md"), ("an issue template", ".github/ISSUE_TEMPLATE/a.yaml"), ("the test of a gate script", ".github/scripts/test-tested-tree.sh"),
    ("a proto file", "graphql-tools/src/main/proto/a.proto"),
]:
    expect_cache(f"{name} is no cache input", [path], False)
expect_cache("an empty list is a doubt", [], True)
expect_cache("blank lines are an empty list", ["", "  "], True)
expect_cache("documents and sources are no cache input", ["README.md", "docs/a.md", "graphql-tools/src/main/java/A.java"], False)
for stdin, want in [("README.md\ngraphql-tools/src/main/java/A.java\n", "false"), ("README.md\ngradle/libs.versions.toml\n", "true"), ("", "true"), ("\n", "true")]:
    out = subprocess.run([sys.executable, str(scripts / "classify-changes.py"), "--cache-inputs"], input=stdin, capture_output=True, text=True)
    if (out.returncode, out.stdout.strip()) != (0, want):
        failures.append(f"command line --cache-inputs for {stdin!r}: {out.returncode} {out.stdout!r} {out.stderr!r}, expected {want}")
if subprocess.run([sys.executable, str(scripts / "classify-changes.py"), "--cache-inputs", "library"], input="", capture_output=True, text=True).returncode == 0:
    failures.append("--cache-inputs with a class must fail")


# Every `hashFiles(...)` of a cache key of the workflow and of the setup action must be covered: a pattern that is a cache input only in a file that nobody classifies would let a push skip
# the job that saves the key. A hashFiles in an `if:` is a test of build output, not a key, and is skipped. Each glob is expanded to concrete paths (`**/` matches no directory and two;
# `*` is a name), and each path must be a cache input. A negated pattern (`!...`) only removes files from the hash: ignored, which is the stricter reading.
def expand(glob):
    paths = {""}
    for part in re.split(r"(\*\*/|\*\*|\*)", glob):
        if part == "**/":
            options = ["", "a/", "a/b/"]
        elif part == "**":
            options = ["x", "a/x"]
        elif part == "*":
            options = ["x"]
        else:
            options = [part]
        paths = {p + o for p in paths for o in options}
    return sorted(paths)


KEY_FILES = [root / ".github/workflows/gradle.yml", root / ".github/actions/setup-build/action.yml"]
hashed = []
for f in KEY_FILES:
    for number, line in enumerate(f.read_text().splitlines(), 1):
        if line.lstrip().startswith(("#", "if:", "- if:")):
            continue
        for call in re.finditer(r"hashFiles\(([^)]*)\)", line):
            for pattern in re.findall(r"'([^']*)'", call.group(1)):
                hashed.append((f"{f.relative_to(root)}:{number}", pattern))
if len({where for where, _ in hashed}) < 4:
    failures.append(f"the cache key test found hashFiles in only {len({where for where, _ in hashed})} places of {[str(f.relative_to(root)) for f in KEY_FILES]}, expected at least 4 (checkPom, two Maven sample keys, the seed): did the syntax change?")
for where, pattern in hashed:
    if pattern.startswith("!"):
        continue
    for path in expand(pattern):
        if not classify.touches_cache_input([path])[0]:
            failures.append(f"{where}: hashFiles('{pattern}') matches {path}, which classify-changes.py --cache-inputs does not call a cache input: a push that changes it would skip the job that saves the key")
for f in KEY_FILES:  # the mise cache of the setup action hashes the mise files, which no hashFiles names
    if "cache_key_prefix" in f.read_text():
        for path in ("mise.toml", "mise.jdk25.toml", ".tool-versions"):
            expect_cache(f"{f.name} caches mise: {path}", [path], True)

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
