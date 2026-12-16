#!/usr/bin/env python3
"""Decides from the changed paths of a pull request whether a heavy job of gradle.yml has any work to do.

Usage: git diff --name-only --no-renames HEAD^1 HEAD | python3 .github/scripts/classify-changes.py <class>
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
`test-classify-changes.py` covers the rules and checks the allowlists against the build files and the workflow.
"""
import re
import sys

# A build or settings file of the root or of a project, a Gradle property file, the version catalog, buildSrc and the mise tool files configure
# every task: never skipped. The workflows, the setup action and the init scripts configure every job. The classifier and the download wrapper
# run in the jobs themselves. The codegen test resources are compiled into test-suite-java (golden snapshots) and read by the codegen tests.
RUN_ALWAYS = re.compile(
    r"^([^/]+/)?(build|settings)\.gradle\.kts$|^([^/]+/)?gradle\.properties$|^gradle/|^buildSrc/|^mise[^/]*\.toml$"
    r"|^\.github/(workflows|actions|gradle)/"
    r"|^\.github/scripts/(classify-changes\.py|retry-on-download-failure\.sh)$"
    r"|^graphql-tools-codegen/src/test/resources/"
)

# Paths that no job of a class reads, grouped by the kind of document or script they are.
MARKDOWN = [r"^[^/]+\.md$", r"^[^/]+/README\.md$"]
# CONTRIBUTING.md is an input of the root `check`, which only `build` runs: `checkNativeCoverage` (build.gradle.kts) reads its native
# coverage table. So the library class runs for it.
MARKDOWN_LIBRARY = [r"^(?!CONTRIBUTING\.md$)[^/]+\.md$", r"^[^/]+/README\.md$"]                         # root documents and module readmes
GUIDE = [r"^src/main/docs/"]                                               # the guide: read by the docs build and the docs specs, not by an image
DESIGN_NOTES = [r"^docs/"]
CI_ONLY = [                                                               # templates, and every script except the two of RUN_ALWAYS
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

SKIP = {
    "native": [re.compile(p) for p in NATIVE_ALLOWED],
    "library": [re.compile(p) for p in MARKDOWN_LIBRARY + GUIDE + DESIGN_NOTES + CI_ONLY],
    "librarydocs": [re.compile(p) for p in DESIGN_NOTES + CI_ONLY],
    "docs": [re.compile(p) for p in MARKDOWN + DESIGN_NOTES + CI_ONLY + LIBRARY_TESTS],
    "buildtools": [re.compile(p) for p in MARKDOWN + GUIDE + DESIGN_NOTES + CI_ONLY + BUILD_TOOLS_UNRELATED],
}


def affected(cls, paths):
    """(True, the first path that can matter) or (False, why not)."""
    paths = [p.strip() for p in paths if p.strip()]
    if not paths:
        return True, "no changed path was listed"
    for path in paths:
        if RUN_ALWAYS.search(path) or not any(rx.search(path) for rx in SKIP[cls]):
            return True, path
    return False, f"{len(paths)} changed paths, none an input of the {cls} jobs"


def native_affected(paths):
    return affected("native", paths)


if __name__ == "__main__":
    if len(sys.argv) != 2 or sys.argv[1] not in SKIP:
        sys.exit(f"usage: classify-changes.py {{{'|'.join(SKIP)}}} < changed-paths")
    cls = sys.argv[1]
    is_affected, why = affected(cls, sys.stdin.read().splitlines())
    print(f"{cls} jobs: {'run' if is_affected else 'skipped'} ({why})", file=sys.stderr)
    print("true" if is_affected else "false")
