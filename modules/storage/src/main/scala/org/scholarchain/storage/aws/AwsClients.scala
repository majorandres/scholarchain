package org.scholarchain.storage.aws

import software.amazon.awssdk.awscore.exception.AwsServiceException
import software.amazon.awssdk.awscore.retry.AwsRetryStrategy
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration
import software.amazon.awssdk.core.exception.{
  ApiCallAttemptTimeoutException,
  ApiCallTimeoutException,
  SdkClientException
}
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.dynamodb.DynamoDbClient
import software.amazon.awssdk.services.neptunedata.NeptunedataClient
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3vectors.S3VectorsClient

import java.io.IOException

/** Builds the SDK clients. The SDK's own retries are switched off, so the one retry policy of
  * `storage.retry.*` (see [[org.scholarchain.storage.RetryPolicy]]) is the only one and attempts
  * are not multiplied. Credentials come from the default provider chain (`AWS_PROFILE`). Netty and
  * Apache clients are excluded from the build, so every client uses the URL-connection HTTP client.
  */
object AwsClients {
  private def overrides: ClientOverrideConfiguration =
    ClientOverrideConfiguration
      .builder()
      .retryStrategy(AwsRetryStrategy.doNotRetry())
      .build()

  def s3(region: String): S3Client =
    S3Client
      .builder()
      .region(Region.of(region))
      .httpClientBuilder(UrlConnectionHttpClient.builder())
      .overrideConfiguration(overrides)
      .build()

  def dynamoDb(region: String): DynamoDbClient =
    DynamoDbClient
      .builder()
      .region(Region.of(region))
      .httpClientBuilder(UrlConnectionHttpClient.builder())
      .overrideConfiguration(overrides)
      .build()

  /** S3 Vectors. The vector bucket and index names come from configuration, not from here. */
  def s3Vectors(region: String): S3VectorsClient =
    S3VectorsClient
      .builder()
      .region(Region.of(region))
      .httpClientBuilder(UrlConnectionHttpClient.builder())
      .overrideConfiguration(overrides)
      .build()

  /** The Neptune data-plane API (`neptunedata`) of one cluster: `https://<endpoint>:<port>`. The
    * data plane has no service-wide endpoint, so `endpointOverride` is required.
    */
  def neptuneData(region: String, endpoint: String, port: Int): NeptunedataClient =
    NeptunedataClient
      .builder()
      .region(Region.of(region))
      .endpointOverride(java.net.URI.create("https://" + endpoint + ":" + port))
      .httpClientBuilder(UrlConnectionHttpClient.builder())
      .overrideConfiguration(overrides)
      .build()
}

/** Which AWS errors are transient, and so retried. Everything else fails or is recorded. */
object AwsErrors {

  /** Error codes that mean "try again later". Throttling and service-side timeouts. */
  val TransientCodes: Set[String] = Set(
    "ProvisionedThroughputExceededException",
    "ThrottlingException",
    "Throttling",
    "RequestLimitExceeded",
    "SlowDown",
    "RequestTimeout",
    "RequestTimeoutException",
    "InternalServerError",
    "ServiceUnavailable",
    "ServiceUnavailableException",
    "InternalServerException",
    "TooManyRequestsException",
    "ConditionalRequestConflict"
  )

  /** Only "the request was not accepted, try later" errors. For a call that is not idempotent
    * (`StartLoaderJob`): a timeout or an IO error is not here, because the job may have started.
    */
  def isThrottling(t: Throwable): Boolean = t match {
    case e: AwsServiceException =>
      val code = Option(e.awsErrorDetails()).flatMap(d => Option(d.errorCode())).getOrElse("")
      e.isThrottlingException || ThrottlingCodes.contains(code)
    case _ => false
  }

  val ThrottlingCodes: Set[String] = Set(
    "ThrottlingException",
    "Throttling",
    "TooManyRequestsException",
    "RequestLimitExceeded"
  )

  def isTransient(t: Throwable): Boolean = t match {
    case e: AwsServiceException =>
      val code = Option(e.awsErrorDetails()).flatMap(d => Option(d.errorCode())).getOrElse("")
      e.isThrottlingException || e.statusCode() >= 500 || TransientCodes.contains(code)
    case _: ApiCallTimeoutException | _: ApiCallAttemptTimeoutException => true
    case e: SdkClientException                                          => causedByIo(e)
    case _                                                              => false
  }

  private def causedByIo(t: Throwable): Boolean = {
    var c: Throwable = t
    var depth = 0
    while (c != null && depth < 8) {
      if (c.isInstanceOf[IOException]) return true
      c = c.getCause
      depth += 1
    }
    false
  }
}
