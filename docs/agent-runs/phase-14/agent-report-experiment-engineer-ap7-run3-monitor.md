STATUS: FAILED (run 3 steps j01 to j09 and entity-resolution PASSED. The spark step FAILED 30 s after it started, and the execution ended FAILED.)
OWNER: experiment-engineer
WORK ORDER: Phase 14 AP7 run 3 (ap7-tier-small-3), read-only monitoring through entity-resolution. This includes the coordinator's added j06, ER stdout, ER S3 output and "is empty j06 expected" questions.
FILES CREATED: none in the repository. Scratch scripts and copies are under /tmp/claude-1001/phase-14-exp/ (w3.sh, w3b.sh, r3.sh, w-spark.sh, s3sum.sh, er-breakdown.py, getsum.sh, curated-list.txt, logs/run3/*).
FILES MODIFIED: none
COMMANDS RUN: read-only under timeout with the default scholarchain-ro profile and literal arguments: emr list-clusters, list-steps, `emr wait step-complete` (waiter on each step); stepfunctions list-state-machines and list-executions; s3 ls, s3 cp and `s3api wait object-exists` on the logs and curated buckets; gunzip; python3 -I on scratch files; greps and Reads of the READMEs and stage-args. No bucket names, ARNs or account numbers were printed.
Two guard blocks occurred, and I did not work around them. Both were false positives:
  1. W4: `cat > l3.sh <<EOF` after a `cd`, a relative write target. I used the Write tool with an absolute path.
  2. X1: an awk program with `$` after `(`. I moved the logic into a Python script file.
TEST RESULTS: not applicable
VALIDATION RESULTS:

1. Check 1. Cluster j-029330611UKGM3EJPCIQ (the only active cluster). j01-dblp-extract (s-0101039PGJEVORM1HMY) went RUNNING at 19:09:15.675 -06:00 (01:09:15.7Z), 1.3 s after the execution start. It COMPLETED at 19:11:00.2 (105 s).

2. Step table, run 3 (times -06:00, 2026-11-23; the same instants are +6 h in UTC on 2026-11-24)
| # | Step | Step id | State | Start | End | Duration |
|---|---|---|---|---|---|---|
| 1 | j01-dblp-extract | s-0101039PGJEVORM1HMY | COMPLETED | 19:09:15.7 | 19:11:00.2 | 104.5 s |
| 2 | j02-source-normalize (no-op) | s-0674764MB8FSB6JP230 | COMPLETED | 19:11:05.2 | 19:11:07.4 | 2.1 s |
| 3 | j03-exact-identifier-index | s-01106343JDMOPBJWVV5X | COMPLETED | 19:12:05.5 | 19:13:11.7 | 66.2 s |
| 4 | j04-exact-identifier-join | not captured | COMPLETED | 19:14:10.8 | 19:15:08.9 | 58.1 s |
| 5 | j07-publication-team | s-047896414BXVD8Y23U40 | COMPLETED | 19:15:13.4 | 19:16:07.5 | 54.1 s |
| 6 | j08-coauthor-pair-expansion | s-02325642YZ9GI077O55I | COMPLETED | 19:16:19.6 | 19:17:25.7 | 66.1 s |
| 7 | j05-blocking-key | s-039528041V3C6YC0KFI | COMPLETED | 19:18:07.8 | 19:19:59.9 | 112.1 s |
| 8 | j06-candidate-join | s-0100700T2M8H9UC4MSL | COMPLETED | 20:04.4 (19:20:04.4) | 19:20:44.5 | 40.1 s |
| 9 | j09-graph-candidate-export | s-021633622I9ECLALY1XZ | COMPLETED | 19:21:09.5 | 19:23:43.6 | 154.1 s |
| 10 | entity-resolution | s-01508791MKJRMQ93TZKL | COMPLETED | 19:24:08.174 | 19:25:08.239 | 60.1 s |
| 11 | spark | s-072389016F3WEHJ3N16G | FAILED | 19:26:03.340 | 19:26:33.476 | 30.1 s |
Step Functions execution pipeline-aedb1ea00cd2-20261124T010914Z: FAILED, stop 19:26:59.2 -06:00 (01:26:59Z).

3. Counter comparison against run 2 (j01, j07, j08, j09). They match exactly. I compared every counter in run 2's report:
   - j01: all 18 counters equal, e.g. WORKS_EMITTED 56345, MENTIONS_EMITTED 281190, REJECTED_RECORDS 2.
   - j07: ACCEPTED 56345, TEAMS and AUTHOR_PAPERS 56345 and 281190, COAUTHORS_TRUNCATED 1685, OVERSIZE_AUTHOR_TEAMS 22, REJECTED 5, WORKS_WITHOUT_AUTHORS 27, max team 133.
   - j08: EMITTED_PAIRS 751715, OVERSIZE_PAIRS 69106, OVERSIZE_TEAMS 22, max expansion 8778.
   - j09: all 14 EXPORTED_* counters equal, e.g. EXPORTED_COAUTHOR_PAIR_CANDIDATES 751715 and EXPORTED_EXACT_IDENTIFIER_GROUPS 140383.
   j06 also matches run 2 (item 4).

4. j06-candidate-join, run 3
   - Stdout counters: INPUT_RECORDS 10253, ACCEPTED_RECORDS 10253, SAME_SOURCE_PAIRS_SKIPPED 8385237, SAME_WORK_PAIRS_SKIPPED 725. No PAIRS_EXPANDED, CANDIDATES_EMITTED or DUPLICATE_CANDIDATES counter is printed, because those counters were never incremented. Result PASS.
   - S3 output under run 3 (run segment sc-run-v1-5923b88138eb1e5f7ab8a46b8793d1f6799c75292f16398c6754fb573b4c5f76): 1 object, 0 bytes, named `_SUCCESS`. There is no part file and no empty part file.
   - Run 2's prefix, for comparison: also 1 object, 0 bytes.
   - Against run 2: SAME_SOURCE_PAIRS_SKIPPED 8385237 and SAME_WORK_PAIRS_SKIPPED 725 are identical, and the output is identical (0 pairs).

5. ER step stdout, run 3 (the full stdout reached S3 only after the first check. Early reads showed a partial copy that ended at STEP 6)
```
STEP 2/2 run: the wrapper's sha256 matches
java /usr/lib/jvm/jre-17/bin/java (major 17)
node memory 15791 MB, java heap 11053 MB
input j01-dblp-extract objects=20 bytes=37356381
input j04-exact-identifier-join objects=5 bytes=15726677
input j05-blocking-key objects=24 bytes=14597769
input j06-candidate-join objects=1 bytes=0
input j07-publication-team objects=11 bytes=58787718
chain input 126468545 bytes, free disk 28129656832 bytes
STEP 6/7 resolve: org.scholarchain.entityresolution.cli.Main resolve (heap 11053 MB)
policy er-policy-v2 run sc-run:v1:7913d5187ab883134178a9503dd3fb824f06985dc836bac07741e2574ae5e963
researcher decisions 6910, unresolved 21 ; work decisions 0, unresolved 0, rate 0
output files=9 bytes=17776129
RESULT: PASS entity resolution wrote 9 objects (17776129 bytes) to the resolved prefix
```
   K17 live check: PASSED. The java line is `java /usr/lib/jvm/jre-17/bin/java (major 17)`, the wrapper sha256 line is `the wrapper's sha256 matches`, and the ER step took 60.1 s with no heap problem. (The jar sha256 fetch line has no separate output line. The step passed.)

6. ER output in S3, under resolved/er-resolve/snapshot=dblp.xml.2026-11-01/run=sc-run-v1-5923b881...5f76/: 9 objects, 17776129 bytes in total.
| Subfolder | Objects | Bytes |
|---|---|---|
| (root) summary.json | 1 | 4190 |
| assignments | 1 | 17186855 |
| conflict | 1 | 565122 |
| conflict-links | 1 | 18192 |
| unresolved | 1 | 1690 |
| accepted | 1 | 20 |
| invalid-input | 1 | 20 |
| never-compared | 1 | 20 |
| rejected | 1 | 20 |

   summary.json fields:
   - policyVersion er-policy-v2, featureVersion f1, acceptThreshold 0.9, rejectThreshold 0.4, entities 337535 (281190 mentions + 56345 works), neverComparedEntities 0.
   - assignmentsByKindPath: researcher.exact_id 250678, researcher.singleton 30512, work.singleton 56345. The researcher sum is 281190, which equals the mention count.
   - decisionsByKindPathOutcome: researcher exact_id CONFLICT 6889 and UNRESOLVED 21, work none. The unresolved rate is 21 of 6910.
   - conflictsByKindReason: researcher.exact_group_conflict 6889, cluster_cannot_link.two_orcids 143, two_dblp_homepages 46, same_source_work 3.
   - Cluster edges 296120, of which 295928 merged. Shared canonical ORCIDs 14, displaced clusters 0. Suspect-identifier groups 1 (8 members, above1Percent false).
   - adjudicationCache is `{"used": false}`. The 20-byte parts (accepted, rejected, invalid-input, never-compared) are empty-part sized.
   - Exact counters: exact.complete.groups.dblpname 115777, exact.complete.groups.orcid 24606, exact.conflict.groups.dblpname 532 (matches j09 EXPORTED_EXACT_IDENTIFIER_CONFLICTS 532).

7. Is an empty j06 expected here? Yes, it is the designed behavior for this single-source slice. This is my reading of the code and docs. I did not test it.
   - modules/hadoop/README.md:220 states the same-source skip (E2). A pair whose two members share a source dataset is skipped before any feature is computed. `hadoop.skipSameSourcePairs` defaults to true (the config table, README:384). The reason given is "Within a source its own identifiers are authoritative... Phase 5 matches across sources only."
   - CandidateJoinJob.scala:35 and :287 show the same default and the `--skip-same-source-pairs` override.
   - The dblp-only stage-args (scripts/emr/stage-args/dblp-only/j06-candidate-join.json) pass no override flag, so the default of true applies. Every DBLP member has the same source, so all 8385237 pairs are skipped. The skipped pairs are not counted in PAIRS_EXPANDED (README:220), so a zero-pair output with a `_SUCCESS` marker fits.
   - ER with zero candidates: modules/entity-resolution/README.md says nothing explicit about zero candidates. I found no statement for or against it. The README does say the J06 `candidates/` input is streamed (line 187), that `assignments/` holds one entry for every mention and source work (line 196), and that a singleton takes its own identifiers (line 283). Line 364 notes that J05 collapses complete exact groups before J06.
   - The counts are consistent with an output of only exact-identifier groups and singletons. All researcher assignments are researcher.exact_id (250678) or researcher.singleton (30512), and all works are singletons. All decisions are exact_id CONFLICT or UNRESOLVED, with no fuzzy-path outcome. The accepted and rejected parts are 20 bytes, which is empty. neverComparedEntities is 0.
   - Caveat: this run therefore exercises none of ER's fuzzy matching or adjudication, and the adjudication cache is unused.

8. Spark FAILED (after ER passed). The spark step went RUNNING at 19:26:03.340 -06:00 and FAILED at 19:26:33.476, 30 s later. EMR FailureDetails: "Unknown Error.", no message. The cause is in its stderr, which reached S3 about 3 minutes after the step ended. Stdout.gz was not uploaded at 01:29:42Z. I did not look again.
   - stderr, YARN diagnostics: `User class threw exception: java.util.NoSuchElementException: key not found: sha256`.
   - The stack is ujson.Obj.apply, then `org.scholarchain.spark.Inputs$.identity(Inputs.scala:243)`, then Pipeline$.execute (Pipeline.scala:194), then Main.main. YARN final status FAILED, "Command exiting with ret '1'".
   - Inputs.scala:227 and :243-244 read `summary("adjudicationCache")("sha256")` and `("path")` from ER's summary.json. In run 3 that object is `{"used": false}`, as item 6 shows. So Spark requires an adjudication cache that ER does not write when it did not use one. This is a contract mismatch between Spark's input reader (spark-engineer) and ER's summary (entity-resolution-engineer). I did not run anything to confirm the exact key.
   - There is also an earlier `java.lang.UnsatisfiedLinkError ... NativeCodeLoader.buildSupportsOpenssl()` at stderr line 14. It appears before the YARN attempts, and I did not read around it. It is probably a benign warning, but I did not check.
   - Spark never read the graph inputs, so there is no Spark output and no run IDs.

ASSUMPTIONS: j04's step id was not captured (the table lists its times only). The cluster is j-029330611UKGM3EJPCIQ and the state machine is the first one listed. The ER stdout read came from S3 after the log upload lag. I took the check-1 start time from list-steps.
RISKS: j-029330611UKGM3EJPCIQ is WAITING and costs about $0.72/h (K9). It auto-terminates after 30 idle minutes (about 19:56 -06:00) unless the human acts. The next run needs a fix in Spark (spark-engineer) or ER (entity-resolution-engineer), plus a new commit, upload and label (ap7-tier-small-4). The raw-bucket and curated outputs of run 3 stay as run evidence and I deleted nothing.
MANUAL ACTION REQUIRED: the human decides whether to terminate the cluster (an AWS write) or let it idle out. The human also decides whether to retry Spark on the same ER output. That needs a fixed Spark jar and a new approved plan, because a new label changes the run ID.
BLOCKED-ON OWNER: spark-engineer and entity-resolution-engineer, both via the orchestrator, for the contract fix. The human, for the cluster and the retry.
BLOCKED-ON EVIDENCE: spark step s-072389016F3WEHJ3N16G stderr, `NoSuchElementException: key not found: sha256` at Inputs.scala:243. The Inputs.scala source reads `cache("sha256")`. ER summary.json (run 3) has `"adjudicationCache": {"used": false}`. The logs are at /tmp/claude-1001/phase-14-exp/logs/run3/ (the spark stderr is s-072389016F3WEHJ3N16G.stderr.gz).
NEXT GATE: the human's decision on the cluster and the fix. Then a new run, ap7-tier-small-4, from a committed commit.

Check record (UTC, 2026-11-24)
- 01:11:51 check 1: cluster found WAITING.
- 01:11:56 j01 COMPLETED. It had RUNNING since 01:09:15.7.
- 01:12 to 01:23: waiter calls on j03, j04, j07, j08, j05, j06 and j09, all rc=0. j09 ended 01:23:43.
- 01:25:08 ER ended COMPLETED. 01:25:44 the first ER log read was partial.
- 01:26:03 spark RUNNING. 01:26:25 seen RUNNING. 01:26:33 spark FAILED. 01:26:59 the execution FAILED. 01:27:25 seen FAILED.
- 01:27 to 01:30 j06, ER-output, README and spark log reads. The spark stderr was read at 01:29:42, and the final ER stdout at 01:30:00.

Run record: commit aedb1ea00cd2bd118118cb8211c524f8ba2e92fe, profile dblp-only, slice tier-small, snapshot dblp.xml.2026-11-01, Region us-east-1, label ap7-tier-small-3, execution pipeline-aedb1ea00cd2-20261124T010914Z (01:09:14Z to 01:26:59Z, 17 min 45 s), cluster j-029330611UKGM3EJPCIQ, run segment sc-run-v1-5923b88138eb1e5f7ab8a46b8793d1f6799c75292f16398c6754fb573b4c5f76, ER run ID sc-run:v1:7913d5187ab883134178a9503dd3fb824f06985dc836bac07741e2574ae5e963. Raw results: the EMR step logs under emr/j-029330611UKGM3EJPCIQ/steps/ in the logs bucket, and the Hadoop and ER outputs in the curated bucket. pipeline-record.json was not read (the script writes it at the end).
Failed runs: run 3 failed at spark (this report). Run 1 (K12) and run 2 (the Java 8 failure at ER) were recorded earlier.
