STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: ScholarChain Phase 3, read-only adversarial review of the whole diff (datasets/**, modules/core/**, evidence under docs/agent-runs/phase-03/), against docs/agent-runs/phase-03/prompt.md (S1-S3, D1-D8, C1-C7) and its human gate checklist
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: All reported, not observed. The orchestrator reports `sbt -batch check` rc=0. The log `logs/sbt-check.log` shows four "Passed: Total 88" lines and "Test marker updated after 9 passing test tasks". I read the JUnit files in `modules/core/target/test-reports/` and `modules/spark/target/test-reports/`: each has ConfigSpec 16, StableIdSpec 21, ValidationSpec 25 and WireContractSpec 26 tests, with 0 failures and 0 errors. The orchestrator also reports `validate_manifest.py` "OK ... shared_dois=5 shared_orcids=6" and `test_validate_manifest.py` "RESULT: PASS".
VALIDATION RESULTS: I read every changed file and the evidence. Every finding below was checked again against the cited lines.
- Gate, provenance: every record has `provenance` and `schemaVersion`. That covers all 20 spec records plus MatchCandidate and RunManifest.
- Gate, wire tests on Scala 3 and 2.12: the test reports exist for both projects. That the tests passed is reported, not observed.
- Gate, manifest validation: it is real, offline, and fails on broken copies. The test harness has a weakness (finding 13).
- Gate, large files: no script fetches a large file by default. `download_dblp.sh --full` needs the approval flag, human-supplied URLs, sha256 values and `--max-bytes`. `fetch_samples.py` is capped by the manifest value (≤50), by the `[:12]` slices and by `ORCID_SAMPLE_MAX=8`.
- Gate, pair-ordering and time-window tests: they exist, and the window test covers the start=end boundary. There are gaps at the byte-order and NFC level (finding 5).
- Gate, invented facts: no license, identifier or source is invented. The CITED fields (dblp source, license and snapshot; Crossref license; ORCID license) match the facts the orchestrator fetched. The OpenAlex CC0 license is correctly UNVERIFIED, and the endpoints are MEASURED. A few uncited specifics remain (finding 17).
- C1: the code uses only sealed traits, case objects, braces and implicit vals. There is no `enum`, `given`, `using`, extension method, top-level def or val, or braceless syntax. Sources are only under `modules/core/src/{main,test}/scala`. There are no Java sources and no package named `project`.
- C3 and C4:
  - The encoding matches its documentation: tag plus U+001F-joined parts, each part NFC-normalized, separator rejected.
  - `ByteOrder.compare` is a true unsigned-byte comparison.
  - The run ID has no timestamp.
  - The coauthor edge ID includes the window and the policy version.
  - The pinned edge string matches the printf recomputation the domain-engineer reported (reported, not observed).
- C5: precedence is defaults < versioned file < environment Map. `setUseSystemEnvironment(false)` is set. Required keys fail when missing. No bucket, endpoint, Region or model ID is hardcoded. Secrets appear only as secret-ID references.
- Reconciliation:
  - The caps match exactly: dblp 400000/4294967296, openalex and crossref 100000/2147483648, orcid 50000/1073741824.
  - `SCHOLARCHAIN_DATA_BUCKET` and `SCHOLARCHAIN_PREFIX_RAW` match.
  - DOI normalization matches between the Scala and Python code. ORCID normalization differs at the edges (finding 16).
- Ownership: every new path is in its author's fence. `datasets/**` belongs to dataset-engineer and `modules/core/**` to domain-engineer. The orchestrator wrote only under `docs/agent-runs/phase-03/`. No tracked file changed.
ASSUMPTIONS: The official-page facts in the work order are the full evidence for CITED fields. Where the manifest says more than those summaries, I call it unsupported, not false. I could not compute SHA-256, so I did not recompute any pinned hash.
RISKS: I saw no test or build run myself. All three MAJOR findings change the v1 stable-ID formula or validation contract. They are cheap to fix now, but after Phase 4 producers and Phase 7 loaders build on v1, fixing them needs a v2 prefix.
MANUAL ACTION REQUIRED: The human should decide finding 10: delete the stray `.pyc` before `git add datasets/`, or route an ignore pattern to build-engineer.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Repair work order to domain-engineer for findings 1-3 (and the MINORs at its discretion), then rerun `sbt check` and re-review the repair. Minor dataset-engineer items may go in the same round.

VERDICT: REQUEST_CHANGES

Three MAJOR findings remain (1-3, all domain-engineer). Severity mapping: should-fix = MAJOR, minor = MINOR. There are no blockers.

FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MAJOR (should-fix) | `modules/core/src/main/scala/org/scholarchain/core/StableIds.scala:184-199`; `Records.scala:452-463` (field `window`, line 459), `:471-485` | Two `GraphEdge` records that differ only in window: COAUTHOR, undirected, A=`dblp:homepages/s/JSmith`, B=`orcid:0000-0002-1825-0097`, `graph-policy-v1`, the same `evidenceIds` (or `Nil`, which the validator allows), with windows 2015-2019 and 2020-2024. | Both get the same `sc-gedge` ID and both pass validation. `graphEdgeId` hashes type, direction, endpoints, policy and evidence, but not the window the record carries. A loader that upserts by edge ID keeps one window's edge and silently drops the other, so the window-aware graph loses data. This fails the review focus item "edge IDs must include the graph window". | domain-engineer | I re-read the `graphEdgeId` parts list and the validator's recomputation. The window is absent from both. |
| 2 | MAJOR (should-fix) | `StableIds.scala:206-214`; `Records.scala:505-516` (`window` line 513, `metricVersion` line 514), `:527-533` | Two METRIC `EvidenceItem`s with the same text, for example "J. Smith has 2 distinct coauthors.", and the same subject `ResearcherA`. One has window 2015-2019 and `metrics-v1`, the other 2020-2024 and `metrics-v2`. | Same `sc-evidence` ID, and both validate. The evidence store keeps one. A claim's citation can resolve to an item with the wrong window or metric version, which breaks "report every result with its time window, metric version and run ID". `EvidenceBundle` (`Records.scala:570`) also rejects a valid bundle that holds both items as duplicates. | domain-engineer | I re-read the `evidenceId` parts: type, contentHash and sorted subjects only. |
| 3 | MAJOR (should-fix) | `Records.scala:280-286`; tests `ValidationSpec.scala:212-216` | `Samples.decision.copy(outcome = MatchOutcome.Conflict)`, keeping `chosenId = Some(MentionLow)`. The same applies to REJECTED and UNRESOLVED. | The validator returns Nil. It requires `chosenId` for ACCEPTED but never forbids it for the other outcomes. A CONFLICT decision can carry a "matched identifier", so a consumer that merges on `chosenId.isDefined` merges silently on conflicting IDs. This violates the CLAUDE.md entity-resolution invariant at the contract guard. | domain-engineer | I re-read the two chosenId checks. No outcome check exists for non-ACCEPTED outcomes. |
| 4 | MINOR | `StableIds.scala:295`, `:324-328` | `edge.copy(researcherA = "dblp:conf/x/Y20")` with a matching edgeId, or `GraphNode(nodeId = "dblp:conf/x/Y20", nodeType = RESEARCHER)`. | The same DBLP regex backs both `isWorkId` and `isResearcherId`, so a work key passes as a researcher ID. A Hadoop bug that emits work keys as researchers would pass validation. A rule such as "researchers use `dblp:homepages/…`, works do not" would close this. The frozen `EvidenceItem.json` already mixes both kinds. | domain-engineer | I re-read `DblpRe`, `isWorkId` and `isResearcherId`. |
| 5 | MINOR | `Hashing.scala:45` and `:100`; tests `StableIdSpec.scala:195-204`, `:263-288` | (a) Remove `.map(nfc)` from `canonicalString`. (b) Change `UndirectedPair.isCanonical` to `a.compareTo(b) < 0`. | Every test still passes. The NFC test goes only through `normalizeKey` (which applies NFC itself) and `contentHash`. The pair tests use only ASCII IDs, and the byte-order test calls `ByteOrder.compare` directly. The C3 and C4 properties are not pinned at the level where IDs are built. | domain-engineer | I traced each test's call path. |
| 6 | MINOR | `ConfigSpec.scala:102-110`; `Configuration.scala:152` | Change `setUseSystemEnvironment(false)` to `true`. | The test still passes whenever the developer shell lacks the `SCHOLARCHAIN_*` variables (the test comment assumes it does). The isolation from the real environment is untested. A robust test would reference a variable that is always set, such as `${?PATH}`, in a synthetic versioned file, with an empty Map. | domain-engineer | I re-read the test logic. |
| 7 | MINOR | `Samples.scala` (all Options are `Some`, for example lines 56-57, 184-186); `ValidationSpec.scala:282-286` | A uPickle upgrade changes how `None` is written (null versus omitted). | No frozen example contains a `None`, and the None test only round-trips. The wire encoding of `None` is unfrozen, as the domain report itself admits. A version-only bump by dependency-updater could change the wire format undetected. | domain-engineer | I checked every Option in Samples. |
| 8 | MINOR | `Configuration.scala:127-134`, `:145-152`; `datasets/dataset-manifest.yaml:23` | Process env has `SCHOLARCHAIN_OPENALEX_API_KEY=<secret>`, then `ConfigLoader.resolve(...).root().render()`. | `envConfig` copies every `SCHOLARCHAIN_*` variable into the root of the returned Config, not only the referenced ones. A secret that the manifest documents under that prefix is therefore carried in the public `resolve` result, and any debug rendering prints it. `configHash` is safe because it reads only the `scholarchain` subtree. | domain-engineer | I re-read `envConfig` and `resolve`. |
| 9 | MINOR | `StableIds.scala:260` | `queryPlanId(op, t, w, Map("a=b" -> "c"))` versus `Map("a" -> "b=c")` | Both encode the parameter as `a=b=c`, so the two plans get the same ID. The `k=v` join is not injective. The risk is low because keys are template-defined, but C3 asks for an unambiguous encoding. | domain-engineer | I re-read the parameter encoding. |
| 10 | MINOR | `datasets/scripts/__pycache__/fetch_samples.cpython-310.pyc`; `docs/agent-runs/phase-03/diff-dataset.patch:1197`; `.gitignore:37-47` | The human commits the phase with `git add datasets/`. | A compiled bytecode artifact gets committed (`python3 -I` does not suppress `.pyc` writing). The patch holds 15 entries, not the "14 files" the work order states. | dataset-engineer (remove the file); build-engineer (`__pycache__/` ignore pattern) | I read the patch's diff headers and `.gitignore`. |
| 11 | MINOR | `dataset-manifest.yaml:182`, `:195`, `:244`, `:304`; `datasets/schemas/orcid.md:17`; `fetch_samples.py:6`, `:134-136` | The raw cache under `datasets/raw/sample-cache/`. | The manifest and schema notes say abstracts, ORCID biographies and keywords are "not stored". The gitignored cache keeps full responses forever ("never overwritten or deleted"): `abstract_inverted_index` in 4 OpenAlex files, `abstract` in 2 Crossref files, and `biography` in 2 ORCID files. The privacy notes overstate the controls. Nothing is committed or uploaded. | dataset-engineer | Grep counts on the cache. I found no email address. |
| 12 | MINOR | `fetch_samples.py:38`; `dataset-manifest.yaml:16`, `:19` | Set `min_seconds_between_requests_per_source: 5` in the manifest. | The script still paces at 1 s, because `MIN_INTERVAL_S` is hardcoded. That contradicts "Enforced by fetch_samples.py (it reads these values)" in the manifest and the same claim in the dataset report. | dataset-engineer | I re-read `get()` and `main()`. |
| 13 | MINOR | `test_validate_manifest.py:43-75` | Delete the CITED check from `validate_manifest.py`. | The "cited" case could still exit 1 for an unrelated reason, because the harness checks only `rc != 0`. It has no control case (copy, `safe_dump` round-trip, expect rc 0) and does not assert the error text. | dataset-engineer | I re-read the harness. |
| 14 | MINOR | `validate_manifest.py:83` | A DBLP sample written as `<article mdate="2020-01-01" key="x">`. | The record count is 0, because the regex requires `key=` as the first attribute. The synthetic sample happens to put `key` first. Whether the real dump puts `mdate` first is unverified here. If it does, this breaks once a real sample is committed. | dataset-engineer | I re-read the regex. The real-dump order is unverified. |
| 15 | MINOR | `download_dblp.sh:109`, `:112` | Two consecutive `--full` runs, both with a wrong checksum. | The second `mv` silently replaces the first `*.checksum-mismatch` (or `*.over-cap`) file. That contradicts "kept, never deleted" (lines 15-16 and manifest line 79). | dataset-engineer | `mv` has no `-n` and the target name is fixed. |
| 16 | MINOR | `fetch_samples.py:81` versus `StableIds.scala:87-94` | `HTTPS://ORCID.ORG/0000-0002-1825-0097` | Python matches the prefix case-insensitively and accepts it. Scala matches case-sensitively, so `researcherIdFromExternal` throws. Python `strip()` and Java `trim()` also differ on Unicode whitespace. The two normalizers are not identical, as reconciliation claims. | domain-engineer and dataset-engineer (agree on one rule) | I re-read both functions. |
| 17 | MINOR | `dataset-manifest.yaml:56`, `:176-179` | Compare the text with the supplied official-page facts. | Several details are not in the supplied facts and carry no status label: the parenthetical "(mention dblp as the source and/or link to it)" and the "1.0" in "ODC-BY 1.0", both inside a CITED field; the three named OpenAlex 429 triggers and "a per-second 429 costs nothing"; "help.openalex.org/pricing returned 404"; and the header name `X-RateLimit-Limit`. They may be true, but they are unsupported here. Label them UNVERIFIED or cite them. No license, identifier or source is invented. | dataset-engineer | Checked against the work order's fact list. |

FINDINGS BY OWNER
domain-engineer: 1, 2, 3, 4, 5, 6, 7, 8, 9, 16
dataset-engineer: 10 (file removal), 11, 12, 13, 14, 15, 16, 17
build-engineer: 10 (optional `__pycache__/` ignore pattern)

Relevant paths:
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/StableIds.scala
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/Records.scala
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/Hashing.scala
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/Configuration.scala
- /home/majorandres/scholarchain/modules/core/src/test/scala/org/scholarchain/core/ValidationSpec.scala
- /home/majorandres/scholarchain/modules/core/src/test/scala/org/scholarchain/core/StableIdSpec.scala
- /home/majorandres/scholarchain/modules/core/src/test/scala/org/scholarchain/core/ConfigSpec.scala
- /home/majorandres/scholarchain/datasets/dataset-manifest.yaml
- /home/majorandres/scholarchain/datasets/scripts/fetch_samples.py
- /home/majorandres/scholarchain/datasets/scripts/download_dblp.sh
- /home/majorandres/scholarchain/datasets/scripts/validate_manifest.py
- /home/majorandres/scholarchain/datasets/scripts/test_validate_manifest.py
- /home/majorandres/scholarchain/datasets/scripts/__pycache__/fetch_samples.cpython-310.pyc
