package org.scholarchain.storage.aws

import org.scholarchain.core.ScholarChainConfig
import org.scholarchain.storage._
import software.amazon.awssdk.core.document.Document
import software.amazon.awssdk.services.s3vectors.S3VectorsClient
import software.amazon.awssdk.services.s3vectors.model.{
  GetIndexRequest,
  GetVectorsRequest,
  PutInputVector,
  PutVectorsRequest,
  QueryVectorsRequest,
  VectorData
}

import scala.collection.mutable.ListBuffer
import scala.jdk.CollectionConverters._

/** The S3 Vectors index operations through the SDK (phase-07 L9). The vector bucket name comes from
  * configuration (`storage.vectorBucket`), and the indexes are created by Terraform, not here. The
  * decisions (validate, skip, reject, batch, retry) are in [[BackedVectorStore]]. This class only
  * builds requests and reads responses, so the requests can be tested without a network.
  *
  * What is UNVERIFIED in this phase (no network, no service documentation fetched for it): that
  * `GetVectors` omits absent keys instead of failing, the number of keys one `GetVectors` call
  * takes (the caller's batch size is a parameter), and the filter operators `$eq`, `$in`, `$gte`,
  * `$lte` and `$and` (the S3 Vectors metadata-filtering operators as the author knows them). The
  * bounded integration suite (`sbt storageAwsIt`) shows them against the real service.
  */
final class S3VectorsBackend(client: S3VectorsClient, vectorBucket: String)
    extends VectorIndexBackend {

  // ------------------------------------------------------------------ requests

  def getRequest(index: String, keys: Seq[String]): GetVectorsRequest =
    GetVectorsRequest
      .builder()
      .vectorBucketName(vectorBucket)
      .indexName(index)
      .keys(keys.asJava)
      .returnMetadata(true)
      .returnData(false)
      .build()

  def putRequest(index: String, batch: Seq[VectorRecord]): PutVectorsRequest =
    PutVectorsRequest
      .builder()
      .vectorBucketName(vectorBucket)
      .indexName(index)
      .vectors(batch.map(putVector).asJava)
      .build()

  private def putVector(v: VectorRecord): PutInputVector =
    PutInputVector
      .builder()
      .key(v.key)
      .data(VectorData.fromFloat32(v.embedding.map(Float.box).asJava))
      .metadata(S3VectorsBackend.metadataDocument(v.metadata))
      .build()

  def queryRequest(
      index: String,
      vector: IndexedSeq[Float],
      topK: Int,
      filter: Option[MetaFilter],
      nextToken: Option[String] = None
  ): QueryVectorsRequest = {
    val b = QueryVectorsRequest
      .builder()
      .vectorBucketName(vectorBucket)
      .indexName(index)
      .topK(topK)
      .queryVector(VectorData.fromFloat32(vector.map(Float.box).asJava))
      .returnMetadata(true)
      .returnDistance(true)
    filter.foreach(f => b.filter(S3VectorsBackend.filterDocument(f)))
    nextToken.foreach(t => b.nextToken(t))
    b.build()
  }

  // ------------------------------------------------------------------ operations

  def getVectors(index: String, keys: Seq[String]): Map[String, VectorMetadata] = {
    val response = client.getVectors(getRequest(index, keys))
    if (!response.hasVectors) Map.empty
    else
      response
        .vectors()
        .asScala
        .map(v => v.key() -> S3VectorsBackend.readMetadata(v.metadata()))
        .toMap
  }

  def putVectors(index: String, batch: Seq[VectorRecord]): Unit = {
    client.putVectors(putRequest(index, batch))
    ()
  }

  def query(
      index: String,
      vector: IndexedSeq[Float],
      topK: Int,
      filter: Option[MetaFilter]
  ): List[VectorHit] = {
    val hits = ListBuffer.empty[VectorHit]
    var token: Option[String] = None
    var more = true
    while (more && hits.size < topK) {
      val response = client.queryVectors(queryRequest(index, vector, topK, filter, token))
      if (response.hasVectors)
        response.vectors().asScala.foreach { v =>
          hits += VectorHit(
            v.key(),
            Option(v.distance()).map(_.floatValue).getOrElse(Float.NaN),
            S3VectorsBackend.readMetadata(v.metadata())
          )
        }
      token = Option(response.nextToken())
      more = token.isDefined
    }
    hits.toList.take(topK)
  }

  /** Read-only check of the deployed indexes against the configuration, through `GetIndex`: the
    * dimension equals `embedding.dimension` (the deployed value is 1024, set by Terraform's
    * `dimension` variable, decision T9, and the validator uses the configured value), the data type
    * is float32, and the non-filterable keys are exactly `textS3Uri` and `textHash`. Returns the
    * problems, empty when every index matches.
    */
  def preflight(indexes: Set[String], dimension: Int): List[String] =
    indexes.toList.sorted.flatMap { name =>
      try {
        val ix = client
          .getIndex(
            GetIndexRequest.builder().vectorBucketName(vectorBucket).indexName(name).build()
          )
          .index()
        val problems = ListBuffer.empty[String]
        if (ix.dimension() == null || ix.dimension().intValue != dimension)
          problems += (name + ": dimension is " + ix.dimension() + ", configured " + dimension)
        if (ix.dataTypeAsString() != "float32")
          problems += (name + ": data type is " + ix.dataTypeAsString() + ", expected float32")
        val nonFilterable =
          Option(ix.metadataConfiguration())
            .filter(_.hasNonFilterableMetadataKeys)
            .map(_.nonFilterableMetadataKeys().asScala.toSet)
            .getOrElse(Set.empty[String])
        if (nonFilterable != VectorMetadata.NonFilterable)
          problems += (name + ": non-filterable keys are " + nonFilterable.toList.sorted
            .mkString(",") + ", expected " + VectorMetadata.NonFilterable.toList.sorted
            .mkString(","))
        problems.toList
      } catch {
        case e: software.amazon.awssdk.awscore.exception.AwsServiceException =>
          List(name + ": GetIndex failed: " + e.getClass.getSimpleName)
      }
    }
}

