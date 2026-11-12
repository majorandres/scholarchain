# datasets/

Owner: dataset-engineer. The manifest `dataset-manifest.yaml` is the source of truth.

| Path | Tracked | Content |
|---|---|---|
| `dataset-manifest.yaml` | yes | DBLP, OpenAlex, Crossref, ORCID: license, snapshot, caps, linkage keys, checksums, samples |
| `schemas/` | yes | schema notes and linkage-key tables per source |
| `samples/` | yes | small legal samples, each listed with sha256 in the manifest (DBLP: one real, one synthetic) |
| `subsets/` | yes | `rule.yaml` (subset rule: Option D venue list APPROVED by decision P4-5, tiers small, main, large), `venue-options.yaml` and `venue-proposal.md` (candidate venue sets with measured counts) |
| `scripts/` | yes | `fetch_samples.py`, `download_dblp.sh`, `validate_manifest.py`, `dblp_stream.py`, `extract_dblp_real_sample.py`, `make_dblp_subsets.py`, `count_dblp_venues.py`, `analyze_venue_options.py` and the tests |
| `raw/`, `downloads/`, `snapshots/` | no (gitignored) | the pinned DBLP dump and DTD (`raw/dblp/2026-11-01/`), derived venue tables, request cache and log. The cache keeps FULL responses (abstracts, ORCID biographies and keywords). It is never committed or uploaded, the scripts never overwrite it, and the human may delete it. Committed samples drop all of those. |

Commands (none needs a secret, none uses the network):

- Run every script from the repository root as `python3 -B datasets/scripts/<script>.py` (no bytecode is written).
- `python3 -B datasets/scripts/validate_manifest.py` validates the manifest offline (`--verify-raw` also recomputes the
  sha256 of the raw dump and DTD); `python3 -B datasets/scripts/test_validate_manifest.py` tests it and the ORCID rule.
- `python3 -B datasets/scripts/test_make_dblp_subsets.py` tests the subset script and the record scanner on the real sample.
- `python3 -B datasets/scripts/extract_dblp_real_sample.py` shows (dry run) how the real sample is selected from the
  pinned dump; `--write` writes it. The dump is read, never modified.
- `python3 -B datasets/scripts/make_dblp_subsets.py` dry-run counts for the tiers in `subsets/rule.yaml`; `--write`
  is refused until the venue list is APPROVED by the human (P3-8). It reads the whole dump.
- `python3 -B datasets/scripts/count_dblp_venues.py` and `analyze_venue_options.py` produced `subsets/venue-proposal.md`.
- `python3 -B datasets/scripts/fetch_samples.py` bounded sample mode: at most 50 requests per source per run,
  1 request/second, cached, so a second run makes no request. Never downloads a corpus.
- `bash datasets/scripts/download_dblp.sh` prints the plan and the `aws s3 cp` commands. A full download needs
  `--full`, human approval, human-supplied URLs, checksums and a byte cap. Uploads are done by the human.
