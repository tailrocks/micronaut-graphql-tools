#!/usr/bin/env python3
"""Keeps the 2.0.x check and the pull request check in step (see MAINTAINING.md, "One gate" and "A pull request run is light").

Reads .github/workflows/*.yml as text (no YAML library: the files keep the layout this script relies on) and fails when:
  1. a job of gradle.yml other than `required` is missing from the `needs:` of `required`, or `needs:` names a job that does not exist;
  2. a job of gradle.yml has an `if:` (only `required` has one, exactly `${{ always() && (github.event_name != 'push' || !cancelled()) }}`; a job of `PR_SKIPPED` has exactly
     `${{ !cancelled() && github.event_name != 'pull_request' }}` (rule 16); any other job that needs `dependency-cache` has exactly `${{ !cancelled() }}`, so a failed seed does not skip it): a job that
     is conditional in any other way can be skipped on a pull request and run on master;
  3. gradle.yml does not run on pull_request, push and merge_group, either event has a paths, paths-ignore or branches-ignore filter, or the `branches:` of `push` or `pull_request`
     is not exactly the protected line branches 1.0.x and 2.0.x (`LINE_BRANCHES`): a glob, a missing branch and an extra, unprotected one all fail. A new maintenance branch is added to
     that list, to both triggers and to a protection ruleset in the same change;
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
     plus the `testOnCoreFloor` and `testOnCoreLatest` tasks of `graphql-tools` and of the client; or `check-library` stops running those tests (an `-x` of a test task in its command, or a leg other than the default):
     a test would then run in no job, or a module added to one list would be tested in none.
 11. the matrix of the `native` job (one `include:` entry per runner: `graalvm`, `graphql-java`, `shard`, `tasks`) names two entries with the same
     `graphql-java` and `shard` (two jobs of one name, and one artifact name), builds a task on two shards of one leg (a native image built twice), or
     builds a task on the ceiling that no default shard builds; the default shards together do not build exactly `NATIVE_DEFAULT_TASKS` (a task
     dropped in a split is a native image no job builds); or the job does not pass `matrix.tasks` to Gradle and `matrix.shard` to its name and
     its failure artifact.
 12. `allocationTest` is left to the `allocation` job: the `./gradlew build` command of `build` excludes it on every leg (`-x :test-suite-benchmarks:allocationTest` before the
     graphql-java condition), and the `allocation` job exists, has no matrix, and runs that task alone (not `build`, not excluded) once per graphql-java leg of the matrix of `build`, one Gradle
     run with a literal `-PgraphqlJavaLeg=<leg>` for each: a leg would otherwise run the allocation gate twice, or never; the matrix of `build` may not be empty, and no run may update the baselines
     (`-Pallocation.update`).
 13. a checkout of gradle.yml does not set `persist-credentials: false`: every job runs pull-request code, which would find the git token in `.git/config`.
 14. a gate step (`id: gate`: every heavy job and `compile-time-budget`) does not wire a push the one safe way. It must read `github.event.before` and `github.token`
     only through `env: BEFORE:` and `env: GH_TOKEN:` (never inline in a script, where a crafted value would be code), carry exactly these lines in a row
         flags=()
         if [ "$EVENT" = push ] && [ "$(.github/scripts/push-gate.sh)" = --push ]; then
           flags=(--push)
         fi
         if [ "$EVENT" = pull_request ] || [ "${#flags[@]}" -gt 0 ]; then
     with no other assignment to `flags`, pass `"${flags[@]}"` to its `classify-changes.py <class>` and have a checkout of `fetch-depth: 2` (the parent must be there);
     a job with an `id: gate` step that is in neither HEAVY_CLASSES nor GATE_CLASSES fails, `fast-check` (`LIGHT_ONLY_GATES`, rule 16) apart (a new gated job is not left unchecked);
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
     (an empty record would be a lie), `continue-on-error: true` (a failed upload must not turn a green job red) and the gated `if:` plus `&& success() && github.event_name != 'pull_request'`, so only a job that ran its work and passed leaves a record.
     No `run:` of any job of gradle.yml may use `toJSON(matrix)` or `github.token` inline (a value in a script is code). `tested-tree.sh` must exist and be executable.

 16. a pull request run is not light in exactly the documented way (MAINTAINING.md, "A pull request run is light"). Every job but `required` is on exactly one of the lists `PR_SKIPPED` (the seed job
     `dependency-cache` and the ten heavy jobs: a pull request run skips the whole job) and `PR_RUNS` (does its work on a pull request: `actionlint`, `consumer-name-guard`, `fast-check`, `docs`, `prune-caches`), and
     each list names only jobs that exist, so a new job cannot join the pull request run unnoticed. A job of `PR_SKIPPED` has exactly the job-level
         if: ${{ !cancelled() && github.event_name != 'pull_request' }}
     (rule 2) and no other job has it, so a skip is possible for those jobs on a pull request and for no job on `merge_group`, `push` or `workflow_dispatch`. The `required` job reads the verdict
     of that skip in one place: its step has `SKIPPED_ON_PR: ${{ github.event_name == 'pull_request' && '<the JSON list of PR_SKIPPED>' || '[]' }}` in its `env:` (the list is empty on every other
     event) and the one `jq` line that accepts `skipped` only for a key of that list; any other line of `required` that names `skipped` fails. The jobs of `PR_SKIPPED` never name `PR_LIGHT`, and
     their gate steps never name `pull_request` (there is no pull request classification left in them: the skipped job never runs one). A job of `PR_RUNS` other than `fast-check` never names
     `PR_LIGHT`: it must work on a pull request. The gate of `fast-check` has `PR_LIGHT: ${{ github.event_name == 'pull_request' }}` in its `env:`, starts from `librarydocs=false` and sets it
     `true` only inside `if [ "$PR_LIGHT" = true ]; then`, so it works on a pull request and nowhere else.
     The verdict cannot be blunted. The `required` job has the exact line `NEEDS: ${{ toJSON(needs) }}` in the env of its verdict step ("Fail unless every gated job succeeded"). That step has only the keys `name`, `env` and
     `run` (so no `if:`, no `continue-on-error:`, no `shell:`), its env is `NEEDS` and `SKIPPED_ON_PR` alone, no line of it names an event outside the `SKIPPED_ON_PR` line, and its script is exactly the pinned
     lines of `VERDICT_SCRIPT` (one `exit 1`, no `exit 0`, nothing that edits `NEEDS` or `not_success`): the script is the whole gate, so a change to it is a change to this file too. No step of any job carries
     `continue-on-error:`, except the steps named in `CONTINUE_ON_ERROR_STEPS` with their reason. No line of any job names `merge_group`: the merge queue runs the whole matrix, so no gate and no condition may
     skip on it.

 17. the `concurrency:` of gradle.yml is not exactly the batching form (MAINTAINING.md, "Batching the merge queue"), or a job has a `concurrency:` of its own: a `merge_group` run has the group
     `<workflow>-merge-queue-<base ref>` (`github.event.merge_group.base_ref`, so one group per base branch, shared by every group of the queue and by nothing else) and every other event keeps
     its group (`<workflow>-<ref or run id>-<code|edited>`); `cancel-in-progress` is true for `pull_request` and for no other event, `merge_group` included (the running run of a queue group finishes
     and gives its entry a verdict, and a newer pending run replaces the older pending one). The two lines are compared as a whole (`CONCURRENCY_GROUP`, `CONCURRENCY_CANCEL`), and a problem names the
     part that is wrong: a queue group without the base ref (one group for every base, or a group per commit), a group that is not selected by `github.event_name == 'merge_group'` (every event
     would share it: a queue run would queue behind a pull request or push run and the reverse), a `cancel-in-progress` that covers `merge_group` (a newer group would cancel the running run, and a
     steady stream of arrivals could starve the front of the queue) or `push`. A job-level `concurrency:` is banned: it would add a group that these lines do not pin.

 18. a cache is saved by a push only (MAINTAINING.md, "Caches"). Every `actions/cache/save` step of gradle.yml has `github.event_name == 'push'` in its `if:` (a pull request, a merge queue run and a
     manual run only restore: an entry that the queue ref saves is read by no later run and used up the quota), no step uses the combined `actions/cache@` (it saves in its post step on any event),
     the `cache_save` and `cache-read-only` of the setup action name `github.event_name` and both line branches, and the Gradle home is saved by one job only: `gradle-cache-write:` is passed by the
     default leg of `build` and by no other job or workflow (every job that saved wrote its own near-identical entries of `gradle-transforms-v2`, `gradle-home-v2` and the rest).
 18b. the one job that deletes cache entries, `prune-caches` (`prune-caches.py`: the superseded seeds and Gradle home manifests of its own branch), is the one job with `actions: write` and has exactly
     `contents: read` and `actions: write`, `needs: [dependency-cache]` and no step that runs on another event than a push; it is a job of `PR_RUNS` (on any other event it succeeds without
     doing anything, so `required checks` accepts it like any job, with no skip exception); its step may fail without failing the job (`CONTINUE_ON_ERROR_STEPS`).
 19. a job that runs one task as several legs of a `shard` matrix (`SHARDED_JOBS`: `kotlin-corpus` and `post-compile-corpus`) has `shard: [1, 2, ..., N]`, `shard ${{ matrix.shard }}/N` in its name,
     `-P<property>=${{ matrix.shard }}/N` in its Gradle command, the property forwarded to the Test task by `graphql-tools-processor/build.gradle.kts`, and the same N as the constant of the union check
     (`CorpusSliceSpec`): a leg count that the check does not know would deal the cases to legs that do not exist, or run one leg's cases nowhere.
 20. the jobs that run Gradle tests (`EXECUTED_TEST_JOBS`) each have one step `./.github/actions/list-executed-tests` before the record step, gated like the other steps and with `!cancelled()`, whose
     artifact name is not the name of another job's list and, in a job with several matrix legs (`MANY_LEGS`), carries a matrix value (an artifact name must be unique in a run): the correctness proof of a change to the jobs
     is the diff of these lists between two full runs.

An optional argument names another workflows directory (the tests use it with fixtures).
"""
import os
import re
import sys
from pathlib import Path

