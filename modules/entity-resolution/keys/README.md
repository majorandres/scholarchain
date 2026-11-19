# entityResolutionKeys: blocking keys and match features

Pure, deterministic, dependency-free (depends only on `core`). No I/O, clock, randomness, Hadoop,
Spark, AWS or `storage`. Package `org.scholarchain.entityresolution.keys`. Scala 3 only.
No scoring, thresholds or accept/reject decision lives here (Phase 5).

Versions: normalization `n1` (`Text.NormalizationVersion`), key definitions `k1`
(`BlockingKeys.KeyVersion`), features `f1` (`MatchFeatures.FeatureVersion`). A change to any
rule changes its version, so a policy change is visible in the data.

## Normalization (`Text`, `Names`, `ExactIds`)

| Function | Purpose |
|---|---|
| `Text.fold(s)` | NFKC, lower-case (ROOT), NFD, drop combining marks on Latin/Greek/Cyrillic bases, drop format chars, fixed folds (ss, ae, oe, o-stroke, d-stroke, eth, l-stroke, dotless i, thorn, final sigma), NFC. Cross-script confusables and umlaut transliteration (Mueller vs Muller) are NOT folded. |
| `Text.words(s)` | fold, drop apostrophes, other non-letter/digit becomes a separator, split |
| `Text.normalizeLabel(s)` | `words` joined by one space (venues, affiliations) |
| `Text.stripMarkup(s)` | remove tags (`<i>`, `<sub>`, `<sup>`...) without a space; decode five XML entities and numeric refs once |
| `Text.normalizeTitle(s)`, `titleTokens(s)`, `significantTitleTokens(s)` | markup stripped; stopword-free tokens (never empty for a non-empty title) |
| `Text.clip(s, n)`, `firstCodePoint(t)` | surrogate-safe helpers |
| `Names.parse(raw, detectDblpSuffix = true): ParsedName` | "Family, Given" and "Given Family" give the same parse; dblp 4-digit suffix stripped from `family`/`givenNames` and kept in `dblpSuffix`; particles (lower-case van, de, dos...) join the family; Jr/Sr/II dropped; single token = family only |
| `Names.initialsCompatible(a, b)`, `Names.compatible(a, b)` | Phase 5 path 2: `initialsCompatible` is true when both names have a given part and their initial sequences agree over the shorter one (the definition behind `f1.given_initials_compatible`); `compatible` also needs the same non-empty family-name key. Symmetric; the dblp suffix is ignored. |
| `ParsedName` | `family`, `givenNames`, `dblpSuffix`, `familyKey`, `givenKey`, `initials`, `firstInitial`, `canonical`, `canonicalWithSuffix`, `familyInitialKey`, `isEmpty` |
| `ExactIds.canonical(raw): Option[String]` | `doi:`, `orcid:`, `openalex:`, `dblp:` IDs, normalized by core `StableIds`; URL forms accepted; malformed gives None |
| `ExactIds.byNamespace(ids)` | canonical IDs grouped by namespace |

## Blocking keys (`BlockingKeys`)

A scheme is `BlockingScheme[I]` with ordered `levels`. API: `keysAt(level, input): KeyResult`,
`refine(input, afterLevel): Option[(levelIndex, keys)]` (first finer level that yields a key),
`hasNextLevel`, `levelCount`. `KeyResult` is `Keys(non-empty sorted distinct list)` or
`Missing(reason)`; reasons are in `MissingReason`. A key is never empty. A record is emitted
under every key in `Keys` (several keys happen at levels 1, 2 and 3), so the same pair can be
found under several keys: de-duplicate candidates by the (left, right) pair.

Key format: `<prefix>|<level>|<component>|...` with prefix `rk1` (researchers) or `wk1` (works).
Components never contain `|` and are clipped to `KeyParams.componentMaxCodePoints`.
Max block size is NOT here: it is core `HadoopConfig.maxBlockSize`. Suggested J05 use: key at
level 0; a block above the cap is re-keyed with `refine(record, 0)`, then `refine(record, l)`
for blocks still above the cap; a record with `refine = None`, or a block still oversize at the
last level, goes to the oversize output (H5). `Missing` at level 0 increments the missing-key
counter. `KeyParams.V1` = year bucket 5, 8 coauthor keys, 4 title tokens, 48 code points.

