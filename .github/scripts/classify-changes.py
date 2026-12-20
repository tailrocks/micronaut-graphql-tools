#!/usr/bin/env python3
"""Decides from the changed paths of a pull request whether a heavy job of gradle.yml has any work to do.

Usage: git diff --name-only --no-renames HEAD^1 HEAD | python3 .github/scripts/classify-changes.py <class> [--push]
Prints `true` (run the job's work) or `false` (skip it) on stdout and the reason on stderr. The classes:
  native       the native image jobs (`native`, `native-groovy-smoke`): the images are built from the main and test sources of the suites
  library      `build`, `allocation`, `graphql-java-compat`, `kotlin-corpus`, `post-compile-corpus`
  librarydocs  `check-library`: the library class, but readmes, root documents and the guide also run it, because the docs specs of the
               modules (ModuleReadmesSpec, PackageDocumentationSpec, DocsPageSpec, CodegenGuideSpec and others) read them
  buildtools   `build-tools`: the samples and the plugin scenarios, against the library published to build/repo
  docs         `docs`: the guide build and its snippet check

`false` only when EVERY changed path is on the allowlist of the class: a path that no build, test or image of the class reads. Anything
else, a path that matches RUN_ALWAYS (build files, the workflows, the setup action, the classifier and the download wrapper), and an empty list
(a diff that could not be read) print `true`, so a doubt always runs the job.
`--push` is the stricter rule of a push to a line branch (gradle.yml passes it only when `.github/scripts/push-gate.sh` says so: the push is one commit on top of its
parent AND the parent's own push run of gradle.yml concluded `success`): a path is skipped only when the allowlist of the class skips it AND it is on PUSH_ALLOWED (design notes, root documents, module
readmes and the files of `.github/` that are no workflow, action or init script; nothing under `src/`, `src/README.md` included). A source or test file under any
`src/`, a build file, a property file and a workflow always run on a push, even where a pull request skips them. RUN_ALWAYS keeps its precedence. Without `--push` the result is the pull request one.
The class `compiletime` (`compile-time-budget`) has no allowlist of its own: its pull request gate is a grep in gradle.yml, so it exists only with `--push` (`affected()` raises ValueError for it without push).
`classify-changes.py --cache-inputs < changed-paths` is no class: it prints `true` when any changed path is an input of a cache key of gradle.yml or of the setup action (the
version catalog, a build or settings file, a property file, a sample `pom.xml` or Gradle file, the mise files, the workflows and the setup action: everything RUN_ALWAYS matches plus CACHE_INPUTS) or the
list is empty, and `false` only when none is. `tested-tree.sh` asks it: a push that changes a cache input must run its jobs, because the caches are written from a push to 2.0.x or 1.0.x only and a skipped job would
never save the new key.
`test-classify-changes.py` covers the rules and checks the allowlists against the build files and the workflow, and that every `hashFiles(...)` pattern of a cache key is a cache input.
"""
import re
import sys

# A build or settings file of the root or of a project, a Gradle property file, the version catalog, buildSrc and the mise tool files configure
# every task: never skipped. The workflows, the setup action and the init scripts configure every job. The classifier, the push gate script, the tested-tree script, the download wrapper and the
# list of the executed tests run in the jobs themselves. The codegen test resources are compiled into test-suite-java (golden snapshots) and read by the codegen tests.
RUN_ALWAYS = re.compile(
    r"^([^/]+/)?(build|settings)\.gradle\.kts$|^([^/]+/)?gradle\.properties$|^gradle/|^buildSrc/|^mise[^/]*\.toml$"
    r"|^\.github/(workflows|actions|gradle)/"
    r"|^\.github/scripts/(classify-changes\.py|push-gate\.sh|tested-tree\.sh|retry-on-download-failure\.sh|list-executed-tests\.py)$"
    r"|^graphql-tools-codegen/src/test/resources/"
)