workflows = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parent.parent / "workflows"
SKIP_ON_EDIT = "(github.event.action != 'edited' || github.event.changes.base != null)"
EDIT_EXEMPT = ("consumer-name-guard", "required")
# The protected line branches of this repository: the `branches:` of `push` and `pull_request` in gradle.yml are exactly this list (see the rule near the end of this file).
# A new maintenance branch is added here, to both triggers and to a protection ruleset (and to the creation ruleset pattern if its name does not match `*.*.x`) in ONE change.
LINE_BRANCHES = ["1.0.x", "2.0.x"]
REQUIRED_IF = "if: ${{ always() && (github.event_name != 'push' || !cancelled()) }}"
SEED_NEED = "needs: [dependency-cache]"
SEED_IF = "if: ${{ !cancelled() }}"
PR_SKIP_IF = "if: ${{ !cancelled() && github.event_name != 'pull_request' }}"
SEED_JOB = "dependency-cache"
PRUNE_JOB = "prune-caches"  # the one job with `actions: write`: it deletes the cache entries that a newer one of its branch supersedes
# The jobs that a pull request run skips by their job-level `if:` (rule 16): the seed job and the heavy jobs. `required checks` accepts `skipped` for exactly these, on a pull request.
PR_SKIPPED_HEAVY = ["build", "allocation", "check-library", "graphql-java-compat", "build-tools", "kotlin-corpus", "post-compile-corpus", "compile-time-budget", "native", "native-groovy-smoke"]
PR_SKIPPED = [SEED_JOB] + PR_SKIPPED_HEAVY
# Rule 17: the concurrency of gradle.yml. A merge_group run is one group per base branch and never cancels (GitHub keeps the running run and the newest pending one, so a burst of queue groups costs at
# most two runs and the tail run gates the batch); every other event keeps its group and its cancel-in-progress of before.
CONCURRENCY_QUEUE_GROUP = "format('{0}-merge-queue-{1}', github.workflow, github.event.merge_group.base_ref)"
CONCURRENCY_OTHER_GROUP = ("format('{0}-{1}-{2}', github.workflow, github.event_name == 'workflow_dispatch' && github.run_id || github.ref, "
                           "github.event.action == 'edited' && github.event.changes.base == null && 'edited' || 'code')")
