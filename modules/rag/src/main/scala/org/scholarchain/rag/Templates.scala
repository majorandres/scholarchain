package org.scholarchain.rag

import org.scholarchain.rag.TemplateKit._
import org.scholarchain.storage.{
  EmbeddingQueue,
  MetaValue,
  RenderedUnit,
  SemanticUnit,
  SemanticUnitRecord
}

/** The pieces of one rendered text, before the budget is applied: the header line, the other
  * sections in order, and the vertex IDs that come first in `supportIds`.
  */
final case class Parts(header: Section, rest: List[Section], support: List[String])

/** One deterministic template per document type (phase-08 V5).
  *
  * Rules, the same for all five:
  *   - the text is filled only from the unit: its `fields`, its `window`, its top-level `runId`.
  *     There is no model call and no clock;
  *   - every number in the text is a number of the unit, written with [[TemplateKit.fmt]]. A
  *     template never adds, subtracts or counts: "3 shown of 7" would be a new number, so it is not
  *     written;
  *   - lines are in a fixed order, and every list is sorted in one total order, so the same unit
  *     gives byte-identical text, whatever the order of its lists;
  *   - every string of the unit goes through [[TemplateKit.clean]]: control characters, line breaks
  *     and double quotes cannot reach the text, so a value is always inside its own line;
  *   - the text is at most [[TemplateKit.MaxChars]] characters (about 1,500), so a unit is ONE
  *     chunk. A list is cut deterministically: its first `cap` rows in the sort order, then one row
  *     fewer at a time until its line fits. An optional line that does not fit is left out whole.
  *     The header, the snapshot statement and the identifying lines are never left out;
  *   - the second line of every text is the snapshot statement (the run ID, and that exact figures
  *     come from the graph);
  *   - a unit that lacks a required field is `Left(reason)`: a short reason that names the field
  *     and holds no text of the unit.
  *
  * A changed template is a new version (`researcher-profile@2`). A version that a run has used is
  * never edited.
  */
trait Template {
  def documentType: String

  /** `<documentType>@<n>`, stored as `templateVersion` in the vector metadata. */
  def version: String

  protected def parts(rec: SemanticUnitRecord): Either[String, Parts]

  final def render(rec: SemanticUnitRecord): Either[String, RenderedUnit] =
    if (rec.unit.documentType != documentType)
      Left("unit is not a " + documentType)
    else
      for {
        runId <- runIdOf(rec.runId)
        p <- parts(rec)
        (body, support) = assemble(
          p.header :: required(disclaimer(runId)) :: p.rest,
          p.support
        )
        _ <- Either.cond(body.length <= MaxChars, (), "text is over " + MaxChars + " characters")
      } yield RenderedUnit(body, version, support)

  protected final def idOf(rec: SemanticUnitRecord, key: String): String =
    rec.unit.filterable.get(key) match {
      case Some(MetaValue.Text(s)) => s
      case _                       => rec.unit.entityId
    }

  protected final def whole(rec: SemanticUnitRecord, key: String): Option[Long] =
    rec.unit.filterable.get(key) match {
      case Some(MetaValue.Whole(n)) => Some(n)
      case _                        => None
    }
}

/** `researcher-profile@1`: who the researcher is, the metrics of each time window (kept separate,
  * never combined), topics, institutions, frequent coauthors, the change between two windows, and
  * recent works.
  *
  * Lists: at most 5 topics, 3 institutions, 5 coauthors, 3 recent works. Windows: the unit's own
  * window first, then the others in text order.
  */
object ResearcherProfileTemplate extends Template {
  val documentType = "researcher-profile"
  val version = "researcher-profile@1"

  private def metric(o: ujson.Obj, key: String, label: String): Option[String] =
    number(o, key).map(d => label + " " + fmt(d))

