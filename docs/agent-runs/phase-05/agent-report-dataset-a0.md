STATUS: COMPLETE
OWNER: dataset-engineer
WORK ORDER: Phase 05, Part A, wave A0, dataset-engineer: E3 and E4 (fetch_enrichment.py with offline tests, E4 labels in the manifest, validator support, dry-run).

FILES CREATED:
- /home/majorandres/scholarchain/datasets/scripts/fetch_enrichment.py
- /home/majorandres/scholarchain/datasets/scripts/test_fetch_enrichment.py

FILES MODIFIED:
- /home/majorandres/scholarchain/datasets/dataset-manifest.yaml
- /home/majorandres/scholarchain/datasets/scripts/validate_manifest.py
- /home/majorandres/scholarchain/datasets/scripts/test_validate_manifest.py
- /home/majorandres/scholarchain/datasets/README.md
- /home/majorandres/scholarchain/datasets/schemas/openalex.md
All files were changed with Write or Edit only. No shell writes. No `.gitignore` edit.

COMMANDS RUN (all `python3 -B`; nothing touched the network):
- `fetch_enrichment.py --dry-run`
- `fetch_enrichment.py` with no flags, to check the refusal
- `test_fetch_enrichment.py`
- `validate_manifest.py`
- `test_validate_manifest.py`
- `test_make_dblp_subsets.py`
- `find . -name '*.pyc' -not -path './.git/*'`
- `git status --short`
- `git check-ignore datasets/raw/x`

TEST RESULTS:
- `test_fetch_enrichment.py`: 16 tests, OK.
- `test_validate_manifest.py`: RESULT: PASS. I added 3 broken-manifest cases (wrong label, missing block, bad sha256) and 2 accepting cases (PENDING block, filled block).
- `test_make_dblp_subsets.py`: RESULT: PASS.
- Not run: `bash -n` and `shellcheck` (no shell script changed).

VALIDATION RESULTS:
- `validate_manifest.py`: `OK: manifest valid. datasets=4 samples=5 shared_dois=5 shared_orcids=6`.
- `.pyc` check: printed nothing.
- `git check-ignore datasets/raw/x` printed the path, so `datasets/raw/` is gitignored. Raw data, indexes and the receipt all live there.
- Offline tests cover:
  - dry-run makes no call and writes nothing;
  - refusal without `--i-approve-network` (rc 2, no call);
  - resume skips cached keys, requests only the missing ones, and changes no existing file;
  - Crossref is asked only for OpenAlex misses, capped at 3000 (the command-line cap can only be lowered);
  - the ORCID cap of 2000 and the ORCID ordering;
  - the key and the contact email never appear in stdout, the receipt, the index, the data files or failure notes, and `***` replaces them;
  - keyed mode sends batches of 50 (120 DOIs give 3 calls);
  - output shape equals the Phase 3 samples: OpenAlex has the same keys plus `topics`, Crossref is equal, ORCID is equal; abstract and biography are dropped;
  - 429 and 5xx backoff, with Retry-After honored;
  - failure after 4 retries is recorded;
  - HTTP 403 stops the source;
  - receipt contents.

THE TWO COMMANDS THE HUMAN RUNS (plain shell, repository root):
```
python3 -B datasets/scripts/fetch_enrichment.py --dry-run
python3 -B datasets/scripts/fetch_enrichment.py --i-approve-network
```
Optional environment variables, names only:
- `SCHOLARCHAIN_CONTACT_EMAIL`, or the variable named by `--contact-env NAME`. It adds the polite `mailto` to OpenAlex and Crossref and the User-Agent.
- `OPENALEX_API_KEY`. It switches OpenAlex to keyed batches.

