# Phase 07 — Side wave E: housekeeping (factory-engineer, dataset-engineer)

This wave fixes three small gaps, each in its own files. **Run it only after the Phase 7 main session and the README side wave have stopped.** Part 1 changes the guard hook, and no session should run while its guard changes.

## Part 1 — factory-engineer (constitutional; the human ratifies)

Owned paths: `.claude/hooks/**`, `.mcp.json`, and `docs/agents.md` if a sentence there must change. Nothing else.

### E1. Name every destructive category explicitly in `guard-dangerous.sh`
- **The gap.** Today the guard blocks destructive Git through its inspection allowlist (`GIT_ALLOWED`), and destructive Neptune, DynamoDB and S3 Vectors operations through the general AWS rules. The blocks work, but no rule names these categories, so a reader of the hook cannot see that they are covered.
- **The fix.** Add one explicit deny table, used as the first check, with one entry per category and a block message that names the category. It must cover at least:
  - **Git:** `push` with `--force`, `-f` or `--force-with-lease`; `reset --hard`; `clean -f`/`-fd`/`-x`; `branch -D`;
  - **Neptune:** `aws neptune delete-db-cluster`, `delete-db-instance`; `aws neptune-graph delete-graph`; `aws neptunedata` fast reset (`execute-fast-reset`);
  - **DynamoDB:** `aws dynamodb delete-table`, `delete-backup`;
  - **S3 Vectors:** `aws s3vectors delete-index`, `delete-vector-bucket`, `delete-vectors`.

  These are real checks, not comments. The existing rules stay as they are: this table adds explicit coverage, and removes nothing.
- **Tests.** Add `cases.jsonl` entries for every new pattern. Each case states the expected exit code, and the block message must name the category. Add allowed neighbours too, so that read-only `describe-*`/`get-*`/`list-*` calls on the same services, `git status` and `git diff` still pass. Run `python3 .claude/hooks/tests/run-hook-tests.py` and `bash .claude/hooks/validate-agent-files.sh`. All cases pass, and the count is reported as "N of N".

### E2. `.mcp.json`: the GitHub `Authorization` header is one variable reference
- **Today:** `"Authorization": "Bearer ${GITHUB_PERSONAL_ACCESS_TOKEN}"`. A literal prefix around the reference reads as a literal secret value.
- **Change it to:** `"Authorization": "${GITHUB_MCP_AUTHORIZATION}"`. The new variable holds the whole header value (`Bearer <token>`).
- **Documentation:** document the variable name only, never a value, wherever `.mcp.json`'s variables are documented. The README (documentation-engineer) gets the new name at the Phase 7 gate.
- **Verification:** `python3 -c 'import json; json.load(open(".mcp.json"))'`, and the same line under `jq` if it is installed. The report names the one human step: export `GITHUB_MCP_AUTHORIZATION` in the shell before starting `claude`, if the GitHub MCP server is used.

### Factory-engineer rules
- Change only the files above, through Write or Edit.
- Run no AWS or Git command beyond `git status` and `git diff`.
- Save the report as `agent-report-factory-engineer-housekeeping.md`, with:
  - the diff of each file;
  - the hook-test output;
  - the list of new cases.
- Stop for the human's ratification. Commit nothing.

## Part 2 — dataset-engineer

Owned paths: `datasets/schemas/*.md`. Nothing else.

### E3. State a schema version in every schema note
- **What to add.** A "Schema version" section at the top of `crossref.md`, `dblp.md`, `openalex.md` and `orcid.md` with two parts:
  - **The upstream version, taken only from the files in the repository:**
    - Crossref: the `message-version` field of the cached responses in `datasets/raw/sample-cache/crossref/` (all 5 say `1.0.0`);
    - ORCID: the API version used in the fetch URL recorded in the manifest or the fetch script;
    - DBLP: the DTD file name and its MD5 from the manifest (`dblp-2023-06-28.dtd`);
    - OpenAlex: if neither the responses nor the manifest carry a version, say exactly that, and give the API base URL and the fetch date as the identification. Mark it UNVERIFIED.
  - **The notes' own version:** `<dataset>-schema-notes@1`, and a one-line rule that any change to the fields the pipeline reads bumps it.
- **Invent nothing.** Every value cites the file it came from. No network fetch.
- **Verification:** `python3 datasets/scripts/validate_manifest.py`, or whichever validator the manifest uses (cite it). It must still pass. Then grep that all four files have the section.
- **Report:** `agent-report-dataset-engineer-housekeeping.md`. Commit nothing.

## Then
code-reviewer reviews both parts, read-only, and saves `review-report-housekeeping.md`. It checks:
- every new guard entry is a working check with a test;
- no existing guard case changed its result;
- `.mcp.json` holds no literal secret-like value;
- the schema versions cite their sources.

Stop at the human gate.
