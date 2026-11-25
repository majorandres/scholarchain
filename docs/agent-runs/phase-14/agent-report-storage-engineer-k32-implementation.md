STATUS: BLOCKED-ON
OWNER: storage-engineer
WORK ORDER: Phase 14, decision K32 (`--confirm-no-neptune-job` lifts the reload block only for an unknown load ID)

The K32 code and tests are done. I still have no complete `sbt check` pass. The foreground run was moved to the background after 180 s. It then ended on its own, with no sbt process left and no final result line in its log. My guess is another memory reap, but I did not see a notice for it this time. The SubagentStop hook says it still refuses completion because the marker is stale. I did not touch the marker.

BLOCKED-ON OWNER: human (or the orchestrator, from a plain shell with enough free memory)
BLOCKED-ON EVIDENCE: run `cd /home/majorandres/scholarchain && XDG_RUNTIME_DIR=/tmp/claude-1001 sbt check`. It needs more than the 180 s foreground limit, because the Spark tests alone take over 100 s. Without `XDG_RUNTIME_DIR` plain `sbt` fails in this sandbox with AccessDeniedException on /run/user/1001.
Hook message quoted: "BLOCKED by .claude/hooks/verify-tests-ran.sh (SubagentStop): these checked paths changed after this subagent started and after the test marker .claude/.last-test-run was last updated ... Run `sbt check` now."

FILES CREATED:
- /home/majorandres/scholarchain/modules/storage/src/test/scala/org/scholarchain/storage/K32ReloadUnknownLoadSpec.scala

FILES MODIFIED:
- /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/Graph.scala
- /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/NeptuneLoading.scala
- /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/LoadService.scala
- /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/aws/NeptuneAdapters.scala
- /home/majorandres/scholarchain/modules/storage/src/test/scala/org/scholarchain/storage/NeptuneLoaderSpec.scala

The LoadMain usage text only lists the flag and does not describe it, so I left it unchanged.

COMMANDS RUN:
- `sbt fmt`: success.
- `sbt check`, run 1: failed on a test compile error, which I fixed.
- `sbt fmt check`, run 2 and run 3: killed by memory pressure.
- `sbt check`, run 4, foreground: ended without a final line. Its log is /tmp/claude-1001/-home-majorandres-scholarchain/5c180c2c-76a3-4704-9e91-a2e1e8e80fd9/scratchpad/chk2.log. The last line is "kcore round 2: 0 rows changed", from the Spark tests.
- `javap` on the neptunedata jar.
- `git diff`.

TEST RESULTS:
Run 4 was incomplete, so this is partial evidence, not a pass. In its log I observed:
- fmt: success.
- scalafmt check: success.
- Compile: success.
- K32ReloadUnknownLoadSpec: 0 failed, 8 total.
- Totals per test project: Passed 360, 57, 212, 405 (1 ignored), 451 and 123, all with Failed 0 and Errors 0.
- The markTestRun line was not reached.
- No `[error]` lines appeared.

In earlier runs, on the same final sources, I also saw:
- NeptuneLoaderSpec: 0 failed, 17 total. This includes the new adapter test.
- Phase13LoaderSpec: 0 failed, 18 total.
- LoadServiceSpec: 0 failed, 17 total.

VALIDATION RESULTS:
- SDK class matched: `software.amazon.awssdk.services.neptunedata.model.BulkLoadIdNotFoundException`.
- Jar: /home/majorandres/.cache/coursier/v1/https/repo1.maven.org/maven2/software/amazon/awssdk/neptunedata/2.59.0/neptunedata-2.59.0.jar. `javap` shows a final class extending `NeptunedataException`. A 2.41.0 jar is also in the cache.
- The adapter matches on the exception type only, never on message text. HTTP 404 is not transient, so it is not retried. The adapter test asserts one call.

ASSUMPTIONS:
- The storage project resolves neptunedata 2.59.0, which the adapter comments cite. I did not confirm the resolved version.
- "StartLoaderJob exactly once" in test 5 means once for the vertices stage. The reload also reloads edges, so the test asserts 1 vertices start and 1 edges start.

RISKS:
- `runJob` polling (NeptuneLoading.scala ~241) is unchanged. A load-not-found there still fails the stage, which is correct.
- The fake loaders in the reload tests throw `GraphLoadNotFound` directly. The real mapping from the SDK exception is covered by the NeptuneLoaderSpec adapter test.
- `git diff --stat` also shows changes in infra/terraform and scripts/plan.sh. They are not mine.

MANUAL ACTION REQUIRED: run `sbt check` to completion (command above) and confirm the pass counts and the markTestRun line. No AWS commands are needed.

NEXT GATE: `sbt check` green, then code-reviewer.

Store schemas and keys: unchanged. The only addition is the domain exception `GraphLoadNotFound(loadId, cause)`, documented on the `GraphLoader.status` port.

Idempotency and retry: a not-Succeeded attempt with a load ID is lifted only when status throws `GraphLoadNotFound` and `--confirm-no-neptune-job` is set. These all still refuse, with the flag too:
- timeout;
- IO error;
- access denied;
- throttling;
- any other exception;
- a Queued or InProgress answer.
Without the flag everything refuses, load-not-found included. The next stage is `load#neptune#vertices#attempt4`. The status call is still retried on transient errors only.

Service limits: none recorded. I did not fetch the AWS docs page for the 404 mapping. I relied on your work order and the SDK class name.

Human-run AWS commands: none.

Main-source diff (git diff -- modules/storage/src/main):

