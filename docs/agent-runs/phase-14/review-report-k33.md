STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 14, decision K33. Read-only review of the uncommitted storage working tree before the human commits it.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). I could not run `git diff`, so I reviewed the current file contents against the K32 behaviour described in the work order and the surviving K32 tests and scaladoc.
TEST RESULTS: as reported in the work order, not observed by me: `sbt check` passed, storage Total 427, Failed 0, "Test marker updated after 9 passing test tasks", [success] 12:34:59 local.
VALIDATION RESULTS: I checked the seven items in the work order against the files.
1. The match is exactly as narrow as the rule. `AwsClients.scala:145-153` requires all of:
   - an `AwsServiceException` with `statusCode() == 400` and a non-null loadId;
   - an error code that is exactly `InvalidParameterException` or `BadRequestException`;
   - a message containing the fixed text `"The load with id = " + loadId + " does not exist"`.

   Because of the `" does not exist"` suffix, a longer ID that starts with this one (Id+"9") cannot match. Because of the `"id = "` prefix, an ID that ends with this one cannot match either. Null details, a null code or a null message all give false. The message comes from `errorMessage` and falls back to `getMessage` only when `errorMessage` is null. Both have to contain the same fixed text, so the message source cannot widen the match. It is a plain `String.contains`, so there is no regex or injection surface. The adapter catch at `NeptuneAdapters.scala:187` also requires the type `NeptunedataException`.
2. Retries are unaffected. The catch sits outside `retry.run` (`NeptuneAdapters.scala:181-189`). A 400 with these codes is not transient (`AwsClients.scala:155-158`: not throttling, below 500, code not in `TransientCodes`), so `Retry.scala:72` rethrows it unwrapped on the first attempt, and the test checks `stub.calls == 1`. A 5xx ends as `RetriesExhausted`, which is not a `NeptunedataException`, so it is not mapped.
3. The `reloadBlock` case order is correct (`NeptuneLoading.scala:154-171`). `Left(None)` comes only from `GraphLoadNotFound` with the flag. Without the flag the refusal names the flag and describes the cause. `NonFatal` refuses. `Queued` and `InProgress` refuse.
4. `describe` (`AwsClients.scala:128-137`) only adds the class name, the HTTP status and the error code to `getMessage`, which was already being printed. It handles a null throwable, null details and a null code ("?"). A null message is printed as "null". It cannot throw in any realistic case.
5. Layering is acceptable. Code in the base `storage` package already imports `storage.aws.AwsErrors` (`StorageFailure.scala:3`, `LoadMain.scala:4`). This is inside one module and changes no cross-module contract.
6. The tests would fail without the change. The adapter mapping tests (all three exception kinds and the live message shape), the runner "lifts with the flag" test, the LoadService attempt4 test and the "HTTP 400" refusal-text assertions all depend on the new code. The required cases are covered:
   - the matching 400 lifts the block with the flag;
   - another ID, a prefix-sharing ID, other text, a 500, a 404, AccessDenied, a null code, null details and a null message are not mapped, and they still refuse with the flag;
   - the matching 400 without the flag refuses and starts no job.

   Test names match what they check.
7. The README is accurate. Two scaladoc inaccuracies are listed as findings 1 and 2.
ASSUMPTIONS: That the code K32 shipped in 0c8921f is what the K32 scaladoc and tests describe. I could not diff, and the K31/K32 re-review report has no detail on `status` or the refusal text. That the neptunedata SDK gives every service error the `NeptunedataException` type, which is standard for SDK v2 service clients.
RISKS: The live error code is not confirmed in the work order. The human's quote shows only the message and the status. If the live answer carries a code other than `InvalidParameterException` or `BadRequestException` (or a null code), `--confirm-no-neptune-job` still never applies. It would fail closed, and the new refusal text would now show the code. This follows the rule as written, so it is not a defect.
MANUAL ACTION REQUIRED: Before relying on the flag, the human checks the code shown in the next live refusal text. If it is outside the two-item set, that needs a new decision.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: the human commits the change. The three MINOR doc and text findings can wait for a later storage-engineer pass.

VERDICT: APPROVE

FINDINGS (ranked, most severe first)
| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MINOR | modules/storage/src/main/scala/org/scholarchain/storage/AwsClients.scala:128-137 (used at NeptuneLoading.scala:165) | `GetLoaderJobStatus` throws a `NeptunedataException` with HTTP 503 and code `ServiceUnavailableException` on every attempt. The refusal text becomes "GetLoaderJobStatus failed: org.scholarchain.storage.RetriesExhausted: gave up after N attempts: NeptunedataException: ... (Service: Neptunedata, Status Code: 503, Request ID: ...)". The error code is missing because `describe` does not look at the cause, and the `RetriesExhausted` message (Retry.scala:20-25) uses `cause.getMessage`, which has no error code. | Diagnostics only, and it still fails closed. The K33 rule says the refusal text must show the exception class and the error code. That holds for an unwrapped AWS error, but not for a wrapped one. | storage-engineer | I re-read `Retry.scala:20-25` and `AwsClients.scala:128-137`. |
| 2 | MINOR | modules/storage/src/main/scala/org/scholarchain/storage/Graph.scala:262-263 | The scaladoc says the message "is exactly" the text. The code matches a substring (AwsClients.scala:151), and the K33 test "the live message shape" maps a message with an SDK suffix. | The doc overstates how strict the match is. A later maintainer could "fix" the code to use equality and break the live case. | storage-engineer | I re-read both locations. The README ("containing exactly") and NeptuneLoading.scala:143 are accurate. |
| 3 | MINOR | modules/storage/src/main/scala/org/scholarchain/storage/LoadService.scala:615-617 | The `resolveJob` scaladoc still says the flag lifts the block only for `BulkLoadIdNotFoundException`. This file is not in the changed set. | The doc is stale against K33. Behaviour is correct, because it goes through `reloadBlock`. | storage-engineer | I re-read lines 612-618. |

No CRITICAL or MAJOR finding. Ownership is clean: per the git status and the work order, every changed or new path is under `modules/storage/**` (storage-engineer). No constitutional file, build file or tool fence is touched.

FINDINGS BY OWNER
storage-engineer: 1, 2, 3

Relevant files:
- /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/aws/AwsClients.scala
- /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/aws/NeptuneAdapters.scala
- /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/NeptuneLoading.scala
- /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/Graph.scala
- /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/LoadService.scala
- /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/Retry.scala
- /home/majorandres/scholarchain/modules/storage/README.md
- /home/majorandres/scholarchain/modules/storage/src/test/scala/org/scholarchain/storage/K33ReloadUnknownLoad400Spec.scala

---
Orchestrator notes (not part of the agent's report):
- VERDICT APPROVE, no CRITICAL or MAJOR finding. The three MINOR findings (wrapped-error code missing from the
  refusal text, the "is exactly" scaladoc in Graph.scala, the stale resolveJob scaladoc) are deferred to a later
  storage-engineer pass and carried to the gate list: fixing them now would need another 17-min sbt check while the
  runtime bills, and none affects behaviour.
- The live error code of the 400 remains unconfirmed. If attempt 4 refuses again, the refusal text now names the
  class, HTTP status and error code; that goes back to the human as a new decision.
