# Phase 09: stop report before wave 3 (orchestrator, 2026-11-21)

**STATUS: stopped at the human gate before wave 3, as ordered.** Waves 0, 1 and 2 are complete. Each `sbt check` gate is green. No commit, no AWS call, and no Anthropic or Voyage call was made by any agent or by me.

## What ran

| Wave | Agent | Result | Gate |
|---|---|---|---|
| Reconcile | orchestrator | K1 to K8 hold against the code. D1 to D24 are listed in `orchestrator-notes.md`; none changes a decision in `prompt.md`. | — |
| 0 | domain-engineer | The 11 operations (K1), the 4 verdicts (K2), IDENTITY and SEMANTIC (K3), typed claims, several plans and windows per answer, abstention and candidate records, truncation note, the configuration (K5, `rag.limits`, `rag.ranking.bridgeMetric`). K6: `Hashing.normalizeKey`. | `logs/w0-domain-check.log`, green |
| 0 | spark-engineer | `nameKey` and `baseNameKey` on `Researcher` and `AuthorMention` (D17). r4 rerun in place after renaming the Phase 7 export aside (D8): 1048 of 1052 files byte-identical. | `logs/w0-spark-check.log`, green |
| 0 | build-engineer | `anthropic-java` and `anthropic-java-bedrock` 3.8.0 on `rag`. AWS SDK still 2.59.0 only. `services/assembly` builds. | **wave-0 gate** `logs/w0-gate-check.log`, 798 s, 0 failures |
| 1 | storage-engineer | 14 `GraphReader` reads, 59 constant templates, the Neptune timeout, both fakes, and a read-only r4 smoke ("wei wang" gives 134 homonyms; `w3-fake-r1` unchanged). | **wave-1 gate** `logs/w1-check.log`, 798 s, 0 failures |
| 2 | rag-engineer | The ten stages, `Runtime.answer`, the Anthropic and Bedrock adapters, prompts and schemas, the deterministic verifier, the audit, `AskMain`, `benchmark-v1` (52 questions). Graph layer 52 of 52 questions, 123 of 123 values. Semantic recall@1 90 %, recall@3 100 %. Model layer skipped until your recording. | **wave-2 gate** `logs/w2-check.log`, 836 s, 0 failures, 1 skipped (the replay) |

**Red checks and repairs.**
- **Within the rule:** spark-engineer's first `sbt check` stopped at `scalafmtCheck` after 4 s. The owner fixed it with scalafmt, and the next check was green: 1 fix of the 2 allowed.
- **Not a red result:** domain-engineer stopped one of its own runs with a `timeout 590` wrapper, discarded it, and reran without the wrapper.
- **Packaging, not a gate:** build-engineer's first `services/assembly` failed on a merge conflict and was fixed before its gate.

No gate needed a repair round, and no review has run yet. The wave-4 review comes after wave 3.

Evidence: the five agent reports (verbatim), `orchestrator-notes.md`, `logs/` (every gate, every red run, the r4 rerun and comparison, the r4 smoke, `phase-09-validation.log`, `git-status-after-w2.txt`), the diffs `diff-{core,spark,storage,rag,prompts,build,tests}.patch` against HEAD `0888372`, and `benchmark-frozen-w2/` (the expectations, written at 17:17 and 17:19, before any prompt or rag code).

## Wave 3: your commands

Run them in a plain shell (not this session), from the repository root, with a fresh `sbt` (not `--client`). Paste each key only at the hidden `read -rs` prompt: never into a file, a command line or this session. Read nothing but the printed summaries back into the session.

### 1. Set up the shell (once)

```bash
cd /home/majorandres/scholarchain
export XDG_RUNTIME_DIR=/tmp/sbt-run-$(id -u)
mkdir -p "$XDG_RUNTIME_DIR"
```

### 2. `record-benchmark`: fixture fakes, needs only `ANTHROPIC_API_KEY`

```bash
read -rs ANTHROPIC_API_KEY && export ANTHROPIC_API_KEY
sbt "rag/runMain org.scholarchain.rag.AskMain record-benchmark --out modules/rag/src/test/resources/benchmark/recording-v1.jsonl --price-in 0.10 --price-out 0.50" 2>&1 | tee modules/rag/target/w3-record-benchmark.log
```

- **Recording file:** it must be `modules/rag/src/test/resources/benchmark/recording-v1.jsonl`. The replay test looks for that path, and the command refuses to overwrite an existing file.
- **Calls:** 52 questions, two model calls each (planner and synthesis), plus at most `llm.maxStructuredRetries = 1` retry per call.
- **Model and price:** `claude-haiku-5-5` at $0.10 and $0.50 per million input and output tokens. Q9's figure is confirmed by the bundled Claude API reference, cached 2026-11-03.
- **Cost bound:** `llm.maxTokensPerQuery = 20000` caps each question, so the hard ceiling is 1.04 M tokens, at most $0.52 even if every token were output. The estimate is a few cents; the log prints the real tokens and cost.
- **What to watch in the log:**
  - `stopReason=max_tokens` (D23: adaptive thinking counts against `llm.runtimeMaxOutputTokens = 2048`);
  - `MODEL_FAILURE` with a status code, which would also show whether the live API accepts the three schemas (unverified so far).

