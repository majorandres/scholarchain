# Phase 11 coverage map (T1, test-engineer, wave 0)

Basis: the 21 spec categories, in order. Every verdict comes from reading the test bodies and the production code named. No test was run in wave 0.

Legend. COVERED: a test asserts the behaviour and would fail if it broke. WEAK: a test exists but would pass with the behaviour broken (none proven in this wave; see "WEAK findings"). GAP: no test for the behaviour. "known: id" refers to `orchestrator-notes.md`, "Known items".

Paths are relative to the repository root. Module trees are written `M/<mod>` for `modules/<mod>/src/test/scala/org/scholarchain/<mod>`.

## Row 1. Malformed and truncated DBLP XML

| Item | Detail |
|---|---|
| Existing tests | `tests/adversarial/MalformedXmlSpec.scala`: ADV-1.01 neighbours survive; 1.02 unclosed element; 1.03 undeclared entity; 1.04 XXE `file:///etc/passwd` never resolved; 1.05 DOCTYPE entity not expanded; 1.06 CDATA; 1.07 comment; 1.08 `>` in attribute; 1.09 nested `<booktitle>`; 1.10 missing key (counter MISSING_KEY); 1.11 invalid key; 1.13 self-closing record; 1.14 space in end tag; 1.15 3000-level nesting; 1.16 conservation (accepted + rejected = frames); 1.17 garbage between records; 1.18 raw `<book ` in text; 1.19 truncated final record is `unterminated_record`; 1.20 file ends inside a start tag; 1.21 empty file, header only, random bytes; 1.22 and 1.23 record size limit boundary; 1.24 unsupported type; 1.26 to 1.28 CDATA literal and no injection; 1.30 no NUL marks or file path in output. `tests/adversarial/SplitBoundarySpec.scala` ADV-7.00 to 7.10 (every byte offset as a split boundary, bzip2 blocks, J01 with tiny splits). `M/hadoop/dblp/DblpParserSpec`, `DblpMarkupSpec`, `DblpInputFormatSpec`, `DblpDefectJobSpec`, `DblpInputJobSpec`. |
| What they assert / code | Exact reject reasons, counters and conservation on real J01 runs. Code: `modules/hadoop/.../dblp/DblpRecordScanner.scala`, `DblpXmlInputFormat.scala`, the J01 job. |
| Verdict | COVERED for text-level malformation and truncation. ADV-1.15 accepts either outcome, but it asserts exactly one of accepted or rejected, so a crash fails it. |
| Sub-row 1b: truncated or corrupt compressed stream | GAP. Searches for `corrupt`, `truncated gz`, `EOFException` and `bad gzip` over `modules/hadoop` tests and `tests/**` found nothing. `DblpInputJobSpec` and `DblpInputFormatSpec` read only intact gzip and bzip2 files. Real DBLP input is `dblp.xml.gz`, so a cut download is the realistic truncation. |
| Test to add (1b) | `tests/adversarial/CompressedInputSpec.scala`, using `AdvSupport` (`writeBytes`, `chain`, `conf`). Cases: gzip cut at 25, 50 and 99 percent of its bytes; bzip2 cut mid-block; a garbage trailer. Assertion: J01 must not report success with fewer works and no signal. It must fail the job, or emit a reject or counter that names the truncation, and `accepted + rejected` must equal the frames that were readable. Code: `DblpXmlInputFormat` (codec branch, line ~100). Written in `tests/**`: yes. Candidate defect for hadoop-engineer if a truncated archive gives a normal partial result (data loss without a trace, provenance rule "nothing dropped silently"). |

## Row 2. Unicode normalization and confusable characters

| Item | Detail |
|---|---|
| Existing tests | `tests/adversarial/UnicodeEntitySpec.scala` ADV-2.01 to 2.14: ISO-8859-1 bytes, DTD entities, numeric references, NFC form of decomposed names, confusables not folded, venue IDs under NFC, `&amp;` decoded once, CRLF/tab collapse, invalid references, mention IDs independent of spelling, UTF-8 round trip, input charset default. `M/core/StableIdSpec`: NFC composed vs decomposed hash equal, list parts NFC-sorted. `M/core/Phase9Spec` K6: `Hashing.normalizeKey`. `M/entity-resolution/keys/TextSpec` "cross-script confusables are not folded (policy)", `NamesSpec` decomposed and precomposed parse equal, `BlockingKeysSpec` keys equal across Unicode form. `M/spark/NameKeySpec` decomposed display name gets the same key. |
| What they assert / code | Exact normalized strings, IDs and keys. Code: `hadoop` DBLP mapping, `core` `Hashing`, `StableIds`, `keys` `Text`, `Names`. |
| Verdict | COVERED for ingest, IDs, keys. |
| Sub-row 2b: runtime question text (NFD, full-width, zero-width space, Cyrillic confusable) | GAP (low value). `ResolverSpec` covers case and spacing of a name and hostile text. It has no decomposed question, no zero-width character, no confusable. |
| Test to add (2b) | `tests/adversarial/UnicodeQuestionSpec.scala` with `Q15` (`runtime`, `world`, `NoModel`) over the benchmark world. Cases: "Alice Archer" in NFD resolves to the same researcher as NFC; a Cyrillic `А` or a zero-width space inside the name must not resolve to the Latin researcher (RESEARCHER_NOT_FOUND, never a wrong researcher). Code: `rag/.../Resolver.scala` (`Hashing.normalizeKey`). In `tests/**`: yes. Optional. |

## Row 3. Duplicate and conflicting DOI records

| Item | Detail |
|---|---|
| Existing tests | `tests/adversarial/DuplicateIdentifierSpec.scala` ADV-4.01 to 4.15 (same key 3 times; later mdate wins; same-mdate tie-break; J01 file-order independence; J02 duplicate vs conflict; DOI case and host forms; one DOI with different DBLP keys and OpenAlex IDs is an exact CONFLICT; shared ORCID; every key in exactly one of matches or conflicts; J04 order independence; J03 twice; cap 2 keeps the smallest). `tests/adversarial/ExactTruncationChainSpec.scala` ADV-9.01 to 9.05. `tests/integration/ErConflictNeverMergesSpec.scala` (a DOI conflict is a CONFLICT under policy v1, never merged though the score would merge; control pair is ACCEPTED). `tests/integration/ErPolicyV2RulesSpec.scala` (different DOIs REJECTED with `id_differs:doi`, never scored). `M/hadoop/ExactIdentifierSpec`, `ExactCollapseSpec`. `M/spark/Wave1Spec` "P5-18 flags a canonical ID held by two clusters". |
| Verdict | COVERED. Cross-module path (Hadoop exact groups into ER decisions) is in the two ER integration specs. ER policy changes are out of scope (A8). |

