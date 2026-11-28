PASS (deployable after B-2core finishes and the collection is done)

STATUS: COMPLETE
OWNER: deploy-engineer
WORK ORDER: Phase 15 window 2 preflight for plan p15-w2-b4-on (read-only, no files written)
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: git rev-parse HEAD and origin/master; git status --short; sha256sum of the .tfplan; reads of the .record, the plan .txt, scripts/deploy.sh, infra/terraform/modules/emr/main.tf, and the package record; AWS_PROFILE=scholarchain-ro aws emr list-clusters --active, describe-cluster, and list-steps; ec2 describe-nat-gateways; neptune describe-db-clusters; ecs list-clusters (all with --query); date -u.
TEST RESULTS: not run (scripts/smoke-test.sh is not applicable before the deploy)
VALIDATION RESULTS: see the checks below

Deployment record: commit 69d41a6272678060617ff7b56dc90823460e9497 (HEAD = origin/master; `git status --short` empty); plan sha256 3574d552762511b4870b5f534fb4ad675f343bd839b2cb84798aba0b54de3243; Region us-east-1; course stack, analytics on, runtime off; account_matches_bootstrap=yes in the record.

1. Git: PASS.
2. Record and plan: PASS. The sha256sum of the .tfplan, the record's plan_sha256 and the approved value are equal. Record fields: image_tag 69d41a627267, tree_infra_scripts=clean, tree_all=clean, analytics_enabled=true, runtime_enabled=false, emr_core_nodes=4, created_utc 2026-11-27T15:11:35Z, "Plan: 1 to add, 0 to change, 1 to destroy." The package record is tree clean, tag 69d41a627267, same commit. The plan text has exactly one resource action: `module.emr[0].aws_emr_cluster.this must be replaced`, shown as `-/+`; `os_release_label "2023.12.20261117.0" -> null # forces replacement`; core instance_count 2 -> 4; the `step` list differences are only the j01-dblp-extract step shown as removed from the old cluster (main.tf has `ignore_changes = [step]`; steps are submitted outside Terraform). No aws_emr_managed_scaling_policy, security configuration, NAT, EIP or route appears. Unchanged attributes are hidden in the plan text: module defaults give emr-7.14.0 and m5.xlarge for both node types; the live cluster shows emr-7.14.0, master 1 x m5.xlarge and core 2 x m5.xlarge; the idle timeout 1800 is not visible in the plan or my describe-cluster output (it rests on the comment in main.tf), so not confirmed directly; primary count 1 is set in main.tf and unchanged. `-/+` means destroy-then-create (create-before-destroy would show `+/-`); no `create_before_destroy` anywhere under infra/terraform; the only lifecycle block is `ignore_changes = [step]`. The old cluster is terminated first, then the new one is created.
3. Live state now (15:13Z): PASS. Exactly 1 active EMR cluster, scholarchain-course-analytics (the B-2core one), RUNNING, AutoTerminate False, INSTANCE_GROUP; steps j02-source-normalize COMPLETED and j01-dblp-extract COMPLETED, no others listed; ready at about 15:09Z. One NAT gateway available. Neptune clusters 0. ECS clusters 0. vCPU quota: no risk from this plan; destroy-then-create keeps the peak at 5 m5.xlarge x 4 = 20 vCPU, under 24 (assuming the old cluster is fully terminated before the new one is created); the 32 vCPU case applies only to create-before-destroy, which this plan does not use.
4. deploy.sh: `--no-push` accepted (runtime_enabled false; refused only for a runtime-on plan). Plan age limit 12 h (SCHOLARCHAIN_MAX_PLAN_AGE_HOURS) from the record mtime (about 15:11Z): deadline about 03:11Z on 2026-11-28. Other refusals: record sha256 differs from the plan file's; approved sha256 differs; plan file newer than its record; package record dirty or for another tag or commit; account not matching the bootstrap state bucket; inside an agent session or with the read-only profile. If B-2core auto-terminates before the apply: not a Terraform state change (the state still records the old cluster id); deploy.sh does not refresh or re-plan; `terraform apply` of a saved plan checks lineage and serial, not live status; it would not refuse for that reason, and the apply would destroy the old cluster and create the new one (destroying an already-terminated cluster expected harmless; provider behaviour, unverified). The apply wait is bounded by SC_TF_TIMEOUT, 7200 s by default.
5. WARNING for the human, to be shown verbatim:
WARNING: applying p15-w2-b4-on TERMINATES the running B-2core cluster (the cluster in this account that is currently RUNNING, scholarchain-course-analytics). Terraform destroys it and creates a new 1 + 4 node cluster. Everything on that cluster is lost, and the steps still running or queued go with it. Do NOT run scripts/deploy.sh until experiment exp-b2 has exited AND the collection is done. The plan record expires after 12 hours, at about 03:11Z on 2026-11-28.

ASSUMPTIONS: the plan text reflects the live cluster j-06567512EDCHZ6YGWYAE (id, name and 2 core nodes match); the plan's `cluster_state = "WAITING"` differs from RUNNING now, which does not change the plan.
RISKS: the apply terminates a live cluster; the idle timeout is unconfirmed at 1800 by this agent; the behaviour of the apply after an auto-terminate is unverified.
MANUAL ACTION REQUIRED: the human runs the deploy command only after exp-b2 exits and the collection is done.
BLOCKED-ON OWNER: none. BLOCKED-ON EVIDENCE: none.
NEXT GATE: human runs scripts/deploy.sh after B-2core and its collection finish and before about 03:11Z on 2026-11-28; then re-verify read-only that the new cluster has 4 core nodes.
Health and smoke results: not run. Alarms: not checked. Rollback actions: none.

---
Orchestrator notes (not part of the agent's report; formatting condensed, text unchanged):
- The idle timeout 1800 s is confirmed by the human's second reviewer from the saved plan (W2-P2) and was observed in
  window 1 (auto-termination after 1800 idle seconds).
