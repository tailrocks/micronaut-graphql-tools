#!/usr/bin/env python3
"""Keeps the 2.0.x check equal to the pull request check (see MAINTAINING.md, "One gate").

Reads .github/workflows/*.yml as text (no YAML library: the files keep the layout this script relies on) and fails when:
  1. a job of gradle.yml other than `required` is missing from the `needs:` of `required`, or `needs:` names a job that does not exist;
  2. a job of gradle.yml has an `if:` (only `required` has one, exactly `${{ always() && (github.event_name != 'push' || !cancelled()) }}`, and a job that needs `dependency-cache` has exactly
     `${{ !cancelled() }}`, so a failed seed does not skip it): a conditional job can be skipped on a pull request and run on 2.0.x;
  3. gradle.yml does not run on pull_request, push and merge_group, the pull_request branches differ from the push branches, or either event has a paths, paths-ignore or branches-ignore filter;
  4. another workflow runs on a push to a branch (tags are fine): a check that only 2.0.x pushes run is red on 2.0.x and invisible on the pull request;
  5. a step of a job other than `consumer-name-guard` and `required` lacks the skip condition for a title or body edit (`SKIP_ON_EDIT`, alone or
     before `&& ...`): without it a new step would run the full matrix on every edit of a pull request title or body;
  6. the `required` job has no step that runs `.github/scripts/mirror-real-run.sh`: without it an edit run skips every other step and reports green unchecked;
  7. gradle.yml has no `workflow_dispatch` trigger: a commit that keeps being superseded on 2.0.x could not get its one green full run on demand;
  8. the `concurrency:` group names the commit (`github.sha`: every superseded 2.0.x run would stay in the runner queue), `cancel-in-progress` covers `push` (the next merge would
     cancel the running push run, so no commit gets a verdict), or it does not cover `pull_request` (a superseded pull request run would keep its runner slots).
  9. a heavy job (a job that the path classes of `classify-changes.py` skip on a pull request) does not compute its class in its first step after
     the checkout (`id: gate`, `classify-changes.py <class>`), or a later step of it lacks `if: <SKIP_ON_EDIT> && steps.gate.outputs.<class> == 'true'`
     (alone or before `&& ...`): the step would run on a pull request that changes nothing it reads.
 10. the default leg of `build` leaves the Test tasks of the library modules to `check-library` (`LIBRARY_TESTS_OF_CHECK_LIBRARY`, a list of `-x` options in the env of its
     `Build with Gradle` step, applied on the default leg only), and that list is not exactly `:<module>:test` for every module of the `check` command of `check-library`
     plus the `testOnCoreFloor` task of the client; or `check-library` stops running those tests (an `-x` of a test task in its command, or a leg other than the default):
     a test would then run in no job, or a module added to one list would be tested in none.
 11. the matrix of the `native` job (one `include:` entry per runner: `graalvm`, `graphql-java`, `shard`, `tasks`) names two entries with the same
     `graphql-java` and `shard` (two jobs of one name, and one artifact name), builds a task on two shards of one leg (a native image built twice), or
     builds a task on the ceiling that no default shard builds; the default shards together do not build exactly `NATIVE_DEFAULT_TASKS` (a task
     dropped in a split is a native image no job builds); or the job does not pass `matrix.tasks` to Gradle and `matrix.shard` to its name and
     its failure artifact.
 12. `allocationTest` is left to the `allocation` job: the `./gradlew build` command of `build` excludes it on every leg (`-x :test-suite-benchmarks:allocationTest` before the
     graphql-java condition), and the `allocation` job exists, runs the same matrix legs as `build`, and runs that task alone (not `build`, not excluded, with the leg of its matrix):
     a leg would otherwise run the allocation gate twice, or never; neither matrix may be empty, and the command may not update the baselines (`-Pallocation.update`).
 13. a checkout of gradle.yml does not set `persist-credentials: false`: every job runs pull-request code, which would find the git token in `.git/config`.
 14. a gate step (`id: gate`: every heavy job and `compile-time-budget`) does not wire a push the one safe way. It must read `github.event.before` and `github.token`
     only through `env: BEFORE:` and `env: GH_TOKEN:` (never inline in a script, where a crafted value would be code), carry exactly these lines in a row
         flags=()
         if [ "$EVENT" = push ] && [ "$(.github/scripts/push-gate.sh)" = --push ]; then
           flags=(--push)
         fi
         if [ "$EVENT" = pull_request ] || [ "${#flags[@]}" -gt 0 ]; then
     with no other assignment to `flags`, pass `"${flags[@]}"` to its `classify-changes.py <class>` and have a checkout of `fetch-depth: 2` (the parent must be there);
     a job with an `id: gate` step that is in neither HEAVY_CLASSES nor GATE_CLASSES fails (a new gated job is not left unchecked);
     the script `push-gate.sh` must exist and be executable, and the workflow must grant `actions: read` (the script reads the run of the parent). A presence check
     is not enough: an unconditional `flags=(--push)`, `-ge 0`, a dropped `[ "$EVENT" = push ]` or a dropped call of the script each skip work that a push must run.
 15. a gate step or the last step of a gated job does not wire the tested-tree skip (a push skips a job that already passed on the same git tree, MAINTAINING.md "A push uses the same gates"):
     the gate must read `github.job` and `toJSON(matrix)` through `env: JOB:` and `env: MATRIX:`, compute the marker with exactly these lines in a row
         set -o pipefail
         tree=$(git rev-parse 'HEAD^{tree}')
         marker="tested-${tree}-${JOB}-$(printf '%s' "$MATRIX" | sha256sum | cut -c1-12)"
         printf '%s\n' "$tree" > "$RUNNER_TEMP/tested-tree"
     call `.github/scripts/tested-tree.sh "$marker"` once, only as the condition of `if [ "$EVENT" = push ] && [ "$<class>" = true ] && [ "$(...)" = tested ]; then <class>=false; fi`, after the
     classification and before the class is written to `$GITHUB_OUTPUT`, and write `marker` to the output. The job must end with the one step that records the marker: the pinned
     `actions/upload-artifact`, named `${{ steps.gate.outputs.marker }}`, with `retention-days: 7`, `overwrite: true` (a rerun replaces the record of its first attempt), `if-no-files-found: error`
     (an empty record would be a lie), `continue-on-error: true` (a failed upload must not turn a green job red) and the gated `if:` plus `&& success()`, so only a job that ran its work and passed leaves a record.
     No `run:` of any job of gradle.yml may use `toJSON(matrix)` or `github.token` inline (a value in a script is code). `tested-tree.sh` must exist and be executable.

An optional argument names another workflows directory (the tests use it with fixtures).
"""
import os
import re
import sys
from pathlib import Path

