#!/usr/bin/env python3
"""Tests mirror-real-run.sh with a fake `gh` that serves JSON fixtures shaped like the real Actions API. Needs jq; no network, no Gradle.
Run by the actionlint job."""
import json
import os
import subprocess
import sys
import tempfile
from pathlib import Path

script = Path(__file__).resolve().parent / "mirror-real-run.sh"
REPO = "tailrocks/micronaut-graphql-tools"
SHA = "a" * 40
FAST = "fast check (Java 25, graphql-java default)"
GATED = [
    "actionlint", "build (Java 25, graphql-java floor)", "build (Java 25, graphql-java default)", "build (Java 25, graphql-java ceiling)",
    "allocation (Java 25, graphql-java floor, default and ceiling)",
    "check library (Java 25, graphql-java default)", "graphql-java compat (Java 25, graphql-java ceiling)",
    "build tools (Java 25, graphql-java default, samples)", "build tools (Java 25, graphql-java default, plugin)",
    "kotlin corpus (Java 25, graphql-java default, shard 1/3)", "kotlin corpus (Java 25, graphql-java default, shard 2/3)", "kotlin corpus (Java 25, graphql-java default, shard 3/3)",
    "post-compile corpus (Java 25, graphql-java default, shard 1/2)", "post-compile corpus (Java 25, graphql-java default, shard 2/2)",
    "compile-time budget (Java 25, graphql-java default)", "native (GraalVM 25, graphql-java default, java)", "native (GraalVM 25, graphql-java default, kotlin-serde)",
    "native (GraalVM 25, graphql-java default, codegen)", "native (GraalVM 25, graphql-java ceiling, java)",
    "native Groovy smoke (GraalVM 25, graphql-java default)", "docs (Java 25)", FAST, "prune caches",
]
EXEMPT = ["consumer-name guard", "required checks"]
# A pull request run skips these jobs by their job-level `if:` (check-gate.py rule 13): every one of them reads `skipped` in the real run and in the edit run.
KEPT = ["actionlint", "docs (Java 25)", FAST, "prune caches"]
SKIPPED = [n for n in GATED if n not in KEPT] + ["dependency cache"]
FAKE_GH = '''#!/usr/bin/env python3
import json, os, sys
d = os.environ["FAKE_GH_DIR"]
args = sys.argv[1:]
assert args[0] == "api", args
path = next(a for a in args[1:] if a.startswith("repos/"))
route = path.split("?")[0]
counter = os.path.join(d, "calls-" + route.replace("/", "_"))
n = int(open(counter).read()) if os.path.exists(counter) else 0
open(counter, "w").write(str(n + 1))
if route.endswith("/actions/runs"):
    name = "runs"
elif route.endswith("/pulls"):
    name = "pulls"
else:
    name = "jobs-" + route.split("/")[-2]
files = sorted(f for f in os.listdir(d) if f.startswith(name + ".") and f.endswith(".json"))
if not files:
    sys.stderr.write("fake gh: HTTP 404 for " + route + "\\n")
    sys.exit(1)
f = files[min(n, len(files) - 1)]
sys.stdout.write(open(os.path.join(d, f)).read())
'''
failures = []


def job(name, conclusion="success", status="completed"):
    return {"name": name, "status": status, "conclusion": conclusion}


def jobs_doc(overrides=None, drop=(), extra=(), ran=()):
    """The jobs of a pull request run: the jobs of SKIPPED read `skipped` (as the job-level `if:` leaves them) unless named in `ran`."""
    overrides = overrides or {}
    jobs = [job(n, *overrides[n]) if n in overrides else job(n, "skipped" if n in SKIPPED and n not in ran else "success")
            for n in GATED + EXEMPT + ["dependency cache"] if n not in drop]
    jobs += list(extra)
    return {"total_count": len(jobs), "jobs": jobs}


def pr_ref(number, base="master"):
    return {"number": number, "base": {"ref": base, "sha": "b" * 40}, "head": {"ref": "topic", "sha": SHA}}


