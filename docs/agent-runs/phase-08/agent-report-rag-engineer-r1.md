STATUS: COMPLETE
OWNER: rag-engineer
WORK ORDER: Phase 8 repair round 01, R2 (findings 3 to 6, exit codes)
FILES CREATED: none (build output logs only, under /home/majorandres/scholarchain/modules/rag/target/)
FILES MODIFIED (earlier run, verified by me; in R2 totals):
- /home/majorandres/scholarchain/modules/rag/src/main/scala/org/scholarchain/rag/EmbedMain.scala
- /home/majorandres/scholarchain/modules/rag/src/main/scala/org/scholarchain/rag/Voyage.scala
- /home/majorandres/scholarchain/modules/rag/README.md (also edited by me in this run, see below)
- /home/majorandres/scholarchain/modules/rag/src/test/scala/org/scholarchain/rag/EmbedMainSpec.scala
- /home/majorandres/scholarchain/modules/rag/src/test/scala/org/scholarchain/rag/FixtureSpec.scala
- /home/majorandres/scholarchain/modules/rag/src/test/scala/org/scholarchain/rag/FixtureReplaySpec.scala
- /home/majorandres/scholarchain/modules/rag/src/test/scala/org/scholarchain/rag/VoyageEmbeddingPortSpec.scala
COMMANDS RUN: diff -ru against the base tree; ls, sha256sum, grep and tail for inspection; `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt check` once, output to /home/majorandres/scholarchain/modules/rag/target/r1-rag-check.log. One inspection command was blocked by the guard (X1, a `$i` in awk); I did not work around it and used plain grep instead. No Voyage, Anthropic or AWS call. No key read.
TEST RESULTS (final sbt check, after my last edit): see section below. 0 failures, `==> X` count 0.
VALIDATION RESULTS: log ends with "[info] Test marker updated after 9 passing test tasks" and "[success] Total time: 787 s (0:13:07.0), completed Nov 21, 2026, 1:16:06 PM". The fixture files units.jsonl (01:33:42), expectations.json (01:33:49) and vectors.jsonl (10:09:11) are untouched, mtimes unchanged.
ASSUMPTIONS:
- storage's `EmbedCounts.calls` equals `port.embed` invocations, as R1 reported.
- A failure carries no token field, so the billed tokens of unusable answers can only travel through the client (trait `BilledTokens`), not through the queue. No storage change was needed.
RISKS:
- Unusable tokens are not in the RunLedger `tokens` (usable answers only); they appear only in the EmbedMain summary as `unusableTokens` and `billedTokens`. The ledger is therefore short by those tokens for cost purposes.
- The client's token cap (`billed >= embedding.maxTokensPerRun` refuses the next call) is checked per client instance, so it covers one process run, not a rerun.
- A storage failure still counts in `rejected` (R1's design) and is also listed in the reject file; the exit code is 1, not 3, because `failures` is non-zero.
- The FixtureSpec sha test now pins the full hashes; a deliberate new fixture needs new pinned values.
MANUAL ACTION REQUIRED: copy the three red logs and the check log to the phase-08 evidence directory.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: R3 (the logged sbt check, code-reviewer re-review, diffs).

Verification of each R2 item:
1. Finding 3: done. `voyageCalls` comes from `c.calls`. The summary prints a `batchesMeans:` line and a `rateMeans:` line (V-H14), with three variants. The README says the same. I removed an unverified figure ("batches=77 for 9,550 real units") from the README and replaced it with the fixture sample (5 batches for 40 units).
2. Finding 4: done in rag only. `VoyageEmbeddingPort` now reads `usage.total_tokens` before the validity checks. When a 2xx answer is unusable, those tokens are added to `billedTokens` and `unusableTokens` before the `Permanent` failure. A refused next call ("token cap reached") happens once billed tokens reach `embedding.maxTokensPerRun`. `EmbedMain` prints `unusableTokens` and `billedTokens`.
3. Finding 5: done. The replay tests fail with a message that names `record-fixture`. FixtureSpec pins the full sha256 of units.jsonl and expectations.json (I confirmed with sha256sum that the pinned values equal the files and the vectors.jsonl header).
4. Finding 6: done. README states V-H1: exactly one run per set of indexes, keys unchanged, a second run needs a Terraform `-replace` and a reviewed plan, an accidental write is refused as "key reused with different text".
5. Exit codes: done in the `EmbedMain.UsageText` and in the README table.

FILES CHANGED IN R2 (one line each):
- /home/majorandres/scholarchain/modules/rag/src/main/scala/org/scholarchain/rag/EmbedMain.scala: voyageCalls from counts.calls, unusableTokens and billedTokens, batchesMeans and rateMeans lines, `UsageText` with exit codes.
- /home/majorandres/scholarchain/modules/rag/src/main/scala/org/scholarchain/rag/Voyage.scala: `BilledTokens` trait, billed and unusable token counters, token-cap refusal.
- /home/majorandres/scholarchain/modules/rag/README.md: V-H1 rule, batches and rate definitions, unusable tokens, exit-code table, replay-fails text.
- /home/majorandres/scholarchain/modules/rag/src/test/scala/org/scholarchain/rag/EmbedMainSpec.scala: three new tests.
- /home/majorandres/scholarchain/modules/rag/src/test/scala/org/scholarchain/rag/FixtureSpec.scala: pinned full sha256 values.
- /home/majorandres/scholarchain/modules/rag/src/test/scala/org/scholarchain/rag/FixtureReplaySpec.scala: `load` fails on a missing file, two new tests, no skip.
- /home/majorandres/scholarchain/modules/rag/src/test/scala/org/scholarchain/rag/VoyageEmbeddingPortSpec.scala: three new tests.

NEW OR CHANGED TESTS:
- EmbedMainSpec: "the summary defines batches and the rate, and shows the billed tokens (R2, V-H14)"; "every usage message lists the exit codes, and 1 includes a storage failure"; "billed tokens of unusable Voyage answers reach the summary and the run exits 1".
- VoyageEmbeddingPortSpec: "a 2xx answer that is unusable still counts its billed tokens, then fails"; "a usable answer is billed but not unusable; no usage and non-JSON add nothing"; "unusable answers count toward embedding.maxTokensPerRun: the next call is refused" (the middle one is a guard test, not red).
- FixtureReplaySpec: "replay: a missing vectors file fails with a message that names record-fixture"; "replay: an existing vectors file is read, not skipped"; the three real-file tests now call `FixtureReplay.load` (fail, no skip).
- FixtureSpec: the sha256 test now asserts the pinned full hashes, not just the length of 64.

RED LOGS (all from the earlier run; I checked each shows the new tests failing for the intended reason):
- /home/majorandres/scholarchain/modules/rag/target/red-r1-rag-unusable-tokens.log: 2 failed of 19 (VoyageEmbeddingPortSpec, lines 293 and 335). Produced with the tests in place and the main fix not yet written.
- /home/majorandres/scholarchain/modules/rag/target/red-r1-rag-summary-usage.log: 3 failed of 22 (EmbedMainSpec: summary lines, usage exit codes, billed tokens shows 0). Produced before the EmbedMain change.
- /home/majorandres/scholarchain/modules/rag/target/red-r1-rag-replay-and-sha.log: 2 failed of 16 (FixtureReplaySpec missing-file test fails because the old path was an assumption skip, an AssumptionViolatedException; FixtureSpec sha test at line 77). Produced with the old skip path still in place. The sha red shows the pinned comparison failing (a comparison failure at line 77), not a changed fixture file; I did not edit any fixture file to produce it. The "existing file is read" test and the VoyageEmbeddingPortSpec guard test have no red run, because they pass on the old behaviour; they are guards.
I made no source change after those red runs except the README wording edit, so no new red run was needed.

FINAL sbt check TOTALS (log /home/majorandres/scholarchain/modules/rag/target/r1-rag-check.log): projects passed 337, 212, 204, 201, 191, 112 (rag), 57, and storage 270 with 1 ignored (the AwsStoresContractSuite). The integration-tests project shows 50 passed with 1 ignored. I did not map every number to a project name except rag and storage. Failures 0 everywhere. rag: 112 passed, 0 failed, 0 skipped, 0 ignored (spec lines: Chunker 12, FixtureSpec 6, SemanticContext 13, Templates 25, VoyageEmbeddingPort 19, FixtureReplay 10, EmbedMain 22, RealUnits 5).

EXACT NEW WORDING
Summary lines (after the `voyageCalls=... batches=... tokens=...` line):
- `unusableTokens=0 billedTokens=400`
- `batchesMeans: input batches of up to 128 units of one index, counted whether skipped or not; it is not the call count (voyageCalls is)` (128 is `embedding.batchSize`)
- after the elapsed line, `rateMeans:` is one of: "every unit was embedded, so unitsPerSecond is embedding throughput"; "no unit was embedded, so unitsPerSecond is the speed of skipping, not embedding throughput"; "unitsPerSecond counts skipped units too, so it is not embedding throughput; use tokensPerSecond or a run with skipped=0".
Usage text (`EmbedMain.UsageText`, printed with every usage error): the three `usage:` lines, then
`exit codes: 0 done; 1 failure (an embedding call failed, or a vector lookup or put still failed after retries, or the consecutive-failure limit or token cap stopped the run, or a ledger, reject-file or manifest write failed); 2 usage, configuration or key problem; 3 run finished with no failure but some units rejected`

Prompt and schema versions: no prompt or schema changed in R2.
Allowed plan operations: unchanged in R2.
Benchmark results: not run (no retrieval or groundedness benchmark in R2; no Voyage call allowed).