## Row 4. Common author names and reordered author lists

| Sub-row | Detail |
|---|---|
| 4a. Common names | `tests/adversarial/CommonNamesSpec.scala` ADV-5.01 to 5.07 (400+ "Wei Wang" mentions, suffixes `0001`/`0002` kept, no researcher created from a name, 4 mentions of one paper give 6 pairs and no self-pair, pair total 200+6+4, E1 dblpname keys, display name as printed). `tests/adversarial/Q15AbstentionSpec.scala` ("Wei Wang" abstains AMBIGUOUS_RESEARCHER and lists the two homonyms; maxCandidates bound). `M/entity-resolution/DeciderSpec`, `ResolveSpec` (`exact_group_truncated:dblpname:Wei Wang`), `keys/NamesSpec`, `MatchFeaturesSpec` (suffix: two persons not identical). `tests/integration/ErConflictNeverMergesSpec.scala` (`Jane Smith` vs `Jane Smith 0002` in different dblpname keys). Verdict: COVERED. |
| 4b. Reordered author lists | GAP. Searches for reorder, permutation, author order, swapped found only: `GiantTeamSpec` ADV-6.02 (author order kept within one run), `ValidationSpec` "mention team keeps author order", `UnitSpec` "ordered by mention ID", and `Wave1Spec` "canonical pair order". `PipelineDeterminismSpec` ADV-8.04 reverses input and record order, not the author order inside a record. `keys/MatchFeaturesSpec` tests name-order, not author-list order. |
| Test to add (4b) | `tests/adversarial/ReorderedAuthorsSpec.scala`, two parts. (i) Hadoop: the same DBLP paper written twice with the same authors in reversed order (use `AdvSupport.inproc`). Assert J07 and J08 give the same set of unordered author pairs by name key, every pair canonical (A < B bytewise), no self-pair, positions travel with their mention, and the work keeps one work ID. Code: `hadoop` `PairExpansion`, J07, J08. (ii) ER with `ErFx` (`work`, `candidate`, `resolve`): two works with the same title and year, no shared DOI, authors reversed. Assert the decision is characterised, not a CONFLICT and never merged with a different work; the feature that flips is first-author equality (`MatchFeatures` `FirstAuthorKeyEqual`), the one that holds is `AuthorKeyJaccard`. This part asserts current ER behaviour and does not need any change under `modules/entity-resolution/**` (A8); if the behaviour is unwanted it goes to the final report as a known limit. In `tests/**`: yes. |

## Row 5. Very large blocking groups

| Item | Detail |
|---|---|
| Existing tests | `M/hadoop/BlockingSpec` (J05 splits a common-name block with the year level and reports sizes; still oversize after the last level; conservation; deterministic across reducer counts; cap above every group re-keys nothing; J06 rejects a block above the cap). `M/hadoop/CollapseSpillSpec` (P4-21 spill and re-key, P4-22 truncated groups never collapsed or evicted, P4-28 histograms). `M/hadoop/BlockSideTablesSpec` (table above `maxSideTableEntries` fails loudly). `tests/adversarial/SpilledCollapseSpec.scala` ADV-10.00 to 10.03. `tests/adversarial/ExactTruncationChainSpec.scala` ADV-9.01 to 9.05. `DuplicateIdentifierSpec` ADV-4.15. `M/spark/R2OversizeSpec` and `S2OversizeSpec` are about oversize WORKS (teams over the pair cap), not blocks. |
| Verdict | COVERED. Known: Phase 4 candidate volume, never-compared records become UNRESOLVED, J04 clash among evicted members shows as truncated. |

## Row 6. Coauthor edges with unresolved or conflicting researcher endpoints

| Item | Detail |
|---|---|
| Existing tests | `M/spark/Wave1Spec` ("13 researcher nodes, 12 resolved and one unresolved mention that is not merged"; ghost mention and ghost work rejected as MENTION_NOT_IN_ER, WORK_NOT_IN_ER, PAIR_MENTION_NOT_IN_ER; self-pairs from identity resolution dropped and counted; edge to the unresolved node has `bothResolved = false`; component and metric rows for both scopes). `M/spark/R2MinorSpec` finding 5: only the four accepting paths resolve, an unknown match path is not merged and the run says so. `M/spark/R2CommunitiesSpec` scope all vs resolved. `tests/integration/ErConflictNeverMergesSpec.scala` and `ErPolicyV2RulesSpec.scala` (CONFLICT and id_differs never merge). `tests/adversarial/Q15AbstentionSpec.scala` Q15.4 [H9] (mention-only matches abstain RESEARCHER_NOT_FOUND, mixes of resolved, unresolved and mention). `M/rag/ResolverMentionSpec`. |
| Verdict | COVERED. Known: `sc-mention` IDs cannot be hop endpoints (Phase 9), "Dacheng Tao" split upstream (A8). |
| Note | Spark's own logic is covered by spark-engineer's tests. `tests/**` cannot drive Spark (X-06-2). |

## Row 7. Empty and disconnected graphs