workflows = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parent.parent / "workflows"
SKIP_ON_EDIT = "(github.event.action != 'edited' || github.event.changes.base != null)"
EDIT_EXEMPT = ("consumer-name-guard", "required")
REQUIRED_IF = "if: ${{ always() && (github.event_name != 'push' || !cancelled()) }}"
SEED_NEED = "needs: [dependency-cache]"
SEED_IF = "if: ${{ !cancelled() }}"
problems = []


def on_block(lines):
    lines = [re.sub(r"^(\s*)[\"'](\w+)[\"']:", r"\1\2:", l) for l in lines]
    lines = [re.sub(r"^[\"']on[\"']:", "on:", l) for l in lines]
    start = next((i for i, l in enumerate(lines) if re.match(r"^on:\s*$", l)), None)
    if start is None:
        return []
    block = []
    for l in lines[start + 1:]:
        if l.strip() and not l.startswith(" "):
            break
        block.append(l)
    return block


def branches(block, event):
    """The branch patterns under `event:` of the `on:` block, or None when the event has no branches key."""
    for i, l in enumerate(block):
        if re.match(rf"^  {event}:\s*$", l):
            found, in_branches = None, False
            for m in block[i + 1:]:
                if re.match(r"^  \S", m):
                    break
                if re.match(r"^    branches:\s*$", m):
                    found, in_branches = [], True
                elif inline := re.match(r"^    branches:\s*\[(.*)\]\s*$", m):
                    found, in_branches = [x.strip().strip("'\"") for x in inline.group(1).split(",") if x.strip()], False
                elif in_branches and (item := re.match(r"^      - (.+?)\s*$", m)):
                    found.append(item.group(1).strip("'\""))
                elif re.match(r"^    \S", m):
                    in_branches = False
            return found
    return None


def runs_on_branch_push(lines):
    """True when the workflow has a push trigger that is not limited to tags, in any spelling:
    `on: push`, `on: [push, ...]`, `push:` with no filter, or `push:` with branches, branches-ignore or paths."""
    lines = [re.sub(r"^[\"']on[\"']:", "on:", l) for l in lines]
    inline = next((m for l in lines if (m := re.match(r"^on:\s*(\S.*?)\s*(#.*)?$", l))), None)
    if inline:
        return re.search(r"\bpush\b", inline.group(1)) is not None
    block = on_block(lines)
    for i, l in enumerate(block):
        if re.match(r"^  push:", l):
            body = []
            for m in block[i + 1:]:
                if re.match(r"^  \S", m):
                    break
                body.append(m)
            has_tags = any(re.match(r"^    tags(-ignore)?:", m) for m in body)
            has_branches = any(re.match(r"^    branches(-ignore)?:", m) for m in body)
            return not has_tags or has_branches
    return False


gradle = (workflows / "gradle.yml").read_text().splitlines()
jobs_at = next(i for i, l in enumerate(gradle) if l == "jobs:")
jobs, current = {}, None
for l in gradle[jobs_at + 1:]:
    if m := re.match(r"^  [\"']?([A-Za-z0-9_-]+)[\"']?:\s*$", l):
        current = m.group(1)
        jobs[current] = []
    elif current:
        jobs[current].append(l)

required = jobs.get("required")
if required is None:
    problems.append("gradle.yml has no `required` job")
