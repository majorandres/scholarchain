package org.scholarchain.entityresolution.resolve

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path}

import org.scholarchain.core._
import org.scholarchain.entityresolution.adjudication.{AdjudicationCache, CacheApplier}
import org.scholarchain.entityresolution.clustering._
import org.scholarchain.entityresolution.config.ErSettings
import org.scholarchain.entityresolution.exact.{ExactLinks, GroupInfo}
import org.scholarchain.entityresolution.io.{Chain, JsonLines, JsonlOut, OutputGuard}
import org.scholarchain.entityresolution.load.{Details, Tables}
import org.scholarchain.entityresolution.model._
import org.scholarchain.entityresolution.policy.{Policy, PolicyFile}
import org.scholarchain.entityresolution.scoring.Scorer

import scala.collection.mutable

/** The inputs of one `resolve` run. */
final case class ResolveOptions(
    chain: Chain,
    out: Path,
    runId: Option[String],
    adjudications: Option[Path]
)

/** The result of a run: where the outputs are, the summary that was written, and the cache keys
  * that were applied.
  */
final case class ResolveResult(
    outDir: Path,
    summary: ujson.Obj,
    counters: Counters,
    appliedKeys: Set[String] = Set.empty
)

/** Entity resolution over the Hadoop outputs (E6 to E8). Streams the candidates, keeps bounded
  * state (the mention and work tables, the exact groups, the accepted edges), clusters with
  * cannot-links, and writes accepted, rejected, unresolved, conflict, assignments, never-compared
  * and summary.json. Everything is versioned with the policy version.
  */
object Resolver {

  /** The run ID when none is given: a hash of the policy, the prompt and the input run names, so
    * equal inputs give an equal run ID. P5-20: when an adjudication cache is given, its SHA-256 is
    * part of the hash, so a run with a cache never shares a run ID with a run without one, and two
    * different caches give two run IDs. Without a cache the hash input is what it was before.
    */
  def deriveRunId(
      chain: Chain,
      policyVersion: String,
      promptVersion: String,
      adjudications: Option[Path] = None
  ): String = {
    val names = List(chain.j04, chain.j05, chain.j06, chain.j07).flatten.map(_.getFileName.toString)
    val cache = adjudications.toList.map(p => "adjudications-sha256:" + fileSha256(p))
    Hashing.hashedId(
      "sc-run",
      List("er-resolve", policyVersion, promptVersion) ++ names ++ cache
    )
  }

  /** The SHA-256 of a file's bytes, in lower-case hex. */
  def fileSha256(p: Path): String = {
    val md = java.security.MessageDigest.getInstance("SHA-256")
    val in = Files.newInputStream(p)
    try {
      val buf = new Array[Byte](1 << 16)
      var n = in.read(buf)
      while (n >= 0) {
        md.update(buf, 0, n)
        n = in.read(buf)
      }
    } finally in.close()
    md.digest().map(b => "%02x".format(b & 0xff)).mkString
  }

  /** What `summary.json` says about the cache (P5-20): its path, SHA-256 and entry count, or that
    * none was used.
    */
  private def cacheInfo(adjudications: Option[Path]): ujson.Obj =
    adjudications match {
      case None    => ujson.Obj("used" -> false)
      case Some(p) =>
        ujson.Obj(
          "used" -> true,
          "path" -> p.toString,
          "sha256" -> fileSha256(p),
          "entries" -> new AdjudicationCache(p).size
        )
    }

  /** The chain input directories that the run read (P5-20). */
  private def chainInputs(chain: Chain): ujson.Obj = {
    def arr(ps: List[Path]): ujson.Value = ujson.Arr.from(ps.map(p => ujson.Str(p.toString)))
    ujson.Obj(
      "j01" -> arr(chain.j01),
      "j02" -> arr(chain.j02),
      "j04" -> arr(chain.j04.toList),
      "j05" -> arr(chain.j05.toList),
      "j06" -> arr(chain.j06.toList),
      "j07" -> arr(chain.j07.toList)
    )
  }

  private val PathByRank: Array[MatchPath] = Array(
    MatchPath.ExactId,
    MatchPath.DeterministicBibliographic,
    MatchPath.Probabilistic,
    MatchPath.LlmAdjudicated
  )