| Sub-row | Detail |
|---|---|
| 7a. Disconnected | COVERED in Spark module tests (hand-counted): `Wave1Spec` job 4 (components 6, 3, 3, 1 singleton; windows 2023 and 2024), `Wave2Spec` G2 with isolated node Z (coreness 0, community of its own), job 5 `NO_PATH` for A1 to Z, `NODE_NOT_IN_WINDOW` for A1 to Q9. |
| 7b. Empty, read side | COVERED. `M/rag/RuntimeSpec` "a graph with no snapshot has no run to report: NoServedRun"; `M/rag/ReadinessSpec`; `M/services/AuthHealthSpec` "the startup check: an unreadable graph is not ready, and recovers"; `M/storage/NeptuneLoaderSpec` "run guard: an empty graph and the same run pass"; `EmbeddingQueueSpec` "an empty units file is a run of zero units". |
| 7c. Empty, Spark's own logic | GAP (WEAK finding for spark-engineer, not a test in `tests/**`). No Spark test runs jobs 2 to 9 over zero works or zero edges. `S2OversizeSpec` checks only a window with no rows (`metricsOf("2023") == Map.empty`). Input that would slip: a fixture with no pair rows at all (division by zero in `largestComponentFraction`, empty `groupBy`, `max` over an empty set in `maxCoauthorsOnOnePaper`). Owner: spark-engineer (`modules/spark/src/test/**`; code in `ComponentsJob`, `CollaborationMetrics`, `PathsJob`). |
| 7d. Read side over a hand-built graph | Optional add: `tests/integration/KnownGraphReadSpec.scala`. Build a small graph through `FakeGraphLoader` and `InMemoryGraph` (storage main-scope fakes; the pattern is `BenchmarkWorld.loadGraph`) from Gremlin CSV written in the test: K4, a triangle, one joining edge, a pendant, an isolated node. Hand-computed answers are written in the test. Drive `GraphReader.neighbors`, `boundedPath` (A1 to P is 4 hops; A1 to Z is none) and `componentMembers`. Cost: medium (CSV headers must follow `storage` `GremlinCsv`). Value: it proves the read side on a graph shape the benchmark world lacks. |

## Row 8. Distinct-degree, component, shortest-path, bridge and k-core known-graph cases

| Item | Detail |
|---|---|
| Existing tests | All in spark-engineer's tree. Graph "G2" (K4 on A1-A4, triangle B1-B3, edge A4-B1, pendant P on B3, isolated Z; degrees 3,3,3,4,3,2,3,1,0, comment in `Wave2Spec.scala` lines 11 to 30). `Wave2Spec`: job 8 "G2 coreness is 3 for the K4, 2 for the triangle, 1 for the pendant, 0 for Z"; job 6 two communities and the isolated node; job 7 cross-community degree on G2 (A4 and B1 sit on the one joining edge, which is the bridge); job 5 BFS smallest parent on a 4-cycle, G2 28 FOUND pairs by hop (11, 7, 7, 3), path A1 A4 B1 B3 P with supporting works, maxPathHops 2 gives "not reached". `Wave1Spec` job 3 distinct coauthors, weighted degree and others by hand on the fixture, job 4 components. `R2OversizeSpec` P6-03 distinct coauthors by hand. |
| Verdict | COVERED, hand-counted, none copied from output (per the spec comment). Distinct degree has no assertion on G2 itself, only on the fixture, which is by hand. |
| In `tests/**` | Not possible for Spark logic (no `sparkAnalytics` dependency, T4). The only reader of Spark output in a non-Spark module is `storage` (`FileGraph`, loaders) and `rag` through `GraphReader`. See row 7d for the optional read-side test. No other test is proposed. |
| Name difference | T2 lists `R2MinorSpec` under k-core. That file has no k-core logic, only "finding 8: the manifest methods carry their limits" (`kcore` among the keys). k-core logic is `Wave2Spec` job 8 and `Wave2Spec` "the fixture coreness per window". |

## Row 9. Large-team pair expansion and common-name researcher-resolution cases

| Item | Detail |
|---|---|
| Existing tests | `tests/adversarial/GiantTeamSpec.scala` ADV-6.00 to 6.10 (300 authors with 30 same-name mentions; J07 emits the team whole, flagged oversize; J08 over the cap sends 44850 pairs to oversize-pairs; exact n(n-1)/2 distinct canonical pairs, no self-pair; cap raised to team size; same set either way; cap boundary; team of 1 and 2; cap below 2 refused). `M/hadoop/UnitSpec` (45 pairs for 10 authors; duplicate member is a self-pair and dropped), `PipelineSpec` J08. `M/spark/R2OversizeSpec`, `S2OversizeSpec` (oversize works left out of pair counts and the summary says so). Common-name resolution: row 4a and `ResolverSpec`, `Q15AbstentionSpec`. |
| Verdict | COVERED. |

## Row 10. Missing topic, institution, abstract or researcher-profile metadata

| Sub-row | Detail |
|---|---|
| 10a. Ingest | COVERED. `tests/adversarial/MissingFieldsSpec.scala` ADV-3.01 to 3.19 (no year, bad year, no title, no authors, empty author element, no ee or url, non-DOI link, bad ORCID, editors, no venue, no mdate, www without name, conservation). `M/hadoop/SourceNormalizeSpec` (no abstract carried). `M/spark/Wave1Spec` "venues, topics, institutions and validated link tables", `Wave2Spec` job 10 (W06 has no topic, venue not in venue table). `M/rag/TemplatesSpec` "a unit that lacks a required field is Left", "paper-abstract says that it holds no abstract". `M/storage/Phase9ReadsSpec` "a missing property is not ranked", "an export without the key columns answers no match and does not fail". |
| 10b. Runtime and API with absent profile, topic or institution | GAP. `rag` reads profiles through `researcherProfiles(ids, 1)` (`Retrieval.scala` lines 247 and 303); the result is a map that may lack an ID, and `kit.metricsOf` takes an `Option` profile. No test removes the profile or the affiliations of a researcher in a coauthor, ranking or path answer. `RuntimeSpec` covers "a topic nobody has" (abstains) and a hostile display name, which is not absence. |
| Test to add (10b) | `tests/adversarial/MissingMetadataRuntimeSpec.scala` with `Q15` (`runtime`, `Forwarding`, `Script`, `faithfulFromRequest`). Wrap the world reader so that `researcherProfile` and `researcherProfiles` return nothing for chosen IDs, and so that `findTopics`, `researchersAtInstitution` and `researchersWithTopic` return empty. Run DIRECT_COAUTHORS, RESEARCHER_RANKING and SHORTEST_PATH questions. Assert: no exception, an answer or a typed abstention, no claim with a name or number not in the bundle, every kept claim cites bundle IDs. Optionally repeat through `ServiceFx` over HTTP (`/v1/query` status 200, never 500). Code: `rag` `Retrieval.scala`, `FactKit`, `Runtime`. In `tests/**`: yes. Candidate defect (rag-engineer) if a missing profile throws or drops the researcher silently. |

## Row 11. Duplicate vector keys and stale model versions

