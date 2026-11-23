STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 13, wave 5. Read-only adversarial review of the whole Phase 13 change (the working tree against HEAD `e793020`, which equals the Phase 11 accepted commit `d5f0f0d` apart from `phase-11/commit.txt`)
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: All reported, none observed by me. `logs/w4-check.log` shows CHECK-GATE 1 to 5 PASS, `RESULT: PASS every gate passed`, rc=0, and sbt `[success]` in 972 s. The hook suite reports 675 cases: 672 pass, 0 fail, 3 open. The local smoke test reports 6 of 6 PASS (`logs/w4-smoke-local.log`). The local load client reports 10 of 10 returned 200. The two human plans report p13-off 160/0/0 (sha256 5c6b8a09…) and p13-on 194/0/0 (sha256 264e6012…).
VALIDATION RESULTS: I read every script, wrapper, stage-argument file and changed Terraform file in full or at the changed lines. I read all ten diffs, the agent reports, and the plan texts and records in /tmp/claude-1001/phase-13-plans/. I re-read the cited lines for every finding below, and I dropped any candidate that did not hold.
ASSUMPTIONS:
- `$context.identity.userArn` and `overwrite:header.` are taken as valid HTTP API parameter-mapping syntax, from my knowledge of the AWS documentation. I did not fetch the documentation.
- J3's phrase "the Phase 14 deploy" is read as covering AP7 step 6.
RISKS:
- The tree is dirty whenever any untracked path exists. Today that includes `docs/agent-runs/phase-14` to `phase-17`, and later each new `archive-evidence.sh` folder. Every deploy, pipeline run and experiment then refuses until those paths are committed. This is correct behaviour, but it is operational friction in Phase 14 and 15.
- Several things are still unverified until AWS: the gateway mapping, curl SigV4 with a session token, `hadoop jar` classpath conflicts on EMR, ER copy-in disk space on `/mnt`, ER copy-out of about 2.1 GB inside the 3300 s wrapper limit, and whether the default AWS smoke question names a researcher who is in tier-small.
MANUAL ACTION REQUIRED: The human must clarify J3 against AP7 step 6 (finding 5). After the repair round, the human reruns both plans (J1).
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The repair round for findings 1 to 7, then `scripts/check.sh` again (J1 changes Terraform, finding 2 changes storage), then the human reruns `plan.sh` twice, then a re-review.

VERDICT: REQUEST_CHANGES

FINDINGS (ranked, most severe first)

1. **MAJOR. `scripts/deploy.sh:162-169`.** deploy.sh never checks the tree state stored in the plan record.
   - **Failing input:** `/tmp/claude-1001/phase-13-plans/p13-on.record` holds `commit=e7930203…`, `tree_infra_scripts=dirty`, `tree_all=dirty`, and `created_utc` 17:45Z. Within 12 hours the human runs `git stash -u`, which leaves a clean tree at the same HEAD. Then `deploy.sh --plan-record p13-off.record --approved-sha256 5c6b… --no-push` passes every check. With `--no-push` the package record is not checked at all.
   - **Impact:** It applies Terraform built from uncommitted code that is now discarded. Both `deploy-record.json` and the plan record name a commit that cannot reproduce the deployed infrastructure. This breaks provenance and the orchestrator's rule "derived only from the approved commit". `infra/terraform/README.md` "Human steps" 4 also plans without `--require-clean`.
   - **Owner:** infra-engineer.
   - **Verification:** I read deploy.sh lines 162-190 (only the commit and image_tag fields are compared) and the p13-on.record content.

2. **MAJOR. `modules/storage/src/main/scala/org/scholarchain/storage/NeptuneLoading.scala:135-153`, together with `:243-252`, `:282-293` and `:211-213`.** G15 is incomplete. `reloadBlock` blocks only when the latest attempt is RUNNING.
   - **Failing input 1:** A load hits the bounded wait. The stage is closed FAILED with "load … may still be running in Neptune" (`:283`). A later `--reload` sees FAILED, does not block, and starts a second job queued behind the live one.
   - **Failing input 2:** `GetLoaderJobStatus` fails and the stage is closed FAILED with the loadId (`:243-252`). Same result.
   - **Failing input 3:** `ledger.annotate` throws after `StartLoaderJob`. The record stays RUNNING with no loadId, and a reload is not blocked.
   - **Impact:** "`--reload` refuses while a load job runs" fails in the most likely real case, a slow load on db.t4g.medium. `Phase13LoaderSpec` covers only the RUNNING cases (lines 145-209).
   - **Owner:** storage-engineer.
   - **Verification:** I read reloadBlock, runJob and resolveJob (`LoadService.scala:610-623`), plus the spec's test list.

