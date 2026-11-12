package org.scholarchain.hadoop

import org.scholarchain.core.SourceType

/** Snapshot labels of the extract jobs (P4-3). Every record's `provenance.snapshot` is the label of
  * the input it came from, verbatim from `datasets/dataset-manifest.yaml`. A run refuses when an
  * input has no label; it never falls back to the run's snapshot.
  *
  * The labels themselves are data of the manifest and of the run command (`run-local-chain.sh` and
  * the README list them); no label is written in this module.
  */
object SnapshotLabels {

  /** J02: every source that has input needs its own label (`--snapshot-<source>`). */
  def missingForSources(params: JobParams, withInput: Iterable[SourceType]): List[String] =
    withInput.toList
      .sortBy(_.wire)
      .filter(s => params.sourceSnapshots.get(s.wire).forall(_.trim.isEmpty))
      .map(s =>
        "no snapshot label for the input of source " + s.wire + " (give --snapshot-" + s.wire + ")"
      )

  /** J02: throws IllegalArgumentException, naming each source without a label. */
  def requireForSources(params: JobParams, withInput: Iterable[SourceType]): Unit = {
    val missing = missingForSources(params, withInput)
    if (missing.nonEmpty) throw new IllegalArgumentException(missing.mkString("; "))
  }

  /** J01: one label per input, in input order (P4-23). With one input, `labels` is that input's
    * label; with none, the label of the `dblp` source in the parameters (`--snapshot-dblp`)
    * applies, and with none of those the run is refused. With more than one input, every input
    * needs its own label: one label for several inputs, `--snapshot-dblp` for several inputs, or
    * any other count is refused, because one label on two datasets is a wrong provenance. There is
    * no fallback to the run's snapshot, for a command-line run or a programmatic one (P4-3).
    */
  def forDblpInputs(
      params: JobParams,
      inputs: Seq[String],
      labels: Seq[String]
  ): Either[String, List[String]] = {
    val perInput: Either[String, List[String]] =
      if (labels.size == inputs.size) Right(labels.toList)
      else if (inputs.size > 1 && labels.isEmpty)
        Left(
          s"no snapshot label for the ${inputs.size} DBLP inputs: give --input-snapshots with one " +
            "label per --input; --snapshot-dblp is one label and is refused with more than one input"
        )
      else if (inputs.size > 1)
        Left(
          s"${inputs.size} inputs but ${labels.size} snapshot labels: every input needs its own label"
        )
      else if (labels.isEmpty)
        params.sourceSnapshots.get(SourceType.Dblp.wire) match {
          case Some(l) => Right(List(l))
          case None    =>
            Left(
              "no snapshot label for the DBLP input (give --input-snapshots, one label per --input)"
            )
        }
      else Left(s"${inputs.size} inputs but ${labels.size} snapshot labels")
    perInput.flatMap { ls =>
      ls.zip(inputs).collectFirst {
        case (l, in) if l.trim.isEmpty => "empty snapshot label for input " + in
      } match {
        case Some(err) => Left(err)
        case None      => Right(ls)
      }
    }
  }
}
