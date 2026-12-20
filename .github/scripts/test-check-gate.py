#!/usr/bin/env python3
"""Tests check-gate.py against copies of the real workflows with one mutation each. Run by the actionlint job; needs no network and no Gradle."""
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

scripts = Path(__file__).resolve().parent
workflows = scripts.parent / "workflows"
SKIP = "(github.event.action != 'edited' || github.event.changes.base != null)"
failures = []
cases = 0


def run(mutate, action=None):
    """Runs check-gate.py on a copy of the workflows (and of the composite actions beside them) after `mutate`; `action` is (path below .github/actions, old, new) for a mutation of an action."""
    with tempfile.TemporaryDirectory() as tmp:
        copy = Path(tmp) / "workflows"
        shutil.copytree(workflows, copy)
        shutil.copytree(scripts.parent / "actions", Path(tmp) / "actions")
        if action:
            target = Path(tmp) / "actions" / action[0]
            text = target.read_text()
            if action[1] not in text:
                raise SystemExit(f"fixture: `{action[1]}` is not in {action[0]}")
            target.write_text(text.replace(action[1], action[2], 1))
        gradle = copy / "gradle.yml"
        gradle.write_text(mutate(gradle.read_text()))
        result = subprocess.run([sys.executable, str(scripts / "check-gate.py"), str(copy)], capture_output=True, text=True)
        return result.returncode, result.stdout + result.stderr


def insert_step(job, step):
    def mutate(text):
        start = text.index(f"\n  {job}:\n")
        at = text.index("\n    steps:\n", start) + len("\n    steps:\n")
        return text[:at] + step + text[at:]
    return mutate


def expect(name, mutate, passes, needle="", action=None):
    global cases
    cases += 1
    code, out = run(mutate, action)
    if (code == 0) != passes or (needle and needle not in out):
        failures.append(f"{name}: exit {code}, expected {'pass' if passes else 'failure'}{' with ' + needle if needle else ''}\n{out}")


def insert_before(job, marker, step):
    def mutate(text):
        start = text.index(f"\n  {job}:\n")
        at = text.index(marker, start)
        return text[:at] + step + text[at:]
    return mutate


expect("the real workflow passes", lambda t: t, True)


def edit_job(job, old, new):
    def mutate(text):
        start = text.index(f"\n  {job}:\n")
        found = re.search(r"\n  \S", text[start + 1:])
        end = start + 1 + found.start() if found else len(text)
        body = text[start:end]
        if old not in body:
            raise SystemExit(f"fixture: `{old}` is not in job {job}")
        return text[:start] + body.replace(old, new, 1) + text[end:]
    return mutate


SEED_IF = "    if: ${{ !cancelled() }}\n"
PR_SKIP_IF = "    if: ${{ !cancelled() && github.event_name != 'pull_request' }}\n"
REQUIRED_IF = "    if: ${{ always() && (github.event_name != 'push' || !cancelled()) }}\n"
expect("the gate with plain always() fails", edit_job("required", REQUIRED_IF, "    if: always()\n"), False, "must have exactly")
expect("the gate with !cancelled() alone fails", edit_job("required", REQUIRED_IF, "    if: ${{ !cancelled() }}\n"), False, "must have exactly")
expect("the gate without an if fails", edit_job("required", REQUIRED_IF, ""), False, "must have exactly")
expect("the gate with the condition and a second if fails", edit_job("required", REQUIRED_IF, REQUIRED_IF + "    if: always()\n"), False, "must have exactly")
expect("a job that needs the seed without any guard fails", edit_job("build", PR_SKIP_IF, ""), False, "must have exactly")
expect("a job that needs the seed with the cancelled guard only fails (it must also skip a pull request)", edit_job("build", PR_SKIP_IF, SEED_IF), False, "must have exactly")
expect("the cancelled guard with another condition fails", edit_job("build", PR_SKIP_IF, "    if: ${{ !cancelled() && always() }}\n"), False, "must have exactly")
expect("the seed job with the cancelled guard only fails", edit_job("dependency-cache", PR_SKIP_IF, SEED_IF), False, "must have exactly")
expect("the cancelled guard on a job without the seed need fails", edit_job("consumer-name-guard", "    timeout-minutes: 5\n", SEED_IF + "    timeout-minutes: 5\n"), False, "`if:`")
expect("a new step without the skip condition fails", insert_step("build", "      - run: echo new\n"), False, "must have `if:")
expect("a new named step without the skip condition fails", insert_step("docs", "      - name: New step\n        run: echo new\n"), False, "New step")
expect("only the old edited condition fails", insert_step("build", "      - run: echo new\n        if: github.event.action != 'edited'\n"), False, "must have `if:")
expect("the skip condition inline in the step line is accepted", insert_step("actionlint", f"      - if: {SKIP}\n        run: echo new\n"), True)
expect("the skip condition alone is accepted", insert_step("actionlint", f"      - run: echo new\n        if: {SKIP}\n"), True)
expect("the skip condition combined with && is accepted", insert_step("actionlint", f"      - run: echo new\n        if: {SKIP} && (failure())\n"), True)
expect("a different condition combined with && fails", insert_step("build", f"      - run: echo new\n        if: failure() && {SKIP}\n"), False, "must have `if:")
expect("a step of consumer-name-guard needs no condition", insert_step("consumer-name-guard", "      - run: echo new\n"), True)
expect("a step of required needs no condition", insert_step("required", "      - run: echo new\n"), True)


def drop_mirror_step(text):
    start = text.index("\n  required:\n")
    at = text.index("      - name: Mirror the real run", start)
    end = text.index("      - name: Fail unless every gated job succeeded", at)
    return text[:at] + text[end:]


expect("removing the mirror step from required fails", drop_mirror_step, False, "mirror-real-run.sh")

# A heavy job: its class is computed first (after the checkout) and every later step waits for it.
LIB = f"{SKIP} && steps.gate.outputs.library == 'true'"
expect("a step gated on the library class is accepted", insert_before("build", "      - name: Restore the POMs of checkPom", f"      - run: echo new\n        if: {LIB}\n"), True)
expect("a step gated on the docs class is accepted", insert_before("docs", "      - name: Upload the guide", f"      - run: echo new\n        if: {SKIP} && steps.gate.outputs.docs == 'true'\n"), True)
expect("a step with only the edit skip in a heavy job fails", insert_before("build", "      - name: Restore the POMs of checkPom", f"      - run: echo new\n        if: {SKIP}\n"), False, "steps.gate.outputs.library == 'true'")
expect("a step gated on another class fails", insert_before("check-library", "      - name: Build with Gradle", f"      - run: echo new\n        if: {SKIP} && steps.gate.outputs.docs == 'true'\n"), False, "steps.gate.outputs.librarydocs == 'true'")
expect("a class step that reads its own output fails", edit_job("build-tools", "id: gate\n        if: (github.event.action != 'edited' || github.event.changes.base != null)", "id: gate\n        if: (github.event.action != 'edited' || github.event.changes.base != null) && steps.gate.outputs.buildtools == 'true'"), False, "reads `steps.gate` in its own `if:`")
expect("a top-level || after the class fails", insert_before("check-library", "      - name: Build with Gradle", f"      - run: echo new\n        if: {SKIP} && steps.gate.outputs.librarydocs == 'true' && always() || true\n"), False, "top-level `||`")
expect("a || in parentheses after the class passes", insert_before("check-library", "      - name: Build with Gradle", f"      - run: echo new\n        if: {SKIP} && steps.gate.outputs.librarydocs == 'true' && (failure() || cancelled())\n"), True)
expect("a native step without the class fails", edit_job("native", "steps.gate.outputs.native == 'true' && (failure())", "(failure())"), False, "of job `native` must have")
expect("a native task on two default shards fails", edit_job("native", "tasks: ':test-suite-codegen-java:nativeTest ", "tasks: ':test-suite-serde:nativeTest :test-suite-codegen-java:nativeTest "), False, "built twice")
expect("two native shards of one name fail", edit_job("native", "shard: codegen", "shard: java"), False, "one job name")
expect("a native task only on the ceiling fails", edit_job("native", "tasks: ':test-suite-java:nativeTest :test-suite-java:nativeSerdeTest'\n    name", "tasks: ':test-suite-java:nativeTest :test-suite-java:nativeSerdeTest :test-suite-java:nativeOther'\n    name"), False, "on no default shard")
expect("a native shard without tasks fails", edit_job("native", "            tasks: ':test-suite-codegen-java:nativeTest :test-suite-codegen-java-bean:nativeTest :test-suite-codegen-kotlin:nativeTest'\n", ""), False, "lacks `tasks`")
expect("a default native task dropped from its shard fails", edit_job("native", " :test-suite-serde:nativeTest", ""), False, "`:test-suite-serde:nativeTest` is on no default shard")
expect("a native job that does not pass its tasks fails", edit_job("native", "          NATIVE_TASKS: ${{ matrix.tasks }}\n", ""), False, "must contain `NATIVE_TASKS")
expect("a native job name without its shard fails", edit_job("native", ", ${{ matrix.shard }})", ")"), False, "names its shard")
expect("a native matrix without include fails", edit_job("native", "        include:\n", "        other:\n"), False, "no `include:` list")
expect("a step before the class is computed fails", insert_step("check-library", "      - run: echo first\n"), False, "comes before the step that computes")
expect("a job whose class step is renamed away fails", edit_job("check-library", "python3 .github/scripts/classify-changes.py librarydocs ", "python3 .github/scripts/classify-changes.py docs "), False, "has no step that runs `classify-changes.py librarydocs`")
expect("the class step without id gate fails", edit_job("docs", "        id: gate\n", ""), False, "must have `id: gate`")
expect("a heavy job without a class step fails", edit_job("kotlin-corpus", "python3 .github/scripts/classify-changes.py library", "echo library"), False, "has no step that runs")
expect("a step of a job that is not heavy needs no class", insert_step("consumer-name-guard", "      - run: echo new\n        if: " + SKIP + "\n"), True)