DRY-RUN OUTPUT (observed, about 16 s, reads only the local tier-main file):
```
tier-main input: /home/majorandres/scholarchain/datasets/raw/dblp/2026-11-01/subsets/tier-main/dblp-tier-main.xml.bz2
  sha256 778929998703d95f52df20b63075fe9e432130ad27d48b55be2f9e8a8ff862ad, 11477676 bytes
  works (article, inproceedings): 101934; with a DOI link: 75938; distinct DOIs: 75938; unusable DOI links: 0
  homepages: 174075; with an ORCID link: 44887; distinct homepage ORCIDs: 46415
output root: /home/majorandres/scholarchain/datasets/raw
OpenAlex mode: keyless single-entity GET by DOI (OPENALEX_API_KEY is not set), at most 8 requests/second
OpenAlex : 75938 DOIs, 0 already cached, 75938 to request in 75938 requests, about 2h 38m 12s
Crossref : only DOIs OpenAlex lacks, cap 3000, 1 request/second. Known OpenAlex misses: 0; DOIs still unanswered by OpenAlex: 75938
            requests now: 0, upper bound after OpenAlex finishes: 3000, about 0h 50m 00s at most
ORCID    : cap 2000 iDs, 5 requests/second; candidates now 46415 (homepages 46415, from cached OpenAlex 0), 0 cached, 2000 requests, about 0h 06m 40s
Estimated total at the stated rates (upper bound for Crossref; real latency adds some): 3h 34m 52s
DRY RUN: no network call was made.
```

EXPECTED REQUESTS AND DURATION
- OpenAlex keyless: 75,938 single GETs at 8/s, about 2h 38m.
- OpenAlex keyed: 1,519 batch calls at 25/s, about 1 minute.
- Crossref: at most 3,000 requests at 1/s, at most 50 minutes. The real number equals the OpenAlex miss count, capped at 3,000.
- ORCID: 2,000 requests at 5/s, about 7 minutes.
- Total: about 3.5 h at the stated rates, plus real latency. OpenAlex uses 4 worker threads sharing one limiter, so latency should not push it far below 8/s.

OUTPUT PATHS (all under gitignored `datasets/raw/`):
- `datasets/raw/openalex/openalex-api.tier-main.v1/works.jsonl.gz`
- `datasets/raw/openalex/openalex-api.tier-main.v1/index.jsonl`
- `datasets/raw/crossref/crossref-api.tier-main.v1/works.jsonl.gz`
- `datasets/raw/crossref/crossref-api.tier-main.v1/index.jsonl`
- `datasets/raw/orcid/orcid-public-api-v3.0.tier-main.v1/records.jsonl.gz`
- `datasets/raw/orcid/orcid-public-api-v3.0.tier-main.v1/index.jsonl`
- `datasets/raw/fetch-receipt.json`. An earlier receipt is renamed to `fetch-receipt.<UTC stamp>.json`, never overwritten.

Notes on the output files:
- `index.jsonl` is the append-only resume log. Each line holds key, status (ok, miss or failed), http code and a timestamp. A failed key is retried on the next run.
- Data files are multi-member gzip. Each flush appends one member, and gzip and Hadoop read the concatenation.

ASSUMPTIONS:
- The J02 field list comes from `SourceNormalizers.scala`. OpenAlex `select` is `id,doi,title,publication_year,type,cited_by_count,referenced_works_count,primary_location,authorships,topics`. J02 also reads `concepts`, but I left it out because it is deprecated and `topics` covers the mapping. `primary_location` is selected, and `primary_source` is built from it as in the samples.
- Output records use the `fetch_samples.py` trim functions. OpenAlex lines add `topics` as the only extra key.
- DOIs come from `<ee>` links of article and inproceedings records only, lower-cased with `fetch_samples.norm_doi`.
- Homepage ORCIDs come from `<url>` orcid.org links of `homepages/` www records only.
- ORCID order: iDs on both a homepage and an OpenAlex authorship first, then OpenAlex-only, then homepage-only, each ascending. This is deterministic and favors iDs that can form silver pairs.
- Crossref candidates are the OpenAlex index entries with status `miss` (HTTP 404 or absent from a batch), first 3,000 in ascending order. OpenAlex failures are not treated as misses.
- ORCID HTTP 404, 409 and 410 are recorded as `miss`.
- Limits: a source stops after 20 failed requests in a row or at once on HTTP 401/403. Responses over 8 MiB count as failures.