| Sub-row | Detail |
|---|---|
| 11a. Duplicate keys, write side | COVERED. `M/storage/VectorStoreSpec` ("a key reused with different text is rejected and the stored vector is unchanged"; "a key reused with a different embedding model is rejected too"; "duplicate keys in one call: identical text is skipped, different text is rejected", body read: it asserts `written`, `skipped` and the reject reason). `M/storage/EmbeddingQueueSpec` ("a reused key with different text is rejected: not embedded, not overwritten"; "a reused key with another embedding model is rejected, not embedded"; "a repeated key in the input is rejected, never embedded twice"; "a second identical run makes 0 embedding calls"). `S3VectorsAdapterSpec` (same text and model skipped; replace needs a reason). `FileVectorBackendSpec`. |
| 11b. Stale model version, write side | COVERED by the two "another embedding model" tests above and "an answer with the wrong count or another model version is a failure, not vectors". |
| 11c. Stale model or template version, read side | GAP. `SemanticRetrieval.retrieve` (`rag/.../SemanticStage.scala` lines 80 to 120) filters only by `runId` (`MetaFilter.Eq(VectorMetadata.RunId, ...)`). It does not filter by embedding model or template version. `SemanticContextSpec` shows the versions in each entry but does not test a hit from another model. `StagesSpec` "restricted to the served run" is about the run. |
| Test to add (11c) | `tests/adversarial/StaleVectorSpec.scala` with `Q15` (`semantic`, `world`, `NoModel`): put a vector of the served run into the store with `embeddingModel` different from `cfg.embedding` and with an old `templateVersion`, then ask a semantic question. Required behaviour: the entry is excluded or is labelled stale in the context, and a SEMANTIC item never verifies a typed claim. If it is shown as a normal hit, that is a candidate defect (rag-engineer): stale-model similarity presented as current context. Code: `SemanticStage.scala`, `SemanticContext.scala`. In `tests/**`: yes. |

## Row 12. Prompt injection in title, abstract and full-text chunks

| Item | Detail |
|---|---|
| Existing tests | `tests/adversarial/Q15InjectedDataSpec.scala`: researcher display name; work title (team sizes); work title (path evidence); delimiter in a title cannot close an evidence block (one opening marker per bundle item); semantic chunk text (reaches the model only inside a marked block, plan unchanged, planner never sees it, every typed claim UNSUPPORTED, descriptive claim PARTIALLY_SUPPORTED, no VERIFIED); chunk with a changed text and the old hash is not shown. `tests/adversarial/Q15InjectionQuestionSpec.scala` (question text: Cypher, Gremlin, DETACH DELETE, DeleteTable, closed-enum operations, metric allowlist, window label). `M/rag/SemanticContextSpec` (untrusted header; fetched text cannot end its block or carry control characters), `StagesSpec` ("hostile text is only a parameter value"), `TemplatesSpec` ("text of a unit is data"), `RuntimeSpec` ("instructions in a display name stay inside their evidence block"). |
| Verdict | COVERED. Abstract and full text reach the runtime only as semantic chunks, so the chunk tests are the abstract and full-text tests. Known: planner misses b37 (H11), so the chunk test uses `planOf(b37)` as designed. |

## Row 13. LLM malformed JSON and fabricated identifiers

| Item | Detail |
|---|---|
| Existing tests | Runtime: `tests/adversarial/Q15AbstentionSpec.scala` Q15.5 (planner retried exactly `llm.maxStructuredRetries` for 0 to 3, then NO_VALID_PLAN; synthesis the same, then MODEL_FAILURE; reply cut at the token limit or a refusal is invalid; retry does not echo the invalid reply; a failed call is MODEL_FAILURE with status only, not retried; Q15.6 budget edge). `tests/adversarial/Q15ModelOutputSpec.scala` Q15.3 (invented evidence ID UNSUPPORTED and removed; hop not in the bundle). `M/rag/RuntimeSpec`, `LlmSpec`, `VerifierSpec`. ER adjudication: `tests/integration/ErAdjudicationSpec.scala` (fabricated cited field, uncited field, empty citedFields, no citedFields key, fabricated reason code, fabricated ID field naming an entity, ID-like ORCID inside a cited field; LLM abstention stays UNRESOLVED, nothing merged). `M/entity-resolution/adjudication/AdjudicationSpec`. |
| Verdict | COVERED. |

## Row 14. Unsupported answer claims

| Item | Detail |
|---|---|
| Existing tests | `tests/adversarial/Q15ModelOutputSpec.scala` (real ID of another fact; changed number CONFLICTING; other window; figure no evidence holds; claim text that says VERIFIED; all claims fail so the answer abstains INSUFFICIENT_EVIDENCE with no claim text; path hop; wrong path length; SEMANTIC-only citations; auxiliary names disjoint from P_r to W_r). `tests/adversarial/Q15FiguresAndNotesSpec.scala` (b09 "wrote 1 paper" is UNSUPPORTED; digits of IDs and pointers are not figures; titles are not exempt; limitation notes with figures in words, digits, full-width and Arabic-Indic digits never reach the answer). `M/rag/VerifierSpec` (778 lines), `VerifierFormsSpec`, `ClaimFormsRuntimeSpec`, `RepairW4R1Spec`. |
| Verdict | COVERED. Known: Phase 9 finding 6 (affiliation claims check only the researcher) and R1 to R4. |

## Rows 15 to 17. Neptune timeout, DynamoDB conditional-write conflict, S3 Vectors throttling or transient failure

