PREFLIGHT: PASS (all 5 checks below pass, plus the read-only AWS-state checks). I made no AWS write and used only scholarchain-ro. I did not update reports/deployments/2026-11-23-course.md. I have no Edit tool and a whole rewrite of its ~209 lines risked losing sections, so the orchestrator should archive this report or ask me for the rewrite.

STATUS: BLOCKED-ON
OWNER: deploy-engineer
WORK ORDER: Phase 14, AP7 run 8. Read-only preflight 10 of plan p14-ap7-analytics-on-11 at commit 89712b4e3e39. Prepare the human's command block.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN (all read-only):
- git status --porcelain, git rev-parse HEAD, git rev-parse origin/master
- ls, stat, date, cat of the plan record and package-record.json
- sha256sum on the .tfplan and the three jars; grep -c counts on the plan .txt (never read directly)
- grep -a -o on the spark jar for class names
- jq and grep on scripts, and the Read tool on the preflight-9 report
- aws emr list-clusters --active and describe-cluster
- aws stepfunctions list-state-machines and describe-state-machine (definition piped to jq for state names only)
- aws s3api list-buckets (names masked), list-objects-v2 (raw, artifacts, graph)
- aws s3 cp of run 7's run-manifest.json to stdout, then jq and sed to show only the `inputs` object with bucket names masked
- Guard block: one compound command (sha256sum on the three jars, then `unzip -l ... | grep -E "spark/(ExportsMain|RunDiscovery)" | head`, with cd) was blocked by class G1 ("writing, moving, or deleting the repository root"). I did not retry that form. I ran sha256sum alone and `grep -a -o` on the jar instead, which are different commands and not a bypass. `unzip -l` was therefore not run. This is a guard false positive worth recording.
- Not run: any AWS write, deploy, other profile, or read of ~/.aws.

TEST RESULTS: none run (not applicable).

VALIDATION RESULTS:
1. Plan record vs approval: PASS
   - The .tfplan sha256 is dbe45dc896dea6114caecf13a0e6d84b8e2653b4ffde8602a55bf6e8ad9c2429. It equals the approved value and the record's plan_sha256.
   - Record: commit 89712b4e3e3998966dddd40e5d2ebcb1e05fe818, image_tag 89712b4e3e39. HEAD equals origin/master (both 89712b4e...). `git status --porcelain` is empty.
   - Record fields: tree_infra_scripts clean, tree_all clean, analytics true, runtime false, primary m5.xlarge, us-east-1, account_matches_bootstrap=yes, line "Plan: 2 to add, 1 to change, 1 to destroy."
   - Age: created_utc 23:16:23Z. At my check (epoch 1795562282) it was about 100 s old, far under 12 h.
   - mtime: .tfplan epoch 1795562182, record epoch 1795562183. The plan is 1 s older than the record, within the 2 s rule.
   - Plan text counts: "will be created" 1, "must be replaced" 1, "will be updated in-place" 1, "will be destroyed" 0. This matches the approved summary (the replacement is the scaling policy, one in-place change, no stateful or IAM change). I did not read the in-place diff, so ExportsStage TimeoutSeconds 1800 and the Catch are the human's description, not observed by me.
2. Package record: PASS
   - package-record.json: commit 89712b4e..., tag 89712b4e3e39, tree clean, createdUtc 2026-11-24T23:15:50Z.
   - The three local jars exist and their sha256 equal the record: hadoop dc5a22c4...19df, entity-resolution 60ef7cf9...c746, spark 9b1629b3...156f.
   - The spark jar holds these classes: org/scholarchain/spark/ExportsMain.class, ExportsMain$.class, RunDiscovery.class, RunDiscovery$.class, RunDiscovery$Candidate(.class/$.class), RunDiscovery$Resolved(.class/$.class).
   - The spark jar sha differs from run 7's recorded jarSpark (3ab5c527...). That is expected, since the commit changed.
