STATUS: COMPLETE
OWNER: domain-engineer
WORK ORDER: ScholarChain Phase 3, repair-03, domain-engineer part. Items: P3-15 N1 (Scala test only), N2, N3, N4, N5 (docs/agent-runs/phase-03/repair-03-prompt.md).
FILES CREATED: none
FILES MODIFIED (all under /home/majorandres/scholarchain/modules/core/src):
- main/scala/org/scholarchain/core/Hashing.scala
- main/scala/org/scholarchain/core/StableIds.scala
- main/scala/org/scholarchain/core/Validation.scala
- main/scala/org/scholarchain/core/Records.scala
- test/scala/org/scholarchain/core/StableIdSpec.scala
- test/scala/org/scholarchain/core/ValidationSpec.scala
COMMANDS RUN:
- `sbt -batch core/scalafmt core/Test/scalafmt core/test` (first run: 107 tests, 1 failure, see below)
- `sbt -batch core/test` (temporary-mutation run 1: 5 expected failures)
- `sbt -batch core/test` (temporary-mutation run 2, N5 only: 1 expected failure)
- `sbt -batch core/scalafmt core/Test/scalafmt`
- `sbt -batch check`
TEST RESULTS:
- Final `sbt check`, observed after my last source change: "Passed: Total 107, Failed 0, Errors 0, Passed 107" for core (Scala 3) and again for the sparkAnalytics 2.12 cross-build. It ends with "Test marker updated after 9 passing test tasks".
- Before: 102 per cross-build. Now 107: StableIdSpec 31, ValidationSpec 31, WireContractSpec 27, ConfigSpec 18. That is 3 new tests in StableIdSpec and 2 in ValidationSpec.
- Format check inside `sbt check` passed.
- First run after the fix: the existing test "a supported claim must cite evidence" failed. Its Unsupported claim kept the old claimId after `evidenceIds = Nil`, so the new recompute check flagged it. I fixed the test by giving that claim `StableIds.claimId(ClaimText, Nil)`. It is not a production change.
VALIDATION RESULTS (fail-before evidence, all observed):
- Method: after the tests passed with the fixes in place, I temporarily reverted the fixes with Edit, ran `sbt core/test`, then restored each one with Edit. I re-read the source to confirm the restores. The final `sbt check` passed on the restored tree.
- Mutation run 1 (5 failures, 102 passed):
  - N1 test failed with `(?i)` changed to `(?iu)`, which makes Java fold Unicode case like Python. At HEAD the Scala regex is already ASCII-only, so the N1 test passes on the unmutated code. It is a pin test that guards against a Unicode-folding regression, not a fix.
  - N2 test failed with `trimAsciiWhitespace(raw)` replaced by `raw.trim`.
  - N3 test failed with the NFC step removed from `ByteOrder.sortedDistinct` and from the `queryPlanId` parameters.
  - N4 test failed ("planId does not match" expected, got no violations) with `Checks.recomputed` made a no-op.
  - N5 test failed with the check removed, but the test then still used the old ID, so the failure was incidental. I rewrote the test so the ID is recomputed for `Some("")`, so only the new rule can reject it.
