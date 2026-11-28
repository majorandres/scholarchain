STATUS: COMPLETE
OWNER: spark-engineer
WORK ORDER: Phase 15 read-only question on semantic-unit caps, the B/A overlap, and the paper-abstract text. No files changed, and no sbt or AWS commands run. Everything below comes from reading the code and config.

**1. Caps per document type**
- Yes, the export caps every type.
  - Config key: `scholarchain.spark.summarySplit`, with default `{ researcher = 4000, community = 500, path = 500, work = 4000, topicInstitution = 1000 }` (`modules/core/src/main/resources/scholarchain-defaults.conf:204`).
  - Env overrides: `SCHOLARCHAIN_SPARK_SUMMARIES_RESEARCHER`, `_COMMUNITY`, `_PATH`, `_WORK` and `_TOPIC_INSTITUTION` (`modules/core/src/main/resources/scholarchain.conf:163-167`).
  - Sum limit: `maxSemanticSummaries = 10000` (`scholarchain-defaults.conf:202`). It is the S3 Vectors maximum (A5).
  - The caps are read in `ExportJob.scala:562-566` and applied with `.limit(...)`.
- Documentation: the `SemanticUnits` scaladoc describes the split and each selection rule (`modules/spark/src/main/scala/org/scholarchain/spark/SemanticUnits.scala:70-108`). The defaults file marks the split as "Phase 7 (A5, L9)" (`scholarchain-defaults.conf:203`). `ExportJob.scala:574` says "one file per document type: at most `split` lines". I did not check the spark README.
- Selection is deterministic. All five types use the widest window (`all`) and an `orderBy` followed by `limit`, with a node or work ID as the tie-break:

| Type | Cap | Selection key | Code |
|---|---|---|---|
| researcher-profile | 4000 | `weightedDegree` (W_r) descending, then `nodeId` | `SemanticUnits.scala:204-213` |
| collaboration-community | 500 | most members, ties by smaller community ID | doc `:94-95`, `:359-360` |
| paper-abstract | 4000 | `selectedAuthors` descending, then `workNodeId` | `:446-457` |
| collaboration-path | 500 | `hopDistance` descending, then `nodeA`, `nodeB`; found paths only | `:527-534` |
| topic-institution-summary | 1000 | topic and institution rankings interleaved by rank, then `kind` descending, then `entityId` | `:621-643` |

- Why the counts in A are 4,000 / 1,000 / 500 / 50:
  - researcher (4,000), topic-institution (1,000) and community (500) all hit their caps.
  - paper units hit the 4,000 cap, so A had more than 4,000 candidate works, which is expected from 10,000 works.
  - Path is 50, not 500. The path pool comes from job 5's benchmark pairs, and `benchmark.pairCount = 50` (`scholarchain-defaults.conf:212`). The path cap of 500 was therefore not reached. I did not trace the path job to confirm this is the only limit, but 50 matches `pairCount`.
- File order: `ExportJob.scala:570-577` writes each type as one shard. `ExportIo.scala:171-196` sorts lines in byte order by the first column. That column is the vector key `<documentType>:<entityId>:<window>` (`SemanticUnits.scala:54-63`).
  - So the file order is by `workId` bytes, not by selection rank.
  - A's "first 2,000 lines" are therefore the 2,000 smallest work IDs among A's 4,000 selected works. They are not the top-ranked works.

**2. Overlap between B's 4,000 paper units and A's**
- The selection depends on the slice. It is not independent of it.
  - It picks the top 4,000 researchers by W_r (`selectResearchers`, `:204-213`).
  - It then picks the 4,000 works with the most of those researchers as authors (`paperUnits`, `:446-457`).
  - In B, the 56,345-work graph changes both W_r and the researcher set, so the researchers and works differ from A's.
- I can't give a number from the code alone. These factors set the overlap:
  - A work can appear in both sets only if it is in A's 10,000-work slice and is among the top 4,000 by selected-author count in B.
  - B's top-4,000 researchers are probably higher-degree than A's.
  - A's 10,000 works are about 18% of B's 56,345, so a work that reaches B's top 4,000 lies in A's slice with roughly that probability if the slice is a random sample.
  - That points to a small to moderate overlap, perhaps hundreds of works. This is a rough guess. I did not compute it or measure it.
