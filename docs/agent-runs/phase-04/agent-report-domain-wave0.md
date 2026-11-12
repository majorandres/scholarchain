STATUS: COMPLETE
OWNER: domain-engineer
WORK ORDER: Phase 4, wave 0, domain-engineer. Items: F1 (P3-20), H10, and the wave-1 readiness check (H5/H6).
FILES CREATED:
- /home/majorandres/scholarchain/modules/core/src/test/resources/wire/CanonicalResearcherDblpPerson.json
FILES MODIFIED (all under modules/core):
- src/main/scala/org/scholarchain/core/Records.scala
- src/main/scala/org/scholarchain/core/Configuration.scala
- src/main/resources/scholarchain-defaults.conf
- src/main/resources/scholarchain.conf
- src/test/scala/org/scholarchain/core/ValidationSpec.scala
- src/test/scala/org/scholarchain/core/ConfigSpec.scala
- src/test/scala/org/scholarchain/core/Samples.scala
- src/test/scala/org/scholarchain/core/WireContractSpec.scala
COMMANDS RUN:
- Read, Grep, Glob and git status/diff inspection.
- `sbt core/scalafmt core/Test/scalafmt`. It reformatted 3 test sources: Samples, ValidationSpec and WireContractSpec. The formatter was sbt's, not a shell write by me.
- `sbt check`, run once after the last source change.
- `git diff -- modules/core` and `git diff --no-index /dev/null <new file>`.
- No shell writes. All edits were made with Write and Edit.
TEST RESULTS:
- `sbt check` passed, and the test marker was updated ("Test marker updated after 9 passing test tasks").
- core tests, per cross-build run: "Passed: Total 115, Failed 0, Errors 0". The Scala 3, Scala 2.12 and aggregate test runs each reported 115.
- Per suite: ValidationSpec 35, StableIdSpec 31, WireContractSpec 29, ConfigSpec 20.
- Other modules: 0 tests to run (hadoop, entityResolutionKeys, entityResolution, sparkAnalytics, storage, rag, services, integrationTests).
- scalafmt check passed.
- I did not run the new F1 tests against the old code. They would throw IllegalArgumentException there, because the old validators called the ID functions directly. That reasoning is unverified by a run.
VALIDATION RESULTS:
- F1: four new tests, one per validator (CoauthorEdge, GraphEdge, EvidenceItem, RunManifest), each assert the problem is reported, not thrown.
- H10: a new frozen wire example plus a contract test.
- Config: new tests for defaults, environment override, validation and the output-path helpers.
ASSUMPTIONS:
- The default caps are PROVISIONAL: maxTeamSize 50, maxBlockSize 1000, numReducers 2. They are marked so in the defaults file. The human should confirm them after the bounded run.
- The ORCID of a mention is carried as `orcid:<id>` inside AuthorMention.externalIds. There is no dedicated field. A dedicated field would change the frozen AuthorMention schema, and the work order says to confirm, not redesign.
- Existing convention: CanonicalResearcher.externalIds includes the researcherId itself, so the DBLP person follows it.

Person record for H10: CanonicalResearcher, schemaVersion 1 (unchanged). No new record was needed.
- researcherId = `dblp:` + the `www` key, for example `dblp:homepages/165/9102`. Build it with `StableIds.researcherIdFromExternal("dblp", "homepages/165/9102")`. `Ids.isDblpResearcher` accepts it, and `Ids.isWorkId` rejects it.
- displayName = the first author name as dblp prints it, including the four-digit suffix (for example "Wei Wang 0001").
- nameVariants = every `<author>` name of the `www` record, with suffixes kept verbatim. The validator does not check this field.
- externalIds = the researcherId plus `orcid:<normalized>` when the record has an ORCID. Use `StableIds.researcherIdFromExternal("orcid", raw)` or `StableIds.normalizeOrcid`. The list must be byte-order sorted and distinct.
- provenance: sourceDataset=dblp, snapshot, sourceRecordId = the bare key (`homepages/165/9102`), runId, policyVersion, schemaVersion.
- Key characters: the dblp key regex accepts `[A-Za-z0-9_.:=+-]` segments. The test covers `homepages/g/Gr=uuml=nwald` and `homepages/w/WeiWang-0001`.
- Frozen example: src/test/resources/wire/CanonicalResearcherDblpPerson.json. It is new. No existing example or ID formula changed.

