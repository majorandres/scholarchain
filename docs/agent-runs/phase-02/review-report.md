STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 02 code review of build-engineer's diff (build.sbt, .scalafmt.conf, .gitignore, project/build.properties, project/plugins.sbt, project/Dependencies.scala, project/docker/Dockerfile) against /home/majorandres/scholarchain/docs/agent-runs/phase-02/prompt.md (decisions A to P), CLAUDE.md and docs/agents.md.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: These are reported, not observed. build-engineer reports that `sbt Test/compile` succeeded, that `sbt check` succeeded three times (all suites at 0 tests, so the pass is vacuous), that `sbt packageJobs` succeeded, that `sbt dockerLocal` failed because Docker was unreachable, and that a scratch copy of markTestRun left a scratch marker unchanged after a failing test. I verified none of these.
VALIDATION RESULTS: I read all seven changed files in full, plus the build-engineer role file, the verify-tests-ran.sh header, the work order and the agent report. The module graph matches the CLAUDE.md table. One major defect is verified: the `check` alias will fail by design once Spark main sources exist, and the report says the opposite.
ASSUMPTIONS: My statements about how sbt behaves are standard sbt 1.x semantics, reasoned from the files and not observed: `.value` dependencies run before a task body; `Test/test` runs `Compile/compile` through products; `+` switches only the projects that list a version; inter-project resolution uses the dependency's own descriptor; `;`-chained alias commands stop at the first failure. Where a claim depends on what the compiler does rather than on build structure, I say so.
RISKS: Every test count is 0, so no marker-gating path has been exercised in the real tree.
MANUAL ACTION REQUIRED: The human decides findings 3 and 5. The Docker base digest is still unverified.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: build-engineer fixes finding 1 and should fix 2, 4 and 6. Then a re-review.

VERDICT: REQUEST_CHANGES

## What checks out (verified against the files)

- **Module graph (build.sbt:35-156).** All edges match the CLAUDE.md table:
  - core has no dependencies.
  - entityResolutionKeys depends on core.
  - hadoop depends on core and entityResolutionKeys.
  - storage depends on core.
  - entityResolution depends on core, entityResolutionKeys and storage.
  - sparkAnalytics depends on core.
  - rag depends on core and storage.
  - services depends on core, rag and storage.
  - integrationTests depends on everything except sparkAnalytics, and nothing depends on it.
  - entityResolutionKeys has exactly three incoming edges: hadoop, entityResolution and integrationTests.
  - The graph is acyclic: topological order is core, then keys/storage/spark, then hadoop/ER/rag, then services, then integrationTests.
  - Root only aggregates (`.aggregate`), so it adds no classpath edge.
- **Versions.**
  - Scala 3 is pinned to 3.3.9, a 3.3.x LTS release.
  - sparkAnalytics is on 2.12.18.
  - core is cross-built for both.
  - `spark-sql_2.12` is Provided; Hadoop is 3.4.2, using the shaded client api and runtime artifacts, Provided.
  - There is no `for3Use2_13`.
  - Java targets: javac `--release 17`, Scala 3 `-release 17`.
- **Ledger.**
  - All library versions are plain strings in `Versions` (Dependencies.scala:13-30).
  - There are no ranges, `latest` or `+` versions (grep of all build files).
  - A dependency-updater edit to the string values alone would work, because every entry and both Scala versions read from `Versions`.
- **Scopes (decision F).**
  - MUnit is Test scope; Hadoop and Spark are Provided.
  - slf4j-api is compile scope in storage, entityResolution, rag and services, and Provided in hadoop and spark.
  - Logback is Runtime scope in services and integrationTests.
  - There are no AWS, LLM or store-client dependencies (decision K).
- **Inside a `check` run, a failed test always leaves the marker unchanged.**
  - `markTestRun` (build.sbt:238-244) depends on `(Test / test).all(...)`, so a failing test fails the task before the write.
  - A failure in `+test` or `contractTests` aborts the alias before `markTestRun` starts.
  - The task writes only `ThisBuild/baseDirectory/.claude/.last-test-run`.
