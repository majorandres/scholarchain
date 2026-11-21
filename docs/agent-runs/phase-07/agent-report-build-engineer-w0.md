STATUS: FAILED (the build change is done and verified. The final `sbt check` is red for reasons outside my fence, so I did not observe check pass.)
OWNER: build-engineer
WORK ORDER: phase-07 wave 0, L3 (AWS SDK v2 in `storage` only) and the L13 build part (`AwsIntegration` tag exclusion and an alias)

FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/build.sbt
- /home/majorandres/scholarchain/project/Dependencies.scala

COMMANDS RUN (all observed):
- `sbt storage/update`, `storage/dependencyTree`
- `export <project>/<scope>externalDependencyClasspath` for storage, hadoop, sparkAnalytics, entityResolution, rag, services and integrationTests
- `sbt scalafmtSbt`
- `sbt -batch check`, three times
- `sbt -batch storageAwsIt`
- Version probes: `storage/update` with an extra `s3` dependency at 2.99.0, 2.70.0, 2.60.0 (all Not found) and at 2.59.0 to 2.59.5, 2.58.0 and below (resolved).
- No AWS call. The only network use was sbt dependency resolution.

TEST RESULTS:
`sbt check` did NOT pass. The last full run was at 4:01 PM and was red at the test step. Everything before the tests passed: scalafmtCheckAll, scalafmtSbtCheck, Test/compile.
- Passed: core 212 of 212, storage (no tests yet), entityResolution 191 of 191, rag, services, and spark 57 of 57 (the sparkAnalytics test run, which also runs core's tests under Scala 2.12). I read the counts for core, entityResolution and spark off the sbt summary lines in the check log. Passed totals of 304 and 191 also appear in that log. I did not map them to projects, so I report no per-project count for those. Spark's RunSpec (17) and Wave2Spec (23) show 0 failed.
- `hadoop / Test / test`: 200 of 201 passed. The one failure is `UnitSpec` "P4-26 8b: look-behind must be greater than the markup limit, as in core's validate". It checks against core's validation, which domain-engineer has changed.
- `integrationTests / Test / test`: 70 of 191 passed. 121 failed with `No configuration setting found for key 'storage.buckets.raw'`, loaded from `modules/core/target/.../scholarchain.conf`. This is the L4 config change in `modules/core` (domain-engineer, in progress). The tests under `tests/**` and hadoop's `UnitSpec` need updating, or the L4 work needs finishing.
- The test marker was NOT updated, because `check` failed.
- Race seen: the first `check` run failed at `sparkAnalytics/Test/compile` (`Wave2Spec.scala:841`, `SummarySplit` now takes 5 arguments). A later run compiled, so the spark side was fixed in parallel.
- None of the remaining failures involve the build or the SDK. They are in config and test files owned by domain-engineer, hadoop-engineer and test-engineer. Rerun `sbt check` once domain-engineer's L4 work and the dependent tests settle.

VALIDATION RESULTS:
- SDK modules `s3`, `dynamodb`, `s3vectors` and `neptunedata` resolve at 2.59.0, together with `url-connection-client` 2.59.0.
- `storage/dependencyTree`, whole tree searched: no `netty` and no Apache HTTP jars (no `apache-client`, `apache5-client`, `httpclient` or `httpcore`).
- The only jackson in the tree is `software.amazon.awssdk:third-party-jackson-core`, the SDK's own shaded copy.
- Classpath evidence per project (`externalDependencyClasspath`):

| Project | awssdk jars | Netty | Apache HTTP | Jackson |
|---|---|---|---|---|
| storage | 34 | 0 | 0 | 1 (shaded, SDK-internal) |
| hadoop (Test scope, Hadoop Provided) | 0 | 0 | 0 | 0 |
| sparkAnalytics (Test scope, Spark Provided) | 0 | 20 | 0 | 7 |
| entityResolution | 34 | 0 | 0 | 8 |
| rag | 34 | 0 | 0 | 1 |
| services | 34 | 0 | 0 | 1 |
| integrationTests | 34 | 0 | 0 | 8 |

- The 20 Netty jars in sparkAnalytics come from Spark, which is Provided and pre-existing. They are not from the SDK.
- `hadoop` and `sparkAnalytics` have 0 SDK jars because `build.sbt` gives neither a dependency on `storage`.
- No conflicts found:
  - slf4j-api is 2.0.20 in every project. The SDK's `utils` module pulls 1.7.36, which is evicted.
  - The Anthropic SDK's Jackson jars (8 in `entityResolution`) do not clash with the SDK, which shades its own.
  - There is no HTTP-stack overlap: `entityResolution` has no Netty or Apache HTTP jar.
  - Logback stays in Runtime scope in `services` and `integrationTests`.
- Nothing under `modules/entity-resolution/**` was touched (A8).
- `sbt storageAwsIt` parses and runs (`[success]`). `storage` has no tests yet, so the alias ran none, and the `AwsIntegration` filter is unverified against real tests.

ASSUMPTIONS:
- sbt cannot import a Maven BOM. "One version through the BOM" is therefore implemented as one ledger value, `Versions.awsSdk`, used by every SDK module. The SDK's own POMs pin their sibling modules (`auth`, `sdk-core`, `utils`) to that same version.
- I left the stray comment "since 2.4x" next to the `apache5-client` exclusion in `Dependencies.scala`. It is only a comment and unverified. Say if you want it removed.

RISKS:
- Version choice, `awsSdk = "2.59.0"`:
  - I probed resolution from the build's resolver. 2.60.0 and above were Not found, and 2.59.x resolved.
  - 2.59.5 also resolved. I picked 2.59.0, so a patch bump to the newest 2.59.x is dependency-updater's job.
  - 2.59.0 resolved `s3vectors` and `neptunedata`, so it contains both.
  - 2.41.0 was my first try and also resolved. I moved to the newest minor line.
- The SDK 2.59 default sync HTTP client is `apache5-client`, not `apache-client`. I excluded `netty-nio-client`, `apache-client` and `apache5-client` from each SDK module. storage code must build every SDK client with `.httpClientBuilder(UrlConnectionHttpClient.builder())`, or rely on classpath discovery of the single remaining client. Each client builder should do this explicitly.
- `--exclude-tags=Aws,AwsIntegration` uses comma-separated tags. I believe munit supports this, but it is unverified. I did not test it because no tagged tests exist yet. storage-engineer should confirm with the first `AwsIntegration` test, and I will split it into two arguments if not.
- Anyone running `sbt check` without these env vars set gets the L4 config failure above.

MANUAL ACTION REQUIRED: none from the human for the build. Human-run command for the AWS integration tests (Phase 14, after the apply). Run it in a separate terminal with `AWS_PROFILE` set:
`SCHOLARCHAIN_AWS_IT=1 AWS_PROFILE=<profile> sbt storageAwsIt`
- The alias is `set storage / Test / testOptions := Seq(Tests.Argument(new TestFramework("munit.Framework"), "--include-tags=AwsIntegration")); storage / test`.
- It replaces storage's test options for that session only. The tests must additionally gate themselves on `SCHOLARCHAIN_AWS_IT=1` and `AWS_PROFILE`.

BLOCKED-ON OWNER: none for build. For the red `check`: domain-engineer (finishing L4), test-engineer (`tests/**` failing on `storage.buckets.raw`) and hadoop-engineer (`UnitSpec` P4-26 8b).
BLOCKED-ON EVIDENCE: `integrationTests`: 121 failures of `No configuration setting found for key 'storage.buckets.raw'` (for example `CommonNamesSpec`, via `AdvSupport.hadoopConfig` at `AdvSupport.scala:95`). `hadoop`: `UnitSpec.scala:257` assertion. Both are in the log at /tmp/claude-1001/-home-majorandres-scholarchain/b7a733e3-2481-42a1-b140-7527aca83bd6/scratchpad/check2.txt.
NEXT GATE: rerun `sbt check` after domain-engineer, test-engineer and hadoop-engineer have repaired their sides. Then storage-engineer wave 1.

Version ledger (additions): `Versions.awsSdk = "2.59.0"`, used by `s3`, `dynamodb`, `s3vectors`, `neptunedata` and `url-connection-client`. Every existing entry is unchanged, including scala3 3.3.9, scala212 2.12.18, upickle 4.4.3, munit 1.3.6, typesafeConfig 1.4.10, anthropicJava 3.8.0, hadoop 3.4.2, spark 3.5.8, slf4j 2.0.20 and logback 1.5.38. Plugins are unchanged in `plugins.sbt`: sbt-scalafmt 2.6.2 and sbt-assembly 2.5.0.

Module graph: unchanged, and exactly the `CLAUDE.md` table. The only change is that `storage` gets the SDK libraries. entityResolution, rag, services and integrationTests receive them transitively through `storage`. hadoop and sparkAnalytics do not. sparkAnalytics has no `dependsOn`.

Environment inputs (names only): unchanged by this work. The documented JAVA_*, SBT_OPTS, COURSIER_* and DOCKER_* names apply, and the build reads no env vars itself. `SCHOLARCHAIN_AWS_IT` and `AWS_PROFILE` are read only by the tests, not the build.

Packaging: unchanged. `services` assembly now bundles the SDK, which excludes Netty and Apache and keeps url-connection-client. The `services` fat-jar size and the META-INF merge behaviour were not checked, because I did not run `assembly`. `sparkAnalytics` and `hadoop` jars are unaffected.

Background tasks: none still running. The three `sbt check` runs were foreground or one backgrounded `sbt check`. The first timed out under my `timeout` wrapper, and the second ran to its result.