object S3VectorsBackend {

  /** The service's metadata document: the filterable keys, then `textS3Uri` and `textHash`. */
  def metadataDocument(md: VectorMetadata): Document = {
    val b = Document.mapBuilder()
    md.filterable.toList.sortBy(_._1).foreach { case (k, v) =>
      v match {
        case MetaValue.Text(s)  => b.putString(k, s)
        case MetaValue.Whole(n) => b.putNumber(k, n)
        case MetaValue.Flag(f)  => b.putBoolean(k, f)
      }
    }
    b.putString("textS3Uri", md.textS3Uri)
    b.putString("textHash", md.textHash)
    b.build()
  }

  def readMetadata(d: Document): VectorMetadata = {
    if (d == null || !d.isMap) throw new MalformedItem("vector metadata is missing or not a map")
    val m = d.asMap().asScala
    def text(n: String): String =
      m.get(n)
        .filter(_.isString)
        .map(_.asString())
        .getOrElse(throw new MalformedItem("vector metadata has no string " + n))
    val filterable = m.toList.collect {
      case (k, v) if !VectorMetadata.NonFilterable.contains(k) =>
        k -> (
          if (v.isString) MetaValue.Text(v.asString())
          else if (v.isNumber) {
            val n = v.asNumber().bigDecimalValue()
            if (n.stripTrailingZeros().scale() > 0)
              throw new MalformedItem("vector metadata " + k + " is not a whole number")
            MetaValue.Whole(n.longValueExact())
          } else if (v.isBoolean) MetaValue.Flag(v.asBoolean())
          else throw new MalformedItem("vector metadata " + k + " has an unsupported type")
        )
    }.toMap
    VectorMetadata(filterable, text("textS3Uri"), text("textHash"))
  }

  private def value(v: MetaValue): Document = v match {
    case MetaValue.Text(s)  => Document.fromString(s)
    case MetaValue.Whole(n) => Document.fromNumber(n)
    case MetaValue.Flag(b)  => Document.fromBoolean(b)
  }

  private def op(key: String, operator: String, v: Document): Document =
    Document
      .mapBuilder()
      .putDocument(key, Document.mapBuilder().putDocument(operator, v).build())
      .build()

  /** The `filter` document. The keys were checked against the filterable set before this. */
  def filterDocument(f: MetaFilter): Document = f match {
    case MetaFilter.Eq(k, v)         => op(k, "$eq", value(v))
    case MetaFilter.In(k, vs)        => op(k, "$in", Document.fromList(vs.map(value).asJava))
    case MetaFilter.Range(k, lo, hi) =>
      val parts =
        lo.toList.map(n => op(k, "$gte", Document.fromNumber(n))) ++
          hi.toList.map(n => op(k, "$lte", Document.fromNumber(n)))
      if (parts.isEmpty) throw new MalformedItem("a range filter needs a bound")
      else if (parts.size == 1) parts.head
      else Document.mapBuilder().putList("$and", parts.asJava).build()
    case MetaFilter.And(cs) =>
      if (cs.isEmpty) throw new MalformedItem("an empty And filter")
      else if (cs.size == 1) filterDocument(cs.head)
      else Document.mapBuilder().putList("$and", cs.map(filterDocument).asJava).build()
  }
}

/** Builds the production [[VectorStore]] over the S3 Vectors adapter. */
object S3VectorsStore {

  def create(
      cfg: ScholarChainConfig,
      client: S3VectorsClient,
      retry: RetryPolicy
  ): (VectorStore, S3VectorsBackend) = {
    val backend = new S3VectorsBackend(client, cfg.storage.vectorBucket)
    val store = new BackedVectorStore(
      backend,
      VectorIndexNames.all(cfg.storage.vectorIndexes),
      new VectorValidator(cfg.embedding.dimension),
      cfg.storage.batch.s3VectorsPut,
      cfg.storage.batch.getVectors,
      retry,
      AwsErrors.isTransient
    )
    (store, backend)
  }
}
