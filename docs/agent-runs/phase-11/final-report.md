# Phase 11 — final report (orchestrator)

Phase 11: adversarial testing and full repository review. The work order is `prompt.md` (T1 to T10, waves 0 to 4). It ran on 2026-11-22, starting from HEAD `9910336`, whose code equals the Phase 10 accepted commit `263e5a7`.

**Outcome:**
- The review is `VERDICT: APPROVE` (`review-report-2.md`) after two repair rounds.
- The final `sbt check` ran alone after every change and ends in `[success]`.
- Three minors are carried to Phase 13.
- One residual ER behaviour needs the human's confirmation.

The phase stops at the human gate.

## 1. Test counts (T10)
These come from the final `sbt check` (`logs/phase-11-validation.log`; test-engineer, wave 4, run alone):
- `[success]` in 1041 s, completed 22:13:05.
- "Test marker updated after 9 passing test tasks".

| sbt task | Passed | Failed | Ignored |
|---|---|---|---|
| core (Scala 3) | 353 | 0 | 0 |
| entityResolutionKeys | 57 | 0 | 0 |
| entityResolution | 212 | 0 | 0 |
| storage | 372 | 0 | 1 |
| rag | 435 | 0 | 0 |
| services | 107 | 0 | 0 |
| sparkAnalytics (150 spark, plus 353 core under Scala 2.12) | 503 | 0 | 0 |
| hadoop | 201 | 0 | 0 |
| integrationTests | 375 | 0 | 0 |
| **Sum** | **2615** | **0** | **1** |
| contractTests | 50 | 0 | 1 |

The log does not label the task totals with project names. test-engineer matched each total to its project by summing the "Test run … finished" lines per source directory, and the sums match exactly.

**Per `tests/` folder:**

| Folder | Tests | Suites |
|---|---|---|
| adversarial | 278 | 23 |
| integration | 90 | 8 |
| contracts | 7 | 1 |

No `end-to-end` folder exists.

**Excluded by tag:** `build.sbt` passes `--exclude-tags=Aws,AwsIntegration`. Only `AwsStoresContractSuite` carries a tag (`AwsIntegration`), and it is the single ignored test.

**Change against Phase 10:**

| Project | Phase 10 | Phase 11 |
|---|---|---|
| core | 343 | 353 |
| rag | 430 | 435 |
| services | 96 | 107 |
| integrationTests | 296 | 375 |

entityResolution, entityResolutionKeys, storage and contractTests are unchanged. The Phase 10 gate did not list hadoop or sparkAnalytics.

**New tests in this phase: 116, all passing.**

| Where | File | Tests |
|---|---|---|
| `tests/**` (79) | `tests/adversarial/CompressedInputSpec.scala` | 13 |
| | `tests/adversarial/ConfigOmissionSpec.scala` | 9 |
| | `tests/adversarial/MissingMetadataRuntimeSpec.scala` | 6 |
| | `tests/adversarial/ReorderedAuthorsSpec.scala` | 7 |
| | `tests/adversarial/StaleVectorSpec.scala` | 6 |
| | `tests/adversarial/UnicodeQuestionSpec.scala` | 9 |
| | `tests/integration/KnownGraphReadSpec.scala` | 18 |
| | `tests/integration/LogRedactionHttpSpec.scala` | 7 |
| | `tests/integration/SlowClientSpec.scala` | 4 |
| Module trees (37) | `modules/core/src/test/scala/org/scholarchain/core/Round1ConfigSpec.scala` | 10 |
| | `modules/services/src/test/scala/org/scholarchain/services/ReadTimeoutSpec.scala` | 11 |
| | `modules/rag/src/test/scala/org/scholarchain/rag/StaleVectorsSpec.scala` | 5 |
| | `modules/spark/src/test/scala/org/scholarchain/spark/P11EmptyInputSpec.scala` | 11 |

## 2. Coverage by category
`coverage-map.md` holds the wave-0 map and the final verdicts. All 21 spec categories are COVERED.
- **Already covered (12 categories):** 3, 5, 6, 9 and 12 to 18 were covered before this phase and got no new test. 8 is covered in spark-engineer's tree and is now also checked on the read side.
- **Gaps filled:**

  | Row | Area |
  |---|---|
  | 1b | Truncated or corrupt gzip and bzip2 |
  | 2b | Unicode in questions |
  | 4b | Reordered author lists |
  | 7c, 7d and 8 | Empty Spark input; known-graph read side |
  | 10b | Missing metadata at runtime |
  | 11c | Stale vectors on the read side |
  | 19e | Stalled clients |
  | 20 | Hostile headers in logs |
  | 21 | Configuration omissions |