3. AWS state, read-only: PASS
   - `emr list-clusters --active` returns 0 clusters. Cluster j-01516653US0PWGNTJM53 is TERMINATED.
   - The current state machine scholarchain-course-pipeline has no ExportsStage. StartAt is J01DblpExtract. States: J01DblpExtract, J02SourceNormalize, J03ExactIdentifierIndex, J04ExactIdentifierJoin, J05BlockingKey, J06CandidateJoin, J07PublicationTeam, J08CoauthorPairExpansion, J09GraphCandidateExport, EntityResolutionStage, SparkStage, PipelineSucceeded, PipelineFailed. SparkStage has TimeoutSeconds 9000 and Next PipelineSucceeded. The in-place change therefore applies.
   - Raw DBLP input exists: raw/dblp/dblp.xml.2026-11-01/subsets/tier-small/dblp-tier-small.xml.bz2, 7,189,056 bytes. It is the only object in the raw bucket, the same as for run 7.
   - Artifacts bucket: jars/ and wrappers/ hold tags 2f899a8e90c2, 3c833877596c, 5bce77e7b5b5, a57926ac2127, aedb1ea00cd2 and eb0d885dd941. There is no 89712b4e3e39 prefix yet, so `--upload-only` will create it.
   - Graph prefix has exactly one run directory: graph/run=sc-run-v1-eab9ab34e0ad26ebb7e4437d3afe1013702754daccef11ecfd292505ebd5f9e8/ (run 7's).
   - Run 7's run-manifest `inputs` suffixes: j09Dir ends `run=sc-run-v1-0d87609f6ecf994b3a82e9cda7a160bb2104b65ec4f4b197ce2c09e03190eb1b`; erDir ends `run=sc-run-v1-0d87609f6ecf994b3a82e9cda7a160bb2104b65ec4f4b197ce2c09e03190eb1b`.
   - The run segment comes from sha256 of commit, run label, slice and manifest values. Run 8 has a different commit and label, so its j09/er segment will differ and discovery should match only run 8's own Spark run. Run 7's graph run has no load-manifest.phase6.json (it predates exports) and stays unexported. The pipeline script counts only runs whose manifest is at or after this execution's start minus 120 s, so run 7's run will not enter runIdsFound or runIdsWithoutPhase6Manifest. It will appear only in `graphPrefixes` (count 2).
4. Set-aside check
   - Overwritten by run 8: deploy-record.json (plan 9, commit 2f899a8e90c2), upload-record.json (tag 2f899a8e90c2), pipeline-record.json (run ap7-tier-small-7). deploy.sh and the pipeline script write no other fixed-name files, except the apply log, whose name is plan-specific (below).
   - Targets deploy-record-p14-ap7-analytics-on-9.json, upload-record-2f899a8e90c2.json and pipeline-record-ap7-tier-small-7.json do not exist yet. apply-p14-ap7-analytics-on-11.log does not exist yet.
   - package-record-2f899a8e90c2.json already exists, so run 7's package record is set aside. The current package-record.json is run 8's and needs no copy.
5. Script options verified in the headers and parsers
   - deploy.sh: --plan-record, --approved-sha256, --no-push, --out-dir.
   - run-bounded-pipeline.sh: --upload-only, --package-record, --out-dir, --profile NAME, --slice, --run-label, --timeout-seconds, --poll-seconds (minimum 5), --stop-on-timeout.
   - The dblp-only stage args now include exports.json. The script's step list ends with exports.

ASSUMPTIONS:
- The caller account matches the bootstrap account per the record (account_matches_bootstrap=yes). I did not compare it independently.
- The script resolves bucket names from Terraform outputs. I found the buckets by name suffix in list-buckets, and all names were masked in output.
- I assume the stage list the script reads (Terraform output "stages") will include exports after the apply.

RISKS:
- ExportsMain is unmeasured. The 1800 s state-machine timeout may be tight or loose.
- The first end-to-end exports run could fail on its discovery step. Evidence stays in S3 and in EMR step logs.
- Cost: bound $9 (K25). The phase total before run 8 is about $4.45, per the run-7 preflight note, which leaves about $4.5.
- The cluster idles out 30 min after the last step.
- Run 7's graph run stays unexported and must not be loaded.

MANUAL ACTION REQUIRED: the human runs the block below in a plain shell from the repository root. Fill in `<admin profile>` (the `--profile` value for the pipeline command is the stage-args profile `dblp-only`).

```
set -o pipefail
R=/tmp/claude-1001/phase-14-records
cp -n $R/deploy-record.json   $R/deploy-record-p14-ap7-analytics-on-9.json
cp -n $R/pipeline-record.json $R/pipeline-record-ap7-tier-small-7.json
cp -n $R/upload-record.json   $R/upload-record-2f899a8e90c2.json
AWS_PROFILE=<admin profile> bash scripts/deploy.sh --plan-record /tmp/claude-1001/phase-14-plans/p14-ap7-analytics-on-11.record --approved-sha256 dbe45dc896dea6114caecf13a0e6d84b8e2653b4ffde8602a55bf6e8ad9c2429 --no-push --out-dir $R 2>&1 | tee $R/apply-p14-ap7-analytics-on-11.log; echo "deploy exit=$?"
AWS_PROFILE=<admin profile> bash scripts/run-bounded-pipeline.sh --upload-only --package-record $R/package-record.json --out-dir $R; echo "upload exit=$?"
AWS_PROFILE=<admin profile> bash scripts/run-bounded-pipeline.sh --profile dblp-only --slice tier-small --run-label ap7-tier-small-8 --package-record $R/package-record.json --timeout-seconds 12600 --poll-seconds 60 --stop-on-timeout --out-dir $R; echo "pipeline exit=$?"
```

Notes on the block:
- The deploy command is the same as run 7's, with the plan-11 record and sha256. With `set -o pipefail`, the first echo shows deploy.sh's status through the tee.
- Do not terminate the cluster before `pipeline exit=` appears (K20). `--stop-on-timeout` stops only the Step Functions execution.
- After `pipeline exit=`, the human may terminate the new cluster with the admin profile, or let it idle out after 30 min.

Expected run 8 timeline and cost (estimates, exports unmeasured):

| Phase | Time |
|---|---|
| Cluster to ready | ~5 min |
| Hadoop and ER | ~15 min |
| Spark | ~20 min (run 7 spark was about 20 min of its 40 min total) |
| Exports | 5-15 min |
| **Total** | **~1 h** |

- Cost is about $0.72-0.96 per hour, plus a possible TASK node from managed scaling, so roughly $0.8-1.0 for the run, plus NAT at about $0.05 per hour.
- If the cluster is left to idle out, add 0.5 h at the same rate.
- The execution timeout is 12600 s (3.5 h), which is the worst-case bound at about $3.4 and stays within the $9 bound.

After-run checks (read-only, for the orchestrator and me to do once the human reports `pipeline exit=`):
1. The exports step's driver stdout (EMR step log in the logs bucket) has the line `exports: discovered run root`, naming the same graph run as run 8's Spark run.
2. `load-manifest.phase6.json` exists at the new run root, and `load-manifest.json` at the run root has schemaVersion 2.
3. `export/export-report.json`: read `notExported` and `export.mentions.*`.
4. `export/semantic-units/collaboration-community.jsonl` exists.
5. `pipeline-record.json` has finalState SUCCEEDED, `runIdsFound` with exactly one ID (the new run), and `runIdsWithoutPhase6Manifest` empty. Also check that `graphPrefixes` has 2 entries and the state machine now has ExportsStage after SparkStage.
6. The cluster state (TERMINATED or idle) and the cost log.

BLOCKED-ON OWNER: human (the AWS writes: apply of plan 11, upload, pipeline run)
BLOCKED-ON EVIDENCE: the command block above, with preflight PASS on plan p14-ap7-analytics-on-11 (sha256 dbe45dc8...2429, commit 89712b4e3e39)
NEXT GATE: the human runs the block and reports the exit codes. Then I verify read-only (deploy-record, upload-record, pipeline-record, the state machine, the cluster, and the after-run checks above) and update the deployment report.

Deployment record: commit 89712b4e3e3998966dddd40e5d2ebcb1e05fe818; plan sha256 dbe45dc896dea6114caecf13a0e6d84b8e2653b4ffde8602a55bf6e8ad9c2429; account `<account-id>`; Region us-east-1; environment course.
Revisions and digests: none observed (--no-push; no image push). The spark jar sha256 is 9b1629b3...156f, as listed in the package record.
Health and smoke results: not applicable (runtime off, no service). The state machine, run 8's cluster, and the exports outputs are not yet observed.
Alarms: not re-checked this pass.
Rollback actions: none.

---
Orchestrator notes (not part of the agent's report):
- The cost line in RISKS is out of date. The agent took "about $4.45" from the run-7 preflight. The cost log's
  total after run 7 is about $5.36, plus NAT since then (about 5 h, about $0.25), so about $5.6 before run 8. That
  leaves about $3.4 under the $9 bound. Run 8's worst case of about $3.4 (12600 s at up to $0.96/h, plus 30 min idle)
  would just about reach the bound. The expected run is about $1.
- The agent's G1 block: a compound `cd ...; sha256sum ...; unzip -l ... | grep` was blocked as a write to the
  repository root. This looks like a false block. The agent did not retry it; it used `grep -a -o` on the jar to find
  the class names instead (a read, the documented "different literal read" class). Carried to the gate with the
  other guard notes.
- The agent did not update the deployment report (no Edit tool; a whole rewrite was a risk). It will update the
  report after run 8 along with the result.
- In the block given to the human, the orchestrator fills in `<admin profile>` with the human's admin profile name,
  as in earlier blocks.
