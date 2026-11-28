PASS

STATUS: COMPLETE
OWNER: deploy-engineer
WORK ORDER: Phase 15 window 2 preflight for plan p15-w2-b2-on (read-only, no files written)
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: git rev-parse HEAD; git rev-parse origin/master; git status --short | wc -l; sha256sum of the .tfplan; cat of the .record and package-record.json; grep of the plan .txt; grep of scripts/deploy.sh; read-only aws calls (AWS_PROFILE=scholarchain-ro, us-east-1, --query projections): emr list-clusters --active, ec2 describe-nat-gateways, neptune describe-db-clusters, ecs list-clusters, ec2 describe-instances, service-quotas get-service-quota; date -u; stat on the record.
TEST RESULTS: not applicable (no tests run)
VALIDATION RESULTS:
1. PASS. HEAD = origin/master = 69d41a6272678060617ff7b56dc90823460e9497. `git status --short` is empty (0 lines).
2. PASS. sha256sum of p15-w2-b2-on.tfplan = b04da0aefcc5ba22ef0b916aafa71c21ab27ff89f77091f8a893b757f3f93c39, equal to the record's plan_sha256 and the approved hash. Record fields: commit = HEAD; image_tag = 69d41a627267 (HEAD[:12]); tree_infra_scripts = clean; tree_all = clean; analytics_enabled = true; runtime_enabled = false; emr_core_nodes = 2; emr_primary_instance_type = m5.xlarge; region = us-east-1; account_matches_bootstrap = yes; "Plan: 5 to add, 0 to change, 0 to destroy." Plan text: exactly 5 "will be created" lines (module.emr[0].aws_emr_cluster.this, module.emr[0].aws_emr_security_configuration.this, module.network.aws_eip.nat[0], module.network.aws_nat_gateway.this[0], module.network.aws_route.app_egress[0]); core instance_count = 2 (line 266), primary instance_count = 1 (line 285); 0 matches for managed_scaling.
3. PASS. package-record.json: commit = HEAD, tag = 69d41a627267, tree = clean, createdUtc 14:57:26Z; 3 jars and the image scholarchain/services:69d41a627267.
4. PASS. Live state is idle, so no deploy appears to be in progress: active EMR clusters 0; NAT gateways in pending/available/deleting 0; Neptune DB clusters 0; ECS clusters 0; EC2 instances pending/running 0; Service Quotas L-1216C47A = 24.0.
5. PASS. deploy.sh accepts --no-push (usage line 8, parsing at lines 99-100); it refuses --no-push only when runtime_on is true (lines 199-200); this plan has runtime off. Age limit: lines 196-197 compare the record file's mtime with SCHOLARCHAIN_MAX_PLAN_AGE_HOURS, default 12 h; record mtime 15:00:11Z; the deploy must start by about 03:00Z on 2026-11-28. The check ran at 15:02:55Z.
ASSUMPTIONS: SCHOLARCHAIN_MAX_PLAN_AGE_HOURS is unset (default 12 h); I did not check the environment value.
RISKS: The EMR cluster (3 x m5.xlarge) and the NAT gateway bill once applied; the cluster idles out after 1800 s. Plan age and live state can drift; recheck item 4 right before the apply if time passes.
MANUAL ACTION REQUIRED: The human runs the deploy.sh command with the admin profile in a separate terminal, before about 03:00Z on 2026-11-28.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human runs deploy.sh; then deploy-engineer verifies read-only and writes the deployment report.
Deployment record: commit 69d41a6272678060617ff7b56dc90823460e9497; plan sha256 b04da0aefcc5ba22ef0b916aafa71c21ab27ff89f77091f8a893b757f3f93c39; account <account-id> (bootstrap match = yes); Region us-east-1; environment p15-w2-b2-on (analytics on, runtime off).
Revisions and digests: not applicable yet. Health and smoke results: not run (pre-deploy). Alarms: not checked. Rollback actions: none.