Other core pieces hadoop-engineer should use (confirmed present, not changed):
- CoauthorPairCandidate: researcherA < researcherB by `ByteOrder`. Build the pair with `UndirectedPair.canonicalOrDrop(a, b)`, which returns None for a self-pair. Fields are workId, year and provenance. It has no author-position field, so H4's "author positions" need another place. See RISKS.
- AuthorMention: `externalIds: List[String]` (researcher IDs, so `orcid:…` is valid), `affiliation: Option[String]`, `position`. The mentionId is `StableIds.mentionId(source, snapshot, sourceRecordId, position)`.
- PublicationTeam: researcherIds are byte-order sorted and distinct. Use `ByteOrder.sortedDistinct`.
- MatchCandidate: leftId < rightId. The ID is `StableIds.matchCandidateId(left, right, blockingKey)`. Endpoints are mention IDs or researcher IDs.

Config keys for wave 1 (new `HadoopConfig` in `ScholarChainConfig.hadoop`; the field is last in the case class, and no other module constructs the config):
- `scholarchain.hadoop.maxTeamSize`, default 50, must be >= 2. Env `SCHOLARCHAIN_HADOOP_MAX_TEAM_SIZE`. This is the H5 team cap.
- `scholarchain.hadoop.maxBlockSize`, default 1000, must be >= 2. Env `SCHOLARCHAIN_HADOOP_MAX_BLOCK_SIZE`. This is the H5 block cap.
- `scholarchain.hadoop.numReducers`, default 2, must be > 0. Env `SCHOLARCHAIN_HADOOP_NUM_REDUCERS`.
- `scholarchain.hadoop.outputBase`, optional, no default. Env `SCHOLARCHAIN_HADOOP_OUTPUT_BASE`. A blank value is rejected.
- Existing keys: `scholarchain.storage.dataBucket` (env `SCHOLARCHAIN_DATA_BUCKET`) and `scholarchain.storage.prefixes.hadoop` (default "hadoop/", env `SCHOLARCHAIN_PREFIX_HADOOP`).
- Helpers: `HadoopConfig.resolvedOutputBase(cfg.hadoop, cfg.storage)` returns `outputBase`, or `s3://<dataBucket>/<hadoop prefix>`, with no trailing slash. `HadoopConfig.jobOutputPath(base, job, snapshot, runId)` returns `<base>/<job>/snapshot=<snapshot>/run=<runId>/`.
- Low-cap fixture: set `SCHOLARCHAIN_HADOOP_MAX_TEAM_SIZE=3` and `SCHOLARCHAIN_HADOOP_MAX_BLOCK_SIZE=2` in the injected env map.
- `ConfigLoader.load(env)` still requires the storage, LLM and embedding keys, so hadoop tests must supply fake values for them. ConfigSpec's `fullEnv` is a template.

RISKS:
- CoauthorPairCandidate has no author-position field, but H4 says to emit "author positions". Adding fields is a breaking schema change, so I did not do it. Positions can stay on AuthorMention and the team record. If the orchestrator wants them on the pair, route a versioned contract change to me.
- The validation message text changed for the four validators. They now end "does not match the stable ID formula for its fields", where before they listed the fields. Existing tests match on "does not match" and still pass. A consumer matching the exact old wording would break; I found none in the repository.
- The same F1 wrapper is not applied to other validators. They do not call hashing directly except through `Checks.recomputed`, which already caught the exception.
MANUAL ACTION REQUIRED: None. Human to confirm the provisional caps 50, 1000 and 2 at the Phase 4 gate.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Phase 4 wave 0 manifest validation (dataset-engineer). Then wave 1 (hadoop-engineer, entity-resolution-engineer).

Contract changes:
- CoauthorEdge, GraphEdge, EvidenceItem and RunManifest validators: behavior only, no wire change. Consumers: all modules that validate these records (hadoop, sparkAnalytics, storage, rag, services, entityResolution).
- ScholarChainConfig gains `hadoop: HadoopConfig`. The configuration layout version stays 1. Consumers: hadoop (new), and any module that constructs or pattern-matches ScholarChainConfig (none today).
- CanonicalResearcher: no change. A new frozen example documents the DBLP person usage. Consumers: hadoop (J01), entityResolution, sparkAnalytics.
- No change to any record schema version (all stay 1), nor to any wire format.

