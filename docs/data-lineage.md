# ScholarChain data lineage

Status: Part B, 2026-11-29, checked against code commit `7fb89aa` (no code change in Phase 17; Part A draft
`b29c6ef`). Written from committed files only: fixtures, test resources, the committed DBLP sample, and the
archived results under `docs/agent-runs/` and `experiments/results/`. Nothing here was regenerated. No ID
below was computed by hand: each one is copied from a file named next to it. Where no committed file holds a
value, the step gives the formula and says "not shown" or "not recorded". Part B adds run-level facts of the
AWS runs (label `aws`) in anchor D and in the steps; the deployed stack no longer exists (destroyed
2026-11-28).

Related: [architecture.md](architecture.md) (the components), [api.md](api.md) (the routes),
[threat-model.md](threat-model.md) (provenance tampering).

## 1. What this document traces, and its limit

The question: how does one researcher's data travel from a DBLP record to an answer claim, and which
stable ID and run ID identify it at each step?

**No single committed file set follows one researcher through every step.** The Hadoop jobs ran on
real DBLP data locally and their outputs are not committed (they were under `target/`). The graph,
evidence and answer steps are committed only as a hand-built fixture world. The trace is therefore
built from three labelled anchors plus a fourth, anchor D, for the AWS runs, and each step says which anchor
it uses. **A trace of one researcher through the real AWS run is not recorded as files.** The demonstration
followed one researcher (Radu Timofte: 50 publications, 472 coauthors, coreness 47, an async query with 8 of 8
claims VERIFIED, then the evidence and explain calls) on the live stack before the toggles-off
([phase-15 decisions.md](agent-runs/phase-15/decisions.md), "Block C recorded"), but the IDs and bodies of that
trace were not archived, so none is reproduced here.

**Anchor D (label `aws`): run-level facts of the AWS runs.** Phase 14 run 8 (`ap7-tier-small-8`, commit
`89712b4`): Spark run ID `sc-run:v1:9177977c448d5776ba4654f6dbf41e95b8244a404756de1bf298397a5de56f92` (path
form `sc-run-v1-…6f92`), 1043 export files, 23 export invariants hold, Neptune load 8,306,611 vertex and
19,796,466 edge records, verification 12 of 12 counts equal, 500 `collaboration-community` vectors
([Phase 14 final report](agent-runs/phase-14/final-report.md), section 2). Phase 15: window-1 graph run
`sc-run-v1-29e274d2eb2fff08…` (10,000 works; 2,000 paper vectors) and the 50k graph run
`sc-run-v1-2966a78f…` (8,306,611 vertices, 19,796,466 edges, 4,000 profile and 3,000 paper vectors)
([Phase 15 final report](agent-runs/phase-15/final-report.md), section 1;
[summary](../experiments/results/phase-15/summary.md), sections 3 and 4). The Phase 16 evaluation notes that
the graph run of an answer is not recorded in the answer rows
([evaluation.md](evaluation.md), 10.11).

| Anchor | What it is | Source |
|---|---|---|
| **A. Real DBLP record, fixture test** | One real record of the committed 25-record DBLP sample, and the values the Hadoop J01 test asserts for it | [datasets/samples/dblp/dblp_real_sample.xml](../datasets/samples/dblp/dblp_real_sample.xml), [DblpExtractJobSpec.scala](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/DblpExtractJobSpec.scala) lines 56 to 70 |
| **B. Archived local run, real DBLP tier-main** | Run IDs of the local J09, entity-resolution and Spark runs accepted at the Phase 6 gate, and one Spark semantic summary | [phase-06 r4-run-manifest.json](agent-runs/phase-06/r4-results/r4-run-manifest.json), [phase-05 summary.json](agent-runs/phase-05/b3-results-final/summary.json), [summary_samples.jsonl](agent-runs/phase-06/r4-results/queries-r4/summary_samples.jsonl) |
| **C. Fixture world `benchmark-v1`** | The hand-written graph, the researcher `Alice Archer` (`dblp:homepages/r/R01`), and the service contract examples built on it | [world.json](../modules/rag/src/test/resources/benchmark/world.json), [contracts/](../modules/services/src/test/resources/contracts/manifest.json) |