CONCURRENCY_GROUP = "group: ${{ github.event_name == 'merge_group' && " + CONCURRENCY_QUEUE_GROUP + " || " + CONCURRENCY_OTHER_GROUP + " }}"
CONCURRENCY_CANCEL = "cancel-in-progress: ${{ github.event_name == 'pull_request' }}"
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
    elif name in PR_SKIPPED:
        if conditions != [PR_SKIP_IF]:
            problems.append(f"job `{name}` is skipped on a pull request and must have exactly `{PR_SKIP_IF}` (no other `if:`): the skip is what takes no runner, and `required checks` accepts it for this job only")
    elif SEED_NEED in [l.strip() for l in body]:
        if conditions != [SEED_IF]:
            problems.append(f"job `{name}` needs `dependency-cache` and must have exactly `{SEED_IF}` (no other `if:`): otherwise a failed seed skips it")
    elif conditions:
        problems.append(f"job `{name}` has an `if:`: only `required` and the jobs of `PR_SKIPPED` have one (a job that is skipped on a push could be skipped in the queue), so remove the condition")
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


def top_level_conjuncts(expression):
    """The parts of the expression that are joined by `&&` outside every parenthesis, stripped."""
    parts, depth, start = [], 0, 0
    for i, ch in enumerate(expression):
        depth += ch == "("
        depth -= ch == ")"
        if depth == 0 and expression.startswith("&&", i):
            parts.append(expression[start:i].strip())
            start = i + 2
    parts.append(expression[start:].strip())
    return parts


# The heavy jobs: each computes its path class first (after the checkout) and every later step is gated on that class.
HEAVY_CLASSES = {
    "build": "library", "allocation": "library", "check-library": "librarydocs", "graphql-java-compat": "library", "kotlin-corpus": "library",
    "post-compile-corpus": "library", "build-tools": "buildtools", "docs": "docs", "native": "native", "native-groovy-smoke": "native",
}
LIGHT_ONLY_GATES = ("fast-check",)  # a gate step that works on a pull request only: it has no push form (rule 16 checks it)
CLASS_GATED = {**HEAVY_CLASSES, "fast-check": "librarydocs"}  # the jobs whose steps all wait for the class of their gate step
for name, cls in CLASS_GATED.items():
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
EXTRA_TEST_TASKS = {f":micronaut-graphql-tools{module}:testOnCore{line}" for module in ("", "-client") for line in ("Floor", "Latest")}  # Test tasks other than `test` that the `check` of a library module runs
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
    if re.search(r"-x\s+\S*:(test|testOnCoreFloor|testOnCoreLatest)\b", check_run):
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
                    ("${{ matrix.shard }}", "names its shard (job name, failure artifact and list of the executed tests)")):
    count = sum(needle in l for l in native_body)
    if count < (3 if "shard" in needle else 1):
        problems.append(f"job `native` must contain `{needle}` ({'three times' if 'shard' in needle else 'once'}): the job {why}")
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
    build_legs = sorted(g for _, g in matrix_legs(build_body)) if build_body is not None else []
    alloc_runs = [l for l in allocation_body if re.match(r"^        run: .*\./gradlew ", l)]
    alloc_legs = []
    for alloc_run in alloc_runs:
        alloc_args = alloc_run.partition("./gradlew ")[2].split()
        if [a for a in alloc_args if not a.startswith("-")] != [ALLOCATION_TASK] or {"-x", "--exclude-task"} & set(alloc_args):
            problems.append(f"each Gradle run of job `allocation` must run `./gradlew {ALLOCATION_TASK}` as its only task and not exclude it: running `build` there would build and test the whole project")
        if any(a.startswith("-Pallocation.update") for a in alloc_args):
            problems.append("job `allocation` must not pass `-Pallocation.update`: it rewrites the baselines and passes on every result")
        legs = re.findall(r"-PgraphqlJavaLeg=(\w+)(?:\s|$)", alloc_run)
        if len(legs) != 1:
            problems.append("each Gradle run of job `allocation` must pass exactly one literal `-PgraphqlJavaLeg=<leg>` (floor, default or ceiling): without it the run would measure the default leg, and a leg that is a matrix value hides which legs run")
        alloc_legs += legs
    if any(re.match(r"^    strategy:", l) for l in allocation_body):
        problems.append("job `allocation` runs its legs one after the other, one Gradle run each: it has no `strategy:` (a matrix would repeat every run on every leg)")
    if build_body is not None and not build_legs:
        problems.append("rule 12 reads no matrix legs of job `build` (`- java:` and `graphql-java:` lines of its `include:` list): fix the layout or the parser")
    if build_body is not None and sorted(alloc_legs) != build_legs:
        problems.append(f"the graphql-java legs that job `allocation` runs {sorted(alloc_legs)} differ from those of `build` {build_legs}: the baselines differ per graphql-java leg, so every leg that `build` runs needs exactly one allocation run")