else:
    needs_line = next((l for l in required if re.match(r"^    needs:\s*\[", l)), None)
    needs = [n.strip() for n in needs_line.split("[", 1)[1].rsplit("]", 1)[0].split(",") if n.strip()] if needs_line else []
    for job in jobs:
        if job != "required" and job not in needs:
            problems.append(f"job `{job}` is not in the `needs:` of `required`: it runs on every push and pull request but blocks no merge")
    for need in needs:
        if need not in jobs:
            problems.append(f"`needs:` of `required` names `{need}`, which is not a job of gradle.yml")
for name, body in jobs.items():
    conditions = [l.strip() for l in body if re.match(r"^    if:", l)]
    if name == "required":
        if conditions != [REQUIRED_IF]:
            problems.append(f"the `required` job must have exactly `{REQUIRED_IF}`: a skipped gate reads as a pass, and a cancelled push run must skip it so it does not hold the next run (#1584)")
        if not any(re.match(r"^\s+run:\s*\.github/scripts/mirror-real-run\.sh\s*$", l) for l in body):
            problems.append("the `required` job has no step that runs `.github/scripts/mirror-real-run.sh`: an edit run would pass with every other step skipped")
    elif SEED_NEED in [l.strip() for l in body]:
        if conditions != [SEED_IF]:
            problems.append(f"job `{name}` needs `dependency-cache` and must have exactly `{SEED_IF}` (no other `if:`): otherwise a failed seed skips it")
    elif conditions:
        problems.append(f"job `{name}` has an `if:`: a gated job must run on every event, so remove the condition")
    if any(re.match(r"^    continue-on-error:", l) for l in body):
        problems.append(f"job `{name}` has `continue-on-error:`: a failure would still report success to `required`")

def steps_of(body):
    """The steps of a job body (a list of the lines of each step), or None when the job has no `steps:`."""
    at = next((i for i, l in enumerate(body) if re.match(r"^    steps:\s*$", l)), None)
    if at is None:
        return None
    steps = []
    for l in body[at + 1:]:
        if re.match(r"^      - ", l):
            steps.append([l])
        elif steps:
            steps[-1].append(l)
    return steps


def cond_of(step):
    return next((m.group(1) for l in step if (m := re.match(r"^(?:      - |        )if:\s*(.+?)\s*$", l))), None)


def label_of(step, n):
    return next((m.group(1) for l in step if (m := re.match(r"^(?:      - |        )(?:name|uses):\s*(.+?)\s*$", l))), f"#{n}")


for name, body in jobs.items():
    if name in EDIT_EXEMPT:
        continue
    steps = steps_of(body)
    if steps is None:
        continue
    for n, step in enumerate(steps, 1):
        cond = cond_of(step)
        if cond is None or not (cond == SKIP_ON_EDIT or cond.startswith(SKIP_ON_EDIT + " && ")):
            problems.append(f"step `{label_of(step, n)}` of job `{name}` must have `if: {SKIP_ON_EDIT}` (alone or before `&& ...`): otherwise it runs the full matrix on a title or body edit")

def top_level_or(expression):
    """True when `||` appears outside every parenthesis of the expression."""
    depth = 0
    for i, ch in enumerate(expression):
        depth += ch == "("
        depth -= ch == ")"
        if depth == 0 and expression.startswith("||", i):
            return True
    return False


# The heavy jobs: each computes its path class first (after the checkout) and every later step is gated on that class.
HEAVY_CLASSES = {
    "build": "library", "allocation": "library", "check-library": "librarydocs", "graphql-java-compat": "library", "kotlin-corpus": "library",
    "post-compile-corpus": "library", "build-tools": "buildtools", "docs": "docs", "native": "native", "native-groovy-smoke": "native",
}
for name, cls in HEAVY_CLASSES.items():
    body = jobs.get(name)
    steps = steps_of(body) if body is not None else None
    if steps is None:
        problems.append(f"heavy job `{name}` (class `{cls}`) is not a job with steps in gradle.yml")
        continue
    gate = next((n for n, s in enumerate(steps) if any(re.search(rf"classify-changes\.py {cls}\b", l) and not l.lstrip().startswith("#") for l in s)), None)
    if gate is None:
        problems.append(f"job `{name}` has no step that runs `classify-changes.py {cls}`: every step of it would run on every pull request")
        continue
    if not any(re.match(r"^        id: gate\s*$", l) for l in steps[gate]):
        problems.append(f"the step that computes the `{cls}` class of job `{name}` must have `id: gate`")
    for n, step in enumerate(steps[:gate]):
        if not any(re.match(r"^      - uses: actions/checkout@", l) for l in step):
            problems.append(f"step `{label_of(step, n + 1)}` of job `{name}` comes before the step that computes the `{cls}` class: only the checkout may")
    gate_cond = cond_of(steps[gate]) or ""
    if "steps.gate." in gate_cond:
        problems.append(f"the step that computes the `{cls}` class of job `{name}` reads `steps.gate` in its own `if:`: its output is empty before it runs, so it never runs and every later step is skipped on every event")
    want = f"{SKIP_ON_EDIT} && steps.gate.outputs.{cls} == 'true'"
    for n, step in enumerate(steps[gate + 1:], gate + 2):
        cond = cond_of(step)
        if cond is not None and cond.startswith(want + " && ") and top_level_or(cond[len(want) + 4:]):
            problems.append(f"step `{label_of(step, n)}` of job `{name}` has a top-level `||` after the class condition: it escapes the class gate; wrap that part in parentheses")
        elif cond is None or not (cond == want or cond.startswith(want + " && ")):
            problems.append(f"step `{label_of(step, n)}` of job `{name}` must have `if: {want}` (alone or before `&& ...`): without the class it runs on a pull request that changes nothing the job reads")

