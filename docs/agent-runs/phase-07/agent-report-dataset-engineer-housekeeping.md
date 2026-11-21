STATUS: COMPLETE
OWNER: dataset-engineer
WORK ORDER: Side wave E, Part 2 (E3): add a "Schema version" section to the four schema notes (docs/agent-runs/phase-07/housekeeping-prompt.md, Part 2).
FILES CREATED: none
FILES MODIFIED (Edit tool only, section inserted directly under the title line):
- /home/majorandres/scholarchain/datasets/schemas/crossref.md
- /home/majorandres/scholarchain/datasets/schemas/dblp.md
- /home/majorandres/scholarchain/datasets/schemas/openalex.md
- /home/majorandres/scholarchain/datasets/schemas/orcid.md
COMMANDS RUN:
- ls of datasets directories; grep of the housekeeping prompt, the manifest and the fetch scripts
- grep -o for message-version in datasets/raw/sample-cache/crossref/*.json
- python3 -B datasets/scripts/validate_manifest.py
- grep -c "^## Schema version" and grep -n "schema-notes@1" on datasets/schemas/*.md
- git status --short datasets
(The first Grep tool call failed because the tool is unavailable; I used grep through Bash.)
TEST RESULTS: not applicable. sbt not needed.
VALIDATION RESULTS:
- validate_manifest.py output: "OK: manifest valid. datasets=4 samples=5 shared_dois=5 shared_orcids=6" (exit 0).
- Each of the four files has exactly 1 "## Schema version" heading, and each has its `<dataset>-schema-notes@1` line.
- Only the 4 schema files show as modified under datasets/ in git status.
Values added, with source:
- crossref.md
  - Upstream version `1.0.0`, from the `message-version` field. All 5 cached responses in datasets/raw/sample-cache/crossref/ were observed to say "1.0.0": 10.1038_2Fnature14539, 10.1145_2F1327452.1327492, 10.1145_2F2939672.2939754, 10.1145_2F2939672.2939785 and 10.1145_2F3065386.
  - Notes version `crossref-schema-notes@1`.
- dblp.md
  - Upstream version: DTD `dblp-2023-06-28.dtd`, MD5 `96e4283e71886dec2173718957293648`. Source: datasets/dataset-manifest.yaml, datasets.dblp checksums block (the DTD entry's md5, line 97; md5_source, line 99).
  - The note says the MD5 is cited through the human's decision P3-19 and was not recomputed.
  - Notes version `dblp-schema-notes@1`.
- openalex.md
  - Upstream version: UNVERIFIED. The note states that neither the cached responses nor the manifest carries an OpenAlex API or schema version.
  - It also says the `version` keys inside the responses (for example publishedVersion) describe a work's location, not the API. I observed that key in one cached response.
  - Identification: base URL `https://api.openalex.org` (works/doi:<doi>), fetched 2026-11-11. Source: the manifest value at line 161 and the sample provenance at line 502.
  - It mentions datasets/raw/fetch-receipt.json (manifest comment dated 2026-11-13) for later fetches. I did not open that receipt.
  - Notes version `openalex-schema-notes@1`.
- orcid.md
  - Upstream version `v3.0`, from the fetch URL https://pub.orcid.org/v3.0/<iD>/record. Sources: the manifest (value at line 361, provenance at line 518), datasets/scripts/fetch_samples.py (line 238) and datasets/scripts/fetch_enrichment.py (line 424).
  - The note says the manifest records v3.0 as observed, not documented.
  - Notes version `orcid-schema-notes@1`.
- All four carry the rule: "any change to the fields the pipeline reads bumps this version."
ASSUMPTIONS: Citing the manifest by field and line number is sufficient. Line numbers are in this report; the notes name the manifest block instead.
RISKS: Low. The validator does not read the schema notes, so the manifest check does not prove the new text. The version values were read from the repository and are not independently verified upstream. No network fetch was made.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer review (review-report-housekeeping.md), then the human gate.

Dataset table (versions only; no checksums changed)
| Dataset | Snapshot / version added | License | Size | Checksum | Source |
|---|---|---|---|---|---|
| crossref | message-version 1.0.0 | not touched | not touched | n/a | datasets/raw/sample-cache/crossref/*.json |
| dblp | DTD dblp-2023-06-28.dtd | not touched | not touched | DTD MD5 96e4283e71886dec2173718957293648 (cited, not recomputed) | datasets/dataset-manifest.yaml |
| openalex | UNVERIFIED; base URL https://api.openalex.org, fetched 2026-11-11 | not touched | not touched | n/a | datasets/dataset-manifest.yaml |
| orcid | API v3.0 | not touched | not touched | n/a | manifest, fetch_samples.py, fetch_enrichment.py |

Unresolved dataset questions:
- The OpenAlex API or schema version is UNVERIFIED. No version appears in the repository, so it stays marked as such.
- No questions were changed or newly opened beyond those already listed in the manifest's unresolved_questions.