3. **MAJOR. `infra/terraform/envs/course/main.tf:183-196` and `modules/emr/variables.tf:53-57`, with `scripts/plan.sh:135-139`.** J1 is confirmed:
   - **The variable is not exposed:** `master_instance_type` is not passed or exposed at the root.
   - **The override would go unrecorded:** plan.sh passes only toggles and `image_tag`. An override could reach Terraform only through an unrecorded `TF_VAR_`.
   - **Impact:** AP7 cannot use m5.xlarge without an ad-hoc edit, and the plan record would not show the override.
   - **Fix:** Expose a root variable with the default unchanged and a validation allowlist (for example `m5.large|m5.xlarge`). Add a recorded plan.sh option, or record it in `NAME.record`. Put the override in the AP7 sequence and the cost table.
   - **Owner:** infra-engineer.
   - **Verification:** grep of envs/course shows no `master_instance_type`; I read the module call.

4. **MAJOR. `scripts/deploy.sh:280`, `scripts/plan.sh:135-139`, `scripts/cleanup.sh:262`.** U2 is violated: the account ID reaches terminal output.
   - **deploy.sh:** `terraform apply` prints resource IDs and the Outputs block (`bucket_names`, `ecr_repository_urls`, `deployment_role_arn`, `secret_arns`) unmasked.
   - **plan.sh:** It tees the full plan to stdout, and the bucket names in p13-on.txt contain the account ID.
   - **cleanup.sh:** It prints `terraform output -json bucket_names`.
   - **Impact:** Both READMEs claim the scripts "never print … the account number" (`infra/terraform/README.md:319`, `README.md:383`). Terminal output pasted into evidence would leak the ID.
   - **Fix:** Pipe the terminal copy through `sc_mask_registry`, and keep the raw text only in the 0600 file.
   - **Owner:** infra-engineer.
   - **Verification:** outputs.tf lines 1-94, and the p13-on.txt Outputs section starting at line 6424.

5. **MAJOR. `infra/terraform/README.md:553` (AP7 step 6).** The Phase 14 runtime-on deploy uses `--smoke-health-only`, but J3 says "never used for the Phase 14 deploy, which runs the full smoke test".
   - **The conflict:** As sequenced, the data is loaded only after this deploy (step 7). The full smoke inside deploy.sh would therefore exit 5.
   - **Impact:** The final report's Phase 14 sequence contradicts a human decision.
   - **Fix:** Either the human clarifies that J3 means a later re-deploy, or the sequence changes (for example, accept exit 5 at step 6 and use step 8 as the gate).
   - **Owner:** infra-engineer, plus a human decision routed by the orchestrator.
   - **Verification:** decisions.md J3 and the AP7 block.

6. **MAJOR. `README.md:458-487` (section 9).** The R4 known limit required by J6 is missing.
   - **What must be stated:** "Past 10,000 name matches the answer abstains as RESEARCHER_NOT_FOUND."
   - **Evidence:** A grep for `RESEARCHER_NOT_FOUND|10,000` in README.md finds nothing.
   - **Code check:** I confirmed the behaviour itself: `Resolver.scala` diff line 103, and the test at `RepairW4R1Spec` line 458.
   - **Owner:** documentation-engineer.

7. **MAJOR. `docs/agents.md`, the proposed backstop paragraph (diff-factory.patch lines 116-130).** J4's auto-mode known limit is not recorded. The text still says every form "still needs a permission prompt".
   - **The conflict:** The factory report (line 54) itself says auto mode weakens the prompt backstop, and grep finds no "auto mode" in docs/agents.md.
   - **Impact:** The constitutional document overstates a security backstop.
   - **Owner:** factory-engineer (the human ratifies).

