STATUS: COMPLETE
OWNER: storage-engineer
WORK ORDER: Phase 14, decision K33. A fresh Neptune cluster answers GetLoaderJobStatus for an unknown load ID with HTTP 400, not 404. That 400 is now mapped to GraphLoadNotFound under the exact narrow rule.
FILES CREATED:
- /home/majorandres/scholarchain/modules/storage/src/test/scala/org/scholarchain/storage/K33ReloadUnknownLoad400Spec.scala (21 tests)
FILES MODIFIED:
- /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/aws/AwsClients.scala (AwsErrors.describe and AwsErrors.isUnknownLoad400)
- /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/aws/NeptuneAdapters.scala (NeptuneBulkLoader.status)
- /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/NeptuneLoading.scala (reloadBlock refusal texts and scaladoc)
- /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/Graph.scala (scaladoc on GraphLoadNotFound and GraphLoader.status)
- /home/majorandres/scholarchain/modules/storage/README.md (K32 paragraph now states the K33 400 case)
COMMANDS RUN:
- `XDG_RUNTIME_DIR=/tmp/claude-1001 sbt fmt check` ran twice, because the first run failed. Output went to log files under /tmp/claude-1001.
- Read-only `grep`, `ls` and `git status`/`git diff`.
- No AWS calls. No commits. The test marker was not touched by me.
TEST RESULTS:
- Run 1 failed on one test in my new spec (K33 "status 500"). The test was wrong: a 5xx is retried and ends as RetriesExhausted, not an SDK error. I fixed the test only. No production change was needed.
- Run 2 (after the fix) passed. Storage module: "Passed: Total 427, Failed 0, Errors 0, Passed 427, Ignored 1" (run 1 had 426 passing, 1 failed). That includes the existing K32 tests (404 BulkLoadIdNotFoundException, flag cases) and NeptuneLoaderSpec.
- Other modules in run 2: Total 360, 212, 57, 451, 123, 534, 201 and 375, all Failed 0. Also one "Total 50, Passed 50, Ignored 1" line, which comes from a module I could not identify without raw log lines.
- "Test marker updated after 9 passing test tasks".
- Final line: "[success] Total time: 1028 s (0:17:08.0), completed Nov 25, 2026, 12:34:59 PM".
VALIDATION RESULTS: `sbt fmt` ran first. It reformatted my sources and left a warning-free build. `sbt check` passed after the last source change. One compiler warning in my new test (`isInstanceOf` on unrelated types) was removed in the fix.
ASSUMPTIONS:
- The live 400 carries awsErrorDetails errorCode "InvalidParameterException" or "BadRequestException". The work order stated this. I have not seen the real error body, so the error code is unverified against Neptune. The refusal text will now show the class, HTTP status and error code if it differs.
- Matching uses awsErrorDetails().errorMessage() when present, else getMessage. The live message "...does not exist (Service: Neptunedata, Status Code: 400, ...)" still contains the required substring. A test covers that shape.
RISKS:
- If the real error code is something else, such as "ValidationException", the flag still will not apply. By design it refuses and now names the code.
- The check requires the exact substring `The load with id = <id> does not exist`. A load ID that is a prefix of the asked ID does not match, because " does not exist" must follow the ID directly. A test covers this.
MANUAL ACTION REQUIRED: None from this change. The human reruns `LoadMain load --reload --confirm-no-neptune-job` for attempt 4 in a plain shell with the admin profile, as before. I ran no AWS command.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none. One of my read-only `ls` commands on the marker file was blocked by guard class M1. I dropped it and did not work around it. It has no effect on the work.
NEXT GATE: code-reviewer review, then the human reruns the Neptune load.

Store schemas and keys: unchanged. No store, key or index changes.

Idempotency and retry:
- NeptuneBulkLoader.status still keeps the mapping catch outside retry.run.
- A 400 is not transient: AwsErrors.isTransient needs status 500 or above, a throttling error, or a code in TransientCodes. A test asserts it, and the adapter test shows one call for the matching 400.
- Other 5xx errors are still retried and end as RetriesExhausted, which is not mapped.
- StartLoaderJob retry rules are unchanged.

Service limits: none recorded or changed. The Neptune error shape for an unknown load ID (HTTP 400, "The load with id = X does not exist") comes from the work order's live observation. I did not verify it myself.

Human-run AWS commands: none new.