- Mutation run 2 (N5 only, after the rewrite): the new N5 test failed with "expected a violation containing 'metricVersion must be non-empty', got List()".
- Pinned values: no pinned value changed. No test in StableIdSpec or WireContractSpec failed after the N3 change, and I did not edit any pin or any file under src/test/resources/wire/**. No ASCII-only pinned ID changed, and no non-ASCII pin existed to change. The list is empty.
- Wire files: none touched.
- Shell writes: none. I made every change with Edit. scalafmt (run through sbt) reformatted my files, which is a tool write inside modules/core, not a shell redirect. The tool's message for the first format run was "Reformatted 2 Scala sources".
ASSUMPTIONS:
- N4: I implemented the recompute as a shared `Checks.recomputed(name, actual, expected)`. It turns an `IllegalArgumentException` from the ID function (a field containing U+001F) into a violation, so the validator never throws.
  - Bundle ID is recomputed from `planId` and the `evidenceId`s of `items`.
  - Response ID is recomputed from `planId`, `bundleId` and the `claimId`s of `claims`.
  - Claim ID is recomputed from `text` and `evidenceIds`.
  - Plan ID is recomputed from `operation`, `templateId`, `window` and `parameters`.
- N5: "empty" means blank (`nonEmpty` trims), so `Some("  ")` is also rejected.
- N3 and plan parameters: keys and values are NFC-normalized, de-duplicated, and sorted by (key, value) in byte order. Sorting by value as well makes the result deterministic when two keys collapse to the same NFC key. For ASCII inputs the output is identical to before.
- N1: the Scala side needs no code change. The dataset-engineer owns the Python `re.ASCII` fix.
RISKS:
- `queryPlanId` now de-duplicates identical (key, value) pairs after NFC. This can only matter for two keys that are NFC-equal, which a `Map` of NFC-different strings can hold. The ASCII behaviour is unchanged.
- The validators for plan, bundle, claim and response are now stricter. Any producer that built those IDs with other parts will be rejected. No producers exist yet.
- Not run: the dataset checks, `git status`, and combined-tree validation, which the orchestrator runs. I did not read the order-sensitive Python side.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Orchestrator's combined-tree validation, then code-reviewer re-review.

Contract changes
- ID formulas and wire formats: no `:v1` tag changed and no wire example changed.
- Behaviour change in ID encoding, for non-ASCII or non-NFC input only: list-valued ID parts are NFC-normalized before sort and de-duplication.
  - Affected functions: `graphEdgeId`, `evidenceId`, `runId`, `bundleId`, `claimId`, `responseId`, `researcherIdFromIdentity` (smallest member), and `queryPlanId` (parameters).
  - Consuming modules: hadoop, entityResolution, sparkAnalytics, storage, rag, services, integrationTests, all via core.
- Validator change (stricter), schema version 1 unchanged:
  - QueryPlan, EvidenceBundle, AnswerClaim and AnswerResponse now recompute their IDs.
  - EvidenceItem rejects `metricVersion = Some("")` or a blank value.
  - New helper `Checks.recomputed`.
  - Consumers: rag, services, storage (loaders that validate), hadoop and sparkAnalytics (any record reads).

Stable ID formulas (unchanged; only inputs are NFC-normalized before sort and de-duplication)
- sc-gedge, sc-evidence, sc-run, sc-bundle, sc-claim, sc-response: formulas as in the earlier repair, with the sorted ID lists now NFC-normalized first.
- sc-plan: `operation wire`, `templateId`, `window key or ""`, then each parameter as key then value (both NFC), ordered by (key, value) in byte order.

Configuration keys: none changed.

Full diff (assembled from my edits; modules/core is untracked in git, so `git diff` has no baseline. Formatting shown as scalafmt left it.)

--- a/modules/core/src/main/scala/org/scholarchain/core/Hashing.scala
+++ b/modules/core/src/main/scala/org/scholarchain/core/Hashing.scala
@@ object Hashing doc
-  * are sorted by [[ByteOrder]] and de-duplicated before they are appended.
+  * are NFC-normalized, then sorted by [[ByteOrder]] and de-duplicated, before they are appended.
@@ object ByteOrder
-  def sortedDistinct(xs: List[String]): List[String] = xs.distinct.sorted(ordering)
+  /** NFC-normalizes every element first, then de-duplicates and sorts by byte order, so
+    * canonically equivalent inputs give one list (N3).
+    */
+  def sortedDistinct(xs: List[String]): List[String] =
+    xs.map(Hashing.nfc).distinct.sorted(ordering)

