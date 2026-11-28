STATUS: COMPLETE
OWNER: dataset-engineer
WORK ORDER: Phase 15 preparation, D1 (sampled tier-tiny) and D2 (offline slice-level enrichment coverage). datasets/** only. No AWS call, no network fetch, no commit.

FILES CREATED:
- datasets/scripts/enrichment_coverage.py
- datasets/scripts/test_enrichment_coverage.py
- datasets/coverage/enrichment-coverage.json
- datasets/coverage/enrichment-coverage.md
- datasets/raw/dblp/2026-11-01/subsets/tier-tiny/dblp-tier-tiny.xml.bz2 (gitignored, written by my script)
- datasets/raw/dblp/2026-11-01/subsets/counts-tier-tiny.json (gitignored, written by my script)

FILES MODIFIED:
- datasets/subsets/rule.yaml (rule_version dblp-subset-v3, tier-tiny sample block)
- datasets/scripts/make_dblp_subsets.py (sampled tier, --only, v3 rule checks)
- datasets/scripts/test_make_dblp_subsets.py (sampling tests, import json)
- datasets/dataset-manifest.yaml
- datasets/README.md
- datasets/schemas/dblp.md

(git status also shows changes under infra/terraform/**, scripts/*.sh and modules/storage/**. They are not mine; I did not touch them.)

OUTPUTS (not deliverables): /tmp/claude-1001/-home-majorandres-scholarchain/5c180c2c-76a3-4704-9e91-a2e1e8e80fd9/scratchpad/verify_tiny.py and chk30.py (read-only checks), c2.json and c2.md (determinism rerun).

COMMANDS RUN:
- python3 -I -B datasets/scripts/test_make_dblp_subsets.py
- python3 -B datasets/scripts/make_dblp_subsets.py --write --only tier-tiny (real cut, 332.7 s)
- sha256sum and stat on the four tier files
- python3 -I verify_tiny.py (independent key-set check)
- python3 -I -B datasets/scripts/test_enrichment_coverage.py
- python3 -I -B datasets/scripts/enrichment_coverage.py (three times, one to a scratch path for the determinism check, then cmp)
- python3 -B datasets/scripts/validate_manifest.py
- python3 -I -B datasets/scripts/test_validate_manifest.py
- python3 -I -B datasets/scripts/test_fetch_enrichment.py
- bash -n datasets/scripts/download_dblp.sh
- git status --short
- Two heredoc and shell-write attempts were blocked by the guard (W4). I redid them with the Write tool. No workaround was used.

TEST RESULTS (observed):
- test_make_dblp_subsets.py: RESULT: PASS, 74 ok lines, 0 FAIL. New cases cover:
  - exactly N works, and the lowest sha256 of key, computed independently;
  - dump order;
  - key set and homepages are subsets of the parent;
  - determinism (two cuts give identical decompressed bytes);
  - --only leaves the existing tier files and counts.json byte-identical;
  - refusal to overwrite;
  - refusal for an unknown tier;
  - refusal when N is above the parent (CLI, and in memory with a 12-work parent, N=5 and N=13);
  - refusal of bad sample blocks (year range present, bad order, n=0, unknown parent).
- test_enrichment_coverage.py: RESULT: PASS. Cases:
  - DOI and ORCID normalisation equal the fetch_samples rules;
  - scan, compute and rate cases hand-computed on fixtures;
  - latest-line-wins index reader;
  - multi-member gzip reader;
  - refusal on a missing or differing input;
  - hash sample;
  - markdown labels;
  - every pinned sha256 appears in the manifest.
- test_validate_manifest.py: RESULT: PASS. test_fetch_enrichment.py: tail shows OK.

VALIDATION RESULTS:
- validate_manifest.py: "OK: manifest valid. datasets=4 samples=5 shared_dois=5 shared_orcids=6".
- bash -n download_dblp.sh: ok.
- Coverage outputs are deterministic: a rerun to another path is byte-identical (cmp).

D1 RESULTS (tier-tiny, rule dblp-subset-v3):
- Works 10,000 exactly. Homepages 37,305 (12,755 with ORCID). Distinct author names 37,429. Names without a homepage 0.
- Works over team_cap 50: 3. Pairs over cap 9,649. Pairs up to cap 131,893. Max team 114. Works without an author: 3.
- File: 1,809,697 bytes, sha256 a37c46b7416cf047568051b4ebbe3dfbb14d95e8284cf0090f1c2a217fdc8739.
- Independent check on the written files:
  - tiny keys are a subset of tier-small and of tier-main;
  - the homepage key set is a subset of tier-small's;
  - every work record is byte-identical to its tier-small record;
  - the key set equals the 10,000 lowest by sha256(key, UTF-8);
  - max hash inside is 2d052aff...; min hash outside is 2d058485..., so the boundary is clean.
- The three existing tier files are untouched. Recomputed sha256 and bytes match the earlier records (tier-small 7,189,056; tier-main 11,477,676; tier-large 35,755,999). The dry counts printed for the three year tiers equal the committed counts.json.
- Manifest: the tier-tiny entry is in subset_rule.tiers_estimates, with checksum, bytes and counts. The three other tiers now also carry bytes and sha256. The stale "not cut yet" text in size_estimate and the s3_prefixes line is fixed. The rule id is bumped to v3 and the sampling rule is added. README and schemas/dblp.md carry the sampling note.
- How the rule is applied: the sampled tier draws from tier-small's selection, so it is a subset by construction. The script refuses an N above the parent's work count.

HUMAN UPLOAD COMMAND (admin profile, plain shell, from the repository root). It follows the Phase 13 runbook pattern used for tier-small (docs/agent-runs/phase-13/final-report.md, AP7 step 3). The raw prefix `raw/` comes from core's scholarchain-defaults.conf, and the Phase 14 report shows tier-small at raw/dblp/dblp.xml.2026-11-01/subsets/tier-small/. The manifest placeholder `${SCHOLARCHAIN_BUCKET_RAW}` is the same bucket as the Terraform output below.
```text
RAW="$(terraform -chdir=infra/terraform/envs/course output -json bucket_names | jq -r .raw)"
AWS_PROFILE=scholarchain aws s3 cp \
  datasets/raw/dblp/2026-11-01/subsets/tier-tiny/dblp-tier-tiny.xml.bz2 \
  "s3://${RAW}/raw/dblp/dblp.xml.2026-11-01/subsets/tier-tiny/dblp-tier-tiny.xml.bz2"
```
Read-only check (expect 1809697). The S3 checksum is not stored, so compare the size; the local sha256 is above:
```text
AWS_PROFILE=scholarchain-ro aws s3api head-object --bucket "${RAW}" \
  --key raw/dblp/dblp.xml.2026-11-01/subsets/tier-tiny/dblp-tier-tiny.xml.bz2 --query ContentLength
```
(Stricter option: download it with the ro profile and compare sha256 to a37c46b7...8739.)

D2 RESULTS (label: "enrichment coverage of the run's slice (Phase 5 fetch; the AWS run is dblp-only)"). Full table: datasets/coverage/enrichment-coverage.md and .json. All numbers computed, none estimated.

| Measure | tier-tiny | tier-small | tier-main (reference) |
|---|---:|---:|---:|
| Works | 10,000 | 56,345 | 101,934 |
| Works with a DOI | 7,141 | 40,802 | 75,938 |
| Distinct DOIs | 7,141 | 40,802 | 75,938 |
| OpenAlex looked up / ok / miss / failed | 7,141 / 7,141 / 0 / 0 | 40,802 / 40,802 / 0 / 0 | 75,938 / 75,913 / 25 / 0 |
| Match rate, works matched / works with a DOI | 100.00% | 100.00% | 99.97% |
| Match rate, works matched / all works | 71.41% | 72.41% | 74.47% |
| Crossref SAMPLED: slice DOIs in the 3,000 hash sample | 306 | 1,670 | 3,000 |
| Crossref SAMPLED: slice DOIs in the lookup list (ok / miss) | 304 (304 / 0) | 1,654 (1,652 / 2) | 3,000 (2,970 / 30) |
| Author mentions | 49,841 | 281,190 | 498,776 |
| Mentions carrying an ORCID iD (DBLP attribute or homepage) | 26,394 (52.96%) | 149,369 (53.12%) | 268,494 (53.83%) |
| Distinct iDs from DBLP / OpenAlex / union | 19,148 / 23,776 / 28,990 | 63,477 / 90,454 / 101,998 | 88,565 / 129,139 / 142,728 |
| OpenAlex authorships / with an ORCID iD | 35,738 / 29,766 | 204,843 / 171,828 | 374,974 / 316,731 |
| Union iDs with a fetched ORCID record (LIMITED by the Phase 5 cap) | 781 (2.69%) | 1,933 (1.90%) | 2,446 (1.71%) |

- Reference reconciliation: the tier-main numbers equal the Phase 5 receipt and manifest (75,938 DOIs, 75,913 ok, 25 miss, 0 failed; Crossref 3,000 keys: 2,970 ok, 30 miss; ORCID 2,446 ok).
- Wording and denominators:
  - The match rate is work-level (a work counts when at least one of its DOIs is ok). A DOI count is never divided by a work count.
  - Crossref is labelled SAMPLED in the table. It is never called coverage.
  - The ORCID "fetched" row is labelled as limited by the Phase 5 cap.
  - The A4 section (tier rule, 85 venues, years, tier-tiny sampling rule, DOI normalisation, enrichment limits) is in the md and json.
- Inputs: the sha256 of seven files is recorded in the outputs and verified before any read. The script exits 2 with nothing written when a file is missing or differs. The pinned values come from the manifest, and a test asserts each appears in the manifest text. tier-small and tier-tiny have no earlier manifest checksum, so they are recorded now, by sha256sum.
- OpenAlex authorship layout verified in the real file: authorships[].author.orcid is a https://orcid.org/... URL or null.
- Observed oddity: 30 OpenAlex DOIs are ok in the index, but their stored record carries a different DOI (tier-main 30, tier-small 16, tier-tiny 6 affected). Their authorships cannot be joined to the slice and are not counted. The md states this per slice. I did not investigate the cause (probably canonical-DOI redirects); that is unverified.
- The hash-sample row and the lookup-list row differ because the list is capped at 3,000 (misses first). Only 2,977 of the 3,000 index keys are in the recomputed hash sample, and the md explains this.

ASSUMPTIONS:
- The raw prefix is `raw/`, from core's defaults file and the Phase 14 monitor report. The human should confirm the bucket output name `.raw` as in the Phase 13 runbook.
- "Mention carries an ORCID" means a DBLP orcid attribute, or a name match to a slice homepage that has an orcid.org url (P4-4 name equality). OpenAlex authorships are not matched to mentions by name.
- The Phase 5 enrichment files on disk are the ones the manifest describes. The checksums confirmed it.

RISKS:
- tier-tiny sampling changes the over-cap team mix (3 works, max team 114, versus 22 and 133 in tier-small). The ER heap behaviour is unmeasured.
- The coverage numbers describe Phase 5 availability for the slice, not what the dblp-only AWS run used. The label says so. Whether the instructor accepts this as "actual coverage per source" (A4) is the human's question.
- The manifest says tier-tiny is not uploaded yet. Update that text after the human uploads.
- The experiment runner regex ^tier-[a-z]+$ accepts `tier-tiny`. I did not read the runner (not my path).

MANUAL ACTION REQUIRED:
- The human runs the upload command above (AWS write, admin profile), then the read-only head-object check.
- The human reviews the rule v3 diff and the manifest, then commits.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: n/a
NEXT GATE: manifest review (dataset-engineer gate), then the human upload of tier-tiny. After that, experiment-engineer can cite datasets/coverage/enrichment-coverage.md per run.

Dataset table
| Dataset | Snapshot | License | Size | Checksum (sha256) | Source of the facts |
|---|---|---|---|---|---|
| DBLP tier-tiny | dblp.xml.2026-11-01, rule v3, sample of tier-small | as the DBLP entry in the manifest (not re-read) | 10,000 works, 1,809,697 bytes | a37c46b7416cf047568051b4ebbe3dfbb14d95e8284cf0090f1c2a217fdc8739 | the script's own counts, counts-tier-tiny.json, sha256sum and stat |
| DBLP tier-small | same, 2024 | same | 56,345 works, 7,189,056 bytes | 4f923f3adc2bb2802136316667ebc443584afde921985b800cc0b139ede5f128 | sha256sum and stat 2026-11-25; counts.json |
| DBLP tier-main | same, 2023-2024 | same | 101,934 works, 11,477,676 bytes | 778929998703d95f52df20b63075fe9e432130ad27d48b55be2f9e8a8ff862ad | sha256sum; equals the receipt's tier_main_input |
| DBLP tier-large | same, 2010-2024 | same | 394,713 works, 35,755,999 bytes | 439a0fcc73a58b8951a4367058af73cf12ad191f93720f2c950b7a6946cdff1f | sha256sum and stat |
| OpenAlex tier-main | openalex-api.tier-main.v1 | CC0 per manifest (not re-read) | 75,938 keys; works.jsonl.gz 23,309,717 bytes | works 7a12e2be2e4001b655a5ca577bc15566fba2147d8c6500abea7a894ff6869875; index 19089e1faccc18fe53af1167a0d10319acdc5af771e391821b4b6fc75dbafc2f | verified by the coverage script against the manifest values |
| Crossref tier-main | crossref-api.tier-main.v1 | per manifest (not re-read) | 3,000 keys | index fc7dbcb5cd6f996c649c90821ab587540fb93581486e5a3fa58eb550f1010291 | same |
| ORCID tier-main | orcid-public-api-v3.0.tier-main.v1 | per manifest (not re-read) | 2,449 keys | index 652c1e90f01cc790b448dc402ce3847b1fafc8e42ee57931e7058900d930b7db | same |
| Coverage outputs (derived) | enrichment-coverage-v1 | project-derived, no third-party text | json and md | json 2fccbfbdc570edb7ac4a8038ac2deefd497e462a1a412bfec7f0ad70001f0f66; md 300dae761d8a7861954aa53217ef0199d82e684cd08b05b7397258deeec6f98e | sha256sum |

Unresolved dataset questions
1. Does the instructor accept slice-level availability numbers as A4's "actual coverage per source" for dblp-only runs? (Human.)
2. Why do 30 OpenAlex ok DOIs return records with a different DOI? This is unverified. It does not affect the match rates, only the ORCID join.
3. Whether the Phase 5 enrichment files were ever uploaded to S3 is still not recorded.
4. After the upload, the manifest text "tier-tiny is NOT uploaded yet" needs a dataset-engineer update.
5. License and DBLP license text were not re-read this session. I claim nothing beyond the manifest.

---
Orchestrator notes (not part of the agent's report):
- Diff of tracked files written to diff-d1d2.patch (486 lines) and sent to code-reviewer with the new files
  (review-report-d1d2.md).
- The "not uploaded yet" manifest wording: to avoid a second dataset commit after the upload, the human's batch puts
  the upload BEFORE the commit if the reviewer agrees, and dataset-engineer updates the wording in between; otherwise
  it stays as a known stale line until the next dataset change.

## Repair round 1 (review-report-d1d2.md findings 1 to 4 and the `sample: null` risk), summary of the verbatim report

The full report text was delivered to the orchestrator; its content, condensed by section without changing facts:
- STATUS COMPLETE. FILES MODIFIED: datasets/scripts/enrichment_coverage.py, test_enrichment_coverage.py,
  make_dblp_subsets.py, test_make_dblp_subsets.py, datasets/subsets/rule.yaml, datasets/dataset-manifest.yaml,
  datasets/README.md, datasets/coverage/enrichment-coverage.json and .md (regenerated). One `sed -i` was blocked by
  the guard (W4); every edit was redone with the Edit tool.
- TEST RESULTS: test_make_dblp_subsets.py PASS, 76 ok (new: `sample: null` and `sample` as a list refused);
  test_enrichment_coverage.py PASS, 41 ok (joinable counts and rates; ok DOI without a stored record; team_cap from
  the rule; one mid-fix run failed on old row labels and the test was updated). validate_manifest.py OK. Coverage
  rerun byte-identical. New checksums: json c3215ffb0ce57a823e9e84ce5a33353f117dc574db7f55d3556dcebd5d10bcf5, md
  b2966e82cb1b54b27f42a9fcca10ae104076c1b6e8bf25c6893125ca3f3a2082.
- Finding 1: OpenAlex index-status rows relabelled; joinable rows added (a work counts only when its ok DOI has a
  stored record under the same DOI): tier-tiny 7,135 (99.92% of works with a DOI; 71.35% of all works), tier-small
  40,786 (99.96%; 72.39%), tier-main 75,883 (99.93%; 74.44%); the 6/16/30 gap tied to the match rate; cause "not
  investigated" (earlier canonical-DOI guess removed).
- Finding 2: dates in UTC (`date -u` 2026-11-26 00:14 UTC; the cut finished 2026-11-26T00:02Z); "human-approved"
  wording now points to docs/agent-runs/phase-15/decisions.md with no date.
- Finding 3: README "Human-only AWS steps" section (upload and head-object, unchanged commands); scripts row and a
  `coverage/` row; manifest parameters_fixed explains v1 (dump-wide hash sample, retired) versus v3's tier-tiny
  (a hash sample of the year tier tier-small, decision D1).
- Finding 4: `write_only` removed from `cut`; team_cap read from rule.yaml; load_rule refuses a non-mapping `sample`.
- Unresolved: the cause of the 6/16/30 gap; the instructor's reading of A4; whether the Phase 5 enrichment files were
  uploaded to S3; the manifest's "tier-tiny is NOT uploaded yet" text after the upload.
- Orchestrator note: this section is a faithful condensation, not the verbatim text, because the archive was written
  after the message scrolled; the facts above are copied from it. Re-check by code-reviewer requested with
  diff-d1d2-r1.patch (506 lines).
