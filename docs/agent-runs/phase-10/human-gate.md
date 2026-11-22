# Phase 10 — Human gate (2026-11-22)

**Decision: ACCEPTED after wave 4 and its repair round.** Phase 10 (the RESTful microservices) passes the gate. The decisions are HD-process, HD-M5, HD-m3, HD-minors and G1 to G10 in `decisions.md`. The accepted commit is stated at the end of this file and in `commit.txt`.

## What the human checked
- **The final gate:** `logs/w4-r1-gate-check.log` ends in `[success]` (819 s, completed 15:46), with "Test marker updated after 9 passing test tasks", no failed suite and no `[error]` line.
  - The test marker is dated 15:46:43. No file under `modules/`, `prompts/`, `tests/`, `build.sbt`, `.scalafmt.conf` or `project/` (outside `target/`) is newer than the marker or the log.
  - No sbt or `ServiceMain` process was left running.
- **The review:** `review-report.md` holds two verdicts.
  - The first is REQUEST_CHANGES with five major findings.
  - After one repair round, the re-review is `VERDICT: APPROVE`. M1 to M4 are closed, with tests shown failing first (M1d's red was a hang, accepted as weak evidence). M5 is deferred by human decision (HD-M5), and m3 is a known limit (HD-m3).
- **The recording:** `modules/rag/src/test/resources/benchmark/recording-v1.jsonl` still has sha256 `94a30fde…`. The replay figures are unchanged from Phase 9.
- **Ownership:** `git status` shows no change under `modules/entity-resolution/**` (A8), `infra/`, `.claude/` (other than the uncommitted local settings), `CLAUDE.md`, `docs/agents.md` or `.mcp.json`. HEAD was `5ca9c90` before the commit.
- **Secrets:** a dry run of the commit script's checks found no email address and no key outside the labelled fake keys of the redaction tests. The script itself also refuses to stage a file containing the account ID.

## What is accepted
- **Code:**
  - `modules/services/**`: the JDK HttpServer, three bulkheaded route groups, the typed error model, request and trace IDs, idempotency, gateway and local auth, breakers, one retry layer, readiness, metrics, `ServiceMain` (`fixture`, `file`, `aws`), the contract examples and the README with its known limits;
  - `modules/storage/**`: evidence items by ID, node and neighbor pages with constant openCypher templates, `QueryJobs`, `IdempotencyClaims`, `StorageFailure` and AWS call timeouts;
  - `modules/rag/**`: `RuntimeRequest` with query ID, constraints and chosen researcher IDs, the audit stage writing the bundle's evidence items, readiness reason codes, `LocalWiring` and LLM timeouts;
  - `modules/core/**`: the `services.*` configuration, `QueryConstraints`, `JobRecord`, `IdempotencyRecord`, the new stable IDs and hashes, and `RagAuditRecord` moved to core with byte-identical Phase 9 JSON;
  - `build.sbt` and `project/docker/Dockerfile`: `prompts/` in the image, checked by sha256, and the services main class;
  - `tests/integration/**` and `tests/adversarial/**`: `QueryLifecycleSpec` (sync, async and idempotent replay over real HTTP on `127.0.0.1`) and `Q15ForwardingSpec`.
- **Results:**

  | Task | Tests |
  |---|---|
  | core | 343 |
  | entityResolutionKeys | 57 |
  | entityResolution | 212 |
  | storage | 372 (1 ignored) |
  | rag | 430 |
  | services | 96 |
  | integrationTests | 296 |
  | contractTests | 50 (1 ignored) |

  All passed, with no failure and no error.
- **The smoke run** (wave 3, fixture mode, `127.0.0.1` only): health and readiness 200, a VERIFIED sync answer, evidence and explain 200, an idempotent replay, and 404 and 400 errors carrying both IDs.
- **Spend:** none. No agent made an AWS, Anthropic or Voyage call, and the human's optional run was skipped (G8).

## Dispositions
- **Carried to Phase 13:**
  - domain-engineer, then rag-engineer, then service-engineer (tier 2): the optional `requestId` and `traceId` audit fields (HD-M5);
  - service-engineer (tier 2): a bounded retry of the write-once audit and evidence-item puts inside jobs (G4);
  - service-engineer (tier 3): the README known limit for N2 and m5, and the N3 correction (G3);
  - domain-engineer (tier 3): the idempotency TTL rule (G5);
  - infra-engineer (tier 1): the API Gateway caller-header mapping, the ECS task settings and the runtime-role IAM (G10);
  - documentation-engineer (tier 2): the m3 limit in the project README (HD-m3).
- **Phase 14:** the live Neptune check of the node and neighbor-page templates (storage R2).
- **Known limits, not fixed:** m3 (HD-m3); N2 with m5 (G3); the process-local `evidencePersisted` field (G5).
- **Recorded, not carried:** the minors and process findings listed in G6, and the JobsSpec race fix without a red run (G7).
- **Rule breaks the agents reported themselves:** guard blocks X1, M1, W4, W1 and K1, each reported and not worked around; shell `cp`, heredoc and `rm` uses (W0-c, W3-b); a session `/exit` during wave 1b, after which rag-engineer reran green; a hung test JVM that service-engineer stopped (its own process). None changed a path outside its agent's ownership, and the final gate ran alone.

## Kept after the gate
Until the Phase 16 gate (G9): `modules/spark/target/w3-r4` (with `export.phase7/` and `load-manifest.phase7.json`), `modules/storage/target/w3-fake-r1`, `modules/rag/target/w3-store` and `modules/rag/target/ask-audit`. Deleting any of them is the human's action.

**Accepted commit (as recorded in commit.txt):** 263e5a7f1934bde7d982cadf884bb5d963770a24
