STATUS: BLOCKED-ON (core work COMPLETE; `sbt check` could not be observed to pass because test-engineer's unformatted files in tests/** fail the integrationTests format check; see VALIDATION RESULTS)
OWNER: domain-engineer
WORK ORDER: Phase 4, wave 1, repair-01. Core contract for hadoop wave 2. The five items are the path-safe run segment, mention-level teams and author-paper records, exact-identifier records, work-level match candidates, and J09 source-field carriers.

FILES CREATED (all under /home/majorandres/scholarchain/modules/core/; lines, sha256):
- src/main/scala/org/scholarchain/core/HandoffRecords.scala, 386, 1a4e4ccaf8ee64ce7158ea890814de93c477f0173dee9f2a08bc1b828379cdbc
- src/test/resources/wire/AffiliationLink.json, 14, d2ee66a07a4a1923336f4de16f0aa5b0199f855a5aa35effaf53b884b03d85bd
- src/test/resources/wire/AffiliationLinkResearcher.json, 14, 9b2934585205bfeb851ca319d50a0b237d5d09e6448e0e33f760e2be189c9a70
- src/test/resources/wire/AuthorPaperRecord.json, 18, 4eddc791acf03f2b19be8e0c9797ba92871be62ae2065201952c852f84249005
- src/test/resources/wire/ExactIdentifierGroup.json, 30, a2db922035b3884fe7ddc43ba2b0862778c7c7513e449b883f6682e435bac58b
- src/test/resources/wire/ExactIdentifierGroupConflict.json, 31, deaf180d5b8f78be02c18b072bb31b063fe2ab224509cf2fbe852964664c3eac
- src/test/resources/wire/IdentifierIndexEntry.json, 19, 66d92bad56590a203f38b75894d76ccef6b7512e473a28dddb0cf46ca58972c4
- src/test/resources/wire/MatchCandidateWork.json, 18, 8a17fbbc23ee408c61d28e71c82669f37c9f9628293aed1b19e8aa919eef4170
- src/test/resources/wire/MentionTeam.json, 27, ae0f59f0cdff7c2b9403c8dcc3cb51d4db577b38bfafd39de848d08910040e0d
- src/test/resources/wire/OversizeGroupMember.json, 14, f6bfc8c22b8bcdc1b949969b328e25566523b95a636be96034466e07174766a9
- src/test/resources/wire/SourceRecordDetails.json, 23, a6160e104ae2b01924d9ca890f2290793ba5aeb565e9bfba63772003b4bed245
- src/test/resources/wire/WorkLink.json, 14, 2432a836cb676def77a475f5e0b5745df8e4b8b7c5fb31b00387cc992404dad3
- src/test/resources/wire/WorkTopicLink.json, 14, 431ea1836bf190099491e093378c1346236aaa3dd930505481dae791b1479adf

FILES MODIFIED (tracked; all under modules/core/):
- src/main/scala/org/scholarchain/core/Configuration.scala
- src/main/scala/org/scholarchain/core/Enums.scala
- src/main/scala/org/scholarchain/core/StableIds.scala (only the `Ids` object)
- src/main/scala/org/scholarchain/core/Validation.scala
- src/main/scala/org/scholarchain/core/Records.scala
- src/test/scala/org/scholarchain/core/Samples.scala
- src/test/scala/org/scholarchain/core/ConfigSpec.scala
- src/test/scala/org/scholarchain/core/ValidationSpec.scala
- src/test/scala/org/scholarchain/core/WireContractSpec.scala

Caveat on the diff: the working tree still holds uncommitted wave-0 and wave-0-repair-01 changes in these same files. A plain `git diff` therefore shows those too. The hunks below are only this repair's. No existing frozen wire example was changed, and no stable ID formula was changed.

COMMANDS RUN (all observed):
- `sbt core/scalafmt core/Test/scalafmt "core/testOnly ...WireContractSpec"`. Run 1: 12 failures, all "missing wire/X.json". I took each file's content from the printed "Current output" and wrote the 12 files with Write.
- `sbt core/scalafmt core/Test/scalafmt core/test`.
- `sbt "+core/test" hadoop/Test/compile entityResolutionKeys/Test/compile`.
- `sbt sparkAnalytics/test`. This compiles and runs core's sources and tests under Scala 2.12.18.
- `sbt check`, 3 times plus an 8-try background retry loop. Every try failed at `integrationTests / Test / scalafmtCheck`.
- `sbt core/scalafmtCheck core/Test/scalafmtCheck hadoop/Test/compile hadoop/test entityResolutionKeys/test sparkAnalytics/test integrationTests/test`.
- `sbt "integrationTests/testOnly org.scholarchain.tests.SplitBoundarySpec"`.
- Read-only: git diff --stat, git status, wc, sha256sum.

DEVIATIONS (shell or sbt writes, by rule):
1. sbt's `core/scalafmt` and `core/Test/scalafmt` rewrote my own core files (accepted).
2. The `sbt check` retry loop wrote its output to `check-try.log` in the scratchpad and used `sleep`. No repository file was written through the shell.

TEST RESULTS (observed):
- core: 142 passed, 0 failed, on Scala 3.3.9 and on Scala 2.12.18 (via `sparkAnalytics/test`).
  - By suite: ConfigSpec 23 (was 20), ValidationSpec 47 (was 38), WireContractSpec 41 (was 29), StableIdSpec 31.
  - Before this repair: 118 in total.
- hadoop: 82 passed, 0 failed. It compiles unchanged against the new core, and its `pathSafe` shim still works.
- entityResolutionKeys: 54 passed.
- sparkAnalytics: only core's 142 tests ran there.
- core scalafmtCheck and Test/scalafmtCheck: success.
- integrationTests (test-engineer's in-progress tree): 109 run, 102 passed, 7 failed, all in `SplitBoundarySpec`.
  - I reran that spec alone: 11 passed, 3 failed. The failures were ADV-7.06 (a result mismatch) and ADV-7.09 bzip2 (`j01-dblp-extract failed: NA`, a J01 job failure).
  - These involve J01 and bzip2 splits, which do not touch the run segment or the changed records.
  - I did not prove they are independent of my change. The failure count changed between my two runs (7, then 3), which suggests the tree is in flux. Please route them to test-engineer to confirm.
- "Tests fail before the change":
  - The new Samples, WireContractSpec and ValidationSpec code references records that did not exist, so it cannot compile without the change.
  - The first WireContractSpec run, with the records but no JSON files, failed 12 of 41.
  - The ConfigSpec run-segment tests and the work-candidate and work-decision acceptance tests would fail on the old behavior. Old `jobOutputPath` kept `:`, and the old `MatchCandidate` and `MatchDecision` rejected work IDs.
  - I did not run the old code to see them fail.

VALIDATION RESULTS:
- `sbt check` was NOT observed to pass.
  - Every attempt failed with `[error] scalafmt: N files must be formatted (/home/majorandres/scholarchain/tests)` at `integrationTests / Test / scalafmtCheck`.
  - N grew from 2 to 8 during my retries (about 12 minutes), as test-engineer added files. I must not touch `tests/**`.
  - Everything else I ran passed, except the SplitBoundarySpec failures above.
  - The `.claude/.last-test-run` marker was not updated by me.
  - Next step: after test-engineer formats `tests/`, the orchestrator reruns `sbt check`.

ASSUMPTIONS:
- Schema version stays 1 for every changed and new record, per the P3-1 reasoning. No producer of any of them is committed or consumed yet.
  - Hadoop-local copies exist but are not core.
  - `MatchCandidate` and `MatchDecision` only widen what they accept (work IDs); they tighten one rule (same kind, below).
- Group members and entries use the `EntityKind` enum. Its wire strings are WORK, MENTION and RESEARCHER, identical to hadoop's strings, so the JSON is unchanged.
- `ExactIdentifierGroup.sourceDatasets` is typed `List[SourceType]`. It is wire-identical to hadoop's list of source wire strings.
- Mention team positions must strictly increase, not be contiguous 0..n-1, in case a blank author name is skipped upstream.
- `AuthorPaperRecord.position` is not capped by `teamSize`, for the same reason.

RISKS:
- MatchCandidate and MatchDecision now require both endpoints to be the same kind.
  - Previously a mention against a researcher was accepted. It is now rejected, as the order required.
  - No existing frozen example or test used a mixed pair. The same rule is applied to `MatchDecision`, so Phase 5 decisions on work candidates validate.
- `jobOutputPath` now throws `IllegalArgumentException` for a run ID that is not a valid `sc-run:v1:<64 hex>` ID or an already-safe segment. The old test used the invalid `sc-run:v1:abc`, so I changed that test (listed below).
- J04 group validation is strict: at least two members, sorted and distinct by (kind, ID), consistent `truncated`/`memberCount`, non-empty and distinct `sourceDatasets`. Hadoop wave 2 may find edge cases when it switches types.
- `SourceRecordDetails` rejects any field name containing `abstract` or `raw_affiliation` (case-insensitive). Hadoop's current key names, such as `primary_source:*`, are fine. If J02 puts a key like `crossref:abstract` in details, the record is now rejected, as intended.
- The hadoop-local copies still exist. Until wave 2 removes them there are two wire-identical definitions with the same names in different packages.
- Wire examples fixed in `src/test/resources/wire/` are listed under FILES CREATED. They are new, not edits to frozen ones.

MANUAL ACTION REQUIRED:
- test-engineer must format `tests/**` (`sbt fmt`) so `sbt check` can pass.
- Then rerun `sbt check`. Also route the SplitBoundarySpec failures to test-engineer or hadoop-engineer.

BLOCKED-ON OWNER: test-engineer (not a core defect)
BLOCKED-ON EVIDENCE: `[error] (integrationTests / Test / scalafmtCheck) scalafmt: 8 files must be formatted (/home/majorandres/scholarchain/tests)`, repeating on every `sbt check` try from 10:08 to 10:21. No hadoop compile errors, so nothing is blocked on hadoop-engineer.
NEXT GATE: orchestrator reruns `sbt check` once `tests/**` is formatted. Then hadoop wave 2 switches to the core types below, and code-reviewer reviews.

## Diff of this repair's changes to tracked core files

Configuration.scala, in `object HadoopConfig` (replaces the old `jobOutputPath` body):
```scala
+  private val RunSegmentRe = "^sc-run-v1-[0-9a-f]{64}$"
+
+  /** Hadoop- and S3A-safe path segment of a run ID. ... every `:` becomes `-` ... Accepts a valid run
+    * ID or a segment this function already produced (idempotent); throws IllegalArgumentException
+    * for anything else. */
+  def runSegment(runId: String): String =
+    if (runId != null && Ids.isRunId(runId)) runId.replace(':', '-')
+    else if (runId != null && runId.matches(RunSegmentRe)) runId
+    else throw new IllegalArgumentException("not a run ID or run segment: " + runId)
+
+  /** Inverse of runSegment: the run ID of a segment, or None. */
+  def runIdFromSegment(segment: String): Option[String] =
+    if (segment != null && segment.matches(RunSegmentRe))
+      Some("sc-run:v1:" + segment.substring("sc-run-v1-".length))
+    else None
+
   def jobOutputPath(base: String, job: String, snapshot: String, runId: String): String =
     base.reverse.dropWhile(_ == '/').reverse + "/" + job + "/snapshot=" + snapshot + "/run=" +
-      runId + "/"
+      runSegment(runId) + "/"
```

Enums.scala:
```scala
+sealed trait EntityKind extends WireValue
+object EntityKind extends WireEnum[EntityKind]("EntityKind") {
+  case object WorkEntity extends EntityKind { val wire = "WORK" }
+  case object MentionEntity extends EntityKind { val wire = "MENTION" }
+  case object ResearcherEntity extends EntityKind { val wire = "RESEARCHER" }
+  protected def members: List[EntityKind] = List(WorkEntity, MentionEntity, ResearcherEntity)
+}
```

StableIds.scala, in `object Ids`:
```scala
+  def entityKindOf(id: String): Option[EntityKind] =   // mention, then work, then researcher; ID spaces are disjoint
+    if (id == null) None
+    else if (isMentionId(id)) Some(EntityKind.MentionEntity)
+    else if (isWorkId(id)) Some(EntityKind.WorkEntity)
+    else if (isResearcherId(id)) Some(EntityKind.ResearcherEntity)
+    else None
+  def isEntityId(kind: EntityKind, id: String): Boolean = entityKindOf(id).contains(kind)
+  val IdentifierNamespaces: List[String] = List("dblp", "doi", "openalex", "orcid")
```

Validation.scala, in `object Checks`:
```scala
+  def sameKind(nameA: String, a: String, nameB: String, b: String): List[String] =
+    (Ids.entityKindOf(a), Ids.entityKindOf(b)) match {
+      case (Some(x), Some(y)) if x != y =>
+        List(nameA + " and " + nameB + " must be the same entity kind, got " + x.wire + " and " + y.wire)
+      case _ => Nil
+    }
```

Records.scala. MatchCandidate and MatchDecision share the same two changes:
```scala
-  private def endpoint(id: String): Boolean = Ids.isMentionId(id) || Ids.isResearcherId(id)
+  private def endpoint(id: String): Boolean = Ids.entityKindOf(id).isDefined
...
       Checks.idCheck("rightId", r.rightId, endpoint),
+      Checks.sameKind("leftId", r.leftId, "rightId", r.rightId),
       Checks.pair("leftId", r.leftId, "rightId", r.rightId),
```
The MatchCandidate scaladoc now says both endpoints are two mentions, two researchers or two works.

Tests:
- ConfigSpec.
  - The existing test "hadoop output base is derived..." no longer expects `run=sc-run:v1:abc/`. It now builds the path from `Samples.RunId` and expects `run=sc-run-v1-<hex>/`.
  - Three tests are new: the segment has no `:` and is injective over 200 distinct run IDs, it round-trips through `runIdFromSegment`, and it is idempotent; it rejects malformed run IDs and segments; a job output path component contains no `:`.
- ValidationSpec: 9 new tests. They cover:
  - sample validity, provenance and schema version for each new record;
  - team order, positions, size and duplicates;
  - author-paper records;
  - index entries for works and people;
  - an unknown entity kind on the wire;
  - group sorting, counts, truncation and conflict marking;
  - work-pair candidates and decisions, with mixed-kind, self-pair and order rejections;
  - the abstract and raw-affiliation privacy rule;
  - topic, affiliation and link ID checks.
- WireContractSpec: 12 new frozen examples, plus an `EntityKind` wire-string freeze.
- Samples: the new sample values (`workCandidate`, `mentionTeam`, `authorPaper`, `indexEntry`, `exactMatch`, `exactConflict`, `oversizeMember`, `details`, `workTopic`, `affiliation`, `researcherAffiliation`, `workLink`).

## Core contract for hadoop wave 2

All new records are in `org.scholarchain.core` (HandoffRecords.scala). Each has schemaVersion 1, an implicit `ReadWriter` and an implicit `Validator`, and carries provenance. Use `Wire.read` or the validator on read. They are written with the same uPickle encoding as hadoop's local ones. Drop the `HadoopSchema.Version` value and use `SchemaVersions.Records`. In every case below, fields not listed as different are unchanged in name and type.

1. Run segment
   - Call `HadoopConfig.jobOutputPath(base, job, snapshot, runId)` with the real run ID `sc-run:v1:<hex>`. It now produces `.../run=sc-run-v1-<hex>/`.
   - Remove `JobParams.pathSafe` and the shim in `JobParams.outputPath`. Until then it keeps working, because `runSegment` accepts an already-safe segment.
   - `HadoopConfig.runSegment(runId)` gives the segment. `HadoopConfig.runIdFromSegment(seg)` returns `Option[run ID]`. Spark can use it when it lists run directories.
   - Provenance run IDs are unchanged.

2. `MentionTeam` replaces hadoop's `MentionTeam`; `TeamMember` replaces `TeamMember`.
   - `MentionTeam` has the same fields: schemaVersion, workId, year, teamSize, oversize, members, provenance.
   - `TeamMember` has the same fields: position, mentionId, rawName.
   - The validator checks:
     - workId is a work ID;
     - teamSize equals the number of members;
     - positions strictly increase (author order);
     - mention IDs are distinct;
     - each member has a valid mention ID and a non-empty rawName.
   - An empty team (teamSize 0) is valid.
   - The relationship to `PublicationTeam` is unchanged. That one holds sorted researcher IDs after resolution, and `MentionTeam` is the mention-level team before it.

3. `AuthorPaperRecord` replaces hadoop's `AuthorPaperRecord`.
   - Same fields: mentionId, workId, position, teamSize, year, venueId, normalizedName, provenance.
   - It is the mention-level counterpart of `AuthorshipRecord`.
   - Validated: mentionId, workId, position >= 0, teamSize > 0, venueId when present, and a non-empty normalizedName.

4. `IdentifierIndexEntry` replaces hadoop's `IdentifierIndexEntry`.
   - Field change: `entityKind` is `EntityKind` (it was a String). Wire values WORK, MENTION and RESEARCHER are identical.
   - Same fields otherwise: identifierKey, namespace, entityId, entityExternalIds, provenance.
   - Validated:
     - `namespace` is one of dblp, doi, openalex, orcid, and the key is `<namespace>:<value>`;
     - the entityId matches its kind;
     - `entityExternalIds` are work IDs for a WORK and researcher IDs for a MENTION or RESEARCHER.
   - This one shape holds work-to-work links (a DOI shared by DBLP, OpenAlex and Crossref works) and mention or researcher links (ORCID, dblp homepage key).

5. `ExactIdentifierGroup` and `GroupMember` replace hadoop's `ExactIdentifierGroup` and `GroupMember`.
   - Field changes:
     - `GroupMember.entityKind` is `EntityKind`;
     - `sourceDatasets` is `List[SourceType]`;
     - there is a new helper `def isConflict: Boolean = conflictNamespaces.nonEmpty`, which is not a wire field.
   - Same fields otherwise: identifierKey, namespace, members, memberCount, truncated, conflictNamespaces, provenance.
   - Write a group to `exact-conflicts/` exactly when `isConflict`.
   - A conflict group is evidence of a clash and must never be merged, per the CLAUDE.md rule on conflicting authoritative IDs.
   - Validated:
     - at least two members, distinct and sorted by byte order of (kind wire, U+0000, ID);
     - `memberCount >= members.size`, and `truncated` is true exactly when `memberCount > members.size`;
     - `sourceDatasets` non-empty and distinct;
     - `conflictNamespaces` sorted, distinct and known.
   - Hadoop emits `members.map(_.provenance.sourceDataset.wire).distinct.sorted`. Use the SourceType values instead.

6. `OversizeGroupMember` replaces hadoop's `OversizeGroupMember`.
   - Same fields, with `entityKind` as `EntityKind`.
   - Validated: non-empty identifierKey and an entityId of its kind.

7. `SourceRecordDetails` replaces hadoop's `SourceRecordDetails`.
   - Identical fields: recordKey, recordType, mdate, publtype, fields, provenance.
   - Core now rejects any field name containing `abstract` or `raw_affiliation`, case-insensitive. This is the Phase 3 privacy rule from the dataset manifest: no abstracts and no raw affiliation strings in anything committed or bound for S3.
   - **What is carried.** Source fields that are not entities or typed links, such as pages, volume, publisher, ee text, ISSN and counts.
   - **What is not carried.** Abstracts. They stay only in the gitignored local cache.

8. New typed records for J09's Spark export. Topic, Institution and Venue are reused as they are.
   - `WorkTopicLink(workId, topicId, score: Option[Double])`: the topicId is `openalex:T...` or `sc-topic`, and the `Topic` record carries the label.
   - `AffiliationLink(subjectId, workId: Option[String], institutionId)`:
     - the subject is a mention ID (and then `workId` is required) or a researcher ID (and then `workId` must be absent, for example an ORCID affiliation);
     - the institutionId is `openalex:I...` or `sc-institution`, and the `Institution` record carries the name and country;
     - Crossref and ORCID affiliation names become `StableIds.institutionId(name)` plus an `Institution` record.
   - `WorkLink(workId, linkType, value)`:
     - `linkType` is a lower-case token such as `ee`, `url` or `crossref`; new tokens need no schema change;
     - work identifiers such as DOI and OpenAlex ID stay in `WorkRecord.externalIds`.
   - Author identifiers are already in `AuthorMention.externalIds`.
   - Abstracts are not carried; see item 7.

9. MatchCandidate and MatchDecision
   - Endpoints may now be mention IDs, researcher IDs or work IDs.
   - Both endpoints must be the same kind, otherwise the validator reports "must be the same entity kind".
   - The canonical byte-order and no-self-pair rules are unchanged.
   - For J06 work blocking, use `StableIds.matchCandidateId(left, right, blockingKey)` with work IDs as the endpoints. A frozen example is `MatchCandidateWork.json`.

## Stable ID formulas
No change. Mention ID, work ID, researcher ID, venue/institution/topic IDs, edge ID, match candidate ID and match decision ID are all as before. The only pair rule now is "same entity kind", enforced by `Checks.sameKind`. The canonical pair rule is unchanged: both IDs in UTF-8 byte order, `leftId < rightId`, no self-pair.

## Configuration keys
No keys added or changed. `hadoop.maxTeamSize` and `hadoop.maxBlockSize` are now referenced in the scaladoc of `MentionTeam.oversize` and `OversizeGroupMember`. The only config behavior change is the run segment in `HadoopConfig.jobOutputPath`.
