# Phase 4 code review (code-reviewer, read-only)

Verdict: **REQUEST_CHANGES**. Four MAJOR findings remain. Three are in hadoop-engineer's J02, J04 and J05 code, and one is in dataset-engineer's subset script. There are no CRITICAL (blocker) findings. Below: the ranked findings, the gate checklist, which claims I checked, then the report contract.

## Ranked findings

| # | Severity | File:line | Failing input or scenario | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MAJOR | `modules/hadoop/src/main/scala/org/scholarchain/hadoop/ExactIdentifierJobs.scala:315-357` (lines 326-340 drop members over the cap; 347-348 check conflicts only on kept members). `core/.../Enums.scala:60-62` (wire order MENTION < RESEARCHER < WORK). `BlockingJobs.scala:107-116` (no `truncated` check). | `maxBlockSize=2`. ORCID X is held by DBLP mentions m1 and m2 (`externalIds=[orcid:X]`) and by researchers `dblp:homepages/a` and `dblp:homepages/b`, both with orcid X. The members sort as m1, m2, a, b, so J04 keeps {m1, m2} and moves a and b to `oversize-groups/`. `conflictNamespaces` is computed from mentions only, which carry no `dblp:` IDs, so it is empty. The group goes to `exact-matches/` with `truncated=true`. Run on all four members, it is a dblp-namespace conflict. J05 then excludes m2 from blocking. At the real cap of 1000, any ORCID with at least 1000 mentions always pushes its researchers out of the group. | A real authoritative-ID conflict is published as an exact match. That breaks the CLAUDE.md rule that entity resolution never merges silently on conflicting authoritative IDs. Core's own scaladoc (`HandoffRecords.scala:179-180`: "only a group that is neither a conflict nor truncated is a complete exact match") is contradicted by J05, which treats truncated groups as complete. Entity-resolution-engineer says Phase 5 will use exact groups as must-link edges (`agent-report-entity-resolution-wave3-question.md:32`), so this becomes an over-merge. | hadoop-engineer | Traced by reading the code. Fix direction: compute conflict over all members (keep per-namespace ID sets, which are bounded), or have J05 never exclude members of truncated groups, or both. |
| 2 | MAJOR | `BlockingJobs.scala:33-36` (says the key holds "J04 `exact-matches/` directories"), `:105`, `:594`. `modules/hadoop/README.md:26, 154, 164, 252`. `ExportSpec.scala:82`. | The wave-3 conflict fix (`excluded -- inConflict`) only works if the caller also passes `exact-conflicts/`. README line 154 says "Conflict groups are not used: their members are all blocked", and the documented interface passes only `exact-matches`. Example: OpenAlex mentions m1 < m2 share `openalex:A1` (a match group, so m2 is excluded), and m2 and m3 share ORCID X with disjoint OpenAlex author IDs (a conflict group). Run as the README says, `inConflict` is empty and m2 is never blocked. | The risk-B defect comes back for any operator or future EMR script that follows the README. Only the gitignored `run-chain.sh` passes both directories. No pipeline-level test feeds J04's real `exact-conflicts/` into J05; `BlockSideTablesSpec` tests `load()` only. | hadoop-engineer | Verified against the code, the README, ExportSpec and `run-chain.sh:24`. Fix direction: J05 takes the J04 output root and reads both subdirectories itself, plus a chained test with a conflict. |
| 3 | MAJOR | `Params.scala:24` (`sourceSnapshots.getOrElse(source.wire, snapshot)`), `Cli.scala:24-26`, `SourceNormalizeJob.scala:26`, `Plumbing.scala:210`. Evidence: `logs/wave3/run-chain.sh:13,19`. | J02 runs without `--snapshot-openalex`, `--snapshot-crossref` or `--snapshot-orcid` (exactly the wave-3 runs A to D). Every OpenAlex, Crossref and ORCID record, and their rejects, gets `provenance.snapshot = "2026-11-01"`. That is the run's DBLP label, and it is not even the manifest's `dblp.xml.2026-11-01`. The manifest labels these samples `openalex-api.2026-11-11`, `crossref-api.2026-11-11` and `orcid-public-api-v3.0.2026-11-11` (`dataset-manifest.yaml:36,47`). J01 likewise gives one label to both the real and the synthetic sample. | Wrong provenance is written silently. That breaks the CLAUDE.md provenance and reproducibility invariants, and it is present in the gate evidence for "outputs carry provenance". | hadoop-engineer | Verified in code and the driver script. Fix direction: fail closed when a J02 source is given without its snapshot, and validate labels against the manifest. |
| 4 | MAJOR | `datasets/scripts/make_dblp_subsets.py:149`, `dblp_stream.py:130-137`, `datasets/subsets/rule.yaml:10` | `venue_of_key("homepages/...")` returns None, so `www` homepage records are never selected, whatever `record_types` says. | Every real tier has zero DBLP person records. H10's exact links (homepage key to ORCID) and J04's only DBLP-person conflict detector (two homepages sharing one ORCID) disappear at scale. H10 can then be met only on the 23-record real sample. The selection logic should be settled before the human approves venues and the tiers are cut. | dataset-engineer (the policy choice belongs to the human) | Verified in code. |
| 5 | MINOR | `core/.../Records.scala:211` (new required `positionA`/`positionB`), `core/src/test/resources/wire/CoauthorPairCandidate.json` (frozen example edited), `Records.scala:271,307` (MatchCandidate and MatchDecision now reject mixed kinds) | A Phase 3 JSON without positions no longer parses. A mention-vs-researcher candidate that used to be accepted is now rejected. `schemaVersion` stays 1. | The P3-1 precedent ("change inside v1, no producer yet") applies, but it was a human decision. domain-engineer asked for confirmation (`agent-report-domain-wave0-repair-01.md:29,32`) and no record exists. Stable-ID formulas are unchanged; I checked that the Hashing and StableIds diffs only add lines. | human, then domain-engineer | Verified in the diffs. Needs a ratification note at the gate. |
| 6 | MINOR | `DblpXmlInputFormat.scala:23,94`, `DblpRecordScanner.scala:34`, `BlockingJobs.scala:40`, `CandidateJoinJob.scala:56`, `entity-resolution/keys/.../BlockingKeys.scala:93` (`KeyParams.V1 = (5, 8, 4, 48)`) | Record, markup, look-behind and side-table limits, the same-work skip and the blocking-key parameters are code defaults or Hadoop-conf defaults, not core HOCON. The drivers use `new Configuration()` without ToolRunner, so there is no `-D` override. | These partly breach "no hardcoded thresholds or algorithm parameters". `KeyParams` is versioned through the `rk1`/`wk1` key prefix, which softens that part. | hadoop-engineer, entity-resolution-engineer | Verified. |
| 7 | MINOR | `Plumbing.scala:359-371`; README "Known limits" | Each task adds `NAME@<task>` counters: J05 adds 4 per reducer, J04 and J07 1 per reducer, J08 2 per map. With about 25 J05 reducers, `mapreduce.job.counters.max` (120) is exceeded and the job fails. The limit cannot be set from the CLI. | This scalability limit was created by the design itself. It is documented and deferred to H8. | hadoop-engineer | Verified. |
| 8 | MINOR | `modules/hadoop/README.md:245-246` | `sbt "hadoop/runMain …"` fails with NoClassDefFoundError because Hadoop is `Provided` (the wave-3 report says so). | The documented run command does not work. | hadoop-engineer (docs); build-engineer if runMain should work | Taken from the agent's report; I did not observe it. |
| 9 | MINOR | `Bundles.scala:154-165` | A J01 or J02 record whose same key has two contents: the losing version's reject has `excerpt = winner.sourceRecordId`, not its content. J07, J08 and J09 conflict rejects keep the other version. | The losing content survives only in the raw input. "Conflicting records go to versioned outputs" holds only by reference. | hadoop-engineer | Verified. |
| 10 | NIT | `make_dblp_subsets.py:151-153` | Selected-venue records with no `<year>` are skipped and not counted. | Small undercount. | dataset-engineer | Verified. |
| 11 | NIT | `BlockingJobs.scala:360`, `HadoopRecords.scala:167` | `pending/` `BlockEntry` lines have no schemaVersion or provenance (`compare-AC` shows maskedRunId 0 for pending). | Intermediate data without provenance. | hadoop-engineer | Verified. |
| 12 | NIT | `tests/integration/PipelineDeterminismSpec.scala:90-100` | The reason for the `HashCarrying` exclusions ("run ID in the hash", "task ID") is stale since the wave-2 fixes. ADV-8.04 still excludes the `j01 rejects/*` directories. | Slightly weaker determinism coverage across reducer counts. | test-engineer | Verified. |
| 13 | NIT | `RunCompare.scala:13-16` vs `:56-61` | The scaladoc says "ONLY masking is run ID and segment", but the code also masks the base directory. | Documentation drift. The mask is disclosed in the report. | hadoop-engineer | Verified. |
| 14 | NIT | `DblpExtractJob.scala:3-4` | Unused imports (`java.io.File`, `java.nio.file.Files`). | None. | hadoop-engineer | Verified. |

