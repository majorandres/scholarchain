package org.scholarchain.storage.aws

import org.scholarchain.storage._
import software.amazon.awssdk.core.document.Document
import software.amazon.awssdk.services.neptunedata.NeptunedataClient
import software.amazon.awssdk.services.neptunedata.model.{
  ExecuteOpenCypherQueryRequest,
  GetLoaderJobStatusRequest,
  StartLoaderJobRequest
}

import scala.jdk.CollectionConverters._

object DocumentJson {

  /** An SDK `Document` as JSON. */
  def toJson(d: Document): ujson.Value =
    if (d == null || d.isNull) ujson.Null
    else if (d.isBoolean) ujson.Bool(d.asBoolean())
    else if (d.isString) ujson.Str(d.asString())
    else if (d.isNumber) ujson.Num(d.asNumber().doubleValue())
    else if (d.isList) ujson.Arr.from(d.asList().asScala.map(toJson))
    else if (d.isMap) ujson.Obj.from(d.asMap().asScala.toList.map { case (k, v) => k -> toJson(v) })
    else ujson.Null
}

/** `ExecuteOpenCypherQuery` through `neptunedata`. The query text is a constant of
  * [[CypherTemplates]]. Every caller value is in the `parameters` field, which is a JSON object
  * string (`parameters` is a `String` in SDK 2.59.0, checked with `javap`). Read-only on the
  * runtime side because the runtime's IAM role has only `neptune-db:ReadDataViaQuery`. Transient
  * errors are retried with the policy of `storage.retry.*`.
  */
final class NeptuneCypherExecutor(client: NeptunedataClient, retry: RetryPolicy)
    extends CypherExecutor {

  /** The request the adapter sends. Public so tests can inspect it without a network. */
  def request(q: OpenCypherQuery): ExecuteOpenCypherQueryRequest = {
    val b = ExecuteOpenCypherQueryRequest.builder().openCypherQuery(q.text)
    if (q.parameters.nonEmpty) b.parameters(ParamsJson.write(q.parameters))
    b.build()
  }

  def run(q: OpenCypherQuery): List[Map[String, ujson.Value]] = {
    val response = retry.run(AwsErrors.isTransient)(client.executeOpenCypherQuery(request(q)))
    NeptuneCypherExecutor.rows(DocumentJson.toJson(response.results()))
  }
}

object NeptuneCypherExecutor {

  /** The rows of a `results` document: a list of objects. Some responses wrap the list in an object
    * with a `results` key, which is unwrapped.
    */
  def rows(json: ujson.Value): List[Map[String, ujson.Value]] = json match {
    case ujson.Null       => Nil
    case ujson.Arr(items) =>
      items.toList.map {
        case o: ujson.Obj => o.value.toMap
        case other        => throw new MalformedItem("query row is not an object: " + other)
      }
    case o: ujson.Obj if o.value.contains("results") => rows(o.value("results"))
    case other => throw new MalformedItem("query results are not a list: " + other)
  }
}

/** What the loader needs besides the source: the S3 bucket's Region, the load role ARN
  * (`storage.neptuneLoadRoleArn`) and the parallelism (`storage.neptune.loaderParallelism`).
  */
final case class NeptuneLoadSettings(
    s3BucketRegion: String,
    iamRoleArn: String,
    parallelism: String
)

/** The Neptune bulk loader through `neptunedata` (phase-07 L6): `StartLoaderJob` with `format=csv`,
  * `updateSingleCardinalityProperties=TRUE`, `failOnError=TRUE`, `queueRequest=TRUE`, `mode=AUTO`
  * and the configured parallelism, and `GetLoaderJobStatus` with `details` and `errors`. Edge IDs
  * come from the CSV (`userProvidedEdgeIds` stays at its default).
  *
  * Retries: `StartLoaderJob` is not idempotent, so only "not accepted" errors (throttling) are
  * retried. A timeout or an IO error is returned to the caller, because the job may have started.
  * `GetLoaderJobStatus` is a read and is retried on any transient error.
  */
final class NeptuneBulkLoader(
    client: NeptunedataClient,
    settings: NeptuneLoadSettings,
    retry: RetryPolicy
) extends GraphLoader {

  def startRequest(req: GraphLoadRequest): StartLoaderJobRequest = {
    if (!req.sourceUri.startsWith("s3://"))
      throw new MalformedItem("Neptune loads from an s3:// source, got " + req.sourceUri)
    StartLoaderJobRequest
      .builder()
      .source(req.sourceUri)
      .format("csv")
      .s3BucketRegion(settings.s3BucketRegion)
      .iamRoleArn(settings.iamRoleArn)
      .mode("AUTO")
      .failOnError(true)
      .parallelism(settings.parallelism)
      .updateSingleCardinalityProperties(true)
      .queueRequest(true)
      .build()
  }

  def statusRequest(loadId: String): GetLoaderJobStatusRequest =
    GetLoaderJobStatusRequest
      .builder()
      .loadId(loadId)
      .details(true)
      .errors(true)
      .page(1)
      .errorsPerPage(10)
      .build()

  def startLoad(request: GraphLoadRequest): String = {
    val response = retry.run(AwsErrors.isThrottling)(client.startLoaderJob(startRequest(request)))
    if (!response.hasPayload) throw new MalformedItem("StartLoaderJob returned no payload")
    Option(response.payload().get("loadId")).getOrElse(
      throw new MalformedItem("StartLoaderJob returned no loadId")
    )
  }

  def status(loadId: String): GraphLoadStatus = {
    val response =
      retry.run(AwsErrors.isTransient)(client.getLoaderJobStatus(statusRequest(loadId)))
    LoaderStatusDecoder.decode(loadId, DocumentJson.toJson(response.payload()))
  }
}
