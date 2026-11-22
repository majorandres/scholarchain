# Phase 09: morning report after wave 3R (orchestrator, 2026-11-21 night)

**STATUS: stopped at the human gate.** Wave 3R (one repair round for the three H8 defects, and H3) and test-engineer's Q15 suite are complete. The gate `sbt check` is green. No commit, no AWS call, and no Anthropic or Voyage call was made by any agent or by me. No agent ran `ask` or `record-benchmark`.

Every path below is relative to the repository root.

## What ran overnight

| Step | Who | Result | Check |
|---|---|---|---|
| Wave-3 evidence | orchestrator | Your four logs copied to `docs/agent-runs/phase-09/logs/` (scanned first: no key-shaped string, no thinking text). Per-question table and audit analysis in `orchestrator-notes.md`. | — |
| Baseline | orchestrator | `sbt check` with your `recording-v1.jsonl` in place: the replay passes inside the full check (94.2 %, 84.6 %, 86.5 %). | `logs/w3-baseline-check.log`, green |
| Diagnosis | rag-engineer (read-only) | Causes of the three defects, from your recording and the audit records. No core claim type and no storage read needed. | none (no edits) |
| Step 0 | rag-engineer | Five rag tests that pinned 2048 and 20000 now read the configuration, so the core change could not break them. | `logs/w3r-step0-check.log`, green |
| Defect 1, H3 | domain-engineer | `llm.runtimeMaxOutputTokens` 8192, `llm.maxTokensPerQuery` 50000; `rag.runtime.{maxQuestionChars 2000, sessionTtlSeconds 86400, restrictSemanticToRun true}` with environment overrides. | `logs/w3r-domain-check.log`, green (1 format fix) |
| H9 move | orchestrator, then rag-engineer | `recording-v1.jsonl` copied to `evidence/recording-v1-attempt1.jsonl` (sha256 `50634a07…`). The guard refused my `mv` (main-thread fence), so the owner moved it to `modules/rag/target/recording-v1-attempt1.jsonl`, sha256 unchanged. | — |
| Defects 1 to 3, H3 | rag-engineer | See below. | `logs/w3r-rag-check.log`, green |
| Q15 | test-engineer | 83 adversarial tests in `tests/adversarial/Q15*.scala`, all pass, no production defect. | `logs/w3-q15-check.log`, green |
| **Gate** | orchestrator | `sbt check` after every edit. | **`logs/w3r-gate-check.log`: `[success]` 795 s, completed 22:13, 0 failures, marker updated** |

**Gate totals:**
- 238 core; 306 storage (1 ignored); 212; 57; 325 rag (324 passed, 1 skipped: the model-layer replay, "skipped until recording-v1.jsonl exists", as H9 requires); 377 sparkAnalytics; 201; 274 integrationTests (+83 Q15); 50 contract tests (1 ignored).
- Graph layer: 52 of 52 questions, 123 of 123 values, 168 of 168 reference claims VERIFIED. It was 137: 31 stand-in claims are now typed and checked.
- Semantic recall@1 90 %, recall@3 100 %.

## The three defects (H8): cause and fix

1. **Output cap.**
   - **Cause:** adaptive thinking counts against `max_tokens`. Six recorded replies stopped at exactly 2048 tokens; b22's retry produced 27 characters of text in 2048 tokens.
   - **Second cause:** the per-question budget then refused or discarded the retry. In b28 a valid retry was discarded by 18 tokens (20,018 against 20,000).
   - **Fix:** the H9 values. The worst recorded case is now about 43k against 50k, so the bounded retry always runs.
   - **Test:** built from b28's token counts. It fails at the old values and answers at the new ones.
2. **Name resolution.**
   - **Cause:** "Radu Timofte" is one resolved researcher (`dblp:homepages/24/8616`) plus two unresolved `sc-mention:` vertices with the same name. The resolver counted 3, kept 1 candidate, and fell back to INSUFFICIENT_EVIDENCE. r4 has 51,427 such mention vertices.
   - **Fix:** three tiers (resolved, unresolved real, mention-only) plus a re-query when a full page holds mention vertices.
   - **The H9 rule, as implemented:**
     - one resolved researcher is chosen, and the unresolved matches are counted in a limits note and in the audit (`nameResolution`);
     - a real ambiguity abstains AMBIGUOUS_RESEARCHER with real candidates only;
     - mention-only abstains RESEARCHER_NOT_FOUND;
     - a name problem is never INSUFFICIENT_EVIDENCE.
   - **D24:** settled.
