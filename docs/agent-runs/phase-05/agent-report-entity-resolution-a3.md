STATUS: COMPLETE
OWNER: entity-resolution-engineer
WORK ORDER: Phase 05, Part A, A3. Run `resolve` (er-policy-v1, frozen) and then `queue` on the tier-main chain `modules/hadoop/target/tier-main-chain/run-a3`. No code change, no policy change, no label, no `adjudicate`, no model call, no network.

FILES CREATED:
- By the CLI (not authored by me):
  - /home/majorandres/scholarchain/modules/entity-resolution/target/resolve/er-policy-v1/run=sc-run-v1-6b315eb376aacb13ef9d2cafc48f90e88ad3509ddb24139ec2c27319caadc7f5/ (1.6 GB)
    - Subdirectories: accepted 25M, assignments 64M, conflict 307M, conflict-links 1.5M, rejected 1.3G, unresolved 7.5M, invalid-input 8K (empty gz, 20 bytes), never-compared 8K (empty gz, 20 bytes). Also `summary.json`.
  - /home/majorandres/scholarchain/modules/entity-resolution/gold/review-queue-v1.csv (415,395 bytes, 275 lines: header and 274 rows)
  - /home/majorandres/scholarchain/modules/entity-resolution/gold/review-queue-v1.md (438,001 bytes)
  - /home/majorandres/scholarchain/modules/entity-resolution/gold/review-queue-v1.strata.json (1,177 bytes)
  - Logs: /home/majorandres/scholarchain/modules/entity-resolution/target/a3-resolve.log and a3-queue.log
- Scratch analysis scripts (Write tool), outside the repo: /tmp/claude-1001/-home-majorandres-scholarchain/b9dd18bd-c936-4158-8e31-8ef815356e38/scratchpad/agg.py and agg2.py. They only read the resolve output.
- No `gold/labels-v1.csv`. No `adjudications/` directory.

FILES MODIFIED: none.

COMMANDS RUN (all observed):
- `ls` and `find` on the chain root and the J05 and J04 layouts. Two Bash calls were refused by the guard: a relative glob after `cd`, and `$(date)` command substitution. Nothing was written. I reran them with literal paths and plain `date +%s`.
- `sbt -J-Xmx8g "entityResolution/runMain ...Main resolve --chain-root modules/hadoop/target/tier-main-chain/run-a3 --run-id sc-run:v1:6b315e...c7f5"`, in the background. Exit 0. sbt reported "Total time 1269 s (21:09)"; timestamps give about 1276 s.
- `sbt -J-Xmx8g "entityResolution/runMain ...Main queue --chain-root modules/hadoop/target/tier-main-chain/run-a3"`, in the background. Exit 0. sbt reported 1038 s (17:18). It re-runs the resolver in memory, so it is as slow as `resolve`. It wrote to the default `gold/review-queue-v1.*`.
- `python3 -I` on the two scripts above, to read `conflict/`, `unresolved/` and `conflict-links/`. Also `zcat`, `head`, `du`, `ls`, `wc`.
- `sbt check` was NOT run, because I changed no source. I did not try the stop yet. If the SubagentStop hook refuses because the CLI created `gold/` and `target/` files, the orchestrator should rerun me for `sbt check`.

TEST RESULTS: not applicable (no source change). The CLI wrote the output without errors.

VALIDATION RESULTS:

1. Input counts (summary `counters`)
- input.candidates 11,984,945. input.mentions 888,493. input.works 180,817.
- The J04 numbers match hadoop's report. Complete exact groups: dblpname 160,885; doi 75,883; openalex 57,740; orcid 92,098. Conflict groups: dblpname 990; orcid 739.
- Members: complete groups dblpname 595,849, doi 154,736, openalex 255,256, orcid 445,736. Conflict groups dblpname 16,273, orcid 12,665.
- The counters show no `unresolved.truncated_group_members.*`, so the count is 0. `exact-truncated/` and `oversize-groups/` do not exist, and the run did not fail on that.
- `never_compared.entities_listed` is 0, and `neverComparedEntities` is 0. The never-compared output is an empty file. Counts for `oversize_block_not_compared` and `missing_blocking_key` are therefore 0 for both kinds.
- `invalid-input` is empty.

2. Decisions per kind, path and outcome

| Kind | Path | ACCEPTED | REJECTED | UNRESOLVED | CONFLICT |
|---|---|---|---|---|---|
| researcher | exact_id | 54,398 | 0 | 0 | 2,444,277 |
| researcher | deterministic_bibliographic | 72,371 | 0 | 0 | 0 |
| researcher | probabilistic | 34,621 | 9,357,172 | 48,557 | 0 |
| work | exact_id | 0 | 0 | 0 | 183 |
| work | probabilistic | 1 | 13 | 60 | 0 |