# The default leg of `build` leaves the library tests to `check-library`: the two module lists must stay equal.
VAR = "LIBRARY_TESTS_OF_CHECK_LIBRARY"
CLIENT = "-x :micronaut-graphql-tools-client:"
expect("a module missing from the build exclusions fails", edit_job("build", "            -x :micronaut-graphql-tools-upload:test\n", ""), False, "missing [':micronaut-graphql-tools-upload:test']")
expect("the core floor test task left running in build fails", edit_job("build", f"            {CLIENT}testOnCoreFloor\n", ""), False, "missing [':micronaut-graphql-tools-client:testOnCoreFloor']")
expect("an extra module in the build exclusions fails", edit_job("build", f"            {CLIENT}testOnCoreFloor\n", f"            {CLIENT}testOnCoreFloor\n            -x :micronaut-graphql-tools-bom:test\n"), False, "unexpected [':micronaut-graphql-tools-bom:test']")
expect("a test-suite module in the build exclusions fails", edit_job("build", f"            {CLIENT}testOnCoreFloor\n", f"            {CLIENT}testOnCoreFloor\n            -x :test-suite-java:test\n"), False, "unexpected [':test-suite-java:test']")
expect("a duplicated build exclusion fails", edit_job("build", "            -x :micronaut-graphql-tools-upload:test\n", "            -x :micronaut-graphql-tools-upload:test\n            -x :micronaut-graphql-tools-upload:test\n"), False, "duplicates")
expect("a module added to check-library only fails", edit_job("check-library", ":micronaut-graphql-tools-gradle-plugin:check ", ":micronaut-graphql-tools-gradle-plugin:check :micronaut-graphql-tools-bom:check "), False, "missing [':micronaut-graphql-tools-bom:test']")
expect("a module dropped from check-library only fails", edit_job("check-library", ":micronaut-graphql-tools-upload:check ", ""), False, "unexpected [':micronaut-graphql-tools-upload:test']")
expect("no exclusion list in build fails", edit_job("build", f"          {VAR}: >-\n", "          UNRELATED: >-\n"), False, f"has no `{VAR}`")
expect("the exclusions on every leg fail", edit_job("build", "-Pcodegen.goldens.skip=true'", f"-Pcodegen.goldens.skip=true ${VAR}'"), False, "default leg only")
expect("the exclusions unused fail", edit_job("build", f"|| '${VAR}' }}}}", "|| '' }}"), False, "default leg only")
expect("check-library that excludes a test task fails", edit_job("check-library", "-x :micronaut-graphql-tools-processor:postCompileCorpusTest -x checkPom", "-x :micronaut-graphql-tools-processor:postCompileCorpusTest -x checkPom -x :micronaut-graphql-tools-codegen:test"), False, "excludes a test task")
expect("check-library on another leg fails", edit_job("check-library", "graphql-java: [default]", "graphql-java: [ceiling]"), False, "default graphql-java leg only")

# `allocationTest` runs in the `allocation` job, on the legs of `build`, and `build` leaves it out on every leg.
ALLOC = ":test-suite-benchmarks:allocationTest"
DEFAULT_ONLY = "${{ matrix.graphql-java != 'default' && '-Pcodegen.goldens.skip=true' || '"
expect("build that runs allocationTest as its tail fails", edit_job("build", f" -x {ALLOC} ${{{{ matrix", " ${{ matrix"), False, "on every leg")
expect("build that leaves allocationTest out on the default leg only fails", edit_job("build", f"-x {ALLOC} {DEFAULT_ONLY}", f"{DEFAULT_ONLY}-x {ALLOC} "), False, "on every leg")
expect("a workflow without the allocation job fails", lambda t: t.replace("\n  allocation:\n", "\n  allocation-renamed:\n"), False, "no `allocation` job")
expect("an allocation job that is not in required checks fails", edit_job("required", "build, allocation, ", "build, "), False, "job `allocation` is not in the `needs:`")
expect("an allocation job that runs the default leg twice and not the ceiling fails", edit_job("allocation", "-PgraphqlJavaLeg=ceiling", "-PgraphqlJavaLeg=default"), False, "differ from those of `build`")
expect("an allocation job without the ceiling run fails", edit_job("allocation", "      - name: Run the allocation tests (graphql-java ceiling)\n        if: " + SKIP + " && steps.gate.outputs.library == 'true' && !cancelled()\n        run: .github/scripts/retry-on-download-failure.sh ./gradlew " + ALLOC + " --no-daemon -PgraphqlJavaLeg=ceiling\n        env:\n          PREDICTIVE_TEST_SELECTION: 'false'\n", ""), False, "differ from those of `build`")
expect("an allocation job with a leg that build lacks fails", edit_job("allocation", "-PgraphqlJavaLeg=ceiling", "-PgraphqlJavaLeg=latest"), False, "differ from those of `build`")
expect("an allocation job with a matrix fails", edit_job("allocation", PR_SKIP_IF, PR_SKIP_IF + "    strategy:\n      matrix:\n        java: ['25']\n"), False, "has no `strategy:`")
expect("an allocation job that runs build fails", edit_job("allocation", f"./gradlew {ALLOC} --no-daemon", "./gradlew build --no-daemon"), False, "as its only task")
expect("an allocation job that excludes its task fails", edit_job("allocation", "--no-daemon -PgraphqlJavaLeg=floor", f"--no-daemon -x {ALLOC} -PgraphqlJavaLeg=floor"), False, "as its only task")
expect("an allocation run that takes its leg from a matrix fails", edit_job("allocation", "-PgraphqlJavaLeg=floor", "-PgraphqlJavaLeg=${{ matrix.graphql-java }}"), False, "exactly one literal")
expect("an allocation run without a leg fails", edit_job("allocation", " -PgraphqlJavaLeg=floor", ""), False, "exactly one literal")
expect("a step of the allocation job without its class fails", insert_before("allocation", "      - name: Run the allocation tests (graphql-java floor)", f"      - run: echo new\n        if: {SKIP}\n"), False, "steps.gate.outputs.library == 'true'")
expect("a step of the allocation job gated on the library class is accepted", insert_before("allocation", "      - name: Run the allocation tests (graphql-java floor)", f"      - run: echo new\n        if: {LIB}\n"), True)
expect("an allocation job with a plain if fails", edit_job("allocation", PR_SKIP_IF, "    if: ${{ always() }}\n"), False, "must have exactly")
expect("an allocation job that runs a second task fails", edit_job("allocation", f"./gradlew {ALLOC} --no-daemon", f"./gradlew {ALLOC} :test-suite-benchmarks:test --no-daemon"), False, "as its only task")
expect("an allocation job that updates the baselines fails", edit_job("allocation", "--no-daemon -PgraphqlJavaLeg=floor", "--no-daemon -Pallocation.update -PgraphqlJavaLeg=floor"), False, "-Pallocation.update")
expect("a checkout that keeps the git token fails", edit_job("allocation", "          persist-credentials: false\n", ""), False, "persist-credentials: false")
expect("a checkout of build that keeps the git token fails", edit_job("build", "          persist-credentials: false\n", ""), False, "job `build` must set")
NAMED_CHECKOUT = edit_job("allocation", "      - uses: actions/checkout@", "      - name: Check out\n        uses: actions/checkout@")
expect("a named checkout that keeps the git token fails", lambda t: edit_job("allocation", "          persist-credentials: false\n", "")(NAMED_CHECKOUT(t)), False, "persist-credentials: false")
expect("an allocation job that excludes its task with the long option fails", edit_job("allocation", "--no-daemon -PgraphqlJavaLeg=floor", f"--no-daemon --exclude-task {ALLOC} -PgraphqlJavaLeg=floor"), False, "as its only task")

# The push form of every gate step (rule 14): the exact wiring of the push gate script, `github.event.before` and the token only through env, and a checkout of
# two commits. Each mutation below was a passing change under the line-presence form of the rule, so each one is run on every gate.
BEFORE_ENV = "          BEFORE: ${{ github.event.before }}\n"
TOKEN_ENV = "          GH_TOKEN: ${{ github.token }}\n"
CALL = 'if [ "$EVENT" = push ] && [ "$(.github/scripts/push-gate.sh)" = --push ]; then\n'
IN_A_ROW = "does not have these lines in a row"
# Every job with an `id: gate` step: the heavy jobs of HEAVY_CLASSES in check-gate.py and compile-time-budget.
GATE_JOBS = ("build", "allocation", "check-library", "graphql-java-compat", "build-tools", "kotlin-corpus", "post-compile-corpus", "compile-time-budget", "native", "native-groovy-smoke", "docs")
for gate_job in GATE_JOBS:
    expect(f"{gate_job}: a gate without the BEFORE env fails", edit_job(gate_job, BEFORE_ENV, ""), False, "`BEFORE: ${{ github.event.before }}` in its `env:`")
    expect(f"{gate_job}: a gate without the GH_TOKEN env fails", edit_job(gate_job, TOKEN_ENV, ""), False, "`GH_TOKEN: ${{ github.token }}` in its `env:`")
    expect(f"{gate_job}: an unconditional flags=(--push) fails", edit_job(gate_job, "          " + CALL + "            flags=(--push)\n          fi\n", "          flags=(--push)\n"), False, IN_A_ROW)
    expect(f"{gate_job}: -ge 0 instead of -gt 0 fails", edit_job(gate_job, '"${#flags[@]}" -gt 0', '"${#flags[@]}" -ge 0'), False, IN_A_ROW)
    expect(f"{gate_job}: a gate that drops the push event test fails", edit_job(gate_job, '[ "$EVENT" = push ] && [ "$(.github', '[ "$(.github'), False, IN_A_ROW)
    expect(f"{gate_job}: a gate that drops the script call fails", edit_job(gate_job, '[ "$(.github/scripts/push-gate.sh)" = --push ]', '[ -n "$BEFORE" ]'), False, IN_A_ROW)
    expect(f"{gate_job}: a gate that no longer compares the script answer fails", edit_job(gate_job, '[ "$(.github/scripts/push-gate.sh)" = --push ]', '[ -n "$(.github/scripts/push-gate.sh)" ]'), False, IN_A_ROW)
    expect(f"{gate_job}: a gate that never passes --push fails", edit_job(gate_job, "            flags=(--push)\n", "            flags=()\n"), False, IN_A_ROW)
    classify_if = 'if [ "$EVENT" = pull_request ] || [ "${#flags[@]}" -gt 0 ]; then' if gate_job == "docs" else 'if [ "${#flags[@]}" -gt 0 ]; then'
    expect(f"{gate_job}: a gate that sets flags a second time fails", edit_job(gate_job, "          fi\n          " + classify_if, "          fi\n          flags+=(--push)\n          " + classify_if), False, "assigns `flags`")
    expect(f"{gate_job}: a gate whose classifier gets no flags fails", edit_job(gate_job, ' "${flags[@]}")', ")"), False, "does not pass")
    expect(f"{gate_job}: a gate whose diff drops --no-renames fails", edit_job(gate_job, "git diff --name-only --no-renames HEAD^1 HEAD", "git diff --name-only HEAD^1 HEAD"), False, "--no-renames")
    expect(f"{gate_job}: a checkout of one commit fails", edit_job(gate_job, "fetch-depth: 2", "fetch-depth: 1"), False, "fetch-depth: 2")
