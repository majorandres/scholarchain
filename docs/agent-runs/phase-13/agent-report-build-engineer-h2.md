STATUS: COMPLETE
OWNER: build-engineer
WORK ORDER: Phase 13, decision H2. Make `entityResolution` produce a self-contained assembly jar and add it to `packageJobs`.
FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/build.sbt
  - `entityResolution` now uses the existing `assemblySettings`, the same merge strategies as hadoop and services.
  - `Compile / mainClass` and `assembly / mainClass` are both set to `org.scholarchain.entityresolution.cli.Main`.
  - `packageJobs` is now `hadoop/assembly; entityResolution/assembly; sparkAnalytics/assembly`.
  - The `packageJobs` alias was reformatted by `sbt scalafmtSbt`. My first `sbt check` had failed at `scalafmtSbtCheck` because that line was too long, so I ran `scalafmtSbt` and then re-ran `check`.
COMMANDS RUN:
- `sbt packageJobs`: rc=0.
- `java -cp <er jar> org.scholarchain.entityresolution.cli.Main`, plus the same with `--help`.
- First `sbt check`: failed at `scalafmtSbtCheck` (1 file to format). `sbt scalafmtSbt` fixed it.
- Second `sbt check`: rc=0.
- `git diff build.sbt`.
- All sbt runs used `XDG_RUNTIME_DIR=/tmp/claude-1001/x`. Logs are in /tmp/claude-1001/: `p13build-pkg.log`, `p13build-fmt.log` and `p13build-check.log` (the last is from the final run).
TEST RESULTS: The final `sbt check` passed, rc=0. It ended with "Passed: Total 201, Failed 0, Errors 0" for the contractTests stage and "Test marker updated after 9 passing test tasks". Total time was 15:44. I read the last lines of the log myself. The logged Spark JacksonParser ERROR lines and the COUNTERS lines are test output from the run, which still passed.
VALIDATION RESULTS:
- `sbt packageJobs` built all three jars. I did not check the Hadoop and Spark jars beyond the build output.
- The ER jar runs with plain Java 17. With no arguments it prints "refused: a subcommand is needed: resolve, queue, adjudicate, evaluate" and exits with rc=2. With `--help` it prints "refused: unknown subcommand: --help". That shows the main class and the Scala runtime are inside the jar. The ER module has no `--help` handler, which I did not change under decision A8.
- The runs were bounded with `timeout 60`. No AWS was touched. Nothing was written outside `target/` and `/tmp/claude-1001/`.
ASSUMPTIONS: The main class is `org.scholarchain.entityresolution.cli.Main`. I confirmed it in `modules/entity-resolution/src/main/scala/org/scholarchain/entityresolution/cli/Main.scala` and in the module README. The jar name uses the shared `assemblySettings` pattern `${name}-${version}.jar`.
RISKS:
- The ER jar is about 78 MiB (81,861,784 bytes) because it bundles the AWS SDK via `storage` and the Anthropic SDK.
- The merge strategy log reported 171 discards, 20 First, 96 Concat and 3 Rename. This is the same policy as the other assemblies.
- Only the no-argument path was exercised. The `resolve` subcommand running on real chain data inside the jar is not verified.
- Scala 3.3.9 runtime is included (`withIncludeScala` is left at its default `true` for this project). Hadoop is not on this project's classpath.
- sbt reports "welcome to sbt 1.13.1", which looks odd. I did not investigate.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Code review of the `build.sbt` diff, then infra-engineer wires `package.sh` and `run-bounded-pipeline.sh`.

OUTPUTS (jars, all under `target/`, none committed):
- ER jar (81,861,784 bytes): /home/majorandres/scholarchain/modules/entity-resolution/target/scala-3.3.9/scholarchain-entity-resolution-0.1.0-SNAPSHOT.jar. Jar hash: 6784537c26d4ca81d941c6b39da3ce33063ccca6.
- Hadoop jar (11,818,780 bytes): /home/majorandres/scholarchain/modules/hadoop/target/scala-3.3.9/scholarchain-hadoop-0.1.0-SNAPSHOT.jar
- Spark jar (3,252,717 bytes): /home/majorandres/scholarchain/modules/spark/target/scala-2.12/scholarchain-spark-0.1.0-SNAPSHOT.jar
- Logs: /tmp/claude-1001/p13build-pkg.log, /tmp/claude-1001/p13build-fmt.log, /tmp/claude-1001/p13build-check.log

For infra-engineer, the invocation shape on an EMR node (Java 17) is:
`java -Xmx<N>g -cp scholarchain-entity-resolution-0.1.0-SNAPSHOT.jar org.scholarchain.entityresolution.cli.Main resolve --chain-root <dir> [--out <dir>] [--run-id sc-run:v1:<64 hex>] [--adjudications <file>]`
Other subcommands are `queue`, `adjudicate` and `evaluate`. The jar has a manifest Main-Class, so `java -jar` should also work, but I did not test it. Use `-cp` with the class name as ordered. The README says tier-main needs a large heap (`-J-Xmx8g` under sbt).

Version ledger: unchanged. I made no edit to `project/Dependencies.scala`, and the only dependency lines in `build.sbt` are the existing ones for `entityResolution` (`slf4jApi`, `anthropicJava`). I did not re-read the pinned versions.

Module graph: unchanged and matching CLAUDE.md. `entityResolution` still depends on `core`, `entityResolutionKeys` and `storage`.

Environment inputs: no new inputs. The build header's list of documented inputs is unchanged.

Packaging: `packageJobs` now builds three assemblies (hadoop, entityResolution, sparkAnalytics). Only the Spark jar leaves out the Scala library. The ER jar includes the Scala 3 library, as the work order requires.
