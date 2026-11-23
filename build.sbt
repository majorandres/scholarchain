import Dependencies._

// ScholarChain build. The module graph below is exactly the table in CLAUDE.md.
// Versions come from project/Dependencies.scala. The build code itself reads no environment
// variables. Tools it starts inherit the caller's environment, and these are the main documented
// inputs. The list is not exhaustive: for example it omits JDK_JAVA_OPTIONS, _JAVA_OPTIONS and
// DOCKER_BUILDKIT, which the JVM and the docker CLI also read:
//   - JAVA_HOME, JAVA_OPTS, JAVA_TOOL_OPTIONS and SBT_OPTS (read by sbt and the JVM);
//   - COURSIER_CACHE, COURSIER_REPOSITORIES, COURSIER_MODE, COURSIER_CREDENTIALS and the other
//     COURSIER_* variables (read by Coursier, which sbt uses to resolve dependencies);
//   - DOCKER_HOST, DOCKER_CONTEXT, DOCKER_CONFIG, DOCKER_TLS_VERIFY and DOCKER_CERT_PATH (read
//     by the docker CLI that dockerLocal starts).
// Only names are listed here. Values are never written to the build.

ThisBuild / organization := "org.scholarchain"
ThisBuild / version := "0.1.0-SNAPSHOT"
ThisBuild / scalaVersion := Versions.scala3
ThisBuild / javacOptions ++= Seq("--release", "17")

// ---------------------------------------------------------------------------------------------
// Settings shared by all projects
// ---------------------------------------------------------------------------------------------

lazy val scala3Options = Seq("-deprecation", "-feature", "-unchecked", "-release", "17")
lazy val scala212Options = Seq("-deprecation", "-feature", "-unchecked", "-release", "17")

lazy val commonSettings = Seq(
  scalacOptions ++= (if (scalaBinaryVersion.value == "3") scala3Options else scala212Options),
  // One test framework: MUnit. Tests tagged munit.Tag("Aws") or munit.Tag("AwsIntegration") need
  // AWS and never run in check. storageAwsIt (see the aliases) runs only the latter.
  libraryDependencies += munit,
  testFrameworks += new TestFramework("munit.Framework"),
  Test / testOptions += Tests.Argument(
    new TestFramework("munit.Framework"),
    "--exclude-tags=Aws,AwsIntegration"
  )
)

// Decision H9: tests that run real MapReduce jobs on the LocalJobRunner run in a forked JVM with an
// explicit heap, instead of the sbt JVM's default 1 GiB. The fork's working directory is the
// repository root, because the tests read datasets/ and modules/ files by relative path.
// Test / baseDirectory is left alone, because integrationTests derives its test source directories
// from it.
lazy val forkedHadoopTestSettings = Seq(
  Test / fork := true,
  Test / javaOptions += "-Xmx2g",
  Test / forkOptions := (Test / forkOptions).value
    .withWorkingDirectory((ThisBuild / baseDirectory).value)
)

// Project to be compiled for exactly one Scala version.
lazy val scala3Only = Seq(crossScalaVersions := Seq(Versions.scala3))

// sparkAnalytics includes core's Scala sources only (decision P2-1). Core Java sources would be
// left out of the Scala 2.12 build, so their presence is a build error (finding N4).
def failIfCoreHasJava(root: File): Unit = {
  val javaFiles = Seq("main", "test")
    .map(s => root / "modules" / "core" / "src" / s / "java")
    .flatMap(d => if (d.isDirectory) (d ** "*.java").get else Nil)
  if (javaFiles.nonEmpty)
    sys.error(
      "modules/core has Java sources, which sparkAnalytics does not compile (decision P2-1, N4): " +
        javaFiles.map(_.getPath).mkString(", ")
    )
}

// ---------------------------------------------------------------------------------------------
// Projects (decision A: nine sbt projects)
// ---------------------------------------------------------------------------------------------

