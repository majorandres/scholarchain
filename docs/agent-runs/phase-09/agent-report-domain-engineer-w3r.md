**Diagnosis (defect 1, in my words).** `llm.runtimeMaxOutputTokens` is the `max_tokens` of one call, and adaptive thinking counts against it. The SDK client keeps only text blocks, so thinking is invisible, but the recording shows its cost. Six recorded replies stopped at `stop=max_tokens` with exactly 2048 output tokens. Benchmark b22's retry used 2048 tokens for only 27 characters of text. Several successful replies run at about 0.85 to 1.0 characters per token, against about 2.0 for the planner, so roughly half of their output is thinking. A long claim list needs about 1.7k to 2k text tokens by itself, so 2048 leaves no room for thinking.

`llm.maxTokensPerQuery` then turns one cut reply into a failure. The pre-call check estimates input only, and the post-call check discards any reply that pushes the total over the budget. Two cases from the logs:
- `docs/agent-runs/phase-09/logs/w3-ask.log`: ask #5 had planner 2,996 tokens plus attempt 1 (11,782 in, 2,048 out, `stop=max_tokens`), so 16,826 were used. The retry estimate was about 11.8k, which would reach about 28.6k, over 20,000. Line 92 shows `attempt 2: in=0 out=0 over-budget`. Asks #8 and #9 (lines 176-177, 200-201) behave the same way.
- Benchmark b28 (from rag-engineer's diagnosis): the total reached 11,490 after attempt 1. The retry was a valid reply (6,483 in, 2,045 out), but it took the total to 20,018, so a valid answer was discarded by 18 tokens.

With 8192 and 50000, the worst case I checked is ask #5 at about 43k, below 50,000. The bounded retry therefore always runs.

I did not open the benchmark log directly. The b22, b27, b28 and b47 figures come from rag-engineer's diagnosis, and I confirmed the `ask` figures and the 3 `max_tokens` lines in `w3-ask.log`. `w3-record-benchmark.log` has 6 `max_tokens` lines.

**Changed or new keys** (all in `modules/core/**`, accessed as `ScholarChainConfig` fields):

| Key | Default | Environment variable | Validation | Accessor |
|---|---|---|---|---|
| `llm.maxTokensPerQuery` | 50000 (was 20000) | `SCHOLARCHAIN_LLM_MAX_TOKENS_PER_QUERY` (unchanged) | positive (unchanged) | `cfg.llm.maxTokensPerQuery` |
| `llm.runtimeMaxOutputTokens` | 8192 (was 2048) | `SCHOLARCHAIN_LLM_RUNTIME_MAX_OUTPUT_TOKENS` (unchanged) | positive (unchanged) | `cfg.llm.runtimeMaxOutputTokens` |
| `rag.runtime.maxQuestionChars` | 2000 | `SCHOLARCHAIN_RAG_RUNTIME_MAX_QUESTION_CHARS` | positive Int; a non-number is rejected | `cfg.rag.runtime.maxQuestionChars` (Int) |
| `rag.runtime.sessionTtlSeconds` | 86400 | `SCHOLARCHAIN_RAG_RUNTIME_SESSION_TTL_SECONDS` | positive Long; a non-number is rejected | `cfg.rag.runtime.sessionTtlSeconds` (Long, like `RuntimeOptions`) |
| `rag.runtime.restrictSemanticToRun` | true | `SCHOLARCHAIN_RAG_RUNTIME_RESTRICT_SEMANTIC_TO_RUN` | strict: only the words `true` and `false`; `yes`, `on`, `1`, an empty value and `no` are rejected | `cfg.rag.runtime.restrictSemanticToRun` (Boolean) |

- Efforts are unchanged. I chose `rag.runtime.*` because the three options belong to the runtime workflow and sit beside `rag.limits` and `rag.ranking`.
- There is no upper bound on `sessionTtlSeconds`, because core has no precedent for one.
- The new type is `RagRuntimeConfig(maxQuestionChars: Int, sessionTtlSeconds: Long, restrictSemanticToRun: Boolean)`.
- `RagConfig` gained a fourth field, `runtime`. I found no construction of `RagConfig(` outside `modules/core/src/main`, and the full check compiled everything.
- The strict boolean parser is a private `strictBoolean` helper, because Typesafe `getBoolean` also accepts yes, no, on and off.
- The 2.12 subset is respected: only a case class and a private method were added.

**Red-run summary.**
- Run 1, with only the new default assertions in `Phase9Spec` (`modules/core/target/p9-w3r-red1.log`): `Failed: Total 26, Failed 1, Passed 25`. The failure was "K5: the runtime defaults load ..." at `Phase9Spec.scala:433`, which expected 50000 and got 20000.
- Run 2, with the three new `rag.runtime` tests added (`modules/core/target/p9-w3r-red2.log`): a compile error, `value runtime is not a member of RagConfig`, at `Phase9Spec.scala:541`.
- Both logs are concatenated in `modules/core/target/p9-w3r-red.log`. No mutation was left in the source; I wrote the tests first and then the change.

**Tests changed.** All are in `modules/core/src/test/scala/org/scholarchain/core/Phase9Spec.scala`:
- the K5 defaults assertions, now 50000 and 8192;
- "H3: the runtime options default to 2000, 86400 and true";
- "H3: every rag.runtime key has an environment override";
- "H3: the runtime integers are positive and the boolean is strictly true or false".

**sbt check.** `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt check`, log at `modules/core/target/p9-w3r-check.log`.
- It ended with `[success] Total time: 798 s`, and "Test marker updated after 9 passing test tasks".
- Passed totals, 0 failed and 0 errors in each: core 306 (1 ignored), 238, 212, 57, 275, 377, 201, 191, and 50 (1 ignored) for one project. I did not map each total to its project.
- The rag model-layer replay ran and passed. `BenchmarkSpec` had 14 passed, 0 failed. The recording replayed with `replay refused: 0`. It reported planner operation accuracy 94.2% (49/52), resolution and abstention 86.5% (45/52), and claims VERIFIED 87.0% (154/177).
- Those figures differ slightly from the H8 numbers of 84.6% and 86.5%. The new defaults change which recorded replies can succeed, as rag-engineer predicted for b28.
- `FixtureReplaySpec` had 10 passed.
- The recording file was not in `modules/rag/target`. `ls` found no `*.jsonl` there, so I did not confirm that the human's `recording-v1.jsonl` is in place; the replay ran and passed, so the recording was found wherever rag looks for it.
- The first `sbt check` attempt failed on `scalafmtCheck` for one file each in core and sparkAnalytics. I ran `core/scalafmt` and `core/Test/scalafmt` for core only. The next full check passed, including the spark check. I did not touch `modules/spark`.

**Contract changes.**
- `RagConfig` gained `runtime: RagRuntimeConfig`. Consumers: rag-engineer (reads `cfg.rag.runtime.*` and can then drop `RuntimeOptions`' hardcoded defaults) and service-engineer (uses it later through rag).
- Defaults changed: `llm.runtimeMaxOutputTokens` and `llm.maxTokensPerQuery`. Consumer: rag (`Synthesis`, `Planner`, `Audit`, `AskMain`).
- No record, wire format, stable ID or claim or evidence type changed, and `schemaVersion` stays 1 (H2).
- Frozen wire files are untouched.

**Stable ID formulas.** Unchanged.

**Configuration keys** (names only; I added the first three and changed the defaults of the last two):
- `rag.runtime.maxQuestionChars`
- `rag.runtime.sessionTtlSeconds`
- `rag.runtime.restrictSemanticToRun`
- `llm.runtimeMaxOutputTokens`
- `llm.maxTokensPerQuery`

**Files.** Paths relative to the repository root.
- Modified:
  - `modules/core/src/main/scala/org/scholarchain/core/Configuration.scala`
  - `modules/core/src/main/resources/scholarchain-defaults.conf`
  - `modules/core/src/main/resources/scholarchain.conf`
  - `modules/core/src/test/scala/org/scholarchain/core/Phase9Spec.scala`
- Created: `modules/core/target/p9-w3r-red.log`, `p9-w3r-red1.log`, `p9-w3r-red2.log` and `p9-w3r-check.log`, all under `modules/core/target/`.

STATUS: COMPLETE
OWNER: domain-engineer
WORK ORDER: Phase 9, wave 3R, domain-engineer. Part 1 is H9 defect 1: new defaults for `llm.runtimeMaxOutputTokens` and `llm.maxTokensPerQuery`. Part 2 is H3: the `rag.runtime.*` keys.
FILES CREATED: `modules/core/target/p9-w3r-red.log`, `modules/core/target/p9-w3r-red1.log`, `modules/core/target/p9-w3r-red2.log`, `modules/core/target/p9-w3r-check.log`
FILES MODIFIED: `modules/core/src/main/scala/org/scholarchain/core/Configuration.scala`, `modules/core/src/main/resources/scholarchain-defaults.conf`, `modules/core/src/main/resources/scholarchain.conf`, `modules/core/src/test/scala/org/scholarchain/core/Phase9Spec.scala`
COMMANDS RUN:
- `sbt "core/testOnly org.scholarchain.core.Phase9Spec"` twice, for the red runs.
- `sbt check`: the first attempt failed on scalafmt.
- `sbt core/scalafmt core/Test/scalafmt`.
- `sbt check`: the second attempt ended with `[success]`.
- Read-only grep, sed and tail commands.
TEST RESULTS: Red runs as above. The final `sbt check` ended with `[success]` and no failures. The core `Phase9Spec` red-run counts are in the red-run summary.
VALIDATION RESULTS: `sbt check` observed passing after the last source change, and the test marker was updated by sbt, not by me. The rag model-layer replay ran with `replay refused: 0`.
ASSUMPTIONS:
- No upper bound on `sessionTtlSeconds`, because core has no precedent.
- `sessionTtlSeconds` is a Long to match `RuntimeOptions`.
- Strict boolean means only the words `true` and `false`, in lower case.
RISKS:
- The replay accuracy figures changed with the new defaults. This is expected, and rag-engineer's prompt v2 will make the recording stale anyway.
- `RuntimeOptions` in rag still holds hardcoded values until rag-engineer reads the new keys.
- I could not confirm the recording file's location (see the check section above).
MANUAL ACTION REQUIRED: None.
BLOCKED-ON OWNER: None.
BLOCKED-ON EVIDENCE: None. No test outside `modules/core` broke.
NEXT GATE: rag-engineer's wave 3R fix run, which reads `cfg.rag.runtime.*`. Then test-engineer's Q15 suite, then the orchestrator's gate `sbt check`.
