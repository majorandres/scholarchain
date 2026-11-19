package org.scholarchain.entityresolution.model

/** The compared fields of one mention or work, as the LLM input and the review queue show them. All
  * strings are untrusted source text.
  *
  * For a mention: `name` is the printed name, `people` the coauthors (printed names), `title` the
  * title of its work and `position` its author position. For a work: `name` is the title and
  * `people` its authors.
  */
final case class EntityDetail(
    id: String,
    kind: PairKind,
    source: String,
    snapshot: String,
    sourceRecordId: String,
    name: String,
    year: Option[Int],
    venue: Option[String],
    people: List[String],
    affiliation: Option[String],
    title: Option[String],
    identifiers: List[String],
    position: Option[Int],
    workId: Option[String]
)
