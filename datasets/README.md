# datasets/

Owner: dataset-engineer. The manifest `dataset-manifest.yaml` is the source of truth.

| Path | Tracked | Content |
|---|---|---|
| `dataset-manifest.yaml` | yes | DBLP, OpenAlex, Crossref, ORCID: license, snapshot, caps, linkage keys, samples |
| `schemas/` | yes | schema notes and linkage-key tables per source |
| `samples/` | yes | small legal samples, each listed with sha256 in the manifest |
| `scripts/` | yes | `fetch_samples.py`, `download_dblp.sh`, `validate_manifest.py` |
| `raw/`, `downloads/`, `snapshots/` | no (gitignored) | request cache and log, full downloads. The cache keeps FULL responses (abstracts, ORCID biographies and keywords). It is never committed or uploaded, the scripts never overwrite it, and the human may delete it. Committed samples drop all of those. |

Commands (none needs a secret):

- Run every script from the repository root as `python3 -B datasets/scripts/<script>.py` (no bytecode is written).
- `python3 -B datasets/scripts/validate_manifest.py` validates the manifest offline;
  `python3 -B datasets/scripts/test_validate_manifest.py` tests it and the ORCID rule.
- `python3 -B datasets/scripts/fetch_samples.py` bounded sample mode: at most 50 requests per source per run,
  1 request/second, cached, so a second run makes no request. Never downloads a corpus.
- `bash datasets/scripts/download_dblp.sh` prints the plan and the `aws s3 cp` commands. A full download needs
  `--full`, human approval, human-supplied URLs, checksums and a byte cap. Uploads are done by the human.
