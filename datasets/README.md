# datasets/

Owner: dataset-engineer. The manifest `dataset-manifest.yaml` is the source of truth.

| Path | Tracked | Content |
|---|---|---|
| `dataset-manifest.yaml` | yes | DBLP, OpenAlex, Crossref, ORCID: license, snapshot, caps, linkage keys, checksums, samples |
| `schemas/` | yes | schema notes and linkage-key tables per source |
| `samples/` | yes | small legal samples, each listed with sha256 in the manifest (DBLP: one real, one synthetic) |
| `subsets/` | yes | `rule.yaml` (subset rule: Option D venue list APPROVED by decision P4-5, year tiers small, main, large, plus the sampled tier-tiny of rule v3), `venue-options.yaml` and `venue-proposal.md` (candidate venue sets with measured counts) |
| `scripts/` | yes | `fetch_samples.py`, `download_dblp.sh`, `validate_manifest.py`, `dblp_stream.py`, `extract_dblp_real_sample.py`, `make_dblp_subsets.py`, `count_dblp_venues.py`, `analyze_venue_options.py`, `fetch_enrichment.py`, `enrichment_coverage.py` (D2) and the tests (`test_*.py`, including `test_enrichment_coverage.py`) |
| `coverage/` | yes | `enrichment-coverage.json` and `.md`: slice-level coverage of the Phase 5 enrichment for tier-tiny, tier-small and tier-main (decision D2), written by `scripts/enrichment_coverage.py` |
| `raw/`, `downloads/`, `snapshots/` | no (gitignored) | the pinned DBLP dump and DTD (`raw/dblp/2026-11-01/`), derived venue tables, request cache and log. The cache keeps FULL responses (abstracts, ORCID biographies and keywords). It is never committed or uploaded, the scripts never overwrite it, and the human may delete it. Committed samples drop all of those. |

Commands (the scripts below read local files and need no secret; the only network or AWS steps are the human-only ones
named in each bullet and collected under "Human-only AWS steps" at the end of this list):

- Run every script from the repository root as `python3 -B datasets/scripts/<script>.py` (no bytecode is written).
- `python3 -B datasets/scripts/validate_manifest.py` validates the manifest offline (`--verify-raw` also recomputes the
  sha256 of the raw dump and DTD); `python3 -B datasets/scripts/test_validate_manifest.py` tests it and the ORCID rule.
- `python3 -B datasets/scripts/test_make_dblp_subsets.py` tests the subset script and the record scanner on the real sample.
- `python3 -B datasets/scripts/extract_dblp_real_sample.py` shows (dry run) how the real sample is selected from the
  pinned dump; `--write` writes it. The dump is read, never modified.
- `python3 -B datasets/scripts/make_dblp_subsets.py` dry-run counts for the tiers in `subsets/rule.yaml`; `--write`
  is refused until the venue list is APPROVED by the human (P3-8). It reads the whole dump.
- `tier-tiny` (decision D1, phase 15, rule `dblp-subset-v3`) is a sampled tier: the 10,000 works of `tier-small` with the
  lowest sha256 of the DBLP record key (UTF-8, hex ascending, ties by key), in dump order. It was cut with
  `python3 -B datasets/scripts/make_dblp_subsets.py --write --only tier-tiny`. `--only` writes just that tier and its
  `counts-tier-tiny.json`, and refuses when the output exists, so the three year tiers are never rewritten. Result:
  10,000 works, 1,809,697 bytes, sha256 `a37c46b7416cf047568051b4ebbe3dfbb14d95e8284cf0090f1c2a217fdc8739`
  (`dataset-manifest.yaml`, `subset_rule.tiers_estimates`).
  The upload of this file is a human-only AWS step (see "Human-only AWS steps" below).
- `python3 -I datasets/scripts/enrichment_coverage.py` (decision D2) writes `coverage/enrichment-coverage.json` and `.md`:
  the slice-level coverage of the Phase 5 tier-main enrichment for tier-tiny, tier-small and tier-main. Offline and
  read-only; it refuses when an input file is missing or its sha256 differs from the pinned value. Tests:
  `python3 -I -B datasets/scripts/test_enrichment_coverage.py`.
- `python3 -B datasets/scripts/count_dblp_venues.py` and `analyze_venue_options.py` produced `subsets/venue-proposal.md`.
- `python3 -B datasets/scripts/fetch_samples.py` bounded sample mode: at most 50 requests per source per run,
  1 request/second, cached, so a second run makes no request. Never downloads a corpus.
- `python3 -B datasets/scripts/fetch_enrichment.py --dry-run` (phase 5, decisions E3 and E4) reads the tier-main bz2
  locally and prints the request counts and a time estimate; no network call. The real fetch needs
  `--i-approve-network`, is run by the human, takes hours, resumes after an interruption, and writes gzip JSONL under
  `raw/<source>/<label>/` (`openalex-api.tier-main.v1`, `crossref-api.tier-main.v1`,
  `orcid-public-api-v3.0.tier-main.v1`) and `raw/fetch-receipt.json`. `OPENALEX_API_KEY` (name only) switches OpenAlex to
  batched calls. Crossref (decision P5-1, amending E3) fetches the OpenAlex misses plus the first N tier-main DOIs in
  sha256(normalized DOI, UTF-8) byte order (`--crossref-sample N`, default 3000, N >= 0, 0 = misses only), misses
  first, then the sample; the cap of 3,000 keeps the first 3,000 of that list and is never raised; 1 request/second.
  Plan output and `fetch-receipt.json` (`receipt_version` 2, `crossref_selection`) show misses, sample, overlap and
  the count kept after the cap. `python3 -B datasets/scripts/test_fetch_enrichment.py` tests it offline with a fake HTTP layer.
- `bash datasets/scripts/download_dblp.sh` prints the plan and the `aws s3 cp` commands. A full download needs
  `--full`, human approval, human-supplied URLs, checksums and a byte cap. Uploads are done by the human.

Human-only AWS steps (an agent never runs these; they are outside the offline command list above). Plain shell, repository
root. The bucket name comes from Terraform, the manifest placeholder is `${SCHOLARCHAIN_BUCKET_RAW}`, and the raw prefix is `raw/`.

- Upload `tier-tiny` (AWS write, admin profile):
  `RAW="$(terraform -chdir=infra/terraform/envs/course output -json bucket_names | jq -r .raw)"` then
  `AWS_PROFILE=scholarchain aws s3 cp datasets/raw/dblp/2026-11-01/subsets/tier-tiny/dblp-tier-tiny.xml.bz2 "s3://${RAW}/raw/dblp/dblp.xml.2026-11-01/subsets/tier-tiny/dblp-tier-tiny.xml.bz2"`.
- Check it afterwards (read-only profile; expect `ContentLength` 1809697):
  `AWS_PROFILE=scholarchain-ro aws s3api head-object --bucket "${RAW}" --key raw/dblp/dblp.xml.2026-11-01/subsets/tier-tiny/dblp-tier-tiny.xml.bz2 --query ContentLength`.
