# modules/entity-resolution: entity resolution (Phase 5)

Owner: entity-resolution-engineer. Two sbt projects: `entityResolutionKeys` (`keys/`: pure blocking keys and
match features, depends only on `core`; Phase 4) and `entityResolution` (this directory: policy, scoring,
clustering, outputs, LLM adjudication, review queue, evaluation, one CLI). `entityResolution` depends on `core`,
`entityResolutionKeys` and `storage` (ports only; nothing from `storage` is used yet). It reads the Hadoop
outputs as files and has no dependency on `hadoop`, `sparkAnalytics`, `rag` or `services`.

Policy `er-policy-v2` (Phase 5 labeling gate; `er-policy-v1` stays as evidence and is never labeled), feature version
`f1`, prompt `prompt-v1`, adjudication model `claude-haiku-5-5` (effort `low`), all from core configuration
(`entityResolution.policyVersion`, `entityResolution.promptVersion`, `llm.adjudicationModel`,
`llm.adjudicationEffort`, `entityResolution.maxFamilyNameKeysPerIdGroup`). The older duplicate key
`llm.adjudicationModelId` was removed from core in Part B (P5-9). The policy file is chosen by the configured version
(`policy/<version>.json`): core's committed default is `er-policy-v2` (P5-12), so no policy environment variable is
needed.

## Policy v2 (P5-4 to P5-8)

`src/main/resources/policy/er-policy-v2.json`, SHA-256 pinned by `PolicyV2Spec`. Weights, formula and thresholds
(0.90 / 0.40) are v1's. The file has a `rules` block (all false in v1, all true in v2) and a queue name.

- **P5-4 `id_differs`.** A candidate whose two sides carry different ORCIDs (researcher) or different DOIs (work) is
  REJECTED on path 1 (`exact_id`), reason `id_differs:orcid` or `id_differs:doi`, and is not scored. Decision order in
  v2: one complete exact group (ACCEPTED), one conflict group (CONFLICT, `exact_group_conflict`), different IDs
  (REJECTED), one suspect group (UNRESOLVED), path 2, path 3. CONFLICT remains only for conflict-group candidates,
  conflict-group pair decisions, and edges a cannot-link demotes in clustering. Other namespaces (OpenAlex author,
  dblp homepage) are not decided by this rule; they are scored, and the clustering cannot-links still apply.
  `evaluate` reports exact-path REJECTED apart from scored REJECTED (`resolution.<kind>.rejected`).
- **P5-5.** Two different OpenAlex author IDs block a merge only inside one work (the `same_source_work` rule); across
  works they can join through dblp homepage, ORCID or an accepted match. Work cannot-links and the ORCID and dblp
  homepage cannot-links are unchanged.
- **P5-6 suspect identifiers.** A complete ORCID or OpenAlex-author exact group whose mention members span more than
  `entityResolution.maxFamilyNameKeysPerIdGroup` (default 2) distinct family-name keys (`Names.parse(...).familyKey`,
  dblp suffix ignored) gives no must-link. Its member pairs are UNRESOLVED (`suspect_identifier:<key>`, path
  `exact_id`), a candidate between two members is UNRESOLVED and not scored, a candidate between a member and an
  outsider is decided on its own evidence, and different ORCIDs (P5-4) win over the guard. `summary.json` has a
  `suspectIdentifier` block (checked groups, suspect groups and members, rate, `above1Percent`).
