STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 15 prep, decisions D1 and D2. Read-only review of dataset-engineer's uncommitted change under `datasets/**`, before the human's commit.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: These come from the work order. I did not see any of them run.
- `test_make_dblp_subsets.py`: 74 ok lines.
- `test_enrichment_coverage.py`: PASS.
- Real cut: 10,000 works, sha256 a37c46b7…8739, 1,809,697 bytes.
- `validate_manifest.py`: OK.
VALIDATION RESULTS: All of these come from reading the files. I ran nothing.
- **Inputs read:**
  - /home/majorandres/scholarchain/docs/agent-runs/phase-15/diff-d1d2.patch
  - the four new files
  - the full `make_dblp_subsets.py`
  - `dblp_stream.py`, `fetch_enrichment.py` (selection, normalisation and status code), `fetch_samples.py`
  - the manifest
  - `counts.json` and `counts-tier-tiny.json`
  - the Phase 5 and Phase 14 reports
  - `infra/terraform/envs/course/outputs.tf`
  - `scholarchain-defaults.conf`
  - `SourceNormalizers.scala`
- **The agent's report was missing.** `agent-report-dataset-engineer-d1-d2-prep.md` is not in `docs/agent-runs/phase-15/`, so I checked the upload command in `datasets/README.md:30-35` instead.
- **Check 1, sampling: holds.**
  - `key_hash` is sha256 of `key.encode("utf-8")`, compared as hex. Ordering by hex string gives the same order as ordering by the raw bytes.
  - The sort key is `(hash, key, dump index)`, then the first n, then re-sorted into dump order (`make_dblp_subsets.py:204-208`).
  - The pool is taken inside the year-tier loop, after the type, venue and year filters (`make_dblp_subsets.py:190-196`). So the sample comes from tier-small's own selection.
  - Homepages follow P4-4 against the sampled works' authors (`make_dblp_subsets.py:222-230`).
  - The nested-range check still runs over the year tiers in their original order (`make_dblp_subsets.py:107-110`).
  - `--only` creates writers and renames only for that one tier. Its counts go to `counts-<tier>.json`, opened in `xt` mode, with an existence check up front. `counts.json` on disk still reads `dblp-subset-v2` with the three tiers.
  - Refusals are tested and would fail without the code: n above the parent (CLI and in memory), a year range on a sampled tier, a bad order, n = 0, an unknown parent, and an unknown `--only`. The in-memory test (12 works, n = 5) checks the expected keys with its own hash computation.
- **Check 2, rule version and manifest: holds.**
  - The rule is bumped to `dblp-subset-v3`.
  - The tier-tiny entry matches `counts-tier-tiny.json` field by field.
  - The tier-small and tier-large sha256 values match the Phase 4 report. The tier-main value matches the receipt.
  - The S3 prefix pattern is unchanged. The "NOT uploaded yet" wording is there.
  - No secrets, bucket names or account numbers.
- **Check 3, coverage script: holds, apart from finding 1.**
  - It checks the input sha256 values before reading, and exits 2 before any write (`enrichment_coverage.py:478-493`, `:531`).
  - Normalisation copies the `fetch_samples` rules, and the test compares the two directly. The `<ee>` and homepage-ORCID regexes are identical to those in `fetch_enrichment.py`.
  - Match rates divide works by works. Denominators are stated.
  - Crossref appears under "SAMPLED, not Crossref coverage" and the JSON key `crossref_SAMPLED`.
  - The ORCID fetched-record rows are labelled LIMITED_BY_CAP.
  - The JSON is written with `sort_keys`, has no timestamps, and lists inputs in sorted order.
  - The 30 "different DOI" records are consistent with keyless GET mode. OpenAlex can return a record whose own DOI is different, and `fetch_enrichment.py:376` still marks that "ok". (Batch mode at `:394-397` cannot do this.)
- **Check 4, tier-main reference numbers: match the Phase 5 receipt and the manifest.**
  - OpenAlex: 75,938 / 75,913 / 25 / 0.
  - Crossref: 3,000 / 2,970 / 30. 2,977 are in the recomputed sample, which equals 25 misses + 3,000 sample − 2 overlap − 23 dropped by the cap.
  - ORCID: 2,446 ok, 3 miss, 2,449 keys.
