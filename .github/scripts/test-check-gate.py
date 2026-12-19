#!/usr/bin/env python3
"""Tests check-gate.py against copies of the real workflows with one mutation each. Run by the actionlint job; needs no network and no Gradle."""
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


def run(mutate):
    with tempfile.TemporaryDirectory() as tmp:
        copy = Path(tmp) / "workflows"
        shutil.copytree(workflows, copy)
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


def expect(name, mutate, passes, needle=""):
    code, out = run(mutate)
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
REQUIRED_IF = "    if: ${{ always() && (github.event_name != 'push' || !cancelled()) }}\n"
expect("the gate with plain always() fails", edit_job("required", REQUIRED_IF, "    if: always()\n"), False, "must have exactly")
expect("the gate with !cancelled() alone fails", edit_job("required", REQUIRED_IF, "    if: ${{ !cancelled() }}\n"), False, "must have exactly")
expect("the gate without an if fails", edit_job("required", REQUIRED_IF, ""), False, "must have exactly")
expect("the gate with the condition and a second if fails", edit_job("required", REQUIRED_IF, REQUIRED_IF + "    if: always()\n"), False, "must have exactly")
expect("a job that needs the seed without the cancelled guard fails", edit_job("build", SEED_IF, ""), False, "must have exactly")
expect("the cancelled guard with another condition fails", edit_job("build", SEED_IF, "    if: ${{ !cancelled() && always() }}\n"), False, "`if:`")
expect("the cancelled guard on the seed job itself fails", edit_job("dependency-cache", "    name: dependency cache\n", "    name: dependency cache\n" + SEED_IF), False, "`if:`")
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
expect("a job whose class step is renamed away fails", edit_job("check-library", "classify-changes.py librarydocs ", "classify-changes.py docs "), False, "has no step that runs `classify-changes.py librarydocs`")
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
expect("an allocation job without the ceiling leg fails", edit_job("allocation", "          - java: '25'\n            graphql-java: ceiling\n", ""), False, "matrix legs of job `allocation`")
expect("an allocation job with a leg that build lacks fails", edit_job("allocation", "            graphql-java: ceiling\n", "            graphql-java: ceiling\n          - java: '25'\n            graphql-java: latest\n"), False, "matrix legs of job `allocation`")
expect("an allocation job that runs build fails", edit_job("allocation", f"./gradlew {ALLOC} --no-daemon", "./gradlew build --no-daemon"), False, "as its only task")
expect("an allocation job that excludes its task fails", edit_job("allocation", "--no-daemon -PgraphqlJavaLeg", f"--no-daemon -x {ALLOC} -PgraphqlJavaLeg"), False, "as its only task")
expect("an allocation job on the default leg only fails", edit_job("allocation", "-PgraphqlJavaLeg=${{ matrix.graphql-java }}", "-PgraphqlJavaLeg=default"), False, "must pass `-PgraphqlJavaLeg=")
expect("a step of the allocation job without its class fails", insert_before("allocation", "      - name: Run the allocation tests", f"      - run: echo new\n        if: {SKIP}\n"), False, "steps.gate.outputs.library == 'true'")
expect("a step of the allocation job gated on the library class is accepted", insert_before("allocation", "      - name: Run the allocation tests", f"      - run: echo new\n        if: {LIB}\n"), True)
expect("an allocation job with a plain if fails", edit_job("allocation", SEED_IF, "    if: ${{ always() }}\n"), False, "must have exactly")
expect("an allocation job that runs a second task fails", edit_job("allocation", f"./gradlew {ALLOC} --no-daemon", f"./gradlew {ALLOC} :test-suite-benchmarks:test --no-daemon"), False, "as its only task")
expect("an allocation job that updates the baselines fails", edit_job("allocation", "--no-daemon -PgraphqlJavaLeg", "--no-daemon -Pallocation.update -PgraphqlJavaLeg"), False, "-Pallocation.update")
expect("a checkout that keeps the git token fails", edit_job("allocation", "          persist-credentials: false\n", ""), False, "persist-credentials: false")
expect("a checkout of build that keeps the git token fails", edit_job("build", "          persist-credentials: false\n", ""), False, "job `build` must set")
NAMED_CHECKOUT = edit_job("allocation", "      - uses: actions/checkout@", "      - name: Check out\n        uses: actions/checkout@")
expect("a named checkout that keeps the git token fails", lambda t: edit_job("allocation", "          persist-credentials: false\n", "")(NAMED_CHECKOUT(t)), False, "persist-credentials: false")
expect("an allocation job that excludes its task with the long option fails", edit_job("allocation", "--no-daemon -PgraphqlJavaLeg", f"--no-daemon --exclude-task {ALLOC} -PgraphqlJavaLeg"), False, "as its only task")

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
    expect(f"{gate_job}: a gate that sets flags a second time fails", edit_job(gate_job, "          fi\n          if [ \"$EVENT\" = pull_request ]", "          fi\n          flags+=(--push)\n          if [ \"$EVENT\" = pull_request ]"), False, "assigns `flags`")
    expect(f"{gate_job}: a gate whose classifier gets no flags fails", edit_job(gate_job, ' "${flags[@]}")', ")"), False, "does not pass")
    expect(f"{gate_job}: a gate whose diff drops --no-renames fails", edit_job(gate_job, "git diff --name-only --no-renames HEAD^1 HEAD", "git diff --name-only HEAD^1 HEAD"), False, "--no-renames")
    expect(f"{gate_job}: a checkout of one commit fails", edit_job(gate_job, "fetch-depth: 2", "fetch-depth: 1"), False, "fetch-depth: 2")
