# Phase 06 — Human gate (2026-11-20)

**Decision: ACCEPTED.** Phase 6 (Spark analytics, jobs 1 to 11) passes the gate after repair-01 and repair-02, with the dispositions below. The decisions are P6-01 to P6-17 in `decisions.md`. The accepted commit is stated at the end of this file and in `commit.txt`.

## What is accepted
- **Code:**
  - `modules/spark/**` (Scala 2.12.18, Spark 3.5.8, GraphX Provided);
  - the `scholarchain.spark` configuration keys in `modules/core`;
  - the build entries in `build.sbt` and `project/Dependencies.scala`.
- **Final gate:**
  - `sbt check` exit 0 in 868 s, with totals 183, 212, 57, 296, 201 and 191, 0 failures, and the test marker updated (`logs/phase-06-repair-02-validation.log`);
  - every fixture value hand-checked by the reviewer in three rounds.
- **Real-data evidence (local, the tier-main Hadoop and ER outputs):**
  - r1 = r2 in 32 of 32 tables, which shows determinism (`w3-results/`).
  - r4, the accepted run (`r4-results/`), has run ID `sc-run:v1:08187dc4…8231` and metric version `spark-metrics-v1`. All 33 invariants are 0. It equals r3 in 30 of 32 tables and differs only in the oversize labels and the summaries that state them.
  - Real-data figures:

    | Measure | Value |
    |---|---|
    | Researchers | 241,088, of which 51,427 unresolved |
    | Coauthor edges in window `all` | 1.27M |
    | Largest component | 88% of researchers |
    | Effective diameter | 7, from 64 sampled sources |
    | Communities, scope `resolved` | 25,763 (`all`), 17,478 (2023), 19,817 (2024) |
    | Researchers touched by the benchmark pairs | 53, from a pool of 64 |

- This is local evidence. The EMR run stays deferred, as S11 planned, to Phase 13 (instructor conditions A1 and A2).

## Dispositions
**Wave-4 review (`review-report.md`):**
- **Finding 1:** deferred to Phase 7 L6. This is a **known defect**: the coauthor edge file has a list-valued `supportingWorkIds`, which Neptune's bulk loader rejects. Nothing is loaded before Phase 7 fixes it.
- **Fixed:** findings 2, 3, 4, 5, 6, 8, 9, 10, 11, 12 and 13.
- **Recorded:** finding 7 is a stated limit in the README; finding 14 is a process note (P6-09); finding 15 is corrected in P6-07.

**Repair-01 review:** N1 to N4 are fixed, and the N5 rule was met in repair-02.

**Repair-02 review (`review-report-repair-02.md`):**
- **F1, accepted. r3 and r4 share a run ID and metric version.** The run ID hashes inputs, configuration and version labels, not code. The r3 code was never committed. `spark-metrics-v1` is defined as the metric code accepted here, which produced r4.
  - The oversize values in `r3-results/` are pre-release and superseded; they are kept as a record and are not cited anywhere.
  - Nothing has been loaded into any store under this run ID, so no loader can confuse the two.
  - **Rule from this commit on:** any change to a metric definition bumps `SparkVersions.Metric`, with a test that the run ID changes. This rule is carried into Phase 7.
  - The manifests record HEAD (`eba7e8b`), not the working tree. So the Phase 13 AWS runs start only from a clean, committed tree.
- **F2, accepted and disclosed here.** Under the per-source rule of P6-13, 68 singletons in window `all` and 71 in window `2024` have no coauthor but are not labelled all-oversize, because a version under the cap or without authors was merged with one over the cap. The split of singletons in P6-03 is therefore a lower bound.
- **F3, corrected here.** The N1 invariant *can* reveal a cap mismatch between Spark and J08; it does not always. The README sentence that says otherwise is fixed by spark-engineer in Phase 7.
- **F4, accepted.** The test covers `start` and `openSession`, not `main` itself, which is a three-line composition of the two.
- **F5, accepted as a limit.** A source work that has author-papers rows but no surviving J09 `works` row is ignored by the label. It was not seen on this data. If it is fixed later, the fix bumps the metric version.

## Process and environment
- Recorded deviations (P6-09): one `sed -i`, stopping a process the agent itself started, and a background loop left running in repair-01. Agents now list and stop their background tasks (P6-14).
- sbt needs `XDG_RUNTIME_DIR` inside the agent sandbox only (P6-11).
- The Phase 12 commit landed during wave 3 and touched no Phase 6 file.
- On 2026-11-20 the human appended an accepted-commit line to the `human-gate.md` files of phases 00 to 05 and 12, matching each `commit.txt`. These records were already accepted; only the hash line was added. That is the change the orchestrator saw in `git status`.
- Cleanup (P6-17): the human deletes the run checkpoints. After this commit, `w3-r1/`, `w3-r2/` and `w3-r3/` can go, because their evidence is archived. `w3-r4/out` stays as Phase 7's input.

**Accepted commit (as recorded in commit.txt):** fd6cd14d71faccc50d58b6e2923a3edea649f083
