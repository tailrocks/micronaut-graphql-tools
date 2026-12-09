#!/usr/bin/env python3
"""Decides from the changed paths of a pull request whether the native image jobs of gradle.yml have anything to check.

Usage: git diff --name-only --no-renames HEAD^1 HEAD | python3 .github/scripts/classify-changes.py native
Prints `true` (build the native images) or `false` (skip them) on stdout and the reason on stderr.

`false` only when EVERY changed path is on the allowlist below: a path that no native image is built from and no native task reads. Anything else,
an unknown path, a build file anywhere, and an empty list (a diff that could not be read) print `true`, so a doubt always runs the images.
The native images are built from the main sources of the library modules and from the main, test and serde sources and resources of the
test-suite-* modules (and the codegen test resources that test-suite-java compiles); nothing on the allowlist is an input of those.
`test-classify-changes.py` covers the rule, and checks the allowlist against the build files that name these paths.
"""
import re
import sys

# A build or settings file of the root or of a project, a Gradle property file, the version catalog, buildSrc and the mise tool files configure
# every task, native ones included: never skipped. (Deeper files, such as the sample projects of test-suite-build, are builds of their own.)
ALWAYS_NATIVE = re.compile(r"^([^/]+/)?(build|settings)\.gradle\.kts$|^([^/]+/)?gradle\.properties$|^gradle/|^buildSrc/|^mise[^/]*\.toml$")

# graphql-tools-codegen/src/test/resources is compiled into test-suite-java (golden snapshots): a native input although it sits in a test directory.
CODEGEN_RESOURCES = re.compile(r"^graphql-tools-codegen/src/test/resources/")

# Not an input of any native image or native task.
ALLOWED = [re.compile(p) for p in (
    r"^src/main/docs/",                                       # the guide: read by the docs specs of the library modules, not by an image
    r"^docs/",
    r"^[^/]+\.md$",                                           # README, CONTRIBUTING, MAINTAINING, AGENTS, ...
    r"^[^/]+/README\.md$",                                    # module readmes
    r"^graphql-tools[^/]*/src/test/",                         # the tests of a library module: its own test task only (codegen resources are excluded above)
    r"^graphql-tools[^/]*/src/functionalTest/",               # the Gradle plugin scenarios
    r"^test-suite-build/",                                    # the samples and the build tools tests: no native image is built from them
    r"^\.github/(ISSUE_TEMPLATE/|instructions/|PULL_REQUEST_TEMPLATE\.md$|renovate\.json$|release\.yml$)",
    r"^\.github/scripts/(check-[a-z-]+\.py|test-[a-z-]+\.(py|sh)|mirror-real-run\.sh)$",
)]


def native_affected(paths):
    """(True, the first path that can matter) or (False, why not)."""
    paths = [p.strip() for p in paths if p.strip()]
    if not paths:
        return True, "no changed path was listed"
    for path in paths:
        if ALWAYS_NATIVE.search(path) or CODEGEN_RESOURCES.search(path) or not any(rx.search(path) for rx in ALLOWED):
            return True, path
    return False, f"{len(paths)} changed paths, none an input of a native image"


if __name__ == "__main__":
    if sys.argv[1:] != ["native"]:
        sys.exit("usage: classify-changes.py native < changed-paths")
    affected, why = native_affected(sys.stdin.read().splitlines())
    print(f"native images: {'run' if affected else 'skipped'} ({why})", file=sys.stderr)
    print("true" if affected else "false")