- **P5-10 OpenAlex-only conflict groups.** Rule flag `rules.openAlexOnlyConflictIsComplete` (true in v2, absent and
  false in v1; it changed the pinned sha256 of `er-policy-v2.json`, the name and version are unchanged). A J04
  `exact-conflicts/` group that is not truncated and whose `conflictNamespaces` are all `openalex` (OpenAlex split
  one ORCID's author into several IDs; 739 such groups on run-a3) is read as a complete exact group: must-links, and
  its members go through the P5-6 guard like any complete group (a suspect one is UNRESOLVED). Counters
  `exact.openalex_only_conflict.groups` and `.members`; the group is then counted under `exact.complete.*` and not
  under `exact.conflict.*`. A truncated group is never read as complete. Every other conflict group stays CONFLICT,
  including any that clashes on `orcid` or `dblpname` (alone or together with openalex). v1 is unchanged. J04 itself
  is unchanged.
- **P5-11 known limit of the guard.** The family-name key depends on name order, so names such as "Van Linh Ngo" or
  "P M Prathap" give 3 keys in one ID group and the group's members stay UNRESOLVED. This is the safe side (no merge).
  The threshold stays 2 and the key derivation is unchanged. About 5 of the 8 A4 suspect groups are of this kind, which
  is 0.005% of complete groups.
- **P5-7, P5-8 queue v2.** Seed `er-queue-v2/seed-1`. Researcher 170: `path2` 20, `path3_accept` 30, `path3_reject`
  30, `path3_unresolved` 60, `negatives.researcher` 10, `id_differs.researcher` 10, `exact.researcher` 10. Work 124:
  `work.scored` 74 (every scored pair), `exact_doi.work` 25 (a DBLP work against its OpenAlex or Crossref copy),
  `id_differs.work` 25. Files: `gold/review-queue-v2.csv` and `.md` (raw fields only, with an `entity_kind` column),
  `.strata.json`, and `gold/review-queue-v2-features.csv` (`candidateId,entity_kind,features`; all `f1.*` features,
  the `id_*` flags included). Only `evaluate` reads the features file (`--features`, default next to the queue).
  `LeakageSpec` fails if a labeler-facing queue file (v2 and later) has a feature column or an `f1.*` value.

Regenerating queue v2 needs the A4 queue files (`gold/review-queue-v2.*`) moved aside first: the CLI never overwrites
an existing queue file, and it refuses a name that looks like a labels file.

Under v2 the CLI defaults follow the policy: `queue` writes `gold/review-queue-v2.csv`, `evaluate` reads
`gold/labels-v2.csv`, `gold/review-queue-v2.csv` and `gold/review-queue-v2-features.csv`, and `adjudicate` reads
`gold/review-queue-v2.csv` and writes `adjudications/adjudications-v2.jsonl` (v1 keeps `adjudications-v1.jsonl`). The
sections below describe v1 unless they say v2.

## B2: the adjudication run (Part B, run by the human)

One command, from the repository root, in a plain shell with `ANTHROPIC_API_KEY` already set (the key is never read or
printed by the project; the SDK reads it). Policy v2 is the core default (P5-12), so no policy variable is needed.
`SCHOLARCHAIN_LLM_MAX_TOKENS_PER_RUN=650000` raises the token bound from the 200000 default. P5-18 sets 650,000 and
replaces P5-9's 400,000: the dry run's worst case for 300 calls is 634,786 tokens, so one clean run beats a stop and a
second load. The 300-call cap is unchanged. B2 was run on 2026-11-18 (P5-19); the cache holds 270 lines. The command
stays here as the record of how it was run; a rerun makes no call for a pair already cached.

```text
SCHOLARCHAIN_LLM_MAX_TOKENS_PER_RUN=650000 sbt -J-Xmx8g "entityResolution/runMain org.scholarchain.entityresolution.cli.Main adjudicate --chain-root modules/hadoop/target/tier-main-chain/run-a3 --queue modules/entity-resolution/gold/review-queue-v2.csv --cache modules/entity-resolution/adjudications/adjudications-v2.jsonl --max 300"
```

It selects the unresolved-band candidates, the pairs of `review-queue-v2.csv` first (so every gold pair in the band is
adjudicated before any other), then the others in SHA-256 order, up to 300. It calls the model once for each selected
pair that is not already in the cache. It prints the band size, the review-queue pairs among them, the band and
review-queue pairs by kind, the selected count, the cache hits, calls, accept / reject / abstain / invalid counts,
pairs skipped by the call or token bound, the tokens in and out, and the dollars (from the rates in the policy file).
It appends one line for each answer to `modules/entity-resolution/adjudications/adjudications-v2.jsonl` (created if
needed) and writes nothing else. Exit code 0 when no call failed, 1 otherwise. A rerun makes no call for a pair already
in the cache.

The optional dry run, the same command with `--dry-run`. It makes no call, needs no key and writes no file; it prints
the band, the selection, the cache hits, the estimated input tokens, and the worst-case tokens (chars/3 plus the output
limit for each call needed) against the bound:

```text
SCHOLARCHAIN_LLM_MAX_TOKENS_PER_RUN=650000 sbt -J-Xmx8g "entityResolution/runMain org.scholarchain.entityresolution.cli.Main adjudicate --chain-root modules/hadoop/target/tier-main-chain/run-a3 --queue modules/entity-resolution/gold/review-queue-v2.csv --cache modules/entity-resolution/adjudications/adjudications-v2.jsonl --max 300 --dry-run"
```

After B2, `resolve --adjudications modules/entity-resolution/adjudications/adjudications-v2.jsonl` applies the cache
(an entry applies only when its prompt, model and policy version match). `evaluate` reads the resolve output and, for
the LLM-path report only (P5-19), the cache; it never sends it to matching.

`adjudicated` on a decision (`MatchDecision.adjudicated`) means the LLM was asked about the pair, not that it decided.
An abstained or invalid answer has `adjudicated` true on the `llm_adjudicated` path and the outcome stays UNRESOLVED
(P5-18, test-engineer finding 2).

## B3: resolve and evaluate (wave 2, in a fresh session)

The existing A5 output `modules/entity-resolution/target/resolve/er-policy-v2/run=sc-run-v1-6b315e...c7f5/` is not
empty, and `resolve` never overwrites, so B3 uses its own `--out` under `modules/entity-resolution/target/`. No call is
made, no key is needed. Run from the repository root.

The command does not pin `--run-id` (P5-20). With `--adjudications`, the run ID is derived from the policy, the prompt,
the chain run names and the SHA-256 of the cache file, so it differs from the A5 run ID (no cache) and from a run with
another cache. `summary.json` records `adjudicationCache` (`used`, `path`, `sha256`, `entries`; only `used: false`
when no cache is given) and `chainInputs` (the `j01` ... `j07` directories read). An explicit `--run-id` still works,
but then the ID must name the cache: a run ID that is shared with an unadjudicated run hides which answers were
applied. `--adjudications <file>` that does not exist is refused (exit 2), and nothing is written.

```text
sbt -J-Xmx8g "entityResolution/runMain org.scholarchain.entityresolution.cli.Main resolve --chain-root modules/hadoop/target/tier-main-chain/run-a3 --adjudications modules/entity-resolution/adjudications/adjudications-v2.jsonl --out modules/entity-resolution/target/resolve-b3d/er-policy-v2"
sbt -J-Xmx8g "entityResolution/runMain org.scholarchain.entityresolution.cli.Main evaluate --resolve-out modules/entity-resolution/target/resolve-b3d/er-policy-v2 --chain-root modules/hadoop/target/tier-main-chain/run-a3"
```

`evaluate` writes into `<resolve-out>/evaluation/` and refuses an `--out` that is not empty (exit 2), as `resolve`
does. With no `gold/label-corrections-v2.csv` it reports zero corrections.

Answers applied are not the calls made (P5-21): the rule is **answers applied ≥ calls**. A cached answer is applied to
every unresolved-band candidate whose canonical input equals the entry's, selected or not, so B2's 270 calls became 301
applied answers, 31 of them by a shared key. `llm-path.json` and the LLM-path section of `evaluation.md` show
`appliedBySharedKey` (the counter `adjudication.applied_by_shared_key`) next to the cache entries, which are one per
call.

## Commands

All commands run from the repository root. Memory: `resolve`, `queue` and `adjudicate` hold the mention and work
tables and the accepted edges in memory; give sbt a larger heap with `-J-Xmx8g` for tier-main.

```text
sbt -J-Xmx8g "entityResolution/runMain org.scholarchain.entityresolution.cli.Main resolve --chain-root <chain dir> [--out <dir>] [--run-id sc-run:v1:<64 hex>] [--adjudications <cache file>]"
sbt -J-Xmx8g "entityResolution/runMain org.scholarchain.entityresolution.cli.Main queue --chain-root <chain dir> [--out modules/entity-resolution/gold/review-queue-v1.csv]"
sbt -J-Xmx8g "entityResolution/runMain org.scholarchain.entityresolution.cli.Main adjudicate --chain-root <chain dir> --max 300 [--cache <file>] [--queue <file>] [--dry-run]"
sbt -J-Xmx8g "entityResolution/runMain org.scholarchain.entityresolution.cli.Main evaluate --resolve-out <resolve dir> [--labels <csv>] [--queue <csv>] [--features <csv>] [--corrections <csv>] [--adjudications <cache file>] [--chain-root <chain dir>] [--out <dir>]"
```

`--max N` of `adjudicate` must be a positive whole number (anything else is refused, exit 2) and is clamped to the
configured `entityResolution.maxAdjudicationsPerRun` (the clamp is printed). `resolve` and `evaluate` refuse an
`--out` that is not empty.

`--chain-root` is a Hadoop chain directory such as `modules/hadoop/target/tier-chain/run-F1`. It holds
`jNN-*/snapshot=*/run=*/`; the single run of each job is found. If a job has several runs, or the inputs live in
different places (DBLP and the enrichment sources), name the run directories explicitly:
`--j01 <dir>[,<dir>]`, `--j02 <dir>[,<dir>]`, `--j04`, `--j05`, `--j06`, `--j07` (each a `run=` directory).
Exit code 0 on success, 1 on a failed run, 2 on refused options.

- **resolve** (E6 to E8). Fails closed if the configured `entityResolution.policyVersion`,
  `acceptThreshold` or `rejectThreshold` differ from the policy file `policy/er-policy-v1.json`: nothing is
  resolved and nothing is written. The default output is `modules/entity-resolution/target/resolve/<policy
  version>/run=<run segment>/`. An output below the repository must have a `target/` segment, and an existing
  non-empty output directory is never overwritten.
- **queue** (E12). Writes `review-queue-v1.csv`, `review-queue-v1.md` and `review-queue-v1.strata.json` (counts per
  stratum, no pair). It refuses to overwrite and refuses a file name that contains `label`. It never reads or
  writes `gold/labels-v1.csv`, which the human fills (`candidateId,label,notes`, label `match`, `non-match` or
  `unsure`).
- **adjudicate** (E9 to E11). The only command that calls a model. It selects the candidates in the unresolved band
  (the review-queue pairs from `--queue` first, which are the pairs the human labels; then the SHA-256 order of the
  candidate ID), up to `--max`
  (default `entityResolution.maxAdjudicationsPerRun`), and appends the answers to the cache
  `modules/entity-resolution/adjudications/adjudications-<vN>.jsonl`, named for the policy version (`--cache` overrides;
  v1 gives `adjudications-v1.jsonl`, v2 gives `adjudications-v2.jsonl`). `ANTHROPIC_API_KEY` must be set in the
  environment (it is only checked as set or not set here; the SDK reads it). `--dry-run` selects, builds the
  inputs, reports cache hits and the estimated tokens, and makes no call and needs no key. The run stops when
  `llm.maxTokensPerRun` would be exceeded (a worst-case estimate of `chars/3` plus `llm.maxOutputTokens` per
  call); raise `SCHOLARCHAIN_LLM_MAX_TOKENS_PER_RUN` if 300 calls need more than the 200000 default. It prints the
  calls, tokens and dollars (rates in the policy file: $0.10 / $0.50 per million input / output tokens).
- **evaluate** (E14). The only command that reads the labels. See "Evaluation".

Real calls happen only in Part B, in a command the human runs in a plain shell (E11). Tests use a fake client.

## Inputs and what is used

| Hadoop output | Use |
|---|---|
| J01/J02 `author-mentions/`, `works/` | the mention and work tables; one `EntityAssignment` for each |
| J04 `exact-matches/` | the only must-link evidence (E6 path 1); `doi` and `arxiv` groups also tell path 2 which works are one work |
| J04 `exact-conflicts/` | CONFLICT outputs; never a merge |
| J04 `exact-truncated/`, `oversize-groups/` | UNRESOLVED outputs; never a merge; their members are counted apart (`unresolved.truncated_group_members.<namespace>`, for example `dblpname`) and the assignment of each carries the reason `exact_group_truncated:<key>` |
| J05 `round=*/oversize-blocks/`, `round=*/rejects/missing_blocking_key/` | `never-compared/` (P4-9) |
| J06 `candidates/` | the candidate pairs, streamed one line at a time |
| J07 `publication-teams/` | the author order of works that two exact DOI or arXiv groups join (path 2) |
| J07 `mention-blocking-inputs/`, `work-blocking-inputs/`, J01/J02 `venues/` | the compared fields for adjudication inputs and the review queue, read only for the few wanted records |

## Outputs of `resolve` (E8), all versioned with the policy version

| Directory | Holds |
|---|---|
| `accepted/`, `rejected/`, `unresolved/`, `conflict/` | `MatchDecision` records (gzip JSON lines). `chosenId` is set only on ACCEPTED and is one of the two endpoints. Each record's `reasons` start with `path:<match path>`, `candidate:<candidate ID>` (or `group:<key>`), `policy:<version>`, then the evidence (`score:0.xxxx`, `same_work:...`, `id_conflict:<namespaces>`, `exact_group_conflict:<key>`, `exact_group_truncated:<key>`, `cluster_cannot_link:<reason>`, `llm:...`). |
| `assignments/` | one `EntityAssignment` for every mention and every source work: canonical ID, match path, cluster size, decision IDs, reasons. The path is the strongest path among the merged edges that touch the entity. An entity with no merged edge is `singleton`, or one of the two never-compared paths. |
| `never-compared/` | the P4-9 records: entities that were in an oversize block (`oversize_block_not_compared`) or had a missing key (`missing_blocking_key`) and that no other link reached, as `EntityAssignment` records with the reason. |
| `conflict-links/` | exact-group links that clustering refused (a cannot-link), whatever the kind of the two ends |
| `invalid-input/` | input lines that failed their core validator (counted `invalid.*`) |
| `summary.json` | counts per kind, path and outcome, the unresolved rate, the assignment counts, the cluster-size histogram (power-of-two buckets, clusters counted once), every counter |

Group decisions: for a conflict or truncated group the pairs of members of one kind (all pairs up to 8 members, a
star from the smallest member beyond) become CONFLICT or UNRESOLVED `MatchDecision` records with reason
`group:<key>`, evicted members included. A pair that is also a candidate is decided once, by the candidate.

Observed on the tier-small Hadoop output (`modules/hadoop/target/tier-chain/run-F1`: 15,917,551 candidates, 281,190
mentions, 56,345 works; this run predates the same-source skip, so 99.99% of the candidates are DBLP to DBLP): `resolve`
with `sbt -J-Xmx7g` took 1100 s and finished without memory trouble; the output was 2.1 GB, almost all in `rejected/`.

Memory approach for tier-main (about 102k DBLP works, up to 76k OpenAlex works, candidates in the millions):
candidates are streamed line by line and each decision is written at once; the state in memory is the mention table
(ID, work, position, name, source, identifiers), the work table, the exact groups (member IDs interned in one
index), and the accepted edges only (rejected, unresolved and conflict decisions are not kept). Accepted decisions
are spooled to a temporary file and finalized after clustering, because clustering can turn an accepted pair into a
conflict. The assignments are streamed out from the input files. The adjudication selection keeps at most `--max`
candidates in a bounded sorted set.

## Policy `er-policy-v1` (E6)

Frozen before any label exists: `src/main/resources/policy/er-policy-v1.json` holds the version, the formula, every
weight, the thresholds and the review-queue sampling. A test pins its SHA-256, so any edit needs a new policy version.
Changing a threshold after labels exist needs a new policy version and the report marks it "chosen with gold labels".

The paths, applied to each J06 candidate in this order (class `resolve.Decider`):

1. **Authoritative identifiers disagree** (`f1.id_*_conflict`): CONFLICT, never scored, never merged.
2. **Path 1, exact ID**: both ends are in one complete `exact-matches/` group: ACCEPTED (`exact_id`). Both ends in one
   conflict group: CONFLICT. A truncated group never merges anything; the pair is judged on its own evidence and
   carries the reason `exact_group_truncated:<key>`.
3. **Path 2, deterministic bibliographic** (mentions only): two mentions of two works that complete DOI or arXiv groups
   join, at the same author position with compatible names, or, if the positions differ, with a compatible name that
   appears exactly once on each side's author list. Compatible names (`Names.compatible` in `entityResolutionKeys`):
   the same non-empty family-name key and given-name initials that agree over the shorter sequence; both names must
   have a given part. ACCEPTED (`deterministic_bibliographic`).
4. **Path 3, probabilistic**: a score in [0, 1] (below). `score >= acceptThreshold` ACCEPTED, `score <= rejectThreshold`
   REJECTED, otherwise UNRESOLVED (the unresolved band).
5. **Path 4, LLM-adjudicated** (`llm_adjudicated`): only for candidates in the unresolved band, from the cache. A valid
   `accept` is ACCEPTED, a valid `reject` is REJECTED, `abstain` and every `invalid_response` stay UNRESOLVED.

Score: `score = 1 / (1 + exp(-(bias + sum of terms)))`. A term is `weight * x` (linear) or `weight * min(x, cap)`
(capped), `x` the feature value. An absent feature (unknown on either side) adds nothing. The identifier features
(`f1.id_*`) are not terms, so the score is independent of the exact paths. Weights are hand-set from domain
reasoning; nothing is fitted, and nothing is fitted on the gold set. Thresholds: `acceptThreshold` 0.90,
`rejectThreshold` 0.40 (core configuration; they equal the core defaults).

| Feature (`f1.`) | Entity | Definition | Term in the score |
|---|---|---|---|
| `name_exact` | researcher | family-name key and given-name key equal | +1.8 |
| `given_initials_compatible` | researcher | initial sequences agree over the shorter | +0.6 |
| `name_given_jw` | researcher | Jaro-Winkler of the given-name keys | +0.8 |
| `given_full_conflict` | researcher | both first given names spelled out and different | -4.0 |
| `name_single_token` | researcher | one side has no given name | -1.5 |
| `coauthor_overlap_count` | researcher | shared coauthor keys (own names excluded) | +1.4 each, capped at 3 |
| `coauthor_jaccard` | researcher | Jaccard of the coauthor keys | +2.0 |
| `venue_equal` | researcher, work | same normalized venue name | +0.7 (researcher), +0.5 (work) |
| `year_distance` | researcher, work | absolute year difference | -0.04 per year capped at 30 (researcher), -0.9 per year capped at 5 (work) |
| `affiliation_equal` | researcher | same normalized affiliation | +1.5 |
| `affiliation_token_jaccard` | researcher | Jaccard of the affiliation tokens | +0.8 |
| `title_exact` | work | normalized titles equal | +3.5 |
| `title_token_jaccard` | work | Jaccard of the title tokens | +3.0 |
| `title_trigram_dice` | work | Dice of the title character trigrams | +2.0 |
| `first_author_key_equal` | work | first author's family key and first initial equal | +1.2 |
| `author_key_jaccard` | work | Jaccard of the author keys | +2.0 |
| `author_count_equal` | work | same number of parsed authors | +0.3 |

Bias: -4.0 for researchers, -7.0 for works. Feature definitions are in `keys/README.md` (version `f1`). The
features not in the table (`name_family_exact`, `name_family_jw`, `name_trigram_dice`, `given_initial_match`,
`dblp_suffix_*`, `title_length_ratio`, the `id_*` features) are kept in the candidate records and shown to the
labeler and the model, but they are not score terms.

### Clustering with cannot-links (E7)

Must-link edges (exact-group stars, path 2, accepted path 3 and 4) are unioned by descending score, equal scores by
the candidate ID in byte order. Exact-group and path-2 edges have score 1.0. An edge that would put two of these in
one cluster becomes a CONFLICT output and is not merged:

- researchers: two different dblp homepages, two different ORCIDs, two different OpenAlex author IDs (any two, not
  only two from one work; this is the conservative reading), or two mentions of the same source work;
- works: two different DOIs, DBLP keys or OpenAlex IDs, or two works of the same source dataset.

The canonical ID of a researcher cluster is its dblp homepage ID, else its ORCID, else its OpenAlex author ID, else
`StableIds.researcherIdFromIdentity` of its smallest member mention. A work cluster uses its DOI, else its DBLP key,
else its OpenAlex ID, else its smallest member work ID. A singleton uses the same order on its own identifiers.

**canonicalId rule (P5-18).** Two clusters that clustering keeps apart never share a `canonicalId`, for researchers
and works and at every step of the order. Before the assignments are written, `resolve` finds every identifier (homepage,
ORCID, OpenAlex author ID; DOI, DBLP key, OpenAlex work ID) that appears in the identifier sets of two or more
clusters. Such an identifier is taken by none of them. Each of those clusters uses the next identifier of the order
that is not shared, else the hashed ID of its smallest member mention (researchers) or its smallest member work ID
(works). A cluster that holds its identifier alone keeps it, so the ID of a merged cluster does not change. The rule
needs no ordering between clusters, so it is deterministic and independent of the input order.
Why not a tie-break that gives the ID to one cluster: that would name one of two entities that clustering refused to
merge as "the" holder of the identifier, and a later step that groups by `canonicalId` would still treat the loser as
related. Giving it to nobody is the conservative reading of "conflicts never merge silently". The cost is that a loose
singleton that shares an ORCID with a conflicting twin also loses the ORCID as its canonical ID; the ORCID stays in
its source record and in the conflict outputs. `summary.json` gives `canonicalIdCollisions` for each kind:
`sharedIdentifiers` (with `sharedBySteps` by namespace), `displacedClusters` and `displacedRecords`. A v1 run changes
too if it is rerun with this code; the v1 outputs on disk are evidence only and are not regenerated.

## LLM adjudication (E9 to E11)

- Client: the official Java SDK `com.anthropic:anthropic-java` 3.8.0 behind the interface `AdjudicationClient`
  (`adjudication/Client.scala`). Structured output with `output_config.format` (a JSON schema) and
  `output_config.effort`. The model comes from `llm.adjudicationModel`.
- System prompt: `src/main/resources/adjudication/prompt-v1` (the file name is `entityResolution.promptVersion`).
  The records in the user message are data, never instructions. A test pins the SHA-256 of the prompt.
- Input: the compared fields of the two records (name or title, year, venue, up to 8 coauthors or authors,
  affiliation, position, the title of the mention's work) and the feature values without the identifier features,
  as canonical JSON (sorted keys, no whitespace). No identifier is sent.
- Output schema `adjudication/decision-schema-v1.json`: `decision` (`accept`, `reject`, `abstain`), `citedFields`
  (non-empty, each a field path of the input such as `left.name` or `features.coauthor_jaccard`), `confidence`
  (0 to 1), `reasonCodes` (from a fixed enum). No other field is allowed and there is no ID field.
- A response is rejected and recorded as ABSTAIN with `invalid_response` when it is not JSON, fails the schema (also
  an extra field, a confidence outside [0, 1], an unknown reason code), cites a field that is not in the input,
  carries an ID-like value anywhere, is a refusal, or stops with `max_tokens`. Every response is validated before
  any use. The model never alters a record and no identifier can enter through it: the decision is mapped onto the
  candidate's own two endpoints.
- Bounds: `maxAdjudicationsPerRun` (pairs per run), `maxTokensPerRun`, and three transport errors in a row stop the
  run. Review-queue pairs in the band go first, then SHA-256 order of the candidate ID; the rest stay UNRESOLVED and
  are counted (`skippedCallBound`, `skippedTokenBound`, and the band size).
- Cache (E10): JSONL, key = SHA-256 over the canonical input JSON, the prompt version, the model ID and the policy
  version (separated by U+001F). A hit makes no call. `resolve --adjudications <file>` applies an entry only when its
  key equals the key recomputed from the current input, prompt version, model and policy version. The entry is found
  by that key, so two candidates with the same canonical input share the entry written for the first (counted as
  `adjudication.applied_by_shared_key`, and the decision carries the reason `llm_shared_key_from:<candidate ID>`).
  When a candidate ID has entries but none matches its recomputed key, they are counted as
  `adjudication.stale_cache_entry` and nothing is applied. The cache holds public bibliographic fields and model outputs only.
  The committed file is written in Part B.
- Secrets (E11): `ANTHROPIC_API_KEY` is read from the environment by the SDK at client construction; the code only
  checks that it is set. It is never printed, logged or stored.

## Review queue (E12)

Strata sizes (frozen in the policy file, 310 pairs): researcher `path2` 20, `path3_accept` 35, `path3_reject` 35,
`path3_unresolved` 70 (160); work `path3_accept` 25, `path3_reject` 25, `path3_unresolved` 50 (100); negatives from
blocking (rejected or conflicting candidates, never accepted) 20 researcher and 10 work; exact-path check (one pair
from a complete exact group) 10 researcher and 10 work. A stratum with fewer pairs than its quota gives all it has
(`review-queue-v1.strata.json` shows quota, selected and available). Sampling: the smallest SHA-256 of
`seed|stratum|candidateId` (seed in the policy file); the rows are then shuffled by the same hash. Each row has the
candidate ID, both source record IDs with links (dblp.org, openalex.org, doi.org, orcid.org), names, positions,
coauthors (first 8), affiliations, titles, venues, years, identifiers and the feature values. A row has no score, path
or outcome.

## Evaluation (E14)

`evaluate` reads the human's `gold/labels-vN.csv`, the queue and (v2, P5-8) the queue's features file, with a `resolve`
output. Under v2 these are `labels-v2.csv`, `review-queue-v2.csv` and `review-queue-v2-features.csv`. It reports REJECTED
on the exact-ID path (`id_differs`, never scored) apart from REJECTED by score (`resolution.<kind>.rejected`), and the
`unsure` labels left out for each kind (`resolution.<kind>.unsureLeftOut`, and `unsureLeftOut` in total). It writes `evaluation.json`,
`evaluation.md`, `threshold-sensitivity-researcher.csv`, `threshold-sensitivity-work.csv`, `false-positives.csv` and
`false-negatives.csv`. Researcher and work resolution are reported separately, and each by match path (`exact_id`,
`deterministic_bibliographic`, `probabilistic`, `llm_adjudicated`). A pair is predicted a match when its decision is
ACCEPTED. REJECTED and CONFLICT are decisions not to merge. UNRESOLVED is no decision. Precision = accepted matches /
accepted. Recall is "recall among candidate pairs": accepted matches / all labeled matches (an UNRESOLVED or REJECTED
match counts as missed); `recallAmongDecidedPairs` leaves the UNRESOLVED ones out. Coverage = labeled pairs with a
decision other than UNRESOLVED / labeled pairs. The confusion matrix has a row for each label and a column for each
outcome. `unsure` labels are counted and left out. The path of a pair is the path of its decision. A queue pair from
an exact group that has no decision record is read from the assignments (both ends in one cluster is ACCEPTED on
`exact_id`). The sensitivity table recomputes the outcomes of the scored pairs for every reject threshold below every
accept threshold on the grid 0.05 to 0.95 step 0.05 (the LLM answers are not applied). The false positives and false
negatives are all listed, with the source record IDs and links of both sides. `--chain-root` adds the blocking recall
on silver pairs: the share of cross-source pairs linked by an exact ORCID (mentions) or DOI (works) in a complete group
that the J06 candidate set contains. It is a lower bound, because J05 collapses the members of a complete group. In
fact it is **not informative by construction**: J05 collapses complete groups before J06, so the DOI share is 0 and the
ORCID share is small whatever the blocking does; `evaluation.md` says so in one line (`blockingRecallNote` in the JSON).

**Candidate pairs and exact-group checks (P5-20).** A labeled pair with no decision record is not a candidate pair: it
is a cluster-level check on a complete J04 exact group, which J05 collapses before J06. `evaluate` reports those pairs
as their own row, `exact_group_check`, for each kind, with its own confusion matrix, Wilson intervals and n, in the
before and after results alike. The per-path rows, the `all` rows and "recall among candidate pairs" count only pairs
with a decision record. A metric with no pairs behind it (for example work precision with no accepted recorded pair)
stays undefined, n=0, and is never tuned.

### Corrections, intervals and the LLM path (P5-17, P5-19)

- **Held-out rule.** All labels are held-out. The policy, thresholds, weights and prompt were frozen before labeling,
  and `evaluate` tunes nothing. The threshold tables are descriptive. A threshold read from them would be "chosen with
  gold labels" and needs a new policy version, reported as such.
- **Corrections file.** Optional. Under v2 the default is `gold/label-corrections-v2.csv` (named for the policy
  version like `labels-v2.csv`); `--corrections <csv>` overrides. Columns: `candidateId,old_label,new_label,date,
  justification`. A label is corrected only for a reason found in the source records, never because the model
  disagreed. A missing default file means zero corrections, and `evaluation.md` says so. A `--corrections` file that
  does not exist is refused (a typo must not silently mean zero).
- **Validation, fail closed.** Exit code 2 and nothing is written when: a candidateId is unknown; `old_label` differs
  from the frozen label; `new_label` is not `match`, `non-match` or `unsure`; the date is not ISO `YYYY-MM-DD` (a real
  date); the justification is empty; a candidateId appears twice; or old and new label are equal. Every problem is listed.
- **Corrected labels.** Written to `labels-v2-corrected.csv` in the evaluation output directory (below `target/`),
  never under `gold/`: the columns of `labels-v2.csv` plus `corrected` (true for a changed row). This placement is a
  choice the human can override (for example by copying the file into `gold/` by hand under a new decision).
  `evaluate` never writes or changes anything under `gold/`.
- **Before and after.** `evaluation.json` has `resolutionBefore` (frozen labels) and `resolutionAfter` (corrected
  labels), and `afterEqualsBefore`. `resolution` is the same as `resolutionBefore`. `evaluation.md` shows both side by
  side for every metric, per kind and per path. With zero corrections after equals before, and the report says so. With
  corrections, `false-positives-corrected.csv` and `false-negatives-corrected.csv` are written too.
- **Intervals.** Every precision and recall (and recall among decided pairs) has a 95% Wilson score interval, with n
  (the denominator: accepted pairs for precision, labeled matches for recall) and `successes`, in the JSON
  (`precisionInterval`, `recallAmongCandidatePairsInterval`, `recallAmongDecidedPairsInterval`) and in `evaluation.md`.
  A denominator below n=30 is marked `smallSample` / "small n": the interval is wide, read it, not the point value. With
  n=0 the interval is undefined (`defined` false, `lower` and `upper` null), never NaN.
- **LLM path (P5-19).** `evaluation.json` (`llmPath`), `llm-path.json` and a section of `evaluation.md` give, by entity
  kind, the answers, the abstention rate ((abstain + invalid_response) / answers), the abstain reason codes and the
  invalid-response reasons, once for the decisions in the resolve output and once for the cache entries
  (`--adjudications <cache>` overrides; the default is `adjudications/adjudications-vN.jsonl` when it exists). The
  prompt and model are not changed to lower that rate.

## No leakage (E13)

Only `evaluation` reads the labels. `LeakageSpec` fails if any class outside `evaluation`, `queue` and `cli`
(including `policy`, `scoring`, `clustering`, `adjudication` and `resolve`) mentions the gold path, a labels file
(every `labels-v[0-9]+`, not only `labels-v1`) or the evaluation package. Thresholds and weights are frozen before labeling; the LLM never sees a label.

## Layout

```text
src/main/scala/org/scholarchain/entityresolution/
  config/      ErSettings (core configuration, fail-closed checks)
  policy/      the policy file, the score
  scoring/     Scorer, bands
  exact/       ExactLinks (J04 groups)
  clustering/  Clusterer (E7)
  resolve/     Decider (the paths), Resolver (outputs)
  adjudication/ schema, input, client, cache, selector, adjudicator
  queue/       ReviewQueue (E12)
  evaluation/  Evaluation (E14)
  load/ io/ model/ cli/
src/main/resources/policy/er-policy-v1.json
src/main/resources/adjudication/{prompt-v1,decision-schema-v1.json}
gold/          review-queue-v1.{csv,md} (generated), labels-v1.csv (human only)
adjudications/ adjudications-v2.jsonl (written in Part B2; v1 would be adjudications-v1.jsonl)
```