# Inputs of a cache key that RUN_ALWAYS does not already match. The caches (the seeded dependency cache, the POMs of checkPom, the Maven repository of the samples, the mise tools and the
# Gradle home of setup-gradle) are written from a push to 2.0.x or 1.0.x only, never from a pull request, so a change to one of these inputs needs a real push run to save its new key.
# The first group is every `hashFiles(...)` of gradle.yml and .github/actions/setup-build/action.yml (test-classify-changes.py fails when a pattern there is not covered), widened to
# every file of the kind; the second is what the cache actions hash on their own (jdx/mise-action: the mise config files; gradle/actions/setup-gradle: the Gradle build files, the wrapper
# and the version catalogs), covered by kind too. A path that is only maybe an input counts as one: a doubt runs the job.
CACHE_INPUTS = re.compile(
    r"(^|/)[^/]*\.gradle[^/]*$"                                          # build, settings and init scripts, any depth: build.gradle.kts, */build.gradle.kts, config/*.gradle.kts, the samples
    r"|(^|/)gradle(-wrapper|-daemon-jvm)?\.properties$"                    # gradle.properties of the root and of the samples, gradle-wrapper.properties
    r"|(^|/)[^/]*\.versions\.toml$"                                      # the version catalog, and the catalog of a sample
    r"|^buildSrc/"                                                        # buildSrc/**/*.kts and the sources that setup-gradle hashes
    r"|(^|/)pom\.xml$"                                                    # **/pom.xml: the Maven samples (maven-sample-repository key)
    r"|^test-suite-build/samples/.*\.properties$"                         # the property files of the samples
    r"|^graphql-tools-processor/src/test/groovy/io/micronaut/graphql/tools/corpus/Kotlin(BatchCompiler|ClientBatch)\.groovy$"   # the Kotlin corpus plugin set (seed key)
    r"|^graphql-tools-processor/src/test/resources/kotlin-corpus-dependencies\.txt$"
    r"|(^|/)\.?mise[^/]*\.(toml|lock)$|(^|/)\.tool-versions$|^(\.config/)?\.?mise/|^\.config/mise[^/]*\.lock$"   # the mise tools: config, overlay and lock files, mise/ and .config/mise/ (mise-action's config hash)
    r"|(^|/)versions\.properties$"                                       # setup-gradle hashes **/versions.properties by default
)

# Paths that no job of a class reads, grouped by the kind of document or script they are.
MARKDOWN = [r"^[^/]+\.md$", r"^[^/]+/README\.md$"]
# CONTRIBUTING.md is an input of the root `check`, which only `build` runs: `checkNativeCoverage` (build.gradle.kts) reads its native
# coverage table. So the library class runs for it.
MARKDOWN_LIBRARY = [r"^(?!CONTRIBUTING\.md$)[^/]+\.md$", r"^[^/]+/README\.md$"]                         # root documents and module readmes
GUIDE = [r"^src/main/docs/"]                                               # the guide: read by the docs build and the docs specs, not by an image
DESIGN_NOTES = [r"^docs/"]
CI_ONLY = [                                                               # templates, and every script except the five of RUN_ALWAYS
    r"^\.github/(ISSUE_TEMPLATE/|instructions/|PULL_REQUEST_TEMPLATE\.md$|renovate\.json$|release\.yml$)",
    r"^\.github/scripts/",
]
LIBRARY_TESTS = [r"^graphql-tools[^/]*/src/test/"]                         # unit tests of a library module: their own test tasks only
BUILD_TOOLS_UNRELATED = [r"^graphql-tools(?!-gradle-plugin/)[^/]*/src/test/"]  # the plugin's own functionalTest runs in build-tools; its unit tests do not