for name, body in jobs.items():
    for step in steps_of(body) or []:
        if any(re.match(r"^(?:      - |        )uses: actions/checkout@", l) for l in step) and not any(re.match(r"^          persist-credentials: false\s*$", l) for l in step):
            problems.append(f"the checkout of job `{name}` must set `persist-credentials: false`: the job runs pull-request code, which would find the git token in `.git/config`")

# Rule 14: the push form of every gate step. The lines are compared exactly (after stripping), so a mutation of one of them is a failure.
GATE_CLASSES = {**HEAVY_CLASSES, "compile-time-budget": "compiletime"}
PUSH_WIRING_HEAD = [
    "flags=()",
    'if [ "$EVENT" = push ] && [ "$(.github/scripts/push-gate.sh)" = --push ]; then',
    "flags=(--push)",
    "fi",
]
# `docs` is part of the light pull request run and still classifies the paths of a pull request; every other gate is skipped on a pull request, so only a push (flags) classifies.
PUSH_WIRING = {name: PUSH_WIRING_HEAD + ['if [ "$EVENT" = pull_request ] || [ "${#flags[@]}" -gt 0 ]; then' if name == "docs" else 'if [ "${#flags[@]}" -gt 0 ]; then'] for name in GATE_CLASSES}
for name, body in jobs.items():
    if name not in GATE_CLASSES and name not in LIGHT_ONLY_GATES and any(re.match(r"^        id: gate\s*$", l) for l in body):
        problems.append(f"job `{name}` has a gate step (`id: gate`) but is in neither HEAVY_CLASSES nor GATE_CLASSES of check-gate.py: add it, so that its push wiring is checked")
DIFF_LINE = 'if changed=$(git diff --name-only --no-renames HEAD^1 HEAD); then'
PR_LIGHT_ENV = "          PR_LIGHT: ${{ github.event_name == 'pull_request' }}"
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
    wiring = PUSH_WIRING[name]
    if not any(stripped[i:i + len(wiring)] == wiring for i in range(len(stripped))):
        problems.append(f"the gate step of job `{name}` does not have these lines in a row, so a push could skip work it must run: " + " / ".join(wiring))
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
    want = f"{SKIP_ON_EDIT} && steps.gate.outputs.{out} == 'true' && success() && github.event_name != 'pull_request'"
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

# Rule 16: the light pull request run. Every job is on exactly one list, a job of `PR_SKIPPED` is skipped by its job-level `if:` (rule 2 holds the exact text), and `required` accepts the skip for those jobs only.
PR_RUNS = ["actionlint", "consumer-name-guard", "fast-check", "docs", "prune-caches"]
PR_LIGHT_IF = 'if [ "$PR_LIGHT" = true ]; then'
SKIPPED_ENV = "          SKIPPED_ON_PR: ${{ github.event_name == 'pull_request' && '[" + ",".join(f'"{n}"' for n in PR_SKIPPED) + "]' || '[]' }}"
SKIPPED_JQ = ("not_success=$(echo \"$NEEDS\" | jq -r --argjson skipped \"$SKIPPED_ON_PR\" 'to_entries[] | select(.value.result != \"success\" and (.key != \"dependency-cache\" or "
              "(.value.result != \"failure\" and .value.result != \"cancelled\")) and (.value.result != \"skipped\" or (.key | IN($skipped[]) | not))) | \"\\(.key)=\\(.value.result)\"')")
listed_jobs = PR_SKIPPED + PR_RUNS
if len(set(listed_jobs)) != len(listed_jobs):
    problems.append(f"check-gate.py lists a job twice for the light pull request run: {sorted(j for j in listed_jobs if listed_jobs.count(j) > 1)}")
for name in jobs:
    if name != "required" and name not in listed_jobs:
        problems.append(f"job `{name}` is on no list of the light pull request run (`PR_SKIPPED` or `PR_RUNS` in check-gate.py): decide whether it works on a pull request or is skipped there, put it on that list and name it in MAINTAINING.md, rule 1")
for name in listed_jobs:
    if name not in jobs:
        problems.append(f"check-gate.py lists job `{name}` for the light pull request run, but gradle.yml has no such job")


def code_lines(body):
    return [l for l in body if not l.lstrip().startswith("#")]


def gate_step(name):
    gates = [step for step in steps_of(jobs.get(name, [])) or [] if any(re.match(r"^        id: gate\s*$", l) for l in step)]
    return gates[0] if len(gates) == 1 else None  # rules 9 and 14 report any other count


for name in PR_SKIPPED_HEAVY:
    if name not in jobs:
        continue
    if [l for l in code_lines(jobs[name]) if "PR_LIGHT" in l]:
        problems.append(f"job `{name}` names `PR_LIGHT`: a pull request run skips the whole job by its job-level `if:`, so no step of it knows about a pull request run")
    gate = gate_step(name)
    extra = [l.strip() for l in code_lines(gate or []) if "pull_request" in l]
    if extra:
        problems.append(f"the gate step of job `{name}` names `pull_request` ({extra[0]}): the job never runs on a pull request, so its gate has no pull request classification")