# The default leg of `build` does not run the Test tasks that `check-library` runs on the same JDK and leg. The classes agree by construction (the class of `check-library`
# contains the class of `build`: test-classify-changes.py), and this rule keeps the two module lists equal.
LIBRARY_TESTS_VAR = "LIBRARY_TESTS_OF_CHECK_LIBRARY"
EXTRA_TEST_TASKS = {":micronaut-graphql-tools-client:testOnCoreFloor"}  # Test tasks other than `test` that the `check` of a library module runs
check_body, build_body = jobs.get("check-library"), jobs.get("build")
if check_body is not None and build_body is not None:
    check_run = next((l for l in check_body if re.match(r"^        run: .*\./gradlew ", l)), "")
    checked = re.findall(r"(:micronaut-graphql-tools(?:-[a-z]+)*):check\b", check_run)
    wanted = {f"{m}:test" for m in checked} | EXTRA_TEST_TASKS
    build_steps = steps_of(build_body) or []
    gradle_step = next((st for st in build_steps if any(re.match(r"^        run: .*\./gradlew build ", l) for l in st)), None)
    if not checked:
        problems.append("job `check-library` has no `:<module>:check` in its Gradle command: the module list of the library tests cannot be checked")
    elif gradle_step is None:
        problems.append("job `build` has no step that runs `./gradlew build`")
    else:
        at = next((i for i, l in enumerate(gradle_step) if re.match(rf"^          {LIBRARY_TESTS_VAR}:\s*>-?\s*$", l)), None)
        excluded = []
        for l in gradle_step[at + 1:] if at is not None else []:
            if not re.match(r"^            \S", l):
                break
            excluded += re.findall(r"-x\s+(\S+)", l)
        if at is None:
            problems.append(f"the `./gradlew build` step of job `build` has no `{LIBRARY_TESTS_VAR}` (a folded `>-` list of `-x` options in its `env:`): the library tests run in `build` and in `check-library`")
        elif set(excluded) != wanted or len(excluded) != len(set(excluded)):
            problems.append(f"`{LIBRARY_TESTS_VAR}` of job `build` does not equal the modules of `check-library`: missing {sorted(wanted - set(excluded))}, unexpected {sorted(set(excluded) - wanted)}"
                            f"{', duplicates' if len(excluded) != len(set(excluded)) else ''}")
        run_line = next(l for l in gradle_step if re.match(r"^        run: ", l))
        before, _, after = run_line.partition("' || '")
        if f"${LIBRARY_TESTS_VAR}" in before or f"${LIBRARY_TESTS_VAR}" not in after:
            problems.append(f"the `./gradlew build` command must pass `${LIBRARY_TESTS_VAR}` on the default leg only (the part after `' || '` of its graphql-java condition): the floor and ceiling legs run the library tests")
    if re.search(r"-x\s+\S*:(test|testOnCoreFloor)\b", check_run):
        problems.append("the Gradle command of `check-library` excludes a test task: `build` leaves those tests to it")
    if not any(re.match(r"^        graphql-java:\s*\[default\]\s*$", l) for l in check_body):
        problems.append("`check-library` must run the default graphql-java leg only (`graphql-java: [default]`): `build` leaves the library tests of its default leg to it")

def native_shards(body):
    """The `include:` entries of the matrix of the native job: a list of dicts of their `key: value` lines."""
    at = next((i for i, l in enumerate(body) if re.match(r"^        include:\s*$", l)), None)
    if at is None:
        return None
    entries = []
    for l in body[at + 1:]:
        if re.match(r"^        \S", l) or re.match(r"^    \S", l):
            break
        if m := re.match(r"^          - (\w[\w-]*):\s*(.*?)\s*$", l):
            entries.append({m.group(1): m.group(2).strip("'\"")})
        elif (m := re.match(r"^            (\w[\w-]*):\s*(.*?)\s*$", l)) and entries:
            entries[-1][m.group(1)] = m.group(2).strip("'\"")
    return entries


# Every native image of the default leg. A new native suite is added here and to a shard of the `native` job.
NATIVE_DEFAULT_TASKS = {
    ":test-suite-java:nativeTest", ":test-suite-java:nativeSerdeTest", ":test-suite-java:nativeSerdeJdkTest",
    ":test-suite-kotlin:nativeTest", ":test-suite-kotlin:nativeSerdeTest", ":test-suite-kotlin:nativeSerdeJdkTest",
    ":test-suite-serde:nativeTest",
    ":test-suite-codegen-java:nativeTest", ":test-suite-codegen-java-bean:nativeTest", ":test-suite-codegen-kotlin:nativeTest",
}