  protected def parts(rec: SemanticUnitRecord): Either[String, Parts] = {
    val f = rec.fields
    for {
      name <- text(f, "displayName", NameMax).toRight("missing displayName")
      windows = objs(f, "windowMetrics").flatMap(o => text(o, "window", 40).map(_ -> o))
      _ <- Either.cond(windows.nonEmpty, (), "missing windowMetrics")
    } yield {
      val self = idOf(rec, "researcherId")
      val ordered = windows.sortBy { case (w, _) => (w != rec.unit.window, w) }
      val windowSections = ordered.flatMap { case (w, o) =>
        val full = List(
          metric(o, "publicationCount", "publications"),
          metric(o, "distinctCoauthorCount", "distinct coauthors"),
          metric(o, "weightedDegree", "weighted degree"),
          metric(o, "crossCommunityDegree", "cross-community degree"),
          metric(o, "externalCommunitiesTouched", "external communities touched"),
          metric(o, "participationCoefficient", "participation coefficient"),
          metric(o, "coreness", "coreness"),
          metric(o, "communitySize", "community size")
        ).flatten
        val compact = List(
          metric(o, "publicationCount", "publications"),
          metric(o, "distinctCoauthorCount", "distinct coauthors"),
          metric(o, "weightedDegree", "weighted degree"),
          metric(o, "coreness", "coreness")
        ).flatten
        val head = "Window " + windowLabel(w) + ": "
        val variants =
          List(full, compact)
            .filter(_.nonEmpty)
            .map(m => Variant(head + m.mkString(", ") + "."))
            .distinct
        if (variants.isEmpty) None else Some(Section(variants))
      }
      val topics = listSection(
        "Topics",
        rows(objs(f, "topTopics"), "topicId", List("label"), "workCount"),
        "works",
        5
      )
      val institutions = listSection(
        "Institutions",
        rows(objs(f, "institutions"), "institutionId", List("name"), "affiliationRecordCount"),
        "affiliation records",
        3
      )
      val coauthors = listSection(
        "Frequent coauthors",
        rows(objs(f, "topCoauthors"), "researcherId", List("displayName"), "jointPublicationCount"),
        "joint publications",
        5
      )
      val comparison = f.value.get("comparison").collect { case o: ujson.Obj => o }
      val change = comparison.flatMap { c =>
        val b = text(c, "baselineWindow", 40)
        val t = text(c, "targetWindow", 40)
        val facts = List(
          metric(c, "coauthorsRetained", "coauthors retained"),
          metric(c, "coauthorsGained", "coauthors gained"),
          metric(c, "coauthorsLost", "coauthors lost")
        ).flatten
        if (b.isEmpty || t.isEmpty || facts.isEmpty) None
        else
          Some(
            optional(
              "Change from window " + windowLabel(b.get) + " to window " + windowLabel(t.get) +
                ": " + facts.mkString(", ") + "."
            )
          )
      }
      val works = listSection(
        "Recent works",
        rows(objs(f, "recentWorks"), "workId", List("title"), "year", TitleMax),
        "year",
        3
      )
      val unresolved =
        if (flag(f, "resolved").contains(false))
          List(optional("Identity resolution status: unresolved."))
        else Nil
      Parts(
        required(
          "Researcher profile: " + name + ". Time window: " + windowLabel(rec.unit.window) + "."
        ),
        windowSections ++ topics.toList ++ institutions.toList ++ coauthors.toList ++
          change.toList ++ works.toList ++ unresolved,
        List(self)
      )
    }
  }
}

/** `collaboration-community@1`: the community's size and edge counts, its top members by weighted
  * degree, topics and institutions. Lists: at most 5 members, 4 topics, 3 institutions. The vertex
  * IDs are the anchor, the rendered members, then the rendered topics and institutions.
  */
object CommunityTemplate extends Template {
  val documentType = "collaboration-community"
  val version = "collaboration-community@1"