--- a/modules/core/src/main/scala/org/scholarchain/core/StableIds.scala
+++ b/modules/core/src/main/scala/org/scholarchain/core/StableIds.scala
@@ queryPlanId doc and body
-two parts, key then value, in byte order of the key. Parts
+two parts, key then value, NFC-normalized, in byte order of (key, value). Parts
-        parameters.toList.sortBy(_._1)(ByteOrder.ordering).flatMap { case (k, v) => List(k, v) }
+        parameters.toList
+          .map { case (k, v) => (Hashing.nfc(k), Hashing.nfc(v)) }
+          .distinct
+          .sorted(Ordering.Tuple2(ByteOrder.ordering, ByteOrder.ordering))
+          .flatMap { case (k, v) => List(k, v) }

--- a/modules/core/src/main/scala/org/scholarchain/core/Validation.scala
+++ b/modules/core/src/main/scala/org/scholarchain/core/Validation.scala
@@ object Checks, before `pair`
+  /** The stored ID must equal the one recomputed from the record's fields. A field that the ID
+    * function rejects (for example one containing U+001F) is a violation, not an exception.
+    */
+  def recomputed(name: String, actual: String, expected: => String): List[String] =
+    try {
+      if (actual == expected) Nil
+      else List(name + " does not match the stable ID formula for its fields")
+    } catch {
+      case _: IllegalArgumentException =>
+        List(name + " cannot be recomputed: a field is not a valid ID part")
+    }

--- a/modules/core/src/main/scala/org/scholarchain/core/Records.scala
+++ b/modules/core/src/main/scala/org/scholarchain/core/Records.scala
@@ EvidenceItem validator
         Checks.idsCheck("subjectIds", r.subjectIds, Ids.isAnyNodeId),
+        r.metricVersion.toList.flatMap(m => Checks.nonEmpty("metricVersion", m)),
         Checks.nonEmpty("text", r.text),
@@ EvidenceBundle validator, after the planId idCheck
+      Checks.recomputed(
+        "bundleId",
+        r.bundleId,
+        StableIds.bundleId(r.planId, r.items.map(_.evidenceId))
+      ),
@@ QueryPlan validator, after the planId idCheck
+      Checks.recomputed(
+        "planId",
+        r.planId,
+        StableIds.queryPlanId(r.operation, r.templateId, r.window, r.parameters)
+      ),
@@ AnswerClaim validator, after the claimId idCheck
+      Checks.recomputed("claimId", r.claimId, StableIds.claimId(r.text, r.evidenceIds)),
@@ AnswerResponse validator, after the bundleId idCheck
+      Checks.recomputed(
+        "responseId",
+        r.responseId,
+        StableIds.responseId(r.planId, r.bundleId, r.claims.map(_.claimId))
+      ),

--- a/modules/core/src/test/scala/org/scholarchain/core/StableIdSpec.scala
+++ b/modules/core/src/test/scala/org/scholarchain/core/StableIdSpec.scala
@@ end of file, after the "ORCID normalization: the five agreed inputs" test
+  test("ORCID prefix matching is ASCII-only case-insensitive (N1)") {
+    def rejected(raw: String): Boolean =
+      try { StableIds.normalizeOrcid(raw); false }
+      catch { case _: IllegalArgumentException => true }
+    assert(rejected("http\u017f://orcid.org/0000-0002-1825-0097")) // long s folds to s
+    assert(rejected("https://orc\u0131d.org/0000-0002-1825-0097")) // dotless i folds to i
+    assert(rejected("https://orc\u0130d.org/0000-0002-1825-0097")) // dotted capital I folds to i
+  }
+
+  test("ORCID trim is ASCII whitespace only: a C0 control is not trimmed (N2)") {
+    // String.trim would strip U+001C (any char <= U+0020); the ASCII-whitespace rule must not.
+    def rejected(raw: String): Boolean = (same helper)
+    assert(rejected("\u001c0000-0002-1825-0097"))
+    assert(rejected("0000-0002-1825-0097\u001c"))
+    assert(rejected("\u001chttps://orcid.org/0000-0002-1825-0097"))
+    assertEquals(StableIds.normalizeOrcid("\u000b0000-0002-1825-0097\f"), "0000-0002-1825-0097")
+  }
+
+  test("list parts are NFC-normalized before sorting and de-duplication (N3)") {
+    val composed = "doi:10.1000/\u00e1"
+    val decomposed = "doi:10.1000/a\u0301"
+    val b = "doi:10.1000/b"
+    assertNotEquals(composed, decomposed)
+    def ev(subjects: List[String]) =
+      StableIds.evidenceId(EvidenceType.Publication, EvidenceHash, None, None, subjects)
+    val one = ev(List(b, composed))
+    assertEquals(ev(List(b, decomposed)), one)
+    assertEquals(ev(List(decomposed, b)), one)
+    assertEquals(ev(List(composed, decomposed, b)), one)
+    assertEquals(ByteOrder.sortedDistinct(List(b, decomposed, composed)), List(b, composed))
+    (bundleId, claimId, responseId and graphEdgeId equality cases for b/decomposed vs b/composed)
+    (queryPlanId: Map("b"->"1","a\u0301"->"2") equals Map("b"->"1","\u00e1"->"2"); Map("k"->"a\u0301") equals Map("k"->"\u00e1"))
+  }

