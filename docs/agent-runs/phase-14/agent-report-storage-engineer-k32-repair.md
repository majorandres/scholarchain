STATUS: COMPLETE
OWNER: storage-engineer
WORK ORDER: Phase 14, K32 repair round 1 (review findings 1, 3, 4 in docs/agent-runs/phase-14/review-report-k31-k32.md). I did not read that report. I worked from the findings as you stated them.
FILES CREATED: none
FILES MODIFIED (all under /home/majorandres/scholarchain/modules/storage):
- README.md
- src/main/scala/org/scholarchain/storage/NeptuneLoading.scala
- src/main/scala/org/scholarchain/storage/fake/InMemoryGraph.scala
- src/main/scala/org/scholarchain/storage/fake/FileGraph.scala
- src/test/scala/org/scholarchain/storage/K32ReloadUnknownLoadSpec.scala
- src/test/scala/org/scholarchain/storage/FileGraphSpec.scala (its one MalformedItem expectation on the fake load-status path now expects GraphLoadNotFound)
COMMANDS RUN: `sbt fmt` (reformatted 1 Scala source). `sbt check` once, in the background, with XDG_RUNTIME_DIR=/tmp/claude-1001. Log: /tmp/claude-1001/-home-majorandres-scholarchain/5c180c2c-76a3-4704-9e91-a2e1e8e80fd9/scratchpad/check-k32r1.log. Read-only grep and git diff. No AWS calls. Nothing committed.

TEST RESULTS (from the log; exit code 0):
- Passed: Total lines, first pass: 406 (1 ignored), 360, 212, 57, 451, 123, 534, 375, 201. The first pass also printed nine "Total 0" lines.
- A later pass printed Total 50 (1 ignored), then 360, 212, 57, 406 (1 ignored), 451, 123, 534, 201, 375.
- No "[error]" lines.
- "Test marker updated after 9 passing test tasks"
- Final line: "[success] Total time: 1016 s (0:16:56.0), completed Nov 24, 2026, 10:27:39 PM"
- Not memory-killed.

VALIDATION RESULTS: The new and changed tests pass inside the totals above. I did not read the per-test lines separately.
ASSUMPTIONS:
- `LoadMain.fakeEnv(cfg, dir)` reopens the same FileGraph state in `dir`. K32 case 5 already relies on this.
- I did not search other modules for MalformedItem expectations from the fake status paths. Only modules/storage was in scope, and `sbt check` passed across all modules.
RISKS:
- In the not-found, no-flag message, the flag hint is appended inside the existing "(...)" reason text.
- It is named only for GraphLoadNotFound. The timeout, IO, denied and other messages are unchanged and do not name the flag.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer re-review of K32.

Changes by finding:
1. The README passage (lines ~73-81) now states the narrowed K32 rule.
   - The flag lifts (a) a RUNNING attempt with no load ID, and (b) a not-Succeeded attempt with a recorded load ID, only on BulkLoadIdNotFoundException (HTTP 404).
   - Every other status failure and a Queued or InProgress answer still refuse, with the flag too. Without the flag everything refuses, and the not-found refusal names the flag.
   - NeptuneLoading.reloadBlock now has a separate `case e: GraphLoadNotFound` for the no-flag path, which produces the message "GetLoaderJobStatus failed: <msg>; Neptune does not know load <id>. If the job ran on a cluster that no longer exists, run again with --confirm-no-neptune-job". The generic NonFatal branch is unchanged.
   - Tests: K32 case 1 asserts the not-found refusal names `--confirm-no-neptune-job`. Case 2, which covers timeout, SDK IO and IOException, asserts the no-flag refusal does not name it. Case 3b asserts the same for a non-GraphLoadNotFound exception.
2. `InMemoryGraph.status` and `FileGraph.loader.status` now throw `GraphLoadNotFound(loadId, null)`. The only caller or test that expected MalformedItem was FileGraphSpec ("unknown load IDs are refused"), and I updated it. New test K32 case 6: LoadService over a real fake graph, with the attempt-3 load ID `L-GONE` unknown to the fake.
   - Without the flag, the vertices stage is Refused.
   - With `--reload --confirm-no-neptune-job`, the vertices stage runs as `load#neptune#vertices#attempt4` and is Loaded.
3. Case 3b is renamed to "K32 case 3b: runner-level, a non-GraphLoadNotFound exception that mentions the name refuses".

Diff of the main and README changes (from `git diff`; the test-file hunks are described above):
README.md:
-  progress run again with `--reload --confirm-no-neptune-job` (also on `load-chunks`). The flag lifts only the
-  no-load-ID refusal, never one for a recorded load ID. No record is deleted. The
+  progress run again with `--reload --confirm-no-neptune-job` (also on `load-chunks`). The flag lifts exactly two
+  refusals (decision K32): (a) a RUNNING attempt with no load ID, and (b) a not-Succeeded attempt with a recorded
+  load ID, ONLY when Neptune answers that the load ID is unknown (`BulkLoadIdNotFoundException`, HTTP 404, for
+  example because the job ran on a cluster that no longer exists). Every other status failure (timeout, network or
+  IO error, access denied, throttling, any other error) and a Queued or InProgress answer still refuse, with the
+  flag too. Without the flag everything refuses; the not-found refusal names the flag. No record is deleted. The
NeptuneLoading.scala: the lines under "Decision K32" are the K32 scaladoc already in the working tree before this round. This round's change is the new catch case:
+            case e: GraphLoadNotFound                        =>
+              Left(Some("GetLoaderJobStatus failed: " + e.getMessage + "; Neptune does not know load " + loadId +
+                ". If the job ran on a cluster that no longer exists, run again with --confirm-no-neptune-job"))
FileGraph.scala: `-.getOrElse(throw new MalformedItem("unknown load ID " + loadId))` becomes `+.getOrElse(throw new GraphLoadNotFound(loadId, null))`
InMemoryGraph.scala: `-statuses.getOrElse(loadId, throw new MalformedItem("unknown load ID " + loadId))` becomes `+statuses.getOrElse(loadId, throw new GraphLoadNotFound(loadId, null))`
FileGraphSpec.scala: `-intercept[MalformedItem](g.loader.status("nope"))` becomes `+intercept[GraphLoadNotFound](g.loader.status("nope"))`
The git diff output also showed the earlier K32 working-tree changes to NeptuneLoading.scala. They are not part of this round.

Store schemas and keys: unchanged this round.
Idempotency and retry: unchanged. The reload block is fail-closed except for load-not-found with the flag.
Service limits: none recorded this round (unverified).
Human-run AWS commands: none.

---
Orchestrator notes (not part of the agent's report):
- The orchestrator observed the end of the same log: 9 passing test tasks, 0 failures, "Test marker updated after 9
  passing test tasks", "[success] Total time: 1016 s ... 10:27:39 PM". This was the only sbt process; none ran
  alongside it.
- Findings 1, 3 and 4 are addressed. Finding 2 is infra-engineer's (agent-report-infra-engineer-k31-repair.md). All
  four go to code-reviewer for a re-review (review-report-k31-k32-rereview.md).
