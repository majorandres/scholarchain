# Phase 08 — morning report (overnight run, 2026-11-20 23:39 to 2026-11-21 03:25 -06:00)

**STATUS: STOPPED AT THE PLANNED HUMAN GATE.** Phase 8 waves 0, 1 and 2 are done, each with a green `sbt check`. The run stopped before wave 3, as the overnight order says, because wave 3 needs your Voyage key. Side wave E (housekeeping) is done and reviewed: APPROVE. Its guard change waits for your ratification.

Nothing was committed. No AWS, Voyage or Anthropic call was made. No key or `.env*` file was read. Every file change was made by its owning agent with Write or Edit. Details are in `orchestrator-notes.md`.

## Waves and gates

| Step | Agent | Result | Gate |
|---|---|---|---|
| Reconcile | orchestrator | 13 name or shape differences (D1 to D13). None changes a decision. One conflict is held for you (H1, below). | — |
| Wave 0 (V12 config) | domain-engineer | COMPLETE | `sbt check` green, 744 s (`logs/w0-check.log`) |
| Wave 1a (queue, port, vectors, TextChunk) | storage-engineer | COMPLETE, storage 217 → 266 tests | `sbt check` green, 756 s (`logs/w1-storage-check.log`) |
| r1 (3 config keys so nothing is hardcoded) | domain-engineer | COMPLETE | `sbt check` green, 775 s (`logs/r1-core-check.log`) |
| Wave 1b (templates, chunking, Voyage client, semantic context, fixture) | rag-engineer | COMPLETE, rag 77 tests; all 9,550 r4 units render, 0 refused | **Wave-1 gate:** `sbt check` green, 774 s (`logs/w1-check.log`) |
| Wave 2 (`EmbedMain`, replay smoke test) | rag-engineer | COMPLETE, rag 104 tests (3 replay tests skipped until the vectors file exists) | **Wave-2 gate:** `sbt check` green, 765 s (`logs/w2-check.log`) |
| Side wave E, Part 2 (E3 schema versions) | dataset-engineer | COMPLETE; manifest validator OK | — |
| Side wave E, Part 1 (E1 deny table, E2 `.mcp.json`) | factory-engineer | COMPLETE; hook tests 519/519 before, 633/633 after (orchestrator rerun) | — |
| Side wave E review | code-reviewer | **APPROVE**: 2 minor, 2 nit, plus 1 pre-existing high-severity item | — |

No `sbt check` went red, so no repair round on a red check was needed. Only one sbt process ran at a time. Each gate was accepted only after its final `[success]` line and "Test marker updated", with no sbt process left and no checked file newer than the log. Every new test has a red run in `logs/`.

Fixture evidence (V10: the expectations were written before the recording): `units.jsonl` sha256 `dcff6bc7…1bde3` and `expectations.json` sha256 `a464e79a…fb682`, both written at 01:33 -06:00. Frozen copies are in `fixture-frozen-w1/`. The replay test also refuses a vectors file whose recorded hashes differ from these.

## Waiting on you

### 1. Wave 3: plain shell, `VOYAGE_API_KEY` set, from `/home/majorandres/scholarchain`
Use a fresh `sbt`, not `sbt --client`: the key reaches `runMain` only through the shell that started sbt.

```text
# 1. Record the fixture. It writes modules/rag/src/test/resources/fixture/vectors.jsonl and refuses to overwrite.
#    It makes 2 calls, about 6,000 to 9,000 tokens.
sbt "rag/runMain org.scholarchain.rag.EmbedMain record-fixture"

# Then tell the orchestrator. It runs `sbt check`, and the 3 replay tests must pass, not be skipped.

# 2. Run the r4 units twice into one new fake store. The second log must show voyageCalls=0.
sbt "rag/runMain org.scholarchain.rag.EmbedMain run --units modules/spark/target/w3-r4/out/run=sc-run-v1-08187dc437c8d6af50d513c6b44ed4368472efc7430096fbfdc45703cf718231/export/semantic-units --fake-store modules/rag/target/w3-store" 2>&1 | tee modules/rag/target/w3-run1.log
sbt "rag/runMain org.scholarchain.rag.EmbedMain run --units modules/spark/target/w3-r4/out/run=sc-run-v1-08187dc437c8d6af50d513c6b44ed4368472efc7430096fbfdc45703cf718231/export/semantic-units --fake-store modules/rag/target/w3-store" 2>&1 | tee modules/rag/target/w3-run2.log
```