8. **MINOR. Missing timeouts on Terraform's AWS calls.** These calls have no `timeout`:
   - `plan.sh:127-139`: init and plan;
   - `deploy.sh:210, 217-218, 243, 287, 300`: init and outputs;
   - `run-bounded-pipeline.sh:216-224`;
   - `archive-evidence.sh:230-234`.

   This contradicts U2 and the README claim "wraps every AWS call in a timeout". Owner: infra-engineer.

9. **MINOR. `scripts/emr/er-resolve.sh` (it writes to S3 at :260), `hadoop-job.sh` and `fetch-and-run.sh` have no `CLAUDECODE` refusal.** U1 lists `scripts/emr/*.sh`. An empty profile is legitimate on the node, so document that exception, but add the CLAUDECODE check. Owner: infra-engineer.

10. **MINOR. `scripts/check.sh:109`.** Gate 2 does not shellcheck `experiments/**/*.sh` or `load-tests/*.sh`, which include AWS-writing runners. Owner: infra-engineer.

11. **MINOR. `run-bounded-pipeline.sh:451-453`.** `runIdsFound` lists every `graph/run=` prefix in the bucket. After a second run, the record cannot identify this execution's Spark run, yet AP7 step 7 says to pick "one entry". This is a provenance gap. Owner: infra-engineer.

12. **MINOR. `run-bounded-pipeline.sh:155-161, 177`.** `--stage-args-dir` accepts stage files outside the tree or uncommitted, including arbitrary `bash -c` text for EMR. The record still claims a clean commit; it holds only the file hashes. Owner: infra-engineer.

13. **MINOR. `deploy.sh:255-259`.** An existing ECR tag is used as-is, and its digest is never compared with the packaged local image. Owner: infra-engineer.

14. **MINOR. `run-experiment.sh:129-130`.** The `approvedCommit` ancestry check does not bind the manifest content. A manifest edited and recommitted after approval (for example, with a raised ceiling) still runs. Owner: infra-engineer.

15. **MINOR. `README.md:406` and `infra/terraform/README.md:355`.** Both claim "the signed plan names the … environment". In p13-on.txt, `container_definitions = (known after apply)` for all four task definitions (lines 5718, 5752, 5786, 5820). Only the `image_tag` output is shown. Integrity holds through the saved plan, but the visibility claim is wrong. Owners: infra-engineer and documentation-engineer.

16. **MINOR. Text made stale by J1 and J3.**
    - `README.md:401` still says "human confirms at the gate", although J3 has decided.
    - `README.md:483` and `infra/terraform/README.md:724` still call the ER heap an open decision, although J1 has decided.

    Owners: documentation-engineer and infra-engineer.

17. **MINOR. `infra/terraform/modules/iam/main.tf:192, 201, 313`.** `EnqueueWork` (`sqs:SendMessage`) and `PublishMetrics` are unused by the code but kept on the api and worker roles, which is not least privilege. Owner: infra-engineer.

18. **NIT. `deploy.sh:178-181` against `:280`.** The sha256 is verified, and then the file is applied after up to roughly 1.5 h of pushes. Re-hash it immediately before the apply. Owner: infra-engineer.

19. **NIT. Hardcoded `us-east-1` fallbacks** at `run-bounded-pipeline.sh:351, 460` and `run-experiment.sh:164`. The CLAUDE.md rule against hardcoded Regions applies. Owner: infra-engineer.

20. **NIT. `HttpLayer.scala:451-485`.** An over-limit POST that is refused by auth, 404 or 405 is answered without `Connection: close`. The drain is still bounded by the deadline. Owner: service-engineer.

21. **NIT. Process.** infra-engineer used `sed -i` on `scripts/cleanup.sh` in wave 2. It was disclosed, it is its own file, and the change is the mechanical `OK` to `PASS` on three lines (diff-scripts.patch 63-79). No repair is needed. Owner: infra-engineer.

