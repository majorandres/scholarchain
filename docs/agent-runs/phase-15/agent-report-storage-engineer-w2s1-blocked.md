STATUS: BLOCKED-ON
OWNER: storage-engineer
WORK ORDER: Phase 15 window-2 prep W2-S1. Add an opt-in `--skip-entity-links` flag to `LoadMain load`.
FILES CREATED: none
FILES MODIFIED: none. Every Edit was refused by the guard, so the worktree is unchanged. `git diff --stat` against the base (fbe11ac) is empty.
COMMANDS RUN: Read of LoadMain.scala, LoadService.scala, LoadServiceSpec.scala; grep and wc inspection; `git rev-parse` and `git log` inspection. I ran no sbt command and made no AWS call.
TEST RESULTS: not run, because nothing was changed.
VALIDATION RESULTS: none
ASSUMPTIONS: none that matter, since no change was made.
RISKS: none introduced.
MANUAL ACTION REQUIRED: The orchestrator must decide how to get this change made (see BLOCKED-ON).
BLOCKED-ON OWNER: factory-engineer (path-map or guard amendment), through the orchestrator. The human ratifies.
BLOCKED-ON EVIDENCE: My first Edit was /home/majorandres/scholarchain/.claude/worktrees/agent-ab3d661ee1529c949/modules/storage/src/main/scala/org/scholarchain/storage/LoadService.scala. The guard returned: "BLOCKED by .claude/hooks/guard-dangerous.sh. What: Edit to /home/majorandres/scholarchain/.claude/worktrees/agent-ab3d661ee1529c949/modules/storage/src/main/scala/org/scholarchain/storage/LoadService.scala (actor: storage-engineer). Class: W1 path-fence (storage-engineer). Why: the path is outside storage-engineer's owned paths in docs/agents.md. Action: Return BLOCKED-ON ambiguous or unowned (route to factory-engineer for a path-map amendment)." All 6 parallel Edits to that file got the same block, and I did not retry them. The likely cause is that the worktree lives under `.claude/worktrees/...`, so the guard does not match the path to the `modules/storage/**` row. I did not work around it (no Bash writes, no other path).
NEXT GATE: Pick one of three routes: (1) factory-engineer prepares a guard or path-map fix so worktree paths resolve to their owners, and the human ratifies it; (2) re-run W2-S1 in the main checkout instead of a worktree; (3) treat the worktree path fence as a known limit and have the human apply the design below.

Worktree path: /home/majorandres/scholarchain/.claude/worktrees/agent-ab3d661ee1529c949
Branch: worktree-agent-ab3d661ee1529c949 (base fbe11ac)

Store schemas and keys: unchanged by the design below. Idempotency and retry: unchanged. Service limits: none stated. Human-run AWS commands: none.

Design for the re-run (not implemented, not tested):
- LoadMain.scala: add `--skip-entity-links` to the `flags` set in `parse`; pass `skipEntityLinks = flags.contains("--skip-entity-links")` into `LoadOptions` for `load`; `load-chunks` currently checks only option keys, so add a refusal for the flag there (`plan` and `plan-chunks` already reject any flag); update the usage line and scaladoc.
- LoadService.scala: `skipEntityLinks: Boolean = false` in `LoadOptions`; new `StageStatus.SkippedByFlag`, counted as ok in `LoadOutcome.ok`; in `load`, the dynamodb branch calls `entityLinksSkippedByFlag` instead of `entityLinks` when the flag is set: stage `load#dynamodb#entity-links`, message "skipped by --skip-entity-links (operator opt-in; EntityLinkCache and its ER guard row not read or written, no ledger record for this stage)"; `describe` prints `SKIPPED-BY-FLAG`. The skip creates no ledger record for the stage (a SUCCEEDED record would make a later load without the flag treat the stage as done). The `load#run` record gets attributes `skipEntityLinks=true`, `skipEntityLinksFlag=--skip-entity-links`, `skippedStage=load#dynamodb#entity-links` and count `stagesSkippedByFlag=1`, only when the flag is set (byte-for-byte unchanged otherwise). The run record is written only when at least one stage loaded or failed, as today; if every other stage was already loaded, the skip shows only in the output line.
- Interactions: the flag with `--stores` lacking `dynamodb` is refused (exit 2, "refused: --skip-entity-links needs dynamodb in --stores…"; refusal over a silent no-op so a runbook typo is not hidden). With `--reload` accepted (applies to the other stages; no entity-links attempt record). `--er` accepted and ignored with the flag. The flag never calls `EntityLinkCacheGuard` or the cache port.
- modules/storage README.md: add the flag to the `load` line (line 30) and a semantics note beside the stage description (lines 44-47).
- Tests (new SkipEntityLinksSpec.scala, Run/fixture pattern from LoadServiceSpec; each fails without the change because the flag is unknown): (1) load run A with All, then run B (different ER run) with s3,dynamodb and the flag into a fresh Run directory holding A's ER guard: exit 0, artifacts and Neptune LOADED, output "load#dynamodb#entity-links: SKIPPED-BY-FLAG", no entity-links ledger record for B; (2) without the flag, B with All exits 1, entity-links REFUSED, Neptune stages not run; (3) the `load#run` record for B carries the attributes and count, and not without the flag; (4) with the flag, tables/EntityLinkCache.jsonl sizes and the guard row are unchanged; (5) flag with `--stores s3,neptune` exits 2 and writes nothing; (6) flag with `--reload` redoes artifacts under `#attempt2` and creates no entity-links attempt; (7) `load-chunks --skip-entity-links` exits 2.

Loader command for the window-2 runbook (B, fresh run), as written by the agent:
`sbt "storage/runMain org.scholarchain.storage.LoadMain load --manifest <B-run-dir>/load-manifest.json --stores s3,dynamodb,neptune --skip-entity-links"`. It works only after the change above is implemented and ratified.

---
Orchestrator notes (not part of the agent's report):
- Same root cause as agent-report-infra-engineer-w2i1-blocked.md: worktrees at .claude/worktrees/ fall under the
  `.claude/**` fence.
- The agent's loader command is wrong for this deployment: the loader runs as the ECS task `${PREFIX}-loader` with the
  container command ["load","--manifest",M,"--stores","s3,dynamodb,neptune","--skip-entity-links"] (runbook step 6), not
  through sbt. The window-2 runbook uses the ECS form.
