STATUS: COMPLETE
OWNER: experiment-engineer
WORK ORDER: Phase 15 W2-E3: retarget load-tests/questions-default.txt (experiment D's file) to the tier-small 2024 data, verify every named entity, and record before and after. Main checkout, experiments/** and load-tests/** only, no sbt, no AWS, no commit.
FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/load-tests/questions-default.txt (header rewritten; 12 questions retargeted)
- /home/majorandres/scholarchain/experiments/manifests/exp-d-query-load.json (one dependency line; approvedCommit still the placeholder, grep count 1; caps, costs and the c50 gate untouched)
COMMANDS RUN:
- Local: bzcat and grep of the tier-small slice, sha256sum, jq on my scratchpad copy of run 8's researcher-profile.jsonl (read in the earlier task).
- grep of the repository for users of the file, then python3 -B -I over the three manifests that name it.
- python3 -B -I validate_manifests.py, jq empty, and the three test scripts.
- No AWS this time.
- Guard blocks, not worked around: a grep with `.*` in an exclude pattern (K1 false block); a grep regex ending in `$)` (X1 false block); ugrep complexity errors on `{0,N}` patterns. I rephrased each with simpler commands.
TEST RESULTS: test-provider-limit-stop.sh passed 48, failed 0; test-retrieval-modes-stop.sh passed 18, failed 0; test-fixed-size.sh passed 48, failed 0.
VALIDATION RESULTS: validate_manifests.py PASS, 9 manifests valid, ceilings sum 18.50 USD; jq empty on the D manifest OK; the questions file still has 12 questions (12 lines start with a capital letter).
ASSUMPTIONS: B-4core reproduces run 8's slice and units (the pre-E check of the E manifest confirms this live). The graph holds the windows 2024 and all: every run-8 profile has windowMetrics for exactly "2024" and "all".
RISKS: Q3/Q4 and Q5/Q6 are close variants of each other (window versus no window), intentional per "same types, windows only". The slice has 51 author entries for Radu Timofte but run 8's graph shows 50 publications; one entry may be dropped (for example by the team cap, works over 50 authors); not investigated, does not affect the questions. The planner's handling of "overall" in Q4 (no window) is untested; it should map to the all window; a refusal there is a per-question result.
MANUAL ACTION REQUIRED: none new. A new commit of the changed question file needs the human's approvedCommit re-pin, as before.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer on the combined prep set, then the diff to the human.

Run record: no run. Checked on 2026-11-26.
- Local slice: datasets/raw/dblp/2026-11-01/subsets/tier-small/dblp-tier-small.xml.bz2, sha256 4f923f3adc2bb2802136316667ebc443584afde921985b800cc0b139ede5f128 (equal to the manifest's slice sha).
- Run 8 units file researcher-profile.jsonl: runId sc-run:v1:9177977c448d5776ba4654f6dbf41e95b8244a404756de1bf298397a5de56f92, sha256 616a823a34a2280293434504c354d4295e0c516735b13f55a03a72fde2477a71, 4,000 units.
Raw result locations: none.

Observed measurements (the entity check):
- Year check: all 56,345 `<year>` values in the slice are 2024, which is why the old windows 2020 to 2023 had no data.
- Entity check: the only entity named in the 12 questions, before and after, is the researcher Radu Timofte. No venue or topic is named. 51 `<author>` entries named Radu Timofte in the slice (40 plain, 11 with the ORCID 0000-0002-1478-0402), all in 2024 works. In run 8's researcher-profile.jsonl: entityId dblp:homepages/24/8616, resolved, selectionRank 2; windowMetrics for 2024 and all, both with publicationCount 50, distinctCoauthorCount 472, crossCommunityDegree 424, communitySize 93.
- Window check: the graph's windows are 2024 and all, in all 4,000 profiles.
- Existence check for the whole-graph questions: 3,878 of the 4,000 profiled researchers have crossCommunityDegree above 0 in window 2024, so bridges exist.

Before and after (index is the zero-based question_index the load client records):

| idx | Before | After | Entity check |
|---|---|---|---|
| 0 | Who are Radu Timofte's strongest coauthors? | unchanged | Radu Timofte present (51 entries, rank 2): OK |
| 1 | Who are Radu Timofte's direct coauthors? | unchanged | OK |
| 2 | Who had the most distinct coauthors in 2023? | Who had the most distinct coauthors in 2024? | no entity; window 2024 exists: OK |
| 3 | Who had the most distinct coauthors in 2022? | Who had the most distinct coauthors overall? | no entity; window all: OK |
| 4 | Which researchers collaborated most often with Radu Timofte between 2020 and 2023? | Which researchers collaborated most often with Radu Timofte in 2024? | Radu Timofte: OK |
| 5 | Who are the strongest coauthors of Radu Timofte in 2021? | Who are the strongest coauthors of Radu Timofte in 2024? | OK |
| 6 | Which researchers act as bridges between collaboration communities in 2023? | ... in 2024? | no entity; bridges exist: OK |
| 7 | What collaboration communities are around Radu Timofte in 2022? | ... around Radu Timofte in 2024? | OK |
| 8 | Which researchers have the most recent collaborations with Radu Timofte? | unchanged | OK (no window) |
| 9 | Which of Radu Timofte's coauthors have the most coauthors of their own? | unchanged | OK |
| 10 | Who are the top five researchers by number of coauthors in 2021? | ... in 2024? | no entity; OK |
| 11 | Which collaboration between two researchers was strongest in 2023? | ... in 2024? | no entity; OK |

No question needed an entity replaced, because Radu Timofte is present with rank 2 in the data. The question types per line are unchanged (coauthors, counts, rankings, communities and bridges, strongest pair, recency).

Other users of questions-default.txt (nothing outside experiments/** and load-tests/** was edited):
- load-tests/load-client.sh:94 (its default file) and load-tests/async-probe.sh:73 (its default; the F-api experiment uses it).
- exp-d-query-load.json (requestBody text, and the dependency line I updated).
- exp-d-query-load-c100.json (requestBody text, "same file as exp-d-query-load"; "Same question set" in its purpose).
- exp-f-api-task-stop.json (note and the questions line; "same file as exp-d"). F-api's questions now carry 2024 windows too, and no manifest text there needed a change.
- exp-e-retrieval-modes.json (mentions the file only to say it is not extended).
- scripts/smoke-test.sh:273 hardcodes "Who are Radu Timofte's strongest coauthors?", the same text as question idx 0. That is unchanged, so nothing to edit (scripts/** is infra's).
- No README or docs/** file names the file or the question list (docs/agent-runs excluded).

Failed runs: none.