expect("a gate step in a job that GATE_CLASSES does not list fails", insert_step("consumer-name-guard", "      - run: echo gate\n        id: gate\n        if: " + SKIP + "\n"), False, "is in neither HEAVY_CLASSES nor GATE_CLASSES")
expect("github.event.before inline in the script fails", edit_job("docs", 'if [ "$EVENT" = push ]', 'if [ "${{ github.event.before }}" = x ] || [ "$EVENT" = push ]'), False, "outside `env:`")
expect("the token inline in the script fails", edit_job("docs", "          docs=true\n", "          docs=true\n          echo ${{ github.token }}\n"), False, "outside `env:`")
expect("a comment may name github.event.before", edit_job("docs", "          docs=true\n", "          # github.event.before is read through env\n          docs=true\n"), True)
expect("a comment between the wiring lines is accepted", edit_job("docs", "          flags=()\n", "          flags=()\n          # the parent must be green\n"), True)
# The branches of `push` and `pull_request` are exactly the protected line branches (LINE_BRANCHES of check-gate.py), never a pattern: a pull request into a branch that nobody
# protects runs the workflow of its merge ref. Each mutation changes ONE of the two lists (the first `- '1.0.x'` is the push one, the second the pull_request one).
LIST = "      - '1.0.x'\n      - '2.0.x'\n"


def edit_branches(event, new):
    def mutate(text):
        at = text.index(LIST)
        if event == "pull_request":
            at = text.index(LIST, at + 1)
        return text[:at] + new + text[at + len(LIST):]
    return mutate


def drop_branches_key(event):
    """The same text with the `branches:` key of the event removed together with its list."""
    def mutate(text):
        keyed = "    branches:\n" + LIST
        at = text.index(keyed)
        if event == "pull_request":
            at = text.index(keyed, at + 1)
        return text[:at] + text[at + len(keyed):]
    return mutate


for event in ("push", "pull_request"):
    expect(f"{event}: the reverse order of the line branches passes", edit_branches(event, "      - '2.0.x'\n      - '1.0.x'\n"), True)
    expect(f"{event}: a pattern for the line branches fails", edit_branches(event, "      - '[1-9]+.[0-9]+.x'\n"), False, "are patterns")
    expect(f"{event}: a star pattern fails", edit_branches(event, LIST + "      - '*.*.x'\n"), False, "are patterns")
    expect(f"{event}: a double star fails", edit_branches(event, "      - '**'\n"), False, "are patterns")
    expect(f"{event}: a missing 2.0.x fails", edit_branches(event, "      - '1.0.x'\n"), False, "miss ['2.0.x']")
    expect(f"{event}: a missing 1.0.x fails", edit_branches(event, "      - '2.0.x'\n"), False, "miss ['1.0.x']")
    expect(f"{event}: an extra, unprotected branch fails", edit_branches(event, LIST + "      - '3.0.x'\n"), False, "no protected line branch")
    expect(f"{event}: a feature branch fails", edit_branches(event, LIST + "      - 'feat/x'\n"), False, "no protected line branch")
    expect(f"{event}: a branch listed twice fails", edit_branches(event, LIST + "      - '1.0.x'\n"), False, "twice")
    expect(f"{event}: an inline list of the same branches passes", edit_branches(event, "      - '1.0.x'\n      - \"2.0.x\"\n"), True)
    expect(f"{event}: an empty list fails", edit_branches(event, ""), False, "miss ['1.0.x', '2.0.x']")
    expect(f"{event}: no branches key (every branch) fails", drop_branches_key(event), False, "no `branches:` list")
expect("a workflow without actions: read fails", lambda t: t.replace("  contents: read\n  actions: read\n", "  contents: read\n", 1), False, "`actions: read`")

# The tested-tree skip (rule 15): the marker of the job and leg, the one push-only call of tested-tree.sh and the record step that ends the job. As above, each mutation
# is run on every gate, and each one is a change that a looser rule (line presence) would have let through.
TREE_JOBS = {"build": ("library", "library"), "allocation": ("library", "library"), "check-library": ("library", "librarydocs"), "graphql-java-compat": ("library", "library"), "build-tools": ("buildtools", "buildtools"),
             "kotlin-corpus": ("library", "library"), "post-compile-corpus": ("library", "library"), "compile-time-budget": ("run", "run"), "native": ("native", "native"),
             "native-groovy-smoke": ("native", "native"), "docs": ("docs", "docs")}
LOOKUP = 'if [ "$EVENT" = push ] && [ "$@VAR@" = true ] && [ "$(.github/scripts/tested-tree.sh "$marker")" = tested ]; then\n'
MARKER_LINE = 'marker="tested-${tree}-${JOB}-$(printf \'%s\' "$MATRIX" | sha256sum | cut -c1-12)"\n'
RECORD_NAME = "          name: ${{ steps.gate.outputs.marker }}\n"
RECORD_TAIL = " && success() && github.event_name != 'pull_request'\n"   # the record step is never written by a pull request run
ECHO_MARKER = '          echo "marker=$marker" >> "$GITHUB_OUTPUT"\n'


def compose(*mutations):
    def mutate(text):
        for one in mutations:
            text = one(text)
        return text
    return mutate


def append_to_job(job, step):
    def mutate(text):
        start = text.index(f"\n  {job}:\n")
        found = re.search(r"\n  \S", text[start + 1:])
        end = start + 1 + found.start() if found else len(text)
        body = text[start:end]
        stripped = body.rstrip("\n")
        return text[:start] + stripped + "\n" + step + "\n" * (len(body) - len(stripped) - 1) + text[end:]
    return mutate


for job, (var, out) in TREE_JOBS.items():
    lookup = LOOKUP.replace("@VAR@", var)
    expect(f"{job}: a gate without the JOB env fails", edit_job(job, "          JOB: ${{ github.job }}\n", ""), False, "`JOB: ${{ github.job }}` in its `env:`")
    expect(f"{job}: a gate without the MATRIX env fails", edit_job(job, "          MATRIX: ${{ toJSON(matrix) }}\n", ""), False, "`MATRIX: ${{ toJSON(matrix) }}` in its `env:`")
    expect(f"{job}: a marker with a shorter hash fails", edit_job(job, "cut -c1-12", "cut -c1-6"), False, "does not compute the marker")
    expect(f"{job}: a marker without the job id fails", edit_job(job, "-${JOB}-", "-"), False, "does not compute the marker")
    expect(f"{job}: a marker of the commit instead of the tree fails", edit_job(job, "git rev-parse 'HEAD^{tree}'", "git rev-parse HEAD"), False, "does not compute the marker")
    expect(f"{job}: a marker that hashes no matrix fails", edit_job(job, '"$MATRIX" | sha256sum', '"$JOB" | sha256sum'), False, "does not compute the marker")
    expect(f"{job}: a gate that writes no record file fails", edit_job(job, '          printf \'%s\\n\' "$tree" > "$RUNNER_TEMP/tested-tree"\n', ""), False, "does not compute the marker")
    expect(f"{job}: a gate that does not output the marker fails", edit_job(job, ECHO_MARKER, ""), False, "must write the marker")
    expect(f"{job}: a lookup that also runs on a pull request fails", edit_job(job, '[ "$EVENT" = push ] && [ "$' + var + '" = true ] && [ "$(.github/scripts/tested-tree', '[ "$' + var + '" = true ] && [ "$(.github/scripts/tested-tree'), False, "does not call tested-tree.sh")
    expect(f"{job}: a lookup that skips a class that is already false fails", edit_job(job, '&& [ "$' + var + '" = true ] && [ "$(.github/scripts/tested-tree', '&& [ "$(.github/scripts/tested-tree'), False, "does not call tested-tree.sh")
    expect(f"{job}: a lookup that does not compare its answer fails", edit_job(job, '"$(.github/scripts/tested-tree.sh "$marker")" = tested', '-n "$(.github/scripts/tested-tree.sh "$marker")"'), False, "does not call tested-tree.sh")
    after_lookup = "          echo"  # the class output follows the lookup
    expect(f"{job}: a lookup that sets the class to true fails", edit_job(job, f"            {var}=false\n          fi\n{after_lookup}", f"            {var}=true\n          fi\n{after_lookup}"), False, "does not call tested-tree.sh")
    expect(f"{job}: a lookup that does not pass the marker fails", edit_job(job, 'tested-tree.sh "$marker")', 'tested-tree.sh)'), False, "does not call tested-tree.sh")
    expect(f"{job}: a second call outside the push condition fails", edit_job(job, f'          echo "{out}=', '          .github/scripts/tested-tree.sh "$marker"\n' + f'          echo "{out}='), False, "outside the push condition")
    moved = compose(edit_job(job, "          " + lookup + f"            {var}=false\n          fi\n", ""), edit_job(job, ECHO_MARKER, ECHO_MARKER + "          " + lookup + f"            {var}=false\n          fi\n"))
    expect(f"{job}: a lookup after the class is written fails", moved, False, "after the classification")
    expect(f"{job}: a record step that is not gated on success fails", edit_job(job, RECORD_TAIL, " && github.event_name != 'pull_request'\n"), False, "must have `if:")
    expect(f"{job}: a record step gated on failure fails", edit_job(job, RECORD_TAIL, " && failure() && github.event_name != 'pull_request'\n"), False, "must have `if:")
    expect(f"{job}: a record step without the class fails", edit_job(job, f" && steps.gate.outputs.{out} == 'true'{RECORD_TAIL}", RECORD_TAIL), False, "must have `if:")
    expect(f"{job}: a record step that a pull request run writes fails", edit_job(job, RECORD_TAIL, " && success()\n"), False, "must have `if:")
    expect(f"{job}: a record step for a push only fails", edit_job(job, RECORD_TAIL, " && success() && github.event_name == 'push'\n"), False, "must have `if:")
    expect(f"{job}: a record step that a top-level || lets through fails", edit_job(job, RECORD_TAIL, " && success() && github.event_name != 'pull_request' || always()\n"), False, "must have `if:")
    expect(f"{job}: a record step named by something else fails", edit_job(job, RECORD_NAME, "          name: tested\n"), False, "must end with exactly one step that records the marker")
    expect(f"{job}: a record step with the wrong path fails", edit_job(job, "          path: ${{ runner.temp }}/tested-tree\n", "          path: build/\n"), False, "must have `path: ${{ runner.temp }}/tested-tree`")
    expect(f"{job}: a record step that keeps the file for 90 days fails", edit_job(job, "          retention-days: 7\n          overwrite: true", "          retention-days: 90\n          overwrite: true"), False, "must have `retention-days: 7`")
    expect(f"{job}: a record step without overwrite fails", edit_job(job, "          overwrite: true\n", ""), False, "must have `overwrite: true`")
    expect(f"{job}: a record step that does not overwrite fails", edit_job(job, "          overwrite: true\n", "          overwrite: false\n"), False, "must have `overwrite: true`")
    expect(f"{job}: a record step without if-no-files-found fails", edit_job(job, "          overwrite: true\n          if-no-files-found: error\n", "          overwrite: true\n"), False, "must have `if-no-files-found: error`")
    expect(f"{job}: a record step that ignores a missing file fails", edit_job(job, "          overwrite: true\n          if-no-files-found: error\n", "          overwrite: true\n          if-no-files-found: ignore\n"), False, "must have `if-no-files-found: error`")
    expect(f"{job}: a record step that can fail the job fails", edit_job(job, "        continue-on-error: true\n", ""), False, "must have `continue-on-error: true`")
    expect(f"{job}: a record step with continue-on-error false fails", edit_job(job, "        continue-on-error: true\n", "        continue-on-error: false\n"), False, "must have `continue-on-error: true`")
    expect(f"{job}: a record step of an unpinned action fails", edit_job(job, "        uses: actions/upload-artifact@cf430e030ddbb5b0abf93d22962f4752f3646cd9 # v7.0.2\n        with:\n" + RECORD_NAME, "        uses: actions/upload-artifact@v7\n        with:\n" + RECORD_NAME), False, "must use `actions/upload-artifact@cf430e")
    expect(f"{job}: a step after the record step fails", append_to_job(job, f"      - run: echo after\n        if: {SKIP}\n"), False, "must end with exactly one step that records the marker")
    expect(f"{job}: toJSON(matrix) inline in a script fails", edit_job(job, "          tree=$(git", "          echo '${{ toJSON(matrix) }}'\n          tree=$(git"), False, "outside `env:`")
