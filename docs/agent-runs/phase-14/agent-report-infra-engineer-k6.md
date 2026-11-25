STATUS: COMPLETE
OWNER: infra-engineer
WORK ORDER: Phase 14, decision K6. Set the api container's SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS to 25000 through a validated variable, so the sync query answers 202 before the 30 s API Gateway integration limit.

FILES CREATED: none
FILES MODIFIED:
- infra/terraform/modules/runtime_compute/main.tf
- infra/terraform/modules/runtime_compute/variables.tf
- infra/terraform/envs/course/main.tf
- infra/terraform/envs/course/variables.tf
- infra/terraform/README.md

COMMANDS RUN (all observed):
- `terraform fmt -check -recursive infra/terraform` printed nothing and exited 0.
- `terraform fmt -recursive infra/terraform` changed no file. `git status` shows only the 5 intended files.
- `terraform -chdir=infra/terraform/envs/course init -backend=false -input=false -no-color` exited 0.
- `terraform -chdir=infra/terraform/envs/course validate -no-color` printed "Success! The configuration is valid."
- `grep` for `runtime_compute` over `infra/terraform` found the module only in `envs/course`. I did not run init or validate in `envs/emulator` or `bootstrap`, because neither instantiates the module and I did not change them.
- `git status` and `git diff`.
- `terraform init` wrote `infra/terraform/envs/course/.terraform/`. It is already git-ignored.
- I created no log file.

TEST RESULTS: not applicable. No sbt run, as ordered.
VALIDATION RESULTS: fmt and validate pass, as above. No plan, no AWS call, and no scripts/check.sh run, as ordered. The `validation` block (positive and below 30000) is in both the module and the course root. I did not exercise it with a failing value.

ASSUMPTIONS:
- The emulator root does not use `runtime_compute`, so I did not touch it.
- The module variable has the same default (25000) as the root variable, in line with how `api_port` is handled.
- 25000 is below `services.jobs.staleAfterMs` (300000), as the work order states. I did not check the application config myself.

RISKS:
- The api task definition changes, so the next plan will show an api task definition replacement (a new revision) and an ECS service update. No IAM, no stateful resource, and no destroy of stateful resources is expected. A plan is needed to confirm this.
- A service's own `environment` still wins over `role_environment`, as before.
- The README line is long and sits mid-paragraph. It is style only.

MANUAL ACTION REQUIRED: the human commits by explicit path (below), then runs plan at that HEAD. The human applies after reviewing the plan.

Paths for `git add`:
- infra/terraform/README.md
- infra/terraform/envs/course/main.tf
- infra/terraform/envs/course/variables.tf
- infra/terraform/modules/runtime_compute/main.tf
- infra/terraform/modules/runtime_compute/variables.tf

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: the human commits by explicit path. Every later plan is made at that HEAD. The api task definition change is not security-relevant (no IAM, KMS, security group, or bucket policy change), but the plan must still be reviewed.

Plan summary: plan not run. The work order forbids it. The expected effect is one api task definition revision and one ECS service update.
Environment variables (names only): SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS (set on the api container). AWS_PROFILE stayed scholarchain-ro and was not needed.
Human approval points: commit by explicit path; review the next plan (checksum, counts, no unexplained destroy); apply with the admin profile in a separate terminal.

Full git diff:
```
diff --git a/infra/terraform/README.md b/infra/terraform/README.md
@@ -200,7 +200,7 @@ override. The `api` runs `["--store","aws"]` with
 `GET /healthz` (busybox `wget`, local); readiness is `/readyz`. Stdout is JSON lines, shipped by the
+`GET /healthz` (busybox `wget`, local); readiness is `/readyz`. An API Gateway HTTP API ends an integration after 30 s (hard limit), so the api gets `SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS` = 25000 (`api_query_sync_timeout_ms`, must be below 30000) and answers 202 with a job reference instead of timing out (decision K6). Stdout is JSON lines, shipped by the
(the old line `-`GET /healthz ... Stdout is JSON lines, shipped by the` is replaced by the new one)

diff --git a/infra/terraform/envs/course/main.tf b/infra/terraform/envs/course/main.tf
@@ -274,6 +274,8 @@ module "runtime_compute" {
   api_port            = var.api_port
   image_tag           = var.image_tag
 
+  api_query_sync_timeout_ms = var.api_query_sync_timeout_ms
+
   cpu_scaling_target_percent       = var.cpu_scaling_target_percent

diff --git a/infra/terraform/envs/course/variables.tf b/infra/terraform/envs/course/variables.tf
@@ -142,6 +142,17 @@ variable "api_port" {
+variable "api_query_sync_timeout_ms" {
+  description = "How long the api waits for a synchronous query before it answers 202 with a job reference. An API Gateway HTTP API ends an integration after 30 s (hard limit), so this must stay below 30000. Decision K6."
+  type        = number
+  default     = 25000
+
+  validation {
+    condition     = var.api_query_sync_timeout_ms > 0 && var.api_query_sync_timeout_ms < 30000
+    error_message = "api_query_sync_timeout_ms must be positive and below 30000, the API Gateway HTTP API integration timeout."
+  }
+}
+

diff --git a/infra/terraform/modules/runtime_compute/main.tf b/infra/terraform/modules/runtime_compute/main.tf
@@ -34,6 +34,8 @@ locals {
         SCHOLARCHAIN_SERVICES_HTTP_PORT = tostring(s.port)
+        # Below the API Gateway 30 s integration limit, so a slow query gets its 202 job reference.
+        SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS = tostring(var.api_query_sync_timeout_ms)
       } : ek => ev if s.role == "api"

diff --git a/infra/terraform/modules/runtime_compute/variables.tf b/infra/terraform/modules/runtime_compute/variables.tf
@@ -292,6 +292,17 @@ variable "api_port" {
+variable "api_query_sync_timeout_ms" {
+  description = "How long the api waits for a synchronous query before it answers 202 with a job reference (SCHOLARCHAIN_SERVICES_QUERY_SYNC_TIMEOUT_MS). An API Gateway HTTP API ends an integration after 30 s (hard limit), so this must stay below 30000. It must also stay below services.jobs.staleAfterMs (300000) in the application configuration. Decision K6."
+  type        = number
+  default     = 25000
+
+  validation {
+    condition     = var.api_query_sync_timeout_ms > 0 && var.api_query_sync_timeout_ms < 30000
+    error_message = "api_query_sync_timeout_ms must be positive and below 30000, the API Gateway HTTP API integration timeout."
+  }
+}
+
```
(The diff above is condensed for the README hunk and context lines. `git diff` in the repo gives the exact text.)