- **Check 6, upload command: correct.** The S3 key `raw/dblp/dblp.xml.2026-11-01/subsets/tier-tiny/dblp-tier-tiny.xml.bz2` follows the same pattern as tier-small's key in Phase 14. The `bucket_names` output with a `.raw` key exists. The raw prefix `raw/` matches `scholarchain-defaults.conf:42`. No literal bucket name. Its form matches `docs/runbook.md:130`.
ASSUMPTIONS:
- The tier-tiny file and the Phase 5 raw files on disk are the ones the agent measured. I could not hash them.
- DBLP record keys are ASCII without entities. The hash takes the key decoded as Latin-1 then encoded as UTF-8, which is byte-identical only under that assumption.
RISKS:
- A tier with `sample: null` skips `load_rule` validation. It then crashes with a TypeError at the start of `cut()`, before any write, so it fails safe but gives no clear message.
- The CLI test's "independent" key check reuses `dblp_stream`'s key extraction.
- `enrichment_coverage.py` overwrites its own two outputs without refusing. They are derived and deterministic.
- The README upload command uses `AWS_PROFILE=scholarchain`. It is for the human only. No agent may run it.
MANUAL ACTION REQUIRED:
- The human uploads tier-tiny with the README command, then runs the read-only `head-object` check (expect 1809697).
- The orchestrator should archive the missing agent report.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The human commits. The MINOR findings can be fixed by dataset-engineer before or after the commit. Finding 1 should be fixed before experiment-engineer quotes per-run match rates.

VERDICT: APPROVE

FINDINGS (ranked, most severe first)
| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MINOR | `datasets/coverage/enrichment-coverage.md:25-27`; `datasets/scripts/enrichment_coverage.py:240`, `:451-453` | tier-tiny has 7,141 DOIs. All are "ok" in the index, but only 7,135 have a stored record under their own DOI (`openalex_records_for_slice_dois`). | The rows "Works with at least one ok DOI" and "Match rate" show 100.00% for tier-tiny and 99.97% for tier-main. J02 uses the record's own DOI (`SourceNormalizers.scala:293`), so only 99.92% and 99.93% (75,883/75,938) can be joined. The gap of 6, 16 and 30 records is disclosed only in the ORCID section, as uncounted authorships. It is never tied to the match rate, which overstates it when quoted per run. | dataset-engineer | Re-read; the JSON gives 7,141 matched vs 7,135 records, and 75,913 vs 75,883. |
| 2 | MINOR | `datasets/subsets/rule.yaml:118`, `datasets/dataset-manifest.yaml:116` vs `:86`, `:109`, `:123`, `:120`; `datasets/scripts/enrichment_coverage.py:12` | Provenance dates disagree. The rule says "human-approved 2026-11-26", but the cut and measurement are dated 2026-11-25. The coverage script says the sha256 was taken 2026-11-26, but the manifest says 2026-11-25. | The record reads as if the cut came before the approval, and the two checksum dates conflict. This is probably local time versus UTC. It is still not auditable as written. | dataset-engineer | Re-read all five lines. |
| 3 | MINOR | `datasets/README.md:11`, `:14` vs `:30-35`; `datasets/dataset-manifest.yaml:118` | (a) The heading at line 14 says "none needs a secret, none uses the network", but lines 30-35 are an admin-profile S3 upload and an AWS head-object call. (b) The table has no `coverage/` row and does not list `enrichment_coverage.py` or `test_enrichment_coverage.py`. (c) `parameters_fixed` still says "The v1 rule (first N by key hash) is retired" next to the v3 rule, which is also a hash-based first-N sample. | Documentation claims that conflict with the content. Readers may mistake the v3 sample for the retired v1 rule. | dataset-engineer | Re-read. |
| 4 | MINOR | `datasets/scripts/make_dblp_subsets.py:158`; `datasets/scripts/enrichment_coverage.py:349` | (a) `cut(..., write_only=None)` is never used; `--only` actually works through the writers dict. (b) `how_chosen` hardcodes `"team_cap": 50` instead of reading it from the rule. | The unused parameter is misleading. The JSON provenance would drift silently if the rule's cap changed. | dataset-engineer | Re-read. |

FINDINGS BY OWNER
dataset-engineer: 1, 2, 3, 4

