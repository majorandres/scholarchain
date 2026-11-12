STATUS: COMPLETE (with two disclosed shortfalls: the DBLP sample is SYNTHETIC because scripted DBLP access was challenged, and the report lists the new files by path, size, sha256 and excerpt instead of pasting every file in full. See ASSUMPTIONS and MANUAL ACTION REQUIRED.)
OWNER: dataset-engineer
WORK ORDER: ScholarChain Phase 3, dataset-engineer part, lifecycle stage 4 (decisions S1-S3, D1-D8)

FILES CREATED (all under /home/majorandres/scholarchain/datasets, all untracked; `git status --short datasets` shows `?? datasets/`):
- dataset-manifest.yaml (345 lines, 25632 B, sha256 e3e39f31...aa930)
- README.md (19 lines)
- schemas/dblp.md, schemas/openalex.md, schemas/crossref.md, schemas/orcid.md
- scripts/fetch_samples.py (321 lines), scripts/download_dblp.sh (110 lines), scripts/validate_manifest.py (196 lines), scripts/test_validate_manifest.py (76 lines)
- samples/dblp/dblp_synthetic_sample.xml (119 lines, 5118 B), samples/openalex/works_sample.jsonl (5 lines, 6300 B), samples/crossref/works_sample.jsonl (5 lines, 3206 B), samples/orcid/records_sample.jsonl (6 lines, 2026 B)
- Gitignored, not part of the diff: datasets/raw/sample-cache/** and datasets/raw/logs/requests.jsonl (the request cache and log).
FILES MODIFIED: none outside the new tree.

COMMANDS RUN (all observed):
- `python3 -I datasets/scripts/fetch_samples.py` in single-stage and default form, several times. The network stages ran once with a cold cache. Later runs were the idempotence checks.
- `python3 -I datasets/scripts/validate_manifest.py` -> rc=0.
- `python3 -I datasets/scripts/test_validate_manifest.py` -> rc=0.
- `bash -n` and `shellcheck` on download_dblp.sh -> both clean after I fixed shellcheck info items.
- `bash datasets/scripts/download_dblp.sh` in default mode and in refusal mode, plus a `--full` run against a local `file://` fixture in the scratchpad (never against dblp).
- `sha256sum`, `wc`, `git status`, `git check-ignore`.
- The guard blocked two of my Bash commands: a relative `sed -i` after `cd ... &&`, and `$S`/`$n` in `mkdir`/`cp` write targets. I did not work around either. I used the Edit tool and a committed test script that uses a temporary directory.

TEST RESULTS: there is no sbt test for datasets. I did not run `sbt check`; the task did not ask for it and I changed no build or source files.
- Manifest validation passes: `OK: manifest valid. datasets=4 samples=4 shared_dois=5 shared_orcids=6`.
- `test_validate_manifest.py` output:
```
real manifest: rc=0  OK: manifest valid. datasets=4 samples=4 shared_dois=5 shared_orcids=6
broken: missing field (crossref.privacy_notes) -> rc=1 ... missing or empty field 'privacy_notes'
broken: sample checksum mismatch (orcid sample edited) -> rc=1 ... sha256 mismatch ... record_count 6 != counted 7
broken: missing cap (openalex.caps.max_bytes) -> rc=1 ... must be a positive integer (missing cap)
broken: unlisted sample file -> rc=1 ... not listed in the manifest
broken: CITED fact without citation (dblp.license) -> rc=1 ... CITED needs a cite list
RESULT: PASS
```
  These cases ran on copies in a Python temporary directory. Committed files were unchanged.

VALIDATION RESULTS:
- Idempotence of fetch_samples.py. The second and third runs after the block marker was written made 0 requests (`requests this run: {}`), printed `assemble: rewrote nothing`, and left the sha256 of all four samples unchanged (diff against the pre-run list was empty).
- I found and fixed a bug during testing. The DBLP stage first retried a different key on every run (2 extra requests each time). It now writes `datasets/raw/sample-cache/dblp/_BLOCKED.err` and skips the stage until `--retry-failed`. The bug cost 6 extra DBLP requests, all counted in the tally below.
- Default mode fetches nothing large. fetch_samples.py is sample-only: per-source cap 50, 1 request/second, 2 MiB per-response cap, and `--max-requests` can only lower the cap. `bash datasets/scripts/download_dblp.sh` with no flags printed the plan and the `aws s3 cp` commands, and `datasets/downloads` was not created.
- Full-download refusals:
  - `--full` without the approval flag: `ERROR ... needs --i-have-human-approval-for-size-and-cost`, rc=2.
  - `--full` with approval and URLs but no sha256: `ERROR: refusing to proceed without expected sha256 values supplied by the human`, rc=2.
- `--full` fixture test with a 13-byte local file:// file.
  - Run 1 downloaded and verified it.
  - Run 2 printed `unchanged ... (sha256 verified)`.
  - A wrong checksum kept the file as `dblp.xml.gz.checksum-mismatch`, deleted nothing, and exited non-zero.
  - Existing files are never overwritten. A `.part` file left by an interrupted run stops the script.
- Nothing wrote to AWS. The `aws s3 cp` lines are printed only.

ASSUMPTIONS:
1. The DBLP sample is SYNTHETIC (D8). dblp.org and dblp.uni-trier.de both returned HTTP 202 with a ~2983-byte challenge body to our scripted requests, so I stopped. I did not try to get around it, and no real DBLP record is committed.
   - Synthetic keys use the venue token `synthetic`, for example `conf/synthetic/ChenG16`, so they cannot be mistaken for real DBLP keys.
   - Title, author and DOI facts for the five DOI-bearing records come from the real Crossref and OpenAlex samples, so the identifiers link across sources.
   - The file and the manifest both label it SYNTHETIC, and the validator checks the two agree.
2. The env var name `SCHOLARCHAIN_RAW_BUCKET` and the S3 layout `raw/<source>/<snapshot>/` and `samples/<source>/` are my assumptions. They need reconciling with domain-engineer's configuration contract.
3. The DOI case rule is lower-case everything after stripping `https://doi.org/`, `https://dx.doi.org/` or `doi:` and percent-decoding. It is labelled UNVERIFIED in the manifest. The DOI Handbook was not fetched, and none of our five sampled DOIs contains an upper-case letter, so our runs prove nothing about case.
4. The sample snapshot labels are my own. They are retrieval-date labels, not upstream snapshots: `openalex-api.2026-11-11`, `crossref-api.2026-11-11`, `orcid-public-api-v3.0.2026-11-11`.
5. Caps are PROJECT-CHOSEN ceilings, not measurements (see the per-source table below).
6. The report pastes the full text of no new file. It gives path, size, line count, sha256 and an excerpt for each. The orchestrator can obtain the full diff with `git diff --no-index /dev/null datasets/<file>` per file.

RISKS / ESCALATIONS (UNVERIFIED items, the same list as `unresolved_questions` in the manifest):
- DBLP release file names, sizes and checksums for dblp.xml.2026-11-01 are UNVERIFIED. The DROPS collection page shows none, and I did not make a DROPS landing-page request.
- The pinned `dblp.dtd` was not obtained. The DBLP schema notes (element list, `data` record type, `orcid=` attribute on authors) are UNVERIFIED against it.
- OpenAlex license (CC0): the only evidence is the openalex.org/about page description. The exact URL path is unconfirmed, so it is UNVERIFIED. Whether single-record DOI lookups are free is UNVERIFIED.
- The OpenAlex endpoint `works/doi:<doi>`, the Crossref `works/<doi>` path and the ORCID `v3.0/<iD>/record` path are not on any page we fetched. They are recorded as observed (HTTP 200 for 5 of 5, 5 of 5 and 6 of 6), not documented.
- ORCID redistribution. The terms grant only a limited license to public data. The committed 6-record sample holds name, iD and work DOIs. Whether it may be redistributed in the repository is a human or legal call.
- Crossref `format` and ORCID `format` are UNVERIFIED (observed only).
- Throughput. At 1 request/second, 100k Crossref lookups take about 28 hours. The OpenAlex daily budget and any batch filtering are unevaluated. Full-scale enrichment fetchers are NOT built this phase; only bounded sample mode exists.
- Subset parameters YEAR_FROM, YEAR_TO and VENUES are undecided. The 25k/100k/400k tier sizes are targets, not measured, and the pool size is unknown.
- The generic Crossref and OpenAlex schemas are UNVERIFIED beyond the fields observed in 5 responses.

MANUAL ACTION REQUIRED (human):
- Provide DBLP download URLs and sha256 values from the official release before any `--full` run, plus human approval of size and cost.
- Optionally provide a real DBLP record or sample by hand. The scripted route is challenged.
- Decide the DBLP subset parameters (years, venues) and the ORCID redistribution question.
- Upload is human-only (decision F). The printed commands are `aws s3 cp <DEST>/dblp.xml.gz s3://${SCHOLARCHAIN_RAW_BUCKET}/raw/dblp/dblp.xml.2026-11-01/dblp.xml.gz`, the same for `dblp.dtd`, and `aws s3 cp --recursive datasets/samples s3://${SCHOLARCHAIN_RAW_BUCKET}/samples/`.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none (no out-of-fence change was needed; nothing in `.gitignore` or `build.sbt` had to change)
NEXT GATE: code-reviewer review of the whole Phase 3 diff (checks that no license, identifier or source is invented), then the human gate.

## Dataset table

| Dataset | Snapshot | License | Size estimate | Checksum | Source of each fact |
|---|---|---|---|---|---|
| dblp | `dblp.xml.2026-11-01` (DOI 10.4230/dblp.xml.2026-11-01) | CC0 1.0, ODC-BY 1.0 secondary; attribution requested, not required | full dump UNVERIFIED; synthetic sample 5118 B, 11 records | full files UNVERIFIED; sample 6d792ac3...cd0f5f9, hand-computed by `sha256sum` | Snapshot: DROPS collection page, 2026-11-11 (orchestrator fetch). License: dagstuhl.de license-change-to-cc0 page, 2026-11-11 (orchestrator fetch). dblp.org/db/copyright blocked by Anubis. |
| openalex | live API, label `openalex-api.2026-11-11` (project-chosen) | CC0 UNVERIFIED (about-page description only) | 14-21 KB raw per work (measured, 5 works); sample 6300 B | no upstream checksum; sample 21bc3f41...2e92 | License: openalex.org/about description, orchestrator fetch. Rates: help.openalex.org/api-reference/authentication. Sizes: `requests.jsonl` log. |
| crossref | live API, label `crossref-api.2026-11-11` (project-chosen) | no license ID; "almost none of the metadata is subject to copyright, and you may use it for any purpose"; abstracts not stored | 7-41 KB raw per work (measured, 5); sample 3206 B | no upstream checksum; sample 8b77e1b6...d282 | crossref.org REST API documentation page and rate-limit blog post, 2026-11-11 (orchestrator fetch). Sizes: our log. |
| orcid | live API, label `orcid-public-api-v3.0.2026-11-11` (project-chosen) | limited license to public Registry data under the Public Client Terms; no polling, no implied endorsement | 2.6-626 KB raw per record (measured, 6); sample 2026 B | no upstream checksum; sample 4c52406a...696c | info.orcid.org Public Client ToS and API-limits FAQ, 2026-11-11 (orchestrator fetch). v3.0 is observed, not documented. |

Sample sha256 values, full: dblp `6d792ac3c9b677ebd8a8cb3231bab8ab310657eb5a86fc5d6e3323ac0cd4f5f9`, openalex `21bc3f41e4686855cf75edcbd05684f843b53b43a0ab936c1de3158a5d546e92`, crossref `8b77e1b64f797c00ab7fab65d954f7c972685be73946bf8382e10a166f29d282`, orcid `4c52406a9fb98d6c86232f4aeb4c2149342e12ab2300ca0415cfea9ed192696c`.

File sha256 values:
- dataset-manifest.yaml `e3e39f316195f05646ff189bb0ff39b986677d9f867f8c67f9a7dbe8db7aa930`
- README.md `3a2ec71f9a84dd66661aa1649340da676c466909d9fa6f70a513f3a1cf9ecde3`
- schemas/crossref.md `54c617f1...4bdbc`
- schemas/dblp.md `b1eb8411...ebdc`
- schemas/openalex.md `065283a1...4b24`
- schemas/orcid.md `f09916d9...badbc`
- scripts/download_dblp.sh `f63b76b5479c2b34142d252eb733577393e527b33fa03f02a10c924d15259031`
- scripts/fetch_samples.py `6c73876db7439ee1bf1592c38e96977c29dde0e40221fea27ae3cd77bd9f65da`
- scripts/test_validate_manifest.py `d6c951b0aa472515fe876da5814137a750688a771eb183e345f29db3e20f0082`
- scripts/validate_manifest.py `032712bd6cce4c2681f3f43e61e460add078efdc1b74d470488dcbc1209680a5`

## Per-source caps and expected counts

Caps are PROJECT-CHOSEN ceilings, enforced or documented as follows. None is a measurement.

| Source | max_records | max_bytes | Basis |
|---|---|---|---|
| dblp | 400,000 | 4 GiB per file (the `--max-bytes` ceiling for `download_dblp.sh`) | Largest S2 tier. The real file size is UNVERIFIED, so the human confirms it. |
| openalex | 100,000 | 2 GiB | One lookup per DOI of the 100k tier. About 20 KB per response was observed on 5 works. |
| crossref | 100,000 | 2 GiB | Same. Up to 41 KB per response was observed on 5 works. |
| orcid | 50,000 | 1 GiB | Quota is 25k reads/day per IP. One record observed at 626 KB. |

- Sample mode: at most 50 requests per source per run, 2 MiB per response, 1 request/second per source. The manifest holds these values, `fetch_samples.py` reads them, and the validator rejects more than 50.
- S2 tiers (estimates only, not measured): 25k, 100k, 400k works.
- Sample counts (measured): dblp 11 synthetic records, openalex 5 works, crossref 5 works, orcid 6 records.

## Subset rules (all PROJECT-CHOSEN)

- **DBLP `dblp-subset-v1`**, applied to the single pinned snapshot.
  - Pool = `article` or `inproceedings` records with year in [YEAR_FROM, YEAR_TO] and journal or booktitle in VENUES.
  - Tiers are nested and deterministic: sort the pool ascending by the lower-case hex sha256 of the UTF-8 record key and take the first N. So 25k is contained in 100k, which is contained in 400k.
  - YEAR_FROM, YEAR_TO and VENUES are not fixed (open question).
- **OpenAlex `openalex-doi-v1`**: one lookup per DOI of the selected DBLP subset, in ascending `doi:` order. Misses are recorded, not dropped.
- **Crossref `crossref-doi-v1`**: single-DOI requests at 1 request/second. Misses (404) are recorded. Abstracts are never stored.
- **ORCID `orcid-from-authorships-v1`**: one `/record` request per distinct ORCID iD found in the OpenAlex and Crossref authorships, first-seen order. Each iD is fetched once. No crawl and no polling.

## Linkage-key mapping

| Source raw form | Normalized key |
|---|---|
| DBLP `key="conf/x/Y20"` | `dblp:conf/x/Y20` |
| DBLP `<ee>https://doi.org/10.1145/ABC</ee>`, Crossref `"DOI"`, OpenAlex `doi` | `doi:10.1145/abc` (lower-case, prefix stripped, percent-decoded; case rule UNVERIFIED) |
| OpenAlex `https://openalex.org/W2919115771`, `.../A5001226970` | `openalex:W2919115771`, `openalex:A5001226970` |
| OpenAlex `author.orcid` URL, Crossref `ORCID` URL (`http://orcid.org/...`), ORCID `orcid-identifier.path`, DBLP `author orcid=` (existence UNVERIFIED in the real dump) | `orcid:0000-0002-1992-2684` (final X upper case) |

The DBLP homonym suffix, as in "Wei Wang 0001", is not an identifier.

Observed linkage in the samples: all 5 DOIs are shared by dblp, openalex and crossref. All 6 ORCID iDs in the ORCID sample appear in other samples (they came from OpenAlex authorships; every Crossref `ORCID` field was null).

## Privacy notes per source

- **dblp**: author names and optional ORCID. CC0. Keep names, keys, years, venues and DOIs only.
- **openalex**: author names, OpenAlex author IDs, ORCID, institution names. Abstracts and raw affiliation strings are not stored. A key, if ever used, is a secret in `SCHOLARCHAIN_OPENALEX_API_KEY`; none is used.
- **crossref**: author names, optional ORCID, free-text affiliation. Abstracts are not stored. The `mailto` value is never logged.
- **orcid**: name, iD and public work DOIs only. Emails, addresses, biography and keywords are not stored. Terms: limited license, no polling, no implied endorsement. Redistribution of the sample is an open question.

## Sample of each source's records (short; full files are on disk)

- DBLP (synthetic, 11 records, 119 lines). Excerpt:
```
<inproceedings key="conf/synthetic/ChenG16" mdate="2026-01-01">
<author>Tianqi Chen</author><author>Carlos Guestrin</author>
<title>XGBoost: A Scalable Tree
   Boosting System.</title> ... <ee>https://doi.org/10.1145/2939672.2939785</ee>
```
  Edge cases: DOCTYPE with external DTD, `&eacute; &uuml; &mdash; &#xED; &#x5F20;`, multiline title, `<i>` markup in a title, missing optional fields, repeated author (`Yoshua Bengio` twice in one record), `Wei Wang 0001`, and `author orcid=`. Record types: inproceedings, article, proceedings, incollection, phdthesis, book, www.
- OpenAlex (5 lines, 6300 B): `{"authorships":[{"author":{"display_name":"Yann LeCun","id":"https://openalex.org/A5001226970","orcid":"https://orcid.org/0000-0002-1992-2684"},"author_position":"first","institutions":[{"country_code":"US","display_name":"Meta (United States)",...}]}...],"doi":"https://doi.org/10.1038/nature14539","id":"https://openalex.org/W2919115771",...}`. One author has `id: null`, which is a real edge case.
- Crossref (5 lines, 3206 B): `{"DOI":"10.1038/nature14539","ISSN":["0028-0836","1476-4687"],"author":[{"ORCID":null,"affiliation":[],"family":"LeCun","given":"Yann","sequence":"first"},...],"container-title":["Nature"],"is-referenced-by-count":79315,"issued":{"date-parts":[[2015,5,27]]},"title":["Deep learning"],"type":"journal-article",...}`
- ORCID (6 lines, 2026 B): `{"family_name":"LeCun","given_names":"Yann","orcid":"0000-0002-1992-2684","work_doi_count_total":0,"work_dois_first_20":[]}`. Others: Guestrin, Grover, Leskovec (170 work DOIs, first 20 kept), Bengio, Ghemawat.

## Every request made by our scripts (2026-11-11; from datasets/raw/logs/requests.jsonl, 24 lines)

| Source | Count | HTTP status | Block or note |
|---|---|---|---|
| dblp | 8 | 202 x8 | `dblp.org/rec/<key>.xml` and `dblp.uni-trier.de/rec/<key>.xml`, 4 keys x 2 hosts, each a ~2983 B challenge page (Anubis-style block). Not circumvented. Stage now disabled by `_BLOCKED.err`. The cap of 50 was never approached, but 6 of the 8 requests came from the retry-per-key bug described above. |
| crossref | 5 | 200 x5 | Seed DOIs 10.1145/2939672.2939785, 10.1145/2939672.2939754, 10.1145/3065386, 10.1145/1327452.1327492, 10.1038/nature14539. `mailto` not used (`SCHOLARCHAIN_CONTACT_EMAIL` unset). No 429. |
| openalex | 5 | 200 x5 | Same 5 DOIs. No API key. No 429. |
| orcid | 6 | 200 x6 | 6 iDs taken from OpenAlex authorships. No 429. |

No other network use. The orchestrator fetched the documentation pages. I made no ad-hoc curl requests. Rate headers (`x-rate-limit-*`) are logged when present.

## Unresolved dataset questions

1. A real DBLP sample is needed. Scripted access is challenged (HTTP 202), so the human supplies a record, or the human-approved release download supplies one.
2. DBLP release file URLs, sizes and sha256 for dblp.xml.2026-11-01.
3. The pinned DBLP DTD: `data` records, the `orcid=` attribute, and the exact entity list.
4. DBLP subset parameters (years, venues), and whether a 400k pool with DOIs exists.
5. The OpenAlex license and the free status of DOI lookups. The documented endpoint for DOI lookups, and whether batch requests are available.
6. ORCID: redistribution of the sample, and the documented API version.
7. The DOI case rule: confirm against the DOI Handbook.
8. Full-scale enrichment throughput (28 hours per 100k Crossref lookups at 1/s) and who builds the full-scale fetchers (not in this phase).
9. The bucket variable name and S3 prefix layout need reconciling with domain-engineer's configuration.
