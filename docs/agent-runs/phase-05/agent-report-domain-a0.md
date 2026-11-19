STATUS: COMPLETE
OWNER: domain-engineer
WORK ORDER: Phase 05, Part A, wave A0 (E5 namespaces, E8 EntityAssignment, E2/E9 core keys, E15 NIT 5, E16 list)

FILES CREATED:
- /home/majorandres/scholarchain/modules/core/src/test/scala/org/scholarchain/core/Phase5Spec.scala
- /home/majorandres/scholarchain/modules/core/src/test/resources/wire/EntityAssignment.json
- /home/majorandres/scholarchain/modules/core/src/test/resources/wire/EntityAssignmentNeverCompared.json

FILES MODIFIED (all under modules/core, all via Write/Edit; sbt core/scalafmt and core/Test/scalafmt also reformatted core files):
- main/scala/org/scholarchain/core/StableIds.scala (normalizers, identifierKey, IdentifierNamespaces, Phase5Namespaces, isCanonicalPhase5Key)
- main/scala/org/scholarchain/core/Enums.scala (MatchPath)
- main/scala/org/scholarchain/core/HandoffRecords.scala (EntityAssignment; ExactIdentifierRules.key canonical check for the new namespaces)
- main/scala/org/scholarchain/core/Configuration.scala (3 new fields + LlmConfig.AllowedEfforts + validation; NIT 5 scaladoc fix)
- main/resources/scholarchain-defaults.conf, main/resources/scholarchain.conf
- test/.../Samples.scala, WireContractSpec.scala, ConfigSpec.scala, ValidationSpec.scala (one line, see Risks)

COMMANDS RUN:
- sbt core/scalafmt core/Test/scalafmt "core/testOnly Phase5Spec ConfigSpec WireContractSpec": the only failures were the 2 new wire examples before I wrote them.
- sbt check (run 1) cut off by my own `timeout 595`; run 2 exposed one failing test (ValidationSpec, fixed); `sbt check` final run: [success] Total time 409 s, "Test marker updated after 9 passing test tasks".
- Two Bash calls were refused by the guard: a no-op `cat >> HandoffRecords.scala <<EOF` (W4, relative write target; nothing was written, a mistaken shell write attempt, reported as a deviation) and an `ls` naming .claude/.last-test-run (M1; I only wanted its mtime, no content touched). No file was changed through the shell.

