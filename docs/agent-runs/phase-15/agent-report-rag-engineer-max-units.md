STATUS: COMPLETE
OWNER: rag-engineer
WORK ORDER: Phase 15 vector budget: `--max-units N` on `EmbedMain run` (L4, 10,000 vectors in total)

FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/modules/rag/src/main/scala/org/scholarchain/rag/EmbedMain.scala
- /home/majorandres/scholarchain/modules/rag/src/test/scala/org/scholarchain/rag/EmbedMainSpec.scala (existing `run` calls gained the flag through a `runArgs` helper; 7 new tests)
- /home/majorandres/scholarchain/modules/rag/src/test/scala/org/scholarchain/rag/Phase13RagSpec.scala (two existing `run` calls gained `--max-units 100000`)
- /home/majorandres/scholarchain/modules/rag/README.md (usage line, a `--max-units` paragraph under "run", two sbt example commands)

COMMANDS RUN: `sbt fmt` (once, exit 0, [success]), then `sbt check` (once, alone, XDG_RUNTIME_DIR=/tmp/claude-1001, exit 0), plus grep, sed, git diff and git status for inspection. A first attempt to run both in one shell command was blocked by the guard (W4, the `$L` variable as a write target). It never ran, and I reran them with literal paths. No AWS calls. I did not touch the marker.

TEST RESULTS (summary lines only; full log at /tmp/claude-1001/-home-majorandres-scholarchain/5c180c2c-76a3-4704-9e91-a2e1e8e80fd9/scratchpad/rag-check.log):
- Test totals: "Passed: Total 360, Failed 0", 438 (Ignored 1), 212, 57, 458, 123, 534, 201 and 375, all with Failed 0 and Errors 0. A smaller project also reported "Total 50, Failed 0, Ignored 1". `EmbedMainSpec` finished "0 failed, 0 ignored, 29 total" in both of its two runs. Before this change it had 22 tests.
- "Test marker updated after 9 passing test tasks"
- "[success] Total time: 1087 s (0:18:07.0), completed Nov 25, 2026, 8:10:04 PM". Exit code 0.

VALIDATION RESULTS:
Where the cap is enforced:
- rag, `EmbedMain.scala`: `parseMaxUnits` is called in `run()` right after `parse`. It runs before `configFor`, `portFactory`, `storesFor`, `AwsClients.*` and `new CountingPort`. A missing or bad flag throws `Usage`, which prints the error and the usage text and returns exit 2. So a real (AWS) run without the flag fails closed before any AWS or Voyage client exists.
- rag, `runUnits`: passes `maxUnits = Some(n)` in `EmbedOptions`.
- storage, `EmbeddingQueue.processGroup` (per the storage report, I did not change it): trims the batch and stops the run before `pool.submit` and `port.embed`.

Tests that it stops before any Voyage call (all `EmbedMainSpec`, with `FakeEmbeddingPort.calls` and `.texts` counters and a port-factory counter):
- "L4: a real (AWS) run without --max-units fails closed, before any client or port": no `--fake-store`, env holds only the key. Exit 2, message "--max-units N is required", factory built 0 times, 0 port calls.
- "L4: a fake-store run without --max-units is refused too": same, and the store directory is never created.
- "L4: a negative, non-numeric, signed, empty, fractional, overflowing or repeated cap is refused": inputs `-1`, `abc`, `+5`, empty, ` 5`, `1.5`, `5k`, `2147483648`, `99999999999999999999`, and `--max-units` given twice. Each exits 2 with 0 factory builds and 0 calls.
- "L4: --max-units 0 makes zero Voyage calls, exits 0, and every unit is notReached": calls 0, texts 0, `notReached=40`, `maxUnits=0 notReached=40 unitCapOnly=true`, `stopReason=unit cap reached: maxUnits=0 ...`, "OK (exit 0)", nothing in the index.
- "L4: a cap below the input embeds exactly N, exits 0, ...": cap 7 gives texts == 7, `embedded=7 written=7 notReached=33`, `unitCapOnly=true`, exit 0.
- "L4: a cap at or above the input does not bind": cap 40 gives `unitCapOnly=false` and no `stopReason=` line.
- "L4: a capped run followed by a rerun resumes": the second run skips the first 10 units and embeds 10 new ones.