3. **Unverifiable claims.**
   - **Cause:** the "DESCRIPTIVE missing-field" verdicts were typed claims rejected by the core validator and then downgraded. Topic counts, edge weights, whole-path lengths, "no path" and absent metrics had no claim form the verifier could check. The wave-2 graph layer had masked this with DESCRIPTIVE stand-ins.
   - **Fix, with existing core types (no core change):**
     - METRIC `topicWorkCount`, `topicRank`, `jointPublicationCount`;
     - PATH_HOP `pathLength`, `noPathWithin`;
     - WINDOW for an absent metric;
     - COMMUNITY read from `neighbors`.
     The rules have verdict codes and a closed alias table.
   - **D25 tests:** these extra names can never verify as, or be reported as, P_r to W_r, and the reverse holds too.
   - **New prompt and schema:** `answer-synthesis@2` and `answer@2`. The v1 files are byte-identical and pinned in a test. The planner stays on v1.

## Your morning commands (re-recording, H10)

The v2 synthesis prompt and schema make the wave-3 recording stale. It is kept at `modules/rag/target/recording-v1-attempt1.jsonl` and in `docs/agent-runs/phase-09/evidence/`.

Run in a plain shell (not this session), from the repository root, with a fresh `sbt` (not `--client`). Paste each key only at the hidden `read -rs` prompt, never into a file, a command line or this session.

These are the same commands as `stop-report.md`, with three changes: the `chmod 700` line, `-J-Xmx9g` on `ask` (confirmed in wave 3), and new log names (`w3r-*`) so the wave-3 logs are kept. The output path, the flags and the 10 questions are unchanged.

### 1. Shell setup (once)

```bash
cd /home/majorandres/scholarchain
export XDG_RUNTIME_DIR=/tmp/sbt-run-$(id -u)
mkdir -p "$XDG_RUNTIME_DIR"
chmod 700 "$XDG_RUNTIME_DIR"
```

### 2. `record-benchmark`: fixture fakes, needs only `ANTHROPIC_API_KEY`

```bash
read -rs ANTHROPIC_API_KEY && export ANTHROPIC_API_KEY
sbt "rag/runMain org.scholarchain.rag.AskMain record-benchmark --out modules/rag/src/test/resources/benchmark/recording-v1.jsonl --price-in 0.10 --price-out 0.50" 2>&1 | tee modules/rag/target/w3r-record-benchmark.log
```

- **Recording file:** it must be `modules/rag/src/test/resources/benchmark/recording-v1.jsonl`. The replay test looks there, and the command refuses to overwrite an existing file. The path is empty now.
- **Cost:** 52 questions, two calls each, plus at most one retry per call, with `claude-haiku-5-5` at $0.10 and $0.50 per million input and output tokens (H1). The new ceiling is 50,000 tokens per question and 8,192 output tokens per call: at most $0.025 per question, **$1.30 for the whole run** (H9). Wave 3 used $0.0709.
- **What to watch:**
  - `stopReason=max_tokens`, which should now be rare;
  - the claim metric names the model chooses (`topicWorkCount`, `jointPublicationCount`, `pathLength`, `noPathWithin`);
  - `MODEL_FAILURE` with a status code.

Then the replay test. Its model-layer test must now run, not skip:

```bash
sbt "rag/testOnly org.scholarchain.rag.BenchmarkSpec" 2>&1 | tee modules/rag/target/w3r-replay-test.log
```

Or run the replay summary without the test framework:

```bash
sbt "rag/runMain org.scholarchain.rag.AskMain replay-benchmark --in modules/rag/src/test/resources/benchmark/recording-v1.jsonl"
```

### 3. `ask` on the same 10 questions: r4 run, needs both keys

- **Stores:** the graph from `modules/storage/target/w3-fake-r1` and vectors from `modules/rag/target/w3-store`, both read-only. Audit records go to `modules/rag/target/ask-audit`, appended to the wave-3 records, which stay.
- **Timing:** in wave 3 each question took 11 to 37 s.
- **Cost:** at most 10 × $0.025 = $0.25, plus ten Voyage query embeddings. Wave 3 used about $0.016.

