# OpenAlex schema notes

## Schema version

- Upstream version: UNVERIFIED. Neither the cached responses in `datasets/raw/sample-cache/openalex/` nor
  `datasets/dataset-manifest.yaml` carries an OpenAlex API or schema version. (The `version` keys inside the responses,
  such as `publishedVersion`, describe a work's location, not the API.)
- Identification instead: API base URL `https://api.openalex.org` (works endpoint `works/doi:<doi>`), sample fetched
  2026-11-11. Sources: `datasets/dataset-manifest.yaml` (`datasets.openalex` update/source value, and the sample
  `provenance` field "Fetched 2026-11-11 by datasets/scripts/fetch_samples.py from https://api.openalex.org/works/doi:<doi>").
  Later full-tier fetches are recorded in `datasets/raw/fetch-receipt.json` (see the manifest comment dated 2026-11-13).
- Notes version: `openalex-schema-notes@1`. Rule: any change to the fields the pipeline reads bumps this version.

Dataset `openalex`. Manifest entry: `datasets.openalex`. Sample: `samples/openalex/works_sample.jsonl`
(5 works, fetched 2026-11-11 from `https://api.openalex.org/works/doi:<doi>`).

Field names below are those observed in the 5 sampled responses. No OpenAlex schema page was fetched, so
the full schema is UNVERIFIED. The sample is a trimmed projection made by `scripts/fetch_samples.py`.

| Field | Meaning | Notes |
|---|---|---|
| `id` | `https://openalex.org/W...` | -> `openalex:W...` |
| `doi` | `https://doi.org/...` | -> `doi:<lower-case>`; may be null |
| `title`, `publication_year`, `type` | work descriptors | |
| `cited_by_count`, `referenced_works_count` | counts | counts change over time |
| `primary_source` | `{id, display_name, issn_l}` from `primary_location.source` | venue; may be all null |
| `authorships[]` | `author_position`, `author{id, display_name, orcid}`, `institutions[]` | `author.id` may be null (observed for one author in the sample) |
| `institutions[]` | `{id, display_name, ror, country_code}` | |

Not in the committed sample: `abstract_inverted_index`, raw affiliation strings, referenced work lists. The
gitignored local cache keeps the full responses (including `abstract_inverted_index`); it is never committed or
uploaded, the scripts never overwrite it, and the human may delete it.

## Linkage keys

| Raw | Normalized |
|---|---|
| `https://openalex.org/W2919115771` | `openalex:W2919115771` |
| `https://openalex.org/A5001226970` | `openalex:A5001226970` |
| `https://doi.org/10.1038/nature14539` | `doi:10.1038/nature14539` |
| `https://orcid.org/0000-0002-1992-2684` | `orcid:0000-0002-1992-2684` |

## Access

No key needed. Documented: 10 requests/second with no key, 30 with a free key (https://help.openalex.org/api-reference/authentication,
2026-11-11, orchestrator fetch). The scripts use 1 request/second. An optional key is read from
`SCHOLARCHAIN_OPENALEX_API_KEY` (name only) and sent as a bearer header; it is never logged.

## tier-main enrichment (phase 5)

`scripts/fetch_enrichment.py` writes `raw/openalex/openalex-api.tier-main.v1/works.jsonl.gz` in the shape above plus
`topics[]` (`id`, `display_name`, `score`), which J02 maps. The API request selects only `id, doi, title,
publication_year, type, cited_by_count, referenced_works_count, primary_location, authorships, topics`. A DOI OpenAlex
does not know (HTTP 404) is a `miss` in `index.jsonl`, not a line in the data file. License CC0 (manifest, P3-10
VERIFIED). With `OPENALEX_API_KEY` set in the human's shell the script uses batched `filter=doi:a|b|...` calls instead.

## Privacy

Personal data kept: author display name, OpenAlex author ID, ORCID iD, institution names. Nothing else.
