STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 15 read-only check of Experiment E's question set and manifest text against the window-1 findings. Proposals only.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: Read of experiments/manifests/exp-e-retrieval-modes.json, load-tests/questions-default.txt and load-tests/retrieval-modes.sh; one grep of load-tests/load-client.sh; ls of load-tests/. No AWS, no sbt.
TEST RESULTS: not run (read-only task)
VALIDATION RESULTS: not applicable; findings below are from reading files only.
ASSUMPTIONS: The window-1 facts in the work order (vector-mode cost and tokens, index names with -v1, metadata field names, CLI flags, guard block on `.key`) are taken as given. I did not re-verify them. The B export unit file layout is assumed, not read.
RISKS: See section 2 (900 s per-mode cap) and section 3 (hard ceiling margin).
MANUAL ACTION REQUIRED: Human runs the B-tagged key listing (see 2c) before E. The human also decides the proposed mix.
BLOCKED-ON OWNER: none for this check. The edits go to the prep task. The manifest and questions files belong to experiment-engineer. A vector-answerable question audit is with rag-engineer.
BLOCKED-ON EVIDENCE: none
NEXT GATE: The prep task edits E's manifest and question files. The human lists B's visible keys. A fresh commit and an approvedCommit update follow.

Run record: nothing run. The manifest approvedCommit is 403cf38e549becaf3a114d37c49c4d1ffbb9aef3. Git log shows later commits (fbe11ac), so an edit needs a new approvedCommit.
Raw result locations: none. Observed measurements: none (read-only). Failed runs: none.

## 1. Current E question set
- E uses load-tests/questions-default.txt, 12 questions, 4 repeats, 3 modes (fused, graph, vector), concurrency 2. That is 48 requests per mode and 144 in total.
- By type, all 12 are graph/collaboration questions: Radu Timofte coauthors, direct coauthors and recency: 5 (Q1, 2, 9, 10, 14, and Q5 with a window; 6 in all counting the window variants); counts of distinct coauthors and top-5 rankings: 3 (Q3, 4, 11); communities, bridges and strongest pair: 3 (Q7, 8, 12).
- Topic or semantic questions: 0. Plausibly vector-only answerable: about 0 of 12. Every one is a deterministic graph fact, and vector similarity is never proof of an edge. Q8 could draw a little from the 500 collaboration-community vectors, but those are run-8 vectors and invisible in window 2. Window 1 showed the vector mode returns INSUFFICIENT_EVIDENCE for the Adachi collaboration question.
- Consequence: as written, E would show vector mode failing on every question. That is an unfair comparison and says nothing about semantic retrieval.
- The questions file is labelled "drafts" and has not been reviewed against the snapshot. Radu Timofte is not confirmed to be a B-tagged entity.

## 2. What must change for a fair comparison
a) Question mix (proposal): Group G (graph): keep the 12 existing questions, or trim to 8. Group T (topic/semantic): add 8 to 12 topic-style questions (e.g. "What research is Masaki Adachi's work on Bayesian optimization about?", "Which papers discuss <topic phrase>?"); rag-engineer's list of vector-answerable types decides the templates. Ask every question in all three modes. Suggested size: 12 G + 12 T = 24 questions, 4 repeats, 3 modes = 288 requests (or 3 repeats, 216).
b) Mechanics: retrieval-modes.sh takes one --questions-file (a tracked file under load-tests/ or experiments/); a combined file works without script changes. Keep the groups apart by question order (G first, T after; the report maps question_index to group from the committed file), or run the runner twice (questions-e-graph.txt and questions-e-topic.txt) as two runs with separate run IDs (needs two runner commands or two manifests). The prep task chooses.
c) Choosing topic targets deterministically: Step 1 (human-run, read-only, scholarchain-ro; the guard blocks `.key` in an agent --query): list B's paper-abstract and researcher-profile vectors with `aws s3vectors list-vectors ... --return-metadata --page-size N --max-items M`, save the output, filter metadata runId to B's colon form sc-run:v1:<hex>. Step 2 (rule): from the B-tagged paper-abstract keys sorted by key (byte order), take the first N whose entity appears in B's units file with a non-empty text field and windowEndYear inside window 2, optionally every k-th key (k = floor(count / N)). Step 3: fetch each unit's text through textS3Uri and generate the question text from a fixed template by a script (title phrases only, since paper units are title-only). Step 4: commit the generated file with its generator, the listing file hash and B's run ID in a header; the manifest points at it. This needs a commit and approvedCommit update after B's export exists, so E cannot be frozen before B. Fallback: the report states visibility was not checked and T questions are reported as unverified.
d) Report: G and T as two tables per mode (request count, HTTP status counts, answer status VERIFIED / PARTIALLY_SUPPORTED / INSUFFICIENT_EVIDENCE / other, claims per answer, latency percentiles); within T, split B-tagged listed targets from others; never pool groups into one success rate; "SUCCEEDED with 0 claims" counts as failed quality.

