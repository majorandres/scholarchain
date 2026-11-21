# ORCID schema notes

## Schema version

- Upstream version: ORCID Public API `v3.0`. Sources: the fetch URL `https://pub.orcid.org/v3.0/<iD>/record` in
  `datasets/dataset-manifest.yaml` (`datasets.orcid`, source value; sample `provenance`),
  `datasets/scripts/fetch_samples.py` and `datasets/scripts/fetch_enrichment.py`. The manifest states `v3.0` is observed
  as reachable, not documented.
- Notes version: `orcid-schema-notes@1`. Rule: any change to the fields the pipeline reads bumps this version.

Dataset `orcid`. Manifest entry: `datasets.orcid`. Sample: `samples/orcid/records_sample.jsonl`
(6 records, fetched 2026-11-11 from `https://pub.orcid.org/v3.0/<iD>/record`, anonymous Public API).

The raw `/record` JSON is large and nested (observed 2.6 KB to 626 KB). No ORCID schema page was fetched,
so field paths are those observed in our 6 responses and the version `v3.0` is observed, not documented.
The sample is a trimmed projection made by `scripts/fetch_samples.py`.

| Sample field | Raw path | Notes |
|---|---|---|
| `orcid` | `orcid-identifier.path` | bare iD -> `orcid:<iD>` |
| `given_names`, `family_name` | `person.name.given-names.value`, `person.name.family-name.value` | either may be null |
| `affiliation_names` | `activities-summary.{employments,educations}.affiliation-group[].summaries[].*.organization.name` | distinct, sorted, free text, not identifiers |

Not in the committed sample (decision P3-9): biography, keywords, emails, addresses and other contact fields,
other names, works and their DOIs, and every other section. The gitignored local cache under
`raw/sample-cache/orcid/` keeps the full responses, including biographies and keywords. It is never committed or
uploaded, the scripts never overwrite it, and the human may delete it.

## Linkage keys

| Raw | Normalized |
|---|---|
| `0000-0002-1992-2684` | `orcid:0000-0002-1992-2684` |
| `https://orcid.org/0000-0002-1992-2684` (in OpenAlex) | `orcid:0000-0002-1992-2684` |

The iD's last character may be `X` (checksum digit); keep it upper case. One rule (decisions P3-4 and P3-16, the same in
core), in this order: trim ASCII whitespace only; strip an ASCII-case-insensitive `http://` or `https://` prefix,
an optional `www.`, then `orcid.org/`; upper-case a final `x`; require `dddd-dddd-dddd-dddX`, otherwise reject.

## Access and terms

Anonymous API: 12 requests/second, 40 burst/second, 25,000 reads/day per IP (https://info.orcid.org/faq/what-are-the-api-limits/,
2026-11-11, orchestrator fetch). Terms: limited license to Registry data marked public; no continuous polling;
no implied ORCID endorsement (https://info.orcid.org/public-client-terms-of-service/, 2026-11-11, orchestrator fetch).
The scripts use 1 request/second and fetch each iD once.

## Privacy

Personal data kept in the committed sample: name, iD and affiliation names. Licence sources (the API's limited
license, and the Public Data File's CC0 as a separate release) and ORCID's community norms (credit ORCID, do not
misrepresent the data) are in the manifest's `datasets.orcid.license`. See also its `privacy_notes` and the open
question on redistributing the committed sample.
