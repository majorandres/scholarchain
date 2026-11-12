package org.scholarchain.entityresolution.keys

import org.scholarchain.core.{Ids, StableIds}

/** Canonical form of external identifiers for exact agreement and conflict features. DOI, ORCID and
  * OpenAlex normalization is core's [[StableIds]]; nothing is duplicated here. A malformed
  * identifier gives None and never throws.
  */
object ExactIds {

  /** The namespaces compared, in feature order. */
  val Namespaces: Vector[String] = Vector("dblp", "doi", "openalex", "orcid")

  private val UrlForms: List[(String, String)] = List(
    "(?i)^https?://(dx\\.)?doi\\.org/" -> "doi:",
    "(?i)^https?://(www\\.)?orcid\\.org/" -> "orcid:",
    "(?i)^https?://openalex\\.org/" -> "openalex:"
  )

  /** `namespace:value` in core's canonical form, or None if the input is not a valid ID. Accepts
    * `ns:value` and bare URL forms (doi.org, orcid.org, openalex.org).
    */
  def canonical(raw: String): Option[String] = {
    val t = raw.trim
    val withNs = UrlForms
      .collectFirst {
        case (re, ns) if t.matches(re + ".*") => ns + t
      }
      .getOrElse(t)
    val idx = withNs.indexOf(':')
    if (idx <= 0) None
    else {
      val ns = withNs.substring(0, idx).toLowerCase(java.util.Locale.ROOT)
      val value = withNs.substring(idx + 1)
      try {
        val id = ns match {
          case "doi"      => Some("doi:" + StableIds.normalizeDoi(value))
          case "orcid"    => Some("orcid:" + StableIds.normalizeOrcid(value))
          case "openalex" => Some("openalex:" + StableIds.normalizeOpenAlex(value))
          case "dblp"     => Some("dblp:" + value.trim)
          case _          => None
        }
        id.filter(valid)
      } catch {
        case _: IllegalArgumentException => None
      }
    }
  }

  private def valid(id: String): Boolean =
    id.startsWith("doi:") && Ids.isDoi(id) ||
      id.startsWith("orcid:") && Ids.isOrcid(id) ||
      id.startsWith("openalex:") && (Ids.isWorkId(id) || Ids.isResearcherId(id)) ||
      id.startsWith("dblp:") && Ids.isDblp(id)

  def namespaceOf(canonicalId: String): String = canonicalId.substring(0, canonicalId.indexOf(':'))

  /** Canonical IDs grouped by namespace. Malformed entries are dropped. */
  def byNamespace(raw: List[String]): Map[String, Set[String]] =
    raw.flatMap(canonical).toSet.groupBy(namespaceOf)
}