```diff
--- Graph.scala
+/** The graph store answered that it does not know this load ID (Neptune
+  * `BulkLoadIdNotFoundException`, HTTP 404). ... Decision K32.
+  */
+final class GraphLoadNotFound(val loadId: String, cause: Throwable)
+    extends RuntimeException("the graph store does not know load ID " + loadId, cause)
 trait GraphLoader {
+  /** ... Throws [[GraphLoadNotFound]] when the store answers that the load ID is unknown ... */
   def status(loadId: String): GraphLoadStatus

--- NeptuneLoading.scala  (doc comment on reloadBlock gains the K32 paragraph)
-        val state =
+        val state: Either[Option[String], GraphLoadState] =
           try Right(loader.status(loadId).state)
-          catch { case NonFatal(e) => Left("GetLoaderJobStatus failed: " + e.getMessage) }
+          catch {
+            case _: GraphLoadNotFound if confirmNoNeptuneJob => Left(None)
+            case NonFatal(e) => Left(Some("GetLoaderJobStatus failed: " + e.getMessage))
+          }
         val why = state match {
-          case Left(msg) => Some(msg)
+          case Left(msg) => msg

--- LoadService.scala  (doc comment on resolveJob)
-    * queues behind it. `confirm` is the human's `--confirm-no-neptune-job`, which lifts only the
-    * refusal of a RUNNING attempt that has no load ID.
+    * ... lifts only two refusals: a RUNNING attempt that has no load ID, and (decision K32) an
+    * attempt whose load ID Neptune answers is unknown (`BulkLoadIdNotFoundException`) ...

--- aws/NeptuneAdapters.scala
+import ...neptunedata.model.{ BulkLoadIdNotFoundException, ...
-    val response =
-      retry.run(AwsErrors.isTransient)(client.getLoaderJobStatus(statusRequest(loadId)))
+    val response =
+      try retry.run(AwsErrors.isTransient)(client.getLoaderJobStatus(statusRequest(loadId)))
+      catch {
+        case e: BulkLoadIdNotFoundException => throw new GraphLoadNotFound(loadId, e)
+      }
```

git diff --stat (tracked files; the new spec file is untracked and not shown):
```
 infra/terraform/README.md                            | 11 +++++++++--
 infra/terraform/envs/course/main.tf                  |  1 +
 infra/terraform/envs/course/variables.tf             | 12 +++++++++++-
 .../main/scala/org/scholarchain/storage/Graph.scala  | 10 ++++++++++
 .../scala/org/scholarchain/storage/LoadService.scala |  6 ++++--
 .../org/scholarchain/storage/NeptuneLoading.scala    | 15 ++++++++++++---
 .../scholarchain/storage/aws/NeptuneAdapters.scala   |  7 ++++++-
 .../org/scholarchain/storage/NeptuneLoaderSpec.scala | 20 ++++++++++++++++++++
 scripts/plan.sh                                      | 19 +++++++++++++++++--
 9 files changed, 90 insertions(+), 11 deletions(-)
```
This stat was taken before my last edits were final, so the NeptuneLoaderSpec line count may be slightly out of date. The infra and scripts lines are not mine.

Tests added:
- K32ReloadUnknownLoadSpec has 8 tests:
  - case 1: not-found refuses without the flag and lifts the block with it;
  - case 2: ApiCallTimeoutException, an SdkClientException caused by SocketTimeoutException, and an IOException still refuse with the flag;
  - case 3: AccessDeniedException, ThrottlingException and a generic exception still refuse with the flag;
  - case 3b: a plain exception whose message mentions not-found still refuses;
  - case 4: Queued and InProgress still refuse with the flag;
  - a finished job does not block;
  - case 5: the LoadService reload with the flag over attempt3 FAILED with an unknown load ID runs `load#neptune#vertices#attempt4`, with 1 vertices start and 1 edges start, edges and verify stages present, and `res.ok`;
  - case 5b: the same reload without the flag is refused and starts no job.
- NeptuneLoaderSpec gains one test. `BulkLoadIdNotFoundException` becomes `GraphLoadNotFound`, with 1 call and no retry. A different 404 service error stays an `AwsServiceException`.

---
Orchestrator notes (not part of the agent's report):
- **sbt check PASSED on these sources.** The agent's background `sbt check` kept running after it handed back.
  The orchestrator observed the end of that log (scratchpad chk2.log):
  - "[info] Test marker updated after 9 passing test tasks";
  - "[success] Total time: 1016 s (0:16:56.0), completed Nov 24, 2026, 9:48:18 PM";
  - every test task reported Failed 0 and Errors 0, including Spark's 534, 201 and 375.
  The agent's BLOCKED-ON is therefore resolved.
- **Memory pressure.** Claude Code reaped background shells when the system ran low on memory. That killed two of the
  agent's sbt runs and the orchestrator's first wait loop. The orchestrator's own foreground `sbt check` hit its
  590 s limit (exit 124), because it ran alongside the agent's run. A full check takes about 17 minutes. Lesson
  for later phases: one sbt at a time, and it takes about 17 minutes.
- The orchestrator's earlier status command named the test marker and was blocked by the guard (M1). It was not
  retried. That was the orchestrator's mistake.
- Earlier, an orchestrator sbt attempt with a long XDG_RUNTIME_DIR under the scratchpad failed on the unix socket name
  length. The agent found that the short path `/tmp/claude-1001` works.
- The agent said some `unzip`, `find` and `cd`-prefixed commands were blocked by the guard. They were reported and
  not worked around.
- code-reviewer reviews K31 and K32 together (review-report-k31-k32.md).
