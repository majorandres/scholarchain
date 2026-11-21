# Phase 07 — human decisions

## At the wave-4 gate (review REQUEST_CHANGES, 2026-11-20)

- **G1. Finding 3: the loader role gets narrow S3 write access; the loader keeps its writes.**
  - **Why:** L8 gives `ObjectStore` the manifests, the evidence lists and the reports. On AWS the evidence objects already exist, because EMR wrote them, so stage 1 becomes a read-and-hash check. Equal hashes are Skipped, and a different hash is a conflict. That check is worth keeping. The reject lists also need a home.
  - **No conflict with Phase 12 I-8.** Item 5 of I-8 limits the loader's DynamoDB tables, and that stays as it is.
  - **Scope:** `s3:PutObject` on the graph bucket under the graph prefix only. `s3:GetObject` and `s3:PutObject` on the reports bucket under the reports prefix only. No `s3:DeleteObject`, and no other bucket.
  - **Known limit:** IAM does not stop an overwrite under those prefixes. The code never overwrites, because every write uses `If-None-Match: *`.
- **G2. One repair round** (`repair-01-prompt.md`):
  - storage-engineer fixes findings 1, 2, 5, 6, 7, 8 and 9, the parameter part of 11, and the wording of 14;
  - infra-engineer fixes 3 and 4;
  - then wave 3 is run again on fake stores, the orchestrator runs a complete `sbt check` (finding 10), and code-reviewer re-reviews.
- **G3. Finding 4: yes.** infra-engineer updates the container environment variables in `infra/terraform/envs/course/main.tf` and the infra README to the Phase 7 names.
  - This changes the reviewed Phase 12 plan. That is expected: I-14 already says the first apply in Phase 14 uses a fresh plan, compared against the signed one.
- **G4. The design choices made during the phase are accepted:**
  - evidence in 1,024 sharded files, with `<shard>#<edgeId>` pointers and the first 10 IDs inline;
  - no AuthorMention vertex for an unresolved mention;
  - DatasetSnapshot ID equal to the run ID;
  - the fifth summary-split field;
  - paper-abstract sources as a sorted, comma-joined string;
  - the default values (retries 5 / 200 ms / 10 s, 10 inline IDs, 1,024 shards, load timeout 3,600 s);
  - the topic and institution summary split;
  - the rewritten F3 sentence in the Spark README.

  **Recorded consequence:** the fifth split field changes run-ID hashes, so Phase 6 run IDs are not comparable with run IDs from Phase 7 on. No metric definition changed, so `SparkVersions.Metric` stays as it is.
- **G5. The legacy Phase 6 `neptune/` CSV stays for now.** `LoadManifest` refuses it (it requires `export/`), so it cannot be loaded by mistake. Removing it is a Spark change with its own review, and nothing needs that now.
- **G6. Integration tests remove only their own `it-` items** (L13). Accepted. Only the human runs them.
- **G7. The items not yet checked against AWS are settled in Phase 14, before the first real load**, with the human-run `AwsStoresContractSuite` and the small run:
  - `;` inside a plain String edge column;
  - the openCypher path templates and `LIMIT $limit`;
  - the loader status strings;
  - `GetVectors` on missing keys;
  - the S3 Vectors filter operators;
  - the Neptune fast-reset API.
- **G8. The rule breaks are noted, and none changed code correctness:**
  - dataset-engineer's bulk `sed` was a rename only;
  - build-engineer left a wait loop, which the orchestrator stopped;
  - spark-engineer called a check green while it was still running.

  The single Wave1Spec timeout happened under competing sbt runs. Rule kept: one sbt process at a time.
- **G9. Cleanup:**
  - **Keep `modules/spark/target/w3-r4`.** The repair's wave-3 rerun and Phase 8 read it.
  - **Delete `modules/storage/target/w3-fake` after this phase's gate.** The human does this; the repair writes to a new directory.
- **G10. Finding 13 (line breaks in CSV values become spaces) is accepted as known.** The Neptune text of a value with a line break differs from its Parquet text, and the Parquet is the source of truth. There is no re-export now.
- **G11. Finding 12 (`plan` needs the full environment) is deferred** to Phase 13 packaging.

## At the repair-01 gate (re-review APPROVE, 2026-11-20)
- **G12. The loader IAM change is approved** as G1 scoped it. It writes under `graph/*` in the graph bucket, and reads and writes under `reports/*` in the reports bucket, from one prefix variable. It has no delete. The known limit stands: IAM cannot stop an overwrite there, so the code's create-only writes are the control.
- **G13. Container settings Terraform does not pass yet:**
  - the synthesis model ID;
  - the embedding model ID and dimension;
  - the Anthropic and Voyage secret IDs.

  They were missing before Phase 7 too. infra-engineer adds them in Phase 13, together with the Phase 8 and 9 keys, and container startup is checked there.
- **G14. Both Terraform plans are rerun by the human before Phase 14.** They are expected to differ from the Phase 12 checksums, because the loader policy and the task environment changed. They are compared as I-14 says.
- **G15. Re-review minor findings 1 and 2 are carried to Phase 13, and must be fixed before the first real load.**
  - **Finding 1:** record the Neptune load ID when the job starts, and have `--reload` refuse while an earlier job is still running.
  - **Finding 2:** the guard record follows the latest reload.
- **G16. Re-review nits 3 to 7 are recorded, with no change.** Nit 7 is already corrected in the notes.
- **G17. The G7 AWS check list gains two items:**
  - the path search by increasing hop count;
  - whether Neptune loads empty folder-marker objects under a prefix.
- **G18. Routing note.** `repair-01-prompt.md` gave the core config keys to storage-engineer by mistake. The orchestrator correctly routed them to domain-engineer, the owner of `modules/core`.
