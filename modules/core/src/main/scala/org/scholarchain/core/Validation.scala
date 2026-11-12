package org.scholarchain.core

import scala.util.control.NonFatal
import upickle.default.{Reader, Writer}

/** Schema versions. Explicit constants. Bumping a version is a breaking contract change. */
object SchemaVersions {

  /** Schema version of every wire record in this contract release. */
  val Records: Int = 1

  /** Schema version of the configuration file layout. */
  val Config: Int = 1

  /** Versions that readers and validators accept. */
  val SupportedRecords: Set[Int] = Set(Records)
  val SupportedConfig: Set[Int] = Set(Config)
}

/** A validator returns the list of violations; empty means valid. */
trait Validator[T] {
  def validate(t: T): List[String]
}

/** Reusable validation rules. Each returns violations, empty when the rule holds. */
object Checks {

  def all(xs: List[String]*): List[String] = xs.toList.flatten

  def schema(v: Int): List[String] =
    if (SchemaVersions.SupportedRecords.contains(v)) Nil
    else
      List(
        "unsupported schemaVersion " + v + ", supported " + SchemaVersions.SupportedRecords.toList.sorted
          .mkString(",")
      )

  def nonEmpty(name: String, s: String): List[String] =
    if (s != null && s.trim.nonEmpty) Nil else List(name + " must be non-empty")

  /** A value in [0, 1] (confidence). */
  def unit(name: String, d: Double): List[String] =
    if (!d.isNaN && d >= 0.0 && d <= 1.0) Nil
    else List(name + " must be within [0, 1], was " + d)

  def finiteNonNegative(name: String, d: Double): List[String] =
    if (!d.isNaN && !d.isInfinity && d >= 0.0) Nil
    else List(name + " must be finite and >= 0, was " + d)

  def nonNegative(name: String, i: Int): List[String] =
    if (i >= 0) Nil else List(name + " must be >= 0, was " + i)

  def positive(name: String, i: Int): List[String] =
    if (i > 0) Nil else List(name + " must be > 0, was " + i)

  def idCheck(name: String, id: String, ok: String => Boolean): List[String] =
    if (id != null && ok(id)) Nil else List("malformed stable ID in " + name + ": " + id)

  def idsCheck(name: String, ids: List[String], ok: String => Boolean): List[String] =
    ids.flatMap(i => idCheck(name, i, ok))

  /** The stored ID must equal the one recomputed from the record's fields. A field that the ID
    * function rejects (for example one containing U+001F) is a violation, not an exception.
    */
  def recomputed(name: String, actual: String, expected: => String): List[String] =
    try {
      if (actual == expected) Nil
      else List(name + " does not match the stable ID formula for its fields")
    } catch {
      case _: IllegalArgumentException =>
        List(name + " cannot be recomputed: a field is not a valid ID part")
    }

  /** An undirected pair must be in canonical byte order and not a self-pair. */
  def pair(nameA: String, a: String, nameB: String, b: String): List[String] =
    if (a == b) List(nameA + " and " + nameB + " form a self-pair: " + a)
    else if (!UndirectedPair.isCanonical(a, b))
      List(nameA + " must sort before " + nameB + " in byte order, got " + a + " > " + b)
    else Nil

  /** Both endpoints must name the same entity kind (work, mention or researcher). A malformed ID is
    * reported by [[idCheck]], not here.
    */
  def sameKind(nameA: String, a: String, nameB: String, b: String): List[String] =
    (Ids.entityKindOf(a), Ids.entityKindOf(b)) match {
      case (Some(x), Some(y)) if x != y =>
        List(
          nameA + " and " + nameB + " must be the same entity kind, got " + x.wire + " and " + y.wire
        )
      case _ => Nil
    }

  def each[T](name: String, xs: List[T])(implicit v: Validator[T]): List[String] =
    xs.zipWithIndex.flatMap { case (x, i) => v.validate(x).map(e => name + "[" + i + "]: " + e) }

  def nested[T](name: String, x: T)(implicit v: Validator[T]): List[String] =
    v.validate(x).map(e => name + ": " + e)

  def unique(name: String, xs: List[String]): List[String] =
    if (xs.distinct.size == xs.size) Nil else List(name + " must not contain duplicates")
}

/** JSON wire helpers: uPickle encoding with validation on read. */
object Wire {

  def write[T](t: T)(implicit w: Writer[T]): String = upickle.default.write(t)

  /** Reads and validates. Malformed JSON, a missing field (such as provenance), and every
    * validation failure return Left with the reasons.
    */
  def read[T](json: String)(implicit r: Reader[T], v: Validator[T]): Either[List[String], T] =
    try {
      val t = upickle.default.read[T](json)
      v.validate(t) match {
        case Nil  => Right(t)
        case errs => Left(errs)
      }
    } catch {
      case NonFatal(e) => Left(List("cannot parse: " + e.getMessage))
    }
}