FINDINGS BY OWNER
- infra-engineer: 1, 3, 4, 5, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19, 21
- storage-engineer: 2
- documentation-engineer: 6, 15, 16
- factory-engineer: 7
- service-engineer: 20
- human, via the orchestrator: 5 (J3 interpretation), 7 (ratification)

**Fix before Phase 14 (the repair round):** 1 to 7. Cheap enough to add to the same round: 8, 9, 10, 11 and 16.
**Can be recorded:** 12 to 15 and 17 to 21.

SPEC-GATE CHECKLIST
- **Non-cloud validation through `scripts/check.sh`:** PASS, reported. It has five gates in U10 order, stops at the first failure, and is shown in w4-check.log. It ran on a dirty tree, not a fresh clone. It needs registry network access for `terraform init`, which is documented.
- **Terraform planning reproducible, checksum archived:** PASS, with two caveats. plan.sh records the commit, tree state, image_tag and sha256, and the checksums are in `logs/human-plans.txt`. However:
  - both archived plans were made on a dirty tree, so they are not reproducible from a commit and must be rerun after commit and J1;
  - see finding 1.
- **Deployment needs the documented approval:** PASS, with finding 1.
  - **Refusals present:** agent session, profile, dirty tree, HEAD and tag mismatch, typed sha256 against the file and the record, plan newer than its record, record older than 12 h, package record and image, and account.
  - **Saved plan only:** Only the saved plan file is applied.
- **Smoke test runs a real bounded collaboration query:** PASS by design. Locally, the fixture DIRECT_COAUTHORS query plus evidence, idempotency and the INVALID_JSON path all pass. The AWS mode has not run.
- **README reproduction uses the same scripts:** PASS. README section 8 lists the nine scripts plus rollback.sh. I checked the command lines against the headers, and they match. Findings 6, 15 and 16 are text corrections.

U1 TO U12, AND THE CHECKLIST ITEMS
- **U1 (refusals):** `sc_require_human_write` refuses `CLAUDECODE`, an empty profile, `scholarchain-ro`, and anything that is not `scholarchain`.
  - **Where it holds:** deploy.sh, rollback.sh (write mode), run-bounded-pipeline.sh (including `--upload-only`), run-experiment.sh (real runs), every runner through `exp_init`, archive-evidence (always refuses `CLAUDECODE`; `--s3-copy` needs the admin profile), cleanup.sh, and the `--aws` mode of load-client.
  - **Gap:** `scripts/emr/*.sh`, finding 9.
- **U2:**
  - **Present in every script:** strict mode, STEP and RESULT markers, distinct exit codes, and record writers free of account IDs (pipeline and upload records assert this).
  - **Gaps:** findings 4 and 8.
  - **Credentials:** In smoke-test.sh and load-client.sh, credentials go `export-credentials`, then a variable, then a `printf` pipe into `curl -K -`. Nothing reaches argv, a file or output.
  - **Retries:** Only reads and waits are retried; writes run once with `AWS_MAX_ATTEMPTS=1`.
- **U3:** The tag is commit[:12]. A dirty tree is refused unless `--allow-dirty`, which labels the record. The record holds the three jar sha256 values and the local image ID.
- **U4 as accepted in J3:** implemented. Gaps: findings 1 and 18. The two-step deploy is `--no-push`, which is refused for runtime-on plans.
- **U5:** no Terraform and no deletes; revisions are checked ACTIVE; there is a stability wait and a verify step.
- **U6:** both modes present.
- **U7:** Failed executions are recorded with exit 4 and not retried. Gaps: findings 11 and 12.
- **U8:** tracked, unchanged manifest and runner, a clean tree, a new run folder created with mkdir, and the approved ceiling. Gap: finding 14.
- **U9:** redaction plus a residual check before anything is staged into the repository. `.tfplan` files are skipped.
- **U10:** done.
- **U11:** no workflows.
- **U12:** tiers done as recorded; deferrals were approved in J5.

TERRAFORM
- **IAM, api role:**
  - Reads only QuerySession and EvidenceBundle, with their indexes.
  - PutItem on both, UpdateItem on QuerySession only, no Delete. This matches the code: `Backends.scala:231-251` uses two tables, and the api path never calls `batchPut`.
  - The GetSecretValue grants on the task roles are removed, and the execution role's InjectSecrets covers the union of the secrets.
