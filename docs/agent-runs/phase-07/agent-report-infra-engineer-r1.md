STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 7 repair 01, wave R1, infra-engineer part (findings 3/G1 and 4/G3)
FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/infra/terraform/modules/iam/main.tf (two statements added to the loader policy, after WriteRagText)
- /home/majorandres/scholarchain/infra/terraform/modules/iam/variables.tf (new variable loader_write_prefixes, before deployment_trusted_principal_arns)
- /home/majorandres/scholarchain/infra/terraform/envs/course/main.tf (locals.common_environment, around lines 221-245)
- /home/majorandres/scholarchain/infra/terraform/README.md (open-items bullet, about line 415)
COMMANDS RUN: terraform fmt -check -recursive (infra/terraform); terraform init -backend=false -input=false and terraform validate (envs/course); grep/sed reads; git status --short infra. No plan, no apply, no AWS calls, no sbt.
TEST RESULTS: not applicable (no application tests run).
VALIDATION RESULTS: fmt -check exit 0 (no diffs). init -backend=false succeeded. validate: "Success! The configuration is valid." Plan not run, as ordered. No shellcheck or security scanner run (no scripts changed).

Finding 3 (G1), IAM statements as written (loader policy only, no other role changed, no s3:DeleteObject, existing ReadBatchOutputs/ListBatchOutputs/WriteRagText unchanged):
  statement { sid = "WriteGraphPrefix"; actions = ["s3:PutObject"]; resources = ["${var.bucket_arns["graph"]}/${var.loader_write_prefixes.graph}*"] }
  statement { sid = "ReadWriteReportsPrefix"; actions = ["s3:GetObject", "s3:PutObject"]; resources = ["${var.bucket_arns["reports"]}/${var.loader_write_prefixes.reports}*"] }
