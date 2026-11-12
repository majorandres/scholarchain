# Phase 03: orchestrator reconciliation of the two agent reports

Inputs: agent-report-dataset.md and agent-report-domain.md, both saved verbatim. Checked against datasets/dataset-manifest.yaml, modules/core/src/main/resources/scholarchain-defaults.conf, scholarchain.conf and StableIds.scala, as of 2026-11-11.

Orchestrator check: `python3 -I datasets/scripts/validate_manifest.py` printed `OK: manifest valid. datasets=4 samples=4 shared_dois=5 shared_orcids=6` and exited 0. The `sha256sum` values of the four samples equal those in the manifest and the dataset report.

## Consistent between the two reports
- Source tokens `dblp`, `openalex`, `crossref`, `orcid`. Core adds `scholarchain` for derived records.
- Namespaces `dblp:`, `doi:` (lower-case), `openalex:` (letter plus digits) and `orcid:` (16 characters).
- The DBLP snapshot label `dblp.xml.2026-11-01`.
- OpenAlex `https://openalex.org/` and ORCID `https://orcid.org/` URL forms are stripped by both.
- No secret values. The OpenAlex key and the LLM keys are names or secret IDs only.

## Mismatches, routed as repair-01

| # | Mismatch | Evidence | Owner | Repair |
|---|---|---|---|---|
| R-1 | Dataset caps differ | Manifest: dblp 400000 records and 4294967296 bytes; openalex 100000 and 2147483648; crossref 100000 and 2147483648; orcid 50000 and 1073741824. Core defaults: dblp, openalex and crossref 400000 and 3221225472; orcid 100000 and 1073741824 (domain-engineer assumption 3 calls them invented placeholders and names the manifest as the authority) | domain-engineer | Set core's defaults to the manifest values. A test pins them |
| R-2 | ORCID raw forms | The manifest's linkage keys list the Crossref form `http://orcid.org/…` and "final X upper case". `StableIds.normalizeOrcid` strips only `https://orcid.org/` and does not upper-case a final `x`, so `researcherIdFromExternal("orcid", "http://orcid.org/…")` throws | domain-engineer | Accept the `http://` form and upper-case the check character |
| R-3 | DOI percent-decoding | The manifest's DOI rule says "percent-decoding". `StableIds.normalizeDoi` does not decode | domain-engineer and dataset-engineer | Both use one rule: percent-decode only the URL forms (`http(s)://(dx.)doi.org/`), strictly (`%XX` as UTF-8, `+` unchanged, a malformed escape rejected), then lower-case. A bare or `doi:` form is not decoded. Core implements and tests this. The manifest states the same rule (still UNVERIFIED against the DOI Handbook) |
| R-4 | Bucket variable | The manifest and download_dblp.sh use `SCHOLARCHAIN_RAW_BUCKET` and the prefixes `raw/<source>/<snapshot>/` and `samples/<source>/`. Core has one `SCHOLARCHAIN_DATA_BUCKET` with `prefixes.raw` (default `raw/`, override `SCHOLARCHAIN_PREFIX_RAW`) and no samples prefix | dataset-engineer | Use `SCHOLARCHAIN_DATA_BUCKET` and the raw prefix (`SCHOLARCHAIN_PREFIX_RAW`, default `raw/`). Samples go under `<raw prefix><source>/<sample snapshot label>/`. No new configuration key |
| R-5 | Citation does not support its claim | Manifest `datasets.openalex.format` has status CITED, but its only citation is the authentication page, and the note itself says that page does not cover the format | dataset-engineer | Change the status to MEASURED (observed in the run) or UNVERIFIED |

## Not routed: for the human gate
- Enrichment caps compared with the S2 tiers. OpenAlex and Crossref are capped at 100000 and ORCID at 50000, so the 400k DBLP tier cannot be fully enriched. Either the scalability tiers run on DBLP alone, or the caps rise. This is a decision for the human.
- The DBLP sample is synthetic, because scripted access returned HTTP 202 challenges from both dblp.org and dblp.uni-trier.de. A real sample needs a hand-downloaded record, or the human-approved release download with sha256 values supplied by the human.
- Subset parameters YEAR_FROM, YEAR_TO and VENUES. Redistribution of the ORCID sample. The OpenAlex CC0 license, which is UNVERIFIED.
- The provisional algorithm defaults and the enum members in domain-engineer's assumptions 4 and 6.
- Neither agent pasted full file contents.

## After repair-01: orchestrator verification (2026-11-11)
- Both repair reports were saved verbatim: agent-report-domain-repair-01.md and agent-report-dataset-repair-01.md. R-1 to R-5 are reported fixed.
- `git status --short`: only `datasets/`, `modules/`, `docs/agent-runs/phase-03/` and the human's `.claude/settings.local.json.bak` are untracked. `git diff --stat HEAD` is empty, so no tracked file changed.
- `python3 -I datasets/scripts/validate_manifest.py`: OK, rc=0. `test_validate_manifest.py`: RESULT: PASS, including the new R-4 broken case.
- `sbt -batch check`: rc=0. The full log is in logs/sbt-check.log. It ends with "Test marker updated after 9 passing test tasks".
- Attribution by the per-project JUnit reports: `modules/core/target/test-reports` (Scala 3) and `modules/spark/target/test-reports` (sparkAnalytics, Scala 2.12) each hold the four core suites. They have ConfigSpec 16, StableIdSpec 21, ValidationSpec 25 and WireContractSpec 26 test cases, which is 88 in each project.
- Exact per-file diffs of every new file were archived: diff-core.patch (35 files) and diff-dataset.patch (15 entries). The 15 are the 14 dataset files plus a stray `datasets/scripts/__pycache__/fetch_samples.cpython-310.pyc`. The orchestrator first wrote "14 files", which review finding 10 corrected.
- Guard false block: a `grep` pattern containing `[^>]*` was blocked as K1, because the glob could match `.aws`. It was not retried. Literal file names were used instead.
- Earlier, before the core subagent finished, the Stop hook fired on the main thread. A read-only wait loop that named the test marker was blocked as M1 and was not retried. The orchestrator archives the exact per-file diffs (`git diff --no-index /dev/null <file>`) after the repairs, as diff-dataset.patch and diff-core.patch.
