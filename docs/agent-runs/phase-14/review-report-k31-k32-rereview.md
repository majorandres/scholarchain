STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 14, K31 and K32 re-review after repair round 1. Read-only. Closes findings 1 to 4 of docs/agent-runs/phase-14/review-report-k31-k32.md and checks the K31/K32 change set for regressions.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: Reported, not observed. The orchestrator reports `sbt check` passed on the current sources: "Test marker updated after 9 passing test tasks", 0 failures, completed 22:27 local. The storage-engineer report gives the same log tail. The infra-engineer report says `bash -n` and `shellcheck -x scripts/cleanup.sh` were clean and that `--help` printed the header. It also says the new state-read path was not exercised against real state. I observed none of these.
VALIDATION RESULTS: I read the current files: modules/storage/README.md (lines 59-94), NeptuneLoading.scala (lines 126-280), Graph.scala (lines 251-277), LoadService.scala (lines 605-633), fake/FileGraph.scala (lines 364-373), fake/InMemoryGraph.scala (lines 503-525), K32ReloadUnknownLoadSpec.scala (all of it), Phase13LoaderSpec.scala (lines 150-307), RepairR1Spec.scala (lines 360-384), GraphAndFileFakeSpec.scala (lines 55-79), scripts/cleanup.sh (all of it), scripts/plan.sh (the K31 lines), the infra/terraform README (the Neptune pick and Cleanup sections), envs/course/variables.tf (lines 127-141), and the neptune module grep. I also searched the whole repository for every `GraphLoadNotFound` and every `GraphLoader.status` caller.

Finding 1 (MAJOR): CLOSED.
- README lines 79-84 now state the narrowed K32 rule. The flag lifts (a) a RUNNING attempt with no load ID, and (b) a not-Succeeded attempt with a load ID only on BulkLoadIdNotFoundException (HTTP 404). Every other failure, and a Queued or InProgress answer, still refuses.
- In NeptuneLoading.scala:150-159 the guarded case `case _: GraphLoadNotFound if confirmNoNeptuneJob => Left(None)` comes first. The unguarded `case e: GraphLoadNotFound` (lines 151-158), whose message names `--confirm-no-neptune-job`, comes second. `NonFatal` comes last and its message is unchanged. The order is correct: with the flag, the guarded case matches first and lifts the block.
- In the load-ID branch, only the not-found message names the flag. The other message that names it is the existing RUNNING/no-load-ID refusal (lines 173-180), which is intentional.
- The tests are in K32ReloadUnknownLoadSpec:
  - Case 1 (lines 53-59) checks that the refusal names the flag. That assertion would fail on the old NonFatal message.
  - Case 2 (line 76) and case 3b (line 106) check that the timeout, IO and other-exception refusals do not name it.
- The LoadService.scala:612-618 scaladoc matches.

Finding 2 (MINOR): CLOSED for the provisioned case it named (a residual is in new finding 1 below).
- cleanup.sh:305-321 runs after `before_file` is written (line 240) and checked (line 243), and before the first plan (line 338). It appends `-var neptune_instance_class=...` to `tf_vars`, which all three plans use: lines 338, 351 and 373.
- The class is read with a read-only `terraform state show`. No state write, apply or AWS write is added.
- Allowlist: db.t4g.medium and db.r6g.large are carried. db.serverless only prints a message. Any other value refuses with exit 2 before any change.
- The grep is protected by `|| true`.
- The writer address `module.neptune[N].aws_neptune_cluster_instance.writer` matches modules/neptune/main.tf:72 and the `count` at envs/course/main.tf:202.
- The sed pattern fits the standard `    instance_class = "..."` line. No other attribute of that resource is named exactly `instance_class`, so sed prints at most one line.
- Pipefail and SIGPIPE: there is no SIGPIPE in practice. head reads the single line sed prints, and sed never writes again. Even a theoretical SIGPIPE or a `state show` failure makes the assignment fail under `set -e`, so the script stops before any plan (fails closed).
- The README Cleanup paragraph (lines 668-671) describes the provisioned behaviour correctly. Its serverless gap is in new finding 1.

