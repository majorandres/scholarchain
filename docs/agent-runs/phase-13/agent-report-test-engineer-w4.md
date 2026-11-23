STATUS: COMPLETE
OWNER: test-engineer
WORK ORDER: Phase 13 wave 4: gate runs (check.sh, package.sh --allow-dirty, local smoke and load against the fixture service)
FILES CREATED: none (repository)
FILES MODIFIED: none (repository). Gate 5 updated .claude/.last-test-run through sbt markTestRun, as designed.
COMMANDS RUN:
- Step 1: `XDG_RUNTIME_DIR=/tmp/claude-1001/x bash scripts/check.sh` (background). My first attempt used a `$XDG_RUNTIME_DIR` write target. The guard blocked it (W4) and I did not work around it. I re-ran with the literal path.
- Step 2: `XDG_RUNTIME_DIR=/tmp/claude-1001/x bash scripts/package.sh --allow-dirty`
- Step 3a: `sbt -batch "export services/Runtime/fullClasspath"`, with the output saved. Nothing else ran sbt at the time. I used this because the services jar is thin.
- Step 3b: `java -Xmx2g -cp <exported classpath> org.scholarchain.services.ServiceMain --store fixture`, backgrounded. The env was the smoke placeholders from phase-10 human-run-commands.md, with AUTH_MODE=local, BIND=127.0.0.1 and PORT=18080. No API key was set.
- Step 3c: `bash scripts/smoke-test.sh --local http://127.0.0.1:18080`
- Step 3d: `bash load-tests/load-client.sh --local http://127.0.0.1:18080 --concurrency 2 --duration 60 --max-requests 10 --out-dir /tmp/claude-1001/p13-w4/load/run1 --constraints-json '{"operations":["DIRECT_COAUTHORS"]}' --questions-file load-tests/questions-fixture.txt`, then `bash load-tests/summarize-load.sh /tmp/claude-1001/p13-w4/load/run1`
- Step 3e: `kill 3012489`, then `ps`/`pgrep`.
- Two guard blocks, neither worked around:
  - The `$XDG_RUNTIME_DIR` write target (W4, above).
  - My first load command used an `awk` with `$7`. The guard blocked it as X1 indirect-execution. I replaced the awk with `cut | sort | uniq -c`, which is a different command and not a bypass of the blocked one.