// core is a Scala 3 project. Its source uses only the subset that both compilers accept
// (CLAUDE.md "Version compatibility"), because sparkAnalytics compiles the same sources with
// Scala 2.12.18 (decision P2-1). Core has no version-specific source directories (no scala-2/ or
// scala-3/) and no Java sources: all core code compiles under both Scala 3 and 2.12, and
// sparkAnalytics compiles only core's src/{main,test}/scala. Core's library dependencies are in
// coreDependencies, which sparkAnalytics reuses.
lazy val coreDependencies = Seq(upickle, typesafeConfig)

lazy val core = (project in file("modules/core"))
  .settings(commonSettings, scala3Only)
  .settings(
    name := "scholarchain-core",
    libraryDependencies ++= coreDependencies
  )

lazy val entityResolutionKeys = (project in file("modules/entity-resolution/keys"))
  .dependsOn(core)
  .settings(commonSettings, scala3Only)
  .settings(name := "scholarchain-entity-resolution-keys")

lazy val hadoop = (project in file("modules/hadoop"))
  .dependsOn(core, entityResolutionKeys)
  .settings(commonSettings, scala3Only, assemblySettings, forkedHadoopTestSettings)
  .settings(
    name := "scholarchain-hadoop",
    libraryDependencies ++= Seq(hadoopClientApi, hadoopClientRuntime, slf4jApiProvided)
  )

lazy val storage = (project in file("modules/storage"))
  .dependsOn(core)
  .settings(commonSettings, scala3Only)
  .settings(
    name := "scholarchain-storage",
    libraryDependencies ++= Seq(
      slf4jApi,
      awsS3,
      awsDynamoDb,
      awsS3Vectors,
      awsNeptuneData,
      awsUrlConnectionClient
    )
  )

// entityResolution depends on storage for ports only. The build cannot restrict that, so
// code-reviewer checks it.
lazy val entityResolution = (project in file("modules/entity-resolution"))
  .dependsOn(core, entityResolutionKeys, storage)
  .settings(commonSettings, scala3Only, assemblySettings)
  .settings(
    name := "scholarchain-entity-resolution",
    libraryDependencies ++= Seq(slf4jApi, anthropicJava),
    // Phase 13 H2: a self-contained jar (Scala 3 library included) for plain
    // `java -cp <jar> org.scholarchain.entityresolution.cli.Main <command> ...` on an EMR node.
    Compile / mainClass := Some("org.scholarchain.entityresolution.cli.Main"),
    assembly / mainClass := Some("org.scholarchain.entityresolution.cli.Main")
  )

