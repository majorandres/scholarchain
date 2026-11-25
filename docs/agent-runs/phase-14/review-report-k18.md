STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 14, decision K18. Read-only review of spark-engineer's uncommitted change to `Inputs.identity()` (the adjudication cache with `used: false`) and its two `K18:` tests in RunSpec.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: The author says `sbt check` passed. That is reported, not observed. I did not run any test.
VALIDATION RESULTS: I verified everything below by reading these files:
- /home/majorandres/scholarchain/modules/spark/src/main/scala/org/scholarchain/spark/Inputs.scala
- /home/majorandres/scholarchain/modules/spark/src/test/scala/org/scholarchain/spark/RunSpec.scala
- RunContext.scala, ExportJob.scala, ExportTables.scala, ExportIo.scala and Pipeline.scala (modules/spark)
- Fixture.scala (TestIds)
- modules/core/.../Hashing.scala
- modules/entity-resolution/.../Resolver.scala:78-91, R1RunIdSpec.scala:105-109 and README.md:111-116
- modules/storage/.../LoadService.scala:800-860, CypherTemplates.scala:448-451, fake/FileGraph.scala:250-330 and fake/FileGraphReads.scala:64-80
- modules/spark/README.md:15-35 and .scalafmt.conf

ASSUMPTIONS:
- I received no diff text. I reviewed the working-tree files that the work order named. I took the old behaviour from the background facts (it read `cache("sha256").str` and `cache("path").str` unconditionally). The git-status snapshot shows only these two files modified, so entity resolution is untouched (A8 holds).
- I could not check the AWS Neptune documentation (I have no MCP or web tool). See point 3e.

RISKS:
- `{"used": false, "sha256": "...", "path": "..."}` is contradictory, and the code accepts it silently as "no cache". ER cannot write it (Resolver.scala:83 writes only `{"used": false}`), so I did not raise it as a finding.
- The Neptune empty-cell claim rests on the project's existing assumption, not on AWS documentation I checked (point 3e).

MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human phase-14 gate for K18. Findings 1 to 4 are MINOR and do not block. The orchestrator may route them to spark-engineer.

VERDICT: APPROVE

Review answers

1. Correctness of `identity()` (Inputs.scala:232-250). All of these are correct as written:
- **`used` false:** the result is `("", "")`, with no throw.
- **`used` true with both fields as non-empty strings:** the result is the same strings the old code returned.
- **`used` true with `sha256` or `path` missing, empty, or not a string:** `IllegalArgumentException` that names `.../summary.json` (lines 239-243).
- **`used` absent or not a boolean (for example `"false"` or `null`):** `IllegalArgumentException` that names the file (line 247).
- **`adjudicationCache` absent or not an object:** `cacheObj` is None, so the code reaches the same IAE that names the file. The message says "used is missing", which is a little imprecise when the whole object is missing.
- **Extra fields such as `entries`:** ignored, which is correct.
- **Scala 2.12:** `ujson.True` and `ujson.False` are case objects. The pattern guards, the nested `def`, and the tuple destructuring are all 2.12-safe. The case-arrow alignment matches scalafmt's default `align.preset` and the rest of the file.

No bare NoSuchElementException can escape from the cache block. One can still escape from lines 261, 264 and 265 (finding 2).

2. Tests.
- Both K18 tests fail on the old code. With `{"used":false}`, the old code throws NoSuchElementException at `cache("sha256")`. For all five inputs in the second test, the old code throws NoSuchElementException, not IllegalArgumentException, so munit's `intercept[IllegalArgumentException]` fails.
- The `""` case (line 113) covers a missing `adjudicationCache`.
- The coverage gaps and one vacuous assertion are findings 1 and 3.

3. Downstream use of `""`.
- a. **Deterministic:** yes. `deriveRunId` (RunContext.scala:158-172) hashes a fixed list of 9 parts and uses no clock.
- b. **Collision between a no-cache run ID and a cached one:** none short of a SHA-256 collision. Part 8 is `""` against 64 hex characters, and `used: true` with `""` is now rejected. The two runs' `erRunId` values also differ, because ER derives its run ID from the cache SHA-256 (ER README:111-113).
- c. **Ambiguity of an empty part:** none. The list has a fixed length, and `canonicalString` rejects U+001F inside a part (Hashing.scala:40-46), so the encoding is injective. The core contract explicitly says "Optional parts are encoded as an empty string" (Hashing.scala:19).
- d. **Loaders and contracts:** no loader in `modules/storage/**` reads `adjudicationCacheSha256` or `adjudicationCachePath`. The snapshot reads use `runId`, `datasetSnapshot`, `graphVersion`, `metricVersion` and `exportVersion` (CypherTemplates.scala:448-451, FileGraphReads.scala:65-80). LoadService reads only `inputs.erDir` and the vertex's `erRunId` (LoadService.scala:808, 848-858). No core contract carries these fields. `RunInfo.read` (ExportJob.scala:107-108) reads `""` with `.str` without error.
- e. **Empty cell in the Neptune CSV:** `csvField("")` returns `""` (ExportIo.scala:82-88). That is byte-for-byte the same cell as a null, which the exporter already writes for null columns and documents as "no property" (ExportIo.scala:79-81). The fake Gremlin loader skips empty cells too (FileGraph.scala:281). So `""` adds no new behaviour. I did not verify the Neptune behaviour against AWS documentation.