Researchers: `BlockingKeys.ResearcherV1` (or `researcherScheme(KeyParams)`), input
`ResearcherKeyInput(name, year, venue, coauthors, affiliation)`.

| Level | Name | Key | Missing when |
|---|---|---|---|
| 0 | `fi` | `rk1\|0\|wang\|w` (family key, first initial; `_` when no given name) | empty name |
| 1 | `fi+year` | level 0 + year bucket; 2 keys: `2015` and `2020h` (half-shifted), so years at most 2 apart share a key | no year |
| 2 | `fi+year+venue` | level 1 keys + normalized venue (spaces to `-`) | no year, no venue |
| 3 | `fi+coauthor` | level 0 + `family:initial` of each coauthor (self excluded), smallest first, at most `maxCoauthorKeys` | no coauthors |
| 4 | `fi+affiliation` | level 0 + smallest significant affiliation token (3+ letters, not a generic word) | no affiliation |

Works: `BlockingKeys.WorkV1` (or `workScheme(KeyParams)`), input
`WorkKeyInput(title, year, venue, firstAuthor)`.

| Level | Name | Key | Missing when |
|---|---|---|---|
| 0 | `title+year` | `wk1\|0\|bayesian-criterion-evaluating-robustness\|2009` (first 4 significant tokens; year or `ny`) | empty title |
| 1 | `title+year+venue` | level 0 + normalized venue | no venue |
| 2 | `title+year+author` | level 0 + `family:initial` of the first author | no first author |
| 3 | `fulltitle+year` | `wk1\|3\|<16 hex of SHA-256 of the normalized title>\|<year or ny>` | empty title |

## Match features (`MatchFeatures`, version `f1`)

Output goes to `MatchCandidate.features`. All names start with `f1.`, all values are finite and
`>= 0`, and every function is symmetric: `f(a, b) == f(b, a)`. A feature whose input is unknown
on either side is ABSENT (absence means unknown, not zero). The `id_*` features and the three
`dblp_suffix_*` features are always present.

Functions: `researcherFeatures(a: ResearcherProfile, b: ResearcherProfile)`,
`workFeatures(a: WorkProfile, b: WorkProfile)`, and the same on `PreparedResearcher` /
`PreparedWork` (`MatchFeatures.prepare(profile)`; prepare once per record in a block, then
compare pairs). `exactIdFeatures(a, b)` on `ExactIds.byNamespace` maps.
`ResearcherFeatureNames` and `WorkFeatureNames` list every name each function can emit.

Researcher features: `f1.name_family_exact`, `f1.name_family_jw` (Jaro-Winkler on family key),
`f1.name_given_jw`, `f1.name_trigram_dice`, `f1.name_exact` (family and given key equal),
`f1.name_single_token` (1 when either name has no given part), `f1.given_initial_match`,
`f1.given_initials_compatible` (initial sequences agree over the shorter one),
`f1.given_full_conflict` (both first given names are full and differ),
`f1.dblp_suffix_equal`, `f1.dblp_suffix_conflict` (both have a suffix, differ),
`f1.dblp_suffix_one_sided`, `f1.year_distance`, `f1.venue_equal`, `f1.coauthor_overlap_count`,
`f1.coauthor_jaccard` (own names excluded), `f1.affiliation_equal`,
`f1.affiliation_token_jaccard`.

Work features: `f1.title_exact`, `f1.title_token_jaccard`, `f1.title_trigram_dice`,
`f1.title_length_ratio`, `f1.year_distance`, `f1.venue_equal`, `f1.first_author_key_equal`,
`f1.author_key_jaccard`, `f1.author_count_equal`.

Exact IDs (both entity types), for each namespace `ns` in `dblp, doi, openalex, orcid`:
`f1.id_<ns>_agree` (a shared canonical ID), `f1.id_<ns>_conflict` (both sides have IDs in the
namespace and share none), plus `f1.id_any_agree` and `f1.id_any_conflict`. These report facts.
Nothing here merges or rejects; an authoritative conflict is for the Phase 5 policy to emit.

## Known limits

- "Wang Z." (family first, no comma) is parsed as "Given Family".
- Year buckets and work years are exact; a preprint/publication year gap can separate a pair at
  work level 0.
- Coauthor and affiliation levels are heuristics for splitting oversize blocks, not recall
  guarantees.
