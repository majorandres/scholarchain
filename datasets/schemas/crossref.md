# Crossref schema notes

Dataset `crossref`. Manifest entry: `datasets.crossref`. Sample: `samples/crossref/works_sample.jsonl`
(5 works, fetched 2026-11-11 from `https://api.crossref.org/works/<doi>`).

Field names are those observed in the 5 sampled responses. No Crossref schema page was fetched, so the full
schema is UNVERIFIED. The sample is the `message` object trimmed by `scripts/fetch_samples.py`.

| Field | Meaning | Notes |
|---|---|---|
| `DOI` | the DOI | -> `doi:<lower-case>` |
| `type` | e.g. `journal-article`, `proceedings-article` | |
| `title`, `container-title` | arrays of strings | |
| `publisher`, `ISSN` | | |
| `issued.date-parts` | `[[year, month, day]]`, month and day may be absent | |
| `reference-count`, `is-referenced-by-count` | counts | change over time |
| `author[]` | `given`, `family`, `sequence`, `ORCID`, `affiliation[]` (names only in the sample) | `ORCID` was null for all sampled authors; when present it is a URL |

Not in the committed sample: `abstract` (publishers or authors may hold copyright), the `reference` list. The
gitignored local cache keeps the full responses (including `abstract` where present); it is never committed or
uploaded, the scripts never overwrite it, and the human may delete it.

## Linkage keys

| Raw | Normalized |
|---|---|
| `"DOI": "10.1145/3065386"` | `doi:10.1145/3065386` |
| `"ORCID": "http://orcid.org/0000-0002-1825-0097"` | `orcid:0000-0002-1825-0097` |

## Access

No sign-up. Since 2025-12-01 documented limits: public pool single record 5/s, concurrency 1; polite pool
single DOI 10/s, concurrency 3 (https://www.crossref.org/blog/announcing-changes-to-rest-api-rate-limits/,
2026-11-11, orchestrator fetch). The scripts use 1 request/second. When `SCHOLARCHAIN_CONTACT_EMAIL` is set the
script adds `mailto=`; the value is never logged. Limit headers: `x-rate-limit-limit`, `x-rate-limit-interval`,
`x-concurrency-limit`; HTTP 429 stops the source.

## Privacy

Personal data kept: author names, optional ORCID, free-text affiliations.
