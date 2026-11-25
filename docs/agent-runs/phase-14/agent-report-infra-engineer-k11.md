STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 14, decision K11. Tag `aws_emr_cluster.this` with `for-use-with-amazon-emr-managed-policies=true`. I read K10 and K11 in docs/agent-runs/phase-14/decisions.md. HEAD was 1e39520.

FILES CREATED: none
FILES MODIFIED: infra/terraform/modules/emr/main.tf
Exact path for `git add`: infra/terraform/modules/emr/main.tf

COMMANDS RUN (observed):
- `terraform fmt -check -recursive infra/terraform` exited 0 and printed nothing.
- `terraform -chdir=infra/terraform/envs/course init -backend=false -input=false -no-color`, then `validate`, printed "Success! The configuration is valid."
- `git status --porcelain` shows only ` M infra/terraform/modules/emr/main.tf`.
- I also ran read-only greps and file reads.

TEST RESULTS: not applicable (no sbt).
VALIDATION RESULTS: fmt and validate pass, as above. No plan, no AWS call.

Exact git diff:
```
--- a/infra/terraform/modules/emr/main.tf
+++ b/infra/terraform/modules/emr/main.tf
@@ -40,6 +40,9 @@ resource "aws_emr_cluster" "this" {
   log_uri                = "s3://${var.log_bucket_name}/${var.log_prefix}/"
   configurations_json    = var.configurations_json
 
+  # AmazonEMRServicePolicy_v2 requires this request tag on the ENIs and instances EMR creates, and EMR copies it from the cluster's tags (decision K11).
+  tags = { "for-use-with-amazon-emr-managed-policies" = "true" }
+
   # Stay up between steps so a state machine can submit them, but stop paying when idle.
   keep_job_flow_alive_when_no_steps = true
   termination_protection            = false
```

Notes on the work order:
- Tag reuse: the network module has `local.emr_tag` (infra/terraform/modules/network/main.tf line 21) with the same tag. A local is module-scoped. Reusing it would need a new network output and a new emr variable, which goes beyond "nothing else". So the emr module has its own literal. Say if you want it wired through instead.
- README: infra/terraform/README.md has no mention of this tag (grep for "managed-policies" and "emr-managed" in `*.tf` and `*.md` under infra/terraform found only the network local). So I made no README change.
- The provider `default_tags` still merge in, and I did not repeat them.
- No IAM, no other resource, no script change.

ASSUMPTIONS: the provider `default_tags` apply to `aws_emr_cluster` and are copied to EC2 by EMR, as K11 says. I did not verify this.

RISKS (the plan expectation is not a fact):
- I expect `module.emr[0].aws_emr_cluster.this` to show as a replacement (destroy then create), not as an in-place tags update.
  - The state holds a cluster in TERMINATED_WITH_ERRORS. The AWS provider's EMR cluster read normally removes a terminated cluster from state, so the plan would show a plain create. That plain create is the likelier outcome.
  - If the provider keeps the terminated cluster in state, the tag change could instead show as an in-place update, or the attributes that cannot change in place could show a replacement. A tags-only update on a terminated cluster would not fix the failure.
  - An in-place update, or a no-op with the cluster still in state, would mean the cluster has not been recreated. That should be investigated and not applied.
  - Either way, this is the one replacement or recreation K11 names as explained (AP3). It holds no data. The dependent resources, the managed scaling policy and anything referencing the cluster ID, would be replaced or recreated with it.
- Any other destroy or replacement in that plan still stops the plan.
- The NAT gateway stays up and keeps billing until the toggles go off.
- Not security-relevant: no IAM, KMS, security group, or bucket policy change. The tag is what the existing AWS managed policy already requires.

MANUAL ACTION REQUIRED: the human commits `infra/terraform/modules/emr/main.tf` by explicit path. The human then reruns package.sh at the new HEAD and makes a new `scripts/plan.sh --require-clean` plan. The human reviews the plan and applies with the admin profile in a separate terminal.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: the human commits by explicit path; every later plan is made at that HEAD. Review points: the cluster create or replace as the single explained change, no other destroy, and no unexplained replacement of a stateful resource.

Plan summary: plan not run (the work order forbids it).
Environment variables (names only): none added.
Human approval points: commit by explicit path; review and sign the plan; apply with the admin profile.