expect("toJSON(matrix) inline in run of another job fails", insert_step("actionlint", f"      - run: echo '${{{{ toJSON(matrix) }}}}'\n        if: {SKIP}\n"), False, "inline in `run:`")
expect("github.token inline in run of another job fails", insert_step("actionlint", f"      - run: echo ${{{{ github.token }}}}\n        if: {SKIP}\n"), False, "inline in `run:`")
expect("github.token inline in a run block of another job fails", insert_step("actionlint", f"      - run: |\n          echo ${{{{ github.token }}}}\n        if: {SKIP}\n"), False, "inline in `run:`")
expect("toJSON(matrix) in an env of another job is accepted", insert_step("actionlint", f"      - run: echo ok\n        if: {SKIP}\n        env:\n          M: ${{{{ toJSON(matrix) }}}}\n"), True)
expect("a call of tested-tree.sh outside a gate fails", insert_step("actionlint", f"      - run: .github/scripts/tested-tree.sh x\n        if: {SKIP}\n"), False, "nowhere else")
expect("a comment that names tested-tree.sh is accepted", edit_job("docs", "          docs=true\n", "          # .github/scripts/tested-tree.sh is asked below\n          docs=true\n"), True)

# The light pull request run (rule 13). A job of PR_SKIPPED (the seed job and the heavy jobs) is skipped on a pull request by its job-level `if:`, and `required` accepts that skip
# for those jobs on a pull request only. `fast-check` works on a pull request and nowhere else. The mutations are run on every job of the list they concern.
PR_SKIPPED_JOBS = {job: out for job, (out, _) in TREE_JOBS.items() if job != "docs"}   # heavy job -> the variable of its gate step
PR_ENV = "          PR_LIGHT: ${{ github.event_name == 'pull_request' }}\n"
SKIPPED_LIST = ["dependency-cache"] + list(PR_SKIPPED_JOBS)
RUNS_ON_PR = ["docs", "actionlint", "consumer-name-guard", "fast-check", "prune-caches"]
ALL_JOBS = SKIPPED_LIST + RUNS_ON_PR
EXACT = "must have exactly"


def drop_need(job):
    def mutate(text):
        at = text.index("    needs: [", text.index("\n  required:\n")) + len("    needs: [")
        end = text.index("]\n", at)
        names = [n.strip() for n in text[at:end].split(",")]
        names.remove(job)
        return text[:at] + ", ".join(names) + text[end:]
    return mutate


gradle_source = (workflows / "gradle.yml").read_text()
for job in SKIPPED_LIST:
    expect(f"{job}: a job without the pull request skip fails", edit_job(job, PR_SKIP_IF, ""), False, EXACT)
    for variant in ("${{ !cancelled() }}", "${{ !cancelled() && github.event_name == 'pull_request' }}", "${{ !cancelled() && github.event_name != 'push' }}",
                    "${{ !cancelled() && github.event_name != 'merge_group' }}", "${{ !cancelled() && github.event_name != 'workflow_dispatch' }}",
                    "${{ github.event_name != 'pull_request' }}", "${{ !cancelled() && github.event_name != 'pull_request' || always() }}",
                    "${{ !cancelled() && github.event_name != 'pull_request' && true }}", "${{ always() && github.event_name != 'pull_request' }}", "${{ github.event_name == 'push' }}",
                    "${{ !cancelled() && github.event_name == 'push' }}", "${{ !cancelled() && (github.event_name != 'pull_request' || github.event_name == 'pull_request') }}", "false"):
        expect(f"{job}: a job-level if of `{variant}` fails", edit_job(job, PR_SKIP_IF, f"    if: {variant}\n"), False, EXACT)
    expect(f"{job}: a second job-level if fails", edit_job(job, PR_SKIP_IF, PR_SKIP_IF + "    if: always()\n"), False, EXACT)
    expect(f"{job}: a job-level if that is skipped on a pull request and on a push too fails", edit_job(job, PR_SKIP_IF, "    if: ${{ !cancelled() && github.event_name == 'merge_group' }}\n"), False, EXACT)
    expect(f"{job}: a job that is not in the needs of required fails", lambda text, job=job: drop_need(job)(text), False, f"job `{job}` is not in the `needs:` of `required`")
for job in PR_SKIPPED_JOBS:
    expect(f"{job}: PR_LIGHT in the job fails", edit_job(job, "          EVENT: ${{ github.event_name }}\n", "          EVENT: ${{ github.event_name }}\n" + PR_ENV), False, "names `PR_LIGHT`")
    expect(f"{job}: PR_LIGHT read in a later step fails", insert_before(job, "      - name: Upload test reports" if job not in ("build-tools", "native-groovy-smoke", "compile-time-budget", "native") else "      # Last step", f"      - run: echo $PR_LIGHT\n        if: {SKIP}\n        env:\n          PR_LIGHT: ${{{{ github.event_name == 'pull_request' }}}}\n"), False, "names `PR_LIGHT`")
    expect(f"{job}: a gate that classifies a pull request fails", edit_job(job, 'if [ "${#flags[@]}" -gt 0 ]; then\n            if changed', 'if [ "$EVENT" = pull_request ] || [ "${#flags[@]}" -gt 0 ]; then\n            if changed'), False, "pull_request")
    expect(f"{job}: a gate that names pull_request elsewhere fails", edit_job(job, "          flags=()\n", "          flags=()\n          [ \"$EVENT\" = pull_request ] && true\n"), False, "names `pull_request`")

# A job that works on a pull request has no job-level `if:`, and a new job is on a list.
for job in RUNS_ON_PR:
    expect(f"{job}: the pull request skip on a job that works on a pull request fails", edit_job(job, "    runs-on: ubuntu-latest\n", "    runs-on: ubuntu-latest\n" + PR_SKIP_IF), False, EXACT if job in ("docs", "prune-caches") else "has an `if:`")   # `docs` needs the seed, so rule 2 asks for its guard
    expect(f"{job}: a job-level if on a job that works on a pull request fails", edit_job(job, "    runs-on: ubuntu-latest\n", "    runs-on: ubuntu-latest\n    if: ${{ always() }}\n"), False, EXACT if job in ("docs", "prune-caches") else "has an `if:`")
    expect(f"{job}: a job that is not in the needs of required fails", lambda text, job=job: drop_need(job)(text), False, f"job `{job}` is not in the `needs:` of `required`")
expect("required: the pull request skip on `required` fails", edit_job("required", REQUIRED_IF, PR_SKIP_IF), False, "must have exactly")
NEW_JOB = "\n  extra:\n    runs-on: ubuntu-latest\n%s    steps:\n      - run: echo extra\n        if: " + SKIP + "\n\n  required:\n"
for label, extra_if in (("with no if", ""), ("with the pull request skip", PR_SKIP_IF), ("with the cancelled guard", SEED_IF)):
    expect(f"a new job on no list {label} fails", lambda text, extra_if=extra_if: text.replace("\n  required:\n", NEW_JOB % extra_if, 1).replace("consumer-name-guard]", "consumer-name-guard, extra]", 1), False, "is on no list")
expect("a new job that skips a pull request on its own steps and is on no list fails", lambda text: text.replace("\n  required:\n", NEW_JOB % "", 1).replace("consumer-name-guard]", "consumer-name-guard, extra]", 1), False, "is on no list")
expect("a listed job that is renamed fails", lambda text: text.replace("\n  fast-check:\n", "\n  fast-checks:\n", 1).replace("dependency-cache, fast-check,", "dependency-cache, fast-checks,"), False, "is on no list")
expect("a listed job that is missing fails", lambda text: text.replace("\n  fast-check:\n", "\n  fast-checks:\n", 1).replace("dependency-cache, fast-check,", "dependency-cache, fast-checks,"), False, "has no such job")