- The overlap should be measured from the two exported `paper-abstract.jsonl` files by intersecting their `entityId` sets.
- A embedded the first 2,000 lines in byte order of the key, so A's embedded set is also not rank-based.
- The 3,000-new-papers assumption for B is probably safe for the 4,000 cap, because at most 1,000 of B's 4,000 units could overlap A's embedded 2,000, and the real overlap is likely smaller. This is an inference. Please measure it.

**3. Abstract text in the dblp-only profile**
- "No abstract" is expected in every profile, not only dblp-only.
  - Spark: the doc says "The Phase 6 data holds no abstract text, so the fields are the title, venue, team size, authors and topics; the document type keeps the index name" (`SemanticUnits.scala:96-98`).
  - Rendering (rag-engineer's `modules/rag/src/main/scala/org/scholarchain/rag/Templates.scala:236-306`): `PaperTemplate` is `paper-abstract@1`, "a COMPACT PAPER SUMMARY, not an abstract".
    - Fields rendered: title (required), year, `venueName`, `workType`, authors (up to 8, in position order), topics (up to 5), `teamSize`, `sourceDatasets` and the `yearConflict` note.
    - The text always contains "This is a compact summary (title, venue, year, topics, authors). No abstract text is stored." (`Templates.scala:304`).
    - A unit with no title fails with "missing title" (`:249`).
  - The same point is made in the doc at `Templates.scala:238` ("The pipeline stores no licensed abstract text") and in `Chunker.scala:12`.

ASSUMPTIONS: The vector key is `<documentType>:<entityId>:<window>`. The `entityId` for papers is the work ID. The file's line order is byte order of that key. I did not read the exported files.
RISKS: The overlap in item 2 is a rough guess from the code, not a measurement. Plans that assume A's embedded set is "the top 2,000 papers" are wrong, because the embedded set is the smallest 2,000 work IDs.
MANUAL ACTION REQUIRED: none. If you want a measured overlap, intersect the `entityId` values of A's and B's `paper-abstract.jsonl`.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Orchestrator decision on the window-2 plan, after comparing A's and B's paper-unit IDs.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: read-only grep and sed on the repository files cited above.
TEST RESULTS: not run
VALIDATION RESULTS: not applicable (read-only)

Graph and metric counts: from the question only, not recomputed (A: run window `all`, units 4000 / 4000 / 1000 / 500 / 50, total 9,550). I did not check the run ID.
Partitioning and shuffle: each document type is written as one shard (`parts = 1`, `ExportJob.scala:574-577`). The shard is held in one task's memory and sorted in byte order (`ExportIo.scala:166-196`). The unit lines for each type are bounded by the cap.
Output paths: `<runRoot>/<ExportDir>/semantic-units/<documentType>.jsonl` (`ExportJob.scala:573`).

---
Orchestrator notes (not part of the agent's report):
- Correction to item 2's last bullet: the overlap of B's 4,000 paper units with A's 2,000 embedded can be up to 2,000,
  not "at most 1,000". The window-2 condition is: B reaches 3,000 new papers only if that overlap is at most 1,000
  (4,000 - 3,000), and also after rejects. The agent's estimate (a few hundred) suggests it holds; it must be measured
  after B's export: intersect the entityIds of B's paper-abstract.jsonl with A's first 2,000 lines (byte order), before
  B's embed, and the result goes into decisions.md (the human's condition, "B yields up to 3,000 papers A did NOT
  embed").
- For the report: A's embedded papers are the 2,000 smallest work IDs among A's 4,000 selected units (file order is
  byte order of the vector key), not the top-ranked ones; "paper-abstract" units carry no abstract text by design in
  every profile (Templates.scala:236-306; no licensed abstract text is stored).
- Path units: 50 = benchmark.pairCount, not the 500 cap.