4. Metric bump. The author's answer is correct: no version constant needs to change.
- For every summary that ER can actually write with `used: true`, `field()` returns the same string as before. Earlier cached runs therefore keep their run IDs, and recomputing a run ID from an old `run-manifest.json` still gives the same value.
- Bumping `SparkVersions.Metric` (RunContext.scala:18, hashed at line 164) would change every run ID without any change to a metric definition, and would break reproducibility from earlier manifests.
- No earlier no-cache run exists, because every such run threw.
- The `Graph` and `Schema` versions and the manifest's keys and types are unchanged.

5. Provenance. In the run manifest (Pipeline.scala:482-483), `""` unambiguously means "no cache", because `used: true` with `""` is now rejected and a lost key would make `RunInfo.read` throw. The run stays reproducible through the recorded `erDir` (whose `summary.json` says `used: false`) and `erRunId`. The gaps:
- The encoding is implicit. The manifest has no explicit `used` flag.
- On the graph's DatasetSnapshot vertex, "no cache" cannot be told apart from "property not exported".
- The Spark README does not document either point (finding 4).

An explicit flag would change the manifest and vertex columns, which is beyond the smallest-fix order. Documenting the encoding is enough.

6. Scope and formatting. Only modules/spark changed. Formatting is consistent with the existing code, and the code is Scala 2.12-compatible.

FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MINOR | modules/spark/src/test/scala/org/scholarchain/spark/RunSpec.scala:104 | Mutate the code so the no-cache run ID ignores the cache part, or equals a cached run ID with otherwise the same inputs. `assertNotEquals(noneId, deriveRunId(identity, ...))` still passes. | The "distinct run ID" claim in the test name is not tested. `identity` is `TestIds.identity` (Fixture.scala:398-408), whose `j09RunId` (`"1"*64`), `erRunId` (`"3"*64`), manifest SHA-256 and other fields all differ from the fixture-derived `none` (`"a"*64` and `"b"*64`, Fixture.scala:35-36), so the inequality always holds. A meaningful check compares `none` with `none.copy(adjudicationCacheSha256 = Fixture.CacheSha, adjudicationCachePath = "cache.jsonl")`. The S9 test at line 32 only partly covers this. | spark-engineer | I re-read RunSpec.scala:17 and 96-105 and Fixture.scala:35-37 and 396-408. |
| 2 | MINOR | modules/spark/src/main/scala/org/scholarchain/spark/Inputs.scala:261, 264, 265 (also 232) | summary.json `{"policyVersion":"er-policy-v2","adjudicationCache":{"used":false}}` with no `runId`, or an export manifest with no `runId`. A summary.json that is not a JSON object hits `summary.obj` at line 232. | Bare `NoSuchElementException: key not found: runId`, or ujson `InvalidData`, with no file name. This is the same failure class as the EMR incident, for other fields. The code predates this change and is outside the smallest-fix order, but the work order asks whether a bare NoSuchElementException can still escape, and it can. | spark-engineer | I re-read Inputs.scala:251-269. Only `snapshot` and the cache fields are guarded. |
| 3 | MINOR | modules/spark/src/test/scala/org/scholarchain/spark/RunSpec.scala:107-118 | Untested inputs: `{"used":true,"sha256":"","path":""}`, `{"used":"false"}`, `"adjudicationCache":null`, and the real ER shape `{"used":true,"path":...,"sha256":...,"entries":1}`. | These are coverage gaps only. Reading the code shows correct behaviour for each, but a future regression would not be caught. No test runs the no-cache path through `Pipeline`, the manifest, or the DatasetSnapshot CSV. | spark-engineer | I re-read RunSpec.scala:84-118 and Fixture.scala:382-388 (the fixture has no `entries` field). |
| 4 | MINOR | modules/spark/README.md:20, 26-27 | A reader of `run-manifest.json` sees `"adjudicationCacheSha256": ""`. | The README says the run ID hashes "the adjudication cache sha256". It does not say that "no cache" is recorded as `""` in the manifest and the run ID, and as an absent property on the DatasetSnapshot vertex. The provenance encoding is undocumented (CLAUDE.md, Provenance). | spark-engineer | I re-read README.md:15-35. No mention of the empty encoding. |

FINDINGS BY OWNER
spark-engineer: 1, 2, 3, 4