# The verdict of `required` (rule 13): `skipped` is a success for the jobs of PR_SKIPPED on a pull request, and a failure for every job on every other event.
env_line = re.search(r"^ +SKIPPED_ON_PR: .*$", gradle_source, re.M).group(0)
jq_line = next(l for l in gradle_source.splitlines() if l.lstrip().startswith("not_success=$(echo"))
expect("required: no SKIPPED_ON_PR env fails", edit_job("required", env_line + "\n", ""), False, "SKIPPED_ON_PR")
expect("required: the list without a heavy job fails", edit_job("required", '"build",', ""), False, "SKIPPED_ON_PR")
expect("required: the list without the seed job fails", edit_job("required", '"dependency-cache",', ""), False, "SKIPPED_ON_PR")
for extra_job in ("docs", "actionlint", "consumer-name-guard", "fast-check", "required"):
    expect(f"required: the list with {extra_job} fails", edit_job("required", '"dependency-cache",', f'"dependency-cache","{extra_job}",'), False, "SKIPPED_ON_PR")
expect("required: the list on every event fails", edit_job("required", "github.event_name == 'pull_request' && '[", "github.event_name != '' && '["), False, "SKIPPED_ON_PR")
expect("required: the list on every event but a pull request fails", edit_job("required", "github.event_name == 'pull_request' && '[", "github.event_name != 'pull_request' && '["), False, "SKIPPED_ON_PR")
expect("required: the list in the merge queue fails", edit_job("required", "github.event_name == 'pull_request' && '[", "github.event_name == 'merge_group' && '["), False, "SKIPPED_ON_PR")
expect("required: a list that is also read on a push fails", edit_job("required", "&& '[", "|| github.event_name == 'push' && '["), False, "SKIPPED_ON_PR")
expect("required: a fixed list with no event fails", edit_job("required", env_line, re.sub(r"\$\{\{ .*?&& ('\[.*?\]') \|\| '\[\]' \}\}", r"\1", env_line)), False, "SKIPPED_ON_PR")
expect("required: an empty list on a pull request fails", edit_job("required", "|| '[]' }}", "|| '[\"build\"]' }}"), False, "SKIPPED_ON_PR")
expect("required: a jq that accepts every skipped job fails", edit_job("required", ' and (.value.result != "skipped" or (.key | IN($skipped[]) | not))', ""), False, "must contain this line")
expect("required: a jq that accepts skipped for every key but the list fails", edit_job("required", "IN($skipped[]) | not", "IN($skipped[])"), False, "must contain this line")
expect("required: a jq that ignores the list fails", edit_job("required", '(.key | IN($skipped[]) | not)', "false"), False, "must contain this line")
expect("required: a jq that accepts every skipped job on a pull request fails", edit_job("required", '.value.result != "skipped" or (.key | IN($skipped[]) | not)', '.value.result != "skipped" or ($ENV.GITHUB_EVENT_NAME == "pull_request" | not)'), False, "must contain this line")
expect("required: a second line that accepts skipped fails", edit_job("required", "          if [ -n \"$not_success\" ]; then\n", "          not_success=$(echo \"$not_success\" | grep -v '=skipped')\n          if [ -n \"$not_success\" ]; then\n"), False, "names `skipped`")
expect("required: a step that renames skipped to success fails", edit_job("required", "          if [ -n \"$not_success\" ]; then\n", "          NEEDS=$(echo \"$NEEDS\" | sed 's/skipped/success/')\n          if [ -n \"$not_success\" ]; then\n"), False, "names `skipped`")
expect("required: a job that is cancelled on a pull request still fails the needs list (a missing seed need)", drop_need("dependency-cache"), False, "not in the `needs:`")


# The verdict cannot be blunted. The first group is the mutants of the review of the light pull request run (a step flag, a rewritten or an early exit of the script, a gate or a condition that
# skips on the merge queue, an emptied `NEEDS`, a condition on the verdict step), then the variants that the same rule has to refuse.
VERDICT = "      - name: Fail unless every gated job succeeded\n"
VERDICT_IF = "          if [ -n \"$not_success\" ]; then\n"
FAST_STEP = "      - name: Compile everything and run the fast checks\n"
expect("verdict: the real needs line passes", lambda t: t, True)
expect("verdict: NEEDS emptied fails", edit_job("required", "NEEDS: ${{ toJSON(needs) }}", "NEEDS: '{}'"), False, "must have `NEEDS: ${{ toJSON(needs) }}`")
expect("verdict: NEEDS of another job fails", edit_job("required", "NEEDS: ${{ toJSON(needs) }}", "NEEDS: ${{ toJSON(needs.docs) }}"), False, "must have `NEEDS: ${{ toJSON(needs) }}`")
expect("verdict: no NEEDS line fails", edit_job("required", "          NEEDS: ${{ toJSON(needs) }}\n", ""), False, "must have `NEEDS: ${{ toJSON(needs) }}`")
expect("verdict: continue-on-error on the step fails", edit_job("required", VERDICT, VERDICT + "        continue-on-error: true\n"), False, "has `continue-on-error:`")
expect("verdict: continue-on-error false on the step fails", edit_job("required", VERDICT, VERDICT + "        continue-on-error: false\n"), False, "has `continue-on-error:`")
expect("verdict: an if on the step fails", edit_job("required", VERDICT, VERDICT + "        if: github.event_name == 'pull_request'\n"), False, "has `if:`")
expect("verdict: an if that is always true fails", edit_job("required", VERDICT, VERDICT + "        if: ${{ always() }}\n"), False, "has `if:`")
expect("verdict: an if on the first line of the step fails", edit_job("required", VERDICT, "      - if: ${{ true }}\n        name: Fail unless every gated job succeeded\n"), False, "has `if:`")
expect("verdict: a shell of the step fails", edit_job("required", VERDICT, VERDICT + "        shell: bash {0}\n"), False, "has `shell:`")
expect("verdict: a working directory fails", edit_job("required", VERDICT, VERDICT + "        working-directory: /tmp\n"), False, "has `working-directory:`")
expect("verdict: a timeout on the step fails", edit_job("required", VERDICT, VERDICT + "        timeout-minutes: 1\n"), False, "has `timeout-minutes:`")
expect("verdict: a second step of that name fails", edit_job("required", VERDICT, VERDICT + "        run: 'true'\n" + VERDICT), False, "exactly one step named")
expect("verdict: the step renamed fails", edit_job("required", VERDICT, "      - name: Check the gated jobs\n"), False, "exactly one step named")
expect("verdict: an extra env variable fails", edit_job("required", "          NEEDS: ${{ toJSON(needs) }}\n", "          NEEDS: ${{ toJSON(needs) }}\n          EXTRA: x\n"), False, "has the env")
expect("verdict: an event variable in the env fails", edit_job("required", "          NEEDS: ${{ toJSON(needs) }}\n", "          NEEDS: ${{ toJSON(needs) }}\n          EVENT: ${{ github.event_name }}\n"), False, "names an event")
expect("verdict: the script emptied of the check (not_success=) fails", edit_job("required", VERDICT_IF, "          not_success=\n" + VERDICT_IF), False, "must be exactly the lines of `VERDICT_SCRIPT`")
expect("verdict: an early exit 0 on the merge queue fails", edit_job("required", VERDICT_IF, "          [ \"$GITHUB_EVENT_NAME\" = merge_group ] && exit 0\n" + VERDICT_IF), False, "names an event")
expect("verdict: an early exit 0 on the merge queue fails the script pin too", edit_job("required", VERDICT_IF, "          [ \"$GITHUB_EVENT_NAME\" = merge_group ] && exit 0\n" + VERDICT_IF), False, "`VERDICT_SCRIPT`")
expect("verdict: an exit 0 on no event fails", edit_job("required", VERDICT_IF, "          exit 0\n" + VERDICT_IF), False, "`VERDICT_SCRIPT`")
expect("verdict: an exit 0 at the end fails", edit_job("required", "            exit 1\n          fi\n", "            exit 1\n          fi\n          exit 0\n"), False, "`VERDICT_SCRIPT`")
expect("verdict: a failure that is swallowed fails", edit_job("required", "            exit 1\n", "            exit 0\n"), False, "`VERDICT_SCRIPT`")
expect("verdict: a rewrite of not_success before the check fails", edit_job("required", VERDICT_IF, "          not_success=${not_success:-}\n" + VERDICT_IF), False, "`VERDICT_SCRIPT`")
expect("verdict: a set +e before the check fails", edit_job("required", VERDICT_IF, "          set +e\n" + VERDICT_IF), False, "`VERDICT_SCRIPT`")
expect("verdict: an event name in a comment of the script passes", edit_job("required", VERDICT_IF, "          # on merge_group the same verdict holds\n" + VERDICT_IF), True)
expect("a gate that skips on the merge queue fails", edit_job("build", "          library=true\n", "          library=true\n          [ \"$EVENT\" = merge_group ] && library=false\n"), False, "names `merge_group`")
expect("a step condition that skips on the merge queue fails", edit_job("build", "steps.gate.outputs.library == 'true'\n", "steps.gate.outputs.library == 'true' && github.event_name != 'merge_group'\n"), False, "names `merge_group`")
expect("a comment that names merge_group passes", insert_before("build", "      - uses: ./.github/actions/setup-build\n", "      # the merge_group run is the full matrix\n"), True)
expect("continue-on-error on the fast check step fails", edit_job("fast-check", FAST_STEP, FAST_STEP + "        continue-on-error: true\n"), False, "of job `fast-check` has `continue-on-error:`")
expect("continue-on-error on a work step of a heavy job fails", edit_job("build", "      - name: Build with Gradle\n", "      - name: Build with Gradle\n        continue-on-error: true\n"), False, "of job `build` has `continue-on-error:`")
expect("continue-on-error on a step of actionlint fails", insert_step("actionlint", "      - name: Lint again\n        continue-on-error: true\n        if: " + SKIP + "\n        run: 'true'\n"), False, "of job `actionlint` has `continue-on-error:`")
expect("continue-on-error on a step of docs fails", insert_step("docs", "      - name: Check again\n        continue-on-error: true\n        if: " + SKIP + "\n        run: 'true'\n"), False, "of job `docs` has `continue-on-error:`")
expect("continue-on-error on the mirror step of required fails", edit_job("required", "      - name: Mirror the real run on a title or body edit\n", "      - name: Mirror the real run on a title or body edit\n        continue-on-error: true\n"), False, "of job `required` has `continue-on-error:`")
expect("continue-on-error on a seed step in another job fails", insert_step("docs", "      - name: Save the POMs of checkPom\n        continue-on-error: true\n        if: " + SKIP + "\n        run: 'true'\n"), False, "of job `docs` has `continue-on-error:`")
expect("continue-on-error on a step named like a record step in required fails", insert_step("required", "      - name: Record that this tree passed\n        continue-on-error: true\n        run: 'true'\n"), False, "of job `required` has `continue-on-error:`")