Stable ID formulas: unchanged. A DBLP researcher ID is `dblp:` + the homepage key, as-is (Phase 3 finding 4).

Configuration keys (names only): scholarchain.hadoop.maxTeamSize, scholarchain.hadoop.maxBlockSize, scholarchain.hadoop.numReducers, scholarchain.hadoop.outputBase. Env: SCHOLARCHAIN_HADOOP_MAX_TEAM_SIZE, SCHOLARCHAIN_HADOOP_MAX_BLOCK_SIZE, SCHOLARCHAIN_HADOOP_NUM_REDUCERS, SCHOLARCHAIN_HADOOP_OUTPUT_BASE.

=== FULL DIFF (tracked files) ===
```
diff --git a/modules/core/src/main/resources/scholarchain-defaults.conf b/modules/core/src/main/resources/scholarchain-defaults.conf
index a8be32c..5b66df9 100644
--- a/modules/core/src/main/resources/scholarchain-defaults.conf
+++ b/modules/core/src/main/resources/scholarchain-defaults.conf
@@ -59,6 +59,15 @@ scholarchain {
     maxConcurrency = 2
   }
 
+  # Hadoop stage (Phase 4, H5 and H6). PROVISIONAL caps, to be confirmed by the human after the
+  # bounded local run. hadoop.outputBase has no default: when absent the base is derived from
+  # storage.dataBucket and storage.prefixes.hadoop; locally set SCHOLARCHAIN_HADOOP_OUTPUT_BASE.
+  hadoop {
+    maxTeamSize = 50
+    maxBlockSize = 1000
+    numReducers = 2
+  }
+
   # Caps per source (records, bytes). Source of these values: datasets/dataset-manifest.yaml
   # (datasets.*.caps).
   datasets {
diff --git a/modules/core/src/main/resources/scholarchain.conf b/modules/core/src/main/resources/scholarchain.conf
index 1444104..5c261f7 100644
--- a/modules/core/src/main/resources/scholarchain.conf
+++ b/modules/core/src/main/resources/scholarchain.conf
@@ -70,6 +70,13 @@ scholarchain {
     voyageSecretId = ${?SCHOLARCHAIN_VOYAGE_SECRET_ID}
   }
 
+  hadoop {
+    maxTeamSize = ${?SCHOLARCHAIN_HADOOP_MAX_TEAM_SIZE}
+    maxBlockSize = ${?SCHOLARCHAIN_HADOOP_MAX_BLOCK_SIZE}
+    numReducers = ${?SCHOLARCHAIN_HADOOP_NUM_REDUCERS}
+    outputBase = ${?SCHOLARCHAIN_HADOOP_OUTPUT_BASE}
+  }
+
   datasets {
     dblp {
       maxRecords = ${?SCHOLARCHAIN_DATASET_DBLP_MAX_RECORDS}
diff --git a/modules/core/src/main/scala/org/scholarchain/core/Configuration.scala b/modules/core/src/main/scala/org/scholarchain/core/Configuration.scala
index 55eee68..917fb32 100644
--- a/modules/core/src/main/scala/org/scholarchain/core/Configuration.scala
+++ b/modules/core/src/main/scala/org/scholarchain/core/Configuration.scala
@@ -89,6 +89,40 @@ final case class DatasetCap(maxRecords: Long, maxBytes: Long)
 /** Caps per source token: dblp, openalex, crossref, orcid. */
 final case class DatasetsConfig(caps: Map[SourceType, DatasetCap])
 
+/** Hadoop stage settings (Phase 4, H5 and H6).
+  *   - maxTeamSize: a paper with more authors still produces its publication team, but its pair
+  *     expansion goes to the versioned oversize output.
+  *   - maxBlockSize: a blocking group above this is re-keyed with the fallback keys, then goes to
+  *     the oversize output.
+  *   - numReducers: reduce tasks (one gzip part file per reducer).
+  *   - outputBase: optional explicit output base (a local directory or a URI). When absent, the
+  *     base is derived from the storage bucket and the hadoop prefix, see [[resolvedOutputBase]].
+  */
+final case class HadoopConfig(
+    maxTeamSize: Int,
+    maxBlockSize: Int,
+    numReducers: Int,
+    outputBase: Option[String]
+)
+
+object HadoopConfig {
+
+  /** Output base without a trailing slash. Job output goes to
+    * `<base>/<job>/snapshot=<snapshot>/run=<runId>/` (H6).
+    */
+  def resolvedOutputBase(h: HadoopConfig, s: StorageConfig): String = {
+    val base = h.outputBase.getOrElse(
+      "s3://" + s.dataBucket + "/" + s.prefixes.hadoop.stripPrefix("/")
+    )
+    base.reverse.dropWhile(_ == '/').reverse
+  }
+
+  /** Output directory of one job run: `<base>/<job>/snapshot=<snapshot>/run=<runId>/`. */
+  def jobOutputPath(base: String, job: String, snapshot: String, runId: String): String =
+    base.reverse.dropWhile(_ == '/').reverse + "/" + job + "/snapshot=" + snapshot + "/run=" +
+      runId + "/"
+}
+
 final case class ScholarChainConfig(
     configVersion: Int,
     storage: StorageConfig,
@@ -97,7 +131,8 @@ final case class ScholarChainConfig(
     algorithms: AlgorithmConfig,
     llm: LlmConfig,
     embedding: EmbeddingConfig,
-    datasets: DatasetsConfig
+    datasets: DatasetsConfig,
+    hadoop: HadoopConfig
 )
 
 /** Configuration loader.
@@ -286,7 +321,13 @@ object ConfigLoader {
           c.getInt("embedding.maxConcurrency"),
           opt(c, "embedding.voyageSecretId")
         ),
-        datasets = DatasetsConfig(caps)
+        datasets = DatasetsConfig(caps),
+        hadoop = HadoopConfig(
+          c.getInt("hadoop.maxTeamSize"),
+          c.getInt("hadoop.maxBlockSize"),
+          c.getInt("hadoop.numReducers"),
+          opt(c, "hadoop.outputBase")
+        )
       )
       validate(cfg) match {
         case Nil  => Right(cfg)
@@ -345,6 +386,10 @@ object ConfigLoader {
       )
         List("embedding.voyageSecretId is required when embedding.provider is voyage")
       else Nil,
+      if (c.hadoop.maxTeamSize >= 2) Nil else List("hadoop.maxTeamSize must be >= 2"),
+      if (c.hadoop.maxBlockSize >= 2) Nil else List("hadoop.maxBlockSize must be >= 2"),
+      Checks.positive("hadoop.numReducers", c.hadoop.numReducers),
+      c.hadoop.outputBase.toList.flatMap(b => Checks.nonEmpty("hadoop.outputBase", b)),
       SourceType.values
         .filter(_ != SourceType.ScholarChain)
         .flatMap { st =>
diff --git a/modules/core/src/main/scala/org/scholarchain/core/Records.scala b/modules/core/src/main/scala/org/scholarchain/core/Records.scala
index e518818..174ffcc 100644
--- a/modules/core/src/main/scala/org/scholarchain/core/Records.scala
+++ b/modules/core/src/main/scala/org/scholarchain/core/Records.scala
@@ -312,11 +312,12 @@ object CoauthorEdge {
       val pairErrors = Checks.pair("researcherA", r.researcherA, "researcherB", r.researcherB)
       val windowErrors = Checks.nested("window", r.window)
       val idErrors =
-        if (
-          pairErrors.isEmpty && windowErrors.isEmpty && r.edgeId !=
+        if (pairErrors.isEmpty && windowErrors.isEmpty)
+          Checks.recomputed(
+            "edgeId",
+            r.edgeId,
             StableIds.coauthorEdgeId(r.researcherA, r.researcherB, r.window, r.policyVersion)
-        )
-          List("edgeId does not match the stable ID formula for its pair, window and policyVersion")
+          )
         else Nil
       Checks.all(
         Checks.schema(r.schemaVersion),
@@ -472,19 +473,19 @@ object GraphEdge {
       val pairErrors =
         if (r.directed) Nil else Checks.pair("source", r.source, "target", r.target)
       val idErrors =
-        if (
-          pairErrors.isEmpty && r.edgeId != StableIds.graphEdgeId(
-            r.edgeType,
-            r.directed,
-            r.source,
-            r.target,
-            r.policyVersion,
-            r.window,
-            r.evidenceIds
-          )
-        )
-          List(
-            "edgeId does not match the stable ID formula for its type, endpoints, policyVersion, window and evidence"
+        if (pairErrors.isEmpty)
+          Checks.recomputed(
+            "edgeId",
+            r.edgeId,
+            StableIds.graphEdgeId(
+              r.edgeType,
+              r.directed,
+              r.source,
+              r.target,
+              r.policyVersion,
+              r.window,
+              r.evidenceIds
+            )
           )
         else Nil
       Checks.all(
@@ -529,8 +530,10 @@ object EvidenceItem {
           List("contentHash does not match the text")
         else Nil
       val idErrors =
-        if (
-          hashErrors.isEmpty && r.evidenceId !=
+        if (hashErrors.isEmpty)
+          Checks.recomputed(
+            "evidenceId",
+            r.evidenceId,
             StableIds.evidenceId(
               r.evidenceType,
               r.contentHash,
@@ -538,8 +541,7 @@ object EvidenceItem {
               r.metricVersion,
               r.subjectIds
             )
-        )
-          List("evidenceId does not match the stable ID formula")
+          )
         else Nil
       Checks.all(
         Checks.schema(r.schemaVersion),
@@ -724,17 +726,18 @@ object RunManifest {
       val cfgErrors =
         if (Ids.isContentHash(r.configHash)) Nil else List("configHash must be sha256:<64 hex>")
       val idErrors =
-        if (
-          shaErrors.isEmpty && cfgErrors.isEmpty && r.attempt >= 1 &&
-          r.runId != StableIds.runId(
-            r.commitSha,
-            r.configHash,
-            r.stage,
-            r.attempt,
-            r.datasetSnapshots
+        if (shaErrors.isEmpty && cfgErrors.isEmpty && r.attempt >= 1)
+          Checks.recomputed(
+            "runId",
+            r.runId,
+            StableIds.runId(
+              r.commitSha,
+              r.configHash,
+              r.stage,
+              r.attempt,
+              r.datasetSnapshots
+            )
           )
-        )
-          List("runId does not match the stable ID formula")
         else Nil
       Checks.all(
         Checks.schema(r.schemaVersion),
diff --git a/modules/core/src/test/scala/org/scholarchain/core/ConfigSpec.scala b/modules/core/src/test/scala/org/scholarchain/core/ConfigSpec.scala
index 6ed7d1d..b41200f 100644
--- a/modules/core/src/test/scala/org/scholarchain/core/ConfigSpec.scala
+++ b/modules/core/src/test/scala/org/scholarchain/core/ConfigSpec.scala
@@ -218,6 +218,39 @@ class ConfigSpec extends munit.FunSuite {
     assert(!text.contains("sk-"))
   }
 
+  test("hadoop caps default, can be overridden by environment, and are validated (H5, H6)") {
+    val d = loaded(fullEnv).hadoop
+    assertEquals(d, HadoopConfig(50, 1000, 2, None))
+    val o = loaded(
+      fullEnv ++ Map(
+        "SCHOLARCHAIN_HADOOP_MAX_TEAM_SIZE" -> "3",
+        "SCHOLARCHAIN_HADOOP_MAX_BLOCK_SIZE" -> "4",
+        "SCHOLARCHAIN_HADOOP_NUM_REDUCERS" -> "1",
+        "SCHOLARCHAIN_HADOOP_OUTPUT_BASE" -> "/tmp/sc-out/"
+      )
+    )
+    assertEquals(o.hadoop, HadoopConfig(3, 4, 1, Some("/tmp/sc-out/")))
+    assert(load(fullEnv + ("SCHOLARCHAIN_HADOOP_MAX_TEAM_SIZE" -> "1")).isLeft)
+    assert(load(fullEnv + ("SCHOLARCHAIN_HADOOP_MAX_BLOCK_SIZE" -> "0")).isLeft)
+    assert(load(fullEnv + ("SCHOLARCHAIN_HADOOP_NUM_REDUCERS" -> "0")).isLeft)
+    assert(load(fullEnv + ("SCHOLARCHAIN_HADOOP_OUTPUT_BASE" -> " ")).isLeft)
+  }
+
+  test("hadoop output base is derived from the bucket and prefix unless set (H6)") {
+    val c = loaded(fullEnv)
+    assertEquals(
+      HadoopConfig.resolvedOutputBase(c.hadoop, c.storage),
+      "s3://test-data-bucket/hadoop"
+    )
+    val local = loaded(fullEnv + ("SCHOLARCHAIN_HADOOP_OUTPUT_BASE" -> "/tmp/sc-out/"))
+    val base = HadoopConfig.resolvedOutputBase(local.hadoop, local.storage)
+    assertEquals(base, "/tmp/sc-out")
+    assertEquals(
+      HadoopConfig.jobOutputPath(base, "j01-parse", "dblp.xml.2026-11-01", "sc-run:v1:abc"),
+      "/tmp/sc-out/j01-parse/snapshot=dblp.xml.2026-11-01/run=sc-run:v1:abc/"
+    )
+  }
+
   test("dataset caps exist for every external source token") {
     val c = loaded(fullEnv)
     assertEquals(
diff --git a/modules/core/src/test/scala/org/scholarchain/core/Samples.scala b/modules/core/src/test/scala/org/scholarchain/core/Samples.scala
index e498e4d..80797b7 100644
--- a/modules/core/src/test/scala/org/scholarchain/core/Samples.scala
+++ b/modules/core/src/test/scala/org/scholarchain/core/Samples.scala
@@ -86,6 +86,21 @@ object Samples {
     prov("orcid:0000-0002-1825-0097")
   )
 
+  /** H10: a DBLP person (`www` homepage) record. The researcher ID is the homepage key; the dblp
+    * four-digit disambiguation suffix stays in the name variants; the ORCID, when present, is an
+    * external ID.
+    */
+  val DblpPersonKey: String = "homepages/165/9102"
+  val DblpPersonId: String = StableIds.researcherIdFromExternal("dblp", DblpPersonKey)
+  val dblpPerson: CanonicalResearcher = CanonicalResearcher(
+    V,
+    DblpPersonId,
+    "Wei Wang 0001",
+    List(DblpPersonId, ResearcherB),
+    List("Wei Wang 0001", "Wang Wei 0001"),
+    prov(DblpPersonKey)
+  )
+
   val authorship: AuthorshipRecord =
     AuthorshipRecord(V, WorkId, ResearcherA, MentionLow, 0, 0.97, prov("conf/x/Y20"))
 
diff --git a/modules/core/src/test/scala/org/scholarchain/core/ValidationSpec.scala b/modules/core/src/test/scala/org/scholarchain/core/ValidationSpec.scala
index e3ed51e..7edfc2d 100644
--- a/modules/core/src/test/scala/org/scholarchain/core/ValidationSpec.scala
+++ b/modules/core/src/test/scala/org/scholarchain/core/ValidationSpec.scala
@@ -316,6 +316,32 @@ class ValidationSpec extends munit.FunSuite {
     )
   }
 
+  // F1 (P3-20): a field containing the hashing separator U+001F is a violation, never an exception
+
+  test("CoauthorEdge reports a U+001F field as a validation problem (F1)") {
+    val bad = edge.copy(policyVersion = "graph\u001fpolicy")
+    assertRejected(bad, "edgeId cannot be recomputed")
+    assert(Wire.read[CoauthorEdge](Wire.write(bad)).isLeft)
+  }
+
+  test("GraphEdge reports a U+001F field as a validation problem (F1)") {
+    assertRejected(
+      graphEdge.copy(policyVersion = "graph\u001fpolicy"),
+      "edgeId cannot be recomputed"
+    )
+  }
+
+  test("EvidenceItem reports a U+001F field as a validation problem (F1)") {
+    assertRejected(
+      evidence.copy(metricVersion = Some("metrics\u001fv1")),
+      "evidenceId cannot be recomputed"
+    )
+  }
+
+  test("RunManifest reports a U+001F field as a validation problem (F1)") {
+    assertRejected(manifest.copy(stage = "hadoop\u001fparse"), "runId cannot be recomputed")
+  }
+
   test("DBLP researcher IDs and work IDs are not interchangeable (P3-2, finding 4)") {
     assertRejected(authorship.copy(researcherId = WorkId), "researcherId")
     assertRejected(work.copy(workId = ResearcherA), "workId")
diff --git a/modules/core/src/test/scala/org/scholarchain/core/WireContractSpec.scala b/modules/core/src/test/scala/org/scholarchain/core/WireContractSpec.scala
index 082d914..27b247f 100644
--- a/modules/core/src/test/scala/org/scholarchain/core/WireContractSpec.scala
+++ b/modules/core/src/test/scala/org/scholarchain/core/WireContractSpec.scala
@@ -36,6 +36,7 @@ class WireContractSpec extends munit.FunSuite {
   check("WorkRecordNoOptionals", Samples.workNoOptionals)
   check("AuthorMention", Samples.mention)
   check("CanonicalResearcher", Samples.researcher)
+  check("CanonicalResearcherDblpPerson", Samples.dblpPerson)
   check("AuthorshipRecord", Samples.authorship)
   check("PublicationTeam", Samples.team)
   check("CoauthorPairCandidate", Samples.pair)
@@ -115,6 +116,31 @@ class WireContractSpec extends munit.FunSuite {
     assertEquals(upickle.default.write[MatchOutcome](MatchOutcome.Conflict), "\"CONFLICT\"")
   }
 
+  test("a DBLP person carries the homepage key, the disambiguated names and the ORCID (H10)") {
+    val p = Samples.dblpPerson
+    assertEquals(p.researcherId, "dblp:homepages/165/9102")
+    assert(Ids.isDblpResearcher(p.researcherId))
+    assert(!Ids.isWorkId(p.researcherId))
+    assert(p.nameVariants.contains("Wei Wang 0001"))
+    assertEquals(p.externalIds, ByteOrder.sortedDistinct(p.externalIds))
+    assert(p.externalIds.contains("orcid:0000-0002-1825-0097"))
+    // dblp keys may contain '=' escapes for non-ASCII letters and '-' suffixes
+    List("homepages/g/Gr=uuml=nwald", "homepages/w/WeiWang-0001", "homepages/b/BjornLindqvist")
+      .foreach(k =>
+        assertEquals(
+          StableIds.researcherIdFromExternal("dblp", k),
+          "dblp:" + k
+        )
+      )
+    // without an ORCID
+    assertEquals(
+      Wire
+        .read[CanonicalResearcher](Wire.write(p.copy(externalIds = List(p.researcherId))))
+        .isRight,
+      true
+    )
+  }
+
   test("a renamed field is rejected on read") {
     val text = resource("WorkRecord").getOrElse(fail("missing WorkRecord example"))
     val renamed = text.replace("\"title\"", "\"name\"")
```

=== NEW FILE (git diff --no-index /dev/null) ===
```
diff --git a/modules/core/src/test/resources/wire/CanonicalResearcherDblpPerson.json b/modules/core/src/test/resources/wire/CanonicalResearcherDblpPerson.json
new file mode 100644
index 0000000..33b8c3f
--- /dev/null
+++ b/modules/core/src/test/resources/wire/CanonicalResearcherDblpPerson.json
@@ -0,0 +1,15 @@
+{
+  "schemaVersion": 1,
+  "researcherId": "dblp:homepages/165/9102",
+  "displayName": "Wei Wang 0001",
+  "externalIds": ["dblp:homepages/165/9102", "orcid:0000-0002-1825-0097"],
+  "nameVariants": ["Wei Wang 0001", "Wang Wei 0001"],
+  "provenance": {
+    "sourceDataset": "dblp",
+    "snapshot": "dblp.xml.2026-11-01",
+    "sourceRecordId": "homepages/165/9102",
+    "runId": "sc-run:v1:d5b310d533a43665a80a70292e903e0d8722d8e991a12e1d0649d9440fdbf628",
+    "policyVersion": "graph-policy-v1",
+    "schemaVersion": 1
+  }
+}
```