expect("a gate step in a job that GATE_CLASSES does not list fails", insert_step("consumer-name-guard", "      - run: echo gate\n        id: gate\n        if: " + SKIP + "\n"), False, "is in neither HEAVY_CLASSES nor GATE_CLASSES")
expect("github.event.before inline in the script fails", edit_job("docs", 'if [ "$EVENT" = push ]', 'if [ "${{ github.event.before }}" = x ] || [ "$EVENT" = push ]'), False, "outside `env:`")
expect("the token inline in the script fails", edit_job("docs", "          docs=true\n", "          docs=true\n          echo ${{ github.token }}\n"), False, "outside `env:`")
expect("a comment may name github.event.before", edit_job("docs", "          docs=true\n", "          # github.event.before is read through env\n          docs=true\n"), True)
expect("a comment between the wiring lines is accepted", edit_job("docs", "          flags=()\n", "          flags=()\n          # the parent must be green\n"), True)
expect("a workflow without actions: read fails", lambda t: t.replace("  contents: read\n  actions: read\n", "  contents: read\n", 1), False, "`actions: read`")

# The tested-tree skip (rule 15): the marker of the job and leg, the one push-only call of tested-tree.sh and the record step that ends the job. As above, each mutation
# is run on every gate, and each one is a change that a looser rule (line presence) would have let through.
TREE_JOBS = {"build": ("library", "library"), "check-library": ("library", "librarydocs"), "graphql-java-compat": ("library", "library"), "build-tools": ("buildtools", "buildtools"),
             "kotlin-corpus": ("library", "library"), "post-compile-corpus": ("library", "library"), "compile-time-budget": ("run", "run"), "native": ("native", "native"),
             "native-groovy-smoke": ("native", "native"), "docs": ("docs", "docs")}
LOOKUP = 'if [ "$EVENT" = push ] && [ "$@VAR@" = true ] && [ "$(.github/scripts/tested-tree.sh "$marker")" = tested ]; then\n'
MARKER_LINE = 'marker="tested-${tree}-${JOB}-$(printf \'%s\' "$MATRIX" | sha256sum | cut -c1-12)"\n'
RECORD_NAME = "          name: ${{ steps.gate.outputs.marker }}\n"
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
    expect(f"{job}: a lookup that sets the class to true fails", edit_job(job, f"            {var}=false\n          fi\n          echo", f"            {var}=true\n          fi\n          echo"), False, "does not call tested-tree.sh")
    expect(f"{job}: a lookup that does not pass the marker fails", edit_job(job, 'tested-tree.sh "$marker")', 'tested-tree.sh)'), False, "does not call tested-tree.sh")
    expect(f"{job}: a second call outside the push condition fails", edit_job(job, f'          echo "{out}=', '          .github/scripts/tested-tree.sh "$marker"\n' + f'          echo "{out}='), False, "outside the push condition")
    moved = compose(edit_job(job, "          " + lookup + f"            {var}=false\n          fi\n", ""), edit_job(job, ECHO_MARKER, ECHO_MARKER + "          " + lookup + f"            {var}=false\n          fi\n"))
    expect(f"{job}: a lookup after the class is written fails", moved, False, "after the classification")
    expect(f"{job}: a record step that is not gated on success fails", edit_job(job, " && success()\n", "\n"), False, "must have `if:")
    expect(f"{job}: a record step gated on failure fails", edit_job(job, " && success()\n", " && failure()\n"), False, "must have `if:")
    expect(f"{job}: a record step without the class fails", edit_job(job, f" && steps.gate.outputs.{out} == 'true' && success()\n", " && success()\n"), False, "must have `if:")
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

