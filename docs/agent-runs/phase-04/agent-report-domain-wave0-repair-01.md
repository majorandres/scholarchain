STATUS: COMPLETE
OWNER: domain-engineer
WORK ORDER: Phase 4, wave 0, repair-01. Add author positions and mention-level endpoints to CoauthorPairCandidate.
FILES CREATED: none
FILES MODIFIED (this repair, all under modules/core/**):
- modules/core/src/main/scala/org/scholarchain/core/Records.scala
- modules/core/src/main/scala/org/scholarchain/core/Hashing.scala
- modules/core/src/test/resources/wire/CoauthorPairCandidate.json
- modules/core/src/test/scala/org/scholarchain/core/Samples.scala
- modules/core/src/test/scala/org/scholarchain/core/ValidationSpec.scala
COMMANDS RUN:
- sbt check, three times. The first run failed scalafmtCheck on Records.scala.
- sbt core/scalafmt core/Test/scalafmt. It reformatted 1 source file, which is a deviation from "Write or Edit only". Only sbt's formatter wrote, and only to a file I had already edited.
- sbt check again. It passed.
- git diff and git status, for inspection.
- All file changes were made with Edit. I made no shell writes.
TEST RESULTS: The final `sbt check` passed and updated the test marker ("Test marker updated after 9 passing test tasks"). Core ran 118 tests on each of two cross-builds, with 0 failed and 0 errors. The 118 split as StableIdSpec 31, ValidationSpec 38 (was 35), WireContractSpec 29 and ConfigSpec 20. The other modules have no tests (0).
VALIDATION RESULTS:
- Five new or changed tests cover item 5.
  - The three new tests in ValidationSpec are "pair positions travel with their endpoints when canonically ordered" (including the JSON round trip), "rejects negative or equal pair positions", and "accepts a mention-mention pair and rejects a mixed mention-researcher pair".
  - The existing "rejects a self-pair" and "rejects a reversed undirected pair" tests still pass, and the self-pair test still covers the pair.
  - The frozen CoauthorPairCandidate wire example, checked by WireContractSpec, now contains positionA 0 and positionB 1.
- The tests could not compile without the change, because they use the new fields and the new helper. I did not run them against the old code.
ASSUMPTIONS:
- Wire field order is the case-class order: schemaVersion, researcherA, researcherB, workId, year, positionA, positionB, provenance.
- A mixed-kind pair is reported with one error line. Malformed endpoints get the existing "malformed stable ID" error.
- positionA == positionB is rejected even for a mention-level pair. Two authors of one work cannot share a position.
RISKS:
- The change is breaking in shape but not in version, because schemaVersion stays 1 (same reasoning as P3-1). Any JSON written without positionA or positionB will not parse. No producer or consumer exists today. The human should confirm this routing decision at the gate.
- Pair validation does not check that a position agrees with the mention ID. A mention ID hashes the position (`StableIds.mentionId(source, snapshot, sourceRecordId, position)`) and cannot be inverted, so the positions are trusted.
- The field names researcherA and researcherB hold mention IDs before resolution. This is documented in the scaladoc only.
MANUAL ACTION REQUIRED: The human confirms the orchestrator routing decision (items 1 to 4) at the Phase 4 gate.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Wave 1 (hadoop-engineer, entity-resolution-engineer), then the Phase 4 gate.

Contract changes:
- CoauthorPairCandidate (schemaVersion stays 1) gains `positionA: Int` and `positionB: Int`, placed after `year`. Its endpoints may now be mention IDs or researcher IDs, both of the same kind. Consumers: hadoop (J07/J08 producers), sparkAnalytics (reads it after resolution), entityResolution and integrationTests (tests/**).
- The new helper `UndirectedPair.canonicalWithPositions` is additive.
- The frozen example `CoauthorPairCandidate.json` is updated. No other frozen example changed.

Stable ID formulas: unchanged.

Configuration keys: unchanged.

Pair contract for wave 1 (paste to hadoop-engineer):
Emit one CoauthorPairCandidate (schemaVersion 1) per unordered pair of authors of a work. At J07/J08 time the endpoints are mention IDs (`StableIds.mentionId(source, snapshot, sourceRecordId, position)`), so researcherA and researcherB hold `sc-mention:v1:...` values. Both endpoints must be mention IDs. Mixed kinds are rejected. The record carries workId, year, positionA and positionB, plus provenance. positionA and positionB are the 0-based author positions in the work's author sequence of the endpoint held in researcherA and in researcherB. Do not order pairs yourself. Call `UndirectedPair.canonicalWithPositions(idA, posA, idB, posB)`. It returns `Option[((firstId, firstPos), (secondId, secondPos))]`, ordered by UTF-8 byte order with each position kept with its ID. It returns None for a self-pair, which you must drop (count it in a counter). Put the first tuple into researcherA and positionA, and the second into researcherB and positionB. Validation requires positionA >= 0, positionB >= 0 and positionA != positionB. Mapping mentions to researchers is Spark's later job, using the J03/J04 identity links. Pair order is canonical, but a pair is not guaranteed to stay canonical after resolution. Spark must re-canonicalize and drop self-pairs then.

=== GIT DIFF, hunks added by this repair only (the rest of the Records.scala diff in `git diff` is the wave-0 validator changes). The Samples.scala and ValidationSpec.scala hunks are in the diff between the files; the ValidationSpec test code is shown below, as added. ===
```
--- Hashing.scala
@@ -115,3 +115,16 @@ object UndirectedPair {
   def canonicalOrDrop(a: String, b: String): Option[(String, String)] =
     if (a == b) None else Some(canonical(a, b))
+
+  /** Orders (idA, posA) and (idB, posB) by ID in byte order, keeping each position with its ID.
+    * None for a self-pair (equal IDs). The result is ((firstId, firstPos), (secondId, secondPos)).
+    */
+  def canonicalWithPositions(
+      idA: String,
+      posA: Int,
+      idB: String,
+      posB: Int
+  ): Option[((String, Int), (String, Int))] =
+    if (idA == idB) None
+    else if (ByteOrder.compare(idA, idB) < 0) Some(((idA, posA), (idB, posB)))
+    else Some(((idB, posB), (idA, posA)))
 }