if required is not None:
    required_code = code_lines(required)
    if SKIPPED_ENV not in [l.rstrip() for l in required_code]:
        problems.append(f"the verdict step of `required` must have `{SKIPPED_ENV.strip()}` in its `env:` (exactly the jobs of `PR_SKIPPED`, and only on a pull request): `skipped` is a success for those jobs there and for no job on any other event")
    if SKIPPED_JQ not in [l.strip() for l in required_code]:
        problems.append(f"the verdict step of `required` must contain this line: {SKIPPED_JQ}")
    stray = [l.strip() for l in required_code if re.search(r"skipped|SKIPPED_ON_PR", l, re.I) and l.rstrip() != SKIPPED_ENV and l.strip() != SKIPPED_JQ]
    if stray:
        problems.append(f"`required` names `skipped` outside the two lines of rule 13 ({stray[0][:100]}): a skipped job must read as a failure unless it is one of `PR_SKIPPED` on a pull request")

# The verdict of `required` and the steps that could blunt any verdict (the second part of the rule above).
VERDICT_STEP = "Fail unless every gated job succeeded"
NEEDS_ENV = "          NEEDS: ${{ toJSON(needs) }}"
VERDICT_SCRIPT = [
    "echo \"$NEEDS\" | jq -r 'to_entries[] | \"\\(.key): \\(.value.result)\"'",
    SKIPPED_JQ,
    "if [ -n \"$not_success\" ]; then",
    "echo \"Gated jobs not successful: $not_success\" >&2",
    "exit 1",
    "fi",
]
# The steps that may carry `continue-on-error:`: name -> (the one job that has it, or None for every job but `required`, and why).
CONTINUE_ON_ERROR_STEPS = {
    "Record that this tree passed": (None, "a failed upload of the record must not turn a job that passed red (rule 11 pins the step)"),
    "Look up the POMs of checkPom": ("dependency-cache", "a failure only leaves the cache cold"),
    "Download the POMs of checkPom": ("dependency-cache", "a failure only leaves the cache cold"),
    "Save the POMs of checkPom": ("dependency-cache", "a failure only leaves the cache cold"),
    "Prune the superseded cache entries of this branch": ("prune-caches", "a failure only leaves old entries to expire after 7 days"),
}
STEP_KEY = re.compile(r"^(?:      - |        )([A-Za-z][\w-]*):")
for name, body in jobs.items():
    for n, step in enumerate(steps_of(body) or [], 1):
        label = label_of(step, n)
        if any(re.match(r"^(?:      - |        )continue-on-error:", l) for l in code_lines(step)):
            only, _ = CONTINUE_ON_ERROR_STEPS.get(label, (False, ""))
            if only is False or name == "required" or (only is not None and only != name):
                problems.append(f"step `{label}` of job `{name}` has `continue-on-error:`: its failure would not fail the job, so a verdict could not see it (the allowed steps are `CONTINUE_ON_ERROR_STEPS` in check-gate.py, each with its reason)")
    for l in code_lines(body):
        if "merge_group" in l:
            problems.append(f"job `{name}` names `merge_group` ({l.strip()[:100]}): the merge queue runs the whole matrix, so no gate and no condition may skip on it")

if required is not None:
    verdicts = [s for s in steps_of(required) or [] if label_of(s, 0) == VERDICT_STEP]
    if len(verdicts) != 1:
        problems.append(f"the `required` job must have exactly one step named `{VERDICT_STEP}`, found {len(verdicts)}")
    else:
        verdict = code_lines(verdicts[0])
        keys = [m.group(1) for l in verdict if (m := STEP_KEY.match(l))]
        for key in keys:
            if key in ("if", "continue-on-error"):
                problems.append(f"the verdict step of `required` has `{key}:`: it must run on every event and its failure must fail the job")
            elif key not in ("name", "env", "run"):
                problems.append(f"the verdict step of `required` has `{key}:`: the step has only `name`, `env` and `run`")
        if NEEDS_ENV not in [l.rstrip() for l in verdict]:
            problems.append(f"the verdict step of `required` must have `{NEEDS_ENV.strip()}` in its `env:`: it reads the result of every gated job from it")
        env_keys = [m.group(1) for l in verdict if (m := re.match(r"^          ([A-Za-z_][A-Za-z0-9_]*):", l))]
        run_start = next((i for i, l in enumerate(verdict) if re.match(r"^        run:", l)), len(verdict))
        env_keys = [m.group(1) for l in verdict[:run_start] if (m := re.match(r"^          ([A-Za-z_][A-Za-z0-9_]*):", l))]
        if env_keys != ["NEEDS", "SKIPPED_ON_PR"]:
            problems.append(f"the verdict step of `required` has the env {env_keys}, expected `NEEDS` and `SKIPPED_ON_PR` alone")
        events = [l.strip() for l in verdict if re.search(r"event|merge_group|pull_request|workflow_dispatch", l, re.I) and l.rstrip() != SKIPPED_ENV]
        if events:
            problems.append(f"the verdict step of `required` names an event outside its `SKIPPED_ON_PR` line ({events[0][:100]}): the verdict is the same on every event, only the list of skipped jobs differs")
        if [l.strip() for l in run_lines(verdicts[0])] != VERDICT_SCRIPT:
            problems.append("the script of the verdict step of `required` must be exactly the lines of `VERDICT_SCRIPT` in check-gate.py (one `exit 1`, no other `exit`, nothing that edits `NEEDS` or `not_success`): it is the whole gate")