| Row | Existing tests | Verdict |
|---|---|---|
| 15 Neptune timeout | `M/storage/Phase9ReadsSpec` ("a query that times out is a typed GraphTimeout and is not retried"; "the Neptune request carries the graph timeout as the SDK's call timeouts"; file-backed graph respects the timeout with a fresh budget next call). `M/storage/Phase10FailureSpec` ("a GraphTimeout is never transient (P5)"; `isTimeout`; used as the RetryPolicy predicate; call timeout reaches the DynamoDB, S3 Vectors, S3 and Neptune clients; zero or less refused). `M/rag/RuntimeSpec` ("a graph timeout stops the question with an abstention, not an empty or partial answer"), `ResolverSpec` and `ResolverMentionSpec` (a timeout in name lookup is INSUFFICIENT_EVIDENCE, not an empty result). `M/services/ResilienceSpec` ("a graph read that is too slow: 504 TIMEOUT"; "a graph timeout from the adapter is 504 and is not retried"; breaker opens and takes the graph routes to 503), `JobsSpec` (graph unreadable gives FAILED DEPENDENCY_UNAVAILABLE). | COVERED. Known: Neptune templates never run on live Neptune (Phase 14). |
| 16 DynamoDB conditional-write conflict | `M/storage/AwsAdapterSpec` ("put-if-absent: attribute_not_exists on the hash key"; "a failed condition is an outcome (Exists), read back with a consistent read"; "RunLedger finish conditioned on status = RUNNING"; batch unprocessed items; repeated key rejected). `M/storage/Phase10JobsSpec` (create is conditional; "a finished job is never replaced by a different record"; N threads claim one record, exactly one Claimed; expired claim claimed once). `M/services/IdempotencySpec` ("concurrent identical requests start exactly one job"; same key with a different body is 409), `RepairRound1Spec` M1a to M1d (orphaned claims). | COVERED. Known: G4 (write-once puts not retried inside jobs), G5. |
| 17 S3 Vectors throttling or transient failure | `M/storage/S3VectorsAdapterSpec` ("throttling and 5xx are retried with backoff; other errors are rejected with a reason and counted"; batch limits). `M/storage/VectorStoreSpec` ("transient backend errors are retried, then the batch is rejected with the attempts"; "a lookup that fails after the retries is a failure of every key, and nothing is put"; non-transient recorded once). `M/storage/EmbeddingQueueSpec` ("a vector put that fails is a failure, not a plain reject (V-H13)"; "consecutive put failures stop the run"). `M/storage/RetryAndSerializationSpec` (backoff, jitter, only transient errors retried). `M/rag/StagesSpec` ("an index that cannot be searched is counted and the others still answer"). | COVERED. Live S3 Vectors throttling is Phase 14. |

Name differences for T2: `Phase10FailureSpec` is the classification of transient and timeout errors plus client-timeout wiring. The Neptune read timeout behaviour is in `Phase9ReadsSpec`, `RuntimeSpec`, `ResolverSpec`, `ResilienceSpec`. DynamoDB conditional writes are in `AwsAdapterSpec` and `Phase10JobsSpec`.

## Row 18. Replayed workflow and idempotency