**Nothing silently dropped (dimension 1).**

Rejects go to `rejects/<reason>/` with a counter:
- J01: malformed, unterminated, markup, oversize record, missing key, schema failure, duplicate, conflict.
- J02: the same set.
- J03: invalid identifier, duplicate, conflict.
- J07: orphan mention, duplicate and conflicting work and mention.
- J08: duplicate and conflicting pair.
- J06: duplicate candidate, oversize block.
- J09: duplicate and conflicting export record, unknown dataset.

Oversize data goes to a versioned output with a counter:
- J08: `oversize-pairs/`.
- J04: `oversize-groups/`.
- J05: `oversize-blocks/` plus summaries.

These are counted only, with no output record:
- J05 `DUPLICATE_MEMBERS` and `EXACT_MATCHED_EXCLUDED`.
- J06 `SAME_WORK_PAIRS_SKIPPED`.
- J04 `UNMATCHED_KEYS`.
- J01 `EDITOR_ELEMENTS_NOT_EMITTED` (the editors stay in the details).
- J02 `BLANK_LINES`.
- J01 and J02 entity copies (venues, institutions, topics) that are de-duplicated.

The J01 parser checks I asked about found no defect:
- Record framing, CDATA, comments, the markup bound and the look-behind window (`DblpRecordScanner`).
- The bzip2 ownership rule (`DblpXmlInputFormat.scala:112-136`).
- Entity substitution, including skipping CDATA sections.
- ISO-8859-1 decoding.

