package org.scholarchain.entityresolution.model

import scala.collection.mutable

/** Named counters for the summary. Keys are sorted on output so equal runs print equal files. */
final class Counters {
  private val m = mutable.HashMap.empty[String, Long]

  def inc(key: String, n: Long = 1L): Unit = m.update(key, m.getOrElse(key, 0L) + n)

  def get(key: String): Long = m.getOrElse(key, 0L)

  def all: List[(String, Long)] = m.toList.sortBy(_._1)

  def withPrefix(prefix: String): List[(String, Long)] =
    all.filter(_._1.startsWith(prefix)).map { case (k, v) => (k.stripPrefix(prefix), v) }
}