Then run the replay test. Its model-layer test must now pass, not be skipped:

```bash
sbt "rag/testOnly org.scholarchain.rag.BenchmarkSpec" 2>&1 | tee modules/rag/target/w3-replay-test.log
```

Or run the replay summary without the test framework:

```bash
sbt "rag/runMain org.scholarchain.rag.AskMain replay-benchmark --in modules/rag/src/test/resources/benchmark/recording-v1.jsonl"
```

### 3. `ask` on 10 questions: r4 run, needs both keys

- **Stores:** the graph, tables and objects come from `modules/storage/target/w3-fake-r1`; vectors and semantic text from `modules/rag/target/w3-store`. Both are opened read-only. Audit records go to `modules/rag/target/ask-audit` (K8).
- **Heap (`-J-Xmx9g`):** my addition (D20). `rag/runMain` runs inside the sbt JVM, whose default heap is 1 GiB, and storage's smoke of the same graph needed 9 GiB. Nobody has run `ask` yet, so this setting is unverified.
- **Timing:** the file-backed graph runs without the Neptune timeout (D18) and streams CSV, so expect one to a few minutes per question.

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
  2>&1 | tee modules/rag/target/w3-ask.log
unset ANTHROPIC_API_KEY VOYAGE_API_KEY
```

- **If sbt rejects the escaped quotes:** run the ten commands one at a time, each as `sbt -J-Xmx9g "rag/runMain ... ask --question \"...\""`.
- **Expected:** "Wei Wang" abstains as AMBIGUOUS_RESEARCHER ("more than 5"); "Wei Wang 0115" resolves to `dblp:homepages/35/7092-0115`.
- **Cost bound:** at most 200,000 tokens, which is $0.10 or less, plus ten Voyage query embeddings.
- **Exit codes:** 0 done (an abstention is an answer); 1 failure; 2 usage, configuration or key problem, or a file that must not be overwritten.

### 4. Then, in the next orchestrator session

- **Record the outputs:** `w3-record-benchmark.log`, `w3-replay-test.log` and `w3-ask.log`, with tokens, latency and verification statuses. Keys and reasoning text are never printed.
- **test-engineer:** run the Q15 suite in `tests/**` (wave 3, not started here).
- **Full `sbt check`:** the replay test must pass.
- **Wave 4:** `sbt check`, then the code-reviewer pass, saved as `review-report.md`.

## Decisions waiting on you

1. **D6.** `rag.ranking.bridgeMetric = externalCommunitiesTouched`, PROVISIONAL, and the PROVISIONAL `rag.limits` defaults.
2. **Core schema version.** domain-engineer kept `schemaVersion = 1` for the changed `EvidenceBundle`, `AnswerClaim` and `AnswerResponse`. Core has one global record version, and no stored data uses these records. Bumping would be a build-wide change.
3. **D21.** `RuntimeOptions(maxQuestionChars = 2000, sessionTtlSeconds = 86400, restrictSemanticToRun = true)` are code parameters, not configuration. Do you want configuration keys (domain-engineer), or are they fine for the review?
4. **D18.** `ask` opens the file-backed graph without the 10 s timeout. The timeout lives on the Neptune adapter and is tested in the runtime.
5. **D8.** The r4 run root now holds `export.phase7/` and `load-manifest.phase7.json` beside the new export: 2.5 GB more, recoverable by renaming back. Keep both until the Phase 9 gate, with `w3-r4`, `w3-fake-r1` and `w3-store` (K8).
6. **Review points already known** (`orchestrator-notes.md`):
   - the license and notice merge is first-wins (build);
   - `baseNameKey` also cuts a non-DBLP trailing four-digit number;
   - the `.crc` renames;
   - port types live in storage;
   - the audit record is defined in rag (D10);
   - `PROFILE` is unused (D5);
   - prompts load by path (D22);
   - an unresolved `sc-mention` cannot be a candidate (D24);
   - M_r is not team size (D19, enforced by the verifier).

## Observations about this run

- **Guard blocks:** the guard refused 5 of my own commands, all documented false blocks: a `.*` pattern, the word `export` inside a grep pattern, two log copies (a variable target, then relative targets), and one heredoc append whose body held backticks. A sixth came at the very end: a `find -newer` that named the test marker (M1, the same lexical block Phase 8 recorded); the marker was neither read nor written. Each was redone with the guard's stated alternative.
- **Leftover processes:** build-engineer left two read-only `tail -f` watchers, which I stopped through the harness.
- **Stop hook:** the main-thread Stop hook refused one turn end while rag-engineer's own `sbt check` was running. I did not start a second sbt, and its check then updated the marker.
- **New untracked directory:** `docs/agent-runs/phase-10/` appeared during the run. It is yours, and I left it untouched.