expect("a workflow without workflow_dispatch fails", lambda t: t.replace("  workflow_dispatch:\n", ""), False, "workflow_dispatch")
expect("a per-commit concurrency group fails", lambda t: t.replace("github.run_id || github.ref }}", "github.run_id || github.sha }}"), False, "names the commit")
expect("a push that cancels in progress fails", lambda t: t.replace("cancel-in-progress: ${{ github.event_name == 'pull_request' }}", "cancel-in-progress: ${{ github.event_name == 'pull_request' || github.event_name == 'push' }}"), False, "covers `push`")
expect("a push-only cancel fails both rules", lambda t: t.replace("cancel-in-progress: ${{ github.event_name == 'pull_request' }}", "cancel-in-progress: ${{ github.event_name == 'push' }}"), False, "covers `push`")
expect("a pull request that does not cancel fails", lambda t: t.replace("cancel-in-progress: ${{ github.event_name == 'pull_request' }}", "cancel-in-progress: false"), False, "does not cover `pull_request`")
expect("a commented per-commit group is not a group", lambda t: t.replace("  group: ${{ github.workflow }}", "  # group by github.sha is wrong\n  group: ${{ github.workflow }}", 1), True)
expect("a workflow without a concurrency group fails", lambda t: t.replace("  group: ${{", "  grp: ${{", 1), False, "no `concurrency: group:`")


def concurrency(event, ref, action=None, base=None, run_id=1):
    """Evaluates the `concurrency:` group and `cancel-in-progress` of the real gradle.yml for one event (the expressions use only &&, ||, == and string contexts)."""
    text = (workflows / "gradle.yml").read_text()
    contexts = [("github.workflow", "Java CI"), ("github.event_name", event), ("github.run_id", run_id), ("github.ref", ref),
                ("github.event.action", action), ("github.event.changes.base", base)]

    def evaluate(expression):
        def one(match):
            e = match.group(1)
            for name, value in contexts:
                e = e.replace(name, repr(value))
            return str(eval(e.replace("&&", " and ").replace("||", " or ").replace("null", "None")))
        return re.sub(r"\$\{\{(.+?)\}\}", one, expression)

    return (evaluate(re.search(r"^  group: (.+)$", text, re.M).group(1)),
            evaluate(re.search(r"^  cancel-in-progress: (.+)$", text, re.M).group(1)) == "True")


def expect_concurrency(name, got, group, cancel):
    if got != (group, cancel):
        failures.append(f"{name}: got {got}, expected {(group, cancel)}")


expect_concurrency("a pull request push cancels its predecessor", concurrency("pull_request", "refs/pull/9/merge", "synchronize"), "Java CI-refs/pull/9/merge-code", True)
expect_concurrency("a title edit has its own group", concurrency("pull_request", "refs/pull/9/merge", "edited"), "Java CI-refs/pull/9/merge-edited", True)
expect_concurrency("a base change is a real run", concurrency("pull_request", "refs/pull/9/merge", "edited", {"ref": "x"}), "Java CI-refs/pull/9/merge-code", True)
expect_concurrency("a 2.0.x push shares one group and is not cancelled", concurrency("push", "refs/heads/2.0.x"), "Java CI-refs/heads/2.0.x-code", False)
expect_concurrency("a 1.0.x push shares one group and is not cancelled", concurrency("push", "refs/heads/1.0.x"), "Java CI-refs/heads/1.0.x-code", False)
expect_concurrency("a 2.0.x merge group run is not cancelled", concurrency("merge_group", "refs/heads/gh-readonly-queue/2.0.x/pr-1"), "Java CI-refs/heads/gh-readonly-queue/2.0.x/pr-1-code", False)
expect_concurrency("a manual run has its own group and is never cancelled", concurrency("workflow_dispatch", "refs/heads/2.0.x", run_id=4242), "Java CI-4242-code", False)
expect_concurrency("a merge group run is not cancelled", concurrency("merge_group", "refs/heads/gh-readonly-queue/2.0.x/pr-1"), "Java CI-refs/heads/gh-readonly-queue/2.0.x/pr-1-code", False)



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

# The cache is written from the default line (2.0.x) and from 1.0.x, never from a pull request.
cache_conditions = [
    (scripts.parent / "actions/setup-build/action.yml", r"^\s+cache_save: .*$", ("refs/heads/2.0.x", "refs/heads/1.0.x")),
    (scripts.parent / "actions/setup-build/action.yml", r"^\s+cache-read-only: .*$", ("refs/heads/2.0.x", "refs/heads/1.0.x")),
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
print("test-check-gate: all cases pass")