- **IAM, worker role:** PutObject is limited to `semantic-context/`, `graph/run=*/embedding/` and `reports/`. ListBucket is conditioned on the two graph prefixes. There is no delete.
- **IAM, loader:** the validation block refuses EvidenceBundle and QuerySession.
- **Gateway mapping:** I consider the syntax correct.
  - **How it fails:** If it is wrong, the apply fails (exit 4, with the runtime stack partly applied).
  - **What smoke cannot catch:** A mapping that is silently ignored would leave a client-chosen caller identity, and that affects only the idempotency scope among IAM-authenticated principals. The smoke test cannot detect it, because it never sends a spoofed header. I recommend adding a spoof check.
  - **Not printed:** The caller value is hashed and never printed (`Infra.scala:64-86`).
- **Deploy path (a):** `ignore_changes` covers only `desired_count`, and `skip_destroy` is set. The plan names the tag through the `image_tag` output (finding 15).
- **H1 worker-service:**
  - Runs `sh -c "echo …; sleep 1800"` with no secrets and no java.
  - The validations at `variables.tf:178-186` refuse entry_point together with main_class, and refuse any queue-scaled service with secrets or main_class.
  - No path lets a scaled-out task call Voyage or write vectors.
  - The `worker` task definition is never a service.
- **State machine:** 11 states, each with TimeoutSeconds 3600 and a Catch to PipelineFailed, confirmed in p13-on.txt from line 6074. There is no overall execution timeout: the worst case is 11 h, and the script stops waiting at 2 h and exits 5.
- **Plan counts:** Both plans are from an empty state and are all adds. The +1 against Phase 12 is the worker-service task definition. p13-on shows 4 task definitions and 2 services, which is consistent.
- **J1:** confirmed not exposed; finding 3.

H2 (EMR)
- **Stage arguments:** They match `run-tier-chain.sh` (dblp-only) and `run-tier-main-chain.sh` (enriched), job by job: options, inputs, and the J01/J02 directories. Spark arguments follow `modules/spark/README.md`. ER uses `resolve --chain-root --out` (`ErSettings` needs no bucket settings; the policy comes from classpath resources).
- **Slice:** It is a parameter, and `profile.json` restricts `enriched` to tier-main.
- **fetch-and-run.sh:** It checks the wrapper's sha256 against the committed file's hash, which travels in the execution input. hadoop-job.sh and er-resolve.sh also check the jar sha256.
- **ER copy-out:** It refuses a destination that holds any object and checks object counts and bytes.
- **No ER code change:** `modules/entity-resolution` does not appear in the validation snapshot's git status.

SCALA
- **storage:**
  - G15: partial, finding 2.
  - V-H17 item 1: done, with `failedUnits` and the accounting rule.
  - V-H17 item 4: done, with streak events applied in commit order.
  - G11 and V01: done.
- **core:**
  - Shape: `RetrievalMode` is a sealed trait with case objects, and the new audit fields are default `None`. Old records round-trip byte for byte, per `Phase13Spec`.
  - Cross-build: the source uses only the 2.12-safe subset.
- **rag:**
  - V-H17 items 2, 3 and 5: done.
  - Retrieval mode: graph skips the semantic retrieval, vector skips the graph retrieval stages. Tests use a recording proxy and count embedder calls.
  - M5: done.
  - R1 to R3: done.
  - R4: abstains as RESEARCHER_NOT_FOUND, as J6 accepted; the README limits entry is missing (finding 6).
- **services:**
  - Retrieval mode: a bad value is a 400, and the mode is part of the body hash, so a different mode with the same Idempotency-Key gets 409 (tested).
  - M5 IDs are passed to the audit record.
  - N1: 408 `REQUEST_TIMEOUT` (retryable) is in the table, the README and a contract example.
  - N2: 413 with `Connection: close` on the front thread.
  - N7: `callWriteOnce` covers only `EvidenceBundles.write` and `writeItems`.