- **Expected cost (estimate, not measured):** the 9,550 units come to about 1.9 to 2.7 million tokens, under the 5M cap. That is about 77 Voyage calls on the first run and 0 on the second, $0 within the free tokens, and under about $0.08 without them.
- **Exit codes:** 0 ok, 1 failure, 2 usage, configuration or key, 3 rejects. The last log line is `exit code: N`.
- **Optional query check:** `sbt "rag/runMain org.scholarchain.rag.EmbedMain query --text 'graph neural network researchers' --index researcher-profile-v1 --top-k 3 --fake-store modules/rag/target/w3-store"`
- **Memory:** if sbt runs out of memory, add `-J-Xmx3g`.
- **First real call:** wave 3 is the first time the real HTTP layer runs, and the first check of the Voyage response shape.
- **If a replay expectation misses the top 3:** do not edit the expectations. The test would flag the change. Decide what to do with it.

After wave 3 comes wave 4: `sbt check`, then the code-reviewer pass on the whole Phase 8 change. Both are still to do.

### 2. Housekeeping ratification (constitutional)
- **What to review:** `.claude/hooks/guard-dangerous.sh`, `.claude/hooks/tests/cases.jsonl`, `.mcp.json` and `docs/agents.md`.
  - Diff: `phase-07/diff-housekeeping-factory.patch`.
  - Reports: `phase-07/agent-report-factory-engineer-housekeeping.md` and `phase-07/review-report-housekeeping.md`.
  - The dataset part is `phase-07/diff-housekeeping-datasets.patch`.
- **Then:** ratify it or reject it, and restart the session.
- **The guard change is already live in this session.** Hooks are read at each call. To reject it, restore the four files from HEAD. They were clean before the change.
- **GitHub MCP:** if you use the GitHub MCP server, export `GITHUB_MCP_AUTHORIZATION` before you start `claude`. Its value is the whole header: `Bearer`, a space, then the token. The server failed to connect tonight with "Authorization header is badly formatted", which is what E2 addresses.
- **README:** `README.md:330` still names `GITHUB_PERSONAL_ACCESS_TOKEN`. documentation-engineer updates it at the Phase 7 gate, per the work order.

### 3. Decisions for you
- **H1. Vector keys across runs (affects Phase 14 and 15).** The Phase 7 vector key is `<documentType>:<entityId>:<window>`, with no run ID. Each profile states its run ID (V5).
  - The consequence: in the shared S3 Vectors indexes, the 10k and 50k runs (V3) would have every key that an earlier run also wrote refused with "key reused with different text". Nothing is overwritten.
  - The options:
    - put the run ID in the key (storage-engineer);
    - use indexes per run (Terraform);
    - clear the indexes between runs (destructive; you run it).
- **Confirm the provisional values:**
  - `embedding.requestTimeoutSeconds = 60`;
  - `rag.semanticContext.maxChars = 12000`. It is used as the total budget of one context. V11's wording could also be read as a budget per entry.
