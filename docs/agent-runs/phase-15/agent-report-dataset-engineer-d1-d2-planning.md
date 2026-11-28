STATUS: COMPLETE (read-only answers; no Phase 15 work started)
OWNER: dataset-engineer
WORK ORDER: Phase 15 planning questions Q1 to Q5 (D1 10k cut, D2 offline coverage). Read-only.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: Read-only grep, sed, ls, head, and sha256sum on existing files under datasets/**, docs/**, experiments/**, scripts/**. No scripts executed. No AWS call. No network.
TEST RESULTS: not run (not applicable)
VALIDATION RESULTS: not run. All numbers below are quoted from files I read. Anything I computed is labeled ESTIMATE.

ANSWERS

**Q1. D1: the ~10k cut**

- The current script cannot cut a 10k subset of tier-small. `datasets/scripts/make_dblp_subsets.py` selects only by record type, venue key prefix and year range. The tier definition is `{name, year_from, year_to}` (`datasets/subsets/rule.yaml`, tiers block). `load_rule` (`make_dblp_subsets.py:54-80`) refuses a rule unless each tier's year range contains the previous one. The cut loop (`make_dblp_subsets.py:113-155`) has no sampling field. The v1 hash-sampling rule was retired ("The v1 rule (first N by key hash) is retired", manifest line 117).
- It also refuses to overwrite. `--write` stops if `dblp-<tier>.xml.bz2` or its `.partial` file exists for any tier (`make_dblp_subsets.py:~205`). The three existing tier files are on disk, so a rerun refuses. Raw files are never overwritten (law 6).
- What the cut would involve:
  1. Extend the rule and script (dataset-engineer, `datasets/**`). One shape is a tier field such as `sample: {n: 10000, of: tier-small, order: sha256(dblp key) ascending, first N}`. Another is a per-tier `--only` option plus a separate `--out-root`. The sampling rule must be written into `rule.yaml` and bump `rule_version` (for example `dblp-subset-v3`). Tests go in `test_make_dblp_subsets.py`.
  2. Run a new write. Output is `datasets/raw/dblp/2026-11-01/subsets/tier-10k/dblp-tier-10k.xml.bz2` plus a counts file. The slice name must match `^[a-z0-9][a-z0-9-]*$` (`scripts/run-bounded-pipeline.sh:162`). `tier-10k` is fine. Suggest a fixed N, such as exactly 10,000.
  3. Add a tier entry to `datasets/dataset-manifest.yaml`: `subset_rule.tiers_estimates`, the checksum, and `s3_prefixes` for the new tier. The prefix pattern is `s3://${SCHOLARCHAIN_BUCKET_RAW}/<raw prefix>dblp/dblp.xml.2026-11-01/subsets/<tier>/dblp-<tier>.xml.bz2` (manifest line 86). Note the manifest still says "not cut yet" there, which is stale: the tiers were cut on 2026-11-12. I would fix that in the same change. Also update `datasets/README.md` and a schema note on the sampling rule. `validate_manifest.py` has no tier checks beyond the tier-main enrichment blocks (lines 81-107), so it needs no change unless I add a check.
  4. The human uploads the file (law 5). I would supply the exact command. Its shape is `aws s3 cp datasets/raw/dblp/2026-11-01/subsets/tier-10k/dblp-tier-10k.xml.bz2 s3://${SCHOLARCHAIN_BUCKET_RAW}/<raw prefix>dblp/dblp.xml.2026-11-01/subsets/tier-10k/dblp-tier-10k.xml.bz2` with the admin profile. I would give the real bucket and prefix at that time. I would take them from the Phase 14 upload records, not invent them.
- Making it deterministic and a subset of tier-small:
  - Take the works already selected for tier-small (2024, same 85 venues). Sort by sha256 of the DBLP record key (UTF-8). Keep the first N. This depends only on the pinned dump and N, the same pattern as the Crossref sample rule (manifest line 315). A hash order avoids a bias toward a few venues. The alternative is a stratified sample per venue (more complex, and stratified rounding adds ambiguity).
  - Homepages: P4-4 adds `www` homepage records when an author name matches a selected work's author. This stays correct for the 10k set, because pass 2 uses the tier's own author set. Homepages are copied byte for byte, so a 10k tier's homepages would be a subset of tier-small's.
  - Both files are DBLP XML copies, so subset-ness can be checked by key set. I would add a test that tier-10k work keys are contained in tier-small.
- Wall clock, mostly ESTIMATE. The script streams the 1.1 GB dump twice. The recorded run of all three tiers took 308.8 s (`docs/agent-runs/phase-04/agent-report-dataset-repair-01.md:48`, the script's own figure). A single sampled tier needs about the same two passes, so about 5 to 6 minutes of machine time. My effort: about 1 to 2 hours of agent work for the rule extension, tests, the real cut, the manifest update and the checksums. Human steps: review the diff, approve the rule, upload (about 1 minute for a file of about 1.3 MB, ESTIMATE: tier-small is 7.19 MB for 56,345 works, so about 1.3 MB at 10k), then commit. A 10k tier needs a fresh `sha256` recorded and the S3 object checksum compared after the upload (read-only verification).
- Is ~10k special?
  - No minimum size or sampling rule exists in the dataset records. The rule only names the nested year tiers. The pre-P4-5 "about 25k : 100k : 400k" targets were only an example (manifest line 522). Instructor condition A2 to A4 is not in the manifest.
  - Giant teams: `team_cap` is 50 (P4-6). Teams above it send their pairs to oversize-pairs. tier-small has `max_team` 133 and 22 works over the cap (69,106 pairs over the cap; `datasets/raw/dblp/2026-11-01/subsets/counts.json`). In a 10k hash sample you expect roughly 4 over-cap works (ESTIMATE, about 22 × 10,000 / 56,345), and a very large team (450 in tier-main/large, 133 in tier-small) could appear or not. Hash sampling makes this vary, so I would record the actual over-cap count. A 10k tier would not change the ER heap concern: the exp-a manifest flags the ER step at about 7 to 8 GB of heap on tier-small. A 10k slice should need less, but that is unmeasured.
  - Check before use: `--slice` is validated only by the regex above, and `profile.json` for `dblp-only` has no `slices` restriction (the enriched profile has `"slices": ["tier-main"]`, `scripts/emr/stage-args/enriched/profile.json:4`). So `tier-10k` works with `dblp-only` without script changes. I did not read `dblp-only/profile.json` line by line for `slices`; verify that.

**Q2. D2a: is tier-small contained in tier-main?**
- Yes, by construction. `datasets/subsets/rule.yaml` tiers: tier-small 2024-2024, tier-main 2023-2024, tier-large 2010-2024. The same `record_types: [article, inproceedings]` and the same 85 venue keys apply to all tiers. The rule comment says "tier N is a subset of tier N+1 (decision P4-5)". `load_rule` enforces year nesting (`make_dblp_subsets.py:54-80`). The manifest says the same (lines 111-114, decision P3-8). Works are therefore nested. Homepages nest too, as the script docstring says.
- Not checked by me: the actual key-set containment of the written files. The counts are consistent (56,345 ⊂ 101,934). I can verify this read-only by key-set comparison if you want. A 10k hash sample of tier-small is therefore also inside tier-main, as long as the sample is drawn from tier-small.

**Q3. D2b: the existing tier-main enrichment**
- Location (gitignored, local to the human's machine, not in S3 per the manifest text "human upload after the A1 fetch; not uploaded by any script"; whether the human uploaded it is not recorded in the files I read, so UNKNOWN):
  - `datasets/raw/openalex/openalex-api.tier-main.v1/works.jsonl.gz` and `index.jsonl`
  - `datasets/raw/crossref/crossref-api.tier-main.v1/works.jsonl.gz` and `index.jsonl`
  - `datasets/raw/orcid/orcid-public-api-v3.0.tier-main.v1/records.jsonl.gz` and `index.jsonl`
  - Receipts: `datasets/raw/fetch-receipt.json` (final) and two earlier receipts. Fetched by `datasets/scripts/fetch_enrichment.py` (fetch-enrichment-v2), run by the human in Phase 5 (decisions E3, E4, P5-1, P5-2), 2026-11-12 to 2026-11-13. The manifest records the sha256 of each file (manifest lines 216-236 for OpenAlex, 310-335 for Crossref, 413-430 for ORCID).
- Completeness, per source (from `fetch-receipt.json`):
  - OpenAlex: DOI-driven and effectively complete for DOIs. 75,938 distinct DOIs in the tier-main input, 75,913 ok, 25 miss (HTTP 404), 0 failed (receipt). 101,934 works in tier-main, so 75,938 DOIs means about 25,996 works have no DOI or a repeated DOI. I did not measure which; ESTIMATE of the DOI share: about 74.5% (75,938 / 101,934), which overstates works with a DOI if some works share a DOI. 76,113 data lines include 200 byte-identical duplicates (manifest note P5-2). 15 failures in the first run were retried OK.
  - Crossref: bounded sample, NOT full coverage. 3,000 keys in the index: 2,970 ok, 30 miss. Selection: the OpenAlex misses first, then the first N tier-main DOIs by sha256 order, N = 3000, cap 3000 (decision P5-1; manifest lines 315 and 347: "a 3000-DOI sample of the 75,938 tier-main DOIs, not full coverage"). That is about 3.95% of DOIs (arithmetic: 3000/75938).
  - ORCID: bounded. 2,449 keys (2,446 ok, 3 miss, 0 failed), cap 2,000 iDs per run, each once (manifest lines 417, 428). Selection order: iDs found on both a tier-main homepage and an OpenAlex authorship, then OpenAlex-only, then homepage-only. The receipt records 46,415 distinct homepage ORCIDs in the tier-main input (`tier_main_input.distinct_homepage_orcids`). So ORCID records cover only a small fraction of the ORCID iDs present.
- Coverage numbers already recorded: counts per source above, plus counts of tier-main homepages with ORCID (44,888 of 174,075; `counts.json`) and the same for tier-small (34,828 of 126,711) and tier-large (73,703 of 359,431). Phase 5 reports contain only ER evaluation "coverage" (match decision coverage), which is a different thing; I found no per-slice enrichment coverage table. The `grep` hit list for "coverage" in `docs/agent-runs/phase-05/*.md` is all ER metrics.
- Offline join without new fetches: feasible for the DOI-driven sources.
  - Each `index.jsonl` line holds `{key, status, http, ts}` where key is the normalized DOI (OpenAlex and Crossref) or the ORCID iD (ORCID). So per-DOI status (ok/miss/failed) is in the index. A 56k or 10k slice's DOI set comes from the `<ee>` DOI links in the slice's DBLP XML, normalized with the same rule (`fetch_enrichment.py` header lines 12-13; manifest `doi_case_rule`). Since tier-small is within tier-main, every tier-small DOI has an index entry for OpenAlex (75,938 keys = tier-main DOIs) and a Crossref entry only if it was in the 3,000 sample.
  - The ORCID join needs the ORCID iDs per work: take OpenAlex `works.jsonl.gz` authorships (`author.orcid`), restricted to the slice's DOIs, plus homepage ORCIDs, then look the iDs up in the ORCID index. This only reads existing files. I did not verify the exact JSON field layout beyond the manifest summary (`authorships[author{id,display_name,orcid}]`).
- What the numbers would mean:
  - OpenAlex: match rate by DOI = ok / works-with-DOI in the slice. It says nothing about works without a DOI (they were never looked up; this is not a miss). The denominator must be stated: works with a DOI versus all works. Per-author ORCID presence in OpenAlex authorships is another measure.
  - Crossref: share of the slice's DOIs that fall in the 3,000-DOI sample, and the hit rate within the sample. Because the sample is hash-ordered over tier-main DOIs, the expected number inside tier-small is about 3,000 × (tier-small DOIs / 75,938), so roughly 2,000 (ESTIMATE, not measured), and fewer for a 10k slice (roughly 400, ESTIMATE). This is a sampling design limit, not a measure of Crossref's real coverage. The report must say "sampled" and not present it as Crossref coverage.
  - ORCID: "linkage per author mention" is meaningful only for the iDs actually fetched. The fetch was capped at 2,000-2,449 iDs of a far larger set, so per-mention ORCID coverage is a lower bound set by the cap, not by the Registry. Two different questions: (a) how many author mentions carry an ORCID iD (from DBLP/OpenAlex, no fetch needed), and (b) how many of those iDs have a fetched ORCID record. (a) is a fair coverage figure. (b) is a cap artifact.

**Q4. D2c: effort and ownership**
- The offline coverage computation is a read-only join over existing files. About 0.5 to 1 day of work for one agent (ESTIMATE; I have not built it). The inputs are DBLP tier XML (DOIs, ORCID attributes), three `index.jsonl` files, and OpenAlex `works.jsonl.gz` for authorship ORCIDs.
- Ownership: this is a gap in the path map and I cannot assign it. The candidates:
  - dataset-engineer owns `datasets/**` and the enrichment records. A coverage table that documents the enrichment and its limits fits a manifest or schema note under `datasets/**`. This is the best match for the provenance side (how the subset was chosen, A4).
  - experiment-engineer owns `experiments/**` and the per-run result tables (L6: derived tables are made by scripts under `experiments/` from raw files). The "per run" reporting line belongs there.
  - hadoop-engineer and entity-resolution-engineer do not fit. The computation is not a MapReduce job and does not touch match policy.
  - A clean split: dataset-engineer produces a coverage table for tier-small and the 10k slice from the Phase 5 enrichment (a committed derived artifact under `datasets/**`, with a script under `datasets/scripts/`). experiment-engineer cites it in the per-run summary. The orchestrator or human decides; I am not choosing the owner (CLAUDE.md "ambiguous ownership").
- Versus building enriched 10k and 56k slices plus an enriched AWS profile:
  - The enriched profile today allows only tier-main: `scripts/emr/stage-args/enriched/profile.json:4` has `"slices": ["tier-main"]`, and `run-bounded-pipeline.sh:183-186` refuses any other slice for that profile (infra-engineer owns `scripts/**`; stage-args files are infra's per the exp-b manifest note). The enrichment files hold only tier-main DOIs (profile.json line 3).
  - An enriched 10k or 56k run needs: enrichment files trimmed to each slice (new snapshot labels or a documented subsetting rule under `datasets/**`, new checksums), upload of those files by the human, a profile change by infra-engineer, stage-arg checks for the j02 inputs, and a new run. Roughly 2 to 3 times the work of D2, and it adds an upload and a larger AWS run. I have not estimated cost, and I cannot.
  - D2's offline route avoids all of that. The tradeoff: the AWS runs are DBLP-only, so the graph has no enrichment edges, and the coverage numbers describe what enrichment would cover, not what the run used.

**Q5. Records that bear on the human's reading of A4 and L3**
1. "Enrichment coverage per source reported for each run" (L3, `docs/agent-runs/phase-15/prompt.md:73`) and A4 ("explain how the subset was chosen and report the actual coverage per source", `docs/agent-runs/instructor-approval-2026-11-19.md:40`; its status column says "Partly recorded"): the offline numbers are slice-level properties of the Phase 5 fetch. For a DBLP-only run, those figures are not coverage the run achieved. Say "enrichment coverage available for the slice", not "coverage of the run". Whether that satisfies A4's "actual coverage" is an instructor-interpretation question for the human.
2. Crossref is a 3,000-DOI hash sample and ORCID is capped at about 2,000 iDs (manifest lines 315, 347, 417; receipt `crossref_selection` and `caps`). Per-source numbers for a 10k or 56k slice will be much lower and uneven. Honest reporting shows them as sampled, with the denominators.
3. Stale text: manifest line 86 still says the subset tiers are "not cut yet", though `counts.json` and the files show they were cut on 2026-11-12. The manifest line 81 also says "not yet cut". I would fix these in the same dataset change.
4. Enrichment is DOI driven (manifest `subset_rule` rule lines). Works without a DOI get no OpenAlex or Crossref lookup, so a slice's OpenAlex coverage rate depends on the share of works with a DOI (about 74.5% in tier-main by the arithmetic above, ESTIMATE).
5. No contradiction found about nesting: tier-small within tier-main holds. The D1 plan "use tier-small as the ~50k scale" matches exp-a's tier-small (56,345 works). The exp-b manifest uses tier-main DBLP-only, not enriched; that run's scale (101,934) is not 50k, and the L3 text says B is 50k. That is a plan inconsistency for the orchestrator, not a dataset-record contradiction.

Dataset table (all from files read this session)
| Dataset | Snapshot | License | Size / counts | Checksum | Source of facts |
|---|---|---|---|---|---|
| DBLP tier-small | dblp.xml.2026-11-01, 2024 | not re-read; see manifest dblp.license | 56,345 works, 7,189,056 bytes | sha256 4f923f3adc2bb2802136316667ebc443584afde921985b800cc0b139ede5f128 (recomputed now by sha256sum) | `datasets/raw/dblp/2026-11-01/subsets/counts.json`; sha256sum output |
| DBLP tier-main | same, 2023-2024 | same | 101,934 works, 11,477,676 bytes | 778929998703d95f52df20b63075fe9e432130ad27d48b55be2f9e8a8ff862ad (matches receipt) | counts.json; receipt `tier_main_input` |
| DBLP tier-large | same, 2010-2024 | same | 394,713 works, 35,755,999 bytes | 439a0fcc73a58b8951a4367058af73cf12ad191f93720f2c950b7a6946cdff1f (sha256sum now) | counts.json; `ls`; sha256sum |
| OpenAlex tier-main | openalex-api.tier-main.v1, retrieved 2026-11-13 | CC0 (manifest, cited to openalex.org/about, human check 2026-11-12) | 75,938 DOIs: 75,913 ok, 25 miss, 0 failed | works.jsonl.gz 7a12e2be2e4001b655a5ca577bc15566fba2147d8c6500abea7a894ff6869875 | `fetch-receipt.json`; manifest lines 216-236 |
| Crossref tier-main | crossref-api.tier-main.v1 | not re-read here | 3,000 keys: 2,970 ok, 30 miss (sample) | works.jsonl.gz 57d000cd0cdc69fbf508bd3aba0994e9dcdcd3f27035d9e6bea4a13e3d3b4e54 | receipt; manifest lines 310-347 |
| ORCID tier-main | orcid-public-api-v3.0.tier-main.v1 | not re-read here | 2,449 keys: 2,446 ok, 3 miss | records.jsonl.gz 7a79e437c472f101c0b0a31758c6b67c97334ed9ff56f0758a174c7aa8846600 | receipt; manifest lines 413-430 |
| tier-10k | not cut | n/a | none yet; ESTIMATE about 1.3 MB | none (not invented) | n/a |

ASSUMPTIONS
- The Phase 5 enrichment files still exist on the human's disk as the manifest and receipt describe. I saw the receipt and the index file starts, not a full integrity check.
- The 10k sampling rule (sha256 of key, first N) is my proposal, not a ratified rule. The human or orchestrator must approve it before the cut.

RISKS
- Sampling rule and any `rule_version` bump are a project decision for the human.
- A hash sample changes the over-cap team count and could change ER heap behavior in a way I have not measured.
- Per-source coverage for slices will be heavily shaped by the Crossref and ORCID caps. A reader may misread it as real source coverage.
- Whether the enrichment files were ever uploaded to S3 is not recorded in the files I read.

MANUAL ACTION REQUIRED (if the human approves D1): approve the 10k sampling rule and N; run the S3 upload command I will give for `tier-10k` with the admin profile; commit.

BLOCKED-ON OWNER: none for these answers. Open ownership question: who owns the offline per-run coverage table (dataset-engineer for the slice-level table under `datasets/**`, experiment-engineer for the per-run report). The orchestrator or human should decide; I have not picked.
BLOCKED-ON EVIDENCE: n/a
NEXT GATE: human decision on D1 (rule and N), D2 (offline coverage and its owner), and whether the exp-b scale (tier-main 101,934) matches the 50k wording of L3.

Unresolved dataset questions
1. The sampling rule and N for the 10k cut (hash of key, first N, versus a venue-stratified sample), and whether to bump `rule_version`.
2. Whether the human uploaded the Phase 5 enrichment files to S3 (not recorded in what I read).
3. Whether `dblp-only/profile.json` has a `slices` restriction (I did not read it; the enriched one does).
4. The exact JSON field layout of OpenAlex authorships for the ORCID join (only the manifest summary was read).
5. Whether the instructor accepts slice-level availability numbers as "actual coverage per source" for DBLP-only runs.
6. Crossref and ORCID license text and the DBLP license were not re-read this session; I made no claim beyond the manifest.

---
Orchestrator notes (not part of the agent's report):
- Read-only planning answer (2026-11-25/26, before any Phase 15 work).
- Question 3 answered by the orchestrator: scripts/emr/stage-args/dblp-only/profile.json has `"slices": null`, so
  any slice name passes run-bounded-pipeline.sh. experiment-engineer separately found that
  experiments/runners/emr-pipeline.sh:71 requires `^tier-[a-z]+$` (letters only), so `tier-10k` would be refused by
  the experiment runner unless that regex changes (experiment-engineer's file) or the tier is named with letters.
