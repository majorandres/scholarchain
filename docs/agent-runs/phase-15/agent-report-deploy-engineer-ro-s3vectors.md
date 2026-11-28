STATUS: COMPLETE
OWNER: deploy-engineer
WORK ORDER: Phase 15 pre-window-2 read-only check: can scholarchain-ro run the S3 Vectors calls that experiment E's visibility listing needs?
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN (all read-only, AWS_PROFILE=scholarchain-ro; account IDs masked):
- aws sts get-caller-identity --query Arn
- aws s3vectors list-vectors help (flag names)
- aws iam list-attached-user-policies, list-user-policies, list-groups-for-user
- aws iam simulate-principal-policy (8 actions, resource "*" by default)
- aws iam get-user-policy (inline policy statements)
- aws s3vectors list-vector-buckets, get-vector-bucket, list-indexes
- aws s3vectors list-vectors --max-results 2 on paper-abstract-v1, without and with --return-metadata. I also ran the with-metadata form on researcher-profile-v1 and collaboration-path-v1. I never used --return-data.
TEST RESULTS: not applicable (no sbt, no scripts run)
VALIDATION RESULTS:
1. Identity: IAM user `scholarchain-readonly` (account masked as <account-id>). No role. IAM list/get calls were allowed.
   - Managed policy: ReadOnlyAccess.
   - Inline user policies: scholarchain-ro-emr-read and scholarchain-ro-s3vectors-read.
   - Groups: none returned.
   - The inline s3vectors policy is Allow s3vectors:Get* and s3vectors:List* on Resource "*".
2. simulate-principal-policy was allowed. Resource "*" was used by default. Decisions:
   - s3vectors:ListVectorBuckets: allowed
   - s3vectors:GetVectorBucket: allowed
   - s3vectors:ListIndexes: allowed
   - s3vectors:GetIndex: allowed
   - s3vectors:ListVectors: allowed
   - s3vectors:GetVectors: allowed
   - s3vectors:QueryVectors: allowed (I did not trace which policy grants it; probably ReadOnlyAccess)
   - kms:Decrypt: implicitDeny
3. Live calls:
   - list-vector-buckets succeeded and returned 1 bucket, `scholarchain-course-<account-id>-vectors` (the `<vector-bucket>`).
   - get-vector-bucket succeeded. Encryption type is AES256, which is SSE-S3, not SSE-KMS.
   - list-indexes succeeded and returned 5 indexes: collaboration-community-v1, collaboration-path-v1, paper-abstract-v1, researcher-profile-v1, topic-institution-summary-v1. The index is named `paper-abstract-v1`, not `paper-abstract`.
   - list-vectors on paper-abstract-v1 without metadata succeeded, rc=0, and returned 0 keys.
   - list-vectors on paper-abstract-v1 with --return-metadata succeeded, rc=0, and returned 0 keys. No 403 or AccessDenied.
   - researcher-profile-v1 and collaboration-path-v1 with --return-metadata also succeeded and returned 0 keys.
   - Metadata field names could not be observed. Every index I checked is empty (0 vectors), so there was no first vector to read. My first with-metadata attempt printed only a JMESPath error, from calling keys() on a null first element. That was a query defect, not an AWS error.
4. KMS: not applicable. The bucket is SSE-S3 (AES256), so no KMS permission is needed. The simulated kms:Decrypt implicitDeny is irrelevant for this bucket. It would matter only if a bucket or index used SSE-KMS.
5. Conclusion: YES. E's visibility listing can run under scholarchain-ro as is. ListVectors with --return-metadata (which needs GetVectors) is authorized and worked live, and the simulation shows no missing actions.
   - Caveat 1: the listing returned 0 vectors on the three indexes I tried, and I did not test the other two. The metadata runId field names are therefore unverified. If E runs before the load, it will see nothing. Whether the load has happened is not shown by this check.
   - Caveat 2: the call succeeding on an empty index does not prove GetVectors is exercised on real data. The simulation says it is allowed.
   - Caveat 3: I did not check the non-AWS "which indexes E expects to be populated" question.
