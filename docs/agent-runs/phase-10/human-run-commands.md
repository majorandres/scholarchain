# Phase 10, wave 3: optional human run on the r4 stores

Not run by any agent. Run in a plain shell (not the Claude Code session), from the repository
root, with a fresh `sbt` (not `--client`). Paste each key only at the hidden `read -rs` prompt,
never into a file, a command line or the session.

- **Stores (read-only):** graph `modules/storage/target/w3-fake-r1`, vectors
  `modules/rag/target/w3-store` (Phase 9 K8 paths). `ServiceMain --store file` writes only to
  `--audit`, which must be a NEW directory (it creates it). The Phase 9 audit directory
  `modules/rag/target/ask-audit` is not used.
- **Heap:** `-J-Xmx9g` (P8, D20). `services/run` is not forked, so the server runs in the sbt JVM.
- **Model:** `SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID` is deliberately NOT set, so the default
  `claude-haiku-5-5` applies (setting the smoke placeholder `smoke-model` would make every model
  call fail). The other `SCHOLARCHAIN_*` values are the placeholders service-engineer used; the
  file store makes no AWS call.
- **Cost:** two questions, at most $0.025 each at the H1 prices (Phase 9 wave 3 `ask`: about $0.016
  for 10 questions), plus two Voyage query embeddings.
- **Timing:** Phase 9 `ask` took 11 to 37 s per question. `services.query.syncTimeoutMs` is
  60000, so a sync request normally returns 200; if it returns 202, poll the job (step 3c).

## Terminal 1: the server

```bash
cd /home/majorandres/scholarchain
export XDG_RUNTIME_DIR=/tmp/sbt-run-$(id -u)
mkdir -p "$XDG_RUNTIME_DIR"
chmod 700 "$XDG_RUNTIME_DIR"
read -rs ANTHROPIC_API_KEY && export ANTHROPIC_API_KEY
read -rs VOYAGE_API_KEY && export VOYAGE_API_KEY
env SCHOLARCHAIN_AWS_REGION=smoke-region-1 SCHOLARCHAIN_BUCKET_RAW=smoke-raw \
    SCHOLARCHAIN_BUCKET_CURATED=smoke-curated SCHOLARCHAIN_BUCKET_GRAPH=smoke-graph \
    SCHOLARCHAIN_BUCKET_RAG=smoke-rag SCHOLARCHAIN_BUCKET_ARTIFACTS=smoke-artifacts \
    SCHOLARCHAIN_BUCKET_LOGS=smoke-logs SCHOLARCHAIN_BUCKET_REPORTS=smoke-reports \
    SCHOLARCHAIN_VECTOR_BUCKET=smoke-vectors SCHOLARCHAIN_TABLE_PREFIX=smoke \
    SCHOLARCHAIN_NEPTUNE_ENDPOINT=neptune.smoke.invalid \
    SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN=arn:aws:iam::000000000000:role/smoke \
    SCHOLARCHAIN_ANTHROPIC_SECRET_ID=smoke/anthropic SCHOLARCHAIN_VOYAGE_SECRET_ID=smoke/voyage \
    SCHOLARCHAIN_SERVICES_AUTH_MODE=local \
    SCHOLARCHAIN_SERVICES_HTTP_BIND_ADDRESS=127.0.0.1 \
    SCHOLARCHAIN_SERVICES_HTTP_PORT=18080 \
  sbt -J-Xmx9g "services/run --store file --fake modules/storage/target/w3-fake-r1 --vectors modules/rag/target/w3-store --audit modules/services/target/p10-human-audit" \
  2>&1 | tee modules/services/target/p10-human-server.log
```

Wait for the log line `ready` (loading the r4 graph takes a while). Ctrl-C stops the server
(it also ends this sbt). Then `unset ANTHROPIC_API_KEY VOYAGE_API_KEY`.

## Terminal 2: health, then 2 questions

```bash
cd /home/majorandres/scholarchain
curl -si http://127.0.0.1:18080/healthz
curl -si http://127.0.0.1:18080/readyz | tee modules/services/target/p10-human-readyz.txt
```

`/readyz` must be 200 before continuing; a 503 names the reason code (e.g. `ANTHROPIC_KEY_MISSING`).

```bash
# 3a. question 1 (sync)
curl -si -X POST http://127.0.0.1:18080/v1/query \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: p10-human-q1' \
  -d '{"question":"Who are Radu Timofte'"'"'s strongest coauthors?","mode":"sync"}' \
  | tee modules/services/target/p10-human-q1.txt

# 3b. question 2 (sync)
curl -si -X POST http://127.0.0.1:18080/v1/query \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: p10-human-q2' \
  -d '{"question":"What is the shortest coauthorship path between Radu Timofte and Dacheng Tao?","mode":"sync"}' \
  | tee modules/services/target/p10-human-q2.txt

# 3c. only if a POST returned 202: poll the job, then fetch the result (replace JOB_ID,
#     percent-encoding ':' as %3A)
curl -si http://127.0.0.1:18080/v1/jobs/JOB_ID
curl -si http://127.0.0.1:18080/v1/jobs/JOB_ID/result

# 4. for each answer: the explanation and one cited evidence item (replace the IDs from the
#    answer's queryId and a VERIFIED claim's evidence ID, ':' as %3A)
curl -si http://127.0.0.1:18080/v1/explain/QUERY_ID | tee modules/services/target/p10-human-q1-explain.txt
curl -si http://127.0.0.1:18080/v1/evidence/EVIDENCE_ID | tee modules/services/target/p10-human-q1-evidence.txt
curl -si http://127.0.0.1:18080/metrics
```

Expected (not verified, no model call made by any agent): q1 resolves Radu Timofte to
`dblp:homepages/24/8616` and lists strongest coauthors with W_r evidence; q2 returns a bounded
path with path evidence, or a labelled abstention if no path lies within the hop limit. Any
abstention is a 200 answer, not an error.
