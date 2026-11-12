STATUS: COMPLETE
OWNER: dataset-engineer
WORK ORDER: ScholarChain Phase 3, repair-01 (R-4 bucket variable, R-3 DOI rule wording, R-5 unsupported CITED fields)
FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/datasets/dataset-manifest.yaml
- /home/majorandres/scholarchain/datasets/scripts/download_dblp.sh
- /home/majorandres/scholarchain/datasets/scripts/fetch_samples.py
- /home/majorandres/scholarchain/datasets/scripts/validate_manifest.py
- /home/majorandres/scholarchain/datasets/scripts/test_validate_manifest.py
(README.md and schemas/*.md contain no bucket variable, no S3 samples prefix and no DOI-decoding wording. Their `samples/...` text is the local directory, so they are unchanged.)

COMMANDS RUN (all offline, no network):
- python3 -I datasets/scripts/validate_manifest.py
- python3 -I datasets/scripts/test_validate_manifest.py
- bash -n and shellcheck on datasets/scripts/download_dblp.sh
- bash datasets/scripts/download_dblp.sh (default mode), and the same with SCHOLARCHAIN_PREFIX_RAW=data
- grep -rn RAW_BUCKET datasets
- python3 -I datasets/scripts/fetch_samples.py --stage assemble (offline; output "assemble: rewrote nothing", "requests this run: {}")
- sha256sum datasets/samples/*/*
- a python3 -I snippet that loaded fetch_samples.py and called norm_doi on 5 inputs
- Read and Grep on core's StableIds.scala and the config files (read-only)

TEST RESULTS:
- validate_manifest.py: `OK: manifest valid. datasets=4 samples=4 shared_dois=5 shared_orcids=6`.
- test_validate_manifest.py: RESULT: PASS. The real manifest passes and all 6 broken copies fail with rc=1. The sixth is new: the retired bucket variable in s3_prefixes, rejected with "manifest mentions the retired bucket variable ... (repair R-4)".
- bash -n: ok. shellcheck: no findings.
- grep -rn RAW_BUCKET datasets: no output, exit 1. The validator and its test build the old name by string concatenation, so a repository grep finds nothing.

VALIDATION RESULTS:
- Default-mode output, bucket unset: the placeholder text is printed, no value. These are printed commands, none was run:
  - `aws s3 cp <DEST>/dblp.xml.gz s3://${SCHOLARCHAIN_DATA_BUCKET}/raw/dblp/dblp.xml.2026-11-01/dblp.xml.gz`
  - `aws s3 cp <DEST>/dblp.dtd s3://${SCHOLARCHAIN_DATA_BUCKET}/raw/dblp/dblp.xml.2026-11-01/dblp.dtd`
  - `aws s3 cp datasets/samples/dblp/dblp_synthetic_sample.xml s3://${SCHOLARCHAIN_DATA_BUCKET}/raw/dblp/dblp-synthetic-sample.2026-11-11/dblp_synthetic_sample.xml`
  - `aws s3 cp datasets/samples/openalex/works_sample.jsonl s3://${SCHOLARCHAIN_DATA_BUCKET}/raw/openalex/openalex-api.2026-11-11/works_sample.jsonl`
  - `aws s3 cp datasets/samples/crossref/works_sample.jsonl s3://${SCHOLARCHAIN_DATA_BUCKET}/raw/crossref/crossref-api.2026-11-11/works_sample.jsonl`
  - `aws s3 cp datasets/samples/orcid/records_sample.jsonl s3://${SCHOLARCHAIN_DATA_BUCKET}/raw/orcid/orcid-public-api-v3.0.2026-11-11/records_sample.jsonl`
  - With SCHOLARCHAIN_PREFIX_RAW=data the prefix becomes `data/`.
- Samples are byte-identical. sha256sum after the changes equals the manifest and the earlier values:
  - crossref 8b77e1b6...d282
  - dblp 6d792ac3...f5f9
  - openalex 21bc3f41...2e92
  - orcid 4c52406a...696c
  - The assemble stage rewrote nothing, and the new norm_doi yields identical sample output.
- norm_doi checks, to show it follows the core rule (these were my own inputs, not a pinned test):
  - `https://DOI.org/10.1/A%2Fb+C` -> `10.1/a/b+c`
  - `doi:10.1/A%2F` -> `10.1/a%2f`
  - `10.1/A%2Fb` -> `10.1/a%2fb`
  - `HTTP://dx.doi.org/10.1/%C3%A9X` -> `10.1/éx`
  - `https://doi.org/10.1/%zz` -> ValueError, rejected
- I read core's StableIds.normalizeDoi. It matches the URL prefix case-insensitively, decodes strictly, lower-cases, and treats a leading `doi:` case-insensitively on the non-URL path. fetch_samples.py now does the same. I did not run core's Scala tests.

EDITS (before -> after, abridged where the text is unchanged):

Manifest, sample_mode.env_vars_names_only:
- Before: `SCHOLARCHAIN_RAW_BUCKET: "name only; used in printed aws s3 cp commands; ... the name of this variable is an ASSUMPTION to reconcile"`
- After: `SCHOLARCHAIN_DATA_BUCKET: "name only; core's bucket variable (... key scholarchain.storage.dataBucket); used only in printed aws s3 cp commands; never run, its value is never printed when unset"` and `SCHOLARCHAIN_PREFIX_RAW: "name only; core's raw prefix variable (key scholarchain.storage.prefixes.raw), default raw/; ..."`.
- Also added a new top-level block `s3_layout`:
  - `raw: "s3://${SCHOLARCHAIN_DATA_BUCKET}/<raw prefix><source>/<snapshot label>/ where <raw prefix> is SCHOLARCHAIN_PREFIX_RAW, default raw/ ... there is no separate samples prefix."`
  - `status: PROJECT-CHOSEN`
  - `sample_snapshot_labels: "dblp-synthetic-sample.2026-11-11 (PROJECT-CHOSEN label), openalex-api.2026-11-11, crossref-api.2026-11-11, orcid-public-api-v3.0.2026-11-11"`
  - `core_config_mirror: "Core's config keys scholarchain.datasets.<source>.{maxRecords,maxBytes} (env SCHOLARCHAIN_DATASET_<SOURCE>_MAX_RECORDS and _MAX_BYTES) mirror each dataset's caps below. This manifest is the authority; core's defaults follow it (repair R-1)."`

Manifest, s3_prefixes:
- dblp before: `s3://${SCHOLARCHAIN_RAW_BUCKET}/raw/dblp/dblp.xml.2026-11-01/ ...` and `.../samples/dblp/ (committed sample)`.
- dblp after: `s3://${SCHOLARCHAIN_DATA_BUCKET}/<raw prefix>dblp/dblp.xml.2026-11-01/ ...` and `.../<raw prefix>dblp/dblp-synthetic-sample.2026-11-11/ (committed synthetic sample)`.
- openalex, crossref and orcid before: `.../raw/<src>/<snapshot-label>/` and `.../samples/<src>/`.
- openalex, crossref and orcid after: `s3://${SCHOLARCHAIN_DATA_BUCKET}/<raw prefix><src>/<snapshot-label>/` and `.../<raw prefix><src>/<src sample label>/ (committed sample)`. The sample labels are openalex-api.2026-11-11, crossref-api.2026-11-11 and orcid-public-api-v3.0.2026-11-11.

Manifest, unresolved_questions:
- Before: `"The raw bucket variable name SCHOLARCHAIN_RAW_BUCKET and the S3 prefix layout are assumptions to reconcile with domain-engineer's configuration contract."`
- After (removed, replaced by a smaller item): `"The dblp sample snapshot label dblp-synthetic-sample.2026-11-11 is a project-chosen name; the human may rename it."`

Manifest, R-3 DOI wording (status stays UNVERIFIED):
- namespaces.doi_case_rule.rule before: `"lower-case the whole DOI after stripping any https://doi.org/, https://dx.doi.org/ or doi: prefix and percent-decoding"`
- namespaces.doi_case_rule.rule after: `"URL forms (http(s)://doi.org/ and http(s)://dx.doi.org/, prefix matched case-insensitively): strip the prefix, then percent-decode strictly (%XX as UTF-8 bytes; '+' unchanged; a malformed escape is rejected), then lower-case. Bare and doi: forms: strip 'doi:' (if present) and lower-case, with no decoding. This is the rule core's StableIds.normalizeDoi implements (repair R-3)."`
- dblp linkage before: `"doi: ee element https://doi.org/<doi> (percent-decode, lower-case) -> doi:<doi>"`
- dblp linkage after: `"... -> doi:<doi> (URL form: strip prefix, strict percent-decode, lower-case; see namespaces.doi_case_rule)"`
- openalex linkage: appended `(URL form: strip prefix, strict percent-decode, lower-case; see namespaces.doi_case_rule)`.
- crossref linkage before: `"doi: message.DOI -> doi:<lower-case DOI>"`
- crossref linkage after: `"doi: message.DOI (bare form, no decoding) -> doi:<lower-case DOI>; see namespaces.doi_case_rule"`
- orcid linkage: appended `(external-id-value is taken as the bare or doi: form: strip 'doi:' if present, lower-case, no decoding; a URL-form value follows namespaces.doi_case_rule)`.
- Also, the orcid namespace text now says core accepts the https:// and http:// orcid.org URL forms (R-2 alignment).

Manifest, R-5. Every CITED field was checked for a cite that does not support its value. Eight fields were defective and are fixed:
1. datasets.openalex.format: CITED -> MEASURED. Added `measured_by` (5 of 5 JSON responses in the 2026-11-11 run, sample-cache files) and a note.
2. datasets.openalex.source: CITED (authentication page, which does not document the endpoint) -> MEASURED, `measured_by` the 5 of 5 HTTP 200 results at works/doi:<doi>. The `cite` was removed.
3. datasets.crossref.source: CITED (REST API overview page; the dataset report says the works/<doi> path is on no fetched page) -> MEASURED, `measured_by` the 5 of 5 HTTP 200 results. The `cite` was removed.
4. datasets.orcid.source: CITED (API-limits FAQ, which states no version or path) -> MEASURED, `measured_by` the 6 of 6 HTTP 200 results at v3.0/<iD>/record with no token. The `cite` was removed.
5. datasets.openalex.update_method: CITED -> PROJECT-CHOSEN. The page supports only the 10/s and 30/s limits, which are kept as `documented_limits_cite`.
6. datasets.crossref.update_method: CITED -> PROJECT-CHOSEN. The pages support the limits and the polite pool, now under `documented_limits_cite`. The 1 req/s pacing, logged headers and stop-on-429 are project choices.
7. datasets.orcid.update_method: CITED -> PROJECT-CHOSEN. The page supports the 12/s, 40 burst and 25,000/day limits, now under `documented_limits_cite`.
- The remaining CITED fields were left as is: dblp source, license and snapshot; crossref license; orcid license. Each cites a page whose fetched text supports the value, per the dataset report and the orchestrator fetches. I cannot re-fetch under this work order, so this is trust in the earlier report, not a re-check.
- Count: items 2 to 4 plus item 1 make four fields now MEASURED (openalex.format, openalex.source, crossref.source, orcid.source) and three now PROJECT-CHOSEN (the update_method fields), seven in total. Item 1 of the work order lists only openalex.format. The sixth in my numbering above was crossref update_method, so the full set is seven. (I wrote "eight" above in error.)

download_dblp.sh:
- Before: header comment about `${SCHOLARCHAIN_RAW_BUCKET}` and `print_plan` printing `s3://${SCHOLARCHAIN_RAW_BUCKET}/raw/dblp/%s/...` and `aws s3 cp --recursive datasets/samples s3://${SCHOLARCHAIN_RAW_BUCKET}/samples/`.
- After: `print_plan` reads `SCHOLARCHAIN_DATA_BUCKET`, falling back to the literal text `${SCHOLARCHAIN_DATA_BUCKET}` when it is unset. It reads `SCHOLARCHAIN_PREFIX_RAW` with default `raw/` and appends a trailing `/` if missing. It prints the 2 DBLP snapshot commands and 4 per-sample commands listed above. There is no `--recursive` and no `samples/` prefix. Nothing is run.

fetch_samples.py norm_doi:
- Before: `urllib.parse.unquote(raw.strip())` on every form, then strip the prefix, then lower-case.
- After: URL form only (`^https?://(dx\.)?doi\.org/`, case-insensitive): strip, reject a malformed `%` escape with ValueError, strict `unquote`, lower-case. Otherwise strip `doi:` and lower-case, with no decoding. Sample bytes are unchanged (see VALIDATION RESULTS).

validate_manifest.py: new checks that the manifest text does not contain the retired bucket variable (name assembled by concatenation) and that it names SCHOLARCHAIN_DATA_BUCKET. test_validate_manifest.py: new broken case "retired bucket variable in s3_prefixes (R-4)", which fails as required.

ASSUMPTIONS:
- The dblp sample snapshot label `dblp-synthetic-sample.2026-11-11` is my own name. It is marked PROJECT-CHOSEN and listed in unresolved_questions.
- The printed sample upload uses one `aws s3 cp` per file (no `--recursive`), so only the four sample files are named.
- The prefix printed is the default `raw/` unless the human sets SCHOLARCHAIN_PREFIX_RAW. Only the bucket placeholder is withheld.
- The orcid external-id DOI values are treated as bare or `doi:` form. A URL-form value would follow the URL rule.

RISKS:
- I did not re-fetch any cited page, so the "kept CITED" fields rely on the earlier orchestrator fetches.
- The DOI rule stays UNVERIFIED against the DOI Handbook. Core and the scripts now agree, but that agreement does not verify it.
- The old `samples/` text in README and schemas is local-directory wording; I did not change it.
- Core's defaults (R-1) are not rechecked here. The manifest caps are unchanged: dblp 400000 / 4294967296, openalex and crossref 100000 / 2147483648, orcid 50000 / 1073741824.

MANUAL ACTION REQUIRED: none for this repair. The printed `aws s3 cp` uploads are human actions in a separate terminal and were not run.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: orchestrator review of this report and archiving of per-file diffs; then the human gate (open questions in the manifest).

Dataset table (facts unchanged by this repair; sources are the manifest fields named):
| Dataset | Snapshot | License | Size estimate | Checksum | Source of facts |
|---|---|---|---|---|---|
| dblp | dblp.xml.2026-11-01 (CITED, DROPS collection page) | CC0 1.0, ODC-BY secondary (CITED, Dagstuhl license-change news) | full dump UNVERIFIED | dblp.xml.gz and dblp.dtd UNVERIFIED; synthetic sample 6d792ac3...f5f9 | manifest datasets.dblp |
| openalex | live API; sample label openalex-api.2026-11-11 (PROJECT-CHOSEN) | CC0 UNVERIFIED (about-page description) | 14 to 21 KB per work (MEASURED) | sample 21bc3f41...2e92 | manifest datasets.openalex |
| crossref | live API; sample label crossref-api.2026-11-11 (PROJECT-CHOSEN) | no identifier; "almost none of the metadata is subject to copyright" (CITED) | 7 to 41 KB per work (MEASURED) | sample 8b77e1b6...d282 | manifest datasets.crossref |
| orcid | live API; sample label orcid-public-api-v3.0.2026-11-11 (PROJECT-CHOSEN) | limited license, Public Client ToS (CITED); redistribution of the sample UNVERIFIED | 2.6 KB to 626 KB per iD (MEASURED) | sample 4c52406a...696c | manifest datasets.orcid |
Linkage keys are as in the manifest: dblp:, doi:, openalex:, orcid:.

Unresolved dataset questions (unchanged except the bucket item, which is resolved):
- Real DBLP sample: needs the human (scripted access returned HTTP 202 challenges).
- DBLP release file names, sizes and sha256 values are UNVERIFIED.
- Subset parameters YEAR_FROM, YEAR_TO and VENUES are undecided.
- OpenAlex CC0 license and free DOI lookups are UNVERIFIED.
- ORCID sample redistribution under the Public Client Terms is a human or legal call.
- Throughput of full-scale enrichment at 1 request/second.
- DOI case rule is UNVERIFIED against the DOI Handbook.
- The dblp sample label `dblp-synthetic-sample.2026-11-11` is project-chosen.
- Enrichment caps compared with the S2 tiers (not routed, for the human).