The remaining checks also found no defect:
- J08: n(n-1)/2 pairs, canonical order, positions kept with their mentions, self-pair rule.
- J05: bounded buffer with at most cap+1 entries, and a secondary sort for de-duplication.
- J06: de-duplication with the smallest key kept.
- J09: datasets kept apart by name, year partitions.

**Determinism and masks (dimension 2).** RunCompare masks the run ID, the run segment and the local base directory, nothing more. A hash or ID that embedded the run ID would still differ, so the masks hide nothing they should not. The base-directory mask applies only to the absolute input paths in J09's `_export-manifest.json`. The negative control (A against C) does fail.

**Module boundaries and build (dimension 4).** All met:
- `hadoop` depends only on `core` and `entityResolutionKeys` (`build.sbt:88`).
- The keys module imports only core, `java.text.Normalizer` and `java.util.Locale`, and adds no libraries.
- Core compiles under Scala 2.12 (`check.txt`: 142 tests on each build).
- The H9 change is limited to the fork, `-Xmx2g` and the working directory (`diff-build-wave2-h9.patch`). No version or other build change.

**Ownership (dimension 5).** Every shell write the agents reported stayed inside the writer's own area: `modules/hadoop/target/**`, `tests/target/check.out`, `datasets/raw/**`, scratchpads. No writes outside owned paths. All were disclosed.

**Security (dimension 10).** No secrets and no network, AWS or S3 code in the hadoop or keys modules (H11). The only key-like name is the Phase 3 `fetch_samples.py` env-var name, which holds no value. My Glob for `**/.env*` was blocked by the guard (K1). I did not retry it, so the absence of `.env` files is not verified by me. None appears in the git status snapshot.

## Human gate checklist

| Item | Status | Evidence |
|---|---|---|
| At least two real MapReduce jobs; all nine run through the MR API | Met | Every job is built with `Jobs.newJob` and uses Mapper and Reducer classes. `logs/wave3/log-A.txt:12-133`: nine SUCCEEDED, with J05 running in rounds. |
| DBLP parser handles boundaries at every offset | Met, with a caveat | ADV-7.01, 7.03, 7.04 and 7.05 (every offset, real `getSplits`); bzip2 ADV-7.07, 7.08 and 7.09 (many blocks, many splits); DblpMarkupSpec. Caveat: the test files are smaller than the 256 KiB look-behind, so most uncompressed offsets rescan from byte 0. Only one test (`lookBehind=200`) starts its look-behind window mid-file. Bzip2 has no look-behind, which is documented. |
| Pair-generation fixtures pass | Met | PipelineSpec:150-202 (authors 1, 2, 3, 4 with a repeated author, 12; literal counts and positions); GiantTeamSpec (1, 2, 20, 300). |
| Counters and rejects visible; oversize paths ran in the low-cap fixture | Met | Runs C and D (J08 `oversize-pairs` 91, J04 `oversize-groups`, J05 re-key and summaries); BlockingSpec:172-190 (`OVERSIZE_FINAL_BLOCKS` 3). The final `oversize-blocks/` output ran only at module level. |
| Repeated run logically equivalent | Met | `compare-AB.txt:108` ALL EQUAL over 100 directories; the masks are sound; `compare-AC` fails as a control should. |
| Samples and outputs carry provenance | Partially met | Provenance is present on every exported record, but J02 records carry the wrong snapshot label (finding 3), and `pending/` has none (finding 11). |
| test-engineer's adversarial cases pass | Met | `check.txt:128-152`: integrationTests 121 passed. |
| Venue proposal exists with measured counts; human picks; tiers cut after the gate | Met; human choice pending | `datasets/subsets/venue-proposal.md` (MEASURED); `rule.yaml` status is PLACEHOLDER and `--write` refuses. Finding 4 affects what the tiers will contain. |
| code-reviewer: APPROVE | Not met | REQUEST_CHANGES. |