## 3. Cost and runtime impact
- Per query (window-1 tokens, $0.10 / $0.50 per M): vector about $0.00136; fused about $0.0038; graph assumed about $0.0025. Per question per repeat across 3 modes about $0.0077.
- Current 144 requests: about $0.37 LLM (matches the manifest's $0.36). +12 T x 4 repeats (+144 requests): +$0.37, LLM about $0.74; with 3 repeats +$0.28.
- Infrastructure $0.43 per hour; at 96 requests per mode, concurrency 2, about 25 s per answer: about 1,200 s per mode, about 60 min for three modes. Total about $1.2 to $1.4 against the $2.00 ceiling. The manifest's worst-recorded arithmetic (requests x $0.0075) would reach $2.16 at 288 requests, over the ceiling: raise the ceiling (human approval) or keep the count down. Recommended: 8 G + 8 T, 4 repeats = 192 requests (worst recorded $1.44 + 1 h infrastructure $0.43 = $1.87), or 24 questions at 2 repeats.
- Hard limits: load-client.sh and retrieval-modes.sh cap --duration at 900 s per mode; at 25 s per answer and 2 workers about 72 requests per mode at best, so keep per-mode requests at about 60 or fewer (16 questions x 4 repeats = 64 per mode, about 800 s), or the human approves a cap change (infra owns scripts). The runner's duration check 3 x (900 + 90 + 30) + 300 = 3,360 s stays under durationCapSeconds 3,600. maxConcurrency 2 unchanged.

## 4. Manifest text that is wrong or stale after window 1
- Purpose ("the same 12 questions", "Cost: about $0.79"), costBasis ("12 x 4 x 3 = 144"), configuration.questions = 12: follow the new mix.
- costBasis "Graph-only and vector-only answers use less context, so this is conservative": replace the Phase 9 assumed $0.0025 with measured per-mode costs (vector about $0.00136, fused about $0.0038).
- visibleVectors and questionVisibility: state that paper units are title-only (no abstracts; topic questions use titles or title phrases); name the indexes with their -v1 suffix; replace the "scholarchain-ro may list" unverified clause with the window-1 finding; `list-vectors` has no --max-results (use --page-size and --max-items); compare the colon runId form sc-run:v1:<hex>; list the metadata fields (communityId, documentType, embeddingModel, runId, templateVersion, textHash, textS3Uri, windowEndYear, windowStartYear); re-check the Phase 14 "500 collaboration-community vectors (run 8)" note against the run-ID form; mark the listing as human-run (guard `.key` block). The chunk-manifest and reject-file reasoning stays.
- The premise "E compares recall across modes" needs the T group (window 1 shows vector mode cannot answer collaboration questions).
- embedCapFlag not applicable and thisRunVectors 0 remain right; Voyage query calls rise with the request count, cost negligible.
- dependencies: name the new G and T question files, and add "B's export and the human-run visibility listing exist".
- Runner argument --questions-file changes to the new file(s). questions-default.txt is shared with D (D's manifest: "Keep the file at 12 questions"): do not extend it; create separate E files (e.g. load-tests/questions-e-graph.txt, questions-e-topic.txt).
- The questions file header says drafts written without snapshot access. Window 1 verified Masaki Adachi is in the data; consider Adachi-style authors for G questions known to answer (the Radu Timofte ones are unconfirmed).
Observation: the guard (F1) blocks agent runs of scripts with `--profile NAME`, so the runner is human-run through scripts/run-experiment.sh, as the manifest says.

---
Orchestrator notes (not part of the agent's report; formatting condensed, text unchanged):
- Combined with agent-report-rag-engineer-vector-mode.md: vector-only reaches at most PARTIALLY_SUPPORTED with
  descriptive claims over semantic items; topic questions must be descriptive ("what is X's work about"), title-phrase
  based, and target B-tagged entities.
- Scheduling consequence: E's topic file can only be generated after B's export and the human's listing, so E's
  manifest needs a second commit and re-pin inside window 2 (W1-3 forbids repo writes until the last EMR run; B-4core is
  the last EMR run, so the commit falls after it, before E). To be put to the human with the prep set.