Decision on `--fake-store`: the flag is required everywhere. One code path is easier to test and cannot hide a missing flag behind the fake path. The flag has no environment variable. The cost is that every existing `run` test now passes the flag (a cap of 100000, which never binds).

Summary output added: `maxUnits=N notReached=N unitCapOnly=B`, and `stopReason=<reason>` only when a reason is set. The existing `stopReason: ...` line stays. The exit code is unchanged in shape. A failure from `outcome.exitCode` gives 1, rejects give 3, and a cap-only stop gives 0.

ASSUMPTIONS:
- The exit code is not literally `outcome.exitCode`, because the existing code 3 (rejects) has to stay. It is 1 when `outcome.exitCode != 0`, else 3 when `rejected > 0`, else 0. A cap-only stop therefore gives 0, which matches storage's follow-up.
- `--max-units` is digits only. `+5` and ` 5` are refused, although `String.toInt` would accept `+5`.
- `tokens=70` in the cap-7 test assumes `FakeEmbeddingPort` counts 10 tokens per text. This passed.

RISKS:
- Units are selected in batch-fill order per index (the storage caveat). With several indexes in one units file, "first N" is not strict file order. Use one-index units files for a deterministic per-type budget. The B plan of 4,000 profile units plus 3,000 abstract units already does this.
- A cap-only stop exits 0, so the exit code alone cannot tell a capped run from a complete one. The experiment runner must read `notReached`, `unitCapOnly` and `stopReason` from the summary.
- The cap is per `run` invocation, not per experiment. Staying inside 10,000 depends on the manifests and the human's commands, not on code.
- Cosmetic: the class scaladoc paragraph in EmbedMain.scala now reads "`run` embeds ... queue. With `--max-units N` is required ..." (a stray "With" at a line end). I noticed it after the check had started and did not edit during the run. It is comment-only. A later edit needs a fresh `sbt check`.

MANUAL ACTION REQUIRED: The orchestrator routes the non-rag files below to their owners. Then code-reviewer reviews storage and rag together.

BLOCKED-ON OWNER: none for rag.
Non-rag files that show a `run` command without the flag (listed, not edited):
- /home/majorandres/scholarchain/infra/terraform/README.md:526 (the `run-task` example: `"command":["run","--units","s3://<units file>"]`) and :519-522 prose. Owner: infra-engineer.
- /home/majorandres/scholarchain/infra/terraform/modules/runtime_compute/variables.tf:133 (comment only: `(run --units s3://...)`). The `worker` task definition at :138-142 has no default command, only `main_class`, so nothing there needs a code change. Owner: infra-engineer.
- /home/majorandres/scholarchain/experiments/runners/lib.sh:181 (`exp_ecs_run_job` builds `command: ["run", "--units", $u, "--progress"]`). After this change every real run launched by that function exits 2. Owner: experiment-engineer.
- /home/majorandres/scholarchain/docs/data-lineage.md:196 (prose: `EmbedMain run`, no flag shown). Owner: documentation-engineer.
- docs/agent-runs/phase-14/runbook-2026-11-25.md (around lines 136-141, step 7). It is human-owned evidence and was not edited.
- The experiment manifests already show the flag (exp-a-baseline.json:74 with "2000", exp-b-scale-4core.json:83 with a `<N>` placeholder, exp-f-failure-recovery.json:54 with "200"). Their notes still say rag is adding it. This is their owner's to update.

BLOCKED-ON EVIDENCE: n/a
NEXT GATE: code-reviewer on storage and rag together. Then the owners above update the docs and `lib.sh`, and the human runs the budgeted embeds.

Prompt and schema versions: unchanged. No prompt or schema was touched.
Allowed plan operations: unchanged. This change does not touch query plans.
Benchmark results: not run. No benchmark or retrieval smoke suite applies to this change.