def run(rid, number, prs, status="completed", conclusion="success", title="Java CI", path=".github/workflows/gradle.yml",
        repo=REPO, branch="topic", event="pull_request", sha=SHA):
    return {"id": rid, "run_number": number, "pull_requests": prs, "status": status, "conclusion": conclusion, "display_title": title,
            "path": path, "head_repository": {"full_name": repo} if repo else None, "head_branch": branch, "head_sha": sha, "event": event}


def runs_doc(*runs):
    return {"total_count": len(runs), "workflow_runs": list(runs)}


def mirror(runs, jobs=None, edit_jobs=None, pulls=None, fork=False, pr=1228, base="master", attempts=2):
    """runs: one runs document, or a list of them served call by call. jobs: {run id: jobs document}."""
    with tempfile.TemporaryDirectory() as tmp:
        d = Path(tmp)
        bin_dir = d / "bin"
        bin_dir.mkdir()
        gh = bin_dir / "gh"
        gh.write_text(FAKE_GH)
        gh.chmod(0o755)
        docs = runs if isinstance(runs, list) else [runs]
        for i, doc in enumerate(docs):
            (d / f"runs.{i}.json").write_text(json.dumps(doc))
        for rid, doc in (jobs or {}).items():
            (d / f"jobs-{rid}.0.json").write_text(json.dumps(doc))
        (d / "jobs-999.0.json").write_text(json.dumps(edit_jobs if edit_jobs is not None else jobs_doc()))
        if pulls is not None:
            (d / "pulls.0.json").write_text(json.dumps(pulls))
        env = {
            "PATH": f"{bin_dir}:{os.environ['PATH']}", "FAKE_GH_DIR": str(d), "GITHUB_REPOSITORY": REPO, "GITHUB_RUN_ID": "999",
            "HEAD_SHA": SHA, "PR_NUMBER": str(pr), "BASE_REF": base, "HEAD_REPO": "contributor/fork" if fork else REPO, "HEAD_REF": "topic",
            "MIRROR_ATTEMPTS": str(attempts), "MIRROR_SLEEP": "0", "MIRROR_NO_RUN_ATTEMPTS": "2",
        }
        result = subprocess.run(["bash", str(script)], env=env, capture_output=True, text=True)
        return result.returncode, result.stdout + result.stderr


def expect(name, outcome, passes, needle=""):
    code, out = outcome
    if (code == 0) != passes or (needle and needle not in out):
        failures.append(f"{name}: exit {code}, expected {'pass' if passes else 'failure'}{' with ' + needle if needle else ''}\n{out}")


mine = [pr_ref(1228)]
green = jobs_doc()

expect("a green real run of this pull request passes", mirror(runs_doc(run(1, 10, mine)), {1: green}), True)
expect("a real run of this pull request in a base-matching list with another pull request passes",
       mirror(runs_doc(run(1, 10, [pr_ref(1300, "9.0.x"), pr_ref(1228)])), {1: green}), True)
expect("a run of the same commit for another pull request is ignored", mirror(runs_doc(run(1, 10, [pr_ref(1300)])), {1: green}), False, "No real run")
expect("a run of this pull request on another base is ignored", mirror(runs_doc(run(1, 10, [pr_ref(1228, "9.0.x")])), {1: green}), False, "No real run")
expect("a green run of another pull request does not hide a red run of this one",
       mirror(runs_doc(run(1, 10, mine), run(2, 11, [pr_ref(1300)])), {1: jobs_doc({"docs (Java 25)": ("failure",)}), 2: green}), False, "docs (Java 25)")
expect("a newer red run of another pull request does not turn this one red",
       mirror(runs_doc(run(1, 10, mine), run(2, 11, [pr_ref(1300)])), {1: green, 2: jobs_doc({"docs (Java 25)": ("failure",)})}), True)
expect("the newest run of this pull request wins over an older green one",
       mirror(runs_doc(run(1, 10, mine), run(2, 11, mine)), {1: green, 2: jobs_doc({"docs (Java 25)": ("failure",)})}), False, "docs (Java 25)")