// Scala 2.12.18 to match the EMR Spark binary. Spark is Provided. A Spark test run on Java 17
// needs the --add-opens flags below, in a forked JVM.
//
// The "may depend on core" edge is realised through source inclusion (decision P2-1): there is no
// dependsOn(core). sparkAnalytics compiles core's main sources and runs core's tests, with their
// resources, under Scala 2.12.18, and declares core's libraries itself with %% so that they
// resolve to _2.12 artifacts. It reads modules/core and never writes it.
// Java sources (N4): core's Java source directory is not included. Instead the build fails
// clearly if modules/core/src/{main,test}/java holds any .java file (see the check in the
// sparkAnalytics settings), because core's Java would not be compiled for Scala 2.12 here.
lazy val sparkAnalytics = (project in file("modules/spark"))
  .settings(commonSettings, assemblySettings)
  .settings(
    name := "scholarchain-spark",
    scalaVersion := Versions.scala212,
    crossScalaVersions := Seq(Versions.scala212),
    libraryDependencies ++= coreDependencies ++ Seq(sparkSql, sparkGraphx, slf4jApiProvided),
    Compile / unmanagedSourceDirectories +=
      (ThisBuild / baseDirectory).value / "modules" / "core" / "src" / "main" / "scala",
    Compile / unmanagedResourceDirectories +=
      (ThisBuild / baseDirectory).value / "modules" / "core" / "src" / "main" / "resources",
    Test / unmanagedSourceDirectories +=
      (ThisBuild / baseDirectory).value / "modules" / "core" / "src" / "test" / "scala",
    Test / unmanagedResourceDirectories +=
      (ThisBuild / baseDirectory).value / "modules" / "core" / "src" / "test" / "resources",
    // N4: fail clearly if core gains Java sources, which sparkAnalytics would silently omit.
    Compile / unmanagedSources := {
      failIfCoreHasJava((ThisBuild / baseDirectory).value)
      (Compile / unmanagedSources).value
    },
    // EMR supplies scala-library 2.12.18, so the jar leaves it out.
    assembly / assemblyOption := (assembly / assemblyOption).value.withIncludeScala(false),
    Test / fork := true,
    Test / javaOptions ++= Seq(
      "--add-opens=java.base/java.lang=ALL-UNNAMED",
      "--add-opens=java.base/java.lang.invoke=ALL-UNNAMED",
      "--add-opens=java.base/java.lang.reflect=ALL-UNNAMED",
      "--add-opens=java.base/java.io=ALL-UNNAMED",
      "--add-opens=java.base/java.net=ALL-UNNAMED",
      "--add-opens=java.base/java.nio=ALL-UNNAMED",
      "--add-opens=java.base/java.util=ALL-UNNAMED",
      "--add-opens=java.base/java.util.concurrent=ALL-UNNAMED",
      "--add-opens=java.base/java.util.concurrent.atomic=ALL-UNNAMED",
      "--add-opens=java.base/sun.nio.ch=ALL-UNNAMED",
      "--add-opens=java.base/sun.nio.cs=ALL-UNNAMED",
      "--add-opens=java.base/sun.security.action=ALL-UNNAMED",
      "--add-opens=java.base/sun.util.calendar=ALL-UNNAMED"
    )
  )

lazy val rag = (project in file("modules/rag"))
  .dependsOn(core, storage)
  .settings(commonSettings, scala3Only)
  .settings(
    name := "scholarchain-rag",
    libraryDependencies ++= Seq(slf4jApi, anthropicJava, anthropicJavaBedrock)
  )

lazy val services = (project in file("modules/services"))
  .dependsOn(core, rag, storage)
  .settings(commonSettings, scala3Only, assemblySettings)
  .settings(
    name := "scholarchain-services",
    libraryDependencies ++= Seq(slf4jApi, logbackClassic),
    // ServiceMain arrives in Phase 10 wave 2. Only run and assembly read this, so check is
    // unaffected while the class is missing.
    Compile / mainClass := Some("org.scholarchain.services.ServiceMain"),
    assembly / mainClass := Some("org.scholarchain.services.ServiceMain"),
    // Not forked: the JVM is sbt's, so -J-Xmx... reaches it, and the working directory is the
    // repository root where PromptAssets.find works. No heap size is set here.
    run / fork := false
  )

// Cross-module tests under tests/**. Depends on every module except sparkAnalytics (X-06-2).
// Nothing depends on it. Hadoop is Provided in hadoop, so its jars are added in Test scope here.
lazy val integrationTests = (project in file("tests"))
  .dependsOn(core, hadoop, entityResolutionKeys, entityResolution, storage, rag, services)
  .settings(commonSettings, scala3Only, forkedHadoopTestSettings)
  .settings(
    name := "scholarchain-integration-tests",
    publish / skip := true,
    libraryDependencies ++= Seq(
      hadoopClientApiTest,
      hadoopClientRuntimeTest,
      logbackClassic
    ),
    Test / unmanagedSourceDirectories ++= Seq(
      "contracts",
      "integration",
      "end-to-end",
      "adversarial"
    )
      .map(d => baseDirectory.value / d),
    // Fixtures live beside the tests, in the same four directories (and in src/test/resources).
    Test / unmanagedResourceDirectories ++= Seq(
      "contracts",
      "integration",
      "end-to-end",
      "adversarial"
    )
      .map(d => baseDirectory.value / d / "resources")
  )