- **build:** The ER assembly is wired with no new dependency and no new module edge.
- **Weak spots:**
  - The N2 chunked input reasons red on the old code, because it drained to the deadline and sent no 413, so it is acceptable.
  - The V-H17 item 5 test is a confirmation guard, acceptable as G5 asked.
  - Missing test: a FAILED-but-still-running Neptune job (finding 2).

EXPERIMENTS
- **Manifests:** Schema-valid. The hard ceilings sum to $14.25: 2 + 3 + 0.75 + 5.5 + 2 + 1. The `approvedCommit` placeholder is refused by run-experiment.sh, and `set-approved-commit.sh` refuses `CLAUDECODE`.
- **Experiment C:**
  - Before acting it refuses a non-empty queue, a service not at 0/0, and a scalable-target maximum above `ecsMaxTasks`.
  - Seeding is bounded to 100 messages or fewer. Purge happens once and only after it seeded. The desired-count reset is limited to the one named service, and the exit trap cleans up only after seeding.
- **Load client:** Bounded in concurrency (1 to 100, and no more than the manifest's `maxConcurrency`), duration (900 s or less) and requests (5000 or fewer). Credentials go only through stdin.

OWNERSHIP
Every changed path is within its author's owned paths in docs/agents.md:
- infra-engineer: `infra/**` and `scripts/**`
- experiment-engineer: `experiments/**` and `load-tests/**`
- domain-engineer, storage-engineer, rag-engineer and service-engineer: their own modules
- build-engineer: `build.sbt` only
- documentation-engineer: `README.md`
- factory-engineer: `.claude/hooks/**` and `docs/agents.md`

Other checks:
- **Version-only rule:** No dependency-updater diff, and no build-engineer diff that changes only version values.
- **Reverts:** rag's G5 test edits are reverted, and domain's `Phase9Spec` matches HEAD.

CONSTITUTIONAL DIFF (proposed)
- **Guard edit:** The `guard-dangerous.sh` change touches only the message text. The first stderr line `DT windows-or-module-launcher: Windows or module launcher` is unchanged, so `expect_stderr` still matches, and the rules and exit codes are unchanged.
- **cases.jsonl:** HK2-L20's `before` value is corrected; the case is closed.
- **Accuracy:** Known limits 10 to 14 and the F1 false-block entry are consistent with the reported guard behaviour. Missing: J4's auto-mode limit (finding 7).

CARRY LIST
- **Done:**
  - G13 container settings, and the removal of GetSecretValue from the api role
  - V-H5/S2 S3 scope
  - G11 (as a storage item)
  - S6 header
  - Port
  - G10 api task
  - Phase 12 notes 4 and 6, including the $0.093 price and the T4g surcharge
  - S2 and S3 stated as options
  - cleanup note 3 and I-15, and plan.sh chmod
  - G15 (partial, finding 2)
  - V-H17 items 1 to 5
  - R1 to R4
  - M5
  - N1, N2, N7 and the G3 README text
  - retrieval mode
  - V01
  - experiment schema, manifests and load client
  - factory items (finding 7 open)
  - README reproduction section and the Phase 9, 10 and 11 limits (R4 missing, finding 6)
- **Deferred (J5):** G5 TTL rule; spark tier-3 `.collect` comments and the N3 wording.
- **Dropped:** cleanup finding 3, confirmed already fixed at `cleanup.sh:304-330` (saved change plan, refusal on add, destroy or replace, and the saved file applied).

Relevant paths:
- /home/majorandres/scholarchain/scripts/deploy.sh
- /home/majorandres/scholarchain/scripts/plan.sh
- /home/majorandres/scholarchain/scripts/run-bounded-pipeline.sh
- /home/majorandres/scholarchain/scripts/check.sh
- /home/majorandres/scholarchain/scripts/emr/er-resolve.sh
- /home/majorandres/scholarchain/modules/storage/src/main/scala/org/scholarchain/storage/NeptuneLoading.scala
- /home/majorandres/scholarchain/infra/terraform/envs/course/main.tf
- /home/majorandres/scholarchain/infra/terraform/modules/emr/variables.tf
- /home/majorandres/scholarchain/infra/terraform/README.md
- /home/majorandres/scholarchain/README.md
- /home/majorandres/scholarchain/docs/agents.md