native_body = jobs.get("native", [])
for needle, why in (("NATIVE_TASKS: ${{ matrix.tasks }}", "passes the tasks of its shard to Gradle"),
                    ("${{ matrix.shard }}", "names its shard (job name and failure artifact)")):
    count = sum(needle in l for l in native_body)
    if count < (2 if "shard" in needle else 1):
        problems.append(f"job `native` must contain `{needle}` ({'twice' if 'shard' in needle else 'once'}): the job {why}")
shards = native_shards(native_body)
if shards is None:
    problems.append("the matrix of job `native` has no `include:` list of runners (`graalvm`, `graphql-java`, `shard`, `tasks` per entry)")
else:
    seen, built = set(), {}
    for entry in shards:
        missing = [k for k in ("graalvm", "graphql-java", "shard", "tasks") if not entry.get(k)]
        if missing:
            problems.append(f"an entry of the matrix of job `native` lacks {', '.join('`' + k + '`' for k in missing)}: {entry}")
            continue
        identity = (entry["graalvm"], entry["graphql-java"], entry["shard"])
        if identity in seen:
            problems.append(f"two entries of the matrix of job `native` are GraalVM {identity[0]}, graphql-java {identity[1]}, shard `{identity[2]}`: they would be one job name and one artifact name")
        seen.add(identity)
        for task in entry["tasks"].split():
            if task in built.setdefault(entry["graphql-java"], {}) :
                problems.append(f"native task `{task}` is built twice on the graphql-java {entry['graphql-java']} leg: by shard `{built[entry['graphql-java']][task]}` and `{entry['shard']}`")
            built[entry["graphql-java"]][task] = entry["shard"]
    default = set(built.get("default", {}))
    if default != NATIVE_DEFAULT_TASKS:
        for task in sorted(NATIVE_DEFAULT_TASKS - default):
            problems.append(f"native task `{task}` is on no default shard of job `native`: its native image would not be built")
        for task in sorted(default - NATIVE_DEFAULT_TASKS):
            problems.append(f"native task `{task}` is not in `NATIVE_DEFAULT_TASKS` of check-gate.py: add it there")
    for leg, tasks in built.items():
        for task in tasks:
            if leg != "default" and task not in built.get("default", {}):
                problems.append(f"native task `{task}` runs on the graphql-java {leg} leg but on no default shard: the default leg must build every native image")


# `allocationTest` is the serial tail of a build: it runs in the `allocation` job, on the legs of `build`, and `build` leaves it out on every leg.
ALLOCATION_TASK = ":test-suite-benchmarks:allocationTest"


def matrix_legs(body):
    """The (java, graphql-java) pairs of the `include:` list of a job's matrix."""
    legs, java = [], None
    for l in body:
        if m := re.match(r"^          - java: '?(\d+)'?\s*$", l):
            java = m.group(1)
        elif (m := re.match(r"^            graphql-java: (\w+)\s*$", l)) and java:
            legs.append((java, m.group(1)))
            java = None
    return legs


allocation_body = jobs.get("allocation")
if build_body is not None:
    gradle_step = next((st for st in steps_of(build_body) or [] if any(re.match(r"^        run: .*\./gradlew build ", l) for l in st)), None)
    if gradle_step is not None:
        run_line = next(l for l in gradle_step if re.match(r"^        run: ", l))
        every_leg = run_line.partition("${{ matrix.graphql-java != 'default'")[0]
        if not re.search(rf"-x\s+{re.escape(ALLOCATION_TASK)}(\s|$)", every_leg):
            problems.append(f"the `./gradlew build` command of job `build` must pass `-x {ALLOCATION_TASK}` on every leg (before the graphql-java condition): the `allocation` job runs it on its own runner, and `build` would run it again as its serial tail")
if allocation_body is None:
    problems.append(f"gradle.yml has no `allocation` job: `build` leaves `{ALLOCATION_TASK}` out, so no job would run the allocation gate")
else:
    if build_body is not None and not matrix_legs(build_body):
        problems.append("rule 12 reads no matrix legs of job `build` (`- java:` and `graphql-java:` lines of its `include:` list): fix the layout or the parser")
    if build_body is not None and sorted(matrix_legs(allocation_body)) != sorted(matrix_legs(build_body)):
        problems.append(f"the matrix legs of job `allocation` {matrix_legs(allocation_body)} differ from those of `build` {matrix_legs(build_body)}: the baselines differ per graphql-java leg, so every leg that `build` runs needs its allocation run")
    alloc_run = next((l for l in allocation_body if re.match(r"^        run: .*\./gradlew ", l)), "")
    alloc_args = re.sub(r"\$\{\{.*?\}\}", "EXPR", alloc_run.partition("./gradlew ")[2]).split()
    if [a for a in alloc_args if not a.startswith("-")] != [ALLOCATION_TASK] or {"-x", "--exclude-task"} & set(alloc_args):
        problems.append(f"job `allocation` must run `./gradlew {ALLOCATION_TASK}` as its only task and not exclude it: running `build` there would build and test the whole project")
    if any(a.startswith("-Pallocation.update") for a in alloc_args):
        problems.append("job `allocation` must not pass `-Pallocation.update`: it rewrites the baselines and passes on every result")
    if "-PgraphqlJavaLeg=${{ matrix.graphql-java }}" not in alloc_run:
        problems.append("the Gradle command of job `allocation` must pass `-PgraphqlJavaLeg=${{ matrix.graphql-java }}`: without it every leg would measure the default one")

