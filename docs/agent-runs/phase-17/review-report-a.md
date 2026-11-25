# Review report, Phase 17 Part A (wave A2, code-reviewer)

Saved verbatim by the orchestrator on 2026-11-23. Reviewed: the seven Part A documents at worktree
HEAD `b29c6ef` plus the untracked A1 files. The reviewer was not given the author's report.

```text
STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: docs/agent-runs/phase-17/prompt.md, Part A, wave A2. A short review of the seven Part A documents against the code. Findings are fixed in Part B.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool). Read, Grep and Glob only.
TEST RESULTS: none were reported in the work order. Part A runs no sbt (Z13). Each test path the documents cite was checked to exist. No test was run.
VALIDATION RESULTS: I spot-checked the seven documents against the code, the Terraform, the scripts and the archived evidence. Summary:
- **docs/api.md.** The 10 routes match ServiceApp.scala:448-480. The 14 error codes match ErrorModel.scala:17-30. The 8 `"run": false` examples match manifest.json. All config values match scholarchain-defaults.conf:243-256 and 165/149: maxBodyBytes, syncTimeoutMs, ttlSeconds, staleAfterMs, maxSupportChars, maxPageSize, the timeouts, retry and breaker. Throttle 10/20 matches runtime_compute/variables.tf:241-251. AWS_IAM `$default` and the overwrite mapping match runtime_compute/main.tf:293-311. Differences #1 to #4 in section 12 are confirmed in the code.
- **docs/runbook.md and docs/demo-script.md.** Every flag and argument form matches the parsing in plan.sh, deploy.sh, rollback.sh, cleanup.sh, smoke-test.sh, run-bounded-pipeline.sh, run-experiment.sh and archive-evidence.sh. The AP7 steps match infra/terraform/README.md:546-605. These numbers match their sources: 102 DT cases, 9 V-0 cases, 33 invariants, 1021 s, 160/194 plan counts.
- **docs/data-lineage.md.** Every ID and hash I checked matches its file: summary.json, r4-run-manifest.json, summary_samples.jsonl, researcher_nodes.jsonl, coauthor_edges.jsonl, evidence/query-sync/explain contract examples, world.json, units.jsonl, the dataset manifest checksum, and the sample XML at line 133. The ID formulas match StableIds.scala:275-562 and Hashing.scala. The cited line numbers (Records:51, HandoffRecords:413, StableIds:561, CoauthorGraphBuilder:26, DblpExtractJobSpec:56-70, ER README:281) are correct.
- **docs/service-limits.md.** The documented values match service-limits-sources.md. The configuration values match the Terraform, scholarchain-defaults.conf:30-32/120/202-204, VectorLimits (Vectors.scala:166-172), EmbedMain.scala:446 and terraform.tfvars:2.
- **docs/threat-model.md.** Every test file and controls file it names exists. The coverage-map rows and the gate counts match.
- **docs/architecture.md.** These match Terraform: 7 buckets, 5 tables, 5 index names, 2 queues with DLQs, 4 alarms, 7 dashboard widgets, db.t4g.medium, emr-7.14.0, 1 primary + 2 core, managed scaling 2 to 4, 1800 s idle, the EMR delete scope (iam/main.tf:504-512), and no Bedrock or GetSecretValue grants on the task roles.
- **Links.** Every relative link in the seven files resolves. The one anchor (`#known-conflict-api-gateway-30-second-integration-timeout`) matches its heading.
- **Secrets and identity.** No 12-digit number, email address, key, UIN or personal home path appears in the seven files. The only `~/` hit is the generic `~/.aws/**` in threat-model.md:200.
- **Ownership and replay.** No document rewrites docs/agents.md or CLAUDE.md. Every command is labelled "not replayed". Phase 14 to 16 facts are `(Part B)`. OpenSearch and GitHub Actions are stated as not implemented (architecture.md:226-229).
ASSUMPTIONS: "Phase 11 severity scale" means major, minor and nit, as the caller stated. GitHub slug rules apply for anchors. I sampled the IDs and values listed above, not every number in every file.
RISKS: This was a sample-based review. Numbers not listed above were not each re-traced. I did not check the course specification checkout (the demo's 22 items and line 2892).
MANUAL ACTION REQUIRED: none for Part A. Findings go to Part B (B1).
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Part B wave B1 (documentation-engineer fixes), then the B3 final review.

VERDICT: APPROVE

FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input or evidence | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| A-1 | minor | docs/architecture.md:188 (edge `OBS -.-> REP`). Also :101-102 ("Nothing is drawn that is not in the repository") | Nothing in observability or budget writes to the reports bucket. The CloudTrail trail writes to the **logs** bucket: budget_audit/main.tf:58 `s3_bucket_name = var.log_bucket_name`, and envs/course/main.tf:174 passes `bucket_names["logs"]`. observability/main.tf has no S3 target. | The runtime diagram draws an edge that does not exist and leaves out the real CloudTrail → logs edge. That contradicts the document's own claim. | documentation-engineer | Read all three files. |
| A-2 | minor | docs/runbook.md:227 and :230 (Who = A-ro), :277-278 ("Diagnose read-only with `scholarchain-ro`: `/healthz`, `/readyz`, `/metrics`") | Through the gateway, every path is on the `$default` route with `AWS_IAM` (runtime_compute/main.tf:307-311, variables.tf:233). api.md:65-67 says the same. infra/terraform/README.md:412-415 says "`scholarchain-ro` is not known to hold `execute-api:Invoke` on this API" and that a grant needs a reviewed Terraform change. | The runbook gives agents a read-only diagnosis that the signing profile probably cannot perform (403 at the gateway). Incident triage would stall. | documentation-engineer: mark these rows H, or state the missing grant. An `execute-api:Invoke` grant for ro would be infra-engineer's work, with human IAM approval. | Read all the cited lines. |
| A-3 | minor | docs/runbook.md:234 (ER "destination prefix already holds objects": "the human deletes that prefix … and reruns with a new `--run-label`") | The ER output prefix contains `@RUN_SEG@` (scripts/emr/stage-args/dblp-only/entity-resolution.json:6,8). RUN_HEX hashes the run label (run-bounded-pipeline.sh:33-35). The header says "Outputs of a failed run stay for diagnosis; a rerun needs a new --run-label (the run ID, and so every output directory, changes with it)" (:71-72). | A new label never reaches the old prefix, so the deletion is not needed. The step adds a destructive action and destroys diagnosis evidence. Deletion matters only for a manual same-segment rerun (er-resolve.sh:216), and that case should be a separate human destructive decision. | documentation-engineer | Read the stage args, the pipeline header and er-resolve.sh:216. |
| A-4 | minor | docs/runbook.md:38-40 (records go to `SCHOLARCHAIN_RECORDS_DIR`; exit 3 = bad usage) and :287-314 (cleanup does not name an output location) | cleanup.sh:92 defaults `out_dir="/tmp/scholarchain-cleanup"`, not the records directory. Its bad usage exits 1 through `fail` (:123-143), not 3. archive-evidence.sh:60 defaults `--records-dir` to `/tmp/scholarchain-records`, so it does not pick up the cleanup inventories. | The D20 before and after inventories (Z11) can be missed when evidence is archived. The exit-code table is wrong for cleanup.sh. | documentation-engineer | Read cleanup.sh:92-145 and archive-evidence.sh:60. |
| A-5 | nit | docs/runbook.md:130 and :135 (AP7 steps 3 and 8) | The Phase 13 gate disposition N8 is "export the admin profile for AP7 steps 3, 7 and 8" (phase-13/human-gate.md:44, review-report-2.md:99). In step 8, `terraform -chdir=… output` runs inside `$(…)` without the prefix. Step 3 uses `${RAW}` without the definition line from infra README:562. | A Phase 14 usability trap. A recorded disposition is not carried into the runbook. | documentation-engineer (the root cause, N8, is infra-engineer's and already recorded) | Read the gate and the README block. |
| A-6 | nit | docs/api.md:223 and docs/threat-model.md:312-313 ("retries … idempotent reads only") | modules/services/README.md:178-184: the write-once audit put, the evidence-item puts and `persistFinal` are also retried, within `services.retry.maxAttempts`. | Retry semantics are understated. | documentation-engineer | Read the README section. |
| A-7 | nit | docs/api.md:148 (explain field list) | ApiJson.scala:219 and :235 also return `questionChars` and `truncation`. explain.response.json:11 and :94 show both. | The field reference is incomplete. | documentation-engineer | Read ApiJson.explain. |
| A-8 | nit | docs/architecture.md:253-254 ("one gzip XML file … so a custom `DblpXmlInputFormat` splits it") | modules/hadoop/README.md:107: `.xml.gz` is one split, and only `.xml.bz2` is splittable by block. | A technical misstatement in the rationale paragraph. | documentation-engineer | Read the hadoop README row. |
| A-9 | nit | docs/architecture.md:43 ("documentation-engineer: README.md, docs/**, reports/**") | The path ownership map in docs/agents.md excludes `docs/agents.md`, `docs/agent-runs/**`, `docs/incidents/**` and `reports/deployments/**` from documentation-engineer. | The ownership summary is overstated, even though the diagram defers to agents.md. | documentation-engineer | Compared with the map. |
| A-10 | nit | docs/service-limits.md:161-164 | The 15-34 s figure is cited only through orchestrator-notes.md. The primary record is docs/agent-runs/phase-09/human-gate.md:31 (also final-report.md:82). That measurement was a local, file-backed `ask` on r4, not a call through API Gateway. | It needs a direct evidence link and a "local" label (A11, Z6). | documentation-engineer | Found by Grep in phase-09. |
| A-11 | nit | docs/runbook.md:59 (`… put-secret-value … --secret-string "$V"`) | The value sits on the aws process's argv while it runs, where other same-user processes can read it through /proc. The command is copied from infra/terraform/README.md:800. | A hardening gap only. The value is not logged or written to history. | documentation-engineer for the runbook text. The root command is infra-engineer's (README). This phase lists it as a known limit and does not fix it. | Read both lines. |

FINDINGS BY OWNER
documentation-engineer: A-1, A-2, A-3, A-4, A-5, A-6, A-7, A-8, A-9, A-10, A-11
infra-engineer (root cause only, known limit, not fixed in this phase): A-5 (N8, already recorded), A-11; an execute-api:Invoke grant for the ro profile, if the human wants agent diagnosis (A-2)

Count: 0 major, 4 minor, 7 nit. VERDICT: APPROVE.
```