--- Records.scala
@@ -195,5 +195,12 @@ object PublicationTeam {
-/** An undirected coauthor pair from one work. researcherA sorts before researcherB (C4). */
+/** An undirected coauthor pair from one work. researcherA sorts before researcherB (C4).
+  *
+  * Before identity resolution the endpoints are author mention IDs (`sc-mention:v1:...`); after it
+  * they are researcher IDs. Both endpoints must be the same kind. positionA and positionB are the
+  * 0-based author positions in the work's author sequence of the endpoint held in researcherA and
+  * researcherB, so each position travels with its endpoint when the pair is ordered. Build pairs
+  * with `UndirectedPair.canonicalWithPositions`.
+  */
 final case class CoauthorPairCandidate(
@@ -202,4 +209,6 @@
     year: Option[Int],
+    positionA: Int,
+    positionB: Int,
     provenance: Provenance
@@ -210,8 +219,26 @@ object CoauthorPairCandidate {
-      Checks.idCheck("researcherA", r.researcherA, Ids.isResearcherId),
-      Checks.idCheck("researcherB", r.researcherB, Ids.isResearcherId),
+      Checks.idCheck(
+        "researcherA",
+        r.researcherA,
+        id => Ids.isMentionId(id) || Ids.isResearcherId(id)
+      ),
+      Checks.idCheck(
+        "researcherB",
+        r.researcherB,
+        id => Ids.isMentionId(id) || Ids.isResearcherId(id)
+      ),
+      if (
+        r.researcherA != null && r.researcherB != null &&
+        Ids.isMentionId(r.researcherA) != Ids.isMentionId(r.researcherB)
+      )
+        List("researcherA and researcherB must both be mention IDs or both be researcher IDs")
+      else Nil,
       Checks.pair("researcherA", r.researcherA, "researcherB", r.researcherB),
       Checks.idCheck("workId", r.workId, Ids.isWorkId),
+      if (r.positionA >= 0) Nil else List("positionA must be >= 0, got " + r.positionA),
+      if (r.positionB >= 0) Nil else List("positionB must be >= 0, got " + r.positionB),
+      if (r.positionA != r.positionB) Nil
+      else List("positionA and positionB must differ, got " + r.positionA),
       Checks.nested("provenance", r.provenance)
--- CoauthorPairCandidate.json
   "year": 2020,
+  "positionA": 0,
+  "positionB": 1,
--- Samples.scala
-    CoauthorPairCandidate(V, ResearcherA, ResearcherB, WorkId, Some(2020), prov("conf/x/Y20"))
+    CoauthorPairCandidate(V, ResearcherA, ResearcherB, WorkId, Some(2020), 0, 1, prov("conf/x/Y20"))
--- ValidationSpec.scala (added before test("rejects a self-pair"))
+  test("pair positions travel with their endpoints when canonically ordered") {
+    val swapped = UndirectedPair.canonicalWithPositions(ResearcherB, 3, ResearcherA, 1)
+    assertEquals(swapped, Some(((ResearcherA, 1), (ResearcherB, 3))))
+    assertEquals(UndirectedPair.canonicalWithPositions(ResearcherA, 1, ResearcherB, 3), swapped)
+    assertEquals(UndirectedPair.canonicalWithPositions(ResearcherA, 0, ResearcherA, 1), None)
+    val p = swapped.get
+    val rec = pair.copy(researcherA = p._1._1, positionA = p._1._2, researcherB = p._2._1, positionB = p._2._2)
+    assertEquals(errs(rec), Nil)
+    val back = Wire.read[CoauthorPairCandidate](Wire.write(rec))
+    assertEquals(back.map(_.positionA), Right(1))
+    assertEquals(back.map(_.positionB), Right(3))
+  }
+  test("rejects negative or equal pair positions") {
+    assertRejected(pair.copy(positionA = -1), "positionA must be >= 0")
+    assertRejected(pair.copy(positionB = -1), "positionB must be >= 0")
+    assertRejected(pair.copy(positionA = 2, positionB = 2), "must differ")
+  }
+  test("accepts a mention-mention pair and rejects a mixed mention-researcher pair") {
+    assertEquals(errs(pair.copy(researcherA = MentionLow, researcherB = MentionHigh)), Nil)
+    val mixed = pair.copy(researcherA = MentionLow, researcherB = ResearcherB)
+    assertRejected(mixed, "both be mention IDs or both be researcher IDs")
+    assertRejected(pair.copy(researcherA = ResearcherA, researcherB = MentionHigh), "both be mention IDs or both be researcher IDs")
+  }
```
The ValidationSpec and Samples hunks above are condensed. The ValidationSpec lines are the code as written, but sbt scalafmt reflowed some long lines in the files on disk. Run `git diff` on the files in modules/core/src/test for the exact text.