  def run(
      opts: ResolveOptions,
      settings: ErSettings,
      policy: PolicyFile
  ): Either[List[String], ResolveResult] =
    Policy.verify(policy, settings) match {
      case Left(errs)                                              => Left(errs)
      case Right(_) if opts.adjudications.exists(!Files.exists(_)) =>
        // P5-21: a named cache that is missing is refused, not skipped; nothing is written
        Left(List("adjudication cache does not exist: " + opts.adjudications.get))
      case Right(_) =>
        OutputGuard.check(opts.out) match {
          case Left(e)    => Left(List(e))
          case Right(out) =>
            if (hasEntries(out))
              Left(List("output directory is not empty and is never overwritten: " + out))
            else Right(doRun(opts, out, settings, policy))
        }
    }

  private def hasEntries(dir: Path): Boolean =
    Files.isDirectory(dir) && {
      val s = Files.list(dir)
      try s.findFirst().isPresent
      finally s.close()
    }

  private def doRun(
      opts: ResolveOptions,
      out: Path,
      settings: ErSettings,
      policy: PolicyFile
  ): ResolveResult = {
    val pv = policy.policyVersion
    val chain = opts.chain
    val runId =
      opts.runId.getOrElse(deriveRunId(chain, pv, settings.promptVersion, opts.adjudications))
    val counters = new Counters
    Files.createDirectories(out)
    val invalidOut = new JsonlOut(out.resolve("invalid-input"))
    val onInvalid: Tables.Invalid = (what, line, reason) =>
      invalidOut.write(
        ujson.write(ujson.Obj("what" -> what, "reason" -> reason, "line" -> line.take(2000)))
      )

    // ----- inputs -----
    val mentions = Tables.loadMentions(chain.mentionDirs, counters, onInvalid)
    val works = Tables.loadWorks(chain.workDirs, counters, onInvalid)
    val exact =
      ExactLinks.loadChain(chain, mentions, policy, settings.maxFamilyNameKeysPerIdGroup, counters)
    val teams = Tables.loadTeams(chain.teams, exact.multiWorkMembers, counters)
    val applier = opts.adjudications.map { p =>
      val cache = new AdjudicationCache(p)
      // Details for the endpoints of every unresolved-band candidate, the same set `adjudicate`
      // selects from, not only the cache's endpoints: a candidate whose canonical input equals an
      // entry's but whose own endpoints are in no entry must still get its key (E10).
      val bandDecider = new Decider(new Scorer(policy), mentions, exact, teams, None, new Counters)
      val ids = UnresolvedBand.endpointIds(chain, bandDecider)
      counters.inc("adjudication.band_endpoints", ids.size.toLong)
      new CacheApplier(
        cache,
        Details.load(chain, ids, mentions),
        settings.promptVersion,
        settings.adjudicationModel,
        pv,
        counters
      )
    }
    val decider = new Decider(new Scorer(policy), mentions, exact, teams, applier, counters)

    // ----- group pairs: conflict and truncated groups (never merged) -----
    // candidate pairs whose two ends share a conflict or truncated group: decided as candidates,
    // so the group decision for the same pair is skipped (one decision ID, one decision)
    val seenGroupPairs = mutable.HashSet.empty[String]

    // ----- candidates -----
    val spoolDir = out.resolve("_spool")
    val spool = new JsonlOut(spoolDir.resolve("accepted-pending"))
    val rejectedOut = new JsonlOut(out.resolve("rejected"))
    val unresolvedOut = new JsonlOut(out.resolve("unresolved"))
    val conflictOut = new JsonlOut(out.resolve("conflict"))
    val index = exact.index
    val candidateEdges = mutable.ArrayBuffer.empty[Edge]

    JsonLines.foreachLine(chain.candidates) { line =>
      Wire.read[MatchCandidate](line) match {
        case Left(errs) =>
          counters.inc("invalid.candidates")
          onInvalid("candidate", line, errs.mkString("; "))
        case Right(c) =>
          counters.inc("input.candidates")
          val kind = PairKind.of(c.leftId).getOrElse(PairKind.Researcher)
          if (
            mentions.get(c.leftId).exists(l => mentions.get(c.rightId).exists(_.source == l.source))
          ) counters.inc("input.candidates.same_source")
          if (
            exact.sharedConflictIndex(c.leftId, c.rightId).isDefined ||
            exact.sharedTruncatedIndex(c.leftId, c.rightId).isDefined ||
            exact.sharedSuspectIndex(c.leftId, c.rightId).isDefined
          ) seenGroupPairs += c.leftId + "\u0000" + c.rightId
          val d = decider.decide(c)
          counters.inc(
            "decisions." + kind.label + "." + d.path.wire + "." + d.outcome.wire
          )
          d.reasons
            .find(_.startsWith("id_differs:"))
            .foreach(r =>
              counters.inc("id_differs." + kind.label + "." + r.stripPrefix("id_differs:"))
            )
          if (d.outcome == MatchOutcome.Conflict)
            counters.inc("conflicts." + kind.label + "." + d.reasons.head.takeWhile(_ != ':'))
          if (d.reasons.exists(_.startsWith("suspect_identifier:")))
            counters.inc("suspect_identifier.candidates." + kind.label)
          val rec = Decisions.record(c, d, pv, runId)
          d.outcome match {
            case MatchOutcome.Accepted =>
              spool.write(rec.decisionId + "\t" + Wire.write(rec))
              candidateEdges += Edge(
                d.score.getOrElse(1.0),
                c.candidateId,
                index.idOf(c.leftId),
                index.idOf(c.rightId),
                d.path,
                Some(rec.decisionId)
              )
            case MatchOutcome.Rejected   => rejectedOut.write(Wire.write(rec))
            case MatchOutcome.Unresolved => unresolvedOut.write(Wire.write(rec))
            case MatchOutcome.Conflict   => conflictOut.write(Wire.write(rec))
          }
      }
    }

    // ----- group decisions (conflict groups and truncated groups) -----
    // A pair is emitted by the first group that holds both ends, and a conflict group wins over a
    // truncated one. Pairs are generated group by group, so the memory stays bounded.
    // `what` is "conflict", "truncated" or "suspect" (P5-6)
    def groupDecision(g: GroupInfo, what: String, l: String, r: String): Unit =
      if (!seenGroupPairs.contains(l + "\u0000" + r)) {
        val isConflict = what == "conflict"
        val kind = PairKind.of(l).getOrElse(PairKind.Researcher)
        val d =
          if (isConflict)
            Decision(
              MatchOutcome.Conflict,
              MatchPath.ExactId,
              None,
              1.0,
              List("exact_group_conflict:" + g.key + ":" + g.conflictNamespaces.mkString(",")),
              adjudicated = false
            )
          else
            Decision(
              MatchOutcome.Unresolved,
              MatchPath.ExactId,
              None,
              0.0,
              List(
                (if (what == "suspect") "suspect_identifier:"
                 else "exact_group_truncated:") + g.key,
                "group_member_count:" + g.memberCount
              ),
              adjudicated = false
            )
        counters.inc("decisions." + kind.label + ".exact_id." + d.outcome.wire)
        counters.inc("group_decisions." + what)
        if (isConflict) counters.inc("conflicts." + kind.label + ".exact_group_conflict")
        val rec = Decisions.build(
          l,
          r,
          d,
          List("path:" + d.path.wire, "group:" + g.key, "policy:" + pv),
          g.snapshot,
          g.key,
          pv,
          runId
        )
        (if (isConflict) conflictOut else unresolvedOut).write(Wire.write(rec))
      }
    exact.conflictGroups.zipWithIndex.foreach { case (g, i) =>
      exact.groupPairs(g).foreach { case (l, r) =>
        if (exact.sharedConflictIndex(l, r).contains(i)) groupDecision(g, "conflict", l, r)
      }
    }
    exact.truncatedGroups.zipWithIndex.foreach { case (g, i) =>
      exact.groupPairs(g).foreach { case (l, r) =>
        if (exact.sharedConflictIndex(l, r).isEmpty && exact.sharedTruncatedIndex(l, r).contains(i))
          groupDecision(g, "truncated", l, r)
      }
    }
    // suspect groups (P5-6): a pair that a conflict or truncated group already holds is decided there
    exact.suspectGroups.zipWithIndex.foreach { case (g, i) =>
      exact.groupPairs(g).foreach { case (l, r) =>
        if (
          exact.sharedConflictIndex(l, r).isEmpty && exact.sharedTruncatedIndex(l, r).isEmpty &&
          exact.sharedSuspectIndex(l, r).contains(i)
        ) groupDecision(g, "suspect", l, r)
      }
    }
    spool.close()

    // ----- clustering -----
    val edges = mutable.ArrayBuffer.empty[Edge]
    exact.edges.foreach(e => edges += Edge(1.0, e.tie, e.a, e.b, MatchPath.ExactId, None))
    edges ++= candidateEdges
    candidateEdges.clear()
    val attrs: String => NodeAttrs = id => Clusterer.attrsOf(id, mentions.get(id), works.get(id))
    val result =
      new Clusterer(index, attrs, policy.rules.openAlexCannotLinkWithinWorkOnly).run(edges.toSeq)
    counters.inc("cluster.edges", edges.size.toLong)
    counters.inc("cluster.edges.merged", result.mergedEdges)
    edges.clear()

    // demoted edges become CONFLICT outputs
    val demotedIds = mutable.HashSet.empty[String]
    val conflictLinks = new JsonlOut(out.resolve("conflict-links"))
    val written = mutable.HashSet.empty[String]
    result.demoted.foreach { dm =>
      counters.inc("cluster.demoted." + dm.reason)
      dm.edge.decisionId.foreach(demotedIds += _)
      val l = index.name(dm.edge.a)
      val r = index.name(dm.edge.b)
      conflictLinks.write(
        ujson.write(
          ujson.Obj(
            "left" -> l,
            "right" -> r,
            "path" -> dm.edge.path.wire,
            "reason" -> dm.reason,
            "candidateId" -> dm.edge.tie,
            "policyVersion" -> pv,
            "runId" -> runId
          )
        )
      )
      val (lo, hi) = if (ByteOrder.compare(l, r) <= 0) (l, r) else (r, l)
      if (
        dm.edge.decisionId.isEmpty && lo != hi && PairKind.of(lo) == PairKind.of(hi) &&
        Ids.entityKindOf(lo) == Ids.entityKindOf(hi)
      ) {
        val rec = Decisions.build(
          lo,
          hi,
          Decision(
            MatchOutcome.Conflict,
            dm.edge.path,
            None,
            1.0,
            List("cluster_cannot_link:" + dm.reason, "candidate:" + dm.edge.tie),
            adjudicated = false
          ),
          List("path:" + dm.edge.path.wire, "policy:" + pv),
          "exact-link",
          dm.edge.tie,
          pv,
          runId
        )
        if (written.add(rec.decisionId)) conflictOut.write(Wire.write(rec))
      }
    }
    conflictLinks.close()

    // ----- finalize accepted -----
    val acceptedOut = new JsonlOut(out.resolve("accepted"))
    val demotedReason = result.demoted.flatMap(d => d.edge.decisionId.map(_ -> d.reason)).toMap
    JsonLines.foreachLine(spoolDir.resolve("accepted-pending")) { line =>
      val tab = line.indexOf('\t')
      val id = line.substring(0, tab)
      val json = line.substring(tab + 1)
      if (demotedIds.contains(id)) {
        Wire.read[MatchDecision](json).foreach { dec =>
          val reason = demotedReason.getOrElse(id, "cluster_cannot_link")
          val c = dec.copy(
            outcome = MatchOutcome.Conflict,
            confidence = 1.0,
            reasons = dec.reasons :+ ("cluster_cannot_link:" + reason),
            chosenId = None
          )
          if (written.add(c.decisionId)) conflictOut.write(Wire.write(c))
          counters.inc("decisions.accepted_then_cluster_conflict")
        }
      } else {
        acceptedOut.write(json)
        counters.inc("output.accepted")
      }
    }
    acceptedOut.close()
    Files.deleteIfExists(spoolDir.resolve("accepted-pending").resolve("part-00000.gz"))
    Files.deleteIfExists(spoolDir.resolve("accepted-pending"))
    Files.deleteIfExists(spoolDir)

    // ----- assignments and never-compared -----
    val never = loadNeverCompared(chain, counters)
    val assignOut = new JsonlOut(out.resolve("assignments"))
    val neverOut = new JsonlOut(out.resolve("never-compared"))
    val clusterEntities = mutable.TreeMap.empty[(String, Int), Long] // (kind, size) -> entities

    // The cluster of an assigned record: a key that is equal for the members of one cluster and
    // different between clusters, and the cluster's merged data.
    def clusterView(
        id: String,
        mention: Option[MentionRec],
        work: Option[WorkRec]
    ): (Long, ClusterData, Boolean) = {
      val attr = Clusterer.attrsOf(id, mention, work)
      val nodeIdx = index.get(id)
      val linked = nodeIdx.exists(i => result.strongest(i) != Clusterer.NoLink)
      if (linked) {
        val i = nodeIdx.get
        (result.uf.find(i).toLong, result.clusterOf(i), true)
      } else (nodeIdx.map(_.toLong).getOrElse(-1L), Clusterer.single(id, attr), false)
    }

    // ----- P5-18: identifiers that two clusters hold -----
    // Pass 1 finds every identifier that is held by two or more clusters of the same run. A cluster
    // that clustering kept apart must not be named by an identifier it shares, so those identifiers
    // are skipped by the canonical ID (Clusterer.canonical).
    val owner = mutable.HashMap.empty[String, Long]
    val sharedIds = mutable.HashSet.empty[String]
    var looseKey = -2L // a record outside the index: its own cluster, a key below every index
    def claimPass(kind: String, id: String, m: Option[MentionRec], w: Option[WorkRec]): Unit = {
      val (key0, data, _) = clusterView(id, m, w)
      val key = if (index.get(id).isEmpty) { looseKey -= 1; looseKey }
      else key0
      Clusterer.claimedIds(data).foreach { x =>
        owner.get(x) match {
          case None                => owner.update(x, key)
          case Some(k) if k != key =>
            if (sharedIds.add(x))
              counters.inc("canonical.shared_identifiers." + kind + "." + x.takeWhile(_ != ':'))
          case _ => ()
        }
      }
    }
    JsonLines.foreachLine(chain.mentionDirs) { line =>
      Wire
        .read[AuthorMention](line)
        .foreach(m => claimPass("researcher", m.mentionId, mentions.get(m.mentionId), None))
    }
    JsonLines.foreachLine(chain.workDirs) { line =>
      Wire
        .read[WorkRecord](line)
        .foreach(w => claimPass("work", w.workId, None, works.get(w.workId)))
    }
    owner.clear()

    def assign(
        id: String,
        prov: Provenance,
        mention: Option[MentionRec],
        work: Option[WorkRec]
    ): Unit = {
      val nodeIdx = index.get(id)
      val linked = nodeIdx.exists(i => result.strongest(i) != Clusterer.NoLink)
      val (_, data, _) = clusterView(id, mention, work)
      val nc = never.get(id)
      val truncKeys = exact.truncatedKeys(id)
      val conflictKeys = exact.conflictKeys(id)
      val (path, size, decisionIds, reasons) =
        if (linked) {
          val i = nodeIdx.get
          (
            PathByRank(result.strongest(i)),
            math.max(1, data.entities),
            ByteOrder.sortedDistinct(result.decisions(i)),
            Nil
          )
        } else {
          val why =
            if (nodeIdx.isDefined) List("left_apart_by_cannot_link") else Nil
          (
            nc.map(_._1).getOrElse(MatchPath.Singleton),
            1,
            Nil,
            why ++ nc.map(n => "never_compared:" + n._2).toList
          )
        }
      val suspectKeys = exact.suspectKeys(id)
      val extra = truncKeys.map("exact_group_truncated:" + _) ++
        conflictKeys.map("exact_group_conflict:" + _) ++
        suspectKeys.map("suspect_identifier:" + _)
      truncKeys.foreach(k =>
        counters.inc("unresolved.truncated_group_members." + k.takeWhile(_ != ':'))
      )
      suspectKeys.foreach(k =>
        counters.inc("unresolved.suspect_identifier_members." + k.takeWhile(_ != ':'))
      )
      val kindLabel = if (Ids.isMentionId(id)) "researcher" else "work"
      // P5-18: count each cluster once, at its smallest member
      if (Clusterer.displaced(data, sharedIds.contains)) {
        counters.inc("canonical.displaced.records." + kindLabel)
        if (data.minEntity.contains(id)) counters.inc("canonical.displaced.clusters." + kindLabel)
      }
      val a = EntityAssignment(
        SchemaVersions.Records,
        id,
        Clusterer.canonical(data, pv, sharedIds.contains),
        path,
        size,
        decisionIds,
        reasons ++ extra,
        pv,
        prov.copy(runId = runId, policyVersion = pv, schemaVersion = SchemaVersions.Records)
      )
      val kind = if (Ids.isMentionId(id)) "researcher" else "work"
      counters.inc("assignments." + kind + "." + path.wire)
      clusterEntities.update((kind, size), clusterEntities.getOrElse((kind, size), 0L) + 1)
      assignOut.write(Wire.write(a))
      if (nc.isDefined) {
        if (linked) counters.inc("never_compared.but_linked." + nc.get._1.wire)
        else {
          counters.inc("never_compared." + nc.get._1.wire)
          neverOut.write(Wire.write(a))
        }
      }
    }

    JsonLines.foreachLine(chain.mentionDirs) { line =>
      Wire
        .read[AuthorMention](line)
        .foreach(m => assign(m.mentionId, m.provenance, mentions.get(m.mentionId), None))
    }
    JsonLines.foreachLine(chain.workDirs) { line =>
      Wire
        .read[WorkRecord](line)
        .foreach(w => assign(w.workId, w.provenance, None, works.get(w.workId)))
    }
    assignOut.close()
    neverOut.close()
    rejectedOut.close()
    unresolvedOut.close()
    conflictOut.close()
    invalidOut.close()

    val summary = buildSummary(policy, settings, runId, counters, clusterEntities.toMap)
    // P5-20: which cache (if any) and which chain inputs this run read
    summary("adjudicationCache") = cacheInfo(opts.adjudications)
    summary("chainInputs") = chainInputs(chain)
    Files.write(
      out.resolve("summary.json"),
      ujson.write(summary, indent = 2).getBytes(StandardCharsets.UTF_8)
    )
    ResolveResult(out, summary, counters, applier.map(_.appliedKeys).getOrElse(Set.empty))
  }