ASSUMPTIONS: the project's vector bucket is the only one in the account (list-vector-buckets returned exactly 1). I did not check bucket or index resource policies, which could in principle deny. The live calls succeeded anyway.
RISKS: the empty indexes mean E's visibility check cannot be validated end to end until vectors exist. No IAM change is needed.
MANUAL ACTION REQUIRED: none for permissions. Re-run the with-metadata listing after vectors are loaded to confirm metadata field names, including runId.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: orchestrator decides window 2 sequencing. After the vector load, re-check the listing and the metadata field names.

Deployment record: not a deployment. No commit, plan, or deploy was involved. Account is masked, and the Region is the profile default (not printed).
Revisions and digests: not applicable.
Health and smoke results: not run.
Alarms: not checked.
Rollback actions: none.

---
Orchestrator notes (not part of the agent's report):
- The empty indexes are expected: Phase 14 embedded its 500 units only into collaboration-community-v1
  (phase-14 final-report.md:40; step 9 report lines 43-44); A and B have not embedded yet. The vector bucket is not
  behind a toggle (modules/s3_vectors has no count; envs/course/main.tf:102), so it persists across windows.
- Follow-up sent to the same agent: list collaboration-community-v1 with --return-metadata to observe the real metadata
  field names and the run-ID field. The index names carry a `-v1` suffix; any command or manifest text that says
  `paper-abstract` as an index name must use `paper-abstract-v1` (to check in the experiment-engineer docs report).

## Follow-up (same agent, verbatim)
STATUS: BLOCKED-ON
OWNER: deploy-engineer
WORK ORDER: Follow-up to the S3 Vectors check. Run a minimal read-only list-vectors on collaboration-community-v1 with --max-results 2 --return-metadata. Report rc, key count, first-key shape, metadata field names, whether a runId field is present, and whether nextToken is present.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: one command, blocked before execution by the PreToolUse guard (no AWS call was made). It was a compound of list-vector-buckets and list-vectors on collaboration-community-v1 with --return-metadata, --profile scholarchain-ro and a --query projection. The projection contained the JMESPath fragment `vectors[0].key`.
TEST RESULTS: not applicable
VALIDATION RESULTS: none. rc, key count, key shape, metadata field names, runId presence and pagination are all NOT observed.
ASSUMPTIONS: the guard's K1 rule matched the text `.key` in my --query expression. This is the documented false block for `.key`-suffixed names in docs/agents.md, "False blocks". The query only reads the vector's key field, not a secret.
RISKS: none from this run. Nothing was executed.
MANUAL ACTION REQUIRED: the human can run the listing in a separate terminal. Or the orchestrator can re-issue the work order with an explicit decision to let me rephrase the projection. The block message forbids me from retrying or working around it, so I did not reword the query on my own. For example, a rewording could print whole vector objects and then pick fields, and I did not try that.
BLOCKED-ON OWNER: human
BLOCKED-ON EVIDENCE: guard message: "BLOCKED by .claude/hooks/guard-dangerous.sh. Class: K1 secret-read (decision E and floor 4). Why: the command references a secret or credential path: k0:vectors[0].key. Action: A human must perform this operation, if it is needed at all, in a separate terminal outside the agent session. Do not retry or work around this block."
NEXT GATE: the human or orchestrator decides whether I may rephrase the query (without the `.key` text) or the human runs the listing. The earlier report (permissions check) is unchanged. The scholarchain-ro permissions allow ListVectors and GetVectors, and the bucket is SSE-S3.

Human's read-only run (scholarchain-ro, 2026-11-26, the human's report): list-vectors on collaboration-community-v1
with --max-items 2 --return-metadata works: n=2, more (NextToken) true; first key
"collaboration-community:dblp:homepages/11/4747:all" (documentType:entityId:window); metadata fields communityId,
documentType, embeddingModel, runId, templateVersion, textHash, textS3Uri, windowEndYear, windowStartYear; runId is the
Phase 14 run (sc-run:v1:9177977c...). So E's visibility listing can filter on metadata.runId client-side.

Orchestrator note: per the guard rule (a block is never worked around), the listing goes to the human as a
read-only command; the same `.key` false block will hit any agent-run E visibility listing, so E's visibility check is
a human-run read-only step in the window-2 runbook (or the human decides otherwise).