```bash
read -rs VOYAGE_API_KEY && export VOYAGE_API_KEY
# ANTHROPIC_API_KEY is still exported from step 2; if this is a new shell, repeat its read line.
sbt -J-Xmx9g \
  "rag/runMain org.scholarchain.rag.AskMain ask --question \"Which researchers have the most distinct coauthors overall?\"" \
  "rag/runMain org.scholarchain.rag.AskMain ask --question \"Who are Radu Timofte's strongest coauthors?\"" \
  "rag/runMain org.scholarchain.rag.AskMain ask --question \"What is the shortest coauthorship path between Radu Timofte and Dacheng Tao?\"" \
  "rag/runMain org.scholarchain.rag.AskMain ask --question \"Who does Wei Wang coauthor with?\"" \
  "rag/runMain org.scholarchain.rag.AskMain ask --question \"Who are Wei Wang 0115's coauthors?\"" \
  "rag/runMain org.scholarchain.rag.AskMain ask --question \"Who works most on Adversarial Robustness in Machine Learning papers in 2024?\"" \
  "rag/runMain org.scholarchain.rag.AskMain ask --question \"Which researchers are affiliated with the University of Oxford?\"" \
  "rag/runMain org.scholarchain.rag.AskMain ask --question \"How did Dahua Lin's collaboration change between 2023 and 2024?\"" \
  "rag/runMain org.scholarchain.rag.AskMain ask --question \"Who are the top bridge researchers between communities?\"" \
  "rag/runMain org.scholarchain.rag.AskMain ask --question \"Which researchers work on graph neural networks?\"" \
  2>&1 | tee modules/rag/target/w3r-ask.log
unset ANTHROPIC_API_KEY VOYAGE_API_KEY
```

**Expected after the fixes (not verified, because no model call was made):**
- the two Radu Timofte questions now resolve to `dblp:homepages/24/8616` and say that 2 unresolved author mentions with that name are not counted;
- "Wei Wang" still abstains AMBIGUOUS_RESEARCHER;
- Wei Wang 0115, Dahua Lin and the bridge ranking no longer stop at `max_tokens`;
- the topic answers use `topicWorkCount` claims the verifier can check.
Only your run shows how well the model follows the v2 prompt.

**Exit codes:** 0 done (an abstention is an answer); 1 failure; 2 usage, configuration or key problem, or a file that must not be overwritten.

### 4. Then (wave 4, next orchestrator session)

Record the three `w3r-*` logs. Then a full `sbt check`, in which the replay must pass. Then the code-reviewer pass on the whole Phase 9 change, saved as `review-report.md`.

## Decisions waiting on you

1. **Planner prompt v2 (out of scope tonight).** rag-engineer proposed `query-planner.v2.md` for three misses:
   - b37 and b38: "papers on X" was planned as TOPIC_FILTER where SEMANTIC_EXPLANATION was expected;
   - b44: "the graph theory researcher" left the topic hint empty, so the resolver abstained.
   These are planner misses, not one of the three H8 defects, so I kept the planner on v1. Adding v2 now would be one more prompt change before your recording. After it, it would mean another recording.
2. **Answer-level status (#10).** Today it is the weakest of all claims, including removed ones (Q8). So an answer whose only kept claim is PARTIALLY_SUPPORTED reports UNSUPPORTED. A status over kept claims only would be a rag-only change, but it changes the API meaning. Unchanged until you decide.
3. **For the wave-4 review, unchanged tonight:**
   - **D25:** METRIC reused for values that are not collaboration metrics, behind a closed allowlist.
   - **Budget check:** the pre-call estimate does not reserve `maxOutputTokens`.
   - **`limitations` text:** the model's free text goes into the answer, and only items with digits are dropped (test-engineer's observation).
   - **IDENTITY claims for institutions:** they prove that the researcher is in the evidence, not the affiliation.
   - **WINDOW claims:** a WINDOW claim with a researcher ID now means "metric absent".
   - **Carried from the stop report:** the items under its "Decisions waiting on you", item 6.

## Process notes

- **Guard refusals of mine tonight:** one, the `mv` of the recording (W1, main-thread fence), routed to its owner and not worked around. The earlier refusals from waves 0 to 2 are listed in `stop-report.md`.
- **Agents' own deviations, self-reported:**
  - rag-engineer wrote two scratch scripts through `python3 -I -` and one unused scratch file under `modules/rag/target/` through a heredoc, instead of the Write tool;
  - one agent's `sed -i` was blocked and redone with Edit.
- **Two agents wrapped `sbt check` in `timeout 595`.** It was stopped and rerun without the wrapper. A full check takes about 800 s.
- **Main-thread Stop hook:** it refused five turn ends while an `sbt check` was running. I never started a second sbt.
- **Evidence in `docs/agent-runs/phase-09/`:**
  - agent reports: `agent-report-rag-engineer-w3r-diagnosis.md`, `-w3r-step0.md`, `-w3r.md`, `agent-report-domain-engineer-w3r.md`, `agent-report-test-engineer-w3.md`;
  - `orchestrator-notes.md`;
  - `logs/` (every check, red run and wave-3 log, plus `git-status-after-w3r.txt`);
  - `evidence/recording-v1-attempt1.jsonl`;
  - the seven `diff-*.patch` files against `0888372`.
