STATUS: COMPLETE
OWNER: entity-resolution-engineer
WORK ORDER: Phase 4 read-and-answer. Review hadoop-engineer's J05/J06 assumptions against the entityResolutionKeys contract. Make no file changes.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: Read and grep only (no writes, no sbt, no network, no AWS). Files read:
- modules/hadoop/src/main/scala/org/scholarchain/hadoop/CandidateJoinJob.scala (whole file)
- modules/hadoop/src/main/scala/org/scholarchain/hadoop/BlockingJobs.scala (lines 28-410)
- modules/hadoop/src/main/scala/org/scholarchain/hadoop/HadoopRecords.scala (BlockMember)
- modules/hadoop/README.md (grep of lines 121, 176, 181, 214, 253)
- modules/entity-resolution/keys/README.md
- modules/entity-resolution/keys/src/main/scala/org/scholarchain/entityresolution/keys/BlockingKeys.scala (lines 1-110)
- modules/entity-resolution/keys/src/main/scala/org/scholarchain/entityresolution/keys/MatchFeatures.scala (profile case classes, lines 222-224)
- modules/core/src/main/scala/org/scholarchain/core/HandoffRecords.scala (ExactIdentifierGroup)
TEST RESULTS: not run (read-only question)
VALIDATION RESULTS: Static reading only. I did not run J05 or J06 and did not read their tests.

ANSWERS