Diff of main sources (EmbedMain.scala only):
- Scaladoc: the usage line and the `run` paragraph now describe `--max-units N` (see the cosmetic RISK above).
- `UsageText`: "EmbedMain run --units <uri|path> --max-units <N> [--fake-store <dir>] [--progress]".
- `Valued`, run: `Set("--units", "--fake-store", "--max-units")`.
- New `private def parseMaxUnits(opts): Int`. A missing flag throws `Usage("--max-units N is required for run (...)")`. A value that is empty or has a non-digit throws `Usage("--max-units must be a whole number of 0 or more, with digits only")`. A value that does not fit an Int throws `Usage("--max-units is too large (at most 2147483647)")`. A repeated flag is already refused by `parse` with "--max-units given twice".
- `run()`: right after `parse(cmd, args.tail)`, `val maxUnits: Option[Int] = if (cmd == "run") Some(parseMaxUnits(opts)) else None`. This is before `configFor` and before `portFactory`. The `run` branch calls `runUnits(opts, flags, cfg, port, fakeDir, maxUnits.get, out)`.
- `runUnits`: new parameter `maxUnits: Int`. `EmbedOptions(runId, units, maxConsecutiveFailures = cfg.embedding.maxConsecutiveFailures, maxUnits = Some(maxUnits))`.
- `summary`: new lines `maxUnits=<N|none> notReached=<c.notReached> unitCapOnly=<b>`, then `stopReason=<reason>` when a reason is set. The existing `stopReason: ...` line is unchanged.

