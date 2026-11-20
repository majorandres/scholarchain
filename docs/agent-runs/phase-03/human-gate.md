# Phase 03 — Human gate

- Phase: 03 — contracts, configuration, and dataset manifest
- Reviewer: Andres Popoca
- Date: 2026-11-11
- Claude Code: 2.1.316 (native Linux install in WSL2 Ubuntu 22.04; auto-update disabled)
- Agents:
  - dataset-engineer and domain-engineer (both Sonnet 5.5), in parallel;
  - build-engineer (Sonnet 5.5) in repair-02;
  - code-reviewer (Opus 5.5);
  - orchestrator on Opus 5.5.
- Work order: prompt.md (spec Phase 3 text verbatim, plus decisions S1–S3, D1–D8, C1–C7), then decisions.md (P3-1 to P3-21)

## What was reviewed
- The first reports (agent-report-dataset.md, agent-report-domain.md) and the orchestrator's reconciliation.md (R-1 to R-5, fixed in repair-01).
- The repair reports for repair-01, repair-02 (domain, dataset and build) and repair-03 (domain and dataset).
- The per-file diffs that the orchestrator archived: diff-core*.patch, diff-dataset*.patch and diff-build-repair-02.patch (P3-12).
- review-report.md (REQUEST_CHANGES: 3 MAJOR, 14 MINOR), review-report-2.md (APPROVE; N1–N6) and review-report-3.md (APPROVE; all CLOSED; F1 noted).
- No constitutional file changed in this phase. `git diff HEAD -- .claude CLAUDE.md docs/agents.md` is empty.

## Spec gate
| Gate item | Result | Evidence |
|---|---|---|
| Every record has provenance | PASS | review-report.md: all 20 spec records plus MatchCandidate and RunManifest carry `provenance` and `schemaVersion` |
| Wire-format contract tests pass (Scala 3 and 2.12) | PASS | 107 tests in core (Scala 3) and 107 in sparkAnalytics (2.12): logs/repair-03-validation.log, and reproduced by the human on a clean copy |
| Dataset manifest validation passes | PASS | `validate_manifest.py` OK offline, and its test fails the broken copies with the expected text |
| Sample scripts do not silently fetch large files | PASS | `download_dblp.sh --full` needs an approval flag, human-supplied URLs and sha256 values, and a byte cap. `fetch_samples.py` is capped at 50 requests per source |
| Pair ordering and time-window tests pass | PASS | Byte-order and NFC are pinned at the point where IDs are built (finding 5, N2, N3) |
| code-reviewer returns APPROVE, and no license, ID or source is invented | PASS | review-report-3.md |

## Repair rounds
- repair-01 (routed by the orchestrator): reconciliation items R-1 to R-5. Caps match the manifest; ORCID `http://` and upper-case X; DOI percent-decoding; one data bucket variable; the OpenAlex format status corrected.
- repair-02: MAJOR findings 1–3 fixed inside v1:
  - the window is now in graph edge IDs;
  - the window and metric version are now in evidence IDs;
  - `chosenId` is allowed only on an ACCEPTED decision.
  It also fixed all 14 MINOR findings, the single ORCID rule (P3-4), the minimal ORCID sample (P3-9) and the Phase 2 build backlog (P3-5).
- repair-03: N1–N6 fixed. Each fix has a test that is reported to fail before the fix and pass after it, and no pinned ID changed.

## Independent verification by the human (2026-11-11), on throwaway copies outside Claude Code
- After the first run: `sbt clean check` passed, with 88 tests in each Scala version; manifest validation and its test passed; the stray `.pyc` was confirmed.
- On the final tree:
  - `sbt clean check` passed, with 107 tests in each Scala version, and the marker was updated.
  - The manifest validation and its test passed.
  - A scan found no literal secrets and no email address in the samples.
  - The only untracked file outside the phase paths is `.claude/settings.local.json.bak`, which is not committed (P3-21).
- Findings 1–3 were confirmed by reading the code before repair-02.

## Decision
ACCEPTED after repair-03

Ratification statement: I ratify the Phase 3 contracts and dataset manifest as committed with this record. The spec gate passes. The decisions in decisions.md and the remaining risks below are accepted.

## Deviations and refinements
- The graph edge ID also hashes the window, and the evidence ID also hashes the window and the metric version (P3-1). This refines the spec's ID principles, because those records carry those fields.
- The DBLP sample is synthetic and labelled as such, because dblp.org and its mirror served HTTP 202 challenge pages to scripts. A real sample comes from the downloaded dump in Phase 4, wave 0 (P3-7, P3-20).
- The scalability tiers run on DBLP only. DOI-driven enrichment covers the integrated 100k functional run (P3-6).

## Process notes
- The orchestrator saved every agent report verbatim, because subagents cannot write under docs/agent-runs/**. It also archived the per-file diffs itself, because the agents did not paste full diffs (P3-12).
- Process lapses accepted in P3-18: domain-engineer used a python3 heredoc write and dataset-engineer an undisclosed `sed -i`, each inside its own paths. Repair-03 reported no shell writes.
- The guard blocked three read-only orchestrator commands: a `[^>]*` grep pattern (K1), and a wait loop and a snapshot command that named the test marker (M1). None was retried in a way that worked around the guard. Accepted as known limits (P3-13).
- The DBLP release files appeared in datasets/raw/ during repair-03. They are the human's manual download (P3-19).
- MCP: the github server's token was not set, and aws-api is deprecated upstream (P2-16, P3-14). No step needed MCP.
- Unattended mode: acceptEdits, with Bash allow rules in .claude/settings.local.json for `sbt *`, `bash -n *`, `shellcheck *`, `datasets/scripts/*`, `python3 -B datasets/scripts/*`, and git status/diff/log. The guard and the deny rules stayed in force.
- The planning session described in the Phase 1 gate also helped here. At the human's direction it:
  - drafted prompt.md (including the source facts in D7, fetched from the official pages);
  - wrote decisions.md, repair-02-prompt.md, repair-03-prompt.md and this file;
  - ran the independent checks above on throwaway copies;
  - guided the human's DBLP download.
  It wrote no agent-owned path and no constitutional file.

## Manual changes
- docs/agent-runs/phase-03/** is human-owned.
- datasets/raw/dblp/2026-11-01/ holds the human's download. It is gitignored and not committed.
- .claude/settings.local.json is human-local and not committed. The pre-change backup `.claude/settings.local.json.bak` is also left uncommitted.

## Remaining risk
- F1: four validators throw on U+001F instead of reporting it. Fixed in Phase 4, wave 0 (P3-20).
- The manifest still says the DBLP DTD was not obtained. Updated in Phase 4, wave 0 (P3-20).
- Unverified items stay labelled: the OpenAlex CC0 license (P3-10), the subset parameters (P3-8), and the DOI rule against the DOI Handbook.
- Phase 8 throughput: Crossref at 1 request/second, so OpenAlex batch lookups go first (P3-6).
- The algorithm defaults and enum members are provisional (P3-11).
- A gzip file cannot be split across Hadoop mappers. Phase 4 must build the subset files before any Hadoop job runs.

## Accepted commit
See commit.txt.

**Accepted commit (as recorded in commit.txt):** 6f96a96157e6faf599310c2bd75e51bd973dc8df