  /** P4-9: members of oversize blocks and missing-key rejects, with their reason. */
  private def loadNeverCompared(
      chain: Chain,
      counters: Counters
  ): mutable.HashMap[String, (MatchPath, String)] = {
    val m = mutable.HashMap.empty[String, (MatchPath, String)]
    JsonLines.foreachLine(chain.roundDirs("oversize-blocks")) { line =>
      val o = ujson.read(line).obj
      val id = o("entityId").str
      val why = o("reason").str + ":" + o("blockingKey").str
      m.getOrElseUpdate(id, (MatchPath.OversizeBlockNotCompared, why))
    }
    JsonLines.foreachLine(chain.roundDirs("rejects/missing_blocking_key")) { line =>
      val o = ujson.read(line).obj
      o.get("sourceRecordId").collect { case ujson.Str(id) =>
        m.getOrElseUpdate(
          id,
          (
            MatchPath.MissingBlockingKey,
            o.get("detail")
              .collect { case ujson.Str(d) => d.take(80) }
              .getOrElse("missing_blocking_key")
          )
        )
      }
    }
    counters.inc("never_compared.entities_listed", m.size.toLong)
    m
  }

  private def bucket(size: Int): String = {
    var b = 1
    while (b < size) b *= 2
    b.toString
  }

