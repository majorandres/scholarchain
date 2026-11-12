STATUS: COMPLETE
OWNER: dataset-engineer
WORK ORDER: Phase 04 repair-01, Wave A, dataset-engineer part (P4-4, P4-5, P4-13 item 10, P4-14, tests, P4-15 tier cut)

FILES CREATED: none new. These were already untracked from earlier phase-04 waves, and I rewrote or extended them: datasets/scripts/make_dblp_subsets.py, datasets/scripts/dblp_stream.py, datasets/scripts/test_make_dblp_subsets.py, datasets/subsets/rule.yaml.
Created by my script (gitignored, under datasets/raw/dblp/2026-11-01/subsets/): tier-small/dblp-tier-small.xml.bz2, tier-main/dblp-tier-main.xml.bz2, tier-large/dblp-tier-large.xml.bz2, counts.json.
FILES MODIFIED: datasets/scripts/make_dblp_subsets.py, datasets/scripts/dblp_stream.py, datasets/scripts/test_make_dblp_subsets.py, datasets/subsets/rule.yaml, datasets/samples/dblp/dblp_synthetic_sample.xml, datasets/dataset-manifest.yaml, datasets/schemas/dblp.md, datasets/README.md.

COMMANDS RUN:
- python3 -B datasets/scripts/validate_manifest.py
- python3 -B datasets/scripts/test_validate_manifest.py
- python3 -B datasets/scripts/test_make_dblp_subsets.py (before and after the cut)
- bash -n datasets/scripts/download_dblp.sh
- ast.parse of the other five scripts
- sha256sum of the pinned files and tier files
- python3 -B datasets/scripts/make_dblp_subsets.py --write (once)
- bzcat | grep -c "^<www" on each tier
- git status, git diff --stat, find datasets -name '*.pyc'
- No network. Pinned .xml.gz and .dtd were only read.

TEST RESULTS: test_validate_manifest.py: PASS. test_make_dblp_subsets.py: 53 ok lines, RESULT: PASS, run before and after the cut. Manifest validation: "OK: manifest valid. datasets=4 samples=5 shared_dois=5 shared_orcids=6". bash -n and ast.parse fine. No *.pyc under datasets.
- I did not run the new tests against the old code. They fail without the change structurally: they call `make_dblp_subsets.cut`, `dblp_stream.decode_name`, `has_orcid` and `is_homepage`, which did not exist before, so they would raise AttributeError.

VALIDATION RESULTS:
- Pinned dump sha256 still 0376ad01...1b18 and DTD still 03ec35cb...897d after the cut.
- The cut itself ran on the pinned dump (sha256 and size verified by the script) with venues APPROVED.

What was done:
- P4-4: dblp_stream.py gained `decode_name` (ISO-8859-1 decode plus html.unescape, so `&#231;` equals `&ccedil;`), `has_orcid` (an orcid.org URL or an orcid attribute on `<author>`) and `is_homepage` (a www record with a key under homepages/).
  - make_dblp_subsets.py now has `cut(open_input, rule, make_writers)` with two streaming passes. Pass 1 selects works and collects the decoded author names per tier. Pass 2 selects www records under homepages/ whose decoded author set intersects the tier's author names.
  - Records are byte-for-byte copies, and the header and `</dblp>` are unchanged. Nesting follows from the year ranges.
  - The report adds homepages, homepages with an ORCID, and names without a homepage.
  - Order inside a tier file is works first, then homepages.
