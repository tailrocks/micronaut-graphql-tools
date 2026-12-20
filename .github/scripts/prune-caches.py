#!/usr/bin/env python3
"""Names the cache entries of one branch that a newer entry supersedes, so that the repository cache stays far below its 10 GB limit.

  prune-caches.py CACHES_JSON CURRENT_SEED_KEY

CACHES_JSON is the output of `gh cache list --ref <ref> --json id,key,createdAt --limit 1000` (the entries of ONE ref). One line,
`<id><TAB><key>`, is printed for every entry to delete; the caller deletes them (`gh cache delete`). Two families are pruned, and nothing else:

- the dependency seed (`gradle-dependency-seed-v1-...`, about 570 MB each): every entry but CURRENT_SEED_KEY. The key is a hash of the files that
  declare dependencies, so every change of one of them makes a new entry and the old one is read by nobody. Nothing is printed when
  CURRENT_SEED_KEY is not in the list (its save failed): a branch must never be left without a seed.
- the manifests of the Gradle home (`gradle-home-v2|...|<job>[<hash>]-<commit sha>`, 15 to 30 MB each, one per job and commit): all but the
  newest KEEP_HOMES of each job (the key without the commit sha).
"""
import json
import re
import sys

SEED_PREFIX = "gradle-dependency-seed-v1-"
HOME_PREFIX = "gradle-home-v2|"
KEEP_HOMES = 3


def prune(entries, current_seed_key):
    doomed = []
    if any(e["key"] == current_seed_key for e in entries):
        doomed += [e for e in entries if e["key"].startswith(SEED_PREFIX) and e["key"] != current_seed_key]
    homes = {}
    for e in entries:
        if e["key"].startswith(HOME_PREFIX):
            homes.setdefault(re.sub(r"-[0-9a-f]{40}$", "", e["key"]), []).append(e)
    for family in homes.values():
        family.sort(key=lambda e: e["createdAt"], reverse=True)
        doomed += family[KEEP_HOMES:]
    return doomed


def main(argv):
    if len(argv) != 3:
        print(__doc__, file=sys.stderr)
        return 2
    with open(argv[1], encoding="utf-8") as f:
        entries = json.load(f)
    for e in prune(entries, argv[2]):
        print(f"{e['id']}\t{e['key']}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