NATIVE_ALLOWED = [
    r"^src/main/docs/",
    r"^docs/",
    r"^[^/]+\.md$",
    r"^[^/]+/README\.md$",
    r"^graphql-tools[^/]*/src/test/",                         # the tests of a library module: its own test task only (codegen resources are in RUN_ALWAYS)
    r"^graphql-tools[^/]*/src/functionalTest/",               # the Gradle plugin scenarios
    r"^test-suite-build/",                                    # the samples and the build tools tests: no native image is built from them
    r"^\.github/(ISSUE_TEMPLATE/|instructions/|PULL_REQUEST_TEMPLATE\.md$|renovate\.json$|release\.yml$)",
    r"^\.github/scripts/(check-[a-z-]+\.py|test-[a-z-]+\.(py|sh)|mirror-real-run\.sh)$",
]

# The only paths that a push may skip, and only when the class skips them too: no source, test, build file, property or workflow.
PUSH_ALLOWED = [re.compile(p) for p in (
    r"^docs/",
    r"^[^/]+\.md$",
    r"^(?!src/)[^/]+/README\.md$",                                       # a module readme; src/README.md is under src/, which a push never skips
    r"^\.github/(?!(workflows|actions|gradle)/)",
)]

SKIP = {
    "native": [re.compile(p) for p in NATIVE_ALLOWED],
    "library": [re.compile(p) for p in MARKDOWN_LIBRARY + GUIDE + DESIGN_NOTES + CI_ONLY],
    "librarydocs": [re.compile(p) for p in DESIGN_NOTES + CI_ONLY],
    "docs": [re.compile(p) for p in MARKDOWN + DESIGN_NOTES + CI_ONLY + LIBRARY_TESTS],
    "buildtools": [re.compile(p) for p in MARKDOWN + GUIDE + DESIGN_NOTES + CI_ONLY + BUILD_TOOLS_UNRELATED],
    "compiletime": [re.compile(r"")],                                       # no allowlist: a push skips only what PUSH_ALLOWED names (see the heading)
}


def affected(cls, paths, push=False):
    """(True, the first path that can matter) or (False, why not). With push, a path is skipped only when PUSH_ALLOWED names it too."""
    if cls == "compiletime" and not push:
        raise ValueError("the compiletime class has no pull request rule (its gate is a grep in gradle.yml): it exists only with push=True")
    paths = [p.strip() for p in paths if p.strip()]
    if not paths:
        return True, "no changed path was listed"
    for path in paths:
        if RUN_ALWAYS.search(path) or not any(rx.search(path) for rx in SKIP[cls]):
            return True, path
        if push and not any(rx.search(path) for rx in PUSH_ALLOWED):
            return True, f"{path} (a push skips only documents and CI files)"
    return False, f"{len(paths)} changed paths, none an input of the {cls} jobs"


def touches_cache_input(paths):
    """(True, the first path that is a cache input, or why) or (False, why not). An empty list is a doubt: True."""
    paths = [p.strip() for p in paths if p.strip()]
    if not paths:
        return True, "no changed path was listed"
    for path in paths:
        if RUN_ALWAYS.search(path) or CACHE_INPUTS.search(path):
            return True, path
    return False, f"{len(paths)} changed paths, none an input of a cache key"


def native_affected(paths):
    return affected("native", paths)


if __name__ == "__main__":
    if sys.argv[1:] == ["--cache-inputs"]:
        touches, why = touches_cache_input(sys.stdin.read().splitlines())
        print(f"cache inputs: {'changed' if touches else 'untouched'} ({why})", file=sys.stderr)
        print("true" if touches else "false")
        sys.exit(0)
    args = [a for a in sys.argv[1:] if a != "--push"]
    push = len(args) != len(sys.argv) - 1
    if len(args) != 1 or args[0] not in SKIP or (args[0] == "compiletime" and not push):
        sys.exit(f"usage: classify-changes.py {{{'|'.join(SKIP)}}} [--push] < changed-paths (compiletime only with --push), or classify-changes.py --cache-inputs < changed-paths")
    cls = args[0]
    is_affected, why = affected(cls, sys.stdin.read().splitlines(), push)
    print(f"{cls} jobs{' (push)' if push else ''}: {'run' if is_affected else 'skipped'} ({why})", file=sys.stderr)
    print("true" if is_affected else "false")