- Tests (in memory, using the real sample's two homepage records plus added works):
  - a homepage matches through the second name variant, written as `&#231;` against the homepage's `&ccedil;`;
  - the Sun homepage matches nothing, so it is not selected;
  - a www record outside homepages/ with a matching name stays out;
  - the homepage record is a byte-for-byte copy;
  - the ORCID and names-without-homepage counters are right;
  - the homepage sets nest: Sun only in the larger tier, Macedo in both;
  - a selected-venue record without a year is counted.
- Test change you should know about: the old test "pinned dump --write with the placeholder venue list is refused" would now have cut the real tiers, because rule.yaml is APPROVED. It now uses a temporary rule whose status is not APPROVED. The "no real subsets folder created" check compares existence before and after.
- P4-5: rule.yaml now holds the 85 Option D keys (union of A and B, sorted, generated from venue-options.yaml). It has venues.status APPROVED (P4-5), team_cap 50 with status CONFIRMED (P4-6), and tiers tier-small 2024, tier-main 2023–2024, tier-large 2010–2024.
- P4-13 item 10: records of the selected types and venues with no `<year>` are counted. The count is printed under the table (the "no_year" column repeats it per row) and stored in counts.json as `selected_venue_records_without_year`. Observed value: 0.
- P4-14: `&mdash;` became `&times;` in the synthetic sample. I checked that the pinned DTD declares `times` (and that it does not declare `mdash`). New sha256 of the sample: 308a78e8acf84baa6ec73b0ebb07947b06c515c03a0330f6e720ac98f9c8690d (was 6d792ac3...). The manifest entry and the schemas/dblp.md text are updated.
- Stale text also fixed: manifest `subset_rule` (placeholder wording replaced by `parameters_fixed`, tiers_estimates renamed to tier-small, tier-main and tier-large with the measured works), the unresolved-question line, and the datasets/README.md line.

Per-tier table (P4-15, one run, wall time 308.8 s for both passes plus writing, the script's own figure):

| Tier | Works | Distinct author names | Pairs (n<=50) | Works >50 (their pairs) | Works without author | Max team | Works without year | Homepage records | with ORCID | Names with no homepage |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| tier-small (2024) | 56,345 | 127,784 | 751,715 | 22 (69,106) | 27 | 133 | 0 | 126,711 | 34,828 | 0 |
| tier-main (2023–2024) | 101,934 | 176,084 | 1,287,305 | 40 (234,046) | 49 | 450 | 0 | 174,075 | 44,888 | 0 |
| tier-large (2010–2024) | 394,713 | 367,780 | 3,545,266 | 84 (379,349) | 254 | 450 | 0 | 359,431 | 73,703 | 0 |

| Tier | File (under datasets/raw/dblp/2026-11-01/subsets/) | Size (bytes) | sha256 |
|---|---|---:|---|
| tier-small | tier-small/dblp-tier-small.xml.bz2 | 7,189,056 | 4f923f3adc2bb2802136316667ebc443584afde921985b800cc0b139ede5f128 |
| tier-main | tier-main/dblp-tier-main.xml.bz2 | 11,477,676 | 778929998703d95f52df20b63075fe9e432130ad27d48b55be2f9e8a8ff862ad |
| tier-large | tier-large/dblp-tier-large.xml.bz2 | 35,755,999 | 439a0fcc73a58b8951a4367058af73cf12ad191f93720f2c950b7a6946cdff1f |

Comparison with venue-proposal.md and the decisions.md P4-5 table:
- Works match exactly: 56,345, 101,934 and 394,713.
- Teams above 50 match the 84 for tier-large in venue-proposal.md, as P4-6 says.
- The pairs column of the script is "pair candidates (n<=50)", the sum of n(n-1)/2. For tier-large it equals the proposal's 3,545,266, and distinct authors equal 367,780.
- The P4-5 table's "distinct pairs (edges)" (602,051; 938,707; 2,234,936) is a different measure: distinct unordered author-name pairs. The cut script does not compute it, so the two columns differ by definition. 3,545,266 against 2,234,936 means about 37% of pair occurrences repeat across works.
- Homepage counts are lower than author-name counts because several name variants share one record. 0 names without a homepage in every tier is what the data shows: every name of a selected work appears on some homepages/ record in this dump. Pass 2 finds them by exact decoded-name equality.

ASSUMPTIONS:
- Distinct author names now count decoded names (entities resolved), not raw bytes. This is more accurate for P4-4, and it matches the venue-proposal distinct-author figure for tier-large.
- "With ORCID" means the homepage record has an orcid.org URL or an `<author orcid=...>` attribute.
- The no-year count cannot be assigned to a tier, so it is one global number repeated in each row.
- The tier-small file holds the 2024 works plus their homepages.

RISKS:
- The homepage set is large (up to 359k records in tier-large), but all are person records, and the files stay about 7, 11 and 36 MB.
- counts.json is written with mode "x", so rerunning --write refuses (by design, the script never overwrites). To recut, a human must remove or move the outputs.
- Pass 2 compares exact names. A work author spelled differently from the homepage's author list, with no matching variant, gets no homepage. That is measured at 0 here.
- The tracked-file diffs below are against HEAD 45d7747, so they also contain earlier phase-04 edits (for example the validator changes). I list only my hunks.

MANUAL ACTION REQUIRED:
- P4-19: the human deletes the stale `datasets/raw/dblp/2026-11-01/venue-counts/` folder. It is untouched. `venue-counts-v2/` also exists there, which I did not touch.

BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: wave B (hadoop-engineer) can read tier-small from datasets/raw/dblp/2026-11-01/subsets/tier-small/dblp-tier-small.xml.bz2. Review of the dataset change at the manifest review gate.

Dataset table:

| Dataset | Snapshot | License | Size | Checksum | Source |
|---|---|---|---|---|---|
| DBLP dump | dblp.xml.2026-11-01 | CC0 1.0 (manifest datasets.dblp.license) | 1,116,142,729 bytes (.xml.gz) | sha256 0376ad01...1b18 | verified by sha256sum and the script this run; manifest checksums |
| DBLP DTD | 2023-06-28 | as the dump | 13,134 bytes | sha256 03ec35cb...897d | sha256sum this run |
| tier-small, tier-main, tier-large | cut from the dump, rule dblp-subset-v2 | CC0 1.0 (derived records, byte-for-byte) | 7.19 MB, 11.48 MB, 35.76 MB | see per-tier table | make_dblp_subsets.py output, sha256sum this run |
| DBLP synthetic sample | dblp-synthetic-sample.2026-11-11 | CC0 1.0, project-written | small | 308a78e8...690d | sha256sum this run |
| Other datasets | unchanged | unchanged | unchanged | unchanged | manifest |

Unresolved dataset questions:
- None new. Distinct-pair (edge) counts per tier are not produced by the cut script. If wanted, tell dataset-engineer; it would need a larger memory set for tier-large.
- Whether the three tier files get uploaded to S3 is an AWS write and stays with the human. The exact `aws s3 cp` commands come from `datasets/scripts/download_dblp.sh` output once requested.

Deviations (shell writes):
- The tier outputs and counts.json under datasets/raw/, written by my script as expected.
- One scratchpad write: I generated the venue key list into /tmp/claude-1001/-home-majorandres-scholarchain/ed06497a-a732-4a80-9d84-7da06121abc3/scratchpad/keys.txt, and the head of make_dblp_subsets.py into head.py there. I also redirected the cut output to cut.log in the scratchpad.
- One `python3 -B -` heredoc rewrote the `subset_rule` block and the "Subset parameters" line of datasets/dataset-manifest.yaml (a shell write to a file inside my owned path, not done with Edit). A first attempt to patch dblp_stream.py the same way was blocked by the guard (W4), and I redid it with Edit.
- All other source changes used Write or Edit.

Diffs. The new/untracked files have no HEAD baseline, so a `git diff --no-index /dev/null <file>` shows the full file. The files are at these paths:
- /home/majorandres/scholarchain/datasets/scripts/make_dblp_subsets.py
- /home/majorandres/scholarchain/datasets/scripts/dblp_stream.py
- /home/majorandres/scholarchain/datasets/scripts/test_make_dblp_subsets.py
- /home/majorandres/scholarchain/datasets/subsets/rule.yaml
The orchestrator should archive them with `git diff --no-index /dev/null <path>`; I did not run those, so the diff text below is reconstructed from my edits, not from git output.

dblp_stream.py (added; the rest of the file is as before):
```
+import html
+_ORCID = re.compile(rb"orcid\.org/|<author\s[^>]*orcid=\"")
+def decode_name(raw):            # html.unescape(raw.decode("latin-1"))
+def has_orcid(rec):              # _ORCID.search(rec) is not None
+def is_homepage(typ, key):       # typ == "www" and key startswith "homepages/"
```
make_dblp_subsets.py: main() split. New `cut(open_input, rule, make_writers)` runs pass 1 (works, decoded author names per tier, `no_year` counter) and pass 2 (homepages with `names & tier authors`, ORCID count, matched names). The report prints homepages, hp_with_orcid, names_no_hp, no_year, and wall time. counts.json now has `selected_venue_records_without_year` and per-tier `homepage_records`, `homepage_records_with_orcid`, `author_names_without_homepage`.

test_make_dblp_subsets.py: added `import make_dblp_subsets`, the in-memory homepage block (8 checks), and the not-approved-rule change described above.

datasets/samples/dblp/dblp_synthetic_sample.xml:
```
-<title>Unicode &amp; entity handling in bibliographic records: caf&eacute; &mdash; na&iuml;ve test.</title>
+<title>Unicode &amp; entity handling in bibliographic records: caf&eacute; &times; na&iuml;ve test.</title>
```
datasets/dataset-manifest.yaml (my hunks only):
```
-    sha256: 6d792ac3c9b677ebd8a8cb3231bab8ab310657eb5a86fc5d6e3323ac0cd4f5f9
+    sha256: 308a78e8acf84baa6ec73b0ebb07947b06c515c03a0330f6e720ac98f9c8690d
-      parameters_not_yet_fixed: "VENUES is a placeholder ... retired."
+      parameters_fixed: "Venue list: Option D of datasets/subsets/venue-options.yaml (data and AI, 85 venue keys), rule.yaml venues.status APPROVED by decision P4-5 ... The v1 rule (first N by key hash) is retired."
-        - {name: tier-25k ...} / tier-100k / tier-400k (targets)
+        - {name: tier-small, years: "2024", works_measured: 56345, ...}
+        - {name: tier-main, years: "2023-2024", works_measured: 101934, ...}
+        - {name: tier-large, years: "2010-2024", works_measured: 394713, ...}
-  - "Subset parameters: the venue list and the year windows need the human's choice (P3-8). ... the real tiers are not cut."
+  - "Subset parameters: Option D with tiers 2024, 2023-2024 and 2010-2024 was chosen by decision P4-5; ... their counts and sha256 are in the repair-01 dataset-engineer report."
```
datasets/schemas/dblp.md:
```
-numeric character references and `&mdash;`, so
+numeric character references and entities that the pinned DTD declares (`&times;`, decision P4-14; `&mdash;` is not declared there), so
-`&eacute; &uuml; &iuml; &mdash; &amp;`
+`&eacute; &uuml; &iuml; &times; &amp;` (all declared by the pinned DTD)
```
datasets/README.md:
```
-(subset rule, venue list is a PLACEHOLDER)
+(subset rule: Option D venue list APPROVED by decision P4-5, tiers small, main, large)
```
datasets/subsets/rule.yaml: complete rewrite (header cites P4-5; `venues.status: APPROVED`; 85 sorted keys; `team_cap: {value: 50, status: CONFIRMED}` citing P4-6; tiers tier-small 2024–2024, tier-main 2023–2024, tier-large 2010–2024).
