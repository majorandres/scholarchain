STATUS: COMPLETE
OWNER: storage-engineer
WORK ORDER: /home/majorandres/scholarchain/docs/agent-runs/phase-09/prompt.md, wave 1 (Q5, K7, K8, D6, D7, D8, D15, D17): the new GraphReader reads on the Neptune adapter, InMemoryGraph and FileGraph, the timeout, tests, the red run, the r4 read-only smoke.

FILES CREATED (all under /home/majorandres/scholarchain/modules/storage/):
- src/main/scala/org/scholarchain/storage/GraphReads.scala (result types, allowlists, shared helpers)
- src/main/scala/org/scholarchain/storage/fake/FileGraphReads.scala (the FileGraph implementation of the new reads)
- src/test/scala/org/scholarchain/storage/Phase9ReadsSpec.scala (36 tests)
- src/test/scala/org/scholarchain/storage/GraphStubExecutor.scala (fake Neptune executor for the new templates)
- src/test/scala/org/scholarchain/storage/R4Smoke.scala (read-only smoke tool; `sbt check` compiles it and never runs it)
- Logs in target/: p9-w1-red.log, p9-w1-r4-smoke.log (final), p9-w1-r4-smoke-run.log, p9-w1-r4-smoke-after.txt, p9-w1-r4-export-before.txt, p9-w1-r4-export-after.txt, p9-w1-check.log, p9-w1-test1.log, p9-w1-test2.log, p9-w1-compile1.log, p9-w1-fmt.log. The first two (test1, test2) are scratch.