- **Packaging.**
  - sbt-assembly takes the Runtime classpath, so Provided dependencies are left out.
  - The merge strategy is sane: services files concatenated, signatures discarded, `META-INF/versions` first, `module-info.class` discarded.
  - There is no push.
  - The Dockerfile pins its base by digest and uses Corretto 17, numeric non-root `USER 10001:10001`, and `-XX:MaxRAMPercentage=75.0`.
- **Formatting.**
  - The default dialect is scala3, with scala212 overrides for `modules/core`, `modules/spark` and `project/**/*.scala`.
  - Scala 3 rewrites are off globally.
- **Environment and security.**
  - The build code reads no environment variables (no `sys.env`, `getenv` or `sys.props`).
  - There are no secrets, endpoints, Regions, account IDs, buckets or deployment steps.
- **Ownership.**
  - All seven files are inside build-engineer's fence (`project/**` covers `project/docker/Dockerfile`).
  - There is no application logic, and no module source exists.
  - The guard-refused skeleton directories were correctly routed as BLOCKED-ON.

## Ruling on report risk 1 (`crossVersion := CrossVersion.disabled` plus the sparkAnalytics guard)

- **Is it correct?** Only partly.
  - Under `+` it works: in the 2.12.18 iteration both core and sparkAnalytics switch together, and sparkAnalytics is excluded from the 3.3.9 iteration.
  - Under `++2.12.18 sparkAnalytics/assembly` it also works.
  - The cost is that `CrossVersion.disabled` turns off sbt's resolution-time binary-version check in both directions.
- **Do plain `sbt Test/compile` and `sbt test` behave safely?**
  - Today, yes, but only because modules/spark has no sources.
  - From Phase 6, they fail by design.
  - `sbt check` also fails from Phase 6, because its last step runs in the default session (finding 1). The report says the opposite.
- **Can sparkAnalytics silently compile against Scala 3 core classes?**
  - Main sources: no. The inner compile at build.sbt:116 runs before the guard, but the guard then fails the task. Errors may be cryptic compiler errors rather than the guard's message.
  - Test-only sources: yes. The guard checks only `Compile / sources` (build.sbt:111), so a spark test tree without main sources compiles unguarded against Scala 3 core.
  - The reverse direction is also unguarded. After `++2.12.18` in a persistent sbt shell, server or BSP session, the Scala 3 modules resolve and compile against core's 2.12 classes and its `_2.12` dependencies. A `markTestRun` in that session could then write the marker.
- **Acceptable for this phase?**
  - As an interim mechanism, it is acceptable only after finding 1 is fixed. That fix is a blocker.
  - Finding 2 is should-fix.
  - The permanent breakage of the plain commands needs a recorded decision (finding 3). sbt-projectmatrix or a tenth project is constitutional. A non-constitutional option to evaluate is compiling core's sources inside sparkAnalytics.

FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MAJOR (blocker) | build.sbt:255, 234, 239, 108-117 | spark-engineer adds any file under modules/spark/src/main/scala (Phase 6), then runs `sbt check`. `+Test/compile`, `+test` and `contractTests` pass. `+` then restores the default session (core 3.3.9, sparkAnalytics 2.12.18), and `markTestRun` evaluates `sparkAnalytics/Test/test`. That reaches the overridden `Compile/compile`, where `sparkBinary "2.12" != coreBinary "3"` and `sys.error` fires. | `sbt check`, the definition of done for every later phase, can never pass once Spark main sources exist, whether or not the code is correct. The marker can never be updated, and the verify-tests-ran hook blocks every writing agent. The report's risk 1 says "`check` and `packageJobs` already do this [run under ++ or +]". That is false for check's final step, and the report also says markTestRun "runs the tests a second time, for the default Scala version". The human was asked to rule on risk 1 based on that inaccurate claim. | build-engineer | `allTestsFilter` covers all nine projects including sparkAnalytics (234). `markTestRun` is unprefixed in the alias (255). The guard keys on the default-session binaries (109-111). The report's own risk 1 confirms that default-session `test` fails once sources exist. |
| 2 | MINOR (should-fix) | build.sbt:111, 44 | (a) modules/spark/src/test/scala/X.scala exists with no main source, then `sbt test`. (b) `++2.12.18` in an interactive or BSP session, then `test` or `markTestRun`. (c) Default session: `sparkAnalytics` resolves core's own descriptor, which brings `scala3-library_3` and `upickle_3` onto a 2.12 classpath. This last point is by sbt semantics, not observed; `sbt "show sparkAnalytics/Compile/dependencyClasspath"` would confirm it. | Wrong-binary compiles that nothing guards, in two directions, which contradicts CLAUDE.md "Never mix ... artifacts in one project". In (b), the marker could be written for Scala 3 modules tested against 2.12 core. | build-engineer | The guard checks only `Compile / sources` and only the spark-versus-core direction. Scala 3 projects have no reverse guard. |
| 3 | MINOR (should-fix, decision needed) | build.sbt:44, 108-117 | `sbt Test/compile` or `sbt test` in Phase 6 or later | Both are listed in the CLAUDE.md Commands table ("sbt Test/compile ... Compile main and test sources") and in the phase human-gate checklist ("sbt Test/compile succeeds"). Both become permanently red, as do IDE and BSP imports. The report discloses this. | build-engineer (proposal); factory-engineer if the fix needs another project or changed command text | Follows from the guard design, and agreed by report risk 1. |
| 4 | MINOR (should-fix) | build.sbt:238-244 | `sbt markTestRun` run on its own | Writes the marker after running only default-session tests: no core tests under 2.12, no format check. An agent can satisfy the stop hook without `check`. CLAUDE.md says the marker is updated "only after tests pass", but here 2.12 core can be broken while the marker is fresh. Zero-suite and all-`Aws`-tagged runs also pass vacuously, and so does `sbt "set ... Test/test := {}" markTestRun`. | build-engineer | The task body has no cross-version or format dependency. |
| 5 | MINOR (should-fix, governance) | project/plugins.sbt:5-6; project/build.properties:1; .scalafmt.conf:1; project/docker/Dockerfile:6 | A CVE in sbt-assembly, or a bump to sbt, scalafmt or the base image | Under R2, build-engineer may not do version-only maintenance, and dependency-updater's fence is only `project/Dependencies.scala`, so these four values have no maintenance route. Also, the scalafmt `version = 3.11.5` exception is not one decision C allows ("The only other allowed version strings are sbt.version ... and the container base-image digest"). It is technically required by scalafmt and is disclosed, but it needs human acceptance. The report flags only the plugin versions (risk 8). | factory-engineer (route definition), human (accept exceptions) | The fences in docs/agents.md R2 and the build-engineer role file, law 2. |
| 6 | MINOR (should-fix) | .gitignore:11, 42-45, 32-33 | Example 1: a Spark output fixture `tests/contracts/fixtures/edges.parquet`, which CLAUDE.md requires ("versioned output files and local fixtures"). Example 2: a `datasets/samples/dblp-sample.xml.gz`. Example 3: an evidence file `docs/agent-runs/phase-NN/sbt-check.log`. Example 4: a direnv `.envrc`. | The repo-wide `*.parquet`, `*.gz`, `*.zst`, `*.jar` and `*.log` patterns silently drop fixtures and evidence from a clean clone, so tests that skip missing fixtures pass vacuously. `.env` and `.env.*` do not cover decision M's `.env*`, so `.envrc` and `.envfoo` are not ignored. | build-engineer | Pattern semantics checked against the paths above. |
| 7 | MINOR (note) | project/docker/Dockerfile:6-7 | `docker build --build-arg BASE_IMAGE=amazoncorretto:17 ...` | Any build-arg overrides the digest pin. It is unverified whether the digest is an index or a platform manifest; the image was never pulled or built, and the services main class is absent. | build-engineer | The `ARG` default is used directly in `FROM`. |
| 8 | MINOR (note) | project/Dependencies.scala:50 | A Scala 3 module adds `sparkSql` from the shared object | It silently gets 2.12 Spark artifacts. `%%` would fail to resolve (`spark-sql_3`) and so act as a natural guard. | build-engineer | `%` with a hard-coded `_2.12` suffix. |
| 9 | MINOR (note) | build.sbt:35-46 | `sbt +publishLocal` | With crossVersion disabled and no `publish / skip` on core, both binaries publish to `org.scholarchain:scholarchain-core:0.1.0-SNAPSHOT`. The report's "Nothing is published, so there is no artifact-name collision" is not enforced. | build-engineer | Only root and integrationTests set `publish / skip`. |
| 10 | MINOR (note) | build.sbt:220; report "Environment inputs" | `DOCKER_HOST=tcp://remote sbt dockerLocal` | The docker subprocess inherits `DOCKER_HOST`, `DOCKER_CONTEXT` and `DOCKER_CONFIG`, and sbt reads `SBT_OPTS`, `JAVA_OPTS` and `JAVA_HOME`. Build behavior therefore depends on environment variables that are not documented, despite "reads no environment variables". | build-engineer | `Process(cmd).!` inherits the environment. |
| 11 | MINOR (note) | build.sbt:16 | Scala 2.12 code | Uses `-target:jvm-1.8` with no `-release`, while javac and Scala 3 target 17. This runs on Java 17, but it is inconsistent with decision B's "Java 17" and does not check JDK API levels. | build-engineer | Compared with lines 9 and 15. |
| 12 | MINOR (note, unverified runtime risk) | build.sbt:184-201 | Running the jobs on EMR | The spark assembly bundles scala-library 2.12.18; it is usually excluded, since EMR supplies it. The hadoop jar bundles scala3-library and scala-library 2.13.18, and EMR's MapReduce classpath ordering is unverified. Neither is in the report's risk list. | build-engineer (Phase 4/6 follow-up) | The default `includeScala`. Reported classpath listing. |
| 13 | MINOR (note) | .scalafmt.conf:2, 11-21 | Formatting build.sbt or project/*.sbt | These are compiled by Scala 2.12 (sbt 1.x) but formatted with the scala3 dialect. This is safe only because rewrites are off. | build-engineer | No `*.sbt` override. |
| 14 | MINOR (note) | build.sbt:149-155 | test-engineer puts fixtures under tests/contracts/ | Only the source directories are added. Resources stay at `tests/src/test/resources`, so fixtures placed beside the tests are not on the classpath. | build-engineer | No `Test / unmanagedResourceDirectories`. |
| 15 | MINOR (note, process, not in diff) | agent-report.md:23-24, 173 | n/a | The agent ran `java -version`, wrote scratch sbt builds, ran them to call the Docker Hub registry API, and tried a shell `ls` on the marker. The role file's Bash allowance is "sbt ... git ... docker for local image builds only. No other shell use." Decision I was proven only on a scratch copy, not on the real tree. | orchestrator to note; factory-engineer if the allowance should change | Report text against `.claude/agents/build-engineer.md:33-35`. |

FINDINGS BY OWNER
build-engineer: 1, 2, 3 (proposal), 4, 6, 7, 8, 9, 10, 11, 12, 13, 14
factory-engineer: 3 (if constitutional), 5, 15
human: 5 (accept the ledger exceptions), 3 (decision)

Verdict reasons: one verified MAJOR finding remains (finding 1). The definition-of-done command `sbt check` is built to fail as soon as Phase 6 adds Spark sources, and the report states that check already avoids this. Everything else is MINOR: should-fix items or notes. A narrow fix to finding 1, ideally together with finding 2, would make this diff approvable.
