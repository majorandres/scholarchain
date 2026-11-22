package org.scholarchain.storage.fake

import org.scholarchain.core.TimeWindow
import org.scholarchain.storage._

import java.nio.charset.StandardCharsets
import java.nio.file.{Files, Path, StandardOpenOption}
import scala.collection.mutable

/** Open-addressing hash map from `Long` to `Long`, 16 bytes a slot, no boxing. The key 0 is
  * reserved (the empty slot), so [[Hash64]] never returns it. Holds the 4.7 million edge IDs of the
  * real export in about 130 MB.
  */
final class LongLongMap(initialSlots: Int = 1 << 12) {
  private var cap = Integer.highestOneBit(math.max(16, initialSlots) - 1) << 1
  private var keys = new Array[Long](cap)
  private var vals = new Array[Long](cap)
  private var count = 0

  def size: Int = count

  private def slotOf(k: Long, mask: Int): Int = {
    var h = k * 0x9e3779b97f4a7c15L
    h ^= h >>> 32
    (h.toInt) & mask
  }

  def get(k: Long): Option[Long] = {
    val mask = cap - 1
    var i = slotOf(k, mask)
    while (keys(i) != 0L) {
      if (keys(i) == k) return Some(vals(i))
      i = (i + 1) & mask
    }
    None
  }

  def put(k: Long, v: Long): Unit = {
    require(k != 0L, "key 0 is reserved")
    if ((count + 1).toLong * 10 > cap.toLong * 7) grow()
    val mask = cap - 1
    var i = slotOf(k, mask)
    while (keys(i) != 0L && keys(i) != k) i = (i + 1) & mask
    if (keys(i) == 0L) { keys(i) = k; count += 1 }
    vals(i) = v
  }

  private def grow(): Unit = {
    val ok = keys
    val ov = vals
    cap = cap << 1
    keys = new Array[Long](cap)
    vals = new Array[Long](cap)
    count = 0
    var j = 0
    while (j < ok.length) {
      if (ok(j) != 0L) put(ok(j), ov(j))
      j += 1
    }
  }
}

/** 64-bit string hash (FNV-1a with a final mix), never 0. The file-backed graph keeps edge IDs as
  * hashes. A collision between two of the 4.7 million edge IDs has a probability near 6e-7, and the
  * only effect is a wrongly reported conflict, so this is fine for a fake.
  */
object Hash64 {
  def of(s: String): Long = {
    var h = 0xcbf29ce484222325L
    var i = 0
    while (i < s.length) {
      h = (h ^ s.charAt(i).toLong) * 0x100000001b3L
      i += 1
    }
    h ^= h >>> 33
    h *= 0xff51afd7ed558ccdL
    h ^= h >>> 33
    if (h == 0L) 1L else h
  }
}

/** The state of one load job of [[FileGraph]], as one line of `jobs.jsonl`. */
final case class FileGraphJob(
    loadId: String,
    kind: GraphLoadKind,
    source: String,
    reason: Option[String],
    total: Long,
    added: Map[String, Long],
    snapshotRunIds: List[String],
    files: List[(String, List[String])]
) {
  def succeeded: Boolean = reason.isEmpty

  def toJsonLine: String =
    ujson.write(
      ujson.Obj(
        "loadId" -> loadId,
        "kind" -> (if (kind == GraphLoadKind.Vertices) "vertices" else "edges"),
        "source" -> source,
        "reason" -> reason.map(ujson.Str(_)).getOrElse(ujson.Null),
        "total" -> total.toDouble,
        "added" -> ujson.Obj.from(added.toList.sortBy(_._1).map { case (k, v) =>
          k -> ujson.Num(v.toDouble)
        }),
        "snapshotRunIds" -> ujson.Arr.from(snapshotRunIds.map(ujson.Str(_))),
        "files" -> ujson.Arr.from(files.map { case (u, ls) =>
          ujson.Obj("uri" -> u, "labels" -> ujson.Arr.from(ls.map(ujson.Str(_))))
        })
      )
    )
}

object FileGraphJob {
  def fromJsonLine(line: String): FileGraphJob = {
    val j = ujson.read(line)
    FileGraphJob(
      j("loadId").str,
      if (j("kind").str == "vertices") GraphLoadKind.Vertices else GraphLoadKind.Edges,
      j("source").str,
      j("reason") match { case ujson.Str(s) => Some(s); case _ => None },
      j("total").num.toLong,
      j("added").obj.map { case (k, v) => k -> v.num.toLong }.toMap,
      j("snapshotRunIds").arr.map(_.str).toList,
      j("files").arr.map(f => (f("uri").str, f("labels").arr.map(_.str).toList)).toList
    )
  }
}

