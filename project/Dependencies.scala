import sbt._

/** Version ledger (R2). Every version value in the build lives here, except the exceptions below.
  *
  * Exceptions, all recorded in the phase-02 report:
  *   - sbt.version in project/build.properties (sbt reads it before any build code)
  *   - sbt plugin versions in project/plugins.sbt (the meta-build cannot see this file)
  *   - scalafmt version in .scalafmt.conf (scalafmt reads it from that file)
  *   - the container base-image digest in project/docker/Dockerfile
  *
  * Only exact versions. No ranges, no latest. dependency-updater edits the string values only.
  */
object Versions {
  // Scala. Scala 3 LTS everywhere, 2.12.18 for sparkAnalytics (matches EMR 7.14.0 Spark 3.5.8).
  val scala3 = "3.3.9"
  val scala212 = "2.12.18"

  // The one JSON library and the one test framework. Both publish for Scala 3 and 2.12.
  val upickle = "4.4.3"
  val munit = "1.3.6"

  // Typesafe Config (HOCON), a pure Java library that both Scala versions use (decision P2-11).
  val typesafeConfig = "1.4.10"

  // Official Anthropic Java SDK, used by entityResolution only (phase-05 decision E9).
  val anthropicJava = "3.8.0"

  // AWS SDK for Java v2, storage only (phase-07 L3). One version for the BOM and every module.
  val awsSdk = "2.59.0"

  // Runtime supplied by EMR 7.14.0: Hadoop 3.4.2-amzn-2 and Spark 3.5.8-amzn-0. The -amzn builds
  // are not on Maven Central, so the matching Apache releases are used. Both are Provided.
  val hadoop = "3.4.2"
  val spark = "3.5.8"

  // Logging: API in compile scope, backend in Runtime scope.
  val slf4j = "2.0.20"
  val logback = "1.5.38"
}

object Dependencies {
  val upickle = "com.lihaoyi" %% "upickle" % Versions.upickle
  val munit = "org.scalameta" %% "munit" % Versions.munit % Test
  val typesafeConfig = "com.typesafe" % "config" % Versions.typesafeConfig

  val anthropicJava = "com.anthropic" % "anthropic-java" % Versions.anthropicJava
  // Bedrock backend of the Anthropic SDK (phase-09 D16). Released together with anthropic-java, so
  // it takes the same version value. Its AWS SDK modules resolve to Versions.awsSdk (newer wins).
  val anthropicJavaBedrock =
    ("com.anthropic" % "anthropic-java-bedrock" % Versions.anthropicJava)
      .exclude("software.amazon.awssdk", "netty-nio-client")
      .exclude("software.amazon.awssdk", "apache-client")
      .exclude("software.amazon.awssdk", "apache5-client")

  // AWS SDK v2 (phase-07 L3). sbt cannot import a Maven BOM, so every SDK module takes the one
  // Versions.awsSdk value, which is the BOM version. Each module's own POM pins its sibling
  // modules (sdk-core, auth, ...) to that same version. The only sync HTTP client is
  // url-connection-client. Netty and the Apache client are excluded from every module.
  private def awsModule(artifact: String): ModuleID =
    ("software.amazon.awssdk" % artifact % Versions.awsSdk)
      .exclude("software.amazon.awssdk", "netty-nio-client")
      .exclude("software.amazon.awssdk", "apache-client")
      .exclude("software.amazon.awssdk", "apache5-client") // the default sync client since 2.4x
  val awsS3 = awsModule("s3")
  val awsDynamoDb = awsModule("dynamodb")
  val awsS3Vectors = awsModule("s3vectors")
  val awsNeptuneData = awsModule("neptunedata")
  val awsUrlConnectionClient = "software.amazon.awssdk" % "url-connection-client" % Versions.awsSdk

  val slf4jApi = "org.slf4j" % "slf4j-api" % Versions.slf4j
  val slf4jApiProvided = slf4jApi % Provided
  val logbackClassic = "ch.qos.logback" % "logback-classic" % Versions.logback % Runtime

  // Hadoop's Java API (shaded client artifacts) used from Scala 3. Provided by the EMR runtime.
  val hadoopClientApi = "org.apache.hadoop" % "hadoop-client-api" % Versions.hadoop % Provided
  val hadoopClientRuntime =
    "org.apache.hadoop" % "hadoop-client-runtime" % Versions.hadoop % Provided
  // The same jars for modules that run Hadoop code in tests but do not own it.
  val hadoopClientApiTest = "org.apache.hadoop" % "hadoop-client-api" % Versions.hadoop % Test
  val hadoopClientRuntimeTest =
    "org.apache.hadoop" % "hadoop-client-runtime" % Versions.hadoop % Test

  // Spark DataFrame API. %% resolves to the _2.12 artifact in sparkAnalytics (Scala 2.12.18) and
  // fails to resolve in a Scala 3 project, which is intended. Provided by the EMR runtime.
  val sparkSql = "org.apache.spark" %% "spark-sql" % Versions.spark % Provided

  // Spark GraphX (phase-06 S3). Same Spark version, same _2.12 rule, Provided by the EMR runtime.
  val sparkGraphx = "org.apache.spark" %% "spark-graphx" % Versions.spark % Provided
}