expect("a run with another title is ignored", mirror(runs_doc(run(1, 10, mine, title="Java CI (title or body edit)")), {1: green}), False, "No real run")
expect("a run of another workflow is ignored", mirror(runs_doc(run(1, 10, mine, path=".github/workflows/other.yml")), {1: green}), False, "No real run")
expect("a run with a ref suffix on the workflow path is accepted", mirror(runs_doc(run(1, 10, mine, path=".github/workflows/gradle.yml@refs/pull/1228/merge")), {1: green}), True)
expect("a run of another commit is ignored", mirror(runs_doc(run(1, 10, mine, sha="c" * 40)), {1: green}), False, "No real run")
expect("a push run is ignored", mirror(runs_doc(run(1, 10, mine, event="push")), {1: green}), False, "No real run")
expect("an empty pull_requests list does not match a pull request of this repository", mirror(runs_doc(run(1, 10, [])), {1: green}), False, "No real run")

expect("a green real run of a pull request to 2.0.x passes", mirror(runs_doc(run(1, 10, [pr_ref(1228, "2.0.x")])), {1: green}, base="2.0.x"), True)
expect("a red real run of a pull request to 2.0.x fails", mirror(runs_doc(run(1, 10, [pr_ref(1228, "2.0.x")])), {1: jobs_doc({"docs (Java 25)": ("failure",)})}, base="2.0.x"), False, "docs (Java 25)")
expect("a run that names master does not stand in for a pull request to 2.0.x", mirror(runs_doc(run(1, 10, mine)), {1: green}, base="2.0.x"), False, "No real run")
expect("a pull request retargeted from master to 2.0.x is read by its new base", mirror(runs_doc(run(1, 10, mine), run(2, 11, [pr_ref(1228, "2.0.x")])), {1: jobs_doc({"docs (Java 25)": ("failure",)}), 2: green}, base="2.0.x"), True)

fork_run = run(1, 10, [], repo="contributor/fork")
expect("a fork run tied by repository and branch passes", mirror(runs_doc(fork_run), {1: green}, pulls=[{"number": 1228, "base": {"ref": "master"}, "head": {"sha": SHA}}], fork=True), True)
expect("a fork run from another repository is ignored", mirror(runs_doc(run(1, 10, [], repo="someone/else")), {1: green}, pulls=[], fork=True), False, "No real run")
expect("a fork run from another branch is ignored", mirror(runs_doc(run(1, 10, [], repo="contributor/fork", branch="other")), {1: green}, pulls=[], fork=True), False, "No real run")
expect("a fork run without a head repository is ignored", mirror(runs_doc(run(1, 10, [], repo=None)), {1: green}, pulls=[], fork=True), False, "No real run")
expect("a fork run is ignored for a pull request of this repository", mirror(runs_doc(fork_run), {1: green}), False, "No real run")
expect("a fork pull request does not take a run that names another pull request", mirror(runs_doc(run(1, 10, [pr_ref(1300)], repo="contributor/fork")), {1: green}, pulls=[], fork=True), False, "No real run")
expect("a fork pull request with the same head commit on another base is ambiguous",
       mirror(runs_doc(fork_run), {1: green}, pulls=[{"number": 1300, "base": {"ref": "9.0.x"}, "head": {"sha": SHA}}], fork=True), False, "another base")
expect("a fork pull request with another pull request on the same base passes",
       mirror(runs_doc(fork_run), {1: green}, pulls=[{"number": 1300, "base": {"ref": "master"}, "head": {"sha": SHA}}], fork=True), True)
expect("a fork pull request to 2.0.x with the same head commit on master is ambiguous",
       mirror(runs_doc(fork_run), {1: green}, pulls=[{"number": 1300, "base": {"ref": "master"}, "head": {"sha": SHA}}], fork=True, base="2.0.x"), False, "another base")
expect("a fork pull request to 2.0.x passes", mirror(runs_doc(fork_run), {1: green}, pulls=[{"number": 1228, "base": {"ref": "2.0.x"}, "head": {"sha": SHA}}], fork=True, base="2.0.x"), True)
expect("a fork pull request with another pull request at another commit passes",
       mirror(runs_doc(fork_run), {1: green}, pulls=[{"number": 1300, "base": {"ref": "9.0.x"}, "head": {"sha": "d" * 40}}], fork=True), True)