FILES MODIFIED (storage only):
- src/main/.../Graph.scala (ParamValue.TextList, the GraphReader methods)
- src/main/.../CypherTemplates.scala (rewritten, new constructor)
- src/main/.../CypherGraphReader.scala
- src/main/.../aws/NeptuneAdapters.scala (timeout)
- src/main/.../fake/InMemoryGraph.scala
- src/main/.../fake/FileGraph.scala
- src/main/.../LoadMain.scala (wiring)
- src/test/.../CypherReaderSpec.scala, StoreHarness.scala (call sites and one match case)
- src/test/.../FixtureExport.scala (new `object ReadsFixture` in the same file)
Nothing outside modules/storage/**. No Git write. `.claude/.last-test-run` not touched by me.

COMMANDS RUN (all `XDG_RUNTIME_DIR=/tmp/claude-1001/x`, fresh sbt):
- `sbt storage/compile`; `sbt "storage/testOnly org.scholarchain.storage.Phase9ReadsSpec"` three times (first run had 2 failures from my stub lacking the old templates, fixed; then green 36/36; then the red run);
- `sbt -J-Xmx9g "storage/Test/runMain org.scholarchain.storage.R4Smoke <w3-fake-r1> <collaboration-path.jsonl>"` (twice; the first was a compile error in my tool);
- `sbt storage/scalafmt storage/Test/scalafmt`; `sbt check` (final).
- Read-only: sha256sum, find, diff, ls, grep, ps, javap on the neptunedata 2.59.0 jar.
- Guard blocks (all W4/K1 false blocks, handled with the alternative its message gave, i.e. literal absolute paths): a glob in a `cd` path, a relative redirect target after `cd`, a `$VAR` write target, an `awk '{print $4}'` pipeline, and a `unzip ... | grep` with `\|`. None was worked around.

TEST RESULTS:
- Final `sbt check` (target/p9-w1-check.log), run after my last source edit: `[success] Total time: 798 s, completed Nov 21, 2026, 5:04:20 PM`, and the line "Test marker updated after 9 passing test tasks". 0 `[error]` lines. Totals (the log does not label projects, so by size): core 235, hadoop-or-ER 212, storage 306 (1 ignored; before 270, so +36), 57, 112, sparkAnalytics 374, 201, 191, 50 (1 ignored). Failed 0, Errors 0 everywhere. I confirmed afterwards: no file under modules/storage/src newer than the log, no `MUTATION` string in source, no java or sbt process left.
- Red run (target/p9-w1-red.log): 5 temporary mutations applied at once to Phase9ReadsSpec: `Failed: Total 36, Failed 8, Passed 28`. Mutations: (1) ranking template without the `, researcherId` tie-break (failed the exact-text test of per-window templates); (2) InMemoryGraph.largestTeams ignoring the window (failed the max-team test); (3) FileGraph name lookup skipping the RESOLVES_TO pass (failed three name-lookup tests, and the read-only test through its size assertion); (4) CypherGraphReader.strongestCoauthors sorting by edge ID (failed the direct-coauthor test); (5) the executor retrying timeouts (failed the timeout test). All five were reverted by Edit; `grep MUTATION modules/storage/src` finds nothing, and the final check is green.

VALIDATION RESULTS: the three readers (InMemoryGraph, FileGraph.reader, CypherGraphReader over GraphStubExecutor) give identical, hand-written expected answers on ReadsFixture for every read. The r4 smoke below.

ASSUMPTIONS:
- Neptune and openCypher semantics (`toLower`, `CONTAINS`, `collect(DISTINCT ...)`, `IN $list`, `CASE`, ordering of mixed-case strings, ordering of nulls) are unverified. The stub executor proves parameter hand-off and row decoding only. Q16 forbids a Neptune query. See Human-run AWS commands.
- No-year works: the work order guessed "a work with no year is in `all`, as Phase 6 counts". I checked: `CoauthorGraphBuilder.withWindows` joins on `year >= start && year <= end`, and its doc says "A row with no year joins no window", and `all` is 1 to 9999. So a no-year work is in NO window, `all` included. The reads follow Phase 6 (the year comparison is null).
- Limit handling: the work order says "clamp anything larger to `CypherTemplates.MaxLimit`, as today". Today's code (and its existing test) REFUSES a limit above MaxLimit with a MalformedItem. I kept refusal for every new read. The callers cap at `rag.limits.*` first.
- Window labels come from `spark.windows` (D15): `all`, `2023`, `2024` on r4. Config windows are passed to storage objects by the caller.

RISKS:
- M_r vs teamSize: `maxCoauthorsOnOnePaper_<w>` (M_r) and `Work.teamSize` come from different columns. I did not verify that M_r equals the largest `teamSize` of the researcher's works (Spark may count coauthors, not authors, or restrict by window differently). rag-engineer must not present them as the same number without checking. Unverified.
- FileGraph on r4 is slow per call (see cost). If `ask` enables the FileGraph timeout at the configured 10000 ms, `neighboringCommunities`, `crossCommunityEdges` (about 10 s) and `strongestCoauthors` (about 8 s) are at or over the budget. `boundedPath` (about 19 s the first time, per window) is never timed. For `ask`, pass `graphTimeoutMs = None` (the default) or a larger value. That is a decision for rag-engineer and the human.
- `ParamValue.TextList` (`IN $workIds`) and list-valued `matchPaths`/`collect` need a check on the real Neptune.
- A new abstract-method burden on every `GraphReader` implementer. In the repo only the three in storage implement it (grep over modules and tests).
- `NeptuneCypherExecutor` now takes a required third argument (`timeoutMs: Long`).
- The ranking includes unresolved mention nodes (`resolved=false`); callers can label them.
- Name lookup `baseNameKey` also cuts non-DBLP trailing numbers (spark risk, "Ng 2023"); a direct match on `nameKey` still distinguishes them (the match says which property matched).

MANUAL ACTION REQUIRED: none for this wave. The three kept stores (`w3-fake-r1`, `w3-store`, `w3-r4`) were not touched or deleted.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: wave 2, rag-engineer, on the `GraphReader` port below; then wave 3 and the review.

## New port methods (trait `GraphReader`, file Graph.scala; result types in GraphReads.scala)
Common rules: constant templates, values only in `parameters`, every template has a `LIMIT`. A limit or k is 1 to `CypherTemplates.MaxLimit` (10000), else MalformedItem. A window is a label of `spark.windows`, else MalformedItem, before any query. A timeout is `GraphTimeout`, never an empty result.

| Method | Serves | Result |
|---|---|---|
| `snapshots(): List[SnapshotInfo]` | run ID, graph and metric version for every result (added by me; not in the order) | `SnapshotInfo(runId, datasetSnapshot, graphVersion, metricVersion, exportVersion)` |
| `researchersByNameKey(key, limit): List[NameCandidate]` | Q4 resolver, D17 | `NameCandidate(researcherId, displayName, resolved, matches: List[NameMatch])`; `NameMatch(via: MatchVia.Direct or ByMention, property: NameProperty.NameKey or BaseNameKey, mentionHits, firstMentionId, matchPaths)`. Ordered by researcher ID, at most `limit`; ask `limit + 1` to detect more. The caller passes `Hashing.normalizeKey(user text)`. |
| `researcherProfile(id, affiliationLimit): Option[ResearcherProfile]`, `researcherProfiles(ids, affiliationLimit): Map[...]` | CollaborationMetricsAgent, TEMPORAL_COMPARISON, resolver context | `ResearcherProfile(researcherId, displayName, resolved, mentionCount, hasResearcherRecord, externalIds, nameKey, baseNameKey, graphVersion, runId, windows: List[WindowMetrics], affiliations: List[Affiliation])`. `WindowMetrics` has the 15 stems as `Option`s, one per window, windows sorted by label. Affiliations: count DESC then ID. |
| `topResearchers(metric, window, k): List[RankedResearcher]` | RESEARCHER_RANKING, BRIDGE_RANKING | `RankedResearcher(rank, researcherId, displayName, resolved, metricStem, window, value: BigDecimal)`. `metric` is `P_r`..`W_r` or one of the nine stems. Value DESC, ties by ID; a researcher without the property is not ranked. |
| `strongestCoauthors(id, window, k): List[CoauthorNeighbor]` | DIRECT_COAUTHORS | both directions, `jointPublicationCount` DESC, ties by edge ID, full edge. `neighbors` unchanged (edge ID order). |
| `boundedPath(...)` (existing) | SHORTEST_PATH | unchanged; each hop is a full `CoauthorEdge`: weight `jointPublicationCount`, `supportingWorkIds` (inline prefix), `supportingWorkCount`, `evidencePointer`, first and last year (tested, and seen on r4). |
| `largestTeams(id, window, k): List[TeamWork]` | MAX_TEAM_SIZE | `TeamWork(workId, title, year, teamSize)`, teamSize DESC, ties by work ID; window by `Work.year` in the inclusive range; no year = in no window. |
| `componentMembers(id, window, limit): GroupView`, `communityMembers(...)` | COMPONENT_LOOKUP, COMMUNITY_COMPARISON | `GroupView(groupId, window, size: Option[Long] (the stored size), members: List[GroupMember(researcherId, displayName)] ordered by ID, truncated)`. Internally asks `limit + 1`, so `limit` is at most 9999. |
| `crossCommunityEdges(a, b, window, sampleLimit): CrossCommunityEdges` | COMMUNITY_COMPARISON | `(communityA, communityB, window, edgeCount (exact), sample: List[CoauthorEdge] strongest first)`. A equal to B is refused. |
| `neighboringCommunities(c, window, k): List[NeighborCommunity]` | COMMUNITY_COMPARISON | `(communityId, edgeCount)`, count DESC, ties by ID. |
| `findTopics(name, limit)`, `findInstitutions(name, limit): List[NamedEntity]` | TOPIC_FILTER, INSTITUTION_FILTER | `NamedEntity(entityId, name, exact, country)`; case-insensitive equality or containment; exact first, then name, then ID. Needle trimmed, lower-cased (Locale.ROOT), 1 to 200 chars. |
| `researchersAtInstitution(institutionId, limit): List[AffiliatedResearcher]` | INSTITUTION_FILTER | `(researcherId, displayName, affiliationRecordCount)`, count DESC, ties by ID. |
| `researchersWithTopic(topicId, window, limit): List[TopicResearcher]` | TOPIC_FILTER | `(researcherId, displayName, workCount)` distinct works in the window, count DESC, ties by ID. |
| `worksByIds(ids): List[WorkSupport]` | publication support | `WorkSupport(workId, title, year, teamSize, venueId)`, by ID, at most `GraphReads.MaxWorkIds` = 500 IDs (else MalformedItem). |
TEMPORAL_COMPARISON uses `researcherProfile` (every window). SEMANTIC_EXPLANATION is not a graph read.

## Templates
Fixed (14, constants in `CypherTemplates`): SnapshotInfo, NameDirect, NameMentionsByNameKey, NameMentionsByBaseNameKey, the profile text (one text, generated from the window labels: 10 scalar columns + 15 stems x each window = 45 window columns for 3 windows), Affiliations, StrongestOut, StrongestIn, LargestTeams, FindTopics, FindInstitutions, ResearchersAtInstitution, ResearchersWithTopic, WorksByIds. Per window label (generated by `CypherTemplates` from `spark.windows`): componentMembers, communityMembers, crossCount, crossSampleOut, crossSampleIn, neighborCommunities (6 each) and ranking (9 stems each, 27 for 3 windows). Total new: 14 + 6 W + 9 W = 59 texts for W = 3, all in `allTexts` (accessor `phase9Texts` for the new ones). Exact texts are asserted literally in Phase9ReadsSpec ("exact template texts and parameters ..."), for every fixed one and for one of each generated family; shapes (count 27, 45 columns) too. Two examples:
- ranking (stem `distinctCoauthorCount`, window `2023`): `MATCH (r:Researcher) WHERE r.distinctCoauthorCount_2023 IS NOT NULL RETURN id(r) AS researcherId, r.displayName AS displayName, r.resolved AS resolved, r.distinctCoauthorCount_2023 AS value ORDER BY value DESC, researcherId LIMIT $limit`
- name lookup, direct: `MATCH (r:Researcher) WHERE r.nameKey = $key OR r.baseNameKey = $key RETURN id(r) AS researcherId, r.displayName AS displayName, r.resolved AS resolved, r.nameKey = $key AS byNameKey, r.baseNameKey = $key AS byBaseNameKey ORDER BY researcherId LIMIT $limit`; by mention: `MATCH (m:AuthorMention)-[rt:RESOLVES_TO]->(r:Researcher) WHERE m.nameKey = $key RETURN id(r) ..., count(m) AS mentionHits, min(id(m)) AS firstMentionId, collect(DISTINCT rt.matchPath) AS matchPaths ORDER BY researcherId LIMIT $limit` (and the same with `baseNameKey`).
Other texts: community members `... WHERE r.communityId_<w> = $groupId RETURN id(r), r.displayName, r.communitySize_<w> AS size ORDER BY researcherId LIMIT $limit`; cross count uses an undirected pattern with `RETURN count(e) AS c LIMIT 1`; the cross samples keep the stored direction (A to B, B to A), merged in the reader; neighbor communities use an undirected pattern with `y.communityId_<w> <> $communityId`, grouped and ordered by `edgeCount DESC, communityId`.
Tests on every new template: starts with MATCH, has a LIMIT, no quote literal, at most two relationships (no `*`), no write word (regex over `WriteWords`), is in `allTexts`; hostile values (10 hand-written and refused windows/metrics) reach only `parameters` and never any text; no query is sent when an allowlist or limit refusal applies (stub `sent.size == 0`).

## Property-stem mapping (checked against the r4 `Researcher` header)
P_r `publicationCount`, C_r `distinctCoauthorCount`, T_r `totalCoauthorOccurrences`, A_r `averageCoauthorsPerPaper`, M_r `maxCoauthorsOnOnePaper`, W_r `weightedDegree`. Bridge: `crossCommunityDegree`, `externalCommunitiesTouched`, `participationCoefficient` (core `RagRankingConfig.AllowedBridgeMetrics`). Property name = `<stem>_<window label>`. The profile also reads `oversizeWorkCount, coreness, componentId, componentSize, communityId, communitySize`. Window labels must match `[A-Za-z0-9_]{1,32}`: `new CypherTemplates(...)`, `GraphWindows`, `InMemoryGraph` and `FileGraph` throw IllegalArgumentException otherwise (before any template is built).

## Timeout mechanism
- Neptune: `ExecuteOpenCypherQueryRequest` has no query-timeout field (javap on SDK 2.59.0: only `openCypherQuery`, `parameters`, `overrideConfiguration`). `NeptuneCypherExecutor(client, retry, timeoutMs)` puts `apiCallTimeout` and `apiCallAttemptTimeout` (both = `rag.limits.graphTimeoutMs`) in the per-request `AwsRequestOverrideConfiguration`. The client's own retries are off, so they are one attempt. `ApiCallTimeoutException`, `ApiCallAttemptTimeoutException` and the service's `TimeLimitExceededException` become a typed `GraphTimeout(timeoutMs)` and are not retried (other transient errors still are). The timeout is per query: one port call may send several (a path search up to `maxHops` queries plus one per edge; `crossCommunityEdges` up to 3), so the worst case is queries x timeout. The cluster's server-side `neptune_query_timeout` is a parameter-group setting (infra-engineer); I did not verify it.
- FileGraph: `FileGraph.open(dir, maxPathLength, files, windowRanges, graphTimeoutMs: Option[Long] = None, clock)`; when set, each new read has that long, checked once per CSV row, throws `GraphTimeout`, and the next call has a fresh budget (tested with a fake clock). `boundedPath` and the loader's scans are never timed. `LoadMain --fake` passes none.
- InMemoryGraph: `InMemoryGraph(maxPathLength, windowRanges, graphTimeoutMs)` accepts it, no effect.

## FileGraph cost per call on r4 (smoke, JVM -Xmx9g, 241,088 researchers, 837,066 mentions, 4.7 M edges)
Read-only, streams CSV per call (no cache except the existing path adjacency per window):
- snapshots 0.03 s; findTopics 0.01 s; worksByIds 0.03 s; findInstitutions 0.08 s;
- topResearchers 0.9 s (one Researcher pass); communityMembers/componentMembers 0.9 s; researcherProfile 1.2 s (Researcher, AFFILIATED_WITH, Institution passes); largestTeams 1.3 s; researchersAtInstitution 1.1 s; researchersWithTopic 2.2 s (four passes);
- researchersByNameKey 4.0 to 4.1 s (AuthorMention, RESOLVES_TO, Researcher passes);
- strongestCoauthors 7.8 s; neighboringCommunities 9.9 s; crossCommunityEdges 9.9 s (COAUTHORED_WITH is 1.07 GB; the last two also build a researcher-to-community map);
- boundedPath 18.6 s for the first query in window `all` (it builds the adjacency), 16 ms for the second.
Memory: a top-k list, ID sets, or a 241k-entry community map per call; peak heap not measured.

## r4 smoke (target/p9-w1-r4-smoke.log, read-only over w3-fake-r1; no load, no write)
- Windows seen: all, 2023, 2024; maxPathLength 4; snapshot run `sc-run:v1:08187dc4...f718231`, `spark-graph-v1`, `spark-metrics-v1`.
- "wei wang" (limit 301): 134 researchers (spark counted 134), all matching through `baseNameKey`, all also direct, e.g. `dblp:homepages/35/7092-0115 | Wei Wang 0115`, `-106`, `-108` ...; 0 mention-only (the homonym pair exercised through a mention exists only in the fixture); the last one is an unresolved `sc-researcher:v1:...` vertex.
- "wei wang 0115": exactly 1 (`dblp:homepages/35/7092-0115`, Direct/nameKey and ByMention/nameKey 3 mentions).
- Top 5 by C_r in `all`: Yu Qiao 0001 874, Radu Timofte 845, Philip S. Yu 673, Dacheng Tao 555, Dahua Lin 554. Profile of the first: all three windows, affiliations, runId and graphVersion shown.
- Paths: pair from the r4 collaboration-path units with pathLength 4 (`dblp:homepages/116/4421` to `dblp:homepages/190/3168`): the runtime path has the same 5 researchers in the same order, each hop with weight, one inline work, count, evidence pointer `export/evidence/coauthor/shard=....jsonl#sc-edge...` and years. A pair with unit pathLength 5: "none within 4 hops" (D7).
- Topic lookup "learning": 6 topics (e.g. `openalex:T11689 Adversarial Robustness in Machine Learning`); researchers with it in 2024: Xueqi Cheng 0001 (11 works), Jindong Gu (10), Lichao Sun 0001 (9). Institution "university of oxford": `openalex:I40120149` (GB, exact) and two `sc-institution:...` rows; its top researcher Philip Torr 0001 (47 records).
- Unchanged-store evidence: `sha256sum w3-fake-r1/graph/jobs.jsonl` before and after both `6a87ffbeda4685160e342abf28abb6d287d545e262f2d9336bb7aa2803f09993`; the listing of `w3-fake-r1` (2073 entries with size and mtime) is identical before and after (diff shows only the header words); the 22 r4 `export/neptune` files (size, mtime) are also identical. Nothing deleted under `w3-fake-r1`, `modules/spark/target/w3-r4`, `modules/rag/target/w3-store`.

## Store schemas and keys (what the reads rely on)
- Neptune ids: Researcher/Work/Topic/Institution IDs as exported (string `id(n)`); edges `COAUTHORED_WITH(window, jointPublicationCount, firstCollaborationYear, lastCollaborationYear, supportingWorkIds, supportingWorkCount, evidencePointer)`, `AUTHORED`, `HAS_TOPIC`, `AFFILIATED_WITH(affiliationRecordCount)`, `RESOLVES_TO(matchPath)`. Vertex properties by header name: `nameKey`, `baseNameKey` (empty = no property), the 45 per-window columns, `Work.year/teamSize/venueId/title`. No DynamoDB or S3 Vectors change in this wave.

## Idempotency and retry
All new methods are reads. Neptune reads keep `storage.retry.*` for throttling and 5xx; timeouts are not retried. No write method was added; `GraphReader` still has none.

## Service limits
- Neptune query timeout and the maximum `parameters` size: unverified (no documentation supplied; no Neptune call allowed).
- `ExecuteOpenCypherQuery` has no per-request timeout field: verified by javap (SDK 2.59.0).
- Constants chosen by me (not service limits): MaxLimit 10000 (existing), MaxParamChars 1024 (existing), MaxWorkIds 500, MaxNeedleChars 200.

## How rag-engineer calls this
- Construct: `val windows = cfg.spark.windows`; Neptune: `new CypherGraphReader(new NeptuneCypherExecutor(neptuneClient, retry, cfg.rag.limits.graphTimeoutMs.toLong), new CypherTemplates(cfg.algorithms.bridge.maxPathLength, windows))`; in-memory: `new InMemoryGraph(maxPath, windows)`; file: `FileGraph.open(dir, maxPath, files, windows)` then `.reader` (leave `graphTimeoutMs` out for r4, see Risks). Open `w3-fake-r1` only through `FileGraph.open`; reads never write.
- Resolver: `r.researchersByNameKey(Hashing.normalizeKey(userName), maxCandidates + 1)`; more than `maxCandidates` means ambiguous. Use `matches` to tell a direct hit from a name variant, and `matchPaths` as the Phase 5 evidence (no numeric confidence is stored, D9). Context: `researcherProfiles(ids, n)`, `strongestCoauthors(id, window, 3)`.
- Plans: RESEARCHER_RANKING `topResearchers(metricName, window, k)`; BRIDGE_RANKING `topResearchers(cfg.rag.ranking.bridgeMetric, window, k)` and show the three bridge stems with C_r and W_r from `researcherProfile`; DIRECT_COAUTHORS `strongestCoauthors`; SHORTEST_PATH `boundedPath(a, b, window, cfg.algorithms.bridge.maxPathLength)` (None = "no path within N hops"); MAX_TEAM_SIZE `largestTeams`; COMPONENT_LOOKUP `componentMembers(id from profile, window, limit)`; COMMUNITY_COMPARISON `communityMembers`, `crossCommunityEdges`, `neighboringCommunities`; TOPIC_FILTER `findTopics` then `researchersWithTopic`; INSTITUTION_FILTER `findInstitutions` then `researchersAtInstitution`; TEMPORAL_COMPARISON `researcherProfile(...).windows`. Evidence: `worksByIds(supportingWorkIds)`; run, graph and metric version from `snapshots()` and the profile's `runId`/`graphVersion`.
- Clamp to `rag.limits.maxResults`/`maxCandidates` yourself before calling (a limit above 10000 is refused, not clamped). Catch `GraphTimeout` and `MalformedItem` as distinct typed errors: a timeout must become an abstention reason, not an empty result.
- Values are `BigDecimal` and `Long` as stored; compare exactly.

## Human-run AWS commands
None for this wave (no AWS write, no Neptune query by me, per Q16). For Phase 14, bounded read-only checks the human may run on a loaded Neptune (unverified syntax, run with a profile that has `neptune-db:ReadDataViaQuery`): `aws neptunedata execute-open-cypher-query --endpoint-url https://<neptune-endpoint>:8182 --open-cypher-query '<exact template text from Phase9ReadsSpec>' --parameters '{"key":"wei wang","limit":5}'`, one per template family: NameDirect, one NameMentions, the profile text, one ranking text, StrongestOut, LargestTeams, a community-members text, CrossCount (undirected), FindTopics, ResearchersWithTopic, WorksByIds (`IN $workIds` list), plus a timing run of each. What to look for: the unverified openCypher features listed under Assumptions, and each query's latency against `rag.limits.graphTimeoutMs` (10000 ms), especially the full-scan ranking texts and the cross/neighbor communities (the CSV runs above took about 1 s to 10 s on a local scan).

Graph and metric counts reported with their time windows and run ID: no metric computed or changed; run ID `sc-run:v1:08187dc437c8d6af50d513c6b44ed4368472efc7430096fbfdc45703cf718231`, metric version `spark-metrics-v1`, windows all/2023/2024.