Behavior summary:
- NeptuneBulkLoader.status maps to GraphLoadNotFound(loadId, e) in two cases. (a) The exception is BulkLoadIdNotFoundException (unchanged). (b) The exception is a NeptunedataException (this covers the InvalidParameterException and BadRequestException subclasses) and AwsErrors.isUnknownLoad400 holds: status 400, error code InvalidParameterException or BadRequestException, and a message containing "The load with id = " + loadId + " does not exist". The check is null-safe.
- Every other exception still refuses, with or without the flag.
- Both "GetLoaderJobStatus failed" refusal branches in reloadBlock now use AwsErrors.describe. It prints the class name and, for an AwsServiceException, "(HTTP <status>, error code <code>)". For GraphLoadNotFound the text also describes the cause. AwsErrors is in the same module, so layering is unchanged. The not-found-without-flag refusal still names --confirm-no-neptune-job.
- The K33 spec covers, through the real NeptuneBulkLoader with a stub client:
  - The matching 400 maps for InvalidParameterException, BadRequestException and plain NeptunedataException, with one call and no retry.
  - The live message shape with the SDK suffix maps.
  - These stay unmapped: another load ID, a prefix-sharing ID, other 400 text, status 500, status 404 with a plain class, AccessDeniedException, null code, null details, null message.
  - The matching 400 refuses without the flag and the text names the flag, the class and HTTP 400.
  - The matching 400 lifts the block with the flag, for both subclasses.
  - Four non-matching cases still refuse with the flag.
  - The non-mapped AWS refusal text contains the class name, HTTP 400 and AccessDeniedException. A non-AWS IOException refusal contains its class name.
  - At LoadService level, the flag with the 400 answer runs attempt4 and starts a vertex job. Without the flag the vertex stage is Refused and starts no job.

Git diff of main sources (git diff -- modules/storage/src/main):
```
--- Graph.scala
 /** The graph store answered that it does not know this load ID (Neptune
-  * `BulkLoadIdNotFoundException`, HTTP 404). It is the only status failure that says "no such job";
-  * every other failure leaves the job's fate unknown. Decision K32.
+  * `BulkLoadIdNotFoundException`, HTTP 404, or, decision K33, an HTTP 400
+  * `InvalidParameterException` or `BadRequestException` whose message is exactly "The load with id =
+  * <this id> does not exist"). It is the only status failure that says "no such job"; every other
+  * failure leaves the job's fate unknown. Decisions K32, K33.
...
-    * is unknown, and any other exception when the status cannot be read.
+    * is unknown (Neptune: 404 `BulkLoadIdNotFoundException`, or the K33 400 naming this load ID),
+    * and any other exception when the status cannot be read.
--- NeptuneLoading.scala
+import org.scholarchain.storage.aws.AwsErrors
 (reloadBlock scaladoc extended with the K33 400 case)
-                  "GetLoaderJobStatus failed: " + e.getMessage + "; Neptune does not know load " +
+                  "GetLoaderJobStatus failed: " + AwsErrors.describe(e) + " (cause: " +
+                    AwsErrors.describe(e.getCause) + "); Neptune does not know load " +
-            case NonFatal(e) => Left(Some("GetLoaderJobStatus failed: " + e.getMessage))
+            case NonFatal(e) => Left(Some("GetLoaderJobStatus failed: " + AwsErrors.describe(e)))
--- aws/AwsClients.scala (object AwsErrors)
+  def describe(t: Throwable): String =
+    if (t == null) "null"
+    else t match {
+      case e: AwsServiceException =>
+        val code = Option(e.awsErrorDetails()).flatMap(d => Option(d.errorCode())).getOrElse("?")
+        t.getClass.getName + " (HTTP " + e.statusCode() + ", error code " + code + "): " + t.getMessage
+      case _ => t.getClass.getName + ": " + t.getMessage
+    }
+  def isUnknownLoad400(t: Throwable, loadId: String): Boolean = t match {
+    case e: AwsServiceException if loadId != null && e.statusCode() == 400 =>
+      val details = Option(e.awsErrorDetails())
+      val code = details.flatMap(d => Option(d.errorCode()))
+      val msg = details.flatMap(d => Option(d.errorMessage())).orElse(Option(e.getMessage))
+      code.exists(c => c == "InvalidParameterException" || c == "BadRequestException") &&
+      msg.exists(_.contains("The load with id = " + loadId + " does not exist"))
+    case _ => false
+  }
--- aws/NeptuneAdapters.scala (NeptuneBulkLoader.status)
+  NeptunedataException,            (import)
         case e: BulkLoadIdNotFoundException => throw new GraphLoadNotFound(loadId, e)
+        case e: NeptunedataException if AwsErrors.isUnknownLoad400(e, loadId) =>
+          throw new GraphLoadNotFound(loadId, e)
```
(Abbreviated for the describe body formatting. The committed-tree diff is available with `git diff -- modules/storage/src/main`.)

---
Orchestrator notes (not part of the agent's report):
- The orchestrator read the summary lines of /tmp/claude-1001/k33-sbt2.log: 9 passing totals including storage 427
  (Failed 0, Ignored 1), "Test marker updated after 9 passing test tasks", "[success] Total time: 1028 s ...
  12:34:59 PM". No Scala source under modules/ is newer than that log. git status shows exactly the 5 modified files
  and the 1 new spec.
- After the report, two of the agent's background wait shells were still running; the orchestrator stopped the agent
  task, and no sbt or wait process remains.
- Sent to code-reviewer (review-report-k33.md).