for name in PR_RUNS:
    if name not in jobs:
        continue
    mentions = [l for l in code_lines(jobs[name]) if "PR_LIGHT" in l]
    if name != "fast-check":
        if mentions:
            problems.append(f"job `{name}` names `PR_LIGHT`: it is a job of the light pull request run and must work on a pull request")
        continue
    gate = gate_step(name)
    if gate is None:
        continue
    if PR_LIGHT_ENV not in [l.rstrip() for l in code_lines(gate)]:
        problems.append(f"the gate step of job `{name}` must have `{PR_LIGHT_ENV.strip()}` in its `env:`: it works on a pull request run and on no other")
    script = [l.strip() for l in run_lines(gate)]
    shape = ["librarydocs=false", PR_LIGHT_IF, "librarydocs=true"]
    if script[:3] != shape:
        problems.append(f"the gate step of job `{name}` must start its script with these lines: " + " / ".join(shape) + ": the class is false on every event but a pull request")
    other = [l for l in script[3:] if re.match(r"^librarydocs=", l) and not re.match(r"^librarydocs=\$\(printf '%s\\n' \"\$changed\" \| python3 \.github/scripts/classify-changes\.py librarydocs\)$", l)]
    if other:
        problems.append(f"the gate step of job `{name}` assigns `librarydocs` as `{other[0]}`: after the first three lines only the classifier may")
    if len(mentions) != 2:
        problems.append(f"job `{name}` names `PR_LIGHT` on {len(mentions)} lines outside comments, expected two (its `env:` line and the `{PR_LIGHT_IF}` line of its gate step)")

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
                    problems.append(f"gradle.yml: `{event}` has `{m.strip()}`: `push` and `pull_request` may filter only by the same `branches` (the protected line branches), and `merge_group` not at all, so that every event runs for the same changes")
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
# Rule 17: the batching form. The specific problems come first so that a failure says what is wrong; the exact comparison after them catches every other change.
if "github.event_name == 'merge_group' &&" not in group_line:
    problems.append("the `concurrency:` group of gradle.yml is not selected by `github.event_name == 'merge_group' && ...`: a group that every event shares makes a queue run wait behind a pull request or push run (and the reverse, and a pull request run would cancel a queue run); only the merge queue has the group of rule 17")
if "github.event.merge_group.base_ref" not in group_line:
    problems.append("the `concurrency:` group of gradle.yml has no `github.event.merge_group.base_ref` for a `merge_group` run: without the base branch the queues of 1.0.x and 2.0.x cancel each other, and a group of its own per queue run batches nothing")
if "github.event_name == 'merge_group'" in cancel_line:
    problems.append("`cancel-in-progress:` of gradle.yml covers `merge_group` (`github.event_name == 'merge_group'`): a newer queue group's run would cancel the running one, so a steady stream of arrivals could keep the entry at the front of the queue from ever getting a verdict; without it the running run finishes and GitHub keeps one pending run, which the newest group replaces")
if group_line.strip() != CONCURRENCY_GROUP:
    problems.append(f"the `concurrency:` group of gradle.yml is not exactly the pinned form of rule 17 (a `merge_group` run: `<workflow>-merge-queue-<base ref>`, any other event: its group of before); expected the line `{CONCURRENCY_GROUP}`")
if cancel_line.strip() != CONCURRENCY_CANCEL:
    problems.append(f"`cancel-in-progress:` of gradle.yml is not exactly the pinned form of rule 17 (true for `pull_request` only); expected the line `{CONCURRENCY_CANCEL}`")
for job_name, job_body in jobs.items():
    if any(re.match(r"^    concurrency:", l) for l in job_body if not l.lstrip().startswith("#")):
        problems.append(f"job `{job_name}` of gradle.yml has a `concurrency:` of its own: the one workflow-level `concurrency:` (rule 17) is the only group, so a job cannot add a group that nothing pins or cancels")
# The branches of `push` and `pull_request` are the protected line branches, spelled out. A glob such as `[1-9]+.[0-9]+.x` would run the workflow for a branch that nobody
# protects. This list and the ruleset that keeps writers from creating a line-named branch only keep the workflow off stray branches; they establish no trust,
# because a pull_request run executes the workflow of its merge ref (MAINTAINING.md, "Known limitation"). A new maintenance branch goes into LINE_BRANCHES, into
# BOTH triggers of gradle.yml and into the protection rulesets in the same change.
for event in ("push", "pull_request"):
    listed = branches(block, event)
    if listed is None:
        problems.append(f"gradle.yml: `{event}` has no `branches:` list, so it runs for every branch: list exactly {LINE_BRANCHES}")
        continue
    globs = [b for b in listed if re.search(r"[^A-Za-z0-9._/-]", b)]
    if globs:
        problems.append(f"gradle.yml: `{event}` branches {globs} are patterns: spell out the protected line branches {LINE_BRANCHES} (a pattern also matches a branch nobody protects)")
    missing = [b for b in LINE_BRANCHES if b not in listed]
    extra = [b for b in listed if b not in LINE_BRANCHES and b not in globs]
    if missing:
        problems.append(f"gradle.yml: `{event}` branches miss {missing}: a protected line branch would run no check")
    if extra:
        problems.append(f"gradle.yml: `{event}` branches name {extra}, which is no protected line branch ({LINE_BRANCHES}): a new maintenance branch is added to LINE_BRANCHES in `check-gate.py`, to both triggers and to a protection ruleset in one change")
    if len(set(listed)) != len(listed):
        problems.append(f"gradle.yml: `{event}` branches list a branch twice: {listed}")

for path in sorted(workflows.glob("*.yml")):
    if path.name == "gradle.yml":
        continue
    if runs_on_branch_push(path.read_text().splitlines()):
        problems.append(f"{path.name} runs on a push to a branch: only gradle.yml may, so that the pull request runs the same checks")

def steps_of_action(lines):
    """The steps of a composite action (`runs: steps:` at two spaces, each step a list of its lines)."""
    steps = []
    for l in lines:
        if re.match(r"^    - ", l):
            steps.append([l])
        elif steps and l.startswith("      "):
            steps[-1].append(l)
    return steps