---
Orchestrator notes (not part of the agent's report):
- APPROVE with 4 MINOR findings. The agent report was written by the orchestrator just after the review started
  (agent-report-dataset-engineer-d1-d2-prep.md); the review checked the README upload command instead.
- All four findings and the `sample: null` risk were sent back to dataset-engineer before the commit, so the per-run
  match rate quoted by experiment-engineer is the joinable one.

## Re-check after repair r1 (diff-d1d2-r1.patch), verbatim

STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 15 D1/D2 re-check after repair r1 (read-only). Confirm the repairs for findings 1 to 4 and the `sample: null` risk, look for regressions, and give a final verdict.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: These are the agent's reported results; I did not see any of them run.
- `test_make_dblp_subsets.py`: 76 ok.
- `test_enrichment_coverage.py`: 41 ok.
- `validate_manifest.py`: OK.
- A second run gave identical output.
VALIDATION RESULTS:
Everything below comes from reading these files:
- /home/majorandres/scholarchain/docs/agent-runs/phase-15/diff-d1d2-r1.patch
- the updated `datasets/scripts/enrichment_coverage.py`
- the test lines I grepped in `datasets/scripts/test_enrichment_coverage.py`
- the regenerated `datasets/coverage/enrichment-coverage.md`
- the joinable and team-cap fields of `enrichment-coverage.json`, found by grep
- `datasets/subsets/rule.yaml`

**Finding 1 (match rate overstated): repaired.**
- `compute_slice` adds `works_joinable` and `dois_ok_joinable`, both computed as status ok AND `d in oa_works` (`enrichment_coverage.py:243-244`). `oa_works` is keyed by the record's own DOI, so this is the join J02 actually makes.
- The markdown relabels the index-based rows as "Index status" and adds the joinable rows (`enrichment-coverage.md:25-31`). It says to quote the joinable rate and discloses 6, 16 and 30 records with "cause not investigated" (`enrichment-coverage.md:33`).
- I recomputed the rates by hand and they are correct:
  - tier-tiny: 7,135/7,141 = 99.92%, and 7,135/10,000 = 71.35%.
  - tier-small: 40,786/40,802 = 99.96%, and 40,786/56,345 = 72.39%.
  - tier-main: 75,883/75,938 = 99.93%, and 75,883/101,934 = 74.44%.
- The new test at `test_enrichment_coverage.py:106-110` takes an ok DOI with no stored record and checks it drops out of the joinable count. It would fail without the repair.

**Finding 2 (dates): repaired.**
- The tier entries now say 2026-11-26 UTC, with the cut finishing at 2026-11-26T00:02Z, which is 2026-11-25 evening at UTC-6.
- The manifest states that its tier-entry dates are UTC. The coverage docstring now matches.
- The approval wording in `rule.yaml:500` and in the manifest's rule entry now points to `docs/agent-runs/phase-15/decisions.md` instead of giving a conflicting date.

**Finding 3 (documentation): repaired.**
- The README heading no longer claims that nothing uses the network.
- The AWS steps moved to a new "Human-only AWS steps" section, still with the same correct S3 key, the Terraform output, and the read-only `head-object` check.
- The `scripts/` row lists `enrichment_coverage.py`. A new `coverage/` row was added.
- `parameters_fixed` in the manifest now explains how v1 (a hash over the whole dump) differs from v3 (a hash within tier-small).

**Finding 4 (code hygiene): repaired.**
- The unused `write_only` parameter is gone from `cut()`. No caller passes it; the tests call `cut` with three arguments.
- `team_cap` is now read from the block-form `team_cap: / value: 50` in `rule.yaml:107-108`, and the regex matches that form. The JSON shows 50, and a new test asserts it.

**`sample: null` risk: repaired.**
- `load_rule` now refuses a `sample` that is not a mapping, before the year-tier split (diff lines 174-176).
- The new CLI tests for `sample: null` and `sample` as a list expect the message "sample must be a mapping". Without the guard, `cut()` would crash with a TypeError and that message would be missing, so both tests would fail.

**Regressions: none found.**
- The restructured `load_rule` loops keep the year-range check, the sampled-tier checks, and the nested-range check over the year tiers.
- The `make_dblp_subsets` sampling, `--only` and no-overwrite logic is the same as in the first review.
- The coverage script still verifies input checksums before reading and exits 2 before any write. JSON output is still sorted, with no timestamps.
- Crossref is still labelled SAMPLED, and the ORCID rows are still labelled as limited by the cap.
- The tier-main reference numbers are unchanged and still match the Phase 5 receipt.
ASSUMPTIONS: The regenerated JSON matches what the script produces. I confirmed the joinable and `team_cap` fields by grep, not the whole file.
RISKS:
- The earlier risks still apply: the key is hashed after Latin-1 decoding, which is safe for ASCII DBLP keys; and the coverage script overwrites its own two derived outputs.
- The manifest's "2026-11-24 run input" note does not say whether it is a UTC date. Too small to raise as a finding.
MANUAL ACTION REQUIRED: The human uploads tier-tiny using the README's "Human-only AWS steps" (admin profile, plain shell), then runs the read-only check, which should return `ContentLength` 1809697.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: The human commits the D1/D2 change set.

VERDICT: APPROVE

FINDINGS (ranked, most severe first)
none. All four findings from the first review and the `sample: null` risk are repaired and checked against the files, as described above.

FINDINGS BY OWNER
dataset-engineer: none open
