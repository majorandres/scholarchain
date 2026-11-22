STATUS: COMPLETE
OWNER: build-engineer
WORK ORDER: Phase 10 wave 0, P1 "Prompts ship with the image" (docs/agent-runs/phase-10/prompt.md; orchestrator-notes R-9)

FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/build.sbt
- /home/majorandres/scholarchain/project/docker/Dockerfile

OUTPUTS: I could not save a log under target/. The guard blocked `sbt ... > target/p10-w0-build-docker.log` (W1 path-fence: target/ is outside build-engineer's owned paths), and I did not work around it. The sbt output was read from the tool result. For the gate run I kept only a grep of the output, so the full log was not saved. The filtered output went to the harness file /tmp/claude-1001/-home-majorandres-scholarchain/9ff46291-f2a0-4b76-b1ba-297a95d67d96/tasks/bomvlsusg.output (not durable). Please route target/ log paths to an owner or amend the fence if logs are wanted.

What changed
1. `build.sbt`: new task `dockerStagePrompts`.
   - It deletes and recreates `target/docker/services/prompts`, then copies the repository's `prompts/` into it.
   - It computes sha256 for every file in both trees and calls `sys.error` if the two maps differ. It lists any differing or missing paths.
   - It logs each sha256.
   - `dockerBuildLocal` now depends on it. The staging step is not part of `check`.
   - This is a build check that fails the build, not a test. It runs without Docker via `sbt dockerStagePrompts`.
2. `project/docker/Dockerfile` (WORKDIR is still `/app`):
   - `COPY prompts /app/prompts`.
   - `RUN chown -R 0:0 /app/prompts`, then `chmod 0555` on directories and `0444` on files. This runs before `USER 10001:10001`, so the user can read the files but not write them.
3. `build.sbt`, services project:
   - `Compile / mainClass` and `assembly / mainClass` are set to `org.scholarchain.services.ServiceMain`.
   - `run / fork := false`.
   - `-J-Xmx9g` is not hardcoded.

Confirmation for item 3: only `run` and the assembly manifest read the main class. `sbt check` does not build the jar or run the class, so a missing `ServiceMain` does not affect it. The gate below shows this. `dockerLocal` also built the jar with `ServiceMain` still missing.

Item 4 reasoning: `sbt services/run` is unforked, so it runs in sbt's own JVM. That keeps `-J-Xmx9g` working as it did for `ask`, and the cwd is the repository root, so `PromptAssets.find` works. I did not run `services/run`, because the class does not exist yet. Note for the human: unforked `run` also needs `-J` options and sbt's own `trapExit` behaviour in mind (Ctrl-C stops the server).

Evidence
- Docker was available (server 29.9.2). `sbt dockerStagePrompts dockerLocal` succeeded: "Staged 8 prompt files, sha256 values equal the repository's", then `docker build --tag scholarchain/services:local`.
- Image steps: `[4/5] COPY prompts /app/prompts` and `[5/5] RUN chown -R 0:0 /app/prompts && find ... chmod 0555 ... chmod 0444`. The jar built without ServiceMain. Nothing was pushed. I ran containers with no environment variables.
- `ls -l /app`: `dr-xr-xr-x root root prompts` and `-rw-r--r-- root root app.jar` (82855708 bytes).
- `ls -lR /app/prompts`: every file is `-r--r--r-- root root` and both subdirectories are `dr-xr-xr-x`.
  - runtime: answer-synthesis.v1.md (4568 bytes), answer-synthesis.v2.md (7905), query-planner.v1.md (3945)
  - schemas: answer.v1.schema.json (4361), answer.v2.schema.json (5541), evidence-bundle.v1.schema.json (4632), query-plan.v1.schema.json (3761), semantic-context.v1.schema.json (2897)
- As uid 10001, `touch /app/prompts/x` gave "Permission denied", and the files are readable.
- sha256 comparison: `sha256sum` of the 8 files inside the image equals `sha256sum` of the repository's `prompts/` for all 8, same order. Values:
  - runtime/answer-synthesis.v1.md 29f27bdd84509fdb61ba20789a496135f7ccb88724e775266cafefef7efbff67
  - runtime/answer-synthesis.v2.md 90d0a21581c4107e153d82e971c3aa98b10922c62c8f457b3eb512dfbe0284d2
  - runtime/query-planner.v1.md 60324d87158e527a88aa94c3d86e2bef8efc65a7788ef20e8eaa6953075dd794
  - schemas/answer.v1.schema.json 89f0b10f4770907ea92527411ccea68342735c44b58de87ea8816d3383070b7f
  - schemas/answer.v2.schema.json ba53eecaa6363da02b498e87f1d3daab7283d9a6046386fee5a4219e574e815f
  - schemas/evidence-bundle.v1.schema.json 1c89eba69f81a5094c44bf3660f34865917ea0539ca492791b424305cb0e750d
  - schemas/query-plan.v1.schema.json 7b13dd08ae380794087bba0445dc2d9fcf4481b04315e48bf13b1e48f13472a1
  - schemas/semantic-context.v1.schema.json f660f3ecda04934bf7e264c356d240d66fdab5404bbe6edfc10e2d13fb082986

COMMANDS RUN: `ps` for sbt java processes (none running); `sbt dockerStagePrompts dockerLocal`; `docker run --rm --entrypoint ls/sh scholarchain/services:local ...` (listing, sha256sum, uid and touch test); `sbt check`. One attempted redirect to a target/ log was blocked by the guard (W1) and not retried.

TEST RESULTS: full `sbt check` was run after my last change. It ended `[success] Total time: 825 s (0:13:45.0)` and logged "Test marker updated after 9 passing test tasks". It was filtered through grep and not saved to a file. Per-test-task counts from the `test` run (the log does not label the project, so I give them in output order): 343, 212, 57, 306 (1 ignored), 422, 482, 291, 201 passed, and 50 passed (1 ignored) in the `contractTests` run. All had Failed 0 and Errors 0. The 343 is core and the 422 is rag, matching the prior wave reports. The Spark and CLI "error:" and `SparkException` lines in the log are expected negative-test output, not failures. 0 tests for each of the 9 per-project `contractTests` entries that matched none.

VALIDATION RESULTS: sha256 check passes (above). I did not run `scalafmt` separately; `check` ran `scalafmtCheckAll` and `scalafmtSbtCheck` and passed.

ASSUMPTIONS: The image holds all files under `prompts/` (8 today), not only `runtime/` and `schemas/`. The build fails if `prompts/runtime` or `prompts/schemas` is missing.

RISKS: `ServiceMain` does not exist yet, so `services/run` fails until wave 2. The docker context is 83 MB because of the fat jar. The base-image digest and all versions are unchanged. No dependency or Scala-version change.

MANUAL ACTION REQUIRED: none. The local image `scholarchain/services:local` now exists in the local Docker (not pushed).

BLOCKED-ON OWNER: none for the work. Log-saving under target/ was fence-blocked (see OUTPUTS). Route that to factory-engineer only if logs there are wanted.
BLOCKED-ON EVIDENCE: guard message "shell write to .../target/p10-w0-build-docker.log (actor: build-engineer), Class W1 path-fence".

NEXT GATE: code-reviewer review of the build.sbt and Dockerfile diff. Wave 2: service-engineer writes `org.scholarchain.services.ServiceMain`.

Version ledger: unchanged, no entries added or edited (project/Dependencies.scala untouched).
Module graph: unchanged, nine projects as in CLAUDE.md.
Environment inputs: unchanged. The build reads none. It only documents the JAVA_HOME, sbt, COURSIER_* and DOCKER_* names in the build.sbt header.
Packaging: `dockerLocal` stages `app.jar`, `Dockerfile` and `prompts/` into `target/docker/services`. Image: Corretto 17 pinned by digest, WORKDIR /app, `/app/prompts` root-owned and read-only, USER 10001:10001, memory as percentages (`MaxRAMPercentage=75`).