## Claims checked

I verified these against the code or logs:
- The J05 fix and its failing-first test (`test-before-fix.txt` shows "Obtained Set(m2, m3)"; `test-after-fix.txt` passes).
- The final `sbt check` counts (142×2, 54, 132, 121).
- Nine jobs SUCCEEDED in run A; A and B are equal; A against C differs.
- Caps come from core HOCON and the CLI overrides them (`Cli.scala`, `HadoopSettings`).
- DefaultCodec map-output compression, gzip output, the `NaturalKeyPartitioner`.
- The `rejects/<reason>/` layout; output path `<base>/<job>/snapshot=/run=<segment>/`.
- README line 89, "23 real records"; the real sample has no `person` records, matching the dump facts.
- The keys module is pure; core's stable-ID formulas are unchanged.
- The H9 diff is limited to fork settings.
- The dataset scripts refuse on a sha256 mismatch and never overwrite. They write only under `datasets/raw/.../subsets`, `venue-counts-v2` or samples. I read only the scripts and the manifest, no raw files.

I could not verify these, or verified them only in part:
- The per-job counter values in the wave-3 report beyond the SUCCEEDED lines.
- The md5 equality of the A and B counter sets.
- The counter totals from the instrumented runs.
- That `hadoop/runMain` fails (taken from the report).
- Wall-clock times.
- The MD5 values cited from DROPS.
- The EMR behavior (H8, pending).
- The absence of `.env` files (my check was blocked by the guard).

## Verdict

**REQUEST_CHANGES.** The deciding findings are 1, 2, 3 and 4.

Fix before APPROVE:
- **Finding 1 (J04):** run the conflict check over all members of a group, not only the members kept under the cap. J05 must not treat a truncated group as a complete match.
- **Finding 2 (J05):** read the exact-conflicts directory itself, fix the README, and add a chained test with a real conflict.
- **Finding 3 (J02):** refuse to run without a snapshot label per source, so the samples get their manifest labels.
- **Finding 4 (subset script):** the human decides how `www` homepage records reach the tiers, and dataset-engineer implements it.

The human should also record the schemaVersion 1 contract changes (finding 5).

```text
STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 4 follow-up review of the whole Phase 4 change (working tree vs HEAD 45d7747) against docs/agent-runs/phase-04/prompt.md, the spec Phase 4 gate and Detailed Hadoop requirements, CLAUDE.md and docs/agents.md
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). Read, Grep and Glob only; one Glob (**/.env*) was blocked by guard K1 and not retried
TEST RESULTS: reported, not observed: final sbt check passed (logs/wave3/check.txt: core 142 x2, entityResolutionKeys 54, hadoop 132, integrationTests 121); wave 2 orchestrator sbt check passed; manifest validation and its tests passed (logs/wave0-validation.log:92-123)
VALIDATION RESULTS: 14 verified findings (0 CRITICAL, 4 MAJOR, 5 MINOR, 5 NIT); gate checklist: 7 met, 1 partially met, 1 not met
ASSUMPTIONS: the logs under docs/agent-runs/phase-04/logs are unaltered copies of the run outputs; the orchestrator's "observed facts" are accepted as given
RISKS: the J08 oversize-pairs output is itself quadratic for giant teams (H5 requires it); the per-task counter limit and the empty-look-behind bzip2 limit stay open until the EMR run (H8); representative-only exact-match blocking (risk A in the entity-resolution report) awaits the human's recall decision
MANUAL ACTION REQUIRED: human decides finding 4 (homepage records in the tiers) and records ratification of the schemaVersion 1 contract changes (finding 5); human picks the venue option and confirms the provisional caps 50, 1000 and 2
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: orchestrator routes findings 1, 2, 3, 6, 7, 8, 9, 11, 13 and 14 to hadoop-engineer, findings 4 and 10 to dataset-engineer, finding 12 to test-engineer, and finding 6 (KeyParams part) to entity-resolution-engineer; then a fresh code-reviewer pass and the human gate
```

VERDICT: REQUEST_CHANGES

FINDINGS BY OWNER
- hadoop-engineer: 1, 2, 3, 6 (Hadoop limits part), 7, 8, 9, 11, 13, 14
- dataset-engineer: 4, 10
- entity-resolution-engineer: 6 (KeyParams part)
- test-engineer: 12
- human, then domain-engineer: 5
- build-engineer (optional): 8, only if `hadoop/runMain` should work
