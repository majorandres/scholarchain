STATUS: COMPLETE
OWNER: dataset-engineer
WORK ORDER: Phase 4, wave 0, dataset-engineer items P3-20, D-real, D-split, D-venues (docs/agent-runs/phase-04/prompt.md)

FILES CREATED (all under datasets/**):
- datasets/samples/dblp/dblp_real_sample.xml (23 real records, 10613 bytes, sha256 8cdd2a08b76426b2dac112eca5c37b2b1dfd254fbc6e34e5f25c1e2fa8fce593)
- datasets/scripts/dblp_stream.py (155 lines, sha256 14e50f56880000f5cc50fdecf5b7e182b24563fc3053fc69491a91b188c0bdbb)
- datasets/scripts/extract_dblp_real_sample.py (141 lines, sha256 89536a18894bc9ef7a7a3bad63926805ddcd2991c661ebaddabb7425f8a97815)
- datasets/scripts/make_dblp_subsets.py (209 lines, sha256 9de1553e9548d776a7447fe08c19841621309270917ad1c753c5e113d64c04b3)
- datasets/scripts/test_make_dblp_subsets.py (187 lines, sha256 fe61713b3924869a1d2af37b153f3974f07a32c16ee51a3adfcd5cca5bbb9e2d)
- datasets/scripts/count_dblp_venues.py (134 lines, sha256 6c6b3a599a2a42ffa8ba3a69f77d935a624688850a55e2a2eca15732689c309d)
- datasets/scripts/analyze_venue_options.py (165 lines, sha256 6a0fa064ecfb03db0ff68dd41a7feadd8d0177a52d775795eebcca9339937001)
- datasets/subsets/rule.yaml (34 lines, sha256 7961a2e1f72e2a4480273c53925e8224c535844021f6d226c2dcd0d3c9777d96)
- datasets/subsets/venue-options.yaml (120 lines, sha256 76022c16b45a80686d3e982cf4a7546ce7896a3a4d873fe58f12852ea5b3060c)
- datasets/subsets/venue-proposal.md (174 lines, sha256 af9a842aa1e149fde18152d4325d00c7009dc0d0645a9e17ab934a2644fb1d8f)
- Gitignored outputs written by my scripts under datasets/raw/dblp/2026-11-01/: venue-counts/ (superseded, invalid, see Deviations), venue-counts-v2/ (valid: venue_year_type_counts.tsv, works.tsv.gz, authors.tsv, venue_labels.tsv, dump_facts.json, run_summary.json, options_report.txt); datasets/raw/dblp/fixture-test/ (test scratch, removed by the test, the empty parent folder remains).

FILES MODIFIED: datasets/dataset-manifest.yaml, datasets/README.md, datasets/schemas/dblp.md (rewritten), datasets/scripts/validate_manifest.py, datasets/scripts/test_validate_manifest.py. The raw dump and DTD were only read.

COMMANDS RUN (all as python3 -B datasets/scripts/<script>.py from the repo root; no network, no sbt, no commit):
1. extract_dblp_real_sample.py (dry runs, then --write --replace)
2. count_dblp_venues.py (run twice, see Deviations)
3. analyze_venue_options.py --top 70, --top 420, --options venue-options.yaml (several times)
4. validate_manifest.py; validate_manifest.py --verify-raw
5. test_validate_manifest.py; test_make_dblp_subsets.py
6. git status --short, git diff, sha256sum, wc, grep, head-style reads on committed files.
One awk command was blocked by the guard (class X1, documented false block); I did not work around it and read the file with the Read tool instead.

TEST RESULTS
- python3 -B datasets/scripts/test_validate_manifest.py: final run prints RESULT: PASS, exit 0. Cases: real manifest, control round-trip, 7 original broken cases, 6 new broken cases (record_keys mismatch, record_types mismatch, record_keys missing, DBLP dump sha256 not hex, DTD checksum entry missing, real sample without </dblp>), record regex cases now including data and person, 5 ORCID cases and the Unicode cases. An earlier run failed once on `<person ...>` because validator DBLP_TYPES lacked `person`; fixed, rerun passed.
- python3 -B datasets/scripts/test_make_dblp_subsets.py: final run RESULT: PASS (44 ok lines, no FAIL). Run output (tier table on the real sample with a test rule, team_cap 8):
  tier t-a 2024-2025 works 4, distinct_authors 27, pairs(n<=cap) 39, works>cap 1, pairs_over_cap 55, max_team 11
  tier t-b 2020-2026 works 4, 27, 39, 1, 55, 11
  tier t-c 1960-2026 works 8, 37, 51, 1, 55, 11
  Checks: dry run writes nothing; --write writes three bz2 tiers; each tier starts with the dump's declaration, DOCTYPE and root, ends with </dblp>, record count and bytes equal an independent regex expectation, every record is a byte substring of the sample, nested tiers contain each other, well-formed XML after replacing undefined DTD entities; second --write refuses to overwrite; refusals for: sample without --fixture-sha256, wrong fixture sha, --out-root outside datasets/raw/, --out-root equal to the real subsets folder, a copy outside datasets/samples/, non-nested tiers. With the pinned dump present (hashing only): --fixture-sha256 together with the pinned dump is refused, and --write on the pinned dump with the placeholder venue list is refused ("not APPROVED") and creates no output. Also a scanner case: two records glued on one line are both found.
- sbt: not run, as instructed.

VALIDATION RESULTS
- `python3 -B datasets/scripts/validate_manifest.py` -> `OK: manifest valid. datasets=4 samples=5 shared_dois=5 shared_orcids=6`, exit 0.
- `python3 -B datasets/scripts/validate_manifest.py --verify-raw` -> `verified raw file dblp-2023-06-28.dtd: sha256 03ec35cb34a4227572a0e89da407b06b6e44a6cc23e19cabc3b49b702a5f897d, 13134 bytes`, `verified raw file dblp-2026-11-01.xml.gz: sha256 0376ad019b216553faff0a14e1757b2d4c7a3b84c1beacf0511ef83695211b18, 1116142729 bytes`, `OK: manifest valid ...`, exit 0. So the sha256 values and sizes are MEASURED by me (streamed); MD5 values are CITED through the human's P3-19 record (I did not fetch the DROPS pages or recompute MD5).
- Real-sample extraction: `extract_dblp_real_sample.py --max-scan 12000000 --write --replace` scanned 8,401,912 records in 1m27s, selected 23 records, wrote the file (sha256 above). Criteria not met in the scanned part: type person, multiline title, non-ASCII byte. The full-dump pass later showed these do not exist in the dump at all (see key facts).
- Venue count run (final, valid): `python3 -B datasets/scripts/count_dblp_venues.py` -> input sha256 verified (1.0 s), 13,073,341 records read, wall clock 236.2 s (shell `time`: real 3m56.382s), 82,802 venue-year-type cells, 3,211,240 distinct author names in article+inproceedings 2010-2024.

KEY FACTS FOUND (all MEASURED over the whole pinned dump, in dump_facts.json)
- Records per type: article 4,500,269; www 4,230,393; inproceedings 3,994,940; phdthesis 158,401; incollection 71,247; proceedings 65,785; data 30,631; book 21,648; mastersthesis 27; person 0.
- IMPORTANT for hadoop-engineer (H2): the dump is NOT one record per line. Sometimes a closing tag is followed on the same line by the next record's start tag (e.g. `</incollection><incollection mdate=... key=...>`). A line-based reader silently loses records. My first scanner was line based and lost records; dblp_stream.py now scans tags, not lines. Record boundaries must be found by tag, never by line start. Documented in schemas/dblp.md, the manifest and a test.
- orcid attribute exists on author/editor elements: 4,051,478 records (article 2,390,253; inproceedings 1,605,628; data 23,039); never on www records. www records give ORCID as `<url>https://orcid.org/...</url>` (254,738 of 4,230,393). www records list name variants as `<author>` elements and carry `<note type="affiliation">`.
- No multiline title (text before first inline tag), no `person` record, and no byte above 0x7F in any record: non-ASCII appears only as DTD entities. So the real sample cannot cover multiline titles, person, or raw Latin-1 bytes; the synthetic sample keeps multiline title and numeric character references.
- www records have no year (4,230,376 of 4,230,393); 2,905 data and 3 article records lack a year.
- SIGMOD papers moved from conf/sigmod to journals/pacmmod in 2023 (68 vs 228 conf/sigmod works in 2023 vs 2019); venue-options.yaml option A includes both.

D-real sample content (23 records, order): reference/vision/X14bd, reference/vision/2014, reference/crypt/Kaliski11w, reference/med/2013, ms/Klaas2007, data/13/WangB26a, dblpnote/neverpublished, series/sapere/Freed13, series/sapere/BerkeleyR13, series/sapere/BishopNC13, series/ssw/Vougiouklis20, series/sci/MizunoL15, series/sci/GayB13, conf/dac/RoquetSRTSK24, conf/dac/GordonO64, conf/dac/JiangLZWGWYLWHL25, conf/dac/LevitanC09, conf/rlc/0001S024, conf/rlc/AyoubSZCGSS24, conf/www/CibranVVSJ07, homepages/52/2402-2, homepages/52/2073, journals/cai/Nissan98. Types: incollection, book, proceedings, mastersthesis, data, article, inproceedings, phdthesis, www (person absent from dump). Contains: author/editor orcid attributes, www with orcid.org url and a "0002" variant, www with 3 name variants, disambiguated names (0001/0002/0007), entities in author, title, school and www name, inline markup (`<i>`) in a title, records without author/year/pages/ee, an `article` with a `conf/rlc` key, teams of 0, 1, 2, 3, 6, 7, 11 authors. Header is the dump's own `<?xml ... ISO-8859-1?>`, `<!DOCTYPE dblp SYSTEM "dblp-2023-06-28.dtd">`, `<dblp>`; record bytes unchanged, records separated by newlines. The validator now checks record_keys, record_types, a complete document shell and a 60 record limit.

D-split design (make_dblp_subsets.py + subsets/rule.yaml)
- Streams the .gz once, no decompress to disk; refuses unless sha256 AND size equal the pinned values. Default is a dry run (counts only). `--write` writes `<out-root>/<tier>/dblp-<tier>.xml.bz2` via `.partial` then rename, never overwrites, and on the pinned dump is refused while rule.yaml venues.status is not APPROVED (P3-8). Prints per tier: works, distinct author names, sum of n(n-1)/2 for teams 2..team_cap, works and pairs above the cap, max team. The real tiers were NOT cut (no subsets/ folder exists).
- Sha override choice: `--fixture-sha256 HEX` (explicit, no env var, no default). It is honoured only when the input is NOT the pinned dump (the pinned dump plus the flag is an error, not a silent no-op) and ALL hold: file <= 1 MiB, file under datasets/samples/, its sha256 equals HEX, `--out-root` under datasets/raw/ but not under the real subsets folder. The 1.1 GB dump outside datasets/samples/ can never satisfy those, so the override cannot apply to the real dump. Fixture runs skip the venue approval gate only because the fixture is not the real dump.
- rule.yaml: record_types [article, inproceedings]; venue keys placeholder (conf/sigmod, conf/vldb, conf/icde, conf/kdd, journals/pvldb), status PLACEHOLDER-NOT-APPROVED; team_cap 50 (PLACEHOLDER, to be replaced by core's value); nested tiers tier-25k 2023-2024, tier-100k 2020-2024, tier-400k 2015-2024 (placeholders).

D-venues proposal summary (full tables in datasets/subsets/venue-proposal.md; all MEASURED; team cap 50; "edges" = distinct unordered author-name pairs before entity resolution)
| Option | window | works | distinct authors | pair candidates | edges |
|---|---|---:|---:|---:|---:|
| A data management/mining/IR/Web (43 keys) | 2022-2024 | 25,785 | 54,908 | 304,626 | 229,210 |
| A | 2020-2024 | 39,650 | 72,776 | 440,562 | 317,745 |
| A | 2015-2024 | 69,697 | 102,447 | 660,077 | 454,358 |
| A | 2010-2024 | 95,279 | 121,399 | 804,124 | 540,766 |
| B AI/ML/vision/language (42 keys) | 2024 | 47,284 | 110,740 | 638,473 | 515,464 |
| B | 2022-2024 | 114,855 | 177,171 | 1,402,159 | 988,165 |
| B | 2020-2024 | 168,124 | 215,831 | 1,924,900 | 1,296,300 |
| B | 2015-2024 | 244,976 | 263,013 | 2,464,097 | 1,602,896 |
| C top 60 venue keys by volume, no CoRR (a rule, not a topic) | 2024 | 119,714 | 304,439 | 1,353,439 | 1,159,540 |
| C | 2021-2024 | 424,060 | 698,419 | 4,402,945 | 3,324,059 |
| C | 2015-2024 | 805,215 | 1,008,293 | 7,476,394 | 5,307,499 |
| D = A union B (85 keys) | 2023-2024 | 101,934 | 176,084 | 1,287,305 | 938,707 |
| D | 2015-2024 | 314,673 | 322,876 | 3,124,174 | 1,995,688 |
| D | 2010-2024 | 394,713 | 367,780 | 3,545,266 | 2,234,936 |
| reference only: journals/corr | 2015-2024 | 625,889 | 618,276 | 5,917,037 | 3,885,310 |
Conclusions the human must weigh: (1) nested year windows cannot give 25k : 100k : 400k (windows scale about 3 to 4x from 2 to 10 years, not 16x); (2) no topical option reaches 400k works, only C (and CoRR); (3) about 6 to 7 edges per work in every option, so 400k works is 2.5M to 3M+ edges, in tension with the "below 1M edges" guideline; A at any window, B up to 2022-2024 and D up to 2023-2024 stay below 1M edges; (4) mixed tiers (venue sets growing with the tier) would hit all three sizes but break the P3-8 shape; human decision. Teams up to 450 authors (B, D), 279 (C); 81 to 100 teams above 50 in 2015-2024 for B/C/D.

ASSUMPTIONS
- Venue key = first two segments of the DBLP key when it starts with conf/ or journals/. Work = article or inproceedings with a <year>. Distinct authors/edges count raw name strings (dblp disambiguation suffix included), not resolved persons.
- team_cap 50 in rule.yaml and venue-options.yaml is a placeholder; the real cap is core configuration (H5).
- Record bytes in the sample and tiers run from start tag to closing tag inclusive, separated by newlines (the dump's own separators, which vary, are not preserved).
- Real-sample selection uses the first small (<=3500 bytes) record per criterion within the first 8.4M records; it is deterministic, not random.
- The "instructor's approved scale" is not quoted in the work order beyond "a graph below 1M edges is acceptable"; I used only that and did not invent a number.

RISKS
- Deviation from "only full-dump read": the dump was read in full more than once: (a) extractor dry run partial 4M records, (b) extractor dry run to 6.0M, (c) first venue pass (line-based scanner, 13,073,341? no: 8,199,986 records, INVALID because it lost records glued on one line), (d) extractor --write run (8.4M records), (e) the valid venue pass (236 s). Cause: I found the glued-record layout only after pass (c), so the venue pass had to be repeated, and the sample extraction needed its own scan. All were read-only and local. The invalid folder datasets/raw/dblp/2026-11-01/venue-counts/ remains (I cannot delete; the human may remove it). venue-counts-v2/ is the valid one and the default of the script.
- test_make_dblp_subsets.py creates and removes a temp folder under datasets/raw/dblp/fixture-test/ (gitignored); an empty fixture-test folder remains.
- The 3.2M-name authors.tsv (76 MB) and works.tsv.gz are personal-data-bearing derived files in the gitignored raw folder; not committed or uploaded.
- venue-proposal figures depend on the November 2026 snapshot and on the 50 team cap placeholder.
- download_dblp.sh was not changed; its text still assumes the old file names dblp.xml.gz and dblp.dtd and the human-download flow (not exercised in this wave).

MANUAL ACTION REQUIRED
- Human: choose a venue option (or a mixed-tier scheme) from datasets/subsets/venue-proposal.md and approve the year windows (P3-8). Then a dataset-engineer work order updates rule.yaml (venues.status APPROVED), and the tiers are cut with `python3 -B datasets/scripts/make_dblp_subsets.py --write` (reads the whole dump, writes under datasets/raw/dblp/2026-11-01/subsets/).
- Human (optional): delete the superseded datasets/raw/dblp/2026-11-01/venue-counts/ folder. Any S3 upload of the dump, DTD, samples or tiers is a human AWS write; I produced none.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: manifest validation and its test pass (observed above). Wave 0 sbt check belongs to domain-engineer. Wave 1 (hadoop-engineer, entity-resolution-engineer) can start; hadoop-engineer must read the glued-record finding above and use datasets/samples/dblp/dblp_real_sample.xml plus the DTD at datasets/raw/dblp/2026-11-01/dblp-2023-06-28.dtd. Human decision on the venue option gates cutting the tiers (before the scalability experiments, per the human gate checklist).

Dataset table
| Dataset | Snapshot | License | Size | Checksum | Source of each fact |
|---|---|---|---|---|---|
| dblp (pinned dump) | dblp.xml.2026-11-01, file dblp-2026-11-01.xml.gz | CC0 1.0 (ODC-BY secondary, attribution requested) | 1,116,142,729 bytes; 13,073,341 records | sha256 0376ad019b216553faff0a14e1757b2d4c7a3b84c1beacf0511ef83695211b18 (MEASURED by me via --verify-raw); MD5 18ad5db59592406ec74289975c4b44cb (CITED: DROPS page via the human's P3-19 check, not fetched by me) | size/sha256/counts MEASURED; license CITED to dagstuhl.de license-change announcement (Phase 3 orchestrator fetch); snapshot and MD5 CITED to DROPS artifact page via P3-19 |
| dblp DTD | dblp-2023-06-28.dtd | same as dump | 13,134 bytes | sha256 03ec35cb34a4227572a0e89da407b06b6e44a6cc23e19cabc3b49b702a5f897d (MEASURED); MD5 96e4283e71886dec2173718957293648 (CITED via P3-19) | as above |
| dblp real sample | dblp-real-sample.2026-11-11 (PROJECT-CHOSEN label) | CC0 1.0 | 10,613 bytes, 23 records | sha256 8cdd2a08b76426b2dac112eca5c37b2b1dfd254fbc6e34e5f25c1e2fa8fce593 (MEASURED) | extracted by extract_dblp_real_sample.py from the pinned dump |
| dblp synthetic sample | dblp-synthetic-sample.2026-11-11 | CC0, hand-written | unchanged, 11 records | 6d792ac3c9b677ebd8a8cb3231bab8ab310657eb5a86fc5d6e3323ac0cd4f5f9 (unchanged) | Phase 3 manifest |
| openalex, crossref, orcid | unchanged from Phase 3 | unchanged | unchanged | unchanged | not touched in wave 0 |
Linkage keys for dblp: dblp:<key>; dblp:homepages/... (www person key, H10); doi: from ee https://doi.org/...; orcid: from author/editor orcid attributes and from orcid.org urls in www records; name strings with 4-digit suffix are not identifiers.

Unresolved dataset questions
1. Venue list, year windows and tier shape (P3-8): human decision, see the proposal and its four tensions. rule.yaml stays PLACEHOLDER; tiers not cut.
2. dblp.org copyright page still unreachable by script (Anubis/202); license rests on the Dagstuhl announcement; MD5s are cited via the human's record, not fetched.
3. Team cap value: placeholder 50 in rule.yaml and venue-options.yaml; must be aligned with core's H5 configuration.
4. Pinned dump lacks multiline titles, person records and raw non-ASCII bytes, so those parser cases rest on the synthetic sample (or hadoop-engineer's own test fixtures).
5. OpenAlex license, ORCID redistribution, DOI case rule, Crossref/OpenAlex throughput questions: unchanged from Phase 3 (listed in the manifest).
6. download_dblp.sh text still names the conventional file names and was not updated.

DIFFS (verbatim `git diff` of tracked files; `git diff --no-index /dev/null <file>` was not run for new files)

Deviation on the diffs: the new files total about 1,300 lines of script code and prose, so I give path, line count and sha256 above instead of pasting them (and the real sample: sha256, size and record list above, as allowed). The orchestrator can archive them with `git diff --no-index /dev/null <file>` for each path in FILES CREATED. The tracked-file diffs follow.

--- git diff -- datasets/README.md datasets/scripts/validate_manifest.py datasets/scripts/test_validate_manifest.py ---
diff --git a/datasets/README.md b/datasets/README.md
index c21b658..c0b7c9d 100644
--- a/datasets/README.md
+++ b/datasets/README.md
@@ -4,17 +4,24 @@ Owner: dataset-engineer. The manifest `dataset-manifest.yaml` is the source of t
 
 | Path | Tracked | Content |
 |---|---|---|
-| `dataset-manifest.yaml` | yes | DBLP, OpenAlex, Crossref, ORCID: license, snapshot, caps, linkage keys, samples |
+| `dataset-manifest.yaml` | yes | DBLP, OpenAlex, Crossref, ORCID: license, snapshot, caps, linkage keys, checksums, samples |
 | `schemas/` | yes | schema notes and linkage-key tables per source |
-| `samples/` | yes | small legal samples, each listed with sha256 in the manifest |
-| `scripts/` | yes | `fetch_samples.py`, `download_dblp.sh`, `validate_manifest.py` |
-| `raw/`, `downloads/`, `snapshots/` | no (gitignored) | request cache and log, full downloads. The cache keeps FULL responses (abstracts, ORCID biographies and keywords). It is never committed or uploaded, the scripts never overwrite it, and the human may delete it. Committed samples drop all of those. |
+| `samples/` | yes | small legal samples, each listed with sha256 in the manifest (DBLP: one real, one synthetic) |
+| `subsets/` | yes | `rule.yaml` (subset rule, venue list is a PLACEHOLDER), `venue-options.yaml` and `venue-proposal.md` (candidate venue sets with measured counts) |
+| `scripts/` | yes | `fetch_samples.py`, `download_dblp.sh`, `validate_manifest.py`, `dblp_stream.py`, `extract_dblp_real_sample.py`, `make_dblp_subsets.py`, `count_dblp_venues.py`, `analyze_venue_options.py` and the tests |
+| `raw/`, `downloads/`, `snapshots/` | no (gitignored) | the pinned DBLP dump and DTD (`raw/dblp/2026-11-01/`), derived venue tables, request cache and log. The cache keeps FULL responses (abstracts, ORCID biographies and keywords). It is never committed or uploaded, the scripts never overwrite it, and the human may delete it. Committed samples drop all of those. |
 
-Commands (none needs a secret):
+Commands (none needs a secret, none uses the network):
 
 - Run every script from the repository root as `python3 -B datasets/scripts/<script>.py` (no bytecode is written).
-- `python3 -B datasets/scripts/validate_manifest.py` validates the manifest offline;
-  `python3 -B datasets/scripts/test_validate_manifest.py` tests it and the ORCID rule.
+- `python3 -B datasets/scripts/validate_manifest.py` validates the manifest offline (`--verify-raw` also recomputes the
+  sha256 of the raw dump and DTD); `python3 -B datasets/scripts/test_validate_manifest.py` tests it and the ORCID rule.
+- `python3 -B datasets/scripts/test_make_dblp_subsets.py` tests the subset script and the record scanner on the real sample.
+- `python3 -B datasets/scripts/extract_dblp_real_sample.py` shows (dry run) how the real sample is selected from the
+  pinned dump; `--write` writes it. The dump is read, never modified.
+- `python3 -B datasets/scripts/make_dblp_subsets.py` dry-run counts for the tiers in `subsets/rule.yaml`; `--write`
+  is refused until the venue list is APPROVED by the human (P3-8). It reads the whole dump.
+- `python3 -B datasets/scripts/count_dblp_venues.py` and `analyze_venue_options.py` produced `subsets/venue-proposal.md`.
 - `python3 -B datasets/scripts/fetch_samples.py` bounded sample mode: at most 50 requests per source per run,
   1 request/second, cached, so a second run makes no request. Never downloads a corpus.
 - `bash datasets/scripts/download_dblp.sh` prints the plan and the `aws s3 cp` commands. A full download needs
diff --git a/datasets/scripts/test_validate_manifest.py b/datasets/scripts/test_validate_manifest.py
index df6e0f4..d7c9162 100644
--- a/datasets/scripts/test_validate_manifest.py
+++ b/datasets/scripts/test_validate_manifest.py
@@ -106,6 +106,36 @@ def main():
         save(root, m)
         cases.append(("missing pacing value (sample_mode.min_seconds_between_requests_per_source)", root,
                       "sample_mode.min_seconds_between_requests_per_source must be a positive number"))
+        def real_dblp(m):
+            return next(s for s in m["samples"] if s["source_dataset"] == "dblp" and s["synthetic"] is False)
+
+        root, m = scratch(tmp, "keys")
+        real_dblp(m)["record_keys"][0] = "reference/vision/WRONG"
+        save(root, m)
+        cases.append(("real DBLP sample: record_keys differ from the file", root,
+                      "record_keys do not match the keys in the file, in order"))
+        root, m = scratch(tmp, "types")
+        real_dblp(m)["record_types"] = real_dblp(m)["record_types"][1:]
+        save(root, m)
+        cases.append(("real DBLP sample: record_types differ from the file", root, "record_types"))
+        root, m = scratch(tmp, "nokeys")
+        del real_dblp(m)["record_keys"]
+        save(root, m)
+        cases.append(("real DBLP sample: record_keys missing", root, "a real DBLP sample needs record_keys and record_types"))
+        root, m = scratch(tmp, "dblpsha")
+        m["datasets"]["dblp"]["checksums"]["value"]["dblp-2026-11-01.xml.gz"]["sha256"] = "UNVERIFIED"
+        save(root, m)
+        cases.append(("DBLP dump sha256 not a hex digest", root,
+                      "dblp.checksums.dblp-2026-11-01.xml.gz.sha256 is not 64 lower-case hex digits"))
+        root, m = scratch(tmp, "dtdmissing")
+        del m["datasets"]["dblp"]["checksums"]["value"]["dblp-2023-06-28.dtd"]
+        save(root, m)
+        cases.append(("DBLP DTD checksum entry missing", root, "dblp.checksums.value lacks an entry for dblp-2023-06-28.dtd"))
+        root, m = scratch(tmp, "truncated")
+        save(root, m)
+        p = root / "samples" / "dblp" / "dblp_real_sample.xml"
+        p.write_bytes(p.read_bytes().replace(b"</dblp>\n", b""))
+        cases.append(("real DBLP sample without the closing </dblp>", root, "does not end with </dblp>"))
         for label, root, expected in cases:
             rc, out = run(root)
             check("broken: %s" % label, rc == 1 and expected in out,
@@ -117,6 +147,8 @@ def main():
         ('<article mdate="2020-01-01" key="a/b/C2">', 1),
         ("<inproceedings mdate='2020-01-01' publtype='x' key='a/b/C3'>", 1),
         ('<www mdate="2020-01-01" key="homepages/x/Y">', 1),
+        ('<data mdate="2026-10-30" key="data/13/WangB26a">', 1),
+        ('<person key="homepages/x/Z" mdate="2020-01-01">', 1),
         ('<article mdate="2020-01-01">', 0),
         ('<article-x key="a">', 0),
         ('<article mdate="k key=1">', 0),
diff --git a/datasets/scripts/validate_manifest.py b/datasets/scripts/validate_manifest.py
index 3f52976..42f2ef2 100644
--- a/datasets/scripts/validate_manifest.py
+++ b/datasets/scripts/validate_manifest.py
@@ -6,7 +6,11 @@ hard caps (records and bytes) are present and positive; the schema note exists;
 is listed, exists, matches its sha256 and record count, and carries a license; synthetic samples are
 labelled in the manifest and in the file; identifiers link across the four sources.
 
-Usage: python3 -B datasets/scripts/validate_manifest.py [--root DATASETS_DIR] [--manifest FILE]
+Phase 4 additions: the DBLP checksum entries (sha256, md5, bytes of the pinned dump and DTD); every DBLP sample
+is a complete document (declaration, DOCTYPE, </dblp>); a real DBLP sample lists record_keys and record_types
+that match the file and holds at most 60 records; --verify-raw recomputes the sha256 of the raw files.
+
+Usage: python3 -B datasets/scripts/validate_manifest.py [--root DATASETS_DIR] [--manifest FILE] [--verify-raw]
 Exit code 0 when valid, 1 when any check fails.
 """
 import argparse
@@ -24,7 +28,7 @@ REQUIRED = ["source", "license", "snapshot", "format", "size_estimate", "s3_pref
             "caps"]
 FACT_FIELDS = ["source", "license", "snapshot", "format", "size_estimate", "checksums", "update_method"]
 STATUSES = {"CITED", "UNVERIFIED", "PROJECT-CHOSEN", "MEASURED"}
-DBLP_TYPES = "article|inproceedings|proceedings|book|incollection|phdthesis|mastersthesis|www|data"
+DBLP_TYPES = "article|inproceedings|proceedings|book|incollection|phdthesis|mastersthesis|www|person|data"
 
 # A record start tag whose key attribute may be in any position (for example mdate before key).
 _ATTR = r"""\s+[A-Za-z_:][\w:.-]*\s*=\s*(?:"[^"]*"|'[^']*')"""
@@ -87,6 +91,83 @@ def count_records(path, text):
     return len(re.findall(DBLP_RECORD_RE, text))
 
 
+def dblp_record_list(text):
+    """[(type, key)] in file order, using the same start-tag regex as count_records."""
+    out = []
+    for m in re.finditer(DBLP_RECORD_RE, text):
+        t = re.match(r"<([A-Za-z]+)", m.group(0)).group(1)
+        out.append((t, re.search(r"""key\s*=\s*["']([^"']*)["']""", m.group(0)).group(1)))
+    return out
+
+
+def check_dblp_sample(rel, s, text):
+    """A DBLP sample must be a valid DBLP document shell; a real one must list its record keys and types."""
+    if not text.startswith("<?xml"):
+        err("sample %s: does not start with an XML declaration" % rel)
+    if "<!DOCTYPE dblp SYSTEM" not in text:
+        err("sample %s: has no DOCTYPE dblp SYSTEM line" % rel)
+    if not text.rstrip().endswith("</dblp>"):
+        err("sample %s: does not end with </dblp>" % rel)
+    recs = dblp_record_list(text)
+    if s.get("synthetic") is False:
+        keys = s.get("record_keys")
+        types = s.get("record_types")
+        if not keys or not types:
+            err("sample %s: a real DBLP sample needs record_keys and record_types" % rel)
+            return
+        if len(recs) > 60:
+            err("sample %s: %d records, the limit is 60" % (rel, len(recs)))
+        if [k for _, k in recs] != list(keys):
+            err("sample %s: record_keys do not match the keys in the file, in order" % rel)
+        if sorted({t for t, _ in recs}) != sorted(types):
+            err("sample %s: record_types %s do not match the types in the file %s" % (
+                rel, sorted(types), sorted({t for t, _ in recs})))
+
+
+def check_dblp_checksums(ds):
+    """datasets.dblp.checksums must give sha256, bytes and md5 for the pinned dump and DTD (phase 4 P3-20)."""
+    v = (ds.get("dblp", {}).get("checksums") or {}).get("value")
+    if not isinstance(v, dict):
+        err("dblp.checksums.value must be a mapping")
+        return
+    for name in ("dblp-2026-11-01.xml.gz", "dblp-2023-06-28.dtd"):
+        e = v.get(name)
+        if not isinstance(e, dict):
+            err("dblp.checksums.value lacks an entry for %s" % name)
+            continue
+        if not re.fullmatch(r"[0-9a-f]{64}", str(e.get("sha256", ""))):
+            err("dblp.checksums.%s.sha256 is not 64 lower-case hex digits" % name)
+        if not re.fullmatch(r"[0-9a-f]{32}", str(e.get("md5", ""))):
+            err("dblp.checksums.%s.md5 is not 32 lower-case hex digits" % name)
+        if not (isinstance(e.get("bytes"), int) and e["bytes"] > 0):
+            err("dblp.checksums.%s.bytes must be a positive integer" % name)
+
+
+def verify_raw(ds, root):
+    """Optional (--verify-raw): recompute the sha256 of the gitignored raw files and compare with the manifest."""
+    v = (ds.get("dblp", {}).get("checksums") or {}).get("value") or {}
+    raw = root / "raw" / "dblp" / "2026-11-01"
+    for name in ("dblp-2023-06-28.dtd", "dblp-2026-11-01.xml.gz"):
+        e = v.get(name)
+        p = raw / name
+        if not isinstance(e, dict):
+            continue
+        if not p.is_file():
+            err("--verify-raw: %s is not present" % p)
+            continue
+        h = hashlib.sha256()
+        n = 0
+        with open(p, "rb") as f:
+            for chunk in iter(lambda: f.read(1 << 22), b""):
+                h.update(chunk)
+                n += len(chunk)
+        if h.hexdigest() != e.get("sha256") or n != e.get("bytes"):
+            err("--verify-raw: %s is %s, %d bytes; manifest says %s, %s bytes" % (
+                name, h.hexdigest(), n, e.get("sha256"), e.get("bytes")))
+        else:
+            print("verified raw file %s: sha256 %s, %d bytes" % (name, h.hexdigest(), n))
+
+
 def dois_in(text, kind):
     if kind == "xml":
         return {m.lower() for m in re.findall(r"<ee>https?://(?:dx\.)?doi\.org/([^<\s]+)</ee>", text)}
@@ -103,6 +184,8 @@ def main():
     ap = argparse.ArgumentParser()
     ap.add_argument("--root", default=str(Path(__file__).resolve().parent.parent))
     ap.add_argument("--manifest")
+    ap.add_argument("--verify-raw", action="store_true",
+                    help="also recompute sha256 of the gitignored raw DBLP dump and DTD (streams about 1.1 GB)")
     a = ap.parse_args()
     root = Path(a.root)
     mpath = Path(a.manifest) if a.manifest else root / "dataset-manifest.yaml"
@@ -143,6 +226,9 @@ def main():
                 p = sch.get("note")
                 if not p or not (root / p).is_file():
                     err("%s.schema.note %r does not exist under %s" % (name, p, root))
+    check_dblp_checksums(ds)
+    if a.verify_raw:
+        verify_raw(ds, root)
     listed = set()
     texts = {}
     for s in m.get("samples") or []:
@@ -172,6 +258,8 @@ def main():
             err("sample %s: file says SYNTHETIC but the manifest marks it real" % rel)
         if not isinstance(s.get("synthetic"), bool):
             err("sample %s: 'synthetic' must be true or false" % rel)
+        if s.get("source_dataset") == "dblp":
+            check_dblp_sample(rel, s, text)
     on_disk = {str(p.relative_to(root)) for p in (root / "samples").rglob("*") if p.is_file()}
     for extra in sorted(on_disk - listed):
         err("sample file %s is not listed in the manifest" % extra)

--- git diff -U1 -- datasets/dataset-manifest.yaml (122 changed lines) ---
Changed hunks, in order:
1. s3_layout.sample_snapshot_labels: added `dblp-real-sample.2026-11-11 (PROJECT-CHOSEN label)`.
2. datasets.dblp.source.cite: added the DROPS artifact page https://drops.dagstuhl.de/entities/artifact/10.4230/dblp.xml.2026-11-01 (human download, P3-19, not fetched by me).
3. dblp.format: UNVERIFIED -> MEASURED (ISO-8859-1, DOCTYPE dblp-2023-06-28.dtd, glued-record layout), with measured_by.
4. dblp.size_estimate: UNVERIFIED -> MEASURED (1,116,142,729 bytes; 13,073,341 records and per-type counts; person 0), with measured_by.
5. dblp.s3_prefixes: real file names, a subsets/<tier>/dblp-<tier>.xml.bz2 prefix (not cut yet), and the real-sample prefix.
6. dblp.checksums: UNVERIFIED -> MEASURED; per-file sha256/md5/bytes for dblp-2026-11-01.xml.gz (0376ad01...1b18, 18ad5db59592406ec74289975c4b44cb, 1116142729) and dblp-2023-06-28.dtd (03ec35cb...897d, 96e4283e71886dec2173718957293648, 13134); md5_source (CITED through P3-19, not fetched or recomputed), sha256_source (MEASURED by streaming), policy, cite list with both DROPS artifact pages.
7. dblp.subset_rule: dblp-subset-v1 (first N by key hash) retired; dblp-subset-v2 pointing at datasets/subsets/rule.yaml, nested year tiers, venue list PLACEHOLDER until human approval, tiers marked "target only", measured note.
8. dblp.schema.summary: ten DTD record kinds, person has 0 records, mdate before key.
9. dblp.linkage_keys: added dblp person (www homepages key, name variants, orcid.org url, 254,738 of 4,230,393); orcid attribute now MEASURED (4,051,478 records, none on www).
10. dblp.caps.basis, limitations and privacy_notes rewritten (real sample, glued records, absent features, www affiliation notes and URLs, raw folder contents).
11. dblp.validation_commands: added --verify-raw, test_validate_manifest.py, test_make_dblp_subsets.py and the dry-run command.
12. samples: new entry samples/dblp/dblp_real_sample.xml (synthetic false, sha256 8cdd2a08b76426b2dac112eca5c37b2b1dfd254fbc6e34e5f25c1e2fa8fce593, record_count 23, license CC0, provenance, edge_cases, record_types, 23 record_keys).
13. unresolved_questions: first three DBLP items replaced by the resolved/open statements (real sample and checksums resolved; subset parameters need the human; absent features; superseded venue-counts folder).
The complete patch text (about 120 changed lines) is the output of `git diff -- datasets/dataset-manifest.yaml`; I printed it in full during the run and did not alter any other part of the file.

--- datasets/schemas/dblp.md ---
Rewritten in full (63 changed lines of a 51-line file): structure from the pinned DTD, record counts, orcid facts, a reader-hazards table (glued records, mdate before key, entities, inline markup, missing fields, key prefix vs type, disambiguation suffixes, records without year, team sizes), the synthetic-sample edge-case table kept, linkage keys incl. dblp:homepages/..., venue key and subset pointers. `git diff -- datasets/schemas/dblp.md` gives the patch.
