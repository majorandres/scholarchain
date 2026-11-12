STATUS: COMPLETE
OWNER: domain-engineer
WORK ORDER: ScholarChain Phase 3, domain-engineer part (lifecycle stage 5): records, stable IDs, enums, configuration loader and versioned HOCON files, validation, serialization and schema-version tests, frozen wire examples.

FILES CREATED (all under modules/core/, all untracked):
- src/main/scala/org/scholarchain/core/Hashing.scala (Hashing, ByteOrder, UndirectedPair)
- src/main/scala/org/scholarchain/core/Enums.scala (WireValue, WireEnum, SourceType, MatchOutcome, EvidenceType, CollaborationMetric, QueryOperation, VerificationStatus, NodeType, EdgeType)
- src/main/scala/org/scholarchain/core/StableIds.scala (StableIds, Ids)
- src/main/scala/org/scholarchain/core/Validation.scala (SchemaVersions, Validator, Checks, Wire)
- src/main/scala/org/scholarchain/core/Records.scala (all records)
- src/main/scala/org/scholarchain/core/Configuration.scala (config case classes, LlmProvider, EmbeddingProvider, ConfigLoader)
- src/main/resources/scholarchain-defaults.conf
- src/main/resources/scholarchain.conf
- src/test/scala/org/scholarchain/core/Samples.scala, WireContractSpec.scala, StableIdSpec.scala, ValidationSpec.scala, ConfigSpec.scala
- src/test/resources/wire/*.json, 22 files: Provenance, WorkRecord, AuthorMention, CanonicalResearcher, AuthorshipRecord, PublicationTeam, CoauthorPairCandidate, MatchCandidate, MatchDecision, CoauthorEdge, ResearcherMetrics, Venue, Institution, Topic, GraphNode, GraphEdge, EvidenceItem, EvidenceBundle, QueryPlan, AnswerClaim, AnswerResponse, RunManifest

FILES MODIFIED: none (the only paths touched are the new files under modules/core/**).

COMMANDS RUN (observed):
- `sbt -batch core/compile` (first with errors, which I fixed; later success)
- `sbt -batch "core/testOnly *WireContractSpec"` (expected failure; the missing-resource failure message prints the current JSON, which is how the wire examples were produced)
- `sbt -batch core/test`: failed once (Typesafe Config `resolveWith` bug, fixed), then passed 85/85
- `sbt -batch fmt`: Reformatted 5 core sources, scalafmt dialect scala212 for modules/core
- `sbt -batch check`: exit 0
- `printf ... | sha256sum` x6 (independent recomputation, see Stable ID formulas)
- Two Bash calls were blocked by the guard and were not retried. One was my own `grep` containing `\|set`. The other touched `.claude/.last-test-run`, via a read-only `ls`. I did not need it.

TEST RESULTS (from `sbt check`, observed after the last source change):
- Scalac 3.3.9, project `core`: StableIdSpec 19, ValidationSpec 25, WireContractSpec 26, ConfigSpec 15. `Passed: Total 85, Failed 0, Errors 0, Passed 85`.
- Scala 2.12.18, project `sparkAnalytics` compiling core's main and test sources and resources: the same four suites, 19, 25, 26 and 15. `Passed: Total 85, Failed 0, Errors 0, Passed 85`. The 2.12 wire suite loaded the resources from the classpath.
- The check run shows the two 85-test blocks twice, because `check` runs the test tasks twice, once for each of its two test steps. The log has four `Total 85` lines, all passing. Every other project reports `No tests to run`.
- Final line: `Test marker updated after 9 passing test tasks`. The scalafmt check passed at the start of the check.

VALIDATION RESULTS: see "Validation rules and tests" below. The 22 wire examples round-trip on Scala 3 and 2.12. They fail if a field is renamed, a value changes, or the schema version changes.

ASSUMPTIONS (dataset facts and design choices to reconcile with the dataset report):
1. Namespaces are exactly `dblp:`, `doi:`, `openalex:` and `orcid:`.
   - `dblp:` is the DBLP key: two or more `/`-separated segments of `[A-Za-z0-9_.:=+-]`. This is a guess, so it is validated by pattern, not against real keys.
   - A DBLP person (pid) key such as `dblp:homepages/s/JSmith` is accepted as a researcher ID. Whether the dataset exposes a DBLP author key in this form is unconfirmed.
   - `doi:` is lower-case `10.NNNN..NNNNNNNNN/...`.
   - `openalex:` is one capital letter plus 1 to 15 digits. W is a work, A an author, S a venue, I an institution, and T or C a topic.
   - `orcid:` is the 16-character form, with the ISO 7064 mod 11-2 check character verified. Sample iDs used: 0000-0002-1825-0097 and 0000-0002-1694-233X.
2. ScholarChain's own source type `scholarchain` was added for derived records, such as the run manifest.
3. Dataset caps are provisional defaults in `scholarchain-defaults.conf`. dataset-engineer's manifest is the authority, and the two must match.
   - Records: dblp, openalex and crossref 400000 each; orcid 100000.
   - Bytes: 3 GiB each for dblp, openalex and crossref, and 1 GiB for orcid.
   - I invented these planning numbers from decision S2. They are not source facts.
4. Provisional algorithm values, all in config and overridable by environment variable.
   - ER thresholds: accept 0.90, reject 0.40, max 1000 adjudications per run.
   - Bridge: topK 20, minEdgeWeight 0.0, maxPathLength 4.
   - Community: resolution 1.0, 10 iterations, seed 441.
   - Graph windows: w2015_2019 and w2020_2024.
   - LLM: anthropic provider, 1024 max output tokens, 200000 tokens per run, concurrency 2.
   - Embedding: voyage provider, concurrency 2.
   - Model IDs and the embedding dimension have no default and are required from the environment.
5. The default LLM and embedding providers are `anthropic` and `voyage`, because Bedrock quotas are 0. The Bedrock settings are `bedrock` for both.
6. The `QueryOperation`, `EvidenceType`, `NodeType` and `EdgeType` members are my own design. The spec lists the enums without values, so rag-engineer and spark-engineer should confirm them.
7. A "secret" in configuration is a secret ID (an AWS Secrets Manager name or ARN) taken from `SCHOLARCHAIN_ANTHROPIC_SECRET_ID` or `SCHOLARCHAIN_VOYAGE_SECRET_ID`. Core never holds a secret value.
8. Wire sample values (the `Example University` institution, country `XX`, the `10.1000/x.2020.1` DOI) are synthetic. They are not real dataset facts.

RISKS:
- Option encoding. uPickle 4.4.3 writes `Some(x)` as the bare value and `None` as null or omitted. This is frozen in the examples. Consumers must not assume array encoding.
- Option encoding on read. None round-trips (test `None options are omitted or null on the wire`), but I did not freeze whether `None` is null or an absent field in an example. Every example has all its optional fields present.
- Typesafe Config `resolveWith` fails with "replace in parent not possible" when `${?VAR}` overrides a default. The loader instead merges the `SCHOLARCHAIN_*` environment entries as the lowest layer at the root and calls `resolve`. This is documented in the code and tested.
- Only environment variables that start with `SCHOLARCHAIN_` and match `[A-Za-z_][A-Za-z0-9_]*` are read. Other variables, and system properties, are ignored.
- The `Samples.scala` strings `s3://${SCHOLARCHAIN_DATA_BUCKET}/...` are plain example text inside wire examples. They are placeholders, not resolved values.
- Entity IDs for venue, institution and topic must be `sc-<kind>:v1:<hex>` or an OpenAlex ID. A DBLP venue key or ROR would be rejected until a rule is added.
- Wire contract v1 has a global schema version of 1. Bumping it is breaking for every consumer.
- Full diff caveat: scalafmt reformatted the files after I wrote them, and I did not re-read them. The pre-format transcript is not exact. Read the exact content with the per-file command below.

MANUAL ACTION REQUIRED:
- Human: confirm or replace the provisional defaults (assumptions 3 and 4) and the enum members (assumption 6).
- Human or orchestrator: reconcile the namespace patterns (assumption 1) against dataset-engineer's report.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: reconciliation with dataset-engineer's report, then test-engineer/code-reviewer review of the Phase 3 diff, then the human gate. Per-file diff command: `git diff --no-index /dev/null <path>` (all files are untracked).

---

## Contract changes (all new, schema version 1)

Consuming modules per record, using the CLAUDE.md dependency table:
- Provenance, TimeWindow, RunManifest, DatasetSnapshot, OutputLocation: every module that handles records (hadoop, entityResolutionKeys, entityResolution, sparkAnalytics, storage, rag, services, integrationTests).
- WorkRecord, AuthorMention, AuthorshipRecord, PublicationTeam, CoauthorPairCandidate: hadoop (producer), entityResolution, sparkAnalytics.
- MatchCandidate (Hadoop to ER hand-off), MatchDecision, CanonicalResearcher: hadoop, entityResolutionKeys, entityResolution, sparkAnalytics, storage.
- CoauthorEdge, ResearcherMetrics, GraphNode, GraphEdge, Venue, Institution, Topic: sparkAnalytics (producer), storage (loader), rag, services.
- EvidenceItem, EvidenceBundle, QueryPlan, AnswerClaim, AnswerResponse: rag, services, storage.
- ScholarChainConfig and ConfigLoader (config layout version 1): all runtime modules. The versioned files are scholarchain-defaults.conf and scholarchain.conf, on core's classpath.
- Stable ID functions: all modules. Any change to a formula is a breaking change that needs a v2 prefix and a new frozen example.

Wire conventions:
- Each record is a JSON object whose field names are the Scala field names.
- Enums are strings.
- Option is the bare value or null/absent.
- Maps with String keys are JSON objects.
- Every record has `schemaVersion` and `provenance`.
- Read through `Wire.read[T](json)`, which returns `Left(errors)` for malformed JSON, a missing field, or any validation failure. `Wire.write[T]` writes.
- Records are `final case class` with `List`, `Map` and `Option` fields only, which are immutable.

## Sample serialized records (the frozen examples; full set in src/test/resources/wire/)

CoauthorEdge:
```json
{"schemaVersion":1,"edgeId":"sc-edge:v1:305b3a968464fbe1e6f7749f2d23ed77e7cd86b7aa500f7359cbad4e0037c29a",
 "researcherA":"dblp:homepages/s/JSmith","researcherB":"orcid:0000-0002-1825-0097",
 "window":{"startYear":2020,"endYear":2024},"policyVersion":"graph-policy-v1","weight":1.5,"workCount":1,
 "evidenceIds":["sc-evidence:v1:695dfd9f6bbd17b54fa2d4cb64a41a15cf7bc6c1d82731cd3a73655ddb4b738e"],
 "provenance":{"sourceDataset":"dblp","snapshot":"dblp.xml.2026-11-01","sourceRecordId":"conf/x/Y20",
   "runId":"sc-run:v1:d5b310d533a43665a80a70292e903e0d8722d8e991a12e1d0649d9440fdbf628",
   "policyVersion":"graph-policy-v1","schemaVersion":1}}
```
MatchDecision:
```json
{"schemaVersion":1,"decisionId":"sc-decision:v1:6358b867cd9e6f5af4af97cc14b30e568c024ef07c422f3460697a328be4d54e",
 "leftId":"sc-mention:v1:7dfb653b...d113","rightId":"sc-mention:v1:fdf425aa...767b","outcome":"ACCEPTED",
 "confidence":0.95,"reasons":["shared coauthors","name similarity"],"adjudicated":false,
 "chosenId":"sc-mention:v1:7dfb653b...d113","provenance":{ "...": "same shape as above" }}
```
EvidenceItem:
```json
{"schemaVersion":1,"evidenceId":"sc-evidence:v1:695dfd9f...b738e","evidenceType":"PUBLICATION",
 "subjectIds":["dblp:conf/x/Y20","dblp:homepages/s/JSmith","orcid:0000-0002-1825-0097"],
 "text":"J. Smith and A. Jones coauthored conf/x/Y20 in 2020.",
 "contentHash":"sha256:9f0f9e99b4c78b91fa75013f0dc6b4448e10fafd659a1bfc314e26bc5bd754ff",
 "s3Pointer":"s3://${SCHOLARCHAIN_DATA_BUCKET}/evidence/conf-x-Y20.txt","window":{"startYear":2020,"endYear":2024},
 "metricVersion":"metrics-v1","provenance":{ "...": "..." }}
```
RunManifest:
```json
{"schemaVersion":1,"runId":"sc-run:v1:d5b310d5...f628","commitSha":"0123456789abcdef0123456789abcdef01234567",
 "configHash":"sha256:9b3002ceef661b196c908612edce8972fbff7126deb6e9ffc3d6f94ef557fb6c","stage":"hadoop-parse","attempt":1,
 "datasetSnapshots":[{"source":"dblp","snapshot":"dblp.xml.2026-11-01"}],
 "outputLocations":[{"name":"parsed","uri":"s3://${SCHOLARCHAIN_DATA_BUCKET}/hadoop/parsed/"}],
 "provenance":{"sourceDataset":"scholarchain","snapshot":"dblp.xml.2026-11-01","sourceRecordId":"run-manifest",
   "runId":"sc-run:v1:d5b310d5...f628","policyVersion":"run-manifest-v1","schemaVersion":1}}
```
Other examples: ResearcherMetrics has separate `pR cR tR aR mR wR` fields. AnswerResponse carries `window`, `metricVersion`, `runId` and `claims`. AnswerClaim has `status` "SUPPORTED".

## Stable ID formulas (ID format v1)

Canonical byte encoding, in `Hashing.scala`:
1. `tag` = `<prefix>:v1`.
2. Each part is NFC-normalized (`java.text.Normalizer`). A part containing U+001F throws.
3. `S` = `tag` U+001F `part1` U+001F `part2` ... (the tag is always the first field).
4. `bytes` = UTF-8 of `S`.
5. `hex` = lowercase hex SHA-256 of `bytes`.
6. `ID` = `tag:hex`.
- Optional parts are "". Set-like lists are sorted by byte order and de-duplicated.
- Content hash: `sha256:` + hex of SHA-256 over the UTF-8 bytes of the NFC text.
- Fallback keys (`Hashing.normalizeKey`): NFC, trim, collapse whitespace, lower-case (Locale.ROOT).

| ID | Prefix | Parts hashed, in order |
|---|---|---|
| Work, authoritative | none (as-is) | `dblp:<key>`, `doi:<lower-case DOI>`, or `openalex:W<digits>` |
| Work, fallback | `sc-work` | normalizeKey(title), year or "", normalizeKey(firstAuthorKey) |
| Researcher, external | none (as-is) | `orcid:`, `openalex:A..`, or `dblp:` (validated) |
| Researcher, identity | `sc-researcher` | policyVersion, byte-order-smallest member mention ID |
| Mention | `sc-mention` | source wire, snapshot, sourceRecordId, position |
| Venue, Institution, Topic | `sc-venue`, `sc-institution`, `sc-topic` | normalizeKey(name or label) |
| Coauthor edge | `sc-edge` | researcherA, researcherB (canonical), `"startYear-endYear"`, policyVersion |
| Graph edge | `sc-gedge` | edgeType wire, `D` or `U`, source, target, policyVersion, sorted evidence IDs |
| Evidence | `sc-evidence` | evidenceType wire, contentHash, sorted subject IDs |
| Chunk or profile | `sc-chunk` | entityId, sourceVersion, documentType, ordinal or "", textHash |
| Run | `sc-run` | commitSha, configHash, stage, attempt, sorted `source=snapshot` strings. Output locations are not hashed. |
| Plan, bundle, claim, response | `sc-plan`, `sc-bundle`, `sc-claim`, `sc-response` | see StableIds.scala Scaladoc |
| Match candidate, decision | `sc-candidate`, `sc-decision` | left, right (canonical), blockingKey or policyVersion |

Run IDs contain no timestamp. Normalizers accept URL forms (`https://doi.org/`, `https://openalex.org/`, `https://orcid.org/`) and emit the namespaced form.

Pinned example, recomputed independently:
```
printf 'sc-edge:v1\x1fdblp:homepages/s/JSmith\x1forcid:0000-0002-1825-0097\x1f2020-2024\x1fgraph-policy-v1' | sha256sum
 -> 305b3a968464fbe1e6f7749f2d23ed77e7cd86b7aa500f7359cbad4e0037c29a   (equals the pinned sc-edge ID)
printf 'J. Smith and A. Jones coauthored conf/x/Y20 in 2020.' | sha256sum
 -> 9f0f9e99b4c78b91fa75013f0dc6b4448e10fafd659a1bfc314e26bc5bd754ff   (equals the pinned content hash)
```
The `sc-chunk`, `sc-work`, `sc-researcher` and `sc-venue` pins were recomputed the same way, and all four matched the code's output. Chunk: `6c49ae345ac09390a246c2d891d45bb4d133c1905a6a8107b0330b090c598f94`. Work: `ff8deeed...ba3dc`. Researcher (parts `er-policy-v1`, `sc-mention:v1:aaa`): `35a35e718e48aee805d60c9970573e6aed6ed0b099ecf8c460fad322e9f18eca`. Venue: `a9b8f495...a570`.

## Pair canonicalization rule (C4)

- Byte order compares the UTF-8 bytes of the two strings as unsigned values (0 to 255), a shorter prefix sorting first. This equals Unicode code-point order.
- It is not `String.compareTo`, which compares UTF-16 code units. The test `byte order is unsigned UTF-8 order and differs from String.compareTo` pins the disagreement: U+1F600 against U+E000 compares negative under String.compareTo and positive under byte order.
- `UndirectedPair.isCanonical(a, b)` is `compare(a, b) < 0`. Self-pairs are never canonical.
- `canonical(a, b)` orders the pair and throws on a self-pair. `canonicalOrDrop` returns None for a self-pair.
- Validation rejects a reversed pair and a self-pair in CoauthorPairCandidate, CoauthorEdge, MatchCandidate, MatchDecision, and undirected GraphEdge. A directed GraphEdge may run from the larger to the smaller ID.

## Configuration precedence and keys

Precedence, lowest to highest:
1. Built-in defaults: classpath `scholarchain-defaults.conf`.
2. Versioned file: classpath `scholarchain.conf`. It overrides the defaults, pins the versioned policy names, and declares every environment override as `key = ${?VAR}`.
3. Environment variables, injected as a Map (`ConfigLoader.load(env)`; `loadFromProcessEnvironment` uses `sys.env`). Only `SCHOLARCHAIN_*` names are read.

Required keys have no default and fail the load when missing. Secrets appear only as secret IDs. Tests inject the environment map and never mutate the process environment.

Configuration keys (names only), under `scholarchain.`:
- `configVersion`
- storage: `region`, `dataBucket`, `vectorBucket`, `vectorIndex`, `neptuneEndpoint`, `neptunePort`, `dynamoTable`, `prefixes.{raw,hadoop,resolved,graph,metrics,evidence,runs}`
- graph: `policyVersion`, `metricVersion`, `windows.<label>.{startYear,endYear}`
- entityResolution: `policyVersion`, `acceptThreshold`, `rejectThreshold`, `maxAdjudicationsPerRun`
- algorithms: `bridge.{topK,minEdgeWeight,maxPathLength}`, `community.{resolution,maxIterations,randomSeed}`
- llm: `provider`, `synthesisModelId`, `adjudicationModelId`, `maxOutputTokens`, `maxTokensPerRun`, `maxConcurrency`, `anthropicSecretId`
- embedding: `provider`, `modelId`, `dimension`, `maxConcurrency`, `voyageSecretId`
- datasets: `{dblp,openalex,crossref,orcid}.{maxRecords,maxBytes}`

Required environment variables:
- `SCHOLARCHAIN_AWS_REGION`, `SCHOLARCHAIN_DATA_BUCKET`, `SCHOLARCHAIN_VECTOR_BUCKET`, `SCHOLARCHAIN_VECTOR_INDEX`
- `SCHOLARCHAIN_NEPTUNE_ENDPOINT`, `SCHOLARCHAIN_DYNAMODB_TABLE`
- `SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID`, `SCHOLARCHAIN_LLM_ADJUDICATION_MODEL_ID`
- `SCHOLARCHAIN_EMBEDDING_MODEL_ID`, `SCHOLARCHAIN_EMBEDDING_DIMENSION`
- `SCHOLARCHAIN_ANTHROPIC_SECRET_ID` when the LLM provider is `anthropic`
- `SCHOLARCHAIN_VOYAGE_SECRET_ID` when the embedding provider is `voyage`

Optional overrides use the same prefix: `NEPTUNE_PORT`, `PREFIX_*`, `GRAPH_POLICY_VERSION`, `METRIC_VERSION`, `ER_*`, `BRIDGE_*`, `COMMUNITY_*`, `LLM_PROVIDER`, `LLM_MAX_*`, `EMBEDDING_PROVIDER`, `EMBEDDING_MAX_CONCURRENCY`, and `DATASET_<SOURCE>_MAX_RECORDS` and `_MAX_BYTES`.

`ConfigLoader.configHash(resolved)` is `sha256:` over the sorted `path=value` lines of the `scholarchain` subtree. It feeds `RunManifest.configHash`.

## Schema versions

- `SchemaVersions.Records = 1`, `SupportedRecords = Set(1)`. Applies to all 22 wire records and to Provenance.
- `SchemaVersions.Config = 1`, `SupportedConfig = Set(1)`.
- ID format version `v1`, in every hashed ID prefix.

## Validation rules with their test names

All in ValidationSpec unless noted:
- Missing provenance: `rejects JSON with a missing provenance field`, `rejects blank provenance fields and a malformed provenance run ID`, `every record type validates its provenance`.
- Confidence in [0, 1]: `rejects confidence outside [0, 1]`.
- Unsupported schema versions: `rejects unsupported schema versions on records and provenance`, `rejects an unsupported schema version when reading JSON`. In ConfigSpec: `an unsupported configuration version is rejected`.
- Malformed stable IDs: `rejects malformed stable IDs`, `rejects an edge ID that does not match the formula`. In StableIdSpec: `external ID builders reject malformed input`, `ORCID check character: digit and X cases`.
- Undirected pair ordering: `rejects a reversed undirected pair`, `rejects a self-pair`, `a directed graph edge may run from the larger to the smaller ID`, `publication team must be sorted and distinct`. In StableIdSpec: `coauthor and undirected graph edge IDs reject a reversed pair`, `pair canonicalization: orders, rejects self-pairs, and drops them on request`, `byte order is unsigned UTF-8 order and differs from String.compareTo`.
- Time windows: `rejects a time window whose start year is after its end year`. In ConfigSpec: `a graph window whose start year exceeds its end year is rejected`.
- MatchOutcome limited to the four values: `MatchOutcome is limited to ACCEPTED, REJECTED, UNRESOLVED and CONFLICT`. In WireContractSpec: `enum wire strings are frozen`.
- Decision never invents an identifier: `a decision never names an identifier outside its candidates`.
- Evidence and answers: `evidence content hash must match the text`, `a bundle must not repeat an evidence ID`, `a supported claim must cite evidence`, `citations resolve against the evidence bundle`, `answers report window, metric version and run ID`.
- Run manifest and others: `run manifest validation`, `metrics must be finite and non-negative`, `graph nodes must have an ID of their node type`, `None options are omitted or null on the wire and read back as None`.
- Wire contract (WireContractSpec): 22 `wire example <Name> round-trips and is frozen` tests, `schema version constants are frozen`, `every enum value round-trips through JSON`, `a renamed field is rejected on read`.
- Stable ID pins (StableIdSpec): `coauthor edge ID is pinned`, `content hash is pinned`, `chunk ID is pinned`, `fallback work ID is pinned`, `identity researcher ID is pinned and independent of member order`, `venue ID is pinned`, `run ID, evidence ID, graph edge ID are pinned`, `plan, bundle, claim, response, candidate, decision, mention IDs are pinned`, `external IDs are used as-is with their namespace`, `NFC: composed and decomposed forms hash identically`, `a part containing the separator is rejected`, `parts are not ambiguous...`, `evidence and bundle IDs ignore the order...`, `run ID is timestamp independent and changes with commit, config, stage, attempt and snapshots`.
- Configuration (ConfigSpec): `the versioned files plus a full environment load`, three precedence tests, `a missing required value fails and names the key` (all nine required variables checked), `a required secret ID is enforced for the selected provider only`, `an unknown provider is rejected`, `invalid values are rejected`, `the process environment and system properties are not consulted`, `variables outside the versioned file's references are ignored`, `config hash is stable...`, `no secret value is configurable: only secret IDs are`, `dataset caps exist for every external source token`.

Test-first evidence: the wire tests failed (`missing wire/<Name>.json`) before the examples existed, and the config tests failed 10 of 15 before the resolver workaround. I did not otherwise demonstrate test failure against reverted behaviour.

## Source types and other enum wire strings (frozen in WireContractSpec)

- SourceType: `dblp`, `openalex`, `crossref`, `orcid`, `scholarchain`
- MatchOutcome: `ACCEPTED`, `REJECTED`, `UNRESOLVED`, `CONFLICT`
- EvidenceType: `PUBLICATION`, `COAUTHOR_EDGE`, `METRIC`, `PATH`, `COMMUNITY`, `BRIDGE`, `PROFILE`
- CollaborationMetric: `P_r`, `C_r`, `T_r`, `A_r`, `M_r`, `W_r`
- QueryOperation: `COAUTHOR_LOOKUP`, `TOP_COLLABORATORS`, `SHORTEST_PATH`, `COMMUNITY_OF`, `BRIDGE_RESEARCHERS`, `METRIC_LOOKUP`, `PROFILE_SUMMARY`
- VerificationStatus: `SUPPORTED`, `WEAKENED`, `UNSUPPORTED`, `REMOVED`
- NodeType: `RESEARCHER`, `WORK`, `VENUE`, `INSTITUTION`, `TOPIC`
- EdgeType: `COAUTHOR`, `AUTHORED_BY`, `PUBLISHED_IN`, `AFFILIATED_WITH`, `HAS_TOPIC`
- LlmProvider and EmbeddingProvider (config): `bedrock`, `anthropic` and `bedrock`, `voyage`

## Known unresolved dataset questions (for reconciliation)

- The exact DBLP key and person-key grammar (assumption 1).
- Whether Crossref or OpenAlex DOIs arrive in the lower-case form (core lower-cases on `normalizeDoi`).
- OpenAlex ID letter classes for topics (core accepts `T` and `C`).
- Which per-source cap numbers the manifest sets (assumption 3).
- Whether an ORCID iD can appear as an `externalIds` entry on an AuthorMention; core validates it as a researcher ID.

## Full file content

Not inlined, because scalafmt rewrote the Scala files after I wrote them and I did not re-read them. Read the exact content from the paths above. The two HOCON files were not touched by scalafmt, and the full text of all 22 wire examples is the content shown in the sample JSON above and in the repo. The build files `build.sbt` and `project/Dependencies.scala` were not changed.