for name, body in jobs.items():
    for step in steps_of(body) or []:
        if any(re.match(r"^(?:      - |        )uses: actions/checkout@", l) for l in step) and not any(re.match(r"^          persist-credentials: false\s*$", l) for l in step):
            problems.append(f"the checkout of job `{name}` must set `persist-credentials: false`: the job runs pull-request code, which would find the git token in `.git/config`")

# Rule 14: the push form of every gate step. The lines are compared exactly (after stripping), so a mutation of one of them is a failure.
GATE_CLASSES = {**HEAVY_CLASSES, "compile-time-budget": "compiletime"}
PUSH_WIRING = [
    "flags=()",
    'if [ "$EVENT" = push ] && [ "$(.github/scripts/push-gate.sh)" = --push ]; then',
    "flags=(--push)",
    "fi",
    'if [ "$EVENT" = pull_request ] || [ "${#flags[@]}" -gt 0 ]; then',
]
for name, body in jobs.items():
    if name not in GATE_CLASSES and any(re.match(r"^        id: gate\s*$", l) for l in body):
        problems.append(f"job `{name}` has a gate step (`id: gate`) but is in neither HEAVY_CLASSES nor GATE_CLASSES of check-gate.py: add it, so that its push wiring is checked")
DIFF_LINE = 'if changed=$(git diff --name-only --no-renames HEAD^1 HEAD); then'
ENV_LINES = {"EVENT": "          EVENT: ${{ github.event_name }}", "BEFORE": "          BEFORE: ${{ github.event.before }}", "GH_TOKEN": "          GH_TOKEN: ${{ github.token }}",
             "JOB": "          JOB: ${{ github.job }}", "MATRIX": "          MATRIX: ${{ toJSON(matrix) }}"}
for name, cls in GATE_CLASSES.items():
    steps = steps_of(jobs.get(name, [])) or []
    gates = [step for step in steps if any(re.match(r"^        id: gate\s*$", l) for l in step)]
    if len(gates) != 1:
        problems.append(f"job `{name}` must have exactly one step with `id: gate`, it has {len(gates)}")
        continue
    text = [l for l in gates[0] if not l.lstrip().startswith("#")]
    stripped = [l.strip() for l in text]
    for var, line in ENV_LINES.items():
        if not any(l.rstrip() == line for l in text):
            problems.append(f"the gate step of job `{name}` must have `{line.strip()}` in its `env:`: {var} is how the push gate reads the event")
    inline = [l for l in text if any(x in l for x in ("github.event.before", "github.token", "github.job", "toJSON(matrix)")) and l.rstrip() not in ENV_LINES.values()]
    if inline:
        problems.append(f"the gate step of job `{name}` uses `github.event.before`, `github.token`, `github.job` or `toJSON(matrix)` outside `env:`: pass them through `env:` (BEFORE, GH_TOKEN, JOB, MATRIX) and read the variable, never inline in a script")
    if not any(stripped[i:i + len(PUSH_WIRING)] == PUSH_WIRING for i in range(len(stripped))):
        problems.append(f"the gate step of job `{name}` does not have these lines in a row, so a push could skip work it must run: " + " / ".join(PUSH_WIRING))
    assignments = [l for l in stripped if re.match(r"^flags(\+)?=", l)]
    if sorted(assignments) != sorted(["flags=()", "flags=(--push)"]):
        problems.append(f"the gate step of job `{name}` assigns `flags` as {assignments}: only `flags=()` and, under the push-gate.sh condition, `flags=(--push)`")
    if DIFF_LINE not in stripped:
        problems.append(f"the gate step of job `{name}` must list the changed paths with `{DIFF_LINE}`: without --no-renames a rename lists only its new path, so moving a source file into docs/ could skip the job")
    if not any(f"classify-changes.py {cls} " in l and '"${flags[@]}"' in l for l in stripped):
        problems.append(f"the gate step of job `{name}` does not pass `\"${{flags[@]}}\"` to `classify-changes.py {cls}`")
    if not any(re.match(r"^      - uses: actions/checkout@", st[0]) and any(re.match(r"^          fetch-depth: 2\s*$", l) for l in st) for st in steps):
        problems.append(f"job `{name}` has a gate step but no checkout with `fetch-depth: 2`: a push needs its first parent to be diffed")