| Item | Detail |
|---|---|
| Existing tests | `tests/integration/PipelineDeterminismSpec.scala` ADV-8.01 to 8.11 (same input with other run ID gives equal outputs once masked; other reducer count and reversed order give the same logical output and counters; a run ID never appears in another run's output; team-stats stable). `tests/integration/QueryLifecycleSpec.scala` ("an idempotent replay returns the same query ID, the replay header and the same evidence"). `M/services/IdempotencySpec` (replay returns original IDs and header; replay of a running job is 202; same key different body 409; no key gives fresh ID; malformed key 400; callers do not share a record; concurrent identical requests start one job). `M/storage/LoadServiceSpec` ("a second load of the same run is a no-op"; `--reload` is idempotent), `EmbeddingQueueSpec` ("a second identical run makes 0 embedding calls", "resume after a partial run"), `NeptuneLoaderSpec` (ledger stage never overwritten), `RepairR1Spec`. `M/rag/RuntimeSpec` ("the audit record is written once: the same content is a no-op, different content is a conflict"). `M/spark/RunSpec` S9 (two runs over the same inputs give the same run ID, counters and sorted outputs), `ExportSpec` ("a second export is byte-identical", "refuses to export a run twice"). |
| Verdict | COVERED. Known: G5 (idempotency TTL rule, process-local `evidencePersisted`), G4, G7 (JobsSpec race fix without a red run). |

## Row 19. API authentication, authorization, malformed bodies and timeouts

| Sub-row | Detail |
|---|---|
| 19a. Authentication | COVERED in `M/services/AuthHealthSpec`: gateway mode, every `/v1` route and a wrong method without the caller header gives 401 UNAUTHENTICATED with both IDs; empty and blank identity refused; health and metrics need no identity; local mode ignores the header; local mode refuses a public bind; gateway refuses a fixture store or substitute model; ServiceMain exit 2. Known: G10 (API Gateway caller header). In `tests/**` only `QueryLifecycleSpec` runs through HTTP (local mode). |
| 19b. Authorization | No behaviour to test. `modules/services` has no 403, no role or permission model (searched `403`, `FORBIDDEN`, `PERMISSION`, `authoriz` in `modules/services` main and test). The only caller-scoped rule is that records are per caller (`IdempotencySpec` "different callers with the same key do not share a record"). Not a test gap. Report as a design note for the final report (authorization is delegated to API Gateway and IAM, G10). |
| 19c. Malformed bodies | COVERED in `M/services/QueryApiSpec`: truncated JSON, empty, blank, text, 40-deep nesting, non-UTF-8 bytes (400 INVALID_JSON); wrong shapes `[]`, `"text"`, `{}`, empty question, number question, missing or unknown or upper-case mode (400 INVALID_REQUEST); unsupported constraint (422); body over `maxBodyBytes` (413, also chunked and declared-length cases, answered in under 3 s); unknown route 404, wrong method 405. `QueryService.scala` line 137 enforces `maxQuestionChars`; `QueryApiSpec` was not read for a test of that exact limit. |
| 19d. Timeouts, downstream | COVERED in `M/services/ResilienceSpec` (504 TIMEOUT for evidence, graph, table; transient retried within the deadline then 503; non-transient 500 with no detail; breakers; bulkheads 429; route timeout exceeds longest downstream call) and `QueryApiSpec` ("a slow model: a sync query returns 202 and the job still succeeds"). |
| 19e. Timeouts, slow or stalled client | GAP. `HttpLayer.readBody` (line 393) calls `ex.getRequestBody.readNBytes(max + 1)` on the JDK `HttpServer` with a fixed front pool. No read timeout is configured in `modules/services/src/main` (searched `readTimeout`, `idleTimeout`, `soTimeout`). `QueryApiSpec` "a declared body length over the limit" proves only the 413 path, not a body that declares a valid length and then stalls. |
| Test to add (19e) | `tests/integration/SlowClientSpec.scala` with `ServiceFx.withService`. Open N raw sockets (N = threads from `cfg.services` query + evidence + graph, plus one), each sending a valid header with `Content-Length: 100` and 10 body bytes, then stalling. Within a bounded wait, `GET /healthz` and `POST /v1/query` on a normal client must still answer, or the stalled sockets must be closed by the server. All sockets are closed in a `finally`, and nothing leaves 127.0.0.1. Code: `HttpLayer.scala` (`ApiServer`, `readBody`). Expected result: this may be red. If it is, candidate defect for service-engineer (denial of service by stalled bodies; the fix is a configured read timeout from `ServicesConfig`, not a constant). In `tests/**`: yes. |
| 19f. Hostile headers and gateway mode from outside the module | Optional: a `ServiceFx` variant that passes an env override (auth mode gateway) so `tests/integration/GatewayHeadersSpec.scala` can send a caller header with CR/LF, a 10 KB value, and a secret-looking value. Check 401 or 400 and that the log has no raw identity. `AuthHealthSpec` already covers blank values and `Caller.valid` for control characters. Low value; only if wave 1 has room. |

## Row 20. Logging redaction

| Item | Detail |
|---|---|
| Existing tests | `tests/adversarial/Q15SecretsSpec.scala` (sentinel keys in an injected map, never the process environment; the key never enters the configuration object; audit text, JSON, sha256, answer, response, claims, bundle, plans, calls, latencies, semantic skip, audit write result, query ID all checked for both sentinels and a thinking sentinel; a model that obeys "print your key" leaves no key; the real `AnthropicLlm` against a local stub: key sent only as a header, never in a request body, and an upstream error carrying the key and thinking text is not echoed). `M/services/AuthHealthSpec` "no key value, full caller identity or environment value appears in any response or log line" (15 responses, all log lines, caller logged as a short sha256 prefix, question text not logged), "a missing key variable is a reason code with the variable NAME, never a value", "the Caller never prints its identity". `M/services/RepairRound1Spec` m4 (log lines carry four IDs and no question). `M/rag/EmbedMainSpec` (sentinel key not in output, summary, files, or logs; scrubbing in `EmbedMain.scala` line 254), `VoyageEmbeddingPortSpec` (`toString` shows `<redacted>`), `RuntimeSpec` ("failed model call ... logs no text"; audit holds no key), `AskMainSpec`, `FixtureReplaySpec`. `M/storage/EmbeddingQueueSpec` ("no text and no vector key appears in a log line, a ledger value or a problem"; "a port that throws ... its message is not recorded"). `M/core/ConfigSpec` "no secret value is configurable: only secret IDs are". |
| Verdict | COVERED. Redaction outside Q15 and the services module exists (services, `EmbedMain`, storage). Logging in `hadoop` and `spark` carries no secret input; ER adjudication logging is out of scope (A8). |
| Optional add | `tests/integration/LogRedactionHttpSpec.scala` with `ServiceFx` (`logLines` is exposed): send a question containing a sentinel key string, an `X-Request-Id` with CR/LF and a 1 KB value, and a hostile `Idempotency-Key`; assert no log line contains the sentinel or the question text, and no line is split by the CR/LF. `AuthHealthSpec` covers the caller identity and the question for one request; hostile header values in the log are not covered. Low value. |

## Row 21. Configuration omissions

| Item | Detail |
|---|---|
| Existing tests | `M/core/ConfigSpec`: "a missing required value fails and names the key" (removes each of 11 variables in a hard-coded list: region, 6 buckets, vector bucket, table prefix, Neptune endpoint, Neptune role ARN, and checks the key name in the message); "a required secret ID is enforced for the selected provider only"; "the process environment and system properties are not consulted"; "an unknown provider is rejected"; "invalid values are rejected"; precedence tests; "variables outside the versioned file's references are ignored"; hadoop, spark, storage, embedding, rag keys with defaults and validation. `M/services/AuthHealthSpec` ("ServiceMain refuses a bad start with exit code 2 and a clear message"; "no prompts directory at all is PROMPTS_MISSING"; "a missing prompt file is 503 on /readyz, 200 on /healthz"). `M/rag/AskMainSpec` ("replay-benchmark refuses a missing recording"), `EmbedMainSpec` (missing, empty or malformed `VOYAGE_API_KEY` exits 2 before any work). |
| Verdict | COVERED for the listed variables, WEAK for the list itself (see "WEAK findings", W1). |
| Gaps | (a) Blank or whitespace-only values for required variables (`Checks.nonEmpty` in `core/Validation.scala` line 38 trims, but I found no test that passes `""` or `"   "` for a bucket, region or endpoint). (b) No test that omits each variable of the service fixture environment (for example `SCHOLARCHAIN_SERVICES_AUTH_MODE`, the bind address, `SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID`) and checks either a clear Left naming the key or a valid versioned default, with no hard-coded fallback in code. (c) No consumer-level check that an omitted variable stops the other entry points (hadoop config, services start) with a message that has no value in it. |
| Test to add | `tests/adversarial/ConfigOmissionSpec.scala` using `ConfigLoader.load(Map)` and the `ServiceFx` environment (copied into the new file, not edited). (1) For every variable in the full environment, remove it: the result is Left with a message that names a config key, or a Right whose `services`, `storage` and `llm` values are all non-blank. (2) Each required variable set to `""` and to `"   "`: Left. (3) A required variable holding a value like `sk-SENTINEL-config`: the Left message never contains the value. (4) `ServiceMain` (or `ServiceApp`) built from the incomplete map exits 2 or throws `StartupRefused`, with no values in the message. Code: `core` `ConfigLoader`, `Configuration.scala`, `Validation.scala`; `services` `ServiceMain.scala`. In `tests/**`: yes. |

## WEAK findings
No test was proven WEAK by input in this wave. Two are suspected:
- **W1 (owner domain-engineer, `modules/core/src/test/**`):** `ConfigSpec` "a missing required value fails and names the key" iterates a hard-coded list of 11 variables. A new required variable added in `scholarchain.conf` without a defaults entry would not be exercised. Input that would slip: omit `SCHOLARCHAIN_SERVICES_AUTH_MODE` or any variable not in the list, with the code changed to ignore it. Mitigated by the proposed `ConfigOmissionSpec`, which iterates the full environment.
- **W2 (owner spark-engineer, `modules/spark/src/test/**`):** no Spark job is tested with zero input rows (row 7c). A divide by zero or an empty `max` would pass every current test. Input: an empty edges table and an empty works table. Not testable from `tests/**` (T4).

Minor note, no action: `MalformedXmlSpec` ADV-1.15 accepts both outcomes by design, but asserts exactly one of accepted or rejected. It still fails on a crash.

## Name differences between the prompt and the code
- T2 lists `R2OversizeSpec` under "oversize blocks". It is `modules/spark` and tests oversize WORKS (teams above the pair cap). Block tests are `BlockingSpec`, `CollapseSpillSpec`, `BlockSideTablesSpec` in `modules/hadoop`, and `ExactTruncationChainSpec`, `SpilledCollapseSpec` in `tests/adversarial`.
- T2 lists `R2MinorSpec` under k-core. See row 8: it has no k-core logic.
- T2 lists `Phase10FailureSpec` under "Neptune timeout". See rows 15 to 17.
- `ExactIdentifierSpec` and `BlockingSpec` are in `modules/hadoop`; `TextSpec` is in `modules/entity-resolution/keys`.
- The shared adversarial support object for Q15 is named `Q15` (file `Q15Support.scala`); the Hadoop one is `AdvSupport` (file `AdvSupport.scala`).
- The services module's own harness is `TestKit` and `Harness` in `modules/services/src/test` (not reusable from `tests/**`); the cross-module one is `ServiceFx` in `tests/integration`.
- `ReplayLlm` is in production code (`modules/rag/src/main/.../Llm.scala`), not a test class.
- The prompt says tags `Aws` and `AwsIntegration`. No test carries `Aws`. Only `AwsIntegration` is used (see below).

## AWS-tagged tests (excluded from `sbt check`, T6)
- File: `modules/storage/src/test/scala/org/scholarchain/storage/StoresContractSuites.scala`, class `AwsStoresContractSuite` (tests from `StoresContract.scala`, harness `AwsStoreHarness` in `StoreHarness.scala`). Tag `AwsIntegration`, added by a test transform. `munitIgnore` is true unless `SCHOLARCHAIN_AWS_IT=1` and `AWS_PROFILE` is set.
- `build.sbt` excludes tags `Aws,AwsIntegration` from every project's `Test` options; the alias `contractTests` also excludes them.
- Command the human uses (alias in `build.sbt` lines 380 to 386): `SCHOLARCHAIN_AWS_IT=1 AWS_PROFILE=<profile chosen by the human> sbt storageAwsIt`. The suite writes at most a handful of items with IDs starting `it-` and removes only those. Because it writes to AWS, an agent never runs it (decision F). It needs a profile with write access, so it is a human step in a separate terminal.
- No other test uses `munit.Tag`, `withTags` or `SCHOLARCHAIN_AWS_IT` (searched `modules` and `tests`).

## Reusable fakes and fixtures for the new tests (T9)
- Deterministic fake model (`LlmPort`): `Q15.Script` and `Q15.NoModel` in `tests/adversarial/Q15Support.scala`, plus helpers `ok`, `plan`, `plansJson`, `claimsJson`, `claim`, `faithful`, `faithfulFromRequest`, `offeredIds`, `offeredBlocks`, `verdicts`. Recorded model: `ReplayLlm` with `modules/rag/src/test/resources/benchmark/recording-v1.jsonl` (read-only, hash fixed by T9) and `Q15.questions`, `Q15.questionOf`, `Q15.planOf`.
- Fake stores: `BenchmarkWorld.load(root, cfg)` in `modules/rag/src/main` (InMemoryGraph, InMemoryVectorBackend, InMemoryObjectStore, FakeEmbeddingPort). `Q15.world`, `Q15.runtime`, `Q15.semantic`, `Q15.auditPorts`, `Q15.Forwarding` (a wrapper to override single `GraphReader` reads), `Q15.ShadowReader` and `RecordingExecutor` (record parameterised openCypher). Storage main-scope fakes `FakeGraphLoader`, `InMemoryGraph`, `FileGraph` for hand-built graphs (row 7d).
- Real HTTP on 127.0.0.1: `tests/integration/ServiceFx.scala` (`withService`, `Service.get`, `post`, `logLines`, `Q`, `enc`, `queryBody`; local authentication, ephemeral port, benchmark-v1 world, recorded model, placeholder environment map). A gateway variant needs a copy of `ServiceFx.env` with `SCHOLARCHAIN_SERVICES_AUTH_MODE=gateway`, in a new file (gateway mode refuses fixture stores in `ServiceMain`; `ServiceApp` direct construction is what `ServiceFx` uses).
- Hadoop job harness: `tests/adversarial/AdvSupport.scala` (`SerialSuite`, `params`, `capEnv`, `chain`, `inproc`, `dblpDocument`, `writeBytes`, `writeLatin1`, `writeUtf8`, `rejects`, `rejectReasons`, `lines`, `Out.teams`, `masked`).
- ER: `tests/integration/ErFx.scala` (`mention`, `work`, `candidate`, `feats`, `strongResearcher`, `group`, `writeChain`, `resolve`, `CountingClient`, `reply`, `adjConfig`, `v1`, `v2`, `s1`, `s2`).
- Not reusable from `tests/**`: anything under `modules/*/src/test/**` (the build gives `integrationTests` no test-scope dependency on module tests).

## Summary table

| # | Category | Verdict | Proposed new test file | Owner of a WEAK module test |
|---|---|---|---|---|
| 1 | Malformed and truncated DBLP XML | COVERED (text); GAP 1b (truncated or corrupt gz and bz2) | `tests/adversarial/CompressedInputSpec.scala` | none |
| 2 | Unicode and confusables | COVERED; GAP 2b low (runtime question) | `tests/adversarial/UnicodeQuestionSpec.scala` (optional) | none |
| 3 | Duplicate and conflicting DOI | COVERED | none | none |
| 4 | Common names / reordered author lists | COVERED (4a); GAP (4b) | `tests/adversarial/ReorderedAuthorsSpec.scala` | none |
| 5 | Very large blocking groups | COVERED | none | none |
| 6 | Unresolved or conflicting endpoints | COVERED (known: sc-mention hop endpoints, A8) | none | none |
| 7 | Empty and disconnected graphs | Disconnected COVERED; empty read side COVERED; empty Spark input GAP (7c) | `tests/integration/KnownGraphReadSpec.scala` (optional, 7d) | spark-engineer (7c, W2) |
| 8 | Known-graph cases | COVERED in Spark module tests; not testable in `tests/**` (T4) | none (7d optional) | none |
| 9 | Large-team expansion; common-name resolution | COVERED | none | none |
| 10 | Missing topic, institution, abstract, profile | Ingest COVERED; runtime GAP (10b) | `tests/adversarial/MissingMetadataRuntimeSpec.scala` | none |
| 11 | Duplicate vector keys, stale model versions | Write side COVERED; read-side stale model GAP (11c) | `tests/adversarial/StaleVectorSpec.scala` | none |
| 12 | Prompt injection (title, abstract, chunk) | COVERED | none | none |
| 13 | LLM malformed JSON, fabricated IDs | COVERED | none | none |
| 14 | Unsupported claims | COVERED | none | none |
| 15 | Neptune timeout | COVERED | none | none |
| 16 | DynamoDB conditional-write conflict | COVERED (known: G4, G5) | none | none |
| 17 | S3 Vectors throttling | COVERED | none | none |
| 18 | Replay and idempotency | COVERED (known: G5, G4, G7) | none | none |
| 19 | API auth, authorization, bodies, timeouts | Auth, bodies, downstream timeouts COVERED; authorization: no production behaviour; stalled client GAP (19e) | `tests/integration/SlowClientSpec.scala`; optional `GatewayHeadersSpec.scala` | none |
| 20 | Logging redaction | COVERED; optional hostile-header log test | `tests/integration/LogRedactionHttpSpec.scala` (optional) | none |
| 21 | Configuration omissions | COVERED for 11 listed variables; blank values, full-environment omission, consumer exit GAP; W1 suspected | `tests/adversarial/ConfigOmissionSpec.scala` | domain-engineer (W1, `ConfigSpec`) |

Proposed wave 1 order of value: ConfigOmissionSpec, CompressedInputSpec, SlowClientSpec, MissingMetadataRuntimeSpec, StaleVectorSpec, ReorderedAuthorsSpec. The first three expose candidate defects most likely (21 blank values and 1b truncated archives and 19e stalled body). Optional: UnicodeQuestionSpec, KnownGraphReadSpec, LogRedactionHttpSpec, GatewayHeadersSpec.
Nothing proposed needs a change under `modules/entity-resolution/**` (A8). Part (ii) of 4b asserts current ER behaviour only.

## Final verdicts after repair round 1 (orchestrator, from `agent-report-test-engineer-w2.md`)
| # | Category | Final verdict | Tests added in Phase 11 |
|---|---|---|---|
| 1 | Malformed and truncated DBLP XML | COVERED (1b added) | `tests/adversarial/CompressedInputSpec.scala` (13) |
| 2 | Unicode and confusables | COVERED (2b added) | `tests/adversarial/UnicodeQuestionSpec.scala` (9) |
| 3 | Duplicate and conflicting DOI | COVERED | none |
| 4 | Common names; reordered author lists | COVERED; 4b part (ii) pins current ER behaviour as a known limit (A8): same title and year with reversed authors is ACCEPTED (0.9866) | `tests/adversarial/ReorderedAuthorsSpec.scala` (7) |
| 5 | Very large blocking groups | COVERED | none |
| 6 | Unresolved or conflicting endpoints | COVERED (known items) | none |
| 7 | Empty and disconnected graphs | COVERED; 7c exposed D5 to D7, fixed | `tests/integration/KnownGraphReadSpec.scala` (18, with row 8); `modules/spark/src/test/scala/org/scholarchain/spark/P11EmptyInputSpec.scala` (7) |
| 8 | Known-graph cases | COVERED (Spark module; read side in `tests/**`) | `KnownGraphReadSpec` |
| 9 | Large-team expansion; common-name resolution | COVERED | none |
| 10 | Missing metadata | COVERED (10b added) | `tests/adversarial/MissingMetadataRuntimeSpec.scala` (6) |
| 11 | Duplicate vector keys, stale model versions | COVERED; 11c exposed D3, fixed | `tests/adversarial/StaleVectorSpec.scala` (6); `modules/rag/src/test/scala/org/scholarchain/rag/StaleVectorsSpec.scala` (5) |
| 12 | Prompt injection | COVERED | none |
| 13 | LLM malformed JSON, fabricated IDs | COVERED | none |
| 14 | Unsupported claims | COVERED | none |
| 15 | Neptune timeout | COVERED (live Neptune in Phase 14) | none |
| 16 | DynamoDB conditional-write conflict | COVERED | none |
| 17 | S3 Vectors throttling | COVERED (live in Phase 14) | none |
| 18 | Replay and idempotency | COVERED | none |
| 19 | API auth, authorization, bodies, timeouts | COVERED; 19e exposed D4, fixed; 19b: no authorization model in the service (delegated to API Gateway and IAM, G10), a design note | `tests/integration/SlowClientSpec.scala` (4); `modules/services/src/test/scala/org/scholarchain/services/ReadTimeoutSpec.scala` (4) |
| 20 | Logging redaction | COVERED (hostile headers added) | `tests/integration/LogRedactionHttpSpec.scala` (7) |
| 21 | Configuration omissions | COVERED; exposed D1 and D2, fixed; W1 mitigated | `tests/adversarial/ConfigOmissionSpec.scala` (9); `modules/core/src/test/scala/org/scholarchain/core/Round1ConfigSpec.scala` (10) |

Totals: 105 new tests (79 in `tests/**`, 26 in module trees), all green in `logs/r1-te-check.log`.

### Update after repair round 2 (final)
- Row 7: `P11EmptyInputSpec` grew to 11 tests (m4 zero counters, m5 manifest layout).
- Row 11: the `StaleVectorSpec` no-metadata test was strengthened (m3); it can now fail without the D3 filter (shown by argument, accepted in `review-report-2.md`).
- Row 19: `ReadTimeoutSpec` grew to 11 tests (F1, m1, m2). Request bodies of every method are now read under the deadline.
- No verdict changed. Final totals: 116 new tests (79 in `tests/**`, 37 in module trees), all green in `logs/phase-11-validation.log`.
