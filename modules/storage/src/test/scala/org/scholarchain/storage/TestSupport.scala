package org.scholarchain.storage

import org.scholarchain.core.{ConfigLoader, ScholarChainConfig}

import scala.collection.mutable.ListBuffer

/** Test configuration: placeholder names only, never real resources. */
object TestConfig {
  val env: Map[String, String] = Map(
    "SCHOLARCHAIN_AWS_REGION" -> "test-region-1",
    "SCHOLARCHAIN_BUCKET_RAW" -> "test-raw-bucket",
    "SCHOLARCHAIN_BUCKET_CURATED" -> "test-curated-bucket",
    "SCHOLARCHAIN_BUCKET_GRAPH" -> "test-graph-bucket",
    "SCHOLARCHAIN_BUCKET_RAG" -> "test-rag-bucket",
    "SCHOLARCHAIN_BUCKET_ARTIFACTS" -> "test-artifacts-bucket",
    "SCHOLARCHAIN_BUCKET_LOGS" -> "test-logs-bucket",
    "SCHOLARCHAIN_BUCKET_REPORTS" -> "test-reports-bucket",
    "SCHOLARCHAIN_VECTOR_BUCKET" -> "test-vector-bucket",
    "SCHOLARCHAIN_TABLE_PREFIX" -> "test-prefix",
    "SCHOLARCHAIN_NEPTUNE_ENDPOINT" -> "neptune.test.invalid",
    "SCHOLARCHAIN_NEPTUNE_LOAD_ROLE_ARN" -> "arn:aws:iam::000000000000:role/test-load-role",
    "SCHOLARCHAIN_LLM_SYNTHESIS_MODEL_ID" -> "test-synthesis-model",
    "SCHOLARCHAIN_ANTHROPIC_SECRET_ID" -> "test/anthropic-secret-id",
    "SCHOLARCHAIN_EMBEDDING_MODEL_ID" -> "test-embedding-model",
    "SCHOLARCHAIN_EMBEDDING_DIMENSION" -> "4",
    "SCHOLARCHAIN_VOYAGE_SECRET_ID" -> "test/voyage-secret-id"
  )

  lazy val cfg: ScholarChainConfig = ConfigLoader.load(env) match {
    case Right(c) => c
    case Left(es) => throw new IllegalStateException(es.mkString("; "))
  }
}

/** Records the waits instead of sleeping. */
final class RecordingSleeper extends Sleeper {
  val waits: ListBuffer[Long] = ListBuffer.empty
  def sleep(millis: Long): Unit = waits += millis
}

object AwsTestErrors {

  /** An AWS service error with a status and an error code. */
  def service(
      status: Int,
      code: String
  ): software.amazon.awssdk.awscore.exception.AwsServiceException =
    software.amazon.awssdk.awscore.exception.AwsServiceException
      .builder()
      .statusCode(status)
      .awsErrorDetails(
        software.amazon.awssdk.awscore.exception.AwsErrorDetails
          .builder()
          .errorCode(code)
          .errorMessage(code)
          .build()
      )
      .build()
}

object TestRetry {

  /** No-jitter policy: the delay is the ceiling. 5 attempts, 100 ms base, 1000 ms cap. */
  def policy(sleeper: Sleeper, maxAttempts: Int = 5): RetryPolicy =
    new RetryPolicy(maxAttempts, 100, 1000, sleeper, bound => bound - 1)
}