def skipped_on_pr(text, event):
    """The value of `SKIPPED_ON_PR` for an event, as the runner evaluates `${{ github.event_name == 'pull_request' && '[...]' || '[]' }}`."""
    m = re.search(r"^ +SKIPPED_ON_PR: \$\{\{ github\.event_name == 'pull_request' && '(\[.*?\])' \|\| '\[\]' \}\}$", text, re.M)
    return None if m is None else (m.group(1) if event == "pull_request" else "[]")


def verdict_script(text):
    start = text.index("      - name: Fail unless every gated job succeeded")
    run_at = text.index("        run: |\n", start)
    script = []
    for l in text[run_at:].split("\n")[1:]:
        if l.strip() and not l.startswith("          "):
            break
        script.append(l[10:])
    return "\n".join(script) + "\n"


def verdict(text, event, results):
    needs = {job: {"result": results.get(job, "success"), "outputs": {}} for job in re.search(r"    needs: \[(.*?)\]\n", text[text.index("\n  required:\n"):]).group(1).replace(" ", "").split(",")}
    env = {**os.environ, "NEEDS": json.dumps(needs), "SKIPPED_ON_PR": skipped_on_pr(text, event) or ""}
    return subprocess.run(["bash", "-e", "-c", verdict_script(text)], env=env, capture_output=True, text=True).returncode


def verdict_failures(text):
    """What the `required` verdict step does wrong for `text`: one line per scenario whose exit status is not the documented one (the empty list for the real file)."""
    wrong = []
    listed = json.loads(skipped_on_pr(text, "pull_request") or "[]")
    for event in ("pull_request", "merge_group", "push", "workflow_dispatch"):
        if json.loads(skipped_on_pr(text, event) or "[]") != (listed if event == "pull_request" else []):
            wrong.append(f"the list of skips is not empty on {event}")
        if verdict(text, event, {}) != 0:
            wrong.append(f"required on {event}: every job green must pass")
        for job in ALL_JOBS:
            for result in ("failure", "cancelled", "skipped"):
                code = verdict(text, event, {job: result})
                accepted = (result == "skipped" and event == "pull_request" and job in SKIPPED_LIST) or (job == "dependency-cache" and result in ("failure", "cancelled"))
                if (code == 0) != accepted:
                    wrong.append(f"required on {event} with {job}={result}: exit {code}, expected {'pass' if accepted else 'failure'}")
        every_skip = {job: "skipped" for job in SKIPPED_LIST}
        want = 0 if event == "pull_request" else 1
        if verdict(text, event, every_skip) != want:
            wrong.append(f"required on {event} with every job of PR_SKIPPED skipped: expected exit {want}")
        for job in RUNS_ON_PR:
            if verdict(text, event, {**every_skip, job: "skipped"}) == 0:
                wrong.append(f"required on {event} passes with {job} skipped")
        if verdict(text, event, {**every_skip, "build": "failure"}) == 0:
            wrong.append(f"required on {event} passes with build failed")
    return wrong


if shutil.which("jq") is None:
    failures.append("jq is not installed: the verdict of `required` cannot be run")
else:
    if sorted(json.loads(skipped_on_pr(gradle_source, "pull_request") or "[]")) != sorted(SKIPPED_LIST):
        failures.append(f"`required` does not accept a skip on a pull request for exactly {sorted(SKIPPED_LIST)}")
    failures.extend(verdict_failures(gradle_source))
    # the scenarios must tell the real script from a mutant that check-gate.py also rejects, otherwise they prove nothing
    mutants = {
        "a jq that accepts every skipped job": edit_job("required", ' and (.value.result != "skipped" or (.key | IN($skipped[]) | not))', ""),
        "a list on every event": edit_job("required", "github.event_name == 'pull_request' && '[", "github.event_name != '' && '["),
        "a list without the seed job": edit_job("required", '"dependency-cache",', ""),
        "a list with docs": edit_job("required", '"dependency-cache",', '"dependency-cache","docs",'),
        "a jq that accepts skipped for no job": edit_job("required", "IN($skipped[]) | not", "IN($skipped[])"),
    }
    for label, mutate in mutants.items():
        if not verdict_failures(mutate(gradle_source)):
            failures.append(f"the verdict scenarios do not tell the mutant `{label}` from the real script")

# The behaviour of the real gate steps, run as the runner runs them (bash, the env of the step) in a scratch repository of two commits. A heavy job never runs on a pull request (its job-level
# `if:`), so its gate is run on `push`, `merge_group` and `workflow_dispatch`, where the queue and a manual run run everything; `docs` classifies a pull request; `fast check` works on a pull request only.
def gate_script(text, job):
    start = text.index(f"\n  {job}:\n")
    found = re.search(r"\n  \S", text[start + 1:])
    body = text[start:start + 1 + found.start() if found else len(text)].split("\n")
    at = next(i for i, l in enumerate(body) if l == "        id: gate")
    run_at = next(i for i in range(at, len(body)) if body[i] == "        run: |")
    script = []
    for l in body[run_at + 1:]:
        if l.strip() and not l.startswith("          "):
            break
        script.append(l[10:])
    return "\n".join(script) + "\n"


def scratch_repo(root, changed):
    root.mkdir(parents=True, exist_ok=True)
    repo = root / "repo"
    shutil.copytree(scripts, repo / ".github" / "scripts", ignore=shutil.ignore_patterns("__pycache__", "testdata"))
    shims = root / "bin"
    shims.mkdir(parents=True)
    if shutil.which("sha256sum") is None:   # macOS has shasum only; the runners have sha256sum
        (shims / "sha256sum").write_text('#!/bin/sh\nexec shasum -a 256 "$@"\n')
        (shims / "sha256sum").chmod(0o755)
    env = {"GIT_AUTHOR_NAME": "t", "GIT_AUTHOR_EMAIL": "t@example.invalid", "GIT_COMMITTER_NAME": "t", "GIT_COMMITTER_EMAIL": "t@example.invalid",
           "PATH": f"{shims}:{os.environ['PATH']}"}
    for args in (["init", "-q"], ["add", "-A"], ["commit", "-q", "-m", "base"]):
        subprocess.run(["git", *args], cwd=repo, env=env, check=True, capture_output=True)
    for path in changed:
        (repo / path).parent.mkdir(parents=True, exist_ok=True)
        (repo / path).write_text("changed\n")
    for args in (["add", "-A"], ["commit", "-q", "-m", "change"]):
        subprocess.run(["git", *args], cwd=repo, env=env, check=True, capture_output=True)
    return repo, env


def gate_output(text, job, repo, env, event, out):
    script = gate_script(text, job)
    with tempfile.TemporaryDirectory() as tmp:
        github_output = Path(tmp) / "output"
        github_output.write_text("")
        run_env = {**env, "EVENT": event, "PR_LIGHT": "true" if event == "pull_request" else "false", "BEFORE": "", "GH_TOKEN": "x", "JOB": job, "MATRIX": "{}", "RUNNER_TEMP": tmp,
                   "GITHUB_OUTPUT": str(github_output), "GITHUB_REPOSITORY": "x/y"}
        result = subprocess.run(["bash", "-e", "-c", script], cwd=repo, env=run_env, capture_output=True, text=True)
        if result.returncode != 0:
            return f"exit {result.returncode}: {result.stderr[-300:]}"
        return dict(l.split("=", 1) for l in github_output.read_text().splitlines() if "=" in l).get(out)


with tempfile.TemporaryDirectory() as tmp:
    gradle_text = (workflows / "gradle.yml").read_text()
    source_repo, source_env = scratch_repo(Path(tmp) / "source", ["graphql-tools/src/main/java/Example.java"])
    docs_repo, docs_env = scratch_repo(Path(tmp) / "docs", ["docs/note.md"])
    outputs = {**{job: out for job, (_, out) in TREE_JOBS.items()}, "fast-check": "librarydocs"}
    for job, out in outputs.items():
        for event in ("pull_request", "merge_group", "push", "workflow_dispatch"):
            if event == "pull_request" and job in PR_SKIPPED_JOBS:
                continue   # skipped by its job-level `if:`: the gate never runs
            got = gate_output(gradle_text, job, source_repo, source_env, event, out)
            works = {"fast-check": event == "pull_request"}.get(job, True)
            if got != ("true" if works else "false"):
                failures.append(f"the gate of {job} on {event} for a source change wrote {out}={got!r}, expected {'true' if works else 'false'}")
        if job in ("docs", "fast-check"):
            got = gate_output(gradle_text, job, docs_repo, docs_env, "pull_request", out)
            if got != "false":   # a documents-only change: `docs` and `fast check` classify it as nothing they read
                failures.append(f"the gate of {job} on a pull request that changes only a design note wrote {out}={got!r}, expected false")
        if job in PR_SKIPPED_JOBS:
            # a heavy job on a manual run or in the queue runs even for a documents-only change: only a push classifies
            for event in ("merge_group", "workflow_dispatch"):
                got = gate_output(gradle_text, job, docs_repo, docs_env, event, out)
                if got != "true":
                    failures.append(f"the gate of {job} on {event} for a documents-only change wrote {out}={got!r}, expected true: the queue and a manual run run every job")