/** A property graph on disk that behaves like Neptune's bulk loader and openCypher reader, for
  * `LoadMain --fake <dir>` on the real export (about 1.2 million vertices and 4.7 million edges).
  *
  * Memory: it keeps the vertex IDs (a map ID to label) and a 64-bit hash of every edge ID with a
  * hash of its label and endpoints ([[LongLongMap]]). It never holds properties. Queries by edge ID
  * or researcher scan the loaded CSV files, which are streamed and not copied. State is the
  * append-only `<dir>/graph/jobs.jsonl`, one line per job. The in-memory index is rebuilt from the
  * loaded files, once, when a later process needs it (a `--reload`).
  *
  * What it refuses, as Neptune would (`failOnError=TRUE`) or as the project requires:
  *   - an array column or a cardinality on an edge file, an unknown file shape, ragged rows, cells
  *     that are not of their declared type;
  *   - a vertex property without `(single)` or with an array type (L6, `strictSingle`);
  *   - an edge whose `~from` or `~to` vertex is not loaded (`FROM_OR_TO_VERTEX_ARE_MISSING`);
  *   - a `~id` reused for a different label (vertex) or for a different label or endpoints (edge).
  *
  * A job that fails changes nothing: the fake is all-or-nothing per job. This is stricter than
  * Neptune, which may keep rows committed before the error (unverified). The same `~id` and content
  * again is a no-op, so a reload counts no new elements.
  */