# Rule 18: caches are saved by a push only, and the Gradle home by one job.
ACTIONS = workflows.parent / "actions" if (workflows.parent / "actions").is_dir() else Path(__file__).resolve().parent.parent / "actions"  # the tests point `workflows` at a copy and copy the actions beside it
SETUP_BUILD = ACTIONS / "setup-build/action.yml"
for name, body in jobs.items():
    for n, step in enumerate(steps_of(body) or [], 1):
        text = [l for l in step if not l.lstrip().startswith("#")]
        if any(re.match(r"^(?:      - |        )uses: actions/cache@", l) for l in text):
            problems.append(f"step `{label_of(step, n)}` of job `{name}` uses the combined `actions/cache`: it saves in its post step on every event; use `actions/cache/restore` and a `actions/cache/save` step that runs on a push only")
        if any(re.match(r"^(?:      - |        )uses: actions/cache/save@", l) for l in text) and "github.event_name == 'push'" not in (cond_of(step) or ""):
            problems.append(f"step `{label_of(step, n)}` of job `{name}` saves a cache without `github.event_name == 'push'` in its `if:`: a pull request, merge queue or manual run would save an entry that no later run reads")
if SETUP_BUILD.is_file():
    setup_text = SETUP_BUILD.read_text().splitlines()
    for key in ("cache_save", "cache-read-only"):
        found = [l for l in setup_text if re.match(rf"^\s+{key}: ", l)]
        if len(found) != 1 or "github.event_name" not in found[0] or not all(f"refs/heads/{b}" in found[0] for b in LINE_BRANCHES):
            problems.append(f"the setup action must have exactly one `{key}:` line that names `github.event_name` and the line branches {LINE_BRANCHES}: the caches are written by a push to a line branch only")
    if sum(1 for l in setup_text if re.match(r"^\s+cache-read-only: ", l) and "inputs.gradle-cache-write" in l) != 1:
        problems.append("the `cache-read-only:` of setup-gradle in the setup action must depend on `inputs.gradle-cache-write`: the Gradle home is saved by the one job that passes it")
writers = [(name, l.strip()) for name, body in jobs.items() for l in body if re.match(r"^\s+gradle-cache-write:", l)]
if [w[0] for w in writers] != ["build"] or "matrix.graphql-java == 'default'" not in writers[0][1]:
    problems.append(f"`gradle-cache-write:` must be passed by the default leg of `build` and by no other job (found {writers}): every job that writes saves its own near-identical entries of the Gradle home")
for path in sorted(workflows.glob("*.yml")):
    if path.name != "gradle.yml" and "gradle-cache-write" in path.read_text():
        problems.append(f"{path.name} passes `gradle-cache-write`: only the default leg of `build` in gradle.yml saves the Gradle home")

prune_steps = [(name, n, step) for name, body in jobs.items() for n, step in enumerate(steps_of(body) or [], 1) if any(re.search(r"python3 \.github/scripts/prune-caches\.py\b", l) and not l.lstrip().startswith("#") for l in step)]
if len(prune_steps) != 1 or prune_steps[0][0] != PRUNE_JOB:
    problems.append(f"`prune-caches.py` must be run by one step, in job `{PRUNE_JOB}` (found {[(a, b) for a, b, _ in prune_steps]}): it deletes cache entries")
write_jobs = [name for name, body in jobs.items() if any(re.match(r"^      actions: write\s*$", l) for l in body)]
if write_jobs != [PRUNE_JOB]:
    problems.append(f"only job `{PRUNE_JOB}` may have `actions: write` (found {write_jobs}): it prunes the superseded cache entries of its own branch, and no job that builds or tests may delete caches")
prune_body = jobs.get(PRUNE_JOB)
if prune_body is not None:
    block = next((i for i, l in enumerate(prune_body) if re.match(r"^    permissions:\s*$", l)), None)
    held = []
    for l in prune_body[block + 1:] if block is not None else []:
        if not re.match(r"^      \S", l):
            if l.strip() and not l.lstrip().startswith("#"):
                break
            continue
        held.append(l.strip())
    if held != ["contents: read", "actions: write"]:
        problems.append(f"job `{PRUNE_JOB}` must have exactly `permissions:` `contents: read` and `actions: write` (found {held}): nothing else may be granted to the job that can delete caches")
    if not any(l.strip() == "needs: [dependency-cache]" for l in prune_body):
        problems.append(f"job `{PRUNE_JOB}` must have `needs: [dependency-cache]`: it prunes after the seed of this run is saved")
    for n, step in enumerate(steps_of(prune_body) or [], 1):
        if "github.event_name == 'push'" not in (cond_of(step) or ""):
            problems.append(f"step `{label_of(step, n)}` of job `{PRUNE_JOB}` must have `github.event_name == 'push'` in its `if:`: on any other event the job does nothing (it has no job-level `if:` that skips it, so `required checks` needs no exception), and no code runs with its token")

