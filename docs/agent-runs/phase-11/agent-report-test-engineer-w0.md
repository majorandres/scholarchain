# test-engineer, wave 0 — report (saved verbatim by the orchestrator)

Orchestrator note: the report embedded the full map between `=== BEGIN coverage-map.md ===` and `=== END coverage-map.md ===`. That text is saved verbatim as `coverage-map.md` in this folder and is not repeated here. Everything else below is verbatim.

STATUS: COMPLETE
OWNER: test-engineer
WORK ORDER: Phase 11, wave 0, T1 (coverage map). No file written, no test written, no sbt run.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: read-only inspection only (find, grep, sed and cat through Bash, plus Read). Three searches were blocked by guard false blocks and were rephrased, not worked around. (1) K2 env-dump: an alternation that contained the word `export` after `|`. (2) K2 env-dump: a pattern with `env)` after `(`. (3) X1 indirect-execution: a `$` inside a grep regex. No AWS call, no Anthropic or Voyage call, no key read.
TEST RESULTS: not run (the work order says no sbt run). No test counts are claimed. Test names below were read from source, not from run output.
VALIDATION RESULTS: not applicable (no file changes). Each verdict is from reading test bodies and the production code named, not from running them. Where I only read the test title and a short body, the row says so.
ASSUMPTIONS:
- COVERED means: I read the test body or its comments, it asserts the behaviour, and it would fail if the behaviour broke. I did not mutate production code to prove this.
- Module test trees are counted as coverage. The category list says "complete repository", and T1 asks for all trees.
- Proposed new tests assert correct behaviour. If production does not meet it, the test goes red and stays (T5).
RISKS:
- Four proposed tests may expose real production defects (marked "candidate defect"). Wave 1 would then end BLOCKED-ON per T5.
- The row 21 and row 19 proposals read Configuration.scala and HttpLayer.scala only. The defect candidates are not confirmed.
MANUAL ACTION REQUIRED: the orchestrator saves the map below as docs/agent-runs/phase-11/coverage-map.md, and confirms which GAP and WEAK rows go into wave 1.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: orchestrator reads the map and picks wave 1 rows. Then test-engineer wave 1 writes the tests and runs one `sbt check`.

[coverage-map.md: see the file of that name]

Counts: none (no test was run in wave 0).
Coverage by requirement: see the map above.
Exposed defects: none proven. Candidates to confirm in wave 1: truncated gzip or bzip2 DBLP input (hadoop-engineer), stalled request body with no read timeout (service-engineer), blank required configuration values (domain-engineer), stale-model semantic hits shown as current context (rag-engineer), missing researcher profile at runtime (rag-engineer).
Residual risk: verdicts rest on reading test bodies, not on mutation runs. I read titles and short bodies for the rows marked COVERED in modules I only listed (rag `VerifierSpec`, storage `AwsAdapterSpec`, `Phase10JobsSpec`, services `ResilienceSpec`), so a weak assertion inside those could remain. The map should be updated after wave 1 with the final verdict per category.