- One of my own mistakes: the first load-client run was refused (rc=2) because the parent folder /tmp/claude-1001/p13-w4/load did not exist. I created it with mkdir and re-ran. The single run reported below is the second. Because DIR must not exist, the refused run left nothing behind.
TEST RESULTS:
- Step 1 (check.sh): rc=0, `RESULT: PASS every gate passed`. All five gates passed (list below).
- Step 2 (package.sh): rc=0, PASS.
- Step 3 smoke: 6 of 6 checks PASS, rc=0.
- Step 3 load: 10 requests, 10 returned 200, 0 errors.
- sbt `Passed: Total` lines (from sbt's per-project summaries, all with Failed 0, Errors 0):
  - 360
  - 212
  - 57
  - 390 (Ignored 1)
  - 451
  - 123
  - 510
  - 201
  - 375
- That is 2679 passed, 0 failed, 1 ignored among those nine. Each summary appears twice in the log, once at run time and once in the end-of-run recap. Several projects reported `Total 0`. The final lines also show `Total 50` (Ignored 1), which I did not attribute to a project; it appears only once, among the later `Total 0` summaries. I did not map totals to projects.
- sbt reported "Test marker updated after 9 passing test tasks" and `Total time: 972 s (0:16:12.0)`.
VALIDATION RESULTS:
- CHECK-GATE 1 agent-system PASS (validate-agent-files: OK, 18 agents, 5 commands, matrix rows 18, hook test cases 675)
- CHECK-GATE 2 shell PASS
- CHECK-GATE 3 terraform PASS
- CHECK-GATE 4 schemas PASS ("RESULT: PASS 6 manifest(s) valid")
- CHECK-GATE 5 sbt-check PASS
- `CHECK-RECORD /tmp/scholarchain-records/check-record.json result=PASS`
- The check record shows commit e7930203fe5434351676f73bcd79053f89de7854, tree dirty, started 2026-11-23T16:58:49Z, ended 17:32:07Z, failedGate null.
- `RESULT: PASS every gate passed`
- `PACKAGE-RECORD /tmp/scholarchain-records/package-record.json tag=e7930203fe54 tree=dirty`
- `RESULT: PASS package record written (nothing was pushed)`
- package-record.json contents:
  - commit e7930203fe5434351676f73bcd79053f89de7854, tag e7930203fe54, tree dirty, created 2026-11-23T17:32:44Z
  - hadoop jar: modules/hadoop/target/scala-3.3.9/scholarchain-hadoop-0.1.0-SNAPSHOT.jar, sha256 dc5a22c4ef7ff06850252032abc7cb24b75ab09fe42fa092fd363abeb00119df, 11818780 bytes
  - entity-resolution jar: modules/entity-resolution/target/scala-3.3.9/scholarchain-entity-resolution-0.1.0-SNAPSHOT.jar, sha256 8d2d89d90f6fae5a9e59e07c72ca24f30e2432c5b776f413488859d4aa8696ff, 81861784 bytes
  - spark jar: modules/spark/target/scala-2.12/scholarchain-spark-0.1.0-SNAPSHOT.jar, sha256 2f16da01912037efb934329ad214e58f1eb21789bb559f2ebbeb556a1fa2ed2d, 3252717 bytes
  - image scholarchain/services:e7930203fe54, local image ID sha256:c8f0d2c2140a8cb72d2a28a5e1a1a266c719cf3e0f10caa910cb28b90b55dfc9
- Smoke checks:
  - SMOKE-CHECK 1 healthz PASS status=200
  - SMOKE-CHECK 2 readyz PASS status=200
  - SMOKE-CHECK 3 query PASS status=200 answerStatus=VERIFIED requestId=1055d838-7199-4e96-a288-84d232e72edd traceId=2727c00b9ef741c18fc8ae8dda9e40fb
  - SMOKE-CHECK 4 evidence PASS status=200
  - SMOKE-CHECK 5 idempotency PASS status=200 Idempotent-Replayed=true
  - SMOKE-CHECK 6 invalid-json PASS status=400 code=INVALID_JSON traceId=49904fffba324620a35fb07e01f1ba7e
  - `SMOKE-RECORD /tmp/scholarchain-records/smoke-record.json result=PASS`
  - `RESULT: PASS all smoke checks passed`
- Load run:
  - `LOAD-CLIENT finished: 10 request(s) recorded, concurrency 2, mode local`
  - per-request status counts: 200 x10, all answer_status VERIFIED with 9 claims each
  - summary: {"requests":10,"statusCounts":{"200":10},"errors":0,"errorRate":0,"throughputRps":21.3474, latency seconds p50 0.0408, p95 0.0694, p99 0.0694, min 0.0307, max 0.0694}
- No model or AWS call:
  - The service log (30 lines) has 0 WARN/ERROR lines.
  - It has 0 matches for anthropic.com, voyageai, api.voyage or amazonaws.
  - It reports `listening on 127.0.0.1:18080 store=fixture groups=evidence,graph,query auth=local`, then `ready`.
  - Fixture mode uses the recorded model and in-memory fakes. No API key was set or read.
  - I made no AWS call, and curl went only to 127.0.0.1.
- Cleanup: the service was killed (PID 3012489). `ps` and `pgrep` for java, sbt and ServiceMain returned nothing afterwards.
ASSUMPTIONS:
- The check.sh run counts as the `sbt check` that updated the test marker.
- I ran the service from the sbt-exported runtime classpath rather than the image. The services jar is thin, and a container's loopback bind would not be reachable through a port mapping. The jar and image from step 2 were built but not run.
RISKS:
- The tree is dirty, so both the check record and the package record carry tree=dirty. deploy.sh refuses a dirty package record, so the human must re-run package.sh after committing.
- The records are in /tmp/scholarchain-records/ (default dir) and are overwritten by later runs.
MANUAL ACTION REQUIRED: none from this work order. After the human commits, re-run `bash scripts/package.sh` (clean tree) before any deploy.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none (the two guard blocks above were my own command-form mistakes and were not worked around)
NEXT GATE: code-reviewer verdict and human phase ratification.

OUTPUTS (all under /tmp/claude-1001/p13-w4/ unless noted):
- w4-check.log
- package.log
- cp-export.log and cp.txt (classpath export)
- service.log
- smoke-local.log
- load-local.log
- load/run1/ (requests-w*.tsv and run-meta.json)
- /tmp/scholarchain-records/check-record.json
- /tmp/scholarchain-records/package-record.json
- /tmp/scholarchain-records/smoke-record.json

Counts: no test suites were written or run by me beyond the gate itself. Gate 5 totals are as listed under TEST RESULTS.
Coverage by requirement: U1/U10 check gates 1 to 5 (PASS), U3 package (PASS, labelled dirty), U6 local smoke (6 of 6 PASS), and the bounded local load (10 of 10 returned 200).
Exposed defects: none.
Residual risk: sbt per-project totals were not mapped to project names. The image was built but not run, so only the classpath-run service was smoke-tested.