expect("a workflow without workflow_dispatch fails", lambda t: t.replace("  workflow_dispatch:\n", ""), False, "workflow_dispatch")
CANCEL = "cancel-in-progress: ${{ github.event_name == 'pull_request' }}"
QUEUE_GROUP = "format('{0}-merge-queue-{1}', github.workflow, github.event.merge_group.base_ref)"
expect("a per-commit concurrency group fails", lambda t: t.replace("github.run_id || github.ref,", "github.run_id || github.sha,"), False, "names the commit")
expect("a push that cancels in progress fails", lambda t: t.replace(CANCEL, CANCEL.replace(" }}", " || github.event_name == 'push' }}")), False, "covers `push`")
expect("a push-only cancel fails both rules", lambda t: t.replace(CANCEL, "cancel-in-progress: ${{ github.event_name == 'push' }}"), False, "covers `push`")
expect("a pull request that does not cancel fails", lambda t: t.replace(CANCEL, "cancel-in-progress: false"), False, "does not cover `pull_request`")
expect("a commented per-commit group is not a group", lambda t: t.replace("  group: ${{ github.event_name", "  # group by github.sha is wrong\n  group: ${{ github.event_name", 1), True)
expect("a workflow without a concurrency group fails", lambda t: t.replace("  group: ${{", "  grp: ${{", 1), False, "no `concurrency: group:`")
# Rule 17: the batching form of the concurrency. Each mutation of the pinned form fails, and each says what is wrong.
expect("a merge queue that cancels in progress fails", lambda t: t.replace(CANCEL, CANCEL.replace(" }}", " || github.event_name == 'merge_group' }}")), False, "covers `merge_group`")
expect("cancel-in-progress true for every event fails", lambda t: t.replace(CANCEL, "cancel-in-progress: true"), False, "pinned form")
expect("a merge-queue-only cancel fails", lambda t: t.replace(CANCEL, "cancel-in-progress: ${{ github.event_name == 'merge_group' }}"), False, "covers `merge_group`")
expect("a queue group without the base ref fails", lambda t: t.replace(QUEUE_GROUP, "format('{0}-merge-queue', github.workflow)"), False, "github.event.merge_group.base_ref")
expect("a queue group on the ref of the merge group fails", lambda t: t.replace("github.event.merge_group.base_ref", "github.ref"), False, "github.event.merge_group.base_ref")
expect("a queue group on the head ref (a group per commit of the queue) fails", lambda t: t.replace("github.event.merge_group.base_ref", "github.event.merge_group.head_ref"), False, "github.event.merge_group.base_ref")
expect("the queue group applied to every event fails", lambda t: t.replace("github.event_name == 'merge_group' && " + QUEUE_GROUP + " || ", "").replace("group: ${{ format('{0}-{1}-{2}'", "group: ${{ " + QUEUE_GROUP + " || format('{0}-{1}-{2}'"), False, "not selected by")
expect("the queue group as the only group of every event fails", lambda t: re.sub(r"(?m)^  group: .*$", "  group: ${{ " + QUEUE_GROUP + " }}", t), False, "not selected by")
expect("cancel-in-progress for push beside the queue fails", lambda t: t.replace(CANCEL, CANCEL.replace(" }}", " || github.event_name == 'push' }}")), False, "covers `push`")
expect("a dispatch run that cancels fails", lambda t: t.replace(CANCEL, CANCEL.replace(" }}", " || github.event_name == 'workflow_dispatch' }}")), False, "pinned form")
expect("a pull request group changed to the group of its base fails", lambda t: t.replace("github.run_id || github.ref,", "github.run_id || github.base_ref,"), False, "pinned form")
expect("a prefix on the queue group changed fails", lambda t: t.replace("'{0}-merge-queue-{1}'", "'{0}-queue-{1}'"), False, "pinned form")
# A job-level concurrency adds a group that nothing pins: it is banned on every job, the heavy ones, the seed job, the light ones and the gate.
for job in ("actionlint", "build", "dependency-cache", "native", "required"):
    expect(f"a job-level concurrency on {job} fails", edit_job(job, "    runs-on:", "    concurrency:\n      group: own-${{ github.run_id }}\n      cancel-in-progress: true\n    runs-on:"), False, "has a `concurrency:` of its own")


def concurrency(event, ref, action=None, base=None, run_id=1, base_ref=None):
    """Evaluates the `concurrency:` group and `cancel-in-progress` of the real gradle.yml for one event (the expressions use only &&, ||, ==, format() and string contexts)."""
    text = (workflows / "gradle.yml").read_text()
    contexts = [("github.workflow", "Java CI"), ("github.event_name", event), ("github.run_id", run_id), ("github.ref", ref),
                ("github.event.action", action), ("github.event.changes.base", base), ("github.event.merge_group.base_ref", base_ref)]

    def evaluate(expression):
        def one(match):
            e = match.group(1)
            for name, value in contexts:
                e = e.replace(name, repr(value))
            return str(eval(e.replace("&&", " and ").replace("||", " or ").replace("null", "None"), {"format": lambda f, *a: f.format(*a)}))
        return re.sub(r"\$\{\{(.+?)\}\}", one, expression)

    return (evaluate(re.search(r"^  group: (.+)$", text, re.M).group(1)),
            evaluate(re.search(r"^  cancel-in-progress: (.+)$", text, re.M).group(1)) == "True")


def expect_concurrency(name, got, group, cancel):
    global cases
    cases += 1
    if got != (group, cancel):
        failures.append(f"{name}: got {got}, expected {(group, cancel)}")


expect_concurrency("a pull request push cancels its predecessor", concurrency("pull_request", "refs/pull/9/merge", "synchronize"), "Java CI-refs/pull/9/merge-code", True)
expect_concurrency("a title edit has its own group", concurrency("pull_request", "refs/pull/9/merge", "edited"), "Java CI-refs/pull/9/merge-edited", True)
expect_concurrency("a base change is a real run", concurrency("pull_request", "refs/pull/9/merge", "edited", {"ref": "x"}), "Java CI-refs/pull/9/merge-code", True)
expect_concurrency("a 2.0.x push shares one group and is not cancelled", concurrency("push", "refs/heads/2.0.x"), "Java CI-refs/heads/2.0.x-code", False)
expect_concurrency("a 1.0.x push shares one group and is not cancelled", concurrency("push", "refs/heads/1.0.x"), "Java CI-refs/heads/1.0.x-code", False)
expect_concurrency("a manual run has its own group and is never cancelled", concurrency("workflow_dispatch", "refs/heads/2.0.x", run_id=4242), "Java CI-4242-code", False)
QUEUE = "refs/heads/gh-readonly-queue/2.0.x/pr-1-abc"
expect_concurrency("a merge group run has a group per base branch and is never cancelled", concurrency("merge_group", QUEUE, base_ref="refs/heads/2.0.x"), "Java CI-merge-queue-refs/heads/2.0.x", False)
expect_concurrency("a merge group run of another base has another group", concurrency("merge_group", "refs/heads/gh-readonly-queue/1.0.x/pr-2-def", base_ref="refs/heads/1.0.x"), "Java CI-merge-queue-refs/heads/1.0.x", False)
expect_concurrency("every group of one queue has the same group, whatever its temporary branch", concurrency("merge_group", "refs/heads/gh-readonly-queue/2.0.x/pr-7-fed", base_ref="refs/heads/2.0.x"), "Java CI-merge-queue-refs/heads/2.0.x", False)
queue_group = concurrency("merge_group", QUEUE, base_ref="refs/heads/2.0.x")[0]
# No other event can land in the queue group of a base, so a pull request, push or manual run neither waits behind a queue run nor is replaced by one; only a pull request cancels.
for other, args in (("pull_request", ("refs/pull/9/merge", "synchronize")), ("pull_request", ("refs/pull/9/merge", "edited")), ("push", ("refs/heads/2.0.x",)), ("workflow_dispatch", ("refs/heads/2.0.x",))):
    cases += 1
    group, cancel = concurrency(other, *args, base_ref="refs/heads/2.0.x")
    if group == queue_group:
        failures.append(f"a {other} run shares the group of the merge queue: {group}")
    if cancel != (other == "pull_request"):
        failures.append(f"a {other} run has cancel-in-progress {cancel}")
cases += 1
if concurrency("push", "refs/heads/2.0.x")[0] == concurrency("pull_request", "refs/pull/9/merge", "synchronize")[0]:
    failures.append("a push and a pull request share a group")



def branch_filter_regex(pattern):
    """GitHub's branch filter glob for the characters the file uses: `+` repeats the previous character, `*` stays inside one path segment."""
    out, i = "", 0
    while i < len(pattern):
        c = pattern[i]
        if c == "[":
            j = pattern.index("]", i)
            out += pattern[i:j + 1]
            i = j
        elif c == "+":
            out += "+"
        elif c == "*":
            out += "[^/]*"
        else:
            out += re.escape(c)
        i += 1
    return re.compile(out)


def filter_accepts(patterns, branch):
    return any(branch_filter_regex(p).fullmatch(branch) for p in patterns)


def workflow_branches(event):
    text = (workflows / "gradle.yml").read_text()
    block = re.search(rf"^  {event}:\n(?:    #.*\n)*(?:    types:.*\n)?    branches:\n((?:      - .+\n)+)", text, re.M).group(1)
    return [l.strip()[2:].strip("'\"") for l in block.splitlines()]


for event in ("push", "pull_request"):
    patterns = workflow_branches(event)
    for branch in ("2.0.x", "1.0.x"):
        if not filter_accepts(patterns, branch):
            failures.append(f"gradle.yml `{event}` branch filter {patterns} must accept {branch}")
    for branch in ("feature/2.0.x", "2.0.x-fix", "2.0", "main"):
        if filter_accepts(patterns, branch):
            failures.append(f"gradle.yml `{event}` branch filter {patterns} must not accept {branch}")