  protected def parts(rec: SemanticUnitRecord): Either[String, Parts] = {
    val f = rec.fields
    for {
      size <- number(f, "communitySize").toRight("missing communitySize")
      anchorId = text(f, "anchorResearcherId", 200).getOrElse(idOf(rec, "communityId"))
      anchorName <- text(f, "anchorName", NameMax)
        .orElse(Some(anchorId).filter(_.nonEmpty))
        .toRight("missing anchorName")
    } yield {
      val sizeLine = List(
        Some("size " + fmt(size) + " members"),
        number(f, "resolvedMembers").map(n => "resolved members " + fmt(n)),
        number(f, "internalEdges").map(n => "internal coauthorship edges " + fmt(n)),
        number(f, "crossEdges").map(n => "edges to other communities " + fmt(n))
      ).flatten
      val members = listSection(
        "Top members by weighted degree",
        rows(objs(f, "topMembers"), "researcherId", List("displayName"), "weightedDegree"),
        "weighted degree",
        5
      )
      val topics = listSection(
        "Main topics",
        rows(objs(f, "topTopics"), "topicId", List("label"), "workCount"),
        "works",
        4
      )
      val institutions = listSection(
        "Main institutions",
        rows(objs(f, "topInstitutions"), "institutionId", List("name"), "researcherCount"),
        "researchers",
        3
      )
      Parts(
        required(
          "Collaboration community anchored on " + anchorName + ". Time window: " +
            windowLabel(rec.unit.window) + "."
        ),
        required("Community " + sizeLine.mkString(", ") + ".") ::
          (members.toList ++ topics.toList ++ institutions.toList),
        List(anchorId).filter(_.nonEmpty)
      )
    }
  }
}

/** `paper-abstract@1`: a COMPACT PAPER SUMMARY, not an abstract. It holds the title, venue, year,
  * work type, authors, topics (when the unit has any) and sources. The pipeline stores no licensed
  * abstract text, so no abstract is in any unit, and the text says so in its own words. Lists: at
  * most 8 authors and 5 topics, authors in position order.
  */
object PaperTemplate extends Template {
  val documentType = "paper-abstract"
  val version = "paper-abstract@1"

  protected def parts(rec: SemanticUnitRecord): Either[String, Parts] = {
    val f = rec.fields
    for {
      title <- text(f, "title", TitleMax).toRight("missing title")
    } yield {
      val where = List(
        number(f, "year").map(y => "year " + fmt(y)),
        text(f, "venueName", NameMax).map(v => "venue " + v),
        text(f, "workType", NameMax).map(t => "type " + t)
      ).flatten
      val authorRows = objs(f, "authors")
        .flatMap { o =>
          val id = text(o, "researcherId", 200).getOrElse("")
          text(o, "displayName", NameMax).orElse(Some(id).filter(_.nonEmpty)).map { n =>
            (number(o, "position").getOrElse(1e15), n, id)
          }
        }
        .sorted
        .map { case (_, n, id) => TemplateKit.Row(id, n, None) }
      val authors = authorRows.take(8) match {
        case Nil   => None
        case shown =>
          val total = number(f, "authorsTotal").map(n => " (authors in total " + fmt(n) + ")")
          Some(
            Section(
              (shown.size to 1 by -1).toList.map { k =>
                val use = shown.take(k)
                Variant(
                  "Authors: " + use.map(_.label).mkString("; ") + total.getOrElse("") + ".",
                  use.map(_.id).filter(_.nonEmpty)
                )
              }
            )
          )
      }
      val topics = listSection(
        "Topics",
        rows(objs(f, "topics"), "topicId", List("label", "name"), "workCount"),
        "works",
        5
      )
      val sources = f.value.get("sourceDatasets") match {
        case Some(ujson.Arr(a)) =>
          val names = a.toList.collect { case ujson.Str(s) => clean(s, 40) }.filter(_.nonEmpty)
          if (names.isEmpty) None
          else Some(optional("Sources: " + names.distinct.sorted.mkString(", ") + "."))
        case _ => None
      }
      val team = number(f, "teamSize").map(n => optional("Team size " + fmt(n) + "."))
      val conflict =
        if (flag(f, "yearConflict").contains(true))
          Some(optional("The sources disagree on the publication year."))
        else None
      Parts(
        required(
          "Paper summary: \"" + title + "\"" + (if (where.isEmpty) "."
                                                else " (" + where.mkString(", ") + ").")
        ),
        required(
          "This is a compact summary (title, venue, year, topics, authors). No abstract text is stored."
        ) :: (authors.toList ++ topics.toList ++ team.toList ++ sources.toList ++ conflict.toList),
        List(idOf(rec, "workId"))
      )
    }
  }
}