Variable (modules/iam/variables.tf): loader_write_prefixes = object({graph = optional(string,"graph/"), reports = optional(string,"reports/")}), default {}, with a validation that each prefix ends in "/" and does not start with "/". var.bucket_arns["reports"] was already available to the module (already used by the EMR statements), so no wiring in envs/course was needed and no other module was touched.
Effective ARNs with defaults: <graph bucket>/graph/* (PutObject) and <reports bucket>/reports/* (GetObject, PutObject). These cover the keys named in the work order: graph/run=<seg>/export/evidence/coauthor/shard=<nnnn>.jsonl, graph/run=<seg>/loader-run-manifest.json, reports/run=<seg>/...jsonl. The graph bucket already had GetObject (ReadBatchOutputs) and ListBucket. storage-engineer's confirmed key list should be checked by the reviewer against these prefixes.

Finding 4 (G3). ConfigLoader keys with no default (scholarchain.conf only has optional ${?VAR}; scholarchain-defaults.conf has no value for them; Configuration.scala getString at 473-499, validated at 631-653):
- scholarchain.conf:9 SCHOLARCHAIN_AWS_REGION (set, var.region)
- :11-17 SCHOLARCHAIN_BUCKET_{RAW,CURATED,GRAPH,RAG,ARTIFACTS,LOGS,REPORTS} (all seven now set; ARTIFACTS and LOGS newly added from local.bucket_names)
- :19 SCHOLARCHAIN_VECTOR_BUCKET (set, existing)
- :27 SCHOLARCHAIN_TABLE_PREFIX (new, module.foundation.name_prefix; tables are "${name_prefix}-${key}" in modules/dynamodb/main.tf:19)
- :28 SCHOLARCHAIN_NEPTUNE_ENDPOINT (set, existing, only when runtime_enabled)
- :30 SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN (new, module.neptune[0].bulk_load_role_arn, only when runtime_enabled; neptunePort defaults to 8182 and is still set)
Removed: SCHOLARCHAIN_DATA_BUCKET, SCHOLARCHAIN_DYNAMODB_TABLE_RUNS, SCHOLARCHAIN_DYNAMODB_TABLE_QUERY. README.md bullet updated to the Phase 7 names and now states the open item below. No secret values; API-key secrets are wired as before (ANTHROPIC_API_KEY, VOYAGE_API_KEY via runtime_compute secrets).

ASSUMPTIONS:
- The Neptune endpoint and load role ARN exist only with runtime_enabled=true (pre-existing pattern for the endpoint). When runtime_enabled=false, the container environment lacks both; no task runs in that mode.
- Bucket names for artifacts/logs/reports come from local.bucket_names (data_lake merged with data_lake_evidence).
RISKS:
- Still required with no default and NOT set by Terraform (reported, not invented): scholarchain.conf:88 SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID (Configuration.scala:553), :99 SCHOLARCHAIN_EMBEDDING_MODEL_ID (:563), :100 SCHOLARCHAIN_EMBEDDING_DIMENSION (:564). The decision for these (a Terraform variable or a task-definition override) is needed; the containers will fail to load config until they are supplied.
- Secret IDs: llm.anthropicSecretId and embedding.voyageSecretId (SCHOLARCHAIN_ANTHROPIC_SECRET_ID, SCHOLARCHAIN_VOYAGE_SECRET_ID, scholarchain.conf:94,102) are required when provider is anthropic/voyage (the defaults), but Terraform wires only the secret values as ANTHROPIC_API_KEY/VOYAGE_API_KEY. Per the work order I left that as is; secret ARNs are available from module.iam.secret_arns if the human wants the IDs set (an ARN is not a secret value).
- The loader now has GetObject on the reports prefix but no s3:ListBucket on the reports bucket. A GetObject of an absent key (for example an existence/hash check before writing a reject file) returns 403, not 404. If the storage code does that, a ListBucket statement scoped to the reports prefix would be needed; I did not add it (outside the stated scope). Reviewer to confirm against storage-engineer's key list.
- IAM cannot prevent an overwrite under the granted prefixes (known limit in G1); the code relies on If-None-Match: *.
- Security-relevant (IAM) change: code-reviewer review and human approval are needed before any apply.
MANUAL ACTION REQUIRED: Human: rerun both plans (scripts/plan.sh, course env, both runtime_enabled settings as used in Phase 12) before Phase 14. Expect them to differ from the signed Phase 12 checksums (I-14): the loader role policy gains two statements (in-place change to aws_iam_role_policy.loader), and the ECS task definition environment changes. I ran no plan, so counts and checksum are not known. Apply only by the human with the admin profile.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer re-review (IAM change), decision on the model ID, embedding dimension and secret ID values, then Wave R2 and R3.

Plan summary: plan not run (ordered not to run one). Expected, unverified: 1 in-place change on the loader role policy, in-place or replaced ECS task definitions (new revision) for services using common_environment; no stateful resource affected as far as the code shows.
Environment variables (names only): SCHOLARCHAIN_AWS_REGION, SCHOLARCHAIN_VECTOR_BUCKET, SCHOLARCHAIN_TABLE_PREFIX, SCHOLARCHAIN_BUCKET_RAW, SCHOLARCHAIN_BUCKET_CURATED, SCHOLARCHAIN_BUCKET_GRAPH, SCHOLARCHAIN_BUCKET_RAG, SCHOLARCHAIN_BUCKET_ARTIFACTS, SCHOLARCHAIN_BUCKET_LOGS, SCHOLARCHAIN_BUCKET_REPORTS, SCHOLARCHAIN_QUEUE_URL_*, SCHOLARCHAIN_NEPTUNE_ENDPOINT, SCHOLARCHAIN_NEPTUNE_PORT, SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN. Removed: SCHOLARCHAIN_DATA_BUCKET, SCHOLARCHAIN_DYNAMODB_TABLE_RUNS, SCHOLARCHAIN_DYNAMODB_TABLE_QUERY. Unset by Terraform: SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID, SCHOLARCHAIN_EMBEDDING_MODEL_ID, SCHOLARCHAIN_EMBEDDING_DIMENSION, SCHOLARCHAIN_ANTHROPIC_SECRET_ID, SCHOLARCHAIN_VOYAGE_SECRET_ID.
Human approval points: code-reviewer review plus human approval of the loader IAM change; human reruns both plans and reviews checksum and counts before Phase 14; human decides how the model ID, embedding dimension and secret IDs reach the containers; human applies with the admin profile.
