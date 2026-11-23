# test-engineer, wave 1 — report (saved verbatim by the orchestrator)

STATUS: BLOCKED-ON
OWNER: test-engineer
WORK ORDER: Phase 11, wave 1 (nine new test files under tests/**, then one full `sbt check`)

FILES CREATED
- /home/majorandres/scholarchain/tests/adversarial/ConfigOmissionSpec.scala
- /home/majorandres/scholarchain/tests/adversarial/CompressedInputSpec.scala
- /home/majorandres/scholarchain/tests/integration/SlowClientSpec.scala
- /home/majorandres/scholarchain/tests/adversarial/MissingMetadataRuntimeSpec.scala
- /home/majorandres/scholarchain/tests/adversarial/StaleVectorSpec.scala
- /home/majorandres/scholarchain/tests/adversarial/ReorderedAuthorsSpec.scala
- /home/majorandres/scholarchain/tests/integration/KnownGraphReadSpec.scala
- /home/majorandres/scholarchain/tests/adversarial/UnicodeQuestionSpec.scala
- /home/majorandres/scholarchain/tests/integration/LogRedactionHttpSpec.scala

FILES MODIFIED: none. I did not touch ServiceFx, any module test tree, production code, build files or the marker.

OUTPUTS (logs, not deliverables)
- /home/majorandres/scholarchain/tests/target/p11-w1-check.log (the full `sbt check`, raw)
- /home/majorandres/scholarchain/tests/target/p11-w1-check-clean.log (the same without colour codes)
- /home/majorandres/scholarchain/tests/target/p11-w1-config.log, p11-w1-compressed.log, p11-w1-batch2.log, p11-w1-batch3.log, p11-w1-batch4.log, p11-w1-compile.log and p11-w1-fmt.log (focused runs while writing)

COMMANDS RUN
- `pgrep -af java`: no sbt was running before any sbt start.
- `sbt -batch "integrationTests/testOnly ..."` several times for focused runs, and `sbt -batch integrationTests/Test/compile`.
- `sbt -batch "integrationTests/scalafmt" "integrationTests/Test/scalafmt"`. It reformatted only my nine files. `git status` afterwards showed only my nine untracked files outside docs/agent-runs.
- `sbt -batch check`, run alone, output redirected to tests/target/p11-w1-check.log. It took 897 s and ended `[error] (integrationTests / Test / test) sbt.TestsFailedException`.
- Read-only `grep`, `sed`, `git status`, `bc` and `paste` on the logs.
- The guard blocked three read-only commands that I had written as compound shell or awk commands (K2 "set without arguments", X1 "variable as command word", X1 again). I did not work around them. I re-read the logs with plainer commands.
- I did not run: `contractTests` and `markTestRun`. The check aborted at the `integrationTests` test failure, so they never ran.

TEST RESULTS (final `sbt check` log)
| sbt task | passed | failed | ignored |
|---|---|---|---|
| core (Scala 3) | 343 | 0 | 0 |
| entityResolutionKeys | 57 | 0 | 0 |
| entityResolution | 212 | 0 | 0 |
| storage | 372 | 0 | 1 (the AWS-tagged suite) |
| rag | 430 | 0 | 0 |
| services | 96 | 0 | 0 |
| hadoop | 201 | 0 | 0 |
| sparkAnalytics (runs core 2.12 as well) | 482 | 0 | 0 |
| integrationTests | 367 | 8 | 0 (375 total) |
| contractTests | not run | | |

- sparkAnalytics: 482 passed, of which 139 are spark and 343 are core cross-built. I matched the per-project totals by summing the "Test run ... finished" lines per package.
- Check result: `sbt check` FAILED. The final line is `[error] (integrationTests / Test / test) sbt.TestsFailedException`. Every failed test is one of my new tests. All earlier tests pass.

New tests per file, from the log:
| file | tests | failed |
|---|---|---|
| ConfigOmissionSpec | 9 | 2 |
| CompressedInputSpec | 13 | 0 |
| SlowClientSpec | 4 | 3 |
| MissingMetadataRuntimeSpec | 6 | 0 |
| StaleVectorSpec | 6 | 3 |
| ReorderedAuthorsSpec | 7 | 0 |
| KnownGraphReadSpec | 18 | 0 |
| UnicodeQuestionSpec | 9 | 0 |
| LogRedactionHttpSpec | 7 | 0 |
| Total | 79 | 8 |

VALIDATION RESULTS
- Compile and scalafmt: both clean.
- T9: I did not touch `recording-v1.jsonl`, `benchmark-v1.jsonl` or `world.json`. I made no new recording and no AWS, Anthropic or Voyage call. All network traffic was to 127.0.0.1. Fake keys are named FAKE, for example `sk-SENTINEL-config-FAKE` and `sk-ant-SENTINEL-log-FAKE-91acd3f7`.
- Time bound of SlowClientSpec: the whole file took 49.9 s while red. Every socket has a connect timeout and a read timeout of about 300 ms, every client call has a 5 s timeout, all sockets close in a `finally` before the server stops, and munit caps the file at 90 s.
- Test hook: the SubagentStop hook should now refuse my stop. I have not seen its message, so I cannot quote it. This is the expected T5 outcome.

ASSUMPTIONS
- "The configured embedding model" for the stale-vector test is the model version of the question's own embedding result (`world.embedder.embed(...).modelVersion`). The fixture vectors carry another recording's run ID, so the test gives every hit the served run ID inside a wrapper store. That way the hits are "vectors of the served run" under `restrictSemanticToRun=true`, the config default.
- In the missing-metadata test, a missing profile is allowed to change metric facts only. The non-metric facts (coauthor edges, path hops, teams) must stay equal to the run with profiles.
- For zero-width characters, a bidi override and an empty name, plan validation may answer NO_VALID_PLAN instead of RESEARCHER_NOT_FOUND. A control character in a name is refused by plan validation, not looked up. Cyrillic and zero-width characters inside a name must give RESEARCHER_NOT_FOUND exactly, and they do.

RISKS
- ReorderedAuthorsSpec RO-5 and RO-6 assert the CURRENT entity-resolution behaviour (decision A8, no change possible). Two works with the same title and year and reversed authors score 0.9866 and are ACCEPTED on the probabilistic path under both er-policy-v1 and v2. First-author equality flips to 0, and author-set Jaccard and author-count equality stay 1. A different title with reversed authors is never accepted. I list this as a known limit in the residual-risk section below.
- StaleVectorSpec STALE-0 and STALE-2 pass. STALE-2 is a control: a stale hit never verifies a typed claim, because semantic evidence never proves one. The stale-context defect is on the retrieval side only.
- The slow-client root cause is the JDK `HttpServer` default with no read timeout (`sun.net.httpserver.maxReqTime` unset). I did not verify that setting. I only observed the symptom.

MANUAL ACTION REQUIRED: none from the human in this wave. The orchestrator routes the four defect groups below.

BLOCKED-ON OWNER: domain-engineer (D1, D2), rag-engineer (D3), service-engineer (D4), routed through the orchestrator

BLOCKED-ON EVIDENCE: see "Defects" below. `sbt check` is red only because of those 8 tests. The failing tests stay in place with no `ignore`, `pending`, `assume`, `.fail` or tag.

NEXT GATE: wave 2. Each owner fixes only their findings and runs `sbt check`. test-engineer then reruns `sbt check` and records the counts.

Counts (as observed in the final `sbt check` log)
- New tests: 79 added, 71 passed, 8 failed, 0 skipped.
- Failed tests by suite: StaleVectorSpec 3, ConfigOmissionSpec 2, SlowClientSpec 3.

Defects
D1. ConfigOmissionSpec "CFG-1 a blank or whitespace-only value is never accepted for a required variable"
- Input: `SCHOLARCHAIN_ANTHROPIC_SECRET_ID` or `SCHOLARCHAIN_VOYAGE_SECRET_ID` set to "", " ", "   ", a tab, or " \t " (10 cases: 5 for each variable). The other 15 variables correctly refuse blanks.
- Expected: `ConfigLoader.load` returns Left.
- Actual: Right. The provider is anthropic or voyage and the secret ID is blank, so the service would start with an empty secret ID.
- Production code: modules/core/src/main/scala/org/scholarchain/core/Configuration.scala, lines 1079 and 1139. The checks `anthropicSecretId.isEmpty` and `voyageSecretId.isEmpty` test the Option, and `opt` (line 672) returns `Some("")`. The fix is `Checks.nonEmpty`, trimmed.
- Owner: domain-engineer.
- Related WEAK W1 (core `ConfigSpec` hard-coded variable list): now mitigated by this test.

D2. ConfigOmissionSpec "CFG-3 a secret-looking value is never echoed in a refusal message"
- Input: `SCHOLARCHAIN_SERVICES_AUTH_MODE=sk-SENTINEL-config-FAKE`, also with leading or trailing spaces and with an embedded newline.
- Expected: the Left message holds no value.
- Actual: `services.auth.mode must be one of gateway, local, was sk-SENTINEL-config-FAKE`. The same echo exists in the enum helper `provider(...)` and in other `... was <value>` messages.
- Production code: Configuration.scala:689 (the enum helper). The same pattern is in strictBoolean (line 681) and the "was" messages from line 983 on. The numeric "was" messages echo parsed numbers, not raw strings.
- Severity: minor. An operator who puts a secret in the wrong variable would see it in the startup output and logs. The services entry point does print these messages (ServiceMain `Safe.text`).
- Owner: domain-engineer.

D3. StaleVectorSpec, three tests: "STALE-1 hits of another embedding model are excluded or labelled stale", "STALE-1 hits of an old template version are excluded or labelled stale", and "STALE-3 the current hits next to a stale one are kept"
- Input: vector hits of the served run whose `embeddingModel` is `old-embedding-model@512:float32:v0` and/or whose `templateVersion` is `researcher-profile@0`. The question is b37 and the retriever has `restrictToRun=true`.
- Expected: the hit is excluded from the semantic context, or the context and the evidence item are explicitly labelled stale.
- Actual: the entry is shown as a normal hit. The rendered context contains no "stale" label and the SEMANTIC evidence item text has none. The failure says: `topic-institution-summary:openalex:TFX01:all (model old-embedding-model@512:float32:v0, template topic-institution-summary@1) is shown in the context as a normal hit`. A stale-model similarity is presented as current context.
- Production code: modules/rag/src/main/scala/org/scholarchain/rag/SemanticStage.scala, `SemanticRetrieval.retrieve` (lines 86 to 120). It filters only by `runId`, not by model or template, and builds the context with `SemanticContextBuilder.build`. The evidence draft facts (`drafts`, same file) carry no model or template field.
- Severity: major. Retrieved text is ranked by a vector from another embedding space and presented without a mark.
- Owner: rag-engineer.
- STALE-0 (control), STALE-2 (stale hit never verifies a typed claim), and the no-metadata case pass.

D4. SlowClientSpec, three tests: "SLOW-1 stalled request bodies do not take the service away from other callers", "SLOW-2 a stalled body does not stay open forever: the server answers or closes it", and "SLOW-3 many connections with an unfinished header do not block a normal call"
- SLOW-1 input: 11 raw sockets (query + evidence + graph threads + 1) each send `POST /v1/query` with `Content-Length: 100`, then 11 body bytes, then stall.
- SLOW-1 actual: `GET /healthz` on a normal client times out (5 s per attempt, retried for 15 s). The server closed or answered 0 of the 11 sockets.
- SLOW-2: one stalled body is neither answered nor closed after 20 s.
- SLOW-3: 40 sockets that sent half a header, then stalled, also make `GET /healthz` time out for 10 s. This is a slowloris form of the same defect.
- Expected: either the service keeps answering other callers, or the server closes stalled sockets (a configured read timeout).
- Production code: modules/services/src/main/scala/org/scholarchain/services/HttpLayer.scala. `ApiServer.start` (line 293) uses `HttpServer.create` with no read timeout. `readBody` (line 393) calls `ex.getRequestBody.readNBytes(max + 1)` on a front pool of `query.threads + evidence.threads + graph.threads` (10 with the defaults). Stalled bodies or headers hold all 10 threads, so a denial of service follows. The cause of the half-header case is the JDK server's executor threads; I did not verify the mechanism in the JDK.
- Fix direction: a read timeout taken from `ServicesConfig`, never a constant.
- Severity: major (availability).
- Owner: service-engineer. The config key may need domain-engineer for `ServicesConfig`.
- SLOW-4 (a body cut short, then the socket closed) passes.

Coverage update (final verdict per new row)
- Row 1b (truncated or corrupt gz and bz2): COVERED, 13 tests. Every damaged case fails the job loudly (EOFException, "not a gzip file", CRC failure, "unexpected end of stream"). No quiet partial success was observed. The test would fail on a success with fewer works and no truncation signal.
- Row 2b (runtime Unicode): COVERED, 9 tests. NFD and NFC resolve alike, case and spacing do not matter, and Cyrillic, Greek, zero-width and bidi names never resolve to the Latin researcher.
- Row 4b (reordered authors): COVERED, 7 tests. (i) Hadoop: same pairs by name, canonical, no self-pair, positions travel with their mention, and one key twice gives one work with the later mdate winning. (ii) ER current behaviour pinned as a known limit under A8.
- Rows 7d and 8 (known graph, read side): COVERED, 18 tests. All hand-computed answers hold: distinct degree, components and sizes, shortest paths of 4, 3, 2, 1 hops and NO_PATH, bridge edge A4-B1, participation 0.375 and 0.4444, coreness 3, 2, 1, 0, empty windows, and paging.
- Row 10b (missing profile, topic, institution): COVERED, 6 tests. No exception, no dropped coauthor or hop, no invented name, and a typed abstention for topic and institution questions with no data.
- Row 11c (stale vectors, read side): DEFECT-EXPOSED (D3).
- Row 19e (stalled client): DEFECT-EXPOSED (D4).
- Row 20 (log redaction, hostile headers): COVERED, 7 tests. A key-shaped string, the question text, a hostile `X-Request-Id` (lone CR, lone LF, obs-fold, forged JSON, oversized, NUL, non-ASCII), a hostile `Idempotency-Key` and a hostile path are never logged raw. No log line holds CR or LF. The test would fail if a log line carried any of them.
- Row 21 (configuration omissions): DEFECT-EXPOSED (D1 blank secret IDs, D2 echoed value). The other checks pass: removing each of the 17 variables is refused with a key name or leaves a non-blank default, and the services entry point exits 2 with no value in its output.

Residual risk
- Known limit under A8, for the final report: a work pair with the same title and year and reversed author order is ACCEPTED (score 0.9866) by both policies. This is not fixable here.
- W2 (no Spark job is run on empty input) is untouched. It stays routed to spark-engineer and cannot be tested from tests/** (T4).
- `contractTests` and `markTestRun` have not run in this check, because the check aborted at the `integrationTests` task. They run once the 8 failures are fixed.
- D4: SlowClientSpec costs about 50 s of wall time while red. It should take under 10 s once fixed.
- The AWS-tagged suite (`AwsStoresContractSuite`) remains the 1 ignored test in storage and is left for Phase 14.
- The test marker `.claude/.last-test-run` is untouched, and no commit, push or tag was made.