TEST RESULTS (final `sbt check`, observed in /tmp/claude-1001/.../scratchpad/check3.log):
- Passed totals per test task: 172 (core, Scala 3), 172 (core again, via the 2.12 cross run), 54, 130, 187, others as printed; Failed 0, Errors 0 everywhere. Tail: "Passed: Total 172 / 187 / 130, Failed 0", "Test marker updated after 9 passing test tasks". Integration tests (tests/**) ran and passed in the same run.
- Core went from 130 to 172 tests (Phase5Spec adds the rest; ConfigSpec +2, WireContractSpec +3).

VALIDATION RESULTS: scalafmt applied to core only; core compiles and tests on both Scala 3 and 2.12 (cross-build subset only: sealed traits, case classes, companions, no enums/givens/braceless). Hadoop already compiled against the new HadoopConfig (Params.scala reads hadoop.skipSameSourcePairs), so no breakage.

ASSUMPTIONS:
- dblpname normalization: trim ASCII whitespace only, reject null/blank and any control character (U+0000-U+001F, U+007F). No case/accent folding, no NFC, no whitespace collapsing (an NFC and an NFD spelling are different keys; both sides come from dblp so this is acceptable).
- arXiv new-style digit counts are enforced by date (4 digits for 0704-1412, 5 digits from 1501), month 01-12. Old-style archive lower-cased, subject class upper-cased.
- Effort values allowed: low, medium, high (my reading of Anthropic output_config.effort; "max"/other values rejected). Easy to extend in LlmConfig.AllowedEfforts.
- repo URLs with port, user info, query, fragment, ssh/git@ forms or deeper paths are rejected rather than stripped.
- Path 2 (deterministic_bibliographic) is mentions only, per E6 wording; the validator enforces it.

RISKS:
- Existing test ValidationSpec used "arxiv" as the example of an unknown namespace; since arxiv is now valid I changed that one line to "isbn". Not a contract change.
- `llm.adjudicationModel` (new, default claude-haiku-5-5) duplicates the existing required key `llm.adjudicationModelId` (no default, from env). I added the new key as ordered and left the old one untouched. ER code should read only `adjudicationModel`; someone should decide later whether to retire `adjudicationModelId`.
- Ids.IdentifierNamespaces now has 8 entries. hadoop `IdentifierKeys.Namespaces` aliases it and `conflictNamespaces` iterates it; the new namespaces cannot produce conflicts there today (no entityExternalIds use them), but hadoop-engineer should know.
- HadoopConfig, LlmConfig and EntityResolutionConfig are positional case classes; any other constructor call must add the new arguments (hadoop already did; no other callers exist).

MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none (the two guard refusals above were my own mistakes, not blockers)
NEXT GATE: code-reviewer / orchestrator; A2 (entity-resolution-engineer, hadoop-engineer) can build on the rules below.

## Contract changes (E16 list)
All are additions; no existing wire record or wire enum changed, and no schema version bumped (SchemaVersions.Records stays 1).
- New wire record EntityAssignment (schemaVersion 1). Consumers: entityResolution (producer), sparkAnalytics (reader in Phase 6), tests.
- New wire enum MatchPath (7 values). Same consumers.
- New namespaces dblpname, arxiv, s2, repo in Ids.IdentifierNamespaces. This list is the validator for IdentifierIndexEntry.namespace / ExactIdentifierGroup.namespace and conflictNamespaces, so those records now accept the new namespaces (a widening; existing values still validate identically). New rule: for the four new namespaces the identifierKey must be canonical (existing four namespaces unchanged). Consumers: hadoop (J03/J04), entityResolution, integrationTests.
- New config keys (HadoopConfig, LlmConfig, EntityResolutionConfig gain fields; configVersion stays 1).
- New API: StableIds.normalizeDblpName, normalizeArxiv, normalizeS2, normalizeRepo, identifierKey; Ids.Phase5Namespaces, Ids.isCanonicalPhase5Key; LlmConfig.AllowedEfforts; MatchPath.neverCompared.
- Unchanged: normalizeDoi/Orcid/OpenAlex, all ID formulas, MatchDecision/MatchCandidate (still accept two IDs of one kind, P4-25), MatchOutcome.

## Namespace normalization rules (E5; entry point `StableIds.identifierKey(namespace, raw)` returns `<ns>:<value>`, throws IllegalArgumentException on rejection; all normalizers are idempotent)
- dblp, doi, openalex, orcid: unchanged (external()).
- dblpname: `dblpname:Wei Wang 0003`. Trim ASCII whitespace; reject null, blank, control characters. Nothing else.
- arxiv: trim; strip `http(s)://[www.|export.]arxiv.org/(abs|pdf)/` (case-insens) and then a trailing `.pdf`, or else `arXiv:` prefix (case-insens); strip trailing `vN`; then `YYMM.NNNN` (0704-1412) or `YYMM.NNNNN` (1501+), month 01-12; or `archive/YYMMNNN` with optional `.XX` class (archive lower-case, class upper-case: `math.gt/0309136` -> `math.GT/0309136`). Key examples: `arxiv:2301.12345`, `arxiv:hep-th/9901001`, `arxiv:math.GT/0309136`. Rejects other hosts, /html/, DOI form 10.48550/arXiv.x, wrong digit counts, month 00/13, 0703 and earlier new-style.
- s2: trim; optional leading `s2:` stripped; 40 hex chars lower-cased -> `s2:<40hex>`; CorpusId (prefix any case, 1-12 digits) -> canonical `corpusid:<digits>` so key is `s2:corpusid:215416146`; leading zeros kept. Everything else rejected.
- repo: trim; strip `http(s)://` (case-insens); lower-case; strip `www.`; strip trailing `/`, then `.git`, then `/`; host must be github.com, gitlab.com or bitbucket.org; path segments `[a-z0-9._-]+`, not `.`/`..`, none empty; exactly 2 segments for github/bitbucket, 2 or more for gitlab. Port, user info, query, fragment, ssh/git@ forms and deeper GitHub paths rejected. Key: `repo:github.com/apache/spark`.
- Not work/researcher IDs: the four new namespaces are index keys only; Ids.isWorkId/isResearcherId unchanged.

## EntityAssignment (E8), schemaVersion 1
Fields: schemaVersion, entityId (mention or work ID; researcher IDs have none), canonicalId (researcher ID for a mention, work ID for a work: E7 order dblp homepage / ORCID / OpenAlex author / `StableIds.researcherIdFromIdentity`; works DOI / DBLP key / OpenAlex / `StableIds.workIdFallback`), matchPath (MatchPath), clusterSize (>=1, entity included), decisionIds (sc-decision IDs, sorted, distinct; may be empty on exact_id), reasons (list of non-blank strings), policyVersion (must equal provenance.policyVersion), provenance.
MatchPath wire strings (lower-case snake): exact_id, deterministic_bibliographic, probabilistic, llm_adjudicated (E6 paths 1-4), singleton, oversize_block_not_compared, missing_blocking_key (the last two are exactly the P4-9 reasons, so `never-compared/` is expressed by the path itself; MatchPath.neverCompared is true for them). Rules: singleton and the two never-compared paths require clusterSize 1 and no decisionIds; deterministic_bibliographic is mentions only. Every mention and work gets a record, so a conflict-separated or unresolved entity is `singleton` with a reason.
Wire example (modules/core/src/test/resources/wire/EntityAssignment.json):
{"schemaVersion":1,"entityId":"sc-mention:v1:7dfb653b...d113","canonicalId":"dblp:homepages/s/JSmith","matchPath":"probabilistic","clusterSize":2,"decisionIds":["sc-decision:v1:6358b867...d54e"],"reasons":["accepted at score 0.95"],"policyVersion":"er-policy-v1","provenance":{"sourceDataset":"dblp","snapshot":"dblp.xml.2026-11-01","sourceRecordId":"conf/x/Y20","runId":"sc-run:v1:d5b310d5...f628","policyVersion":"er-policy-v1","schemaVersion":1}}
(full file has complete hashes; EntityAssignmentNeverCompared.json shows entityId = canonicalId = dblp:conf/x/Y20, matchPath oversize_block_not_compared, clusterSize 1, empty decisionIds/reasons.) Contract tests: WireContractSpec (two examples + frozen MatchPath wire list) and Phase5Spec (kind, canonical kind, path rules, decisionIds, schema version, policy mismatch, unknown path).

## Stable ID formulas
Unchanged. No new hashed ID prefix. New identifier-index key formats are listed above.

## Configuration keys (names only; default values in scholarchain-defaults.conf, env override in scholarchain.conf)
- scholarchain.hadoop.skipSameSourcePairs (Boolean, default true; env SCHOLARCHAIN_HADOOP_SKIP_SAME_SOURCE_PAIRS) - J06 same-source skip, E2; HadoopConfig field `skipSameSourcePairs` is last.
- scholarchain.llm.adjudicationModel (default claude-haiku-5-5; env SCHOLARCHAIN_LLM_ADJUDICATION_MODEL; non-blank)
- scholarchain.llm.adjudicationEffort (default low; env SCHOLARCHAIN_LLM_ADJUDICATION_EFFORT; validated against LlmConfig.AllowedEfforts = low, medium, high)
- scholarchain.entityResolution.promptVersion (default prompt-v1; env SCHOLARCHAIN_ER_PROMPT_VERSION; non-blank)
- scholarchain.entityResolution.maxAdjudicationsPerRun: unchanged (default 1000); the E9 value of 300 is passed at run time via SCHOLARCHAIN_ER_MAX_ADJUDICATIONS.
- Precedence unchanged: built-in defaults < versioned file < environment.

E15 NIT 5: the "no default argument values" paragraph in the HadoopConfig scaladoc is moved after the field list (maxSideTableEntries, skipSameWorkPairs, skipSameSourcePairs now sit in the list).
