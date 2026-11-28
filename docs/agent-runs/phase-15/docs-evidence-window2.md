# Phase 15 — official documentation for the three unverified window-2 items (2026-11-26)

Fetched by the orchestrator (aws-docs MCP for AWS; WebFetch for platform.claude.com). Quotes are verbatim excerpts;
agents compare the code against these, not against our fakes.

## 1. ECS StopTask / API-task stop (exp-f-api-task-stop, api-task-stop.sh)

**StopTask API** — https://docs.aws.amazon.com/AmazonECS/latest/APIReference/API_StopTask.html
- "When you call `StopTask` on a task, the equivalent of `docker stop` is issued to the containers running in the task.
  This results in a stop signal value and a default 30-second timeout, after which the `SIGKILL` value is sent and the
  containers are forcibly stopped. This signal can be defined in your container image with the `STOPSIGNAL` instruction
  and will default to `SIGTERM`. If the container handles the `SIGTERM` value gracefully and exits within 30 seconds from
  receiving it, no `SIGKILL` value is sent."
- `reason`: "An optional message specified when a task is stopped. ... the message appears in subsequent DescribeTasks
  API operations on this task." Required: No.
- `task`: "The full Amazon Resource Name (ARN) of the task." Required: Yes. (Our printed block passes the short task ID.)
- `cluster`: "The short name or full Amazon Resource Name (ARN) of the cluster ..."

**ListTasks API** — https://docs.aws.amazon.com/AmazonECS/latest/APIReference/API_ListTasks.html
- desiredStatus: "The default status filter is `RUNNING`, which shows tasks that Amazon ECS has set the desired status to
  `RUNNING`." Note: "Although you can filter results based on a desired status of `PENDING`, this doesn't return any
  results. Amazon ECS never sets the desired status of a task to that value (only a task's `lastStatus` may have a value
  of `PENDING`)." (So a RUNNING-desired list includes tasks whose lastStatus is still PENDING or PROVISIONING.)
- serviceName: "limits the results to tasks that belong to that service."

**Service replacement** — https://docs.aws.amazon.com/AmazonECS/latest/developerguide/task-maintenance.html
("How does Amazon ECS handle tasks that are part of a service?")
- "When the Amazon ECS scheduler stops the tasks, it uses the minimum healthy percent and launches a new task in an
  attempt to maintain the desired count for the service." (This text is about scheduler-initiated retirement; for a
  task stopped by StopTask, the service scheduler likewise starts a replacement to restore the desired count — the
  docs' general service description: https://docs.aws.amazon.com/AmazonECS/latest/developerguide/ecs_services.html.
  Not quoted for the StopTask case specifically; the first live run is the evidence.)

## 2. Anthropic error and refusal shapes (D's clean stop, load-client.sh --stop-on-provider-limit)

**Errors** — https://platform.claude.com/docs/en/api/errors
- "400 - `invalid_request_error`: ... The API also returns a 400 when usage reaches an organization or workspace spend
  limit you set."
- "402 - `billing_error`: There's an issue with your billing or payment information."
- "429 - `rate_limit_error`: Your organization has hit a rate limit, reached its usage tier's monthly spend cap, or
  reached a spend limit on the Claude Code workspace. A tier spend-cap 429 has no `retry-after` header and keeps failing
  until access resumes".
- "529 - `overloaded_error`: The API is temporarily overloaded."
- Shape: "The API always returns errors as JSON, with a top-level `error` object that always includes a `type` and
  `message` value. The response also includes a `request_id` field". "Some errors also have an error code in
  `error.details.error_code`." Spend cap: `"details": { "error_code": "enforced_spend_limit_reached" }`.
- Streaming: "an error can occur after the API returns a 200 response. In that case, error handling doesn't follow these
  standard mechanisms." "The SDK doesn't retry an error in a stream."
- SDK retries: "Otherwise, the SDK retries connection errors, timeouts, and the statuses 408, 409, 429, and 500 and above."

**Spend limits** — https://platform.claude.com/docs/en/api/rate-limits (sections "Reaching your spend cap", "Setting
your own spend limit")
- **The human's Console limit is "a spend limit you set":** "When usage reaches a spend limit you set, requests return
  HTTP 400 with error type `invalid_request_error`. The message starts with `You have reached your specified API usage
  limits`, or `You have reached your specified workspace API usage limits` for a workspace limit, and states when access
  resumes."
- Tier cap: "API requests return HTTP 429" with `rate_limit_error` and `error.details.error_code`
  `enforced_spend_limit_reached`; "the response has no `retry-after` header. Retrying, including the SDK's automatic
  retries, fails until access resumes."
- Ramp limit: 429 `rate_limit_error` with `error.details.error_code` `ramp_limit_exceeded`; wait `retry-after`.

**Refusal** — https://platform.claude.com/docs/en/build-with-claude/handling-stop-reasons
- "Safety classifiers return this stop reason as a normal HTTP 200 response, not an error."
- "`stop_details` is `null` for all stop reasons other than `refusal`." On a refusal it "identifies the policy category
  that triggered it" (fields per the skill reference: `type: "refusal"`, `category`, `explanation`).
- A refusal is not a limit: it should not count toward a provider-limit stop.

## 3. S3 Vectors permissions for E's visibility listing (scholarchain-ro)

**ListVectors API** — https://docs.aws.amazon.com/AmazonS3/latest/API/API_S3VectorBuckets_ListVectors.html
- "You must have the `s3vectors:ListVectors` permission to use this operation."
- "With only `s3vectors:ListVectors` permission, you can list vector keys when `returnData` and `returnMetadata` are
  both set to false or not specified."
- "If you set `returnData` or `returnMetadata` to true, you must have both `s3vectors:ListVectors` and
  `s3vectors:GetVectors` permissions. The request fails with a `403 Forbidden` error if you request vector data or
  metadata without the `s3vectors:GetVectors` permission."
- maxResults default 500, max 1000; a page can stop early at 1 MB with a nextToken; segmentCount 1-16 for parallel
  listing.

**Policy actions** — https://docs.aws.amazon.com/AmazonS3/latest/userguide/s3-vectors-access-management.html
- ListVectorBuckets (List, account), GetVectorBucket (Read), ListIndexes (List), GetIndex (Read), GetVectors (Read),
  ListVectors (Read), QueryVectors (Read; GetVectors also required for metadata filters or returnMetadata).
- E's check needs the runId from vector metadata, so it needs **ListVectors + GetVectors** on the index (and ListIndexes /
  GetIndex to find it), plus whatever the bucket's encryption requires (not in these excerpts; checked live).