- researcher total: 12,011,396 decisions. That is 11,984,688 candidate decisions plus 26,708 group decisions for J04 conflict-group members.
- work total: 257 decisions.
- singleton and `deterministic_bibliographic` are not decision outcomes. They appear as assignments (below).
- `accepted_then_cluster_conflict` is 10,825. Accepted edges were demoted to CONFLICT by cannot-links.
- Total decisions written: accepted 150,566 (this is the `output.accepted` counter; the `accepted/` directory also holds some records the summary does not split out).

3. Assignments (entity, by path)

| Kind | exact_id | deterministic_bibliographic | probabilistic | singleton | Total |
|---|---|---|---|---|---|
| researcher | 749,502 | 74,013 | 11,565 | 53,413 | 888,493 |
| work | 154,736 | none | none | 26,081 | 180,817 |

The researcher total equals the number of mentions. The work total equals the number of works.

4. Unresolved rate
- Definition: UNRESOLVED decisions divided by all decisions of that kind (`summary.unresolvedRate`). Group decisions are in the denominator.
- Researcher: 48,557 of 12,011,396, which is 0.404%.
- Work: 60 of 257, which is 23.3%.
- The `unresolved/` directory holds 48,617 records (48,557 plus 60). All are `path:probabilistic` with reason `in_unresolved_band`.
- Among researcher pairs that were scored, the unresolved share is higher: 48,557 of 9,440,350, about 0.51%. This is my own arithmetic, not a summary field.

5. Cluster-size histogram (power-of-two buckets, clusters counted once)
- Researcher: 1: 77,511; 2: 87,177; 4: 37,857; 8: 23,442; 16: 11,410; 32: 4,624; 64: 1,676; 128: 438; 256: 70; 512: 4.
- Work: 1: 26,081; 2: 72,913; 4: 2,970.
- The largest researcher bucket is 257 to 512 members. I did not list individual cluster sizes. Each bucket is labeled with its upper bound, so "2" holds clusters of exactly 2.

6. Conflicts: 2,456,160 records in `conflict/`
- From J04 conflict groups: 26,708 group records (orcid-group conflicts 17,319, openalex-group conflicts 9,389). They cover the 1,729 conflict groups' members. A further 112,827 candidate records carry `exact_group_conflict:*`: a candidate whose two ends are in one conflict group.
- From authoritative-ID disagreement on a candidate: `id_conflict:orcid` 2,304,742 (researcher) and `id_conflict:doi` 183 (work). Both are never scored.
- From cluster cannot-links: 11,700 records. By reason: two_orcids 7,812 (6,490 probabilistic, 678 exact_id, 644 deterministic); two_openalex_author_ids 3,067; two_dblp_homepages 497; same_source_work 323; two_dblp_keys 1. `conflict-links/` holds 12,825 edge records, which overlap with the previous figure.
- Check: 26,708 + 112,827 + 2,304,742 + 183 + 11,700 = 2,456,160.
- `cluster.demoted.*` counters (per demoted edge, can overlap): two_orcids 8,579; two_openalex_author_ids 3,143; two_dblp_homepages 656; same_source_work 446; two_dblp_keys 1. `cluster.edges` 1,226,362, of which 1,213,537 merged.