expect("a fork pull request fails when the pull request list may be incomplete",
       mirror(runs_doc(fork_run), {1: green}, pulls=[{"number": 1300 + i, "base": {"ref": "master"}, "head": {"sha": "d" * 40}} for i in range(100)], fork=True), False, "completely")

guard_only = run(1, 10, mine, conclusion="failure")
expect("a real run that failed only in the guard recovers",
       mirror(runs_doc(guard_only), {1: jobs_doc({"consumer-name guard": ("failure",), "required checks": ("failure",)})}), True)
expect("a real run whose required checks alone is red passes (every gated job is green)",
       mirror(runs_doc(guard_only), {1: jobs_doc({"required checks": ("failure",)})}), True)
expect("another failed job keeps it red even when the guard failed too",
       mirror(runs_doc(guard_only), {1: jobs_doc({"consumer-name guard": ("failure",), "docs (Java 25)": ("failure",)})}), False, "docs (Java 25)")
for bad in ("failure", "cancelled", "skipped", "neutral", "timed_out", "action_required", None):
    expect(f"a gated job {bad} fails", mirror(runs_doc(guard_only), {1: jobs_doc({"docs (Java 25)": (bad,)})}), False, "did not succeed")
expect("a gated job still running fails", mirror(runs_doc(guard_only), {1: jobs_doc({"docs (Java 25)": (None, "in_progress")})}), False, "did not succeed")
expect("a missing matrix leg fails", mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc(drop=["build (Java 25, graphql-java ceiling)"])}), False, "missing")
expect("a missing job fails", mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc(drop=["actionlint"])}), False, "actionlint")
expect("an extra red job of the real run fails", mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc(extra=[job("new job", "failure")])}), False, "new job")
expect("an extra green job of the real run passes", mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc(extra=[job("new job")])}), True)
seed_failed = {"dependency cache": ("failure",)}
expect("a failed dependency cache job alone does not fail the mirror",
       mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc(seed_failed)}), True)
seed_timed_out = {"dependency cache": ("cancelled",)}
expect("a timed-out (cancelled) dependency cache job alone does not fail the mirror",
       mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc(seed_timed_out)}), True)
expect("a timed-out dependency cache job does not hide another failed job",
       mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc({"docs (Java 25)": ("failure",), **seed_timed_out})}), False, "docs (Java 25)")
expect("a failed dependency cache job does not hide another failed job",
       mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc({"docs (Java 25)": ("failure",), **seed_failed})}), False, "docs (Java 25)")

# The skips of a pull request run (rule 13 of check-gate.py): `skipped` is a success only for a job that the edit run reports as skipped too.
heavy = "build (Java 25, graphql-java default)"
expect("a skipped heavy job of the real run passes when the edit run skips it too", mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc()}), True)
expect("a heavy job that ran and passed in the real run passes (a run of an older workflow)", mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc(ran=[heavy])}), True)
expect("a failed heavy job fails the mirror", mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc({heavy: ("failure",)})}), False, heavy)
expect("a heavy job skipped in the real run but not in the edit run fails", mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc()}, edit_jobs=jobs_doc(ran=[heavy])), False, f"{heavy}=completed:skipped")
expect("a heavy job cancelled in the real run fails even when the edit run skips it", mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc({heavy: ("cancelled",)})}), False, heavy)
expect("a skipped docs job in the real run fails (it works on a pull request)", mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc({"docs (Java 25)": ("skipped",)})}), False, "docs (Java 25)=completed:skipped")
expect("a skipped actionlint job in the real run fails", mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc({"actionlint": ("skipped",)})}), False, "actionlint=completed:skipped")
expect("a job that the edit run skips and the real run lacks fails", mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc(drop=[heavy])}), False, "missing")
expect("a skipped dependency cache job of the real run passes", mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc()}), True)
expect("a skipped job still running fails", mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc({heavy: (None, "in_progress")})}), False, heavy)
expect("a real run without jobs fails",mirror(runs_doc(run(1, 10, mine)), {1: {"total_count": 0, "jobs": []}}), False, "missing")
expect("an edit run without gated jobs fails", mirror(runs_doc(run(1, 10, mine)), {1: green}, edit_jobs={"total_count": 0, "jobs": []}), False, "No gated job")
expect("a cancelled real run fails", mirror(runs_doc(run(1, 10, mine, conclusion="cancelled")), {1: green}), False, "cancelled")
expect("a skipped real run fails", mirror(runs_doc(run(1, 10, mine, conclusion="skipped")), {1: green}), False, "skipped")
expect("a real run that never finishes fails", mirror(runs_doc(run(1, 10, mine, status="in_progress", conclusion=None)), {1: green}), False, "re-run this job")
expect("a real run that finishes while waiting passes",
       mirror([runs_doc(run(1, 10, mine, status="in_progress", conclusion=None)), runs_doc(run(1, 10, mine))], {1: green}), True)
