# Phase 09 — Human gate (2026-11-22)

**Decision: ACCEPTED after wave 4 and its repair round.** Phase 9 (the Graph-RAG runtime) passes the gate. The decisions are H1 to H16 in `decisions.md`. The accepted commit is stated at the end of this file and in `commit.txt`.

## What the human checked
- **The final gate:** `logs/w4-repair-gate-check.log` ends in `[success]` (821 s, completed 03:35), with "Test marker updated after 9 passing test tasks" and no failed suite. No file under `modules/`, `prompts/`, `tests/`, `build.sbt` or `project/` is newer than that log.
- **The review:** `review-report.md` ends in `VERDICT: APPROVE` after one repair round. The first verdict was REQUEST_CHANGES with two major findings, and both are fixed with tests shown failing first.
- **The recording:**
  - `modules/rag/src/test/resources/benchmark/recording-v1.jsonl` is the human's run of 2026-11-21 22:35. Its sha256 is `94a30fde…`, unchanged through wave 4.
  - `benchmark-v1.jsonl` and `world.json` match `benchmark-frozen-w2/SHA256SUMS`.
- **Entity resolution:** `logs/git-status-after-w4.txt` shows nothing under `modules/entity-resolution/**` (A8).
- **The H15 questions:** all three are answered in `final-report.md`.

## What is accepted
- **Code:**
  - `modules/rag/**`: the ten stages, `Runtime.answer`, the Anthropic and Bedrock adapters, the verifier with its claim forms, the audit, `AskMain`, `benchmark-v1` and the recording;
  - `modules/storage/**`: the Phase 9 graph reads, their Neptune templates and timeout, and both fakes;
  - `modules/core/**`: the answer, claim, abstention and candidate records, the `rag.*` and `llm.*` keys, and the H14 status rule;
  - `modules/spark/**`: `nameKey` and `baseNameKey` (D17). No metric definition changed;
  - `prompts/runtime/**` and `prompts/schemas/**`: the planner prompt v1, the synthesis prompt and answer schema v1 and v2, and the evidence-bundle and query-plan schemas;
  - `tests/adversarial/Q15*.scala`;
  - `build.sbt` and `project/Dependencies.scala` (`anthropic-java` and its Bedrock artifact, 3.8.0).
- **Results:**
  - **Graph layer:** 52 of 52 questions, 123 of 123 expected values, 168 of 168 reference claims verified.
  - **Semantic retrieval:** recall@1 90 %, recall@3 100 %.
  - **Model layer, replayed from the recording:**
    - planner operation 94.2 %;
    - resolution and abstention 94.2 %;
    - claims verified 90.1 %;
    - replay refused 0.
  - **`ask` on the r4 run:** 10 questions, 15 to 34 s each, with no output-cap stop.
- **Model spend:** about $0.19 in Phase 9, all from the human's runs with `claude-haiku-5-5`. No agent made an AWS, Anthropic or Voyage call.

## The orchestrator's three run decisions (H16)
All three are confirmed:
1. **Model notes:** they appear under a "not verified against the evidence" label, and any note that states a figure is dropped.
2. **The generic reason code** replaces a verdict's own reason only when it overturns a VERIFIED or PARTIALLY_SUPPORTED verdict.
3. **The figure check** exempts only quoted IDs and the DBLP homonym suffix on a name. Titles are checked.

## Dispositions
- **Carried to Phase 13 (rag-engineer, code only, no new recording):**
  - R1: true claims about DBLP-homonym researchers are removed;
  - R2: an ID-shaped token not in the evidence can hide a figure;
  - R3: a VERIFIED verdict beside an UNSUPPORTED claim status after a fallback;
  - R4: the wrong abstention reason past 10,000 name matches.
- **Known limits, not fixed:** these go into the Phase 9 limits of the README and the final report.
  - **Need a prompt or schema change and a new recording:**
    - affiliation claims check only the researcher (finding 6);
    - the three planner misses b37, b38 and b44 (H11).
  - **The budget check does not reserve the output cap (finding 5).** It stays as it is. With the 50,000 budget, the worst recorded question used about 43k. A reservation could turn recorded retries into abstentions.
  - **`sc-mention` IDs cannot be hop endpoints.** Core rejects them, so a true path through an unresolved author is removed rather than shown. That is the safe direction, so it stays.
  - **"Dacheng Tao" is one person split into two IDs upstream.** Entity resolution is out of scope (A8), and the runtime abstains correctly.
  - **The Neptune templates have never run on live Neptune.** That waits for Phase 14.
- **Rule breaks the agents reported themselves:**
  - shell or python file edits instead of Write/Edit;
  - one period of two concurrent `sbt check` runs (00:49 to 01:03);
  - leftover watchers.

  The two concurrent runs came before the final gate, and that gate ran alone. These breaks are recorded in `orchestrator-notes.md` and the review, and none changed a path outside its agent's ownership.

## Kept after the gate
Keep these until the Phase 10 gate, because Phase 10's optional human run uses the r4 stores (Phase 10 P8):
- `modules/spark/target/w3-r4` (with `export.phase7/` and `load-manifest.phase7.json`);
- `modules/storage/target/w3-fake-r1`;
- `modules/rag/target/w3-store`;
- `modules/rag/target/ask-audit`.

Deleting any of them is the human's action.

**Accepted commit (as recorded in commit.txt):** f71f9d840483a6cd2c1091b4ff5abdfbd7981342
