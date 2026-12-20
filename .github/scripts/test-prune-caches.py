#!/usr/bin/env python3
"""Tests prune-caches.py: what it deletes, and above all what it keeps."""
import importlib.util
import sys
from pathlib import Path

spec = importlib.util.spec_from_file_location("prune_caches", Path(__file__).resolve().parent / "prune-caches.py")
prune_caches = importlib.util.module_from_spec(spec)
spec.loader.exec_module(prune_caches)
failures = []


def entry(n, key, created):
    return {"id": n, "key": key, "createdAt": f"2026-12-{created:02d}T00:00:00Z"}


def ids(entries, seed):
    return sorted(e["id"] for e in prune_caches.prune(entries, seed))


def expect(label, got, want):
    if got != want:
        failures.append(f"{label}: got {got}, want {want}")


SHA = lambda c: c * 40
seeds = [entry(1, "gradle-dependency-seed-v1-Linux-aaa", 1), entry(2, "gradle-dependency-seed-v1-Linux-bbb", 2), entry(3, "gradle-dependency-seed-v1-Linux-ccc", 3)]
expect("a seed that is not the current one goes", ids(seeds, "gradle-dependency-seed-v1-Linux-ccc"), [1, 2])
expect("the current seed may be an older one: it is kept, the newer ones go", ids(seeds, "gradle-dependency-seed-v1-Linux-aaa"), [2, 3])
expect("without the current seed in the list nothing goes (its save failed)", ids(seeds, "gradle-dependency-seed-v1-Linux-zzz"), [])
homes = [entry(10 + d, f"gradle-home-v2|Linux|build[h1]-{SHA(c)}", d) for d, c in zip(range(1, 6), "abcde")]
expect("the newest three manifests of a job stay", ids(homes, "x"), [11, 12])
other = [entry(30, f"gradle-home-v2|Linux|check-library[h2]-{SHA('a')}", 1), entry(31, f"gradle-home-v2|Linux|build[h3]-{SHA('a')}", 1)]
expect("every job and matrix hash is a family of its own", ids(homes + other, "x"), [11, 12])
expect("the family ignores the order of the list", ids(list(reversed(homes)), "x"), [11, 12])
unrelated = [entry(40, "gradle-transforms-v2-abc", 1), entry(41, "gradle-dependencies-v2-abc", 1), entry(42, "mise-default-java-linux-x64", 1),
             entry(43, "maven-sample-repository-v1-Linux-abc", 1), entry(44, "gradle-wrapper-zips-v2", 1), entry(45, "checkpom-poms-v1-Linux-abc", 1)]
expect("nothing else is touched", ids(unrelated, "x"), [])
expect("an empty list is fine", ids([], "x"), [])

if failures:
    print("test-prune-caches.py FAILED:\n  " + "\n  ".join(failures))
    sys.exit(1)
print("test-prune-caches.py: all checks passed")