expect("a real run that appears while waiting passes", mirror([runs_doc(), runs_doc(run(1, 10, mine))], {1: green}), True)
expect("no run at all fails", mirror(runs_doc(), {}), False, "No real run")
expect("a failing API call fails", mirror(runs_doc(run(1, 10, mine)), {}), False)
expect("a page that is not complete fails", mirror({"total_count": 101, "workflow_runs": [run(1, 10, mine)]}, {1: green}), False, "one page")

# The fast check is the one gated job that does its work on a pull request: `skipped` is never a success for it, in the real run or in the edit run.
expect("a skipped fast check in the real run fails", mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc({FAST: ("skipped",)})}), False, f"{FAST}=completed:skipped")
expect("a failed fast check in the real run fails", mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc({FAST: ("failure",)})}), False, FAST)
expect("a cancelled fast check in the real run fails", mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc({FAST: ("cancelled",)})}), False, FAST)
expect("a missing fast check in the real run fails", mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc(drop=[FAST])}), False, "missing")

# A matrix job that its job-level `if:` skips is ONE skipped entry named by the unexpanded template (not one entry per leg).
TEMPLATE = "build (Java ${{ matrix.java }}, graphql-java ${{ matrix.graphql-java }})"
LEGS = [n for n in GATED if n.startswith("build (Java")]


def templated(doc, state="skipped"):
    jobs = [j for j in doc["jobs"] if j["name"] not in LEGS] + [job(TEMPLATE, state)]
    return {"total_count": len(jobs), "jobs": jobs}


expect("a matrix job skipped as one template entry passes when the edit run reports the same entry",
       mirror(runs_doc(run(1, 10, mine)), {1: templated(jobs_doc())}, edit_jobs=templated(jobs_doc())), True)
expect("a matrix job skipped as one template entry fails when the edit run names its legs",
       mirror(runs_doc(run(1, 10, mine)), {1: templated(jobs_doc())}), False, "missing")
expect("a matrix job skipped as one template entry fails when the real run names its legs and the edit run does not report them skipped",
       mirror(runs_doc(run(1, 10, mine)), {1: jobs_doc()}, edit_jobs=templated(jobs_doc())), False, "missing")
expect("a matrix job cancelled as one template entry fails", mirror(runs_doc(run(1, 10, mine)), {1: templated(jobs_doc(), "cancelled")}, edit_jobs=templated(jobs_doc())), False, TEMPLATE)
expect("a matrix job that failed as one template entry fails", mirror(runs_doc(run(1, 10, mine)), {1: templated(jobs_doc(), "failure")}, edit_jobs=templated(jobs_doc())), False, TEMPLATE)
expect("a matrix job skipped as one template entry in the real run but run in the edit run fails",
       mirror(runs_doc(run(1, 10, mine)), {1: templated(jobs_doc())}, edit_jobs=templated(jobs_doc(), "success")), False, f"{TEMPLATE}=completed:skipped")

if failures:
    for f in failures:
        print(f"FAIL {f}", file=sys.stderr)
    sys.exit(1)
print("test-mirror-real-run: all cases pass")