Two cautions, because they could mislead a reader:

- The fixture world's IDs are partly readable labels, not hashes. Its mention ID is a label such as
  `sc-mention:v1:R01-W01` (in [Fixture.scala](../modules/spark/src/test/scala/org/scholarchain/spark/Fixture.scala)),
  its coauthor edge ID is `edge:dblp:homepages/r/R01|dblp:homepages/r/R02|all`, and its run ID is
  `sc-run:v1:` followed by `0123456789abcdef` repeated. A real run writes hashed IDs from the formulas in
  section 3. The evidence, plan, claim, bundle and response IDs in anchor C are real hashes, produced by
  the production functions over the fixture inputs.
- Anchor C's dataset snapshot is `fixture.2026`. Anchor B's is `dblp.xml.2026-11-01`.

## 2. The trace, step by step

### Step 0. The source record (anchor A)

The DBLP record `conf/dac/RoquetSRTSK24` (an `inproceedings`, `mdate="2025-01-19"`, year 2024) lists six
authors in order. Position 0 is `Lucas Roquet`, with the attribute `orcid="0009-0001-8458-516X"`.

| Item | Value | Source |
|---|---|---|
| Source dataset | `dblp` | manifest `source_dataset_names` |
| Snapshot label | `dblp.xml.2026-11-01` (the manifest's DBLP snapshot; the J01 test asserts every record carries it) | [dataset-manifest.yaml](../datasets/dataset-manifest.yaml) `dblp_snapshot_label`; DblpExtractJobSpec line 59 |
| Source record ID | the DBLP key `conf/dac/RoquetSRTSK24` | sample XML line 133 |
| Raw file checksum | `dblp-2026-11-01.xml.gz` sha256 `0376ad01...1b18` (full value in the manifest, `checksums`) | [dataset-manifest.yaml](../datasets/dataset-manifest.yaml) |

### Step 1. Hadoop J01 to J09

The nine MapReduce jobs, by class name as the code and [modules/hadoop/README.md](../modules/hadoop/README.md)
name them. The job order on EMR is J01, J02, J03, J04, J07, J08, J05, J06, J09.

| Job | Class | What it writes (output directories) | Policy version in `provenance.policyVersion` |
|---|---|---|---|
| J01 | `DblpExtractJob` | `works/`, `author-mentions/`, `researchers/`, `venues/`, `institutions/`, `affiliation-links/`, `work-links/`, `source-record-details/`, `non-person-homepages/`, `rejects/` | `hadoop-j01-dblp-extract-v1` |
| J02 | `SourceNormalizeJob` | the same for OpenAlex, Crossref and ORCID, plus `topics/` and `work-topic-links/` | `hadoop-j02-source-normalize-v1` |
| J03 | `ExactIdentifierIndexJob` | `identifier-index/` | `hadoop-j03-exact-identifier-index-v1` |
| J04 | `ExactIdentifierJoinJob` | `exact-matches/`, `exact-conflicts/`, `exact-truncated/`, `oversize-groups/` | `hadoop-j04-exact-identifier-join-v1` |
| J05 | `BlockingKeyJob` | `blocks/`, `oversize-blocks/`, `oversize-block-summaries/` | `hadoop-j05-blocking-key-v1` |
| J06 | `CandidateJoinJob` | `candidates/` (`MatchCandidate`) | `hadoop-j06-candidate-join-v1` |
| J07 | `PublicationTeamJob` | `publication-teams/`, `author-papers/`, `mention-blocking-inputs/`, `work-blocking-inputs/` | `hadoop-j07-publication-team-v1` |
| J08 | `CoauthorPairExpansionJob` | `coauthor-pairs/`, `oversize-pairs/`, `team-stats/` | `hadoop-j08-coauthor-pair-expansion-v1` |
| J09 | `GraphCandidateExportJob` | the Spark export datasets (works, author-mentions, author-papers, coauthor-pair-candidates, researchers, venues, topics, institutions, links, three exact-identifier group datasets, `_export-manifest.json`) | `hadoop-j09-graph-candidate-export-v1` |

Output path rule: `<base>/<job>/snapshot=<snapshot>/run=<run segment>/`, where the run segment is the run
ID with `:` replaced (`sc-run-v1-<64 hex>`) ([modules/hadoop/README.md](../modules/hadoop/README.md),
"Common rules"). Every record carries `Provenance(sourceDataset, snapshot, sourceRecordId, runId,
policyVersion, schemaVersion)`
([Records.scala](../modules/core/src/main/scala/org/scholarchain/core/Records.scala) line 51).
Malformed, duplicate and conflicting records go to `rejects/<reason>/`, never dropped silently.

What J01 produces for the anchor A record, asserted by
[DblpExtractJobSpec.scala](../modules/hadoop/src/test/scala/org/scholarchain/hadoop/DblpExtractJobSpec.scala)
(a local fixture test, not an AWS run):

| Output | Value | Stable ID rule (section 3) |
|---|---|---|
| Work ID | `dblp:conf/dac/RoquetSRTSK24` | `workIdFromSource("dblp", key)`: namespace plus the DBLP key, used as is |
| Work year | 2024 | |
| Work external ID | `doi:10.1145/3649329.3655688` (from the record's `ee` link) | `normalizeDoi` |
| Mentions | six, positions 0 to 5 | `mentionId(source, snapshot, sourceRecordId, position)`: a hash, value not shown |
| Mention 0 raw name | `Lucas Roquet`, external ID `orcid:0009-0001-8458-516X` | `normalizeOrcid` |
| Run ID | the test's `params.runId` (a test value) | `runId` formula, section 3 |

The AWS runs' run IDs are in anchor D (section 1). The J01 to J09 output paths of the AWS runs follow the
pattern `<base>/<job>/snapshot=<snapshot>/run=<run segment>/` ([architecture.md](architecture.md), section 2);
their object listings were not archived as files (the Phase 16 reproducibility group compared S3 prefix sizes,
[evaluation.md](evaluation.md), section 8).

J03 and J04 then group mentions and researchers by shared normalized identifiers (DOI, ORCID,
OpenAlex ID, DBLP key, and the DBLP name keys with the `dblpname:` prefix). Conflicting authoritative IDs go to `exact-conflicts/` and are never merged. J05 and J06 produce
`MatchCandidate` records for pairs that share a blocking key. J07 and J08 build the author teams and the
canonically ordered coauthor pairs (a team above `hadoop.maxTeamSize`, default 50, goes to
`oversize-pairs/`). J09 exports all of it for Spark.

### Step 2. Entity resolution

`org.scholarchain.entityresolution.cli.Main resolve` reads the J01, J02, J04, J05, J06 and J07 run
directories and writes `assignments/` (one `EntityAssignment` per mention and per source work),
decisions, conflicts and `summary.json`
([modules/entity-resolution/README.md](../modules/entity-resolution/README.md)).

- The assignment record
  ([HandoffRecords.scala](../modules/core/src/main/scala/org/scholarchain/core/HandoffRecords.scala) line
  413) holds `entityId`, `canonicalId`, `matchPath`, `clusterSize`, `decisionIds`, `reasons`,
  `policyVersion` and `provenance`.
- The canonical ID of a researcher cluster is its DBLP homepage ID, else its ORCID, else its OpenAlex
  author ID, else `StableIds.researcherIdFromIdentity` of its smallest member mention (README line 281).
  A conflicting twin never shares a canonical ID (rule P5-18).
- The match decision ID is `matchDecisionId(left, right, policyVersion)`
  ([StableIds.scala](../modules/core/src/main/scala/org/scholarchain/core/StableIds.scala) line 561).

For anchor A, the mention `Lucas Roquet` carries `orcid:0009-0001-8458-516X`. By the rule above, if no
DBLP homepage record is in its cluster, its canonical ID would be that ORCID. The committed files do not
show the resolution of this mention, so **the canonical ID of this researcher is not shown**.

Anchor B records the identity of the real local run (archived):

| Item | Value | Source |
|---|---|---|
| ER run ID | `sc-run:v1:f0c9d0c8f8e2e84f4d3a1ef3010c825f0f88f048435ec3b4fc2cb71f12070364` | [summary.json](agent-runs/phase-05/b3-results-final/summary.json), also `erRunId` in the Phase 6 run manifest |
| Policy and feature version | `er-policy-v2`, `f1`; thresholds accept 0.9, reject 0.4; prompt `prompt-v1` | same file |
| Adjudication cache sha256 | `eed227cdca3d7d71b7a83092d7a2fcc35c148b5f7b624cc4a6ba169b397ab8de` | `adjudicationCacheSha256` in the Phase 6 run manifest |
| Researcher decisions | for example `exact_id` CONFLICT 17,542 and `llm_adjudicated` UNRESOLVED 202 (negative and uncertain outcomes are kept) | `decisionsByKindPathOutcome` in summary.json |

### Step 3. Spark graph and metrics

Spark reads the J09 export and the ER output, never raw data. Its run ID hashes the graph and metric
version labels, the J09 run ID and export-manifest sha256, the ER run ID and policy version, the cache
sha256 and the configuration ([modules/spark/README.md](../modules/spark/README.md), "Inputs (S1) and run
identity (S9)"). It uses no clock and no commit SHA. Jobs: 1 canonical tables, 2 coauthorship graph,
3 collaboration metrics, 4 components, 5 paths and diameter, 6 communities, 7 bridges, 8 k-core,
9 temporal comparison, 10 semantic summaries, 11 exports.

Anchor B, the accepted local run `r4`
([r4-run-manifest.json](agent-runs/phase-06/r4-results/r4-run-manifest.json)):

| Item | Value |
|---|---|
| Dataset snapshot | `dblp.xml.2026-11-01` |
| J09 run ID | `sc-run:v1:6b315eb376aacb13ef9d2cafc48f90e88ad3509ddb24139ec2c27319caadc7f5` |
| J09 export manifest sha256 | `sha256:b9b07af409540b52b3a895a3b76e005e7f7c2c502836d957606d3e9ed7be423d` |
| Spark run ID | `sc-run:v1:08187dc437c8d6af50d513c6b44ed4368472efc7430096fbfdc45703cf718231` |
| Graph and metric versions | `spark-graph-v1`, `spark-metrics-v1` |
| Commit SHA recorded in the manifest | `eba7e8b17d85e9c89ac6a9ba1520380af425de7d` |
| Counts | 189,661 resolved and 51,427 unresolved researcher nodes; 1,270,406 coauthor edges in window `all` ([researcher_nodes.jsonl](agent-runs/phase-06/r4-results/queries-r4/researcher_nodes.jsonl), [coauthor_edges.jsonl](agent-runs/phase-06/r4-results/queries-r4/coauthor_edges.jsonl)) |

An example of a researcher in that run, from job 10 (semantic summaries):
[summary_samples.jsonl](agent-runs/phase-06/r4-results/queries-r4/summary_samples.jsonl) holds the
summary `sc-summary:v1:99cf97e32f80533dd524f345b81d5c3689d7a9f769536dfd8199513fe82cf31b` for
`Yu Qiao 0001` (resolved, window `all`): 181 publications, 874 distinct coauthors (its content hash is in the
file). That row shows the metrics kept separate (P_r, C_r, T_r, A_r, M_r and
W_r appear as separate figures, not one score). The DBLP record keys behind that researcher are not in
the archived summary, so the link back to a step-0 record is not shown.

Anchor C, the same stage on the fixture: researcher `dblp:homepages/r/R01` (`Alice Archer`) has, in
window `all`, publicationCount 2, distinctCoauthorCount 2, totalCoauthorOccurrences 3, average 1.5,
maximum coauthors on one paper 2 and weighted degree 3
([world.json](../modules/rag/src/test/resources/benchmark/world.json), the `researchers[0].metrics.all`
object, and a hand count in the Phase 6 fixture, [Fixture.scala](../modules/spark/src/test/scala/org/scholarchain/spark/Fixture.scala)).
Her coauthor edge with `dblp:homepages/r/R02` (`Bob Baker`) has `jointPublicationCount` 2, first year 2023,
last year 2024, supporting works `dblp:conf/t/W01` and `dblp:conf/t/W02` (world.json, `edges[0]`). In a
real run that edge's ID is `StableIds.coauthorEdgeId(a, b, window, policyVersion)`, a `sc-edge:v1:<hex>`
hash ([CoauthorGraphBuilder.scala](../modules/spark/src/main/scala/org/scholarchain/spark/CoauthorGraphBuilder.scala)
line 26). The fixture uses the readable form instead.

### Step 4. The Neptune load

Spark job 11 writes the Gremlin CSV export and `load-manifest.json` under
`s3://<graph bucket>/graph/run=<id>/export/`. The loader task
(`org.scholarchain.storage.LoadMain plan`, then `load`) runs a vertices job and then an edges job with
the Neptune bulk loader, then verifies counts by label and traces a seeded sample of `COAUTHORED_WITH`
edges back to their evidence records ([modules/storage/README.md](../modules/storage/README.md),
"Neptune (phase-07 L6)"). A run guard refuses to load when a snapshot vertex's run ID differs from the
run. The loader records each stage in the `RunLedger` DynamoDB table and is idempotent: a second load of
the same run is a no-op (`LoadServiceSpec`, quoted in the
[Phase 11 coverage map](agent-runs/phase-11/coverage-map.md), row 18).

What the read side returns for the fixture researcher, from the committed contract example
[graph-node.response.json](../modules/services/src/test/resources/contracts/graph-node.response.json)
(node `dblp:homepages/r/R03`, `Carol Chen`): the node carries the metrics as separate properties per window
(`publicationCount_all`, `distinctCoauthorCount_all`, `weightedDegree_all`, ...) and
`componentId_all`, `communityId_all`. The edge example
[graph-neighbors.response.json](../modules/services/src/test/resources/contracts/graph-neighbors.response.json)
shows `supportingWorkIds` (`dblp:conf/t/W01`) and an `evidencePointer` into
`export/evidence/coauthor/shard=0000.jsonl`.

The load of the AWS run (label `aws`): Neptune vertex and edge record counts and the 12-of-12 verification are
in anchor D. The load IDs are in the loader's log output and the `RunLedger` rows
([dynamodb/RunLedger.json](agent-runs/phase-14/evidence/phase-14-close/dynamodb/RunLedger.json), exported by
`archive-evidence.sh --export-dynamodb` at the Phase 14 close).

### Step 5. The vectors

Spark job 10 prepares bounded semantic summaries (at most 10,000 in total, split by type in
`spark.summarySplit`). The embedding worker (`org.scholarchain.rag.EmbedMain run`) reads those units,
writes the long text to the `rag` bucket, embeds each unit with `voyage-4-lite` (1024 dimensions) and
puts it in one of the five S3 Vectors indexes. The vector key is
`<documentType>:<entityId>:<window>`. The text lives at `textS3Uri` and its hash at `textHash` (both
non-filterable). `embeddingModel`, `templateVersion` and `runId` are filterable metadata
([modules/storage/README.md](../modules/storage/README.md), "S3 Vectors (phase-07 L9)"; chunk ID formula
`StableIds.chunkId`).

The committed example of a vector key and its metadata is the recorded embedding fixture, not the
benchmark researcher: [units.jsonl](../modules/rag/src/test/resources/fixture/units.jsonl) first line,
`documentType` `researcher-profile`, `entityId` `dblp:homepages/fx/gnn1`, window `all`, run `sc-run:v1:fixture`.
**No committed vector exists for `dblp:homepages/r/R01`**, so the vector for Alice Archer is not shown.
Vector counts of the AWS runs (label `aws`): 500 (Phase 14) and 2,000, then 4,000 profile plus 3,000 paper
vectors (Phase 15), 9,500 in total against the 10,000 ceiling (A5). The embedder's per-run cap is the
required `--max-units N` of `EmbedMain run` ([modules/rag/README.md](../modules/rag/README.md)), so the full
command is `EmbedMain run --units <uri> --max-units <N>`; the Part A text omitted the flag. The demonstration's
vector query (item 13) was recorded on video; no output file of it is archived in the repository (not recorded).

A semantic hit never proves a claim: in the answer path a SEMANTIC evidence item cannot verify a typed
claim ([tests/adversarial/Q15InjectedDataSpec.scala](../tests/adversarial/Q15InjectedDataSpec.scala)).

### Step 6. An evidence item (anchor C)

The answer to "Who are Alice Archer's direct coauthors?" cites one evidence item, from
[evidence.response.json](../modules/services/src/test/resources/contracts/evidence.response.json):

| Field | Value |
|---|---|
| `evidenceId` | `sc-evidence:v1:e4f56551475a58e9c4cb0b662f3d3d9faafb3714bb3d105e3dd85904dc1b5475` |
| `evidenceType` | `COAUTHOR_EDGE` |
| `subjectIds` | `dblp:homepages/r/R01`, `dblp:homepages/r/R02` |
| `window`, `metricVersion` | 1 to 9999 (`all`), `spark-metrics-v1` |
| `provenance` | sourceDataset `scholarchain`, snapshot `fixture.2026`, sourceRecordId `edge:dblp:homepages/r/R01\|dblp:homepages/r/R02\|all`, policyVersion `evidence-builder@1`, runId `sc-run:v1:0123456789abcdef...` (the fixture run) |
| `contentHash` | `sha256:a75d80a48c8662e46ad5223167587e2bd0ee0c2cfd2caea855b8171c4120825d` |
| `evidencePointer` | `export/evidence/coauthor/shard=0000.jsonl#edge:dblp:homepages/r/R01\|dblp:homepages/r/R02\|all` |
| `support.text` | the edge record with `jointPublicationCount` 2 |

The evidence ID is `StableIds.evidenceId(type, contentHash, window, metricVersion, subjectIds)`. The same
text and subjects in another window or metric version therefore get another ID. The item is stored in the
`EvidenceBundle` DynamoDB table by the `api` service. An item that could not be stored is reported (log
line, counter and a response field), see [api.md](api.md).

### Step 7. The answer and its claim (anchor C)

The sync query in [query-sync.request.json](../modules/services/src/test/resources/contracts/query-sync.request.json)
returns [query-sync.response.json](../modules/services/src/test/resources/contracts/query-sync.response.json).
The audit record for it is [explain.response.json](../modules/services/src/test/resources/contracts/explain.response.json).

| Object | ID (copied from those files) | Formula |
|---|---|---|
| Query | `sc-query:v1:7da965798142dabfc9d546de93c2cc6e21d8d80d4f9a236103702bf1d0458ec3` | `newQueryId(nonce, createdAtMillis)`: random per request |
| Job | `sc-job:v1:e239a390a9494deccedd861b09f6a331417da012f598d206215d1c2e5f170d86` | `jobId(queryId)`: derived 1:1 from the query ID |
| Plan | `sc-plan:v1:9b574ad02b023fe571760f97d009f08396ffe05a4e382d22910cab5c1f1765b0` (operation `DIRECT_COAUTHORS`, template `graph.strongestCoauthors`) | `queryPlanId` |
| Evidence (two items in the bundle; one cited) | `sc-evidence:v1:e4f56551...5475` (cited) and `sc-evidence:v1:0f551297...9365` | `evidenceId` |
| Bundle | `sc-bundle:v1:ae1c22f171b43c9fc375f00bdadd651d90a04f0d082b47300c9314344583ec67` | `bundleId(planIds, evidenceIds)` |
| Claim | `sc-claim:v1:47d2a77ad0c228b4d055298ed78af85c89911a06ecd0d24061dc25b907e4d1d3`, text "Bob Baker is a direct coauthor of Alice Archer, with 2 joint publications over all time.", type `METRIC`, metric `jointPublicationCount`, value `2`, status `VERIFIED`, reason `value-equals-record` | `claimId` |
| Response | `sc-response:v1:520428b7ad0a3ac0ec411082290efb8071a5b6742882774fb6b63669363477e5`, `answerStatus` `VERIFIED` | `responseId` |
| Run | `sc-run:v1:0123456789abcdef...` (fixture), metric version `spark-metrics-v1`, snapshot `fixture.2026` | |
| Prompt | `query-planner@1`, file `runtime/query-planner.v1.md`, sha256 `60324d87158e527a88aa94c3d86e2bef8efc65a7788ef20e8eaa6953075dd794` | |
| Model | provider `anthropic`, `claude-haiku-5-5` | |

The chain of custody for the claim: claim `sc-claim:v1:47d2...` cites evidence
`sc-evidence:v1:e4f5...`, whose content hash and pointer lead to the stored edge record
(`jointPublicationCount` 2), which equals the Spark metric of the edge between `R01` and `R02`
(world.json), which is supported by the works `dblp:conf/t/W01` and `dblp:conf/t/W02`. The verifier
compares the claim's number with the evidence record and keeps the claim only when they agree. An
unsupported claim is removed or labelled; claims the verifier removed stay in `answer.claims` with their
own status ([api.md](api.md)).

The contract example files are fixtures run against fakes by `ContractSpec`. They are not an AWS
result. The query, evidence and explain responses of the live API were recorded in the demonstration and
the Phase 14 smoke (`answerStatus=VERIFIED`, evidence lookup 200); their bodies are not archived as files
("not recorded").

## 3. Stable-ID formulas

All hashed IDs have the form `sc-<kind>:v1:<64 lowercase hex>`. The implementation is in
[StableIds.scala](../modules/core/src/main/scala/org/scholarchain/core/StableIds.scala) and
[Hashing.scala](../modules/core/src/main/scala/org/scholarchain/core/Hashing.scala).

**Hashing rule** (`Hashing.hashedId`): the tag is `<prefix>:v1`. The canonical string is the tag followed by
the parts, each NFC-normalized, joined with the unit separator U+001F. A part may not contain U+001F.
The ID is the tag, a colon and the SHA-256 (lowercase hex) of the UTF-8 bytes of that string. Lists that
are sets (subjects, evidence IDs) are sorted by byte order and de-duplicated before they are appended.
`Hashing.contentHash(text)` is `sha256:` plus the SHA-256 of the NFC UTF-8 text.

| Kind | Prefix or form | Parts (in order) | Function |
|---|---|---|---|
| Work from a source | `dblp:<key>`, `doi:<doi>`, `openalex:W...` | the namespace and the authoritative ID, used as is | `workIdFromSource` |
| Work, fallback | `sc-work` | normalized title, year or empty, normalized first-author key | `workIdFallback` |
| Researcher from an external ID | `dblp:homepages/...`, `orcid:...`, `openalex:A...` | the validated canonical external ID, used as is | `researcherIdFromExternal` |
| Researcher identity | `sc-researcher` | policy version, then the byte-order smallest member mention ID | `researcherIdFromIdentity` |
| Author mention | `sc-mention` | source type, snapshot, source record ID, position | `mentionId` |
| Venue, institution, topic | `sc-venue`, `sc-institution`, `sc-topic` | the normalized name or label (OpenAlex IDs are used as is when present) | `venueId`, `institutionId`, `topicId` |
| Coauthor edge | `sc-edge` | researcher A, researcher B (canonical order, not a self-pair), `startYear-endYear`, policy version | `coauthorEdgeId` |
| Graph edge | `sc-gedge` | edge type, `D` or `U`, source, target, policy version, window key or empty, then the sorted evidence IDs | `graphEdgeId` |
| Evidence | `sc-evidence` | evidence type, content hash, window key or empty, metric version or empty, then the sorted subject IDs | `evidenceId` |
| Chunk or profile | `sc-chunk` | entity ID, source version, document type, ordinal or empty, text hash | `chunkId` |
| Run | `sc-run` | commit SHA, configuration hash, stage name, attempt, then sorted `source=snapshot` strings | `runId` (Hadoop runs); the Spark run ID is built by `RunContext` from the inputs listed in step 3 |
| Query plan | `sc-plan` | operation, template ID, window key or empty, then sorted key and value pairs | `queryPlanId` |
| Evidence bundle | `sc-bundle` | number of plans, the plan IDs in order, then the sorted evidence IDs | `bundleId` |
| Claim | `sc-claim` | claim text, type, window, metric name, value, hop start, hop end, work ID, subject count, sorted subjects, sorted evidence IDs | `claimId` |
| Response | `sc-response` | number of plans, plan IDs, bundle ID, answer text, abstention reason or empty, sorted claim IDs | `responseId` |
| Query | `sc-query` | nonce and creation time in milliseconds | `newQueryId` |
| Job | `sc-job` | the query ID | `jobId` |
| Idempotency record | `sc-idem` | caller hash (`sha256:<hex>`), the `Idempotency-Key` value | `idempotencyRecordKey` |
| Match candidate | `sc-candidate` | left, right (canonical order), blocking key | `matchCandidateId` |
| Match decision | `sc-decision` | left, right (canonical order), policy version | `matchDecisionId` |

Run IDs are independent of any timestamp. The Hadoop run ID formula hashes the commit SHA, so a different
commit gives a different run ID. The Spark run ID hashes inputs and configuration but not the code, which
the Phase 6 gate recorded as finding F1 (r3 and r4 share a run ID;
[phase-06 human-gate.md](agent-runs/phase-06/human-gate.md)).

## 4. Provenance fields

Every transformed record carries the six fields of
[`Provenance`](../modules/core/src/main/scala/org/scholarchain/core/Records.scala):

| Field | Meaning | Example (anchor C evidence item) |
|---|---|---|
| `sourceDataset` | the source dataset or `scholarchain` for derived records | `scholarchain` |
| `snapshot` | the manifest label of the input, verbatim | `fixture.2026` |
| `sourceRecordId` | the record in the source or the derived object it came from | `edge:dblp:homepages/r/R01\|dblp:homepages/r/R02\|all` |
| `runId` | the run that wrote the record | `sc-run:v1:0123...cdef` |
| `policyVersion` | the policy or schema version that produced it | `evidence-builder@1` |
| `schemaVersion` | the record schema version | 1 |

Rejected, unresolved, conflicting and oversize records go to versioned outputs (`rejects/`,
`exact-conflicts/`, `oversize-*`, the ER conflict outputs, the Spark `rejects/`). Their counts are in the
run manifests. Reproducibility: a Spark run writes `run-manifest.json` (inputs with checksums,
configuration, outputs with row counts, counters and invariants) and `load-manifest.json`; a Hadoop run
writes `job-summary.json`; the deployment writes the records listed in [runbook.md](runbook.md).

## 5. Known gaps in this trace

- No single researcher is followed from a DBLP record to an answer in committed files (section 1).
  The live trace was demonstrated but not archived as files (section 1).
- The canonical ID, the mention IDs and the J01 to J09 output paths for anchor A are not shown.
- No committed vector exists for the fixture researcher `dblp:homepages/r/R01`.
- The Neptune load, the S3 Vectors counts and the `RunLedger` rows are summarised in anchor D (the rows are in
  the Phase 14 evidence export). The live API response bodies are not archived.
- Evidence IDs do not include the run ID. `GET /v1/evidence/{id}` returns the provenance of the run that
  first stored the item ([modules/services/README.md](../modules/services/README.md), "Known limits", m3).