7. J05 layouts, which I was asked to check
- On disk: `round=00`, `round=01`, `round=02`, each with `blocks/`, and for rounds 00 and 01 also `oversize-block-summaries/` and `pending/`, plus `_task-stats/`. There are no `round=NN/oversize-blocks/` and no `round=NN/rejects/missing_blocking_key/`.
- `Chain.roundDirs(sub)` filters with `Files.exists`, so an absent directory is zero and not an error. The run confirmed this.
- `resolve` does not read `oversize-block-summaries/` or `pending/`. That is correct here: all 107 oversize blocks were rekeyed (hadoop's report), so no entity is never-compared. The parsing of `oversize-blocks` and `missing_blocking_key` records is therefore still untested against real data. Only fixtures cover it.

8. Queue
- Header (27 columns): `candidateId,kind,left_id,right_id,left_source,right_source,left_source_record_id,right_source_record_id,left_links,right_links,left_name,right_name,left_position,right_position,left_coauthors,right_coauthors,left_affiliation,right_affiliation,left_title,right_title,left_venue,right_venue,left_year,right_year,left_identifiers,right_identifiers,features`
- Columns:
  - `candidateId`, `kind` (researcher or work) and the `*_id` columns identify the pair and its two entities.
  - `*_source` and `*_source_record_id` give the source dataset and the source record ID.
  - `*_links` are source URLs.
  - `*_name`, `*_position` and `*_coauthors` describe the mention (author-list position and coauthor names).
  - `*_affiliation`, `*_title`, `*_venue` and `*_year` are the raw record fields.
  - `*_identifiers` are the authoritative IDs the record carries.
  - `features` is a JSON object of the `f1.*` features (name, coauthor, year, venue, and `id_*` agree or conflict flags).
- There is no score, path, outcome, stratum or label column. I printed the first two rows and checked that. `features` holds raw feature values, not the model score. The human should note that `f1.id_*` flags and `features` are visible to the labeler. This is by design (decision in A2), so check it at the gate.
- Total 274 rows against the frozen quota of 310. The shortfall is entirely work strata (24 of 25 accepts and 12 of 25 rejects are missing; unresolved 50 of 60 available).
- Strata (quota, selected, available):

| Stratum | Quota | Selected | Available |
|---|---|---|---|
| researcher.path2 | 20 | 20 | 72,371 |
| researcher.path3_accept | 35 | 35 | 34,621 |
| researcher.path3_reject | 35 | 35 | 9,357,172 |
| researcher.path3_unresolved | 70 | 70 | 48,557 |
| work.path3_accept | 25 | 1 | 1 |
| work.path3_reject | 25 | 13 | 13 |
| work.path3_unresolved | 50 | 50 | 60 |
| negatives.researcher | 20 | 20 | 11,774,741 |
| negatives.work | 10 | 10 | 196 |
| exact.researcher | 10 | 10 | 212,028 |
| exact.work | 10 | 10 | 75,883 |

- Seed `er-queue-v1/seed-1`.

ASSUMPTIONS:
- "Never-compared" is 0 because no J05 oversize or missing-key output exists on this run.
- I counted J04-group-derived conflicts as the records with `group:` reasons plus `exact_group_conflict:*` on candidates.
- Wall times are the sbt "Total time" figures; the 1,276 s and 1,047 s figures come from `date` timestamps and include sbt start-up.

RISKS:
- Work resolution has almost no signal. Only 257 work candidates exist and 183 (71%) are CONFLICT because the two works carry different DOIs. Only 74 were scored: 1 accepted, 13 rejected, 60 unresolved. That leaves 23% work-unresolved, work queue strata far below their quotas (work path3_accept 1 of 25), and a small, noisy work gold set. The work-evaluation numbers will rest on very few pairs. This is a data fact and not a policy defect, but the human should decide at the labeling gate whether 274 rows are enough, or whether the work strata should be topped up by a different method (a policy and queue-strata change, outside this work order).
- The exact-ID path accounts for 2.30M researcher CONFLICT records from `id_conflict:orcid` on candidates: cross-source mention pairs whose ends carry different ORCIDs. These are 19% of all researcher decisions and inflate conflict counts. They are expected under the law "never merge on conflicting authoritative IDs", but they mean the conflict count says little about true duplicates. Evaluation reports should separate them.
- 112,827 candidates sit inside J04 orcid-versus-openalex conflict groups. Their members stay unmerged and keep CONFLICT. This is by design.
- A few popular ORCIDs account for many of these (one is on 22,461 candidates). It might be one ORCID attached to many OpenAlex author IDs. That is worth a hadoop-engineer or dataset-engineer look. It is not an entity-resolution defect.
- `negatives.work` and `exact.work` strata sample from different pools. `negatives.work` has only 196 available.
- Disk: `target/resolve/` is 1.6 GB, and the earlier `target/scale-tier-small` (2.1 GB) and `target/sample-run` scratch directories still exist. The human may delete them.
- The SubagentStop hook may refuse my stop, because the CLI wrote new files under `modules/`. I did not run `sbt check`.

MANUAL ACTION REQUIRED: Human gate: review `gold/review-queue-v1.csv`, `.md` and `.strata.json`, and the work-stratum shortfall, before labeling. The human writes `gold/labels-v1.csv`. Optionally delete the `target/` scratch directories.

BLOCKED-ON OWNER: none

BLOCKED-ON EVIDENCE: none

NEXT GATE: Human review of the queue and labeling gate (Part B). B2 `adjudicate` can follow once the policy and the queue are accepted.

## Policy (version and thresholds)
er-policy-v1, feature version f1, accept 0.90, reject 0.40, prompt-v1 (unused here), no `--adjudications`. All frozen and unchanged. `resolve` ran with the configured values, and the fail-closed check passed.

## Evaluation
Not run: no human labels exist. The queue was generated only. I made no label and no `evaluate` run.

## Representative errors
None can be stated without labels. Observed behaviours:
- `exact_id` CONFLICT dominates (2.30M on different ORCIDs). The first sample shows a DBLP conference work against an OpenAlex work with `id_conflict:doi`.
- Cannot-links demoted 10,825 accepted edges, mostly `two_orcids` (probabilistic 6,490). This is the cannot-link check preventing merges of two ORCIDs, as designed.
- The two queue rows I printed show the first as a name-exact researcher pair from different works (Kevin Huang, 1 shared coauthor) and the second as a different given name (Lei Chen against Lu Chen) with `given_full_conflict` 1. These look like plausible negatives and not like errors.