lazy val allProjects: Seq[ProjectReference] = Seq(
  core,
  hadoop,
  entityResolutionKeys,
  entityResolution,
  sparkAnalytics,
  storage,
  rag,
  services,
  integrationTests
)

lazy val root = (project in file("."))
  .aggregate(allProjects: _*)
  .settings(
    name := "scholarchain",
    publish / skip := true,
    // Each aggregated project declares its own Scala versions.
    crossScalaVersions := Nil
  )

// ---------------------------------------------------------------------------------------------
// Packaging (decision J)
// ---------------------------------------------------------------------------------------------

// Assembly jars leave out Provided dependencies (Hadoop, Spark), which the runtime supplies.
lazy val assemblySettings = Seq(
  assembly / test := {},
  assembly / assemblyJarName := s"${name.value}-${version.value}.jar",
  assembly / assemblyMergeStrategy := {
    val default = (assembly / assemblyMergeStrategy).value
    (path: String) =>
      path match {
        case p if p.startsWith("META-INF/services/") => MergeStrategy.concat
        case p
            if p.startsWith("META-INF/") &&
              Seq(".SF", ".DSA", ".RSA").exists(p.toUpperCase.endsWith) =>
          MergeStrategy.discard
        case p if p.startsWith("META-INF/versions/") => MergeStrategy.first
        // Phase 9 (D16): the Anthropic SDK (Kotlin, okio, Jackson) and the AWS SDK's bundled
        // Jackson ship license text and Kotlin module metadata under the same names.
        case p if p.startsWith("META-INF/") && p.endsWith(".kotlin_module") =>
          MergeStrategy.first
        case p
            if p.startsWith("META-INF/") &&
              Seq("LICENSE", "NOTICE").exists(p.toUpperCase.contains) =>
          // Concatenate every source jar's text (Apache-2.0 asks that NOTICE texts be kept).
          // filterDistinctLines would drop repeated lines inside license texts, and the plugin's
          // MergeStrategy is sealed, so a custom de-duplicating strategy is not possible.
          MergeStrategy.concat
        case "module-info.class" => MergeStrategy.discard
        case other               => default(other)
      }
  }
)

lazy val dockerImageName = settingKey[String]("Local image name and tag. Never pushed.")
lazy val dockerBuildLocal = taskKey[Unit]("Build the local services image with the docker CLI.")

ThisBuild / dockerImageName := "scholarchain/services:local"

lazy val dockerStagePrompts = taskKey[Unit](
  "Copy prompts/ into the docker context and fail unless every sha256 equals the repository's (P1)."
)

def sha256Of(f: File): String =
  java.security.MessageDigest
    .getInstance("SHA-256")
    .digest(IO.readBytes(f))
    .map("%02x".format(_))
    .mkString

// Phase 10 P1: the image holds prompts/ at /app/prompts, byte-identical to the repository, because
// the audit records prompt sha256 values and PromptAssets.find looks for prompts/runtime from the
// working directory (/app). The staged context copy is rebuilt each time, so stale files cannot stay.
dockerStagePrompts := {
  val log = streams.value.log
  val root = (ThisBuild / baseDirectory).value
  val src = root / "prompts"
  val dst = root / "target" / "docker" / "services" / "prompts"
  if (!(src / "runtime").isDirectory || !(src / "schemas").isDirectory)
    sys.error(s"prompts/runtime and prompts/schemas must exist under $src")
  IO.delete(dst)
  IO.copyDirectory(src, dst)
  def files(d: File): Map[String, String] =
    (d ** -DirectoryFilter).get
      .map(f => IO.relativize(d, f).get -> sha256Of(f))
      .toMap
  val expected = files(src)
  val staged = files(dst)
  if (expected != staged)
    sys.error(
      "staged prompts differ from the repository. Differing or missing: " +
        ((expected.toSet ++ staged.toSet) -- (expected.toSet intersect staged.toSet))
          .map(_._1)
          .toSeq
          .sorted
          .mkString(", ")
    )
  expected.toSeq.sorted.foreach { case (p, h) => log.info(s"prompts/$p sha256 $h") }
  log.info(s"Staged ${expected.size} prompt files, sha256 values equal the repository's")
}