- **19b, authorization:** the service has no authorization model. Authorization is delegated to API Gateway and IAM (G10), so this is recorded as a design note, not a gap.

## 3. Defects found and their fixes
| ID | Severity | Defect | Owner | Fix | Found by |
|---|---|---|---|---|---|
| D1 | major | Blank secret IDs accepted for the selected provider | domain-engineer | Blank or whitespace values refused, naming the key | `ConfigOmissionSpec` CFG-1 |
| D2 | minor | Refusal messages echoed raw environment strings | domain-engineer | No raw string in any message; numeric values only | CFG-3 |
| D3 | major | Vector hits from another embedding model or template version shown as current context | rag-engineer | Excluded after retrieval and counted in the limits note | `StaleVectorSpec` STALE-1, STALE-3 |
| D4 | major | Stalled request bodies or headers took the service away from every caller | service-engineer (key by domain-engineer) | Per-request read deadline `services.http.requestReadTimeoutMs` (default 5000 ms) | `SlowClientSpec` SLOW-1 to SLOW-3 |
| D5 | major | A Spark run over no works crashed on null sums | spark-engineer | Null-safe sums | `P11EmptyInputSpec` |
| D6 | major | A zero-row partitioned table had no schema, so the export failed | spark-engineer | Empty tables written unpartitioned (documented, m5) | `P11EmptyInputSpec` |
| D7 | minor | Missing counters for empty windows | spark-engineer | Zero counters | `P11EmptyInputSpec` |
| F1 | major (review) | The D4 deadline did not cover non-POST bodies or an over-limit chunked body; close-drain pinned threads | service-engineer | Every body is read or discarded under the deadline before auth and routing | `ReadTimeoutSpec` RT-5, RT-6, RT-7b |
| m1 to m5 | minor (review) | Late-expiry race; README and metrics claimed a 400 that is never sent; a test that could not fail; untested counters; undocumented layout | service-, test- and spark-engineer | Fixed in round 2 | `repair-02.md` |

Every fix has a test that was shown failing first, with three exceptions:
- **m3:** shown by a code-level argument, which the reviewer accepted.
- **m5:** documentation of behaviour that already existed.
- **D3's red:** produced through a stub for the new count field. rag-engineer's report states this.

The repair records with logs are `repair-01.md` and `repair-02.md`.

**What the fixes did not change:**
- `SparkVersions.Metric` stays as it was: no value on non-empty input changed.
- The recording, `benchmark-v1.jsonl` and `world.json` are byte-identical (hashes in the validation log).
- The replay figures match the Phase 9 and 10 baseline:

  | Measure | Result |
  |---|---|
  | Planner | 94.2 % |
  | Resolution and abstention | 94.2 % |
  | Claims VERIFIED | 90.1 % (219 of 243) |
  | Replay refused | 0 |

## 4. Review
- **Wave 3** (`review-report.md`): REQUEST_CHANGES, with F1 (major) and m1 to m5.
- **Wave 4** (`review-report-2.md`): APPROVE. All six findings are CLOSED. For F1 (b), the exact input given was partly refuted, and a close variant was reproduced and fixed.
- **New minors from the re-review, carried to Phase 13 by name** (T8: two rounds used, no new round started):

  | ID | Owner | Tier | Finding | Fix to carry |
  |---|---|---|---|---|
  | N1 | service-engineer | 2 | The late-expiry 408 is sent with code `INVALID_REQUEST`, outside the S7 one-table rule; the generated status table omits 408 | Add a 408 `ErrorCode` (retryable) |
  | N2 | service-engineer | 2 | An over-limit chunked POST, or a non-POST body with a huge declared length, is now read for the whole deadline before a close, instead of getting 413 after `max + 1` bytes; a README sentence overstates this | Reply 413 with `Connection: close` under the armed deadline; correct the README |
  | N3 | spark-engineer | 3 | The README names `type=` as a vanishing partition directory; it should name `window`, `scope`, `summaryType` and `stage` | Correct the wording |

## 5. Residual risks
- **For the human to confirm (T5, A8):** `tests/adversarial/ReorderedAuthorsSpec.scala` RO-5 and RO-6 pin current ER behaviour.
  - A DBLP work and an OpenAlex work with the same title and year but reversed author order are ACCEPTED (score 0.9866) under er-policy-v1 and v2.
  - The risk is that two distinct works with the same title and year by the same authors would be merged.
  - It cannot be changed in this course, because entity resolution is frozen (A8).