/** `collaboration-path@1`: the route between two researchers and one line per step. The route is in
  * path order, taken from the steps' `stepIndex`, so it does not depend on the order of the unit's
  * lists. The hop distance is the unit's `hopDistance`, or its top-level `pathLength`. IDs: start,
  * end, then the other researchers of the route in path order. A route of more than 6 researchers
  * that does not fit is written with its first 3 and last 3 only ("middle left out"), then with its
  * start and end. Each step line names its two researchers, so their IDs come with it.
  */
object PathTemplate extends Template {
  val documentType = "collaboration-path"
  val version = "collaboration-path@1"

  private final case class Hop(
      step: Double,
      from: String,
      to: String,
      joint: Option[Double],
      first: Option[Double],
      last: Option[Double]
  )

  protected def parts(rec: SemanticUnitRecord): Either[String, Parts] = {
    val f = rec.fields
    val names: Map[String, String] =
      objs(f, "researchers").flatMap { o =>
        text(o, "researcherId", 200).map(id => id -> text(o, "displayName", NameMax).getOrElse(id))
      }.toMap
    val hops = objs(f, "hops")
      .flatMap { o =>
        for {
          s <- number(o, "stepIndex")
          a <- text(o, "fromResearcherId", 200)
          b <- text(o, "toResearcherId", 200)
        } yield Hop(
          s,
          a,
          b,
          number(o, "jointPublicationCount"),
          number(o, "firstCollaborationYear"),
          number(o, "lastCollaborationYear")
        )
      }
      .sortBy(h => (h.step, h.from, h.to))
    for {
      _ <- Either.cond(hops.nonEmpty, (), "missing hops")
      distance <- number(f, "hopDistance")
        .orElse(whole(rec, "pathLength").map(_.toDouble))
        .toRight("missing hopDistance")
    } yield {
      val route = hops.head.from :: hops.map(_.to)
      def nameOf(id: String): String = names.getOrElse(id, id)
      val start = route.head
      val end = route.last
      def routeVariant(ids: List[String], elided: Boolean): Variant =
        Variant(
          "Route: " + ids.map(nameOf).mkString("; ") + (if (elided) " (middle left out)"
                                                        else "") + ".",
          ids
        )
      val routeSection = Section(
        (List(routeVariant(route, elided = false)) ++
          (if (route.size > 6)
             List(routeVariant(route.take(3) ++ route.takeRight(3), elided = true))
           else Nil) ++
          List(routeVariant(List(start, end), elided = route.size > 2))).distinct,
        required = true
      )
      val hopSections = hops.map { h =>
        val years = (h.first, h.last) match {
          case (Some(a), Some(b)) if a == b => Some(" in " + fmt(a))
          case (Some(a), Some(b))           => Some(" from " + fmt(a) + " to " + fmt(b))
          case _                            => None
        }
        val joint = h.joint.map(n => " share joint publications " + fmt(n)).getOrElse(" are linked")
        val base = "Step " + fmt(h.step) + ": " + nameOf(h.from) + " and " + nameOf(h.to)
        Section(
          List(
            Variant(base + joint + years.getOrElse("") + ".", List(h.from, h.to)),
            Variant(base + joint + ".", List(h.from, h.to))
          ).distinct
        )
      }
      Parts(
        required(
          "Collaboration path between " + nameOf(start) + " and " + nameOf(end) +
            ", hop distance " + fmt(distance) + ". Time window: " + windowLabel(
              rec.unit.window
            ) + "."
        ),
        routeSection :: hopSections,
        List(start, end)
      )
    }
  }
}

