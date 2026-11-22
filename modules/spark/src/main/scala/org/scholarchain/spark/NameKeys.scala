package org.scholarchain.spark

import org.apache.spark.sql.expressions.UserDefinedFunction
import org.apache.spark.sql.functions.udf
import org.scholarchain.core.Hashing

/** The two name keys that the exports put on `Researcher` and `AuthorMention` vertices (Phase 9,
  * wave 0, Q4, Q5 and D17), so that the runtime can find researchers by name.
  *
  *   - `nameKey` is `Hashing.normalizeKey(name)`, the function that produced the `normalizedName`
  *     column of Phases 4 to 6 (NFC, trim, whitespace runs to one space, lower case).
  *   - `baseNameKey` is `nameKey` with a trailing DBLP homonym number removed: one space and
  *     exactly four ASCII digits at the very end (`wei wang 0115` gives `wei wang`). Any other key
  *     is unchanged.
  *
  * A missing or blank name has no key: both are null, which the CSV writer writes as an empty field
  * and Neptune reads as no property. The vertex is kept. The suffix rule lives here only; core has
  * no second normalization function.
  *
  * Limitation: a name that ends in a four-digit number that is not a DBLP homonym number (for
  * example a year) is also cut, in `baseNameKey` only. `nameKey` keeps it.
  */
object NameKeys {

  private val HomonymSuffix = " [0-9]{4}$"

  /** `normalizeKey(name)`, or None for a null or blank name. */
  def nameKey(name: String): Option[String] =
    Option(name).map(Hashing.normalizeKey).filter(_.nonEmpty)

  /** `key` without a trailing ` dddd`. Takes a key made by [[nameKey]]. */
  def baseOf(key: String): String = key.replaceAll(HomonymSuffix, "")

  def baseNameKey(name: String): Option[String] = nameKey(name).map(baseOf)

  val nameKeyUdf: UserDefinedFunction = udf((s: String) => nameKey(s))
  val baseNameKeyUdf: UserDefinedFunction = udf((s: String) => baseNameKey(s))
}