final class FileGraph(
    dir: Path,
    maxPathLength: Int,
    files: UriFileSource,
    windowRanges: Map[String, TimeWindow] = Map.empty,
    graphTimeoutMs: Option[Long] = None,
    clock: () => Long = () => System.nanoTime()
) {
  private val windowSet = new GraphWindows(windowRanges)

  /** Nanosecond deadline of the Phase 9 read that is running, or 0. Set by `guarded`. */
  private var deadline = 0L
  private val jobsFile = dir.resolve("graph").resolve("jobs.jsonl")
  private val jobs = mutable.ListBuffer.empty[FileGraphJob]
  private val vertices = mutable.HashMap.empty[String, String]
  private var edgeSigs = new LongLongMap(1 << 16)
  private var indexed = false
  private val adjacency = mutable.Map.empty[String, Map[String, List[(String, String)]]]
  Files.createDirectories(jobsFile.getParent)
  if (Files.exists(jobsFile))
    Files
      .readAllLines(jobsFile, StandardCharsets.UTF_8)
      .forEach(l => if (l.nonEmpty) jobs += FileGraphJob.fromJsonLine(l))

  /** Jobs so far, oldest first. For tests and reports. */
  def history: List[FileGraphJob] = synchronized(jobs.toList)

  // ------------------------------------------------------------------------------ index

  private def okJobs(kind: GraphLoadKind): List[FileGraphJob] =
    jobs.toList.filter(j => j.succeeded && j.kind == kind)

  private def resetIndex(): Unit = {
    // LongLongMap has no clear; a failed job needs a fresh one
    vertices.clear()
    edgeSigs = new LongLongMap(1 << 16)
    indexed = false
    adjacency.clear()
  }

  private def ensureIndex(): Unit =
    if (!indexed) {
      resetIndex()
      okJobs(GraphLoadKind.Vertices).foreach(j => replayFiles(j, GraphLoadKind.Vertices))
      okJobs(GraphLoadKind.Edges).foreach(j => replayFiles(j, GraphLoadKind.Edges))
      indexed = true
    }

  private def replayFiles(job: FileGraphJob, kind: GraphLoadKind): Unit =
    job.files.foreach { case (uri, _) =>
      streamRows(uri) { (h, cells) =>
        val id = cells(h("~id"))
        val label = cells(h("~label"))
        kind match {
          case GraphLoadKind.Vertices => vertices.put(id, label.intern())
          case GraphLoadKind.Edges    =>
            val from = cells(h("~from"))
            val to = cells(h("~to"))
            edgeSigs.put(Hash64.of(id), Hash64.of(label + "\u0000" + from + "\u0000" + to))
        }
        true
      }
    }

  /** Streams the data rows of one CSV file. `f` gets the column positions by name and the row, and
    * returns false to stop early.
    */
  private def streamRows(uri: String)(f: (Map[String, Int], Array[String]) => Boolean): Unit = {
    val in = files.open(uri)
    try {
      val csv = Csv.reader(in)
      if (csv.hasNext) {
        val h = GremlinCsv.parseHeader(csv.next()).map(_.name).zipWithIndex.toMap
        var go = true
        while (go && csv.hasNext) go = f(h, csv.next())
      }
    } finally in.close()
  }

  // ------------------------------------------------------------------------------ loading

  private def record(job: FileGraphJob): Unit = {
    jobs += job
    Files.write(
      jobsFile,
      (job.toJsonLine + "\n").getBytes(StandardCharsets.UTF_8),
      StandardOpenOption.CREATE,
      StandardOpenOption.APPEND
    )
  }

  private def statusOf(j: FileGraphJob): GraphLoadStatus = j.reason match {
    case None    => GraphLoadStatus(j.loadId, GraphLoadState.Succeeded, j.total, 0, 0, Nil)
    case Some(r) => GraphLoadStatus(j.loadId, GraphLoadState.Failed(r), j.total, 0, 1, List(r))
  }

  private def load(req: GraphLoadRequest): String = synchronized {
    ensureIndex()
    val loadId = "fake-load-" + (jobs.size + 1)
    var total = 0L
    val added = mutable.Map.empty[String, Long]
    val snapshots = mutable.ListBuffer.empty[String]
    val fileLabels = mutable.ListBuffer.empty[(String, List[String])]
    try {
      val uris = files.list(req.sourceUri).filter(_.endsWith(".csv"))
      if (uris.isEmpty) throw new GremlinError("no CSV file under " + req.sourceUri)
      uris.foreach { uri =>
        val labels = mutable.LinkedHashSet.empty[String]
        val in = files.open(uri)
        try {
          val csv = Csv.reader(in)
          if (!csv.hasNext) throw new GremlinError("empty file " + uri)
          val header = GremlinCsv.parseHeader(csv.next())
          GremlinCsv.validateHeader(header, req.kind, uri, strictSingle = true)
          val names = header.map(_.name).toArray
          val idIx = names.indexOf("~id")
          val labelIx = names.indexOf("~label")
          val fromIx = names.indexOf("~from")
          val toIx = names.indexOf("~to")
          val runIdIx = names.indexOf("runId")
          val cols = header.toArray
          var row = 1L
          while (csv.hasNext) {
            val cells = csv.next()
            row += 1
            GremlinCsv.checkRowWidth(cells, header, uri, row)
            val id = cells(idIx)
            val label = cells(labelIx)
            if (id.isEmpty || label.isEmpty) throw new GremlinError(uri + ": empty ~id or ~label")
            var c = 0
            while (c < cols.length) {
              if (!cols(c).system && cells(c).nonEmpty) {
                if (cols(c).array)
                  cells(c).split(";").foreach(GremlinCsv.checkCell(cols(c), _, uri))
                else GremlinCsv.checkCell(cols(c), cells(c), uri)
              }
              c += 1
            }
            req.kind match {
              case GraphLoadKind.Vertices =>
                vertices.get(id) match {
                  case Some(old) if old != label =>
                    throw new GremlinError(
                      uri + ": ~id " + id + " is a " + old + " and is reused as a " + label
                    )
                  case Some(_) => ()
                  case None    =>
                    vertices.put(id, label.intern())
                    added(label) = added.getOrElse(label, 0L) + 1
                }
                if (label == GraphLabels.DatasetSnapshot && runIdIx >= 0 && cells(runIdIx).nonEmpty)
                  snapshots += cells(runIdIx)
              case GraphLoadKind.Edges =>
                val from = cells(fromIx)
                val to = cells(toIx)
                if (!vertices.contains(from) || !vertices.contains(to))
                  throw new GremlinError(
                    uri + ": FROM_OR_TO_VERTEX_ARE_MISSING for edge " + id + " (" + from + ", " +
                      to + ")"
                  )
                val key = Hash64.of(id)
                val sig = Hash64.of(label + "\u0000" + from + "\u0000" + to)
                edgeSigs.get(key) match {
                  case Some(old) if old != sig =>
                    throw new GremlinError(
                      uri + ": edge ~id " + id + " is reused for a different label or endpoints"
                    )
                  case Some(_) => ()
                  case None    =>
                    edgeSigs.put(key, sig)
                    added(label) = added.getOrElse(label, 0L) + 1
                }
            }
            labels += label
            total += 1
          }
        } finally in.close()
        fileLabels += ((uri, labels.toList))
      }
      record(
        FileGraphJob(
          loadId,
          req.kind,
          req.sourceUri,
          None,
          total,
          added.toMap,
          snapshots.toList,
          fileLabels.toList
        )
      )
    } catch {
      case e @ (_: GremlinError | _: MalformedItem) =>
        // all-or-nothing: drop the half-built index, the next use rebuilds it from the loaded files
        resetIndex()
        record(
          FileGraphJob(
            loadId,
            req.kind,
            req.sourceUri,
            Some(e.getMessage),
            total,
            Map.empty,
            Nil,
            Nil
          )
        )
      case t: java.io.IOException =>
        resetIndex() // an I/O failure is not a Neptune verdict: nothing is recorded
        throw t
    }
    loadId
  }

  val loader: GraphLoader = new GraphLoader {
    def startLoad(request: GraphLoadRequest): String = load(request)
    def status(loadId: String): GraphLoadStatus = FileGraph.this.synchronized {
      statusOf(
        jobs
          .find(_.loadId == loadId)
          .getOrElse(throw new MalformedItem("unknown load ID " + loadId))
      )
    }
  }

  // ------------------------------------------------------------------------------ reading

  /** Streams the rows of the loaded files that hold `label`. `f` returns false to stop. */
  private def scan(kind: GraphLoadKind, label: String)(
      f: (Map[String, Int], Array[String]) => Boolean
  ): Unit = {
    var go = true
    val visited = mutable.Set.empty[String] // a reload lists the same file again: read it once
    okJobs(kind).foreach { j =>
      j.files.filter(_._2.contains(label)).foreach { case (uri, _) =>
        if (go && visited.add(uri))
          streamRows(uri) { (names, cells) =>
            checkDeadline()
            if (cells(names("~label")) == label) go = f(names, cells)
            go
          }
      }
    }
  }

  private def checkDeadline(): Unit =
    if (deadline != 0L && clock() - deadline > 0L)
      throw new GraphTimeout(graphTimeoutMs.getOrElse(0L))

  /** Runs a Phase 9 read under the lock. When `graphTimeoutMs` is set, the read has that long, and
    * a read past it throws [[GraphTimeout]] (checked once per CSV row). The deadline is cleared
    * after the read, so the loader's and `boundedPath`'s own scans are never timed.
    */
  private def guardedRead[A](body: => A): A = synchronized {
    deadline = graphTimeoutMs
      .map(ms => clock() + ms * 1000000L)
      .map(d => if (d == 0L) 1L else d)
      .getOrElse(0L)
    try body
    finally deadline = 0L
  }

  private def edgeFrom(names: Map[String, Int], cells: Array[String]): CoauthorEdge =
    GremlinCsv.coauthorEdge(
      cells(names("~id")),
      cells(names("~from")),
      cells(names("~to")),
      n => names.get(n).map(cells(_)).filter(_.nonEmpty)
    )

  val reader: GraphReader = new FileGraphReads {
    protected def windows: GraphWindows = windowSet

    protected def scanLabel(kind: GraphLoadKind, label: String)(
        f: (Map[String, Int], Array[String]) => Boolean
    ): Unit = scan(kind, label)(f)

    protected def guarded[A](body: => A): A = guardedRead(body)

    def snapshotRunIds(): List[String] = FileGraph.this.synchronized {
      okJobs(GraphLoadKind.Vertices).flatMap(_.snapshotRunIds).distinct
    }

    def countByLabel(label: String): Long = FileGraph.this.synchronized {
      if (!GraphLabels.isNodeLabel(label) && !GraphLabels.isEdgeLabel(label))
        throw new MalformedItem("label is not allowed: " + label)
      jobs.toList.filter(_.succeeded).map(_.added.getOrElse(label, 0L)).sum
    }

    override def coauthorEdges(edgeIds: Set[String]): Map[String, CoauthorEdge] =
      FileGraph.this.synchronized {
        val found = mutable.Map.empty[String, CoauthorEdge]
        if (edgeIds.nonEmpty)
          scan(GraphLoadKind.Edges, GraphLabels.Coauthored) { (names, cells) =>
            val id = cells(names("~id"))
            if (edgeIds.contains(id)) found(id) = edgeFrom(names, cells)
            found.size < edgeIds.size
          }
        found.toMap
      }

    def coauthorEdge(edgeId: String): Option[CoauthorEdge] =
      coauthorEdges(Set(edgeId)).get(edgeId)

    override def authoredWorksOf(researcherIds: Set[String]): Map[String, Set[String]] =
      FileGraph.this.synchronized {
        val found = mutable.Map.empty[String, Set[String]]
        researcherIds.foreach(r => found(r) = Set.empty)
        if (researcherIds.nonEmpty)
          scan(GraphLoadKind.Edges, "AUTHORED") { (names, cells) =>
            val from = cells(names("~from"))
            if (researcherIds.contains(from)) found(from) = found(from) + cells(names("~to"))
            true
          }
        found.toMap
      }

    def authoredWorks(researcherId: String): Set[String] =
      authoredWorksOf(Set(researcherId))(researcherId)

    def neighbors(researcherId: String, window: String, limit: Int): List[CoauthorNeighbor] =
      FileGraph.this.synchronized {
        val out = mutable.ListBuffer.empty[CoauthorNeighbor]
        scan(GraphLoadKind.Edges, GraphLabels.Coauthored) { (names, cells) =>
          val from = cells(names("~from"))
          val to = cells(names("~to"))
          if ((from == researcherId || to == researcherId) && cells(names("window")) == window) {
            val e = edgeFrom(names, cells)
            out += CoauthorNeighbor(if (from == researcherId) to else from, e)
          }
          true
        }
        out.toList.sortBy(_.edge.edgeId).take(limit)
      }

    /** window -> researcher -> (other researcher, edge ID). Built once per window by one scan. It
      * can take gigabytes on the real export, so only path queries use it.
      */
    private def adjacencyOf(window: String): Map[String, List[(String, String)]] =
      adjacency.getOrElseUpdate(
        window, {
          val m = mutable.Map.empty[String, List[(String, String)]]
          scan(GraphLoadKind.Edges, GraphLabels.Coauthored) { (names, cells) =>
            if (cells(names("window")) == window) {
              val (id, from, to) = (cells(names("~id")), cells(names("~from")), cells(names("~to")))
              m(from) = (to, id) :: m.getOrElse(from, Nil)
              m(to) = (from, id) :: m.getOrElse(to, Nil)
            }
            true
          }
          m.map { case (k, v) => k -> v.sorted }.toMap
        }
      )

    def boundedPath(
        fromResearcherId: String,
        toResearcherId: String,
        window: String,
        maxHops: Int
    ): Option[GraphPath] = FileGraph.this.synchronized {
      if (maxHops < 1 || maxHops > maxPathLength)
        throw new MalformedItem("maxHops must be 1 to " + maxPathLength)
      val adj = adjacencyOf(window)
      val via = mutable.Map.empty[String, (String, String)] // node -> (previous node, edge ID)
      val seen = mutable.Set(fromResearcherId)
      var frontier = List(fromResearcherId)
      var hops = 0
      while (hops < maxHops && !seen.contains(toResearcherId) && frontier.nonEmpty) {
        val next = mutable.ListBuffer.empty[String]
        frontier.foreach { n =>
          adj.getOrElse(n, Nil).foreach { case (o, e) =>
            if (seen.add(o)) { via(o) = (n, e); next += o }
          }
        }
        frontier = next.toList
        hops += 1
      }
      if (!seen.contains(toResearcherId)) None
      else {
        var nodes = List(toResearcherId)
        var edgeIds = List.empty[String]
        var cur = toResearcherId
        while (cur != fromResearcherId) {
          val (prev, e) = via(cur)
          edgeIds = e :: edgeIds
          nodes = prev :: nodes
          cur = prev
        }
        val byId = coauthorEdges(edgeIds.toSet)
        Some(GraphPath(nodes, edgeIds.map(byId)))
      }
    }
  }
}

object FileGraph {

  /** Opens (or creates) the graph state under `<dir>/graph/`. */
  def open(
      dir: Path,
      maxPathLength: Int,
      files: UriFileSource,
      windowRanges: Map[String, TimeWindow] = Map.empty,
      graphTimeoutMs: Option[Long] = None,
      clock: () => Long = () => System.nanoTime()
  ): FileGraph =
    new FileGraph(dir, maxPathLength, files, windowRanges, graphTimeoutMs, clock)
}