/** `topic-institution-summary@1`: one topic or one institution (the unit's `kind`): work and
  * researcher counts, most active researchers, main topics (institutions), the researcher counts of
  * its largest communities, and recent works. Community IDs are not written. Lists: at most 5
  * researchers, 4 topics, 3 community counts, 3 works. IDs: the topic or institution itself, then
  * the rendered researchers, topics and works.
  */
object TopicInstitutionTemplate extends Template {
  val documentType = "topic-institution-summary"
  val version = "topic-institution-summary@1"

  protected def parts(rec: SemanticUnitRecord): Either[String, Parts] = {
    val f = rec.fields
    for {
      kind <- text(f, "kind", 20)
        .filter(k => k == "topic" || k == "institution")
        .toRight("missing or unknown kind")
      name <- text(f, "name", NameMax).toRight("missing name")
    } yield {
      val self = idOf(rec, if (kind == "topic") "topicId" else "institutionId")
      val country = text(f, "country", 20).map(c => " (" + c + ")").getOrElse("")
      val counts = List(
        number(f, "workCount").map(n => "works " + fmt(n)),
        number(f, "researcherCount").map(n => "researchers " + fmt(n))
      ).flatten
      val researchers = listSection(
        "Most active researchers",
        rows(objs(f, "topResearchers"), "researcherId", List("displayName"), "workCount"),
        "works",
        5
      )
      val topics = listSection(
        "Main topics",
        rows(objs(f, "topTopics"), "topicId", List("label"), "workCount"),
        "works",
        4
      )
      val communities = {
        val sizes =
          objs(f, "topCommunities").flatMap(number(_, "researcherCount")).sorted.reverse.take(3)
        if (sizes.isEmpty) None
        else
          Some(
            optional(
              "Researchers in its largest communities: " + sizes.map(fmt).mkString(", ") + "."
            )
          )
      }
      val works = listSection(
        "Recent works",
        rows(objs(f, "recentWorks"), "workId", List("title"), "year", TitleMax),
        "year",
        3
      )
      Parts(
        required(
          (if (kind == "topic") "Topic summary: " else "Institution summary: ") + name + country +
            ". Time window: " + windowLabel(rec.unit.window) + "."
        ),
        (if (counts.isEmpty) Nil
         else List(required("Linked to this " + kind + ": " + counts.mkString(", ") + "."))) ++
          researchers.toList ++ topics.toList ++ communities.toList ++ works.toList,
        List(self)
      )
    }
  }
}

/** The renderers, one per document type, and the dispatching [[EmbeddingQueue.Renderer]] that the
  * embedding queue takes.
  */
object Templates {
  val all: List[Template] = List(
    ResearcherProfileTemplate,
    CommunityTemplate,
    PaperTemplate,
    PathTemplate,
    TopicInstitutionTemplate
  )

  val byDocumentType: Map[String, Template] = all.map(t => t.documentType -> t).toMap

  /** `documentType` to `templateVersion`. */
  val versions: Map[String, String] = all.map(t => t.documentType -> t.version).toMap

  /** The renderer for `EmbeddingQueue`. An unknown document type is `Left`. */
  val renderer: EmbeddingQueue.Renderer = rec =>
    byDocumentType.get(rec.unit.documentType) match {
      case Some(t) => t.render(rec)
      case None    => Left("no template for this document type")
    }

  /** One-string model version of the embedding (V7): the core configuration's own value, e.g.
    * `voyage-4-lite@1024:float:v1`. This is NOT a second formula.
    */
  def modelVersion(cfg: org.scholarchain.core.ScholarChainConfig): String =
    cfg.embedding.modelVersion

  /** Document types of the units this module can render. */
  val documentTypes: List[String] = SemanticUnit.DocumentTypes
}