  private def buildSummary(
      policy: PolicyFile,
      settings: ErSettings,
      runId: String,
      counters: Counters,
      clusterEntities: Map[(String, Int), Long]
  ): ujson.Obj = {
    val decisions = ujson.Obj()
    PairKind.all.foreach { k =>
      val perPath = ujson.Obj()
      val rows = counters.withPrefix("decisions." + k.label + ".")
      rows.map(_._1.takeWhile(_ != '.')).distinct.foreach { p =>
        val o = ujson.Obj()
        rows.filter(_._1.startsWith(p + ".")).foreach { case (key, v) =>
          o(key.stripPrefix(p + ".")) = ujson.Num(v.toDouble)
        }
        perPath(p) = o
      }
      decisions(k.label) = perPath
    }
    val unresolvedRate = ujson.Obj()
    PairKind.all.foreach { k =>
      val rows = counters.withPrefix("decisions." + k.label + ".")
      val total = rows.map(_._2).sum
      val unresolved = rows.filter(_._1.endsWith(".UNRESOLVED")).map(_._2).sum
      unresolvedRate(k.label) = ujson.Obj(
        "decisions" -> ujson.Num(total.toDouble),
        "unresolved" -> ujson.Num(unresolved.toDouble),
        "rate" -> (if (total == 0) 0.0 else unresolved.toDouble / total)
      )
    }
    val hist = ujson.Obj()
    PairKind.all.foreach { k =>
      val byBucket = mutable.TreeMap.empty[Int, Long]
      clusterEntities.filter(_._1._1 == k.label).foreach { case ((_, size), entities) =>
        val b = bucket(size).toInt
        byBucket.update(b, byBucket.getOrElse(b, 0L) + entities / size)
      }
      val o = ujson.Obj()
      byBucket.foreach { case (b, n) => o(b.toString) = ujson.Num(n.toDouble) }
      hist(k.label) = o
    }
    val assignments = ujson.Obj()
    counters.withPrefix("assignments.").foreach { case (k, v) =>
      assignments(k) = ujson.Num(v.toDouble)
    }
    val entitiesTotal = counters.withPrefix("assignments.").map(_._2).sum
    // entities that no link reached (the ones with a link are counted as never_compared.but_linked)
    val neverCompared = counters
      .withPrefix("never_compared.")
      .filter(kv => kv._1 == "oversize_block_not_compared" || kv._1 == "missing_blocking_key")
    val allCounters = ujson.Obj()
    counters.all.foreach { case (k, v) => allCounters(k) = ujson.Num(v.toDouble) }
    // P5-6: how many complete ORCID and OpenAlex-author groups the guard did not trust
    val suspectGroups = counters.withPrefix("exact.suspect.groups.").map(_._2).sum
    val suspectMembers = counters.withPrefix("exact.suspect.members.").map(_._2).sum
    val checked = counters.get("exact.guard.checked_groups")
    val suspectRate = if (checked == 0) 0.0 else suspectGroups.toDouble / checked
    val suspect = ujson.Obj(
      "guardOn" -> policy.rules.suspectIdentifierGuard,
      "maxFamilyNameKeysPerIdGroup" -> settings.maxFamilyNameKeysPerIdGroup,
      "checkedGroups" -> ujson.Num(checked.toDouble),
      "suspectGroups" -> ujson.Num(suspectGroups.toDouble),
      "suspectMembers" -> ujson.Num(suspectMembers.toDouble),
      "rate" -> suspectRate,
      "above1Percent" -> (suspectRate > 0.01)
    )
    // P5-18: identifiers that two or more clusters held, so that no cluster took them as canonicalId
    val collisions = ujson.Obj(
      "rule" -> ("an identifier held by two or more clusters is taken by none; each of them uses " +
        "its next identifier in the E7 order, or the ID of its smallest member")
    )
    PairKind.all.foreach { k =>
      val steps = ujson.Obj()
      counters.withPrefix("canonical.shared_identifiers." + k.label + ".").foreach { case (ns, v) =>
        steps(ns) = ujson.Num(v.toDouble)
      }
      collisions(k.label) = ujson.Obj(
        "sharedIdentifiers" -> ujson.Num(
          counters
            .withPrefix("canonical.shared_identifiers." + k.label + ".")
            .map(_._2)
            .sum
            .toDouble
        ),
        "sharedBySteps" -> steps,
        "displacedClusters" -> ujson.Num(
          counters.get("canonical.displaced.clusters." + k.label).toDouble
        ),
        "displacedRecords" -> ujson.Num(
          counters.get("canonical.displaced.records." + k.label).toDouble
        )
      )
    }
    val conflictReasons = ujson.Obj()
    (counters.withPrefix("conflicts.") ++ counters
      .withPrefix("cluster.demoted.")
      .map { case (k, v) => ("cluster_cannot_link." + k, v) }).foreach { case (k, v) =>
      conflictReasons(k) = ujson.Num(v.toDouble)
    }
    ujson.Obj(
      "policyVersion" -> policy.policyVersion,
      "featureVersion" -> policy.featureVersion,
      "runId" -> runId,
      "acceptThreshold" -> policy.acceptThreshold,
      "rejectThreshold" -> policy.rejectThreshold,
      "promptVersion" -> settings.promptVersion,
      "decisionsByKindPathOutcome" -> decisions,
      "unresolvedRate" -> unresolvedRate,
      "suspectIdentifier" -> suspect,
      "canonicalIdCollisions" -> collisions,
      "conflictsByKindReason" -> conflictReasons,
      "assignmentsByKindPath" -> assignments,
      "entities" -> ujson.Num(entitiesTotal.toDouble),
      "neverComparedEntities" -> ujson.Num(neverCompared.map(_._2).sum.toDouble),
      "clusterSizeHistogram" -> hist,
      "counters" -> allCounters
    )
  }
}
