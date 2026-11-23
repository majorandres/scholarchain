# Phase 11 — Human gate (2026-11-22)

**Decision: ACCEPTED after two repair rounds.** Phase 11 (adversarial testing and the full repository review) passes the gate. The decisions are G1 to G10 in `decisions.md`. The accepted commit is stated at the end of this file and in `commit.txt`.

## What the human checked
- **The final gate:** `logs/phase-11-validation.log` ends in `[success]` (1041 s, completed 22:13:05), with "Test marker updated after 9 passing test tasks", no failed suite and no `[error]` line.
  - The test marker is dated 22:13:04. No file under `modules/`, `prompts/`, `tests/`, `build.sbt`, `.scalafmt.conf` or `project/` (outside `target/`) is newer than the marker or the log.
  - No sbt or java process was left running.
- **The review:** `review-report.md` is REQUEST_CHANGES (F1 major, m1 to m5). After two repair rounds, `review-report-2.md` is `VERDICT: APPROVE`, with every round-1 finding closed and three new minors (N1 to N3).
- **The recording:** `modules/rag/src/test/resources/benchmark/recording-v1.jsonl` still has sha256 `94a30fde…`. The replay matches Phases 9 and 10: 90.1 % of claims VERIFIED (219 of 243), and no replay refused.
- **Ownership:** `git status` shows no change under `modules/entity-resolution/**` (A8), `modules/hadoop/**`, `infra/`, `prompts/`, `.claude/` (other than the uncommitted local settings), `CLAUDE.md`, `docs/agents.md` or `.mcp.json`. HEAD was `9910336` before the commit.
- **Secrets:** no email address, 12-digit number or key appears in the changed files or the phase-11 documents, other than the labelled fake keys of the redaction tests. The commit script repeats this check before staging.

## What is accepted
- **Defects found by the new tests and fixed by their owners:**

  | ID | Defect | Owner |
  |---|---|---|
  | D1 | A blank secret ID was accepted | domain-engineer |
  | D2 | Configuration refusals repeated raw values | domain-engineer |
  | D3 | Vectors from another embedding model or template version were used as current context | rag-engineer |
  | D4 | A stalled client could block the HTTP service | service-engineer, with the key from domain-engineer |
  | D5 to D7 | Spark crashed or lost counters on empty input | spark-engineer |
  | F1 | The D4 deadline did not cover every request body (review) | service-engineer |

- **Code:** `modules/core/**` (D1, D2, the read-timeout key), `modules/rag/**` (D3), `modules/services/**` (D4, F1, m1, m2 and the README), `modules/spark/**` (D5 to D7, m5 and the README).
- **Tests:** 116 new, all passing. 79 are in `tests/adversarial/**` and `tests/integration/**`, and 37 are in the module test folders. All 21 test categories of the spec are covered.
- **Results:**

  | Task | Tests |
  |---|---|
  | core | 353 |
  | entityResolutionKeys | 57 |
  | entityResolution | 212 |
  | storage | 372 (1 ignored) |
  | rag | 435 |
  | services | 107 |
  | sparkAnalytics | 503 |
  | hadoop | 201 |
  | integrationTests | 375 |
  | contractTests | 50 (1 ignored) |

  All passed, with no failure and no error. The ignored test is the AWS-tagged storage suite (G8).
- **Spend:** none. No agent made an AWS, Anthropic or Voyage call.

## Dispositions
- **Carried to Phase 13:**
  - service-engineer (tier 2): N1 and N2 (G3);
  - spark-engineer (tier 3): N3 (G3);
  - rag-engineer (tier 1, with V-H17): `EmbedMain` writes what the D3 filter reads (G5);
  - documentation-engineer (tier 2): the reordered-author limit (G2) and the stalled-connection limit (G4) in the README.
- **Phase 14:** `sbt storageAwsIt` by the human after the base apply, and the smoke answer with no stale vectors excluded (G5, G8).
- **Phase 16:** the reordered-author limit in the threats to validity (G2); the `w3-store` check before local retrieval figures (G5).
- **Known limits, not fixed:** the reordered-author merge (G2); stalled connections beyond the front pool (G4); a store loaded before template versions gives an empty semantic context until it is reloaded (G5).
- **Rule breaks the agents reported themselves:** listed in G9. None changed a path outside its agent's ownership, and the final gate ran alone.

## Kept after the gate
The folders kept by Phase 10 G9 stay until the Phase 16 gate. Deleting them is the human's action.

**Accepted commit (as recorded in commit.txt):** d5f0f0d59e39fec10df24186d92d14c1b04a5e58