- **D4 known limit:** more concurrent stalled connections than the front pool's width (106 with defaults) can still delay callers until their deadlines pass. A connection limit belongs to API Gateway or the load balancer, as stated in the services README.
- **D3 consequence:** a vector store loaded before template versions existed now gives an empty semantic context until it is reloaded. This is counted in the answer's limits note and stated in the rag README.
- **Untested end to end:**
  - Real Spark output feeding a real storage load is tested in two halves only, because of T4.
  - The 408 path is tested only in `ReadTimeoutSpec`.
- **Shown red only by argument:** the m3 test. The F1 drain-on-close reasoning, by contrast, is now backed by red runs.
- **Known items, unchanged and not new findings:**
  - Phase 9 R1 to R4, finding 5, finding 6, H11 and the "Dacheng Tao" split;
  - Phase 10 HD-M5, HD-m3, G3 to G6 and G10;
  - the Phase 6 to 8 carries;
  - the guard's known limits.
- **Authorization** is not implemented in the service. It is delegated to API Gateway and IAM (G10).

## 6. AWS tests left for Phase 14 (T6)
No agent made an AWS, Anthropic or Voyage call.

**The only AWS-tagged suite:**
- `AwsStoresContractSuite` in `modules/storage/src/test/scala/org/scholarchain/storage/StoresContractSuites.scala`, with tag `AwsIntegration`.
- It writes a handful of `it-` items and removes only those, so it needs write access. The human runs it in a separate terminal, after the Phase 14 apply:

```text
SCHOLARCHAIN_AWS_IT=1 AWS_PROFILE=<profile chosen by the human> sbt storageAwsIt
```

**Also open for Phase 14 (known):**
- the live Neptune check of the openCypher templates;
- live S3 Vectors throttling;
- the API Gateway caller-header mapping (G10).

## 7. Process record
- **Name differences between the prompt and the code** are in `orchestrator-notes.md`. In each case the code won.
- **Orchestrator error, corrected:** the rag-engineer brief quoted a replay baseline of 91.4 %. The accepted figure is 90.1 % (219 of 243). `prompt.md` itself gives no figure.
- **Rule breaks the agents reported themselves:**
  - service-engineer ran two overlapping `sbt check` runs in round 2. Neither is used as evidence.
  - Several agents left polling loops. The orchestrator stopped them, and none held java or wrote anything.
  - service-engineer's first round-1 check was killed by its own timeout.
  - test-engineer left helper scripts and an ANSI-stripped log copy outside the evidence: under `tests/target/` and `/tmp/p11clean.log`.
  - The final gate check ran alone.
- **Guard blocks:** several known false blocks (M1, X1, W4, K1, K2) hit read-only commands. None was worked around.
- **Ownership:** every change is inside its owner's paths. There is no change under `modules/entity-resolution/**`, `modules/hadoop/**`, `infra/`, `prompts/` or any constitutional file. No library was added, and nothing was committed.
- **Untracked folders:** `docs/agent-runs/phase-13/` to `phase-17/` appeared or were present during the phase. They are the human's, and the orchestrator did not touch them.
- **Kept, unchanged:** `modules/spark/target/w3-r4` and the other G9 folders.

## 8. Evidence
| What | File |
|---|---|
| Work order and coverage map | `prompt.md`, `coverage-map.md` |
| Orchestrator notes | `orchestrator-notes.md` |
| Agent reports | `agent-report-test-engineer-w0.md`, `-w1.md`, `-w2.md`, `-w4.md`; `agent-report-domain-engineer-w2.md`; `agent-report-service-engineer-w2.md`, `-w4.md`; `agent-report-rag-engineer-w2.md`; `agent-report-spark-engineer-w2.md`, `-w4.md` |
| Reviews | `review-report.md`, `review-report-2.md` |
| Repair records | `repair-01.md`, `repair-02.md` |
| Diffs against `263e5a7` | `diff-core.patch`, `diff-rag.patch`, `diff-services.patch`, `diff-spark.patch`, `diff-tests.patch` (new files as diffs from `/dev/null`) |
| Logs | `logs/phase-11-validation.log` (the final check, `git status --short`, T10 counts, hashes), `logs/w1-check.log` (wave-1 red), `logs/r1-te-check.log`, `logs/r2-te-check.log` |
