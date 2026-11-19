package org.scholarchain.entityresolution.io

import java.nio.file.{Files, Path}

import scala.jdk.CollectionConverters._

/** The Hadoop outputs that entity resolution reads, as directories. The module reads them as files
  * (CLAUDE.md: batch stages pass data through files). Each `jNN` field is the run directory of that
  * job (the `run=` directory inside the `snapshot=` directory inside `jNN-name`); J01 and J02 may
  * be several directories (DBLP, and the enrichment sources).
  */
final case class Chain(
    j01: List[Path],
    j02: List[Path],
    j04: Option[Path],
    j05: Option[Path],
    j06: Option[Path],
    j07: Option[Path]
) {
  private def under(runs: Iterable[Path], name: String): List[Path] =
    runs.map(_.resolve(name)).filter(Files.exists(_)).toList

  /** `author-mentions/` of J01 and J02. */
  def mentionDirs: List[Path] = under(j01 ++ j02, "author-mentions")
  def workDirs: List[Path] = under(j01 ++ j02, "works")
  def venueDirs: List[Path] = under(j01 ++ j02, "venues")
  def exactMatches: List[Path] = under(j04, "exact-matches")
  def exactConflicts: List[Path] = under(j04, "exact-conflicts")
  def exactTruncated: List[Path] = under(j04, "exact-truncated")
  def oversizeGroups: List[Path] = under(j04, "oversize-groups")
  def candidates: List[Path] = under(j06, "candidates")
  def teams: List[Path] = under(j07, "publication-teams")
  def mentionInputs: List[Path] = under(j07, "mention-blocking-inputs")
  def workInputs: List[Path] = under(j07, "work-blocking-inputs")

  /** `round=NN/<sub>` directories of J05 (for example `oversize-blocks`). */
  def roundDirs(sub: String): List[Path] = j05.toList.flatMap { run =>
    if (!Files.isDirectory(run)) Nil
    else {
      val s = Files.list(run)
      try
        s.iterator()
          .asScala
          .filter(p => p.getFileName.toString.startsWith("round="))
          .toList
          .sortBy(_.getFileName.toString)
          .map(_.resolve(sub))
          .filter(Files.exists(_))
      finally s.close()
    }
  }
}

object Chain {

  /** The single run directory (a `run=` directory in a `snapshot=` directory) below the job
    * directory whose name starts with `jobPrefix`, or None when the job is absent. Several runs are
    * an error (name the run explicitly instead).
    */
  private def runDir(root: Path, jobPrefix: String): Either[String, Option[Path]] = {
    val jobs =
      if (!Files.isDirectory(root)) Nil
      else {
        val s = Files.list(root)
        try s.iterator().asScala.filter(_.getFileName.toString.startsWith(jobPrefix)).toList
        finally s.close()
      }
    val runs = jobs.flatMap { job =>
      val snaps = Files.list(job)
      try
        snaps
          .iterator()
          .asScala
          .filter(_.getFileName.toString.startsWith("snapshot="))
          .toList
          .flatMap { snap =>
            val rs = Files.list(snap)
            try rs.iterator().asScala.filter(_.getFileName.toString.startsWith("run=")).toList
            finally rs.close()
          }
      finally snaps.close()
    }
    runs match {
      case Nil      => Right(None)
      case r :: Nil => Right(Some(r))
      case many     =>
        Left(
          "several runs for " + jobPrefix + " below " + root + ": " +
            many.map(_.toString).sorted.mkString(", ") + "; name one with an explicit option"
        )
    }
  }

  /** Finds the jobs of a chain root such as `modules/hadoop/target/tier-chain/run-F1`. */
  def discover(root: Path): Either[String, Chain] =
    for {
      j01 <- runDir(root, "j01-")
      j02 <- runDir(root, "j02-")
      j04 <- runDir(root, "j04-")
      j05 <- runDir(root, "j05-")
      j06 <- runDir(root, "j06-")
      j07 <- runDir(root, "j07-")
    } yield Chain(j01.toList, j02.toList, j04, j05, j06, j07)
}