Finding 3 (MINOR): CLOSED.
- Both fakes now throw `GraphLoadNotFound(loadId, null)`: InMemoryGraph.scala:524 and FileGraph.scala:370.
- Every caller of `GraphLoader.status` in the repository was checked: storage main, its tests, rag BenchmarkWorld:382, and tests/integration/KnownGraphReadSpec:249. Only FileGraphSpec:296 expected MalformedItem from an unknown load ID, and it now intercepts GraphLoadNotFound. The others either ask for IDs they just started or delegate to the fake.
- Polling in `runJob` (lines 257-259) catches `NonFatal`, so it is unchanged.
- The Phase13LoaderSpec tests that pass the flag either have no load ID or a load ID listed in Watching, so the change does not affect them.
- New K32 case 6 (lines 187-199) runs the real FileGraph fake without the flag (Refused) and with it (attempt4 Loaded). It would fail on the old MalformedItem fake.

Finding 4 (MINOR): CLOSED. The test at K32ReloadUnknownLoadSpec:98-107 is renamed "K32 case 3b: runner-level, a non-GraphLoadNotFound exception that mentions the name refuses", which matches what it checks. The adapter mapping is still covered by NeptuneLoaderSpec:165-182.

Regressions: none found. The K32 logic is unchanged apart from the new case. plan.sh K31 lines 59, 92-94, 114-115, 165, 173, 209 and 220 are present as reviewed before. variables.tf:133-141 is unchanged. Storage-engineer's edits are all under modules/storage/**, and infra-engineer's are under scripts/** and infra/terraform/**, so ownership is clean. No constitutional files were touched. No secrets, endpoints or hardcoded account values were added.

ASSUMPTIONS:
- `terraform state show` accepts `-no-color` (the CLI's general flag handling removes it) and prints `instance_class = "<class>"` for this resource. Neither was observed. If the format differs, the class is empty and the script refuses, so it fails closed.
- `terraform state show` takes no state lock (it is read-only, like `state list`). Not verified.
RISKS:
- If `terraform state show` fails, the script stops with that command's exit status (for example 124 from timeout) and prints no `RESULT:` line, unlike the 1/2 exit-code contract. The existing `state list` at line 240 behaves the same, so this is not new.
- The cleanup state-read path is untested against real state. The human's `--list-only` run before the Phase 15 destroy is the first real test.
MANUAL ACTION REQUIRED: The human commits after accepting. The human runs `scripts/cleanup.sh --list-only` before any Phase 15 destroy with the writer at db.r6g.large, and checks that the change plan has no `aws_neptune_cluster_instance.writer` update.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human acceptance and commit of K31/K32. New finding 1 is optional follow-up for infra-engineer and does not block.

VERDICT: APPROVE

FINDINGS (ranked, most severe first)
| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MINOR | /home/majorandres/scholarchain/scripts/cleanup.sh:314-316 and :70; /home/majorandres/scholarchain/infra/terraform/README.md:668-671 | The writer in state is serverless: it was applied with `neptune_capacity_mode=serverless`, so its `instance_class` is `db.serverless`. Then the human runs `scripts/cleanup.sh --yes-destroy-course`. | cleanup carries neither `neptune_capacity_mode` nor the class, so the default `provisioned` applies (variables.tf:130). The change plan then modifies the writer in place from db.serverless to db.t4g.medium (modules/neptune/main.tf:77) and drops the cluster's serverless_v2 scaling block (main.tf:62-63). That is the same useless pre-destroy resize finding 2 fixed for r6g.large. The PRECHECK message "neptune_instance_class does not apply" is therefore wrong in that case. The README says "db.t4g.medium or db.r6g.large, else the script refuses", which also does not match the code: serverless is skipped, not refused. Cleanup still completes, since an in-place change passes `change_ok`. Serverless is not the chosen mode, and this behaviour existed before this change. Fix: on `db.serverless`, pass `-var neptune_capacity_mode=serverless`, and make the README name the serverless case. | infra-engineer | Re-read cleanup.sh:294-321 (tf_vars has no capacity_mode), variables.tf:127-131, modules/neptune/main.tf:19, 62-63 and 77, and README:668-671. |

FINDINGS BY OWNER
infra-engineer: 1
storage-engineer: none

Prior findings status: 1 CLOSED, 2 CLOSED (provisioned case; serverless residual is new finding 1), 3 CLOSED, 4 CLOSED.

---
Orchestrator notes (not part of the agent's report):
- VERDICT APPROVE. The K31 and K32 change set is ready for the human's commit.
- The new minor finding (serverless in cleanup.sh) is carried to the gate list. It does not block: serverless is not
  the chosen mode, and the behaviour predates K31.