1. Same-work skip: CONFIRM-WITH-NOTE
- Evidence: CandidateJoinJob.scala:139-140 skips only when `researcher && a.workId == c.workId`. Work blocks are never skipped. The default is true (lines 33, 56). The count is `SAME_WORK_PAIRS_SKIPPED`.
- Semantics: two distinct author slots of one source work are distinct people, so the skip is correct as a structural default. It also avoids a feature bias. `f1.coauthor_overlap_count` and `f1.coauthor_jaccard` would be inflated for same-work pairs, because each mention lists the other as a coauthor (MatchFeatures.scala:222-224 removes only the pair's own names).
- Note 1, visibility: the duplicated-author case should not be a counter only. Reject output for every skipped pair would be too large, since it is nearly all pairs in a common-name block. I suggest a bounded reject (for example `rejects/same_work_duplicate_author/`) only when the skipped pair's names are equal after normalization. Better still, flag a repeated normalized name inside one team at J07 team extraction. Owner: hadoop-engineer (modules/hadoop). I can supply a pure helper in `entityResolutionKeys` if wanted.
- Note 2, Phase 5: skipping candidates is not enough. Transitive merges could still put two same-work mentions in one cluster (A in W1 ~ B in W2 ~ A' in W1). Phase 5 policy (mine, modules/entity-resolution) will treat "same workId" as a cannot-link constraint in clustering. A violation becomes a conflict output, not a silent merge or a dropped self-pair. This needs the source workId on the mention. Phase 5 will read it from the J07 mention data, not from candidates.

2. Exact-group representative only: CONFIRM-WITH-NOTE. Three risks, so the human should decide the recall policy.
- Evidence: BlockingJobs.scala:101-111 excludes `drop(1)` of each kind per non-conflict group, and members are sorted (kind, ID) (HandoffRecords.scala:207-208). The mappers skip them at lines 188 and 231. This matches "smallest member represents the group" and the J04 rule that conflict groups are not used.
- Risk A, a lost transitive candidate (real). Excluded member C is blocked under the representative R's keys, not its own. If C ~ D only through C's own name, year, venue or coauthors, then (C, D) is never generated. A different name variant under one DOI or ORCID is exactly where this happens. Phase 5 can only see (R, D). Phase 5 will apply must-link over the exact group. If (R, D) is rejected, (C, D) is silently never tested. That is a recall loss, but it is counted (`EXACT_MATCHED_EXCLUDED`), not hidden.
- Mitigation option, hadoop-engineer, J05: emit the excluded members' keys but attribute them to R. This is more volume. The alternative is to accept the loss and record it as a known limit. This is a human policy decision (recall against volume), then hadoop-engineer.
- Risk B, conflict members. `excluded` is built across all non-conflict groups (lines 104-110). A mention that is a non-first member of one non-conflict group and also a member of a conflict group stays excluded. That contradicts "conflict members are all blocked". The code needs a final step `excluded -- conflictMembers`. Owner: hadoop-engineer.
- Risk C, overlapping groups. Group-1 and group-2 representatives can differ, since the smallest ID is chosen per group. Connectivity is preserved for chains, but the representative is arbitrary. This is acceptable. Phase 5 must union all exact groups first (union-find) before scoring.
- Phase 5 consumption: I will not re-score exact matches. Accepted exact groups are used as must-link edges, and conflict groups produce conflict outputs. Policy and code are in modules/entity-resolution.

3. Smallest blocking key wins: CONFIRM-WITH-NOTE
- Evidence: CandidateJoinJob.scala:196-211. The kept key is the byte-order smallest, which is deterministic and independent of copy order. Keys are `rk1|<level>|...` and `wk1|<level>|...` (keys README lines 35, 46-62). The level is a single digit (max level index 4), so byte order sorts by level first, then by components.
- Within one pair, copies come from keys at the same level, like the two year-bucket keys, or occasionally from different levels. The latter happens when a member sits in a small level-1 block and an oversize one that was re-keyed (BlockingJobs.scala:348-373, 391). Smallest-key then favors the coarser level.
- This is fine because `blockingKey` is provenance. It is also an input to `matchCandidateId`, so the candidate ID is stable for a fixed key definition and cap.
- Note: Phase 5 will not use `blockingKey` or its level as a score feature or threshold input. It is not evidence of similarity, and it depends on `maxBlockSize` (which re-keys blocks). No change is needed in either module. Keep levels below 10 so the byte-order sort stays level-first, or bump `k1`.

4. Use of `BlockingScheme.refine`, `keysAt`, `MatchFeatures.prepare` and the feature functions: CONFIRM-WITH-NOTE, no contradiction found
- `keysAt(entry.level, ...)` is used for emission (BlockingJobs.scala:57-59, 132). `refine(input, level)` is called only when `hasNextLevel` is true (lines 66-68, 350). It returns the level index, which is stored in the pending entry. This matches the keys README (lines 37-40).
- Re-keying moves a whole group, not part of it, so members that were not spilled are still compared.
- Inputs match the key types:
  - `ResearcherKeyInput(name, year, venue, coauthors, affiliation)` is built from the BlockMember fields (BlockingJobs.scala:51-52).
  - `WorkKeyInput` takes `people.headOption` as `firstAuthor` (line 55). This is correct only if J07 keeps author order. The README says "authors in author order". J07 order is not verified here.
  - Venue passes as the resolved venue name (line 200). Venue is None when the ID is unresolved, and the feature is then absent, as the README allows.
- J06 builds `ResearcherProfile(m.name, m.year, m.venue, m.people, m.affiliation, m.externalIds)` and `WorkProfile(m.name, m.year, m.venue, m.people, m.externalIds)` (CandidateJoinJob.scala:122-130). It prepares each member once and uses `researcherFeatures` and `workFeatures` unchanged (lines 146-147). This matches the README.
- Dedup by (left, right) is done by the J06 reducer, as the keys README asks (line 33).
- Known limit, matches the README "Known limits": members of one group can be refined to different levels. For example A has a year and goes to level 1, B has no year and goes to level 3. Then A and B share no key and are not compared. This is recall loss, counted as re-keying and not an error.
- `MISSING_KEY` rejects (`missing_blocking_key`) and `oversize-blocks/` members are never compared. Phase 5 must read them as an explicit unresolved path.

OVERSIZE (J05 `oversize-blocks/`, not compared by J06): Phase 5 will read `oversize-blocks/` and `oversize-block-summaries/` and emit each member as UNRESOLVED with reason `oversize_block_not_compared`, versioned with the policy version. Nothing is dropped silently. LLM adjudication will not run on them, because it covers only the scored unresolved band, not never-compared records. Whether to compare them another way (a finer key, or a sorted-neighbourhood pass) is a human policy decision, then hadoop-engineer if it needs a new job.

ASSUMPTIONS:
- J07's `workId` on a mention identifies the source work. Two copies of one real work from different sources have different workIds, so their authors are still paired.
- J04 groups are sorted by (kind, ID), as the validator enforces (HandoffRecords.scala:207-208).
- The tests in modules/hadoop were not read.

RISKS:
- Lost transitive candidates through representative-only blocking (risk A above).
- A conflict-group member that is also in a non-conflict group stays excluded (risk B above). That would hide a conflict the policy should emit.
- Duplicated-author data errors are visible only in a counter.
- Members refined to different levels never meet.

MANUAL ACTION REQUIRED: human decision on item 2, recall against volume for exact-matched non-representatives. Also whether to add a duplicated-author reject output (item 1).

BLOCKED-ON OWNER: none for this answer. Follow-ups: hadoop-engineer for the J05 conflict-member fix (risk B), the optional duplicated-author reject, and the optional rep-key expansion. The human for the recall policy.
BLOCKED-ON EVIDENCE: none (not blocked)

NEXT GATE: orchestrator routes the risk B fix and the duplicated-author visibility to hadoop-engineer. The human rules on risk A. Phase 5 starts after that, with entity-resolution-engineer implementing the must-link and cannot-link handling and the unresolved path for oversize and missing-key records.

Policy: not applicable to this question (no policy version or thresholds changed). Feature version `f1`, key version `k1` and normalization version `n1` are unchanged.
Evaluation: not run. No gold-set labels were used or read.
Representative errors: none observed, because nothing was executed. The risks above are from reading the code.