---
Orchestrator notes (not part of the agent's report):
- The orchestrator confirmed no checked source is newer than rag-check.log ([success] 1087 s, 8:10:04 PM local).
- experiments/runners/lib.sh was already updated by experiment-engineer in its repair round (finding 2: a required
  numeric MAX_UNITS argument and `--max-units` in the command), after this agent's read.
- Routing: infra/terraform/README.md:526 and runtime_compute/variables.tf:133 comment to infra-engineer (docs only);
  docs/data-lineage.md:196 to the Phase 17 Part B list; the manifests' "rag is adding it" notes to
  experiment-engineer; the stray "With" scaladoc to the next rag change (needs sbt).
- Storage and rag sent together to code-reviewer (diff-embed-cap.patch, 613 lines). The human's read-only question
  on claim verification versus vector text was sent to rag-engineer.

## Read-only answer: can a stale A-era paper vector produce a VERIFIED claim? (verbatim)

STATUS: COMPLETE
OWNER: rag-engineer
WORK ORDER: Read-only question from the human: can a stale A-era paper vector (author names from the 10k entity resolution) produce a VERIFIED claim in a run that serves the 56k graph?
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: grep and sed reads only. No sbt, no AWS. This question needed no file change.
TEST RESULTS: not run (read-only trace)
VALIDATION RESULTS: Answers below are from reading the code. I did not run anything, so none of it is tested against real data.

SHORT ANSWER: The human's assumption mostly holds, with two gaps.
- Gap 1 (point 4 below): the code never compares a vector's runId or snapshot with the graph snapshot. The only protection is a run filter that is on by default but can be switched off by an environment variable.
- Gap 2 (point 2 below): a descriptive claim that names a stale author can still be VERIFIED. This happens when the claim cites a graph item and the model writes the stale name from the vector text. The verifier does not check names.

(1) How are vector hits used? Yes, they are retrieval context only. But the vector text does become an evidence item, typed SEMANTIC.
- SemanticStage.scala:99-131 embeds the question, queries the five indexes, filters out stale model or template versions (:93-97, :125), and builds a context. The text is fetched from ordinary S3 and checked against its hash.
- SemanticStage.scala:143-164 turns each entry into an `EvidenceDraft` of type `EvidenceType.Semantic`. Its fact JSON holds `kind=semantic`, `key`, `documentType`, `score`, `textStatus` and the full `text` (:150-160).
- EvidenceBuilder.scala:45-46 gives semantic items no metric version.
- Synthesis.scala:91-104 puts graph items under "EVIDENCE (deterministic graph and metric facts; exact)". Semantic items go under a separate header, "SEMANTIC CONTEXT (descriptive only, not proof of any edge or number)". The prompt (prompts/runtime/answer-synthesis.v2.md:9,14,48) calls the text untrusted and says it is never proof, and all claims resting on it must be `DESCRIPTIVE`.

(2) How are author and coauthorship claims verified? Yes for typed claims, and the verifier uses graph and metric items only. No for names in claim text.
- Verifier.scala:233 builds `graph = cited.filterNot(_.isSemantic)`. Verifier.scala:357-368 gives only that `graph` list to the typed rules: identity, metric, bridge, team size, path hop, community, publication and window.
- A typed claim backed only by a semantic item therefore gets no matching evidence and is UNSUPPORTED. Numbers are checked the same way: `figuresOk` (:340-352) allows only figures from graph facts, and names and titles carry no figures.
- A DESCRIPTIVE claim citing only semantic items is PARTIALLY_SUPPORTED, reason "semantic-only" (Verifier.scala:733-736). Mixed citations give "mixed-semantic", also PARTIALLY_SUPPORTED. AnswerAssembler.scala:755,845 appends "[partially supported: descriptive context, not graph proof]" to that claim's text.
- The hole: a DESCRIPTIVE claim that cites any graph item and no semantic item is VERIFIED ("descriptive-with-graph-evidence", :736) if its text states no unsupported figure. Verifier.scala:171-173 says plainly that names and titles in the claim text that are not typed fields are not checked. So the model can read a stale author name in the semantic text, write it into a descriptive sentence, cite only a graph item, and get VERIFIED. The stale name does not get that status through the vector item itself. It gets it through a graph citation next to it. The prompt tells the model not to do this, but no code enforces it.
- A coauthorship edge, a path hop and a metric each need a graph or metric fact with matching IDs. Vector text cannot satisfy them.

(3) Can the vector text or its metadata enter the bundle or the answer verbatim? Yes for the bundle, with a label. The answer text comes from claims.
- The bundle: the full vector text is in the item's `text`, with `evidenceType=SEMANTIC`, `pointer` set to the text S3 URI, and a content hash (EvidenceBuilder.scala:37-52). It is labelled as semantic.
- The audit record stores semantic entries only by key, type, score, S3 pointer and text hash (Audit.scala:180-183).
- The answer text is built from the verified claims (Verifier.scala:844-846). A claim the model wrote from vector text can carry stale names, but it is labelled PARTIALLY_SUPPORTED when it cites the semantic item, as in point 2.
- The vector's `runId` metadata is NOT carried. `SemanticHit` has no runId field (SemanticContext.scala:12-23, `from` at :36-48). The bundle never shows which run a vector came from.
- Wrong provenance: `EvidenceBuilder.provenance` (EvidenceBuilder.scala:40-41) stamps every item, semantic ones too, with the served run's `datasetSnapshot` and `runId`. An A-era vector, if retrieved, is recorded as belonging to the 56k run.

(4) Is a vector's run checked against the graph snapshot? Not by comparison. There is only a query filter.
- SemanticStage.scala:108-110: when `restrictToRun` is true, the vector query gets a `MetaFilter.Eq(VectorMetadata.RunId, served runId)`. The default is `restrictSemanticToRun = true` (modules/core/src/main/resources/scholarchain-defaults.conf:167). The environment variable `SCHOLARCHAIN_RAG_RUNTIME_RESTRICT_SEMANTIC_TO_RUN` (scholarchain.conf:138) can turn it off.
- Retrieved hits are never compared with the served snapshot. Nothing in modules/rag compares a hit's runId or snapshot to the graph's `datasetSnapshot`. Only the embedding model and template version are checked (`isCurrent`, :93-97).
- Storage writes the runId at embed time (EmbeddingQueue.scala:646), so a kept A-era vector has the A run's ID.

WHAT THIS MEANS FOR THE SCENARIO (kept A-era paper vector, runtime serving the 56k run):
- With the default `restrictSemanticToRun=true`: the A-era vector is excluded from retrieval by the runId filter. It is never in the bundle or the answer. The cost is recall: those papers have no semantic hit in a 56k-run query. This is the safe case. The human should check that the deployed environment does not override the variable to false.
- With `restrictSemanticToRun=false`: the vector is retrieved, with its A-era text and author names, and recorded with 56k-run provenance. It can still only support PARTIALLY_SUPPORTED descriptive claims, except for the point 2 hole.
- If the runtime serves the A run instead, the vectors match and the graph is the 10k graph, so the names agree with the graph.

RECOMMENDED CHANGES (not made; no change was requested):
1. Carry the vector's runId into `SemanticHit` and the semantic fact, and stamp semantic items with it instead of the served run. Add a test that a vector of another run never appears under the served run's provenance. This is mine to do, if routed.
2. Fail closed when `restrictSemanticToRun` is false and a hit's runId differs from the served run (drop it and count it, like `staleExcluded`).
3. Close the name hole: make the verifier downgrade a descriptive claim whose text names a display name that appears only in semantic items. This needs a rule and tests. It could also be handled by stating the limit in the answer.
4. Human or experiment-engineer decision: confirm `SCHOLARCHAIN_RAG_RUNTIME_RESTRICT_SEMANTIC_TO_RUN` is unset or true in the Terraform and task environment. I did not read infra files.

ASSUMPTIONS:
- The deployed runtime uses the shipped defaults. I did not inspect the live environment or Terraform.
- A kept A-era vector keeps `runId = A`. This is consistent with the storage queue, but I did not see the stored metadata of the real vectors.
RISKS: the two gaps above. Neither has been exercised against real vectors.
MANUAL ACTION REQUIRED: the human decides whether to route recommendations 1 to 3 to rag-engineer, and checks the environment setting in recommendation 4.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: n/a
NEXT GATE: human decision on routing the recommendations.

Prompt and schema versions: unchanged (answer-synthesis v1 and v2, query-planner v1 exist in prompts/runtime/). No prompt or schema was touched.
Allowed plan operations: unchanged. Not touched.
Benchmark results: not run (read-only).

Orchestrator notes on this answer:
- Recommendation 4 checked by the orchestrator: `grep -rn RESTRICT_SEMANTIC` over infra/terraform, scripts and the
  core config finds only scholarchain-defaults.conf:167 (`restrictSemanticToRun = true`) and scholarchain.conf:138
  (the env override). No Terraform or task environment sets the variable, so the deployed runtime uses the default
  true.
- Consequence for the A/B split: with the filter on, A's 2,000 paper vectors (runId A) are invisible to window-2
  queries served from the B run; and because B's paper-abstract run SKIPS keys A already wrote with the same text,
  those papers stay A-tagged and B's runtime has no semantic hit for them. B's visible paper vectors are the 3,000
  new ones. Safe for grounding (gap 2 cannot be reached, since A-era text never enters a B-served context), at a
  recall cost. Goes to the human with the routing question for recommendations 1 to 3.

## Follow-up (review-report-embed-cap.md finding 6 and `furtherStops=`), verbatim

STATUS: COMPLETE
OWNER: rag-engineer
WORK ORDER: Phase 15 follow-up to the unit-cap review, finding 6 (modules/rag only)
FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/modules/rag/src/main/scala/org/scholarchain/rag/EmbedMain.scala
- /home/majorandres/scholarchain/modules/rag/src/test/scala/org/scholarchain/rag/EmbedMainSpec.scala
- /home/majorandres/scholarchain/modules/rag/README.md
COMMANDS RUN: `sbt fmt` (exit 0), then `sbt check` once, alone, with XDG_RUNTIME_DIR=/tmp/claude-1001 (exit 0), plus grep, sed and git diff for inspection. No AWS calls. I did not touch the marker.
TEST RESULTS (summary lines only; log: /tmp/claude-1001/-home-majorandres-scholarchain/5c180c2c-76a3-4704-9e91-a2e1e8e80fd9/scratchpad/rag-check2.log):
- Every "Total N, Failed 0, Errors 0" line shows 0 failed (workspace totals 442, 460, 534, 375, 360, 212, 201, 123, 57, 50 with 1 ignored where noted).
- "EmbedMainSpec ... 0 failed, 0 ignored, 31 total" (29 before this change, so 2 new tests).
- "Test marker updated after 9 passing test tasks"
- "[success] Total time: 1106 s (0:18:26.0), completed Nov 25, 2026, 9:55:22 PM"
VALIDATION RESULTS: all five fixes (a to e) are in, and `sbt check` passed after the last change.
- (a) EmbedMain.scala scaladoc: the stray "With" is gone. The sentence now reads "`run` embeds ... queue." followed by "`--max-units N` is required ...".
- (b) `UsageText` now reads: "exit codes: 0 done, or run stopped only by the --max-units cap with nothing rejected; 1 failure or any other stop (...); 2 usage, configuration or key problem; 3 run finished with no failure (a cap-only stop counts as none) but some units rejected". The scaladoc exit-code list gets the same cap-only wording for 0. The existing usage test (it looks for "0 done", "1 failure", "3 run") still passes.
- (c) README: the cap paragraph now says a cap-only stop exits 0, or 3 when units were also rejected. Any other stop or a failure exits 1, even when the cap stopped first (a later token-cap stop is listed in `furtherStops=` and exits 1). The "Exit codes" table rows 0 and 3 say the same.
- (d) README sample summary: added the line `maxUnits=100000 notReached=0 unitCapOnly=false` before `stopReason: none`. The sample is a run with a cap that does not bind, so it has no `stopReason=` line. A note after the block describes `stopReason=`, `furtherStops=`, and a capped run with a later token-cap stop (`maxUnits=1 notReached=39 unitCapOnly=false`, `result: FAILED (exit 1)`).
- (e) Summary now prints `furtherStops=<reasons joined by "; ">` right after `stopReason=` when `outcome.furtherStops` is non-empty. Two tests, both new:
  - "L4: the unit cap stops first and the token cap is crossed later: furtherStops, exit 1". It uses `SCHOLARCHAIN_EMBEDDING_MAX_TOKENS_PER_RUN=10`, `SCHOLARCHAIN_EMBEDDING_MAX_CONCURRENCY=1` and `--max-units 1`, with the fake port at 10 tokens per text. It asserts exit 1, 1 text sent, a `stopReason=unit cap reached: maxUnits=1` line, a `furtherStops=` line containing "token cap", `maxUnits=1 notReached=39 unitCapOnly=false`, and "FAILED (exit 1)".
  - "L4: without a further stop the summary has no furtherStops line" (cap 7).
ASSUMPTIONS:
- The token-cap reason text contains "token cap" (storage's doc says "token cap reached: ..."). The test passed, so this holds.
- Exit-code logic in `runUnits` is unchanged: failed or other stop is 1, else rejected is 3, else 0. Only the text was wrong.
RISKS:
- The README sample is hand-edited from the earlier real sample. I changed only the new line, and its other figures (for example elapsedSeconds) were not regenerated.
- Existing limit unchanged: with several indexes in one units file, "first N" follows batch fill order.
MANUAL ACTION REQUIRED: none. Code-reviewer re-review of storage and rag together is next.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: n/a
NEXT GATE: code-reviewer. The non-rag files from my first report still show `run` without `--max-units` (infra/terraform/README.md:526, experiments/runners/lib.sh:181, runtime_compute/variables.tf:133 comment, docs/data-lineage.md:196). They are not mine, and I did not re-check whether they were fixed.

Diff, main sources (EmbedMain.scala only, this round on top of the first round; first-round changes are unchanged):
- Scaladoc: the `run` paragraph is reflowed. It now says "A run stopped only by the cap exits 0, or 3 when units were also rejected." The `0:` exit-code bullet adds "or the run was stopped only by the `--max-units` cap".
- `UsageText`: the exit-codes line as in (b).
- `summary`: after `o.stopReason.foreach(r => out("stopReason=" + r))`, added `if (o.furtherStops.nonEmpty) out("furtherStops=" + o.furtherStops.mkString("; "))`.

Prompt and schema versions: unchanged. No prompt or schema was touched.
Allowed plan operations: unchanged.
Benchmark results: not run. No benchmark applies to this change.

Orchestrator notes: the orchestrator read rag-check2.log ("Test marker updated after 9 passing test tasks", [success]
1106 s at 9:55:22 PM local) and found no checked source newer than it. The non-rag files it lists were fixed
earlier: infra/terraform README and variables.tf comment (infra-engineer docs follow-up), experiments/runners/lib.sh
(experiment-engineer repair round); docs/data-lineage.md:196 is on the Phase 17 Part B list. The guard blocked one
orchestrator command (W4, a relative redirect after `cd ... ;`); it was rerun as separate commands with absolute
paths.
