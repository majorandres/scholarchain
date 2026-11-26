# Enrichment coverage of the run's slice

Label: **enrichment coverage of the run's slice (Phase 5 fetch; the AWS run is dblp-only)**.

Script: `datasets/scripts/enrichment_coverage.py` (enrichment-coverage-v1). Offline and read-only: no network call, no new fetch. tier-main is the reference. Estimates: none; every number below was computed from the files listed at the end.

## Slice

| Measure | tier-tiny | tier-small | tier-main |
|---|---:|---:|---:|
| Works in the slice | 10,000 | 56,345 | 101,934 |
| Works with a DOI (denominator for the match rate) | 7,141 | 40,802 | 75,938 |
| Share of works with a DOI | 71.41% | 72.41% | 74.50% |
| Distinct DOIs | 7,141 | 40,802 | 75,938 |

## OpenAlex (looked up by DOI; every tier-main DOI was looked up)

| Measure | tier-tiny | tier-small | tier-main |
|---|---:|---:|---:|
| DOIs looked up | 7,141 | 40,802 | 75,938 |
| DOIs ok | 7,141 | 40,802 | 75,913 |
| DOIs miss (HTTP 404) | 0 | 0 | 25 |
| DOIs failed | 0 | 0 | 0 |
| DOIs not in the index | 0 | 0 | 0 |
| Index status: works with at least one ok DOI | 7,141 | 40,802 | 75,913 |
| Index status: ok / works with a DOI | 100.00% | 100.00% | 99.97% |
| Index status: ok / all works | 71.41% | 72.41% | 74.47% |
| DOIs ok whose stored record has that same DOI | 7,135 | 40,786 | 75,883 |
| **Joinable**: works with an ok DOI whose stored record has that same DOI | 7,135 | 40,786 | 75,883 |
| **Joinable rate** = joinable works / works with a DOI | 99.92% | 99.96% | 99.93% |
| **Joinable rate** = joinable works / all works | 71.35% | 72.39% | 74.44% |

The index-status rows say what the OpenAlex lookup answered (HTTP 200). The joinable rows say how many works can actually be joined to a stored OpenAlex record: J02 joins on the record's own DOI, and tier-tiny 6, tier-small 16, tier-main 30 ok DOIs have a stored record under a different DOI (the cause was not investigated), so they cannot be joined. Quote the joinable rate for what a run could use. Rates are work-level, so numerator and denominator are both counts of works. A DOI count is never divided by a work count (a DOI can be shared by several works). Works without a DOI were never looked up, so they are not misses.

## Crossref: SAMPLED, not Crossref coverage

The Phase 5 Crossref list is the OpenAlex misses plus a 3,000-DOI hash sample of the tier-main DOIs (decision P5-1). The figures below say how much of this slice fell into that list. They are a property of the sampling design, not of Crossref.

| Measure | tier-tiny | tier-small | tier-main |
|---|---:|---:|---:|
| Slice DOIs in the 3,000-DOI hash sample (recomputed) | 306 | 1,670 | 3,000 |
| Slice DOIs in the Crossref lookup list | 304 | 1,654 | 3,000 |
| ... of which in the hash sample | 304 | 1,654 | 2,977 |
| ok within the list | 304 | 1,652 | 2,970 |
| miss within the list | 0 | 2 | 30 |
| failed within the list | 0 | 0 | 0 |

The list keeps the OpenAlex misses first and then the hash sample, capped at 3,000, so a few hash-sample DOIs fall off the cap and a few misses are outside the hash sample. That is why the first two rows can differ.

## ORCID

Mentions are `<author>` elements of the slice's works. A mention carries an iD from the DBLP `orcid` attribute or from the person homepage of the slice (name equality). OpenAlex authorships are counted separately and are not matched to mentions.