RISKS:
1. The keyed OpenAlex request form is UNVERIFIED. I used the `api_key` query parameter (`OPENALEX_KEY_PARAM` in the script). The older sample script used a bearer header, and no OpenAlex docs page was fetched. The keyless path, which is the planned run, does not use it. A wrong form would show as HTTP 401/403 and stop the source at once. The URL and key are redacted from every message. This is listed in the manifest's unresolved questions.
2. `select` on a single-entity GET (`/works/doi:...`) is assumed to work. It is untested against the live API. If `select` is ignored, records are still trimmed locally, only larger. If it is rejected, the run stops after 20 failures. A smoke test is cheap: `--i-approve-network --max-dois 20 --out-root <scratch dir>`.
3. A crash between the data-member write and the index write would re-fetch and duplicate at most 100 records on resume. The data write comes first so nothing is lost. A duplicate would be a repeated line of the same work.
4. The dry-run shows 44,887 homepages with an ORCID link. `counts.json` says 44,888 (`homepage_records_with_orcid`). That count probably used a looser pattern, and I did not investigate the one-record gap. Distinct homepage ORCIDs are 46,415. Only 2,000 are fetched, so this does not matter for the run.
5. J02 reading `.gz` input is Hadoop's job. I did not test it. A gzip file is not splittable, so each file is read as one split.
6. The shell guard blocked one early compound command with an "X1 pipe-to-shell" false positive. It was only a `ls | grep` chain. I replaced it with plain commands and nothing was worked around.

MANUAL ACTION REQUIRED (human):
- Run the two commands above in a plain shell, at the A1 gate. Optionally set `SCHOLARCHAIN_CONTACT_EMAIL` first.
- After the fetch, fill the PENDING fields in each `tier_main_snapshot` block of `dataset-manifest.yaml` from `datasets/raw/fetch-receipt.json`, or ask dataset-engineer to do it from the receipt. Fields: retrieval_date, record_count, miss_count, sha256.
- An upload to S3 is a human AWS write. No script uploads anything. The manifest lists the target prefixes.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: A1 human fetch (dry-run, then the real run). Then the receipt exists, manifest PENDING fields are filled, and A3 can start.

Dataset table:

| Dataset | Snapshot | License | Size estimate | Checksum | Source of each fact |
|---|---|---|---|---|---|
| OpenAlex tier-main | `openalex-api.tier-main.v1` | CC0, status CITED; P3-10 VERIFIED | 75,938 DOIs requested; size unknown until the fetch (earlier sample: 14 to 21 KB raw per work) | PENDING, from the receipt | License and limits: openalex.org/about and help.openalex.org, as quoted in E3 and checked by the human on 2026-11-12 (I fetched nothing). DOI count: my dry-run on the tier-main bz2. Size: earlier manifest measurement. |
| Crossref tier-main | `crossref-api.tier-main.v1` | No license identifier. Crossref says almost none of the metadata is subject to copyright (existing cited fact). | At most 3,000 records | PENDING | Existing manifest citations. Cap from E3. |
| ORCID tier-main | `orcid-public-api-v3.0.tier-main.v1` | Public Client Terms of Service limited license (existing cited fact). Redistribution beyond the private repository is still open. | At most 2,000 records, trimmed per P3-9 | PENDING | Existing manifest citations. Cap from E3. |
| DBLP tier-main (input) | `dblp.xml.2026-11-01` | CC0 | 11,477,676 bytes bz2; 101,934 works | sha256 778929998703d95f52df20b63075fe9e432130ad27d48b55be2f9e8a8ff862ad | Computed by my dry-run. Source file `datasets/raw/dblp/2026-11-01/subsets/tier-main/dblp-tier-main.xml.bz2`. |

Linkage keys: doi (lower-cased), openalex W/A/I IDs, orcid, dblp homepages. These are unchanged and cited in the manifest.

Unresolved dataset questions:
1. The keyed OpenAlex request form (the `api_key` parameter) is not checked against the OpenAlex docs (risk 1).
2. `select` on a single-entity OpenAlex GET is not tested live (risk 2).
3. Whether the ORCID sample or fetched data may be redistributed beyond the private repository under the Public Client Terms (existing question, still open for a human or legal call).
4. The exact help.openalex.org page URLs behind the E3 facts. The work order named only the site, so the manifest cites the site and says the human checked it.
5. The one-record gap between my homepage-ORCID count (44,887) and `counts.json` (44,888) (risk 4).
6. The DOI case rule stays UNVERIFIED (existing).