# Caches are saved by a push only (rule 18), and the Gradle home by the default leg of `build` alone.
SEED_SAVE = "&& github.event_name == 'push' && steps.setup.outputs.seed-hit != 'true'\n        uses: actions/cache/save"
STORE_TAIL = "github.event_name == 'push' && (github.ref == 'refs/heads/2.0.x' || github.ref == 'refs/heads/1.0.x') && hashFiles"
WRITER = "          gradle-cache-write: ${{ matrix.graphql-java == 'default' }}\n"
expect("a seed save that also runs on the merge queue fails", edit_job("dependency-cache", SEED_SAVE, SEED_SAVE.replace("&& github.event_name == 'push' ", "")), False, "saves a cache without `github.event_name == 'push'`")
expect("a store of the Maven repository without the push condition fails", edit_job("build-tools", STORE_TAIL, STORE_TAIL.replace("github.event_name == 'push' && ", "")), False, "saves a cache without `github.event_name == 'push'`")
expect("the combined cache action fails", insert_before("build", "      - name: Restore the POMs of checkPom", f"      - uses: actions/cache@0000000000000000000000000000000000000000\n        if: {LIB}\n        with:\n          path: x\n          key: y\n"), False, "combined `actions/cache`")
expect("a restore without a save is accepted", insert_before("build", "      - name: Restore the POMs of checkPom", f"      - uses: actions/cache/restore@0000000000000000000000000000000000000000\n        if: {LIB}\n        with:\n          path: x\n          key: y\n"), True)
expect("a build that no longer writes the Gradle home fails", edit_job("build", WRITER, ""), False, "`gradle-cache-write:` must be passed by the default leg of `build`")
expect("a build that writes the Gradle home on every leg fails", edit_job("build", WRITER, "          gradle-cache-write: true\n"), False, "`gradle-cache-write:` must be passed by the default leg of `build`")
expect("a second job that writes the Gradle home fails", edit_job("check-library", "          tools: java\n", "          tools: java\n          gradle-cache-write: true\n"), False, "`gradle-cache-write:` must be passed by the default leg of `build`")

PRUNE = "      - name: Prune the superseded cache entries of this branch\n"
PUSH_ONLY = "(github.event.action != 'edited' || github.event.changes.base != null) && github.event_name == 'push'"
expect("a prune step that also runs on the merge queue fails", edit_job("prune-caches", PRUNE + "        if: " + PUSH_ONLY + "\n", PRUNE + "        if: " + SKIP + "\n"), False, "must have `github.event_name == 'push'`")
expect("a checkout of the prune job that also runs on the merge queue fails", edit_job("prune-caches", "      - uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1 # v7.0.1\n        if: " + PUSH_ONLY + "\n", "      - uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1 # v7.0.1\n        if: " + SKIP + "\n"), False, "must have `github.event_name == 'push'`")
expect("a prune step that is dropped fails", edit_job("prune-caches", "python3 .github/scripts/prune-caches.py", "echo"), False, "must be run by one step")
expect("a prune step in the seed job fails", edit_job("dependency-cache", "      - name: Resolve every dependency of every leg\n", "      - run: python3 .github/scripts/prune-caches.py x y\n        if: " + SKIP + " && github.event_name == 'push'\n      - name: Resolve every dependency of every leg\n"), False, "must be run by one step")
expect("a prune job that does not wait for the seed fails", edit_job("prune-caches", "    needs: [dependency-cache]\n", "    needs: []\n"), False, "must have `needs: [dependency-cache]`")
expect("continue-on-error on a step that is not listed fails", edit_job("dependency-cache", "      - name: Resolve every dependency of every leg\n", "      - name: Resolve every dependency of every leg\n        continue-on-error: true\n"), False, "continue-on-error")
expect("a second job with actions: write fails", edit_job("build", PR_SKIP_IF, PR_SKIP_IF + "    permissions:\n      contents: read\n      actions: write\n"), False, "only job `prune-caches` may have `actions: write`")
expect("the seed job with actions: write fails", edit_job("dependency-cache", "    steps:\n", "    permissions:\n      contents: read\n      actions: write\n    steps:\n"), False, "only job `prune-caches` may have `actions: write`")
expect("the prune job without actions: write fails", edit_job("prune-caches", "      actions: write\n", "      actions: read\n"), False, "only job `prune-caches` may have `actions: write`")
expect("the prune job with one more permission fails", edit_job("prune-caches", "      actions: write\n", "      actions: write\n      contents: write\n"), False, "exactly `permissions:`")
expect("the prune job with the permission to write packages fails", edit_job("prune-caches", "      actions: write\n", "      actions: write\n      packages: write\n"), False, "exactly `permissions:`")

# The legs of a sharded job (rule 19) and the list of the executed tests (rule 20).
expect("a kotlin corpus matrix that skips a shard fails", edit_job("kotlin-corpus", "shard: [1, 2, 3]", "shard: [1, 2, 4]"), False, "one leg per slice counted from 1")
expect("a kotlin corpus matrix with a fourth shard fails", edit_job("kotlin-corpus", "shard: [1, 2, 3]", "shard: [1, 2, 3, 4]"), False, "must end in `shard ${{ matrix.shard }}/4`")
expect("a kotlin corpus whose command names no shard fails", edit_job("kotlin-corpus", " -Pcorpus.kotlin.shard=${{ matrix.shard }}/3", ""), False, "must pass `-Pcorpus.kotlin.shard=${{ matrix.shard }}/3`")
expect("a kotlin corpus whose command deals another count fails", edit_job("kotlin-corpus", "-Pcorpus.kotlin.shard=${{ matrix.shard }}/3", "-Pcorpus.kotlin.shard=${{ matrix.shard }}/2"), False, "must pass `-Pcorpus.kotlin.shard=${{ matrix.shard }}/3`")
expect("a post-compile corpus with three legs and a union check of two fails", edit_job("post-compile-corpus", "shard: [1, 2]", "shard: [1, 2, 3]"), False, "must end in `shard ${{ matrix.shard }}/3`")
expect("a post-compile corpus whose command names no shard fails", edit_job("post-compile-corpus", " -Pcorpus.post-compile.shard=${{ matrix.shard }}/2", ""), False, "must pass `-Pcorpus.post-compile.shard=")
expect("a sharded job without a matrix fails", edit_job("post-compile-corpus", "        shard: [1, 2]\n", ""), False, "one leg per slice counted from 1")
LIST_STEP = "        uses: ./.github/actions/list-executed-tests\n"
for job in ("build", "allocation", "check-library", "graphql-java-compat", "build-tools", "kotlin-corpus", "post-compile-corpus", "native"):
    lists = 3 if job == "allocation" else 1
    expect(f"{job}: a job that does not list its executed tests fails", edit_job(job, LIST_STEP, "        run: echo no list\n"), False, f"exactly {lists} `uses: ./.github/actions/list-executed-tests`")
expect("a list step that does not run after a failure fails", edit_job("check-library", "librarydocs == 'true' && !cancelled()", "librarydocs == 'true'"), False, "must have `!cancelled()`")
expect("two jobs that upload one list name fail", edit_job("allocation", "name: executed-tests-allocation-floor", "name: executed-tests-check-library"), False, "have the same name")
expect("two legs of the allocation job that upload one list name fail", edit_job("allocation", "name: executed-tests-allocation-floor", "name: executed-tests-allocation-default"), False, "have the same name")
expect("an allocation list without its own root fails", edit_job("allocation", "          root: allocation-results/floor\n", ""), False, "must have a `root:` of its own")
expect("an allocation job with a fourth list step fails", insert_before("allocation", "      - name: Upload test reports", "      - uses: ./.github/actions/list-executed-tests\n        if: " + SKIP + " && steps.gate.outputs.library == 'true' && !cancelled()\n        with:\n          name: executed-tests-allocation-extra\n          root: allocation-results/extra\n"), False, "exactly 3 `uses: ./.github/actions/list-executed-tests`")
expect("a list name that no matrix value tells apart fails", edit_job("kotlin-corpus", "name: executed-tests-kotlin-corpus-${{ matrix.shard }}", "name: executed-tests-kotlin-corpus"), False, "must carry a matrix value")
expect("a list name outside the scheme fails", edit_job("allocation", "name: executed-tests-allocation-floor", "name: allocation-tests"), False, "executed-tests-<job and leg>")
# the composite action itself: a re-run replaces the list of its first attempt (a 409 would turn a green job red), and a failed upload loses the list only
LIST_ACTION_FILE = "list-executed-tests/action.yml"
expect("a list action that is not overwritten fails", lambda t: t, False, "must have `overwrite: true`", action=(LIST_ACTION_FILE, "        overwrite: true\n", "        overwrite: false\n"))
expect("a list action without overwrite fails", lambda t: t, False, "must have `overwrite: true`", action=(LIST_ACTION_FILE, "        overwrite: true\n", ""))
expect("a list action whose upload can fail the job fails", lambda t: t, False, "must have `continue-on-error: true`", action=(LIST_ACTION_FILE, "      continue-on-error: true\n", ""))
expect("a list action that uploads with another action fails", lambda t: t, False, "must upload with", action=(LIST_ACTION_FILE, "actions/upload-artifact@cf430e030ddbb5b0abf93d22962f4752f3646cd9 # v7.0.2", "actions/upload-artifact@v4"))
expect("the unchanged list action is accepted", lambda t: t, True, action=(LIST_ACTION_FILE, "retention-days: 5", "retention-days: 5"))

# The cache is written by a push to the default line (2.0.x) or to 1.0.x, never from a pull request, a merge queue run or a manual run (rule 18 reads the save steps of gradle.yml).
cache_conditions = [
    (scripts.parent / "actions/setup-build/action.yml", r"^\s+cache_save: .*$", ("github.event_name == 'push'", "refs/heads/2.0.x", "refs/heads/1.0.x")),
    (scripts.parent / "actions/setup-build/action.yml", r"^\s+cache-read-only: .*$", ("github.event_name != 'push'", "inputs.gradle-cache-write", "refs/heads/2.0.x", "refs/heads/1.0.x")),
    # The POMs of checkPom are saved by the `dependency cache` job on a push only; the push filter above accepts only the line branches.
    (workflows / "gradle.yml", r"^\s+if: .*steps\.checkpom-download\.outcome == 'success'.*$", ("github.event_name == 'push'",)),
]
for path, pattern, refs in cache_conditions:
    found = re.findall(pattern, path.read_text(), re.M)
    if len(found) != 1:
        failures.append(f"{path.name}: expected one line matching {pattern}, found {len(found)}")
    for ref in refs:
        if found and ref not in found[0]:
            failures.append(f"{path.name}: `{found[0].strip()}` must name {ref}")

if failures:
    for f in failures:
        print(f"FAIL {f}", file=sys.stderr)
    sys.exit(1)
print(f"test-check-gate: all {cases} mutation and concurrency cases pass, and the gate steps behave as documented on every event")