| Measure | tier-tiny | tier-small | tier-main |
|---|---:|---:|---:|
| Author mentions | 49,841 | 281,190 | 498,776 |
| Mentions carrying an ORCID iD (DBLP attribute or homepage) | 26,394 | 149,369 | 268,494 |
| ... share of mentions | 52.96% | 53.12% | 53.83% |
| ... attribute only / homepage only / both | 6,008 / 12,980 / 7,406 | 34,166 / 72,478 / 42,725 | 59,277 / 129,817 / 79,400 |
| Distinct iDs from DBLP | 19,148 | 63,477 | 88,565 |
| OpenAlex authorships of the slice's fetched works | 35,738 | 204,843 | 374,974 |
| ... with an ORCID iD | 29,766 | 171,828 | 316,731 |
| Distinct iDs from OpenAlex | 23,776 | 90,454 | 129,139 |
| Distinct iDs, DBLP and OpenAlex together | 28,990 | 101,998 | 142,728 |
| ... with a fetched ORCID record (LIMITED by the Phase 5 cap of about 2,000 iDs) | 781 | 1,933 | 2,446 |
| ... fetched share (a cap artifact, not Registry coverage) | 2.69% | 1.90% | 1.71% |

OpenAlex records are joined to a slice by the record's own DOI. OpenAlex DOIs that are ok in the index but whose stored record carries a different DOI cannot be joined, so their authorships are not counted: tier-tiny 6, tier-small 16, tier-main 30.

## How the subset was chosen

- Snapshot: dblp.xml.2026-11-01; rule `dblp-subset-v3` (datasets/subsets/rule.yaml).
- Record types: article, inproceedings. Venues: 85 venue keys (Option D, data and AI, decision P4-5): the DBLP key prefixes conf/<x> and journals/<x> listed in rule.yaml.
- Year tiers: tier-small = 2024, tier-main = 2023-2024, tier-large = 2010-2024.
- tier-tiny = the 10000 works of tier-small with the lowest sha256 of the DBLP record key (UTF-8, hex digest ascending; ties by key), written in dump order; its homepages follow the P4-4 name rule against the sampled works.
- DOI normalisation: DOI of an <ee> https://doi.org/... link: strip the prefix, strict percent-decode, lower-case (fetch_samples.norm_doi; manifest namespaces.doi_case_rule).
- Enrichment: Phase 5, tier-main only: OpenAlex by DOI (all tier-main DOIs), Crossref for the OpenAlex misses plus the first 3,000 tier-main DOIs by sha256(DOI) (decision P5-1), ORCID capped at about 2,000 iDs per run (2,449 keys in the index). The AWS runs are dblp-only.

## Inputs (sha256 verified against the pinned values before reading)

| File | sha256 | bytes |
|---|---|---:|
| `datasets/raw/crossref/crossref-api.tier-main.v1/index.jsonl` | `fc7dbcb5cd6f996c649c90821ab587540fb93581486e5a3fa58eb550f1010291` | 295,409 |
| `datasets/raw/dblp/2026-11-01/subsets/tier-main/dblp-tier-main.xml.bz2` | `778929998703d95f52df20b63075fe9e432130ad27d48b55be2f9e8a8ff862ad` | 11,477,676 |
| `datasets/raw/dblp/2026-11-01/subsets/tier-small/dblp-tier-small.xml.bz2` | `4f923f3adc2bb2802136316667ebc443584afde921985b800cc0b139ede5f128` | 7,189,056 |
| `datasets/raw/dblp/2026-11-01/subsets/tier-tiny/dblp-tier-tiny.xml.bz2` | `a37c46b7416cf047568051b4ebbe3dfbb14d95e8284cf0090f1c2a217fdc8739` | 1,809,697 |
| `datasets/raw/openalex/openalex-api.tier-main.v1/index.jsonl` | `19089e1faccc18fe53af1167a0d10319acdc5af771e391821b4b6fc75dbafc2f` | 7,499,266 |
| `datasets/raw/openalex/openalex-api.tier-main.v1/works.jsonl.gz` | `7a12e2be2e4001b655a5ca577bc15566fba2147d8c6500abea7a894ff6869875` | 23,309,717 |
| `datasets/raw/orcid/orcid-public-api-v3.0.tier-main.v1/index.jsonl` | `652c1e90f01cc790b448dc402ce3847b1fafc8e42ee57931e7058900d930b7db` | 220,416 |

