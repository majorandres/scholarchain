# Phase 13 — Human gate (2026-11-23)

**Decision: ACCEPTED after one repair round.** Phase 13 (reproducible build, deployment and experiment automation) passes the gate. The decisions are H1, H2 and J1 to J14 in `decisions.md`. The accepted commit is stated at the end of this file and in `commit.txt`.

## What the human checked
- **The final gate:** `logs/r1-check.log` (`scripts/check.sh` after the last source change) shows CHECK-GATE 1 to 5 PASS, `RESULT: PASS every gate passed` and `rc=0`. Its sbt part ends in `[success]` (1021 s, completed 13:15:25) with "Test marker updated after 9 passing test tasks", no failed suite and no `[error]` line.
  - The test marker is dated 13:15:25. No file under `modules/`, `prompts/`, `tests/`, `build.sbt`, `.scalafmt.conf` or `project/` (outside `target/`) is newer than the marker.
  - No sbt or java process was left running.
- **The review:** `review-report.md` is REQUEST_CHANGES (7 major, 10 minor, 4 nit). After one repair round, `review-report-2.md` is `VERDICT: APPROVE`, with findings 1 to 7 closed and the new items N1 to N8 recorded, none blocking.
- **The plans** (the human's runs, review-only on the uncommitted tree; `logs/human-plans.txt`): toggles off 160 to add, 0 to change, 0 to destroy; both toggles on 194, 0, 0. The rerun after the repair round gave the same counts and the same plan bodies. No replacement, no destroy. The NAT gateway, Elastic IP and route appear only with a toggle on, as accepted in Phase 12. The rerun's full terminal output held no 12-digit number.
- **The local runs:** `package.sh --allow-dirty` built three jars and the image, pushing nothing; all six local smoke checks passed; all ten local load requests returned 200; the masking test of `sc_mask_registry` passed on a fake account.
- **The recording:** `modules/rag/src/test/resources/benchmark/recording-v1.jsonl` still has sha256 `94a30fde…`.
- **Ownership:** nothing changed under `modules/entity-resolution/**` (A8), `modules/hadoop/**`, `modules/spark/**`, `tests/**` or `prompts/**`. The `.claude/hooks/**` and `docs/agents.md` changes are factory-engineer's, ratified in J9. HEAD was `e793020` before the commit.
- **Secrets:** the only file in the working tree holding the account ID is the gitignored bootstrap Terraform state. No email address or key appears in the changed files or the phase-13 documents, other than the labelled fake keys of the redaction tests. The commit script repeats this check against the real account ID before staging.

## What is accepted
- **Code:**
  - `build.sbt`: the self-contained entity-resolution assembly jar in `packageJobs` (H2).
  - `modules/core/**`, `modules/rag/**`, `modules/services/**`: retrieval mode on `POST /v1/query`; `requestId` and `traceId` in `rag-audit@1` (M5); `EmbedMain` writes the model ID and template version (Phase 11 G5); R1 to R4; N1, N2, N7 and the G3 README items.
  - `modules/storage/**`: the load ID recorded at start and the reload refusals (G15, review finding 2), V-H17 items 1 and 4, the loader plan without an environment (G11).
  - `infra/terraform/**` and `scripts/**`: check, package, plan, deploy, smoke-test, rollback, cleanup, archive-evidence and the bounded pipeline; the EMR stage arguments and wrappers (H2); the queue-scaled `worker-service` (H1); the EMR primary type option (J1); account masking on screen.
  - `experiments/**` and `load-tests/**`: the manifest schema and validator, manifests A to F (hard ceilings summing to $14.25), the runners and the load client.
  - `README.md`: the reproduction section and the Phase 9 to 11 known limits.
- **Results** (`logs/r1-check.log`):

  | Task | Tests |
  |---|---|
  | core | 360 |
  | entityResolutionKeys | 57 |
  | entityResolution | 212 |
  | storage | 396 (1 ignored) |
  | rag | 451 |
  | services | 123 |
  | sparkAnalytics | 510 |
  | hadoop | 201 |
  | integrationTests | 375 |
  | contractTests | 50 (1 ignored) |

  All passed, with no failure and no error. The ignored tests are the AWS-tagged suites, run by the human in Phase 14 (Phase 11 G8).
- **Spend:** none. No AWS write, apply, image push, Anthropic or Voyage call happened in this phase.

## Dispositions
- **Deferred:** the G5 TTL rule (next domain-engineer run) and spark-engineer's `.collect` comments and README wording (J5); the README section 8 drift (review-2 N3, finding 16) and the cost-text difference (N6) to Phase 17 (J10).
- **Phase 14:** N1 before any reload on a recreated Neptune cluster; N8 (export the admin profile for AP7 steps 3, 7 and 8); N2 (AWS CLI error lines can show the account ID on screen, so keep them out of recordings); findings 12, 13, 14 and 17 as recorded in `final-report.md` section 5 (J13).
- **Known limits, not fixed:** R4 abstains as RESEARCHER_NOT_FOUND past 10,000 name matches (J6); experiment C measures the scaling policy, not drain time (H1); the auto-mode backstop (factory limit 15, J4).
- **Rule breaks the agents reported themselves:** listed in `final-report.md` section 8. None changed a path outside its agent's ownership. The orchestrator printed one unmasked plan line to its own session output; it was not written to any file.

**Accepted commit (as recorded in commit.txt):** a35a9195a30f333753e9da94c388c801e7fd908e
