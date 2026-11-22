STATUS: COMPLETE
OWNER: build-engineer
WORK ORDER: Phase 9 wave 0 (Q9, D16): add anthropic-java and the Bedrock backend artifact to rag; verify AWS SDK compatibility and services packaging.
FILES CREATED: none (logs only, see below)
FILES MODIFIED:
- /home/majorandres/scholarchain/project/Dependencies.scala (new ledger entry `anthropicJavaBedrock`; no existing version value changed)
- /home/majorandres/scholarchain/build.sbt (rag libraryDependencies; assemblySettings merge strategies; scalafmtSbt reformatted two adjacent lines in the merge block)
COMMANDS RUN (sbt always as `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt ...`): `show rag/Compile/dependencyClasspath` and `rag/evicted` before the edit; the same plus `services/evicted`, `rag/dependencyTree`, `show services/Runtime/dependencyClasspath` after; `services/assembly` (failed once, then passed after the merge fix); `scalafmtSbt`; `sbt check` (the gate). curl of Maven Central maven-metadata.xml and the 3.8.0 POM; `jar tf` on the two resolved jars. No docker, no packageJobs, no API call.
TEST RESULTS (final `sbt check`, log below): scalafmtCheckAll and scalafmtSbtCheck passed. The `test` step finished at 4:00:43 with per-project totals 235, 270 (1 ignored), 212, 57, 112, 374, 201 and 191, all with 0 failed and 0 errors (8 test-bearing projects). contractTests: 50 passed, 1 ignored, 0 failed. markTestRun re-ran the same suites, same totals, 0 failures. Final line "[info] Test marker updated after 9 passing test tasks", then "[success] Total time: 798 s (0:13:18.0), completed Nov 21, 2026, 4:14:02 PM". I did not touch the marker directly.
VALIDATION RESULTS: see the Bedrock jar, transitive, eviction and packaging sections below.
ASSUMPTIONS: anthropic-java-bedrock is released in lockstep with anthropic-java, so it reuses Versions.anthropicJava. I assumed adding the license/NOTICE and kotlin_module merge rules to the shared assemblySettings is acceptable (see Risks).
RISKS:
- The merge-strategy change is in the shared `assemblySettings`, so it also applies to hadoop/assembly and sparkAnalytics/assembly. It only makes merging more lenient (first-wins on META-INF LICENSE/NOTICE text and *.kotlin_module files), so it cannot introduce a conflict. I did not re-run those two assemblies, to avoid unaffected long work.
- The new jars add kotlin-stdlib, okio and okhttp (via anthropic-java-client-okhttp) to rag and services. This is the same SDK entityResolution already uses.
- The sbt banner says "sbt 1.13.1" (as printed). I did not change it.
- A 13-minute gate: the wave-0 gate ran the tests twice (test, then markTestRun).
MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none for the work. One path note: the guard refused my writing logs under /home/majorandres/scholarchain/modules/rag/target (W1, outside build-engineer's fence). The work order allowed project/target, so all logs are there.
BLOCKED-ON EVIDENCE: n/a
NEXT GATE: wave 1 (spark and rag work per the orchestrator's schedule). rag-engineer may now import com.anthropic.* and com.anthropic.bedrock.backends.* in modules/rag.

Logs (all under /home/majorandres/scholarchain/project/target/):
- p9-w0-build-evidence.log (before and after concatenated: before-cp, before eviction, after classpath + evicted + dependencyTree + services runtime classpath, assembly log)
- p9-w0-before-cp.log, p9-w0-before.log, p9-w0-after.log, p9-w0-assembly.log, p9-w0-fmt.log
- p9-w0-gate-check.log (the sbt check gate)

Coordinates and versions added
- `com.anthropic:anthropic-java-bedrock:3.8.0` (Maven Central; metadata lists 3.8.0, latest is 3.12.0). It is released with the anthropic-java 3.x line, so no new version value was added: it uses the existing `Versions.anthropicJava` = "3.8.0".
- `com.anthropic:anthropic-java:3.8.0` added to rag (it was already in the ledger and used by entityResolution).

Ledger entries (names and values)
- `Versions.anthropicJava` = "3.8.0" (unchanged value, comment unchanged)
- `Dependencies.anthropicJava` = "com.anthropic" % "anthropic-java" % Versions.anthropicJava (unchanged)
- `Dependencies.anthropicJavaBedrock` = "com.anthropic" % "anthropic-java-bedrock" % Versions.anthropicJava, with excludes of software.amazon.awssdk netty-nio-client, apache-client and apache5-client (same exclusions as storage). New entry, structure only.
- build.sbt: `rag` now has `libraryDependencies ++= Seq(slf4jApi, anthropicJava, anthropicJavaBedrock)`. hadoop, sparkAnalytics and entityResolution are unchanged.

Classes in the Bedrock jar (verified with `jar tf` on the resolved jar)
- com.anthropic.bedrock.backends.BedrockMantleBackend (+ Builder, Companion, internal classes)
- com.anthropic.bedrock.backends.BedrockBackend (+ Builder, Companion, internal classes)
- The Bedrock jar's POM also pulls anthropic-java-aws 3.8.0, containing com.anthropic.aws.backends.AwsBackend and com.anthropic.aws.auth.AwsAuthUtil.

Transitive pull-in (rag/services runtime classpath, after)
- Anthropic: anthropic-java, anthropic-java-core, anthropic-java-client-okhttp, anthropic-java-aws, anthropic-java-bedrock, all 3.8.0.
- AWS SDK: its POM declares BOM 2.46.8 and unversioned `auth` plus runtime `http-client-spi` and `eventstream` (1.0.1). All AWS SDK modules on the rag classpath resolve to 2.59.0 (68 jar entries across the printed classpaths, all at 2.59.0, none at any other 2.x version). No netty or Apache HTTP client jar appears (grep for netty, apache, httpclient found none); url-connection-client 2.59.0 is still the one in the AWS set via storage.
- Also: Kotlin stdlib 1.9.0 and okio/okhttp, jackson, plus victools jsonschema-generator 4.38.0 (via anthropic-java-core) which brings slf4j-api 2.0.16.

Eviction result
- rag/evicted and services/evicted: no AWS SDK eviction. The only warning is slf4j-api: 2.0.20 selected over {2.0.16, 1.7.36}. Same kind of notice as before the change (before: over {1.7.36} only, from the AWS SDK; the new 2.0.16 comes from victools). 2.0.20 is the version storage and rag pin, so it is the safe direction.
- Scala note: scala3-library_3 3.3.9 over 3.3.7/3.3.1 as before.
- Effect shown: rag's Compile/dependencyClasspath before had no anthropic jars; after it holds anthropic-java, -core, -client-okhttp, -aws and -bedrock 3.8.0 (compare p9-w0-before-cp.log with p9-w0-after.log).

Packaging
- First `services/assembly` after the dependency change FAILED with two merge conflicts: META-INF/FastDoubleParser-LICENSE (jackson-core 2.19.4 vs awssdk third-party-jackson-core 2.59.0) and META-INF/okio.kotlin_module (okio-jvm 3.6.0 vs okio 3.6.0).
- Fix in assemblySettings: `META-INF/**.kotlin_module` and META-INF entries whose name contains LICENSE or NOTICE use MergeStrategy.first.
- After the fix `services/assembly` built /home/majorandres/scholarchain/modules/services/target/scala-3.3.9/scholarchain-services-0.1.0-SNAPSHOT.jar with no conflict. dockerLocal and its docker build were not run; packageJobs not run.

Module graph: unchanged and identical to CLAUDE.md (core; entityResolutionKeys->core; hadoop->core,entityResolutionKeys; storage->core; entityResolution->core,entityResolutionKeys,storage; sparkAnalytics via source inclusion of core; rag->core,storage; services->core,rag,storage; integrationTests->all but sparkAnalytics). No edge changed.

Environment inputs (names only): unchanged, as listed in the build.sbt header (JAVA_HOME, JAVA_OPTS, JAVA_TOOL_OPTIONS, SBT_OPTS, COURSIER_*, DOCKER_HOST, DOCKER_CONTEXT, DOCKER_CONFIG, DOCKER_TLS_VERIFY, DOCKER_CERT_PATH), plus XDG_RUNTIME_DIR for sbt on this machine.

Version ledger (current pinned values): scala3 3.3.9, scala212 2.12.18, upickle 4.4.3, munit 1.3.6, typesafeConfig 1.4.10, anthropicJava 3.8.0 (also used by anthropicJavaBedrock), awsSdk 2.59.0, hadoop 3.4.2, spark 3.5.8, slf4j 2.0.20, logback 1.5.38.

Scala 3, Hadoop, Spark compatibility: the new jars are Java/Kotlin and only reach Scala 3 projects (rag, services, integrationTests). hadoop and sparkAnalytics do not depend on rag, so they stay free of them.