# Rule 15: the tested-tree skip. Every gate step computes the marker of its job and leg, a push asks tested-tree.sh once, and the job ends with the step that records the marker.
GATE_OUTPUT = {**HEAVY_CLASSES, "compile-time-budget": "run"}  # the output of the gate step is named like its class, except for the budget
MARKER_WIRING = [
    "set -o pipefail",  # actionlint: the marker hashes through a pipe, so a failed sha256sum must fail the step
    "tree=$(git rev-parse 'HEAD^{tree}')",
    'marker="tested-${tree}-${JOB}-$(printf \'%s\' "$MATRIX" | sha256sum | cut -c1-12)"',
    'printf \'%s\\n\' "$tree" > "$RUNNER_TEMP/tested-tree"',
]
MARKER_OUTPUT = 'echo "marker=$marker" >> "$GITHUB_OUTPUT"'
UPLOAD_ARTIFACT = "actions/upload-artifact@cf430e030ddbb5b0abf93d22962f4752f3646cd9 # v7.0.2"
TESTED_TREE_CALL = re.compile(r"\.github/scripts/tested-tree\.sh")


def run_lines(step):
    """The lines of the `run:` script of a step (the one-line form too), without the comment lines."""
    lines, in_block = [], False
    for l in step:
        if in_block:
            if l.strip() and not l.startswith("          "):
                in_block = False
            elif not l.lstrip().startswith("#"):
                lines.append(l)
                continue
        if m := re.match(r"^(?:      - |        )run:\s*(.*)$", l):
            if re.match(r"^[|>][-+]?\s*$", m.group(1)):
                in_block = True
            else:
                lines.append(m.group(1))
    return lines


for name, body in jobs.items():
    for n, step in enumerate(steps_of(body) or [], 1):
        for l in run_lines(step):
            if "toJSON(matrix)" in l or "github.token" in l:
                problems.append(f"step `{label_of(step, n)}` of job `{name}` uses `toJSON(matrix)` or `github.token` inline in `run:`: pass it through `env:` and read the variable")
total_calls = sum(1 for l in gradle if TESTED_TREE_CALL.search(l) and not l.lstrip().startswith("#"))
if total_calls != len(GATE_OUTPUT):
    problems.append(f"gradle.yml calls `.github/scripts/tested-tree.sh` on {total_calls} lines, expected one per gate step ({len(GATE_OUTPUT)}) and nowhere else: only a push, from a gate, may ask whether a tree was tested")
for name, out in GATE_OUTPUT.items():
    steps = steps_of(jobs.get(name, [])) or []
    gates = [step for step in steps if any(re.match(r"^        id: gate\s*$", l) for l in step)]
    if len(gates) != 1:
        continue  # rule 14 reported it
    text = [l.strip() for l in gates[0] if not l.lstrip().startswith("#")]
    wiring_at = next((i for i in range(len(text)) if text[i:i + len(MARKER_WIRING)] == MARKER_WIRING), None)
    if wiring_at is None:
        problems.append(f"the gate step of job `{name}` does not compute the marker with these lines in a row: " + " / ".join(MARKER_WIRING))
    echoes = [i for i, l in enumerate(text) if re.match(rf'^echo "{out}=\$\w+" >> "\$GITHUB_OUTPUT"$', l)]
    if len(echoes) != 1:
        problems.append(f"the gate step of job `{name}` must write its class with exactly one `echo \"{out}=$<variable>\" >> \"$GITHUB_OUTPUT\"`, it has {len(echoes)}")
        continue
    var = re.match(r'^echo "\w+=\$(\w+)"', text[echoes[0]]).group(1)
    lookup = [
        f'if [ "$EVENT" = push ] && [ "${var}" = true ] && [ "$(.github/scripts/tested-tree.sh "$marker")" = tested ]; then',
        f"{var}=false",
        "fi",
    ]
    at = next((i for i in range(len(text)) if text[i:i + len(lookup)] == lookup), None)
    calls = [i for i, l in enumerate(text) if TESTED_TREE_CALL.search(l)]
    classifier = [i for i, l in enumerate(text) if "classify-changes.py" in l]
    if at is None:
        problems.append(f"the gate step of job `{name}` does not call tested-tree.sh as these lines in a row, so a job that never passed could be skipped, or a pull request could skip: " + " / ".join(lookup))
    elif calls != [at]:
        problems.append(f"the gate step of job `{name}` calls `tested-tree.sh` outside the push condition (lines {calls})")
    elif not classifier or at < max(classifier) or at > echoes[0]:
        problems.append(f"the gate step of job `{name}` must ask `tested-tree.sh` after the classification and before it writes the class to `$GITHUB_OUTPUT`")
    if text.count(MARKER_OUTPUT) != 1:
        problems.append(f"the gate step of job `{name}` must write the marker with exactly one `{MARKER_OUTPUT}`")
    records = [step for step in steps if any("steps.gate.outputs.marker" in l for l in step)]
    if len(records) != 1 or not steps or records[0] is not steps[-1]:
        problems.append(f"job `{name}` must end with exactly one step that records the marker (`name: ${{{{ steps.gate.outputs.marker }}}}`), and no step may follow it: a step after it could fail a job that already left its record")
        continue
    record = records[0]
    want = f"{SKIP_ON_EDIT} && steps.gate.outputs.{out} == 'true' && success()"
    if cond_of(record) != want:
        problems.append(f"the record step of job `{name}` must have `if: {want}`: only a job that ran its work and passed may record a tree")
    record_lines = [l.rstrip() for l in record]
    if f"        uses: {UPLOAD_ARTIFACT}" not in record_lines and f"      - uses: {UPLOAD_ARTIFACT}" not in record_lines:
        problems.append(f"the record step of job `{name}` must use `{UPLOAD_ARTIFACT}` (the pinned action of this file)")
    for required_line in ("          name: ${{ steps.gate.outputs.marker }}", "          path: ${{ runner.temp }}/tested-tree", "          retention-days: 7",
                          "          overwrite: true", "          if-no-files-found: error", "        continue-on-error: true"):
        if required_line not in record_lines:
            problems.append(f"the record step of job `{name}` must have `{required_line.strip()}`")