--- a/modules/core/src/test/scala/org/scholarchain/core/ValidationSpec.scala
+++ b/modules/core/src/test/scala/org/scholarchain/core/ValidationSpec.scala
@@ "a supported claim must cite evidence" (adapted to the new recompute rule)
-    assertEquals(errs(claim.copy(status = VerificationStatus.Unsupported, evidenceIds = Nil)), Nil)
+    assertEquals(
+      errs(
+        claim.copy(
+          claimId = StableIds.claimId(ClaimText, Nil),
+          status = VerificationStatus.Unsupported,
+          evidenceIds = Nil
+        )
+      ),
+      Nil
+    )
@@ before the "DBLP researcher IDs and work IDs are not interchangeable" test
+  test("an empty metricVersion is invalid; None is the only absent form (N5)") {
+    // the ID is recomputed for the empty value, so only the empty-metricVersion rule can reject it
+    def withMetric(m: String): EvidenceItem = evidence.copy(metricVersion = Some(m), evidenceId = StableIds.evidenceId(evidence.evidenceType, evidence.contentHash, evidence.window, Some(m), evidence.subjectIds))
+    assertEquals(errs(withMetric(MetricVersion)), Nil)
+    assertRejected(withMetric(""), "metricVersion must be non-empty")
+    assertRejected(withMetric("  "), "metricVersion must be non-empty")
+    assertEquals(errs(evidence.copy(metricVersion = None, evidenceId = evidenceIdNoMetric)), Nil)
+  }
+
+  private val OtherPlanId: String =
+    StableIds.queryPlanId(QueryOperation.CoauthorLookup, "other", None, Map.empty)
+
+  private def evidenceIdNoMetric: String =
+    StableIds.evidenceId(evidence.evidenceType, evidence.contentHash, evidence.window, None, evidence.subjectIds)
+
+  test("plan, bundle, claim and response IDs are recomputed from their fields (N4)") {
+    assertRejected(plan.copy(parameters = Map("researcherId" -> ResearcherB)), "planId does not match")
+    assertRejected(plan.copy(templateId = "other-template"), "planId does not match")
+    assertRejected(plan.copy(window = None), "planId does not match")
+    assertRejected(bundle.copy(items = Nil), "bundleId does not match")
+    assertRejected(bundle.copy(planId = OtherPlanId), "bundleId does not match")
+    assertRejected(claim.copy(text = "A different claim."), "claimId does not match")
+    assertRejected(claim.copy(evidenceIds = Nil), "claimId does not match")
+    assertRejected(response.copy(claims = Nil), "responseId does not match")
+    assertRejected(response.copy(planId = OtherPlanId), "responseId does not match")
+    assertRejected(claim.copy(text = "bad\u001fclaim"), "claimId cannot be recomputed")
+    assertRejected(plan.copy(parameters = Map("k" -> "a\u001fb")), "planId cannot be recomputed")
+  }

(The last two test blocks are shortened to one line per call here; the on-disk files hold the scalafmt-formatted multi-line versions, and are authoritative. Edits for the mutation runs were all reverted.)