- **Launcher gap (pre-existing, high severity; reviewer's item 7).** `git.exe`, `aws.exe` and `python -m awscli` pass every guard rule except the new deny-table rows. `aws.exe` may read the Windows-side AWS profile, not `scholarchain-ro`. The reviewer recommends a factory-engineer follow-up before any phase that relaxes permissions:
  - treat these as `git` and `aws` in every rule;
  - add `settings.json` deny rules for `Bash(git.exe *)` and `Bash(aws.exe *)`, and for git reset, clean and branch deletion.
  - Outside the repository, consider WSL interop settings.

## Findings and dispositions

| # | Source | Severity | Finding | Disposition |
|---|---|---|---|---|
| H1 | storage w1, rag w1 | decision | A vector key is refused when a later run reuses it (above) | Held for you, before Phase 14 |
| D1–D13 | reconciliation | — | Name or shape differences between `prompt.md` and the accepted Phase 7 code | Resolved in favour of the code; recorded in `orchestrator-notes.md` |
| O1 | orchestrator | minor | The Voyage endpoint, the timeout and the consecutive-failure stop would have been hardcoded | Fixed by r1: three config keys |
| O2 | orchestrator | nit | `EmbedOptions.maxConsecutiveFailures` still has a default argument of `3` (EmbedMain passes the config value) | Recorded for the wave-4 review |
| O3 | domain w0, rag w1 | minor | `maxChars` is used as a total; V11 could be read as a budget per entry | Recorded; confirm (above) |
| O4 | domain r1 | minor | 60 s timeout is PROVISIONAL | Confirm (above) |
| S1 | storage w1 | minor | The token cap can be exceeded by up to one call per concurrent slot | Recorded (risk) |
| S2 | storage w1 | minor | The embedding job needs S3 writes to the rag bucket (`semantic-context/`), to reports, and to `graph/run=*/embedding/`. IAM is not checked. | For Phase 13 (infra-engineer) |
| S3 | storage w1 | nit | `TextChunk` and `SUPPORTED_BY` are storage-local labels, and the `SUPPORTED_BY` edge-ID formula is storage-local, not in core | Optional domain-engineer follow-up |
| S4 | storage w1 | nit | Text objects of a unit whose vector put fails stay in S3. A rerun skips them. | Recorded |
| R1 | rag w1/w2 | minor | The real HTTP transport and the Voyage response shape are untested until wave 3 | Wave 3 is the check |
| R2 | rag w1 | nit | The Voyage client does not read `Retry-After` | Recorded |
| R3 | rag w1 | nit | Long profiles hit the 1,500-character limit and drop optional lines deterministically | Recorded |
| HK-1 | housekeeping review | minor | DT misses some `git.exe` short-option clusters with attached values, and `git.exe -c alias...` | Follow-up (factory-engineer) |
| HK-2 | housekeeping review | minor | Five P1 cases now pass on the DT message's "overlaps P1" text, so the P1 force-push branch is no longer discriminated | Follow-up |
| HK-3 | housekeeping review | nit | The HTTP fast-reset match is literal: a file body or a URL-encoded action passes. This is not listed in the known limits. | Follow-up |
| HK-4 | housekeeping review | nit (pre-existing) | A shell alias defined on an earlier line (`alias gp='git push'`) hides a force push from the guard | Follow-up |
| HK-7 | housekeeping review | high (pre-existing) | The `.exe` and `awscli` launcher gap (above) | Your decision on a follow-up |

## Process notes
- **Guard blocks.** Each guard block was handled with the guard's own stated alternative (literal or absolute paths, or the Edit, Write or Read tool). None was worked around.
  - The orchestrator hit 1 (W4).
  - Agents hit these: domain 2+1, storage 1, rag 1, factory 4.
- **sbt launcher.** sbt needed `XDG_RUNTIME_DIR=/tmp/claude-1001/x` here (AccessDenied on `/run/user/1001`).
- **MCP servers.** `aws-api` closed its connection and `github` failed to authenticate. Neither was needed. No AWS call was made.
- **Evidence in `docs/agent-runs/phase-08/`:**
  - reports `agent-report-*.md` (verbatim);
  - diffs `diff-{core,storage,rag,prompts}.patch` against the pre-phase snapshot (`build.sbt` and `project/` are unchanged);
  - logs in `logs/`, with `logs/phase-08-validation.log` as the summary.