tested_tree = Path(__file__).resolve().parent / "tested-tree.sh"
if not tested_tree.is_file() or not os.access(tested_tree, os.X_OK):
    problems.append("`.github/scripts/tested-tree.sh` is missing or not executable: every gate step runs it on a push, and without it nothing could say that a tree was tested")

push_gate = Path(__file__).resolve().parent / "push-gate.sh"
if not push_gate.is_file() or not os.access(push_gate, os.X_OK):
    problems.append("`.github/scripts/push-gate.sh` is missing or not executable: every gate step runs it, and without it nothing could say that the parent of a push was built")
top = gradle[:jobs_at]
perm = next((i for i, l in enumerate(top) if re.match(r"^permissions:\s*$", l)), None)
perm_block = []
for l in top[perm + 1:] if perm is not None else []:
    if l.strip() and not l.startswith((" ", "#")):
        break
    perm_block.append(l)
if "  actions: read" not in perm_block:
    problems.append("gradle.yml must grant `actions: read` in its top-level `permissions:`: the push gate reads the run of the parent commit")

block = on_block(gradle)
for event in ("push", "pull_request", "merge_group"):
    if not any(re.match(rf"^  {event}:", l) for l in block):
        problems.append(f"gradle.yml does not run on `{event}`")
for event in ("push", "pull_request", "merge_group"):
    for i, l in enumerate(block):
        if re.match(rf"^  {event}:\s*[^\s#]", l) and event != "merge_group":
            problems.append(f"gradle.yml: write `{event}:` as a block (its keys on the next lines), not inline, so this script can read its filters")
        if re.match(rf"^  {event}:", l):
            for m in block[i + 1:]:
                if re.match(r"^  \S", m):
                    break
                if re.match(r"^    (paths|paths-ignore|branches-ignore):", m) or (event == "merge_group" and re.match(r"^    branches:", m)):
                    problems.append(f"gradle.yml: `{event}` has `{m.strip()}`: `push` and `pull_request` may filter only by the same `branches`, and `merge_group` not at all, so that every event runs for the same changes")
if not any(re.match(r"^  workflow_dispatch:", l) for l in block):
    problems.append("gradle.yml does not run on `workflow_dispatch`: add it, so that a commit which keeps being superseded on 2.0.x can still get its one green full run")


def top_level_block(lines, key):
    start = next((i for i, l in enumerate(lines) if re.match(rf"^{key}:\s*$", l)), None)
    if start is None:
        return []
    body = []
    for l in lines[start + 1:]:
        if l.strip() and not l.startswith(" "):
            break
        body.append(l)
    return body


concurrency = [l for l in top_level_block(gradle, "concurrency") if not l.lstrip().startswith("#")]
group_line = next((l for l in concurrency if re.match(r"^  group:", l)), "")
cancel_line = next((l for l in concurrency if re.match(r"^  cancel-in-progress:", l)), "")
if not group_line:
    problems.append("gradle.yml has no `concurrency: group:`")
elif "github.sha" in group_line:
    problems.append("the `concurrency:` group of gradle.yml names the commit (`github.sha`): a group per commit cancels nothing, so every superseded 2.0.x run keeps its place in the runner queue; group by `github.ref`")
if "github.event_name == 'push'" in cancel_line:
    problems.append("`cancel-in-progress:` of gradle.yml covers `push` (`github.event_name == 'push'`): the next merge would cancel the running 2.0.x push run, so no commit gets a verdict; GitHub keeps one pending run per group, which bounds the queue")
if "github.event_name == 'pull_request'" not in cancel_line:
    problems.append("`cancel-in-progress:` of gradle.yml does not cover `pull_request` (`github.event_name == 'pull_request'`): a newer push to a pull request must cancel the run of the commit it supersedes")
push, pr = branches(block, "push"), branches(block, "pull_request")
if push != pr:
    problems.append(f"gradle.yml: `push` branches {push} differ from `pull_request` branches {pr}")

for path in sorted(workflows.glob("*.yml")):
    if path.name == "gradle.yml":
        continue
    if runs_on_branch_push(path.read_text().splitlines()):
        problems.append(f"{path.name} runs on a push to a branch: only gradle.yml may, so that the pull request runs the same checks")

if problems:
    for p in problems:
        print(f"::error title=check-gate::{p}")
    sys.exit(1)
print(f"check-gate: {len(jobs) - 1} gated jobs, push, pull_request and merge_group agree")