# Rule 19: the legs of a sharded job.
SHARDED_JOBS = {  # job: (Gradle property, the constant of CorpusSliceSpec that holds the count)
    "kotlin-corpus": ("corpus.kotlin.shard", "CI_COUNT"),
    "post-compile-corpus": ("corpus.post-compile.shard", "POST_COMPILE_CI_COUNT"),
}
processor_build = Path(__file__).resolve().parent.parent.parent / "graphql-tools-processor/build.gradle.kts"
slice_spec = Path(__file__).resolve().parent.parent.parent / "graphql-tools-processor/src/test/groovy/io/micronaut/graphql/tools/corpus/CorpusSliceSpec.groovy"
for name, (prop, constant) in SHARDED_JOBS.items():
    body = jobs.get(name)
    if body is None:
        problems.append(f"sharded job `{name}` is not a job of gradle.yml")
        continue
    listed = next((m.group(1) for l in body if (m := re.match(r"^        shard: \[([\d, ]+)\]\s*$", l))), None)
    legs = [int(x) for x in listed.split(",")] if listed else []
    count = len(legs)
    if count < 2 or legs != list(range(1, count + 1)):
        problems.append(f"job `{name}` must have `shard: [1, 2, ..., N]` (N of at least 2) in its matrix, one leg per slice counted from 1, not {legs}")
        continue
    if not any(re.match(r"^    name: .*shard \$\{\{ matrix\.shard \}\}/" + str(count) + r"\b", l) for l in body):
        problems.append(f"the name of job `{name}` must end in `shard ${{{{ matrix.shard }}}}/{count}`: the legs are told apart by it, and it must name the count of the matrix")
    run_lines = [l for l in body if re.match(r"^        run: .*\./gradlew ", l)]
    if not run_lines or not all(f"-P{prop}=${{{{ matrix.shard }}}}/{count}" in l for l in run_lines):
        problems.append(f"the Gradle command of job `{name}` must pass `-P{prop}=${{{{ matrix.shard }}}}/{count}`: without it every leg runs every case, or a leg runs a slice of a count that the matrix does not have")
    if processor_build.is_file() and f'gradleProperty("{prop}")' not in processor_build.read_text():
        problems.append(f"graphql-tools-processor/build.gradle.kts does not forward `-P{prop}` to a Test task (`providers.gradleProperty(\"{prop}\")`): the legs of job `{name}` would all run the whole corpus")
    if slice_spec.is_file():
        declared = re.findall(rf"^\s+static final int {constant} = (\d+)\s*$", slice_spec.read_text(), re.M)
        if declared != [str(count)]:
            problems.append(f"CorpusSliceSpec.{constant} is {declared}, and the matrix of job `{name}` has {count} legs: the union check must deal the cases to the same number of legs as the job runs")
    else:
        problems.append("graphql-tools-processor/.../CorpusSliceSpec.groovy is missing: it is the union check of the sharded corpus jobs")

# Rule 20: every job that runs Gradle tests lists what it ran.
EXECUTED_TEST_JOBS = ["build", "allocation", "check-library", "graphql-java-compat", "build-tools", "kotlin-corpus", "post-compile-corpus", "native"]
LISTS_PER_JOB = {"allocation": 3}  # one list per run of the task: the three legs write the same result directory, so each is moved aside and listed on its own; every other job lists once
LIST_ACTION = "./.github/actions/list-executed-tests"
MANY_LEGS = {"build", "build-tools", "kotlin-corpus", "post-compile-corpus", "native"}  # the jobs of EXECUTED_TEST_JOBS with more than one matrix leg
list_names = {}
for name in EXECUTED_TEST_JOBS:
    body = jobs.get(name)
    steps = steps_of(body) if body is not None else None
    if steps is None:
        continue
    want = LISTS_PER_JOB.get(name, 1)
    lists = [st for st in steps if any(re.match(rf"^(?:      - |        )uses: {re.escape(LIST_ACTION)}\s*$", l) for l in st)]
    if len(lists) != want:
        problems.append(f"job `{name}` runs Gradle tests and must have exactly {want} `uses: {LIST_ACTION}` step{'s' if want > 1 else ''} (it has {len(lists)}): the diff of two full runs is the proof that the same tests run")
        continue
    record = next((n for n, st in enumerate(steps) if any("steps.gate.outputs.marker" in l for l in st)), None)
    for listing in lists:
        if record is None or steps.index(listing) > record:
            problems.append(f"the list step of job `{name}` must come before the record step, which ends the job")
        if "&& !cancelled()" not in (cond_of(listing) or ""):
            problems.append(f"the list step of job `{name}` must have `!cancelled()` in its `if:`: a failed job lists what it ran too")
        artifact = next((m.group(1) for l in listing if (m := re.match(r"^          name: (.+?)\s*$", l))), "")
        if not artifact.startswith("executed-tests-"):
            problems.append(f"the list step of job `{name}` must name its artifact `executed-tests-<job and leg>`, not `{artifact}`")
        if name in MANY_LEGS and "matrix." not in artifact:
            problems.append(f"the list artifact of job `{name}` (`{artifact}`) must carry a matrix value: the legs of the job would upload one name twice")
        if artifact in list_names:
            problems.append(f"the list artifacts of jobs `{list_names[artifact]}` and `{name}` have the same name `{artifact}`")
        list_names[artifact] = name
        if want > 1 and not any(re.match(r"^          root: \S+", l) for l in listing):
            problems.append(f"each list step of job `{name}` must have a `root:` of its own (`{artifact}`): without it every list would read the results of every run")
list_action = ACTIONS / "list-executed-tests/action.yml"
if not list_action.is_file():
    problems.append("`.github/actions/list-executed-tests/action.yml` is missing: the jobs use it to list the tests they ran")
else:
    upload = next((st for st in steps_of_action(list_action.read_text().splitlines()) if any(f"uses: {UPLOAD_ARTIFACT}" in l for l in st)), None)
    if upload is None:
        problems.append(f"the list action must upload with `{UPLOAD_ARTIFACT}` (the pinned action of this file)")
    else:
        lines = [l.rstrip() for l in upload]
        for required_line in ("        overwrite: true", "      continue-on-error: true"):
            if required_line not in lines:
                problems.append(f"the upload step of the list action must have `{required_line.strip()}`: without `overwrite` a re-run of a job gets a 409 for the artifact of its first attempt, and without `continue-on-error` a failed upload turns a job that passed red")

if problems:
    for p in problems:
        print(f"::error title=check-gate::{p}")
    sys.exit(1)
print(f"check-gate: {len(jobs) - 1} gated jobs, push, pull_request and merge_group agree")