dockerBuildLocal := {
  val log = streams.value.log
  val jar = (services / assembly).value
  dockerStagePrompts.value
  val context = (ThisBuild / baseDirectory).value / "target" / "docker" / "services"
  IO.copyFile(jar, context / "app.jar")
  IO.copyFile(
    (ThisBuild / baseDirectory).value / "project" / "docker" / "Dockerfile",
    context / "Dockerfile"
  )
  val cmd =
    Seq("docker", "build", "--tag", (ThisBuild / dockerImageName).value, context.getAbsolutePath)
  log.info(cmd.mkString(" "))
  val rc = scala.sys.process.Process(cmd).!
  if (rc != 0) sys.error(s"docker build failed with exit code $rc. Is Docker running?")
}

// ---------------------------------------------------------------------------------------------
// markTestRun (decision I)
// ---------------------------------------------------------------------------------------------

lazy val testMarkerFile =
  settingKey[File]("The marker file that records the last passing test run.")
lazy val markTestRun = taskKey[Unit]("Run all tests, and only if they pass, update the marker.")

ThisBuild / testMarkerFile := (ThisBuild / baseDirectory).value / ".claude" / ".last-test-run"

lazy val allTestsFilter = ScopeFilter(inProjects(allProjects: _*), inConfigurations(Test))

// The marker is written by this task and nothing else. The task depends on the format checks and
// on the tests of every project (core's sources are tested under both compilers, because
// sparkAnalytics runs them at 2.12.18), so a failure fails the task before the write.
markTestRun := {
  val formatMain = scalafmtCheckAll.all(ScopeFilter(inProjects(allProjects: _*))).value
  val formatSbt = (root / Compile / scalafmtSbtCheck).value
  val results = (Test / test).all(allTestsFilter).value
  val marker = (ThisBuild / testMarkerFile).value
  IO.createDirectory(marker.getParentFile)
  IO.write(marker, java.time.Instant.now().toString + "\n")
  streams.value.log.info(s"Test marker updated after ${results.size} passing test tasks")
}

// ---------------------------------------------------------------------------------------------
// Aliases (decision H)
// ---------------------------------------------------------------------------------------------

addCommandAlias("fmt", "scalafmtAll; scalafmtSbt")
// Contract suites are named *ContractSuite. The Aws and AwsIntegration tags are excluded, so no
// AWS is needed.
addCommandAlias("contractTests", "testOnly *ContractSuite -- --exclude-tags=Aws,AwsIntegration")
// Human-run only (phase-07 L13), never part of check. Replaces storage's test options for this sbt
// session so that only tests tagged AwsIntegration run. The tests also gate themselves on
// SCHOLARCHAIN_AWS_IT=1 and AWS_PROFILE.
addCommandAlias(
  "storageAwsIt",
  "set storage / Test / testOptions := Seq(Tests.Argument(new TestFramework(\"munit.Framework\"), \"--include-tags=AwsIntegration\")); storage / test"
)
addCommandAlias(
  "check",
  "scalafmtCheckAll; scalafmtSbtCheck; Test/compile; test; contractTests; markTestRun"
)
addCommandAlias(
  "packageJobs",
  "hadoop/assembly; entityResolution/assembly; sparkAnalytics/assembly"
)
addCommandAlias("dockerLocal", "dockerBuildLocal")
