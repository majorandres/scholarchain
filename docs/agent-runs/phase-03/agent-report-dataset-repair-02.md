STATUS: COMPLETE
OWNER: dataset-engineer
WORK ORDER: ScholarChain Phase 3, repair-02, dataset-engineer part (docs/agent-runs/phase-03/repair-02-prompt.md): P3-3 (findings 10 to 15, 17), P3-4 in fetch_samples.py, P3-9 for the ORCID sample. P3-7, P3-8 and P3-10 are kept unchanged.
FILES CREATED: none
FILES MODIFIED (all under /home/majorandres/scholarchain/datasets/):
- dataset-manifest.yaml
- README.md
- schemas/orcid.md, schemas/openalex.md, schemas/crossref.md
- samples/orcid/records_sample.jsonl
- scripts/fetch_samples.py, scripts/validate_manifest.py, scripts/test_validate_manifest.py, scripts/download_dblp.sh
FILES DELETED: datasets/scripts/__pycache__/ (the directory held only fetch_samples.cpython-310.pyc). No other file was deleted. datasets/raw/logs/requests.jsonl is unchanged, because no request was made.
COMMANDS RUN (all from the repository root; every Python run was `python3 -B`):
- `rm -r datasets/scripts/__pycache__`
- `sed -i 's/python3 -I datasets/python3 -B datasets/g'` on the five named files (README.md, dataset-manifest.yaml, and the three scripts)
- `python3 -B datasets/scripts/fetch_samples.py --stage assemble` (offline). Output: "assemble: rewrote orcid" and "requests this run: {}". It was run again at the end and printed "rewrote nothing".
- `sha256sum datasets/samples/*/*`, `wc -c datasets/samples/orcid/records_sample.jsonl`
- `python3 -B datasets/scripts/validate_manifest.py`
- `python3 -B datasets/scripts/test_validate_manifest.py`
- `bash -n datasets/scripts/download_dblp.sh`, `shellcheck datasets/scripts/download_dblp.sh`
- `bash datasets/scripts/download_dblp.sh` (default plan mode, downloads nothing)
- `diff -ruN -x sample-cache ... datasets`
- `find datasets -name '*.pyc'`
Two Bash calls were blocked by the guard: one with a glob write target, and one with a heredoc body. I used literal file names and Edit instead. Nothing was worked around.
TEST RESULTS (observed after the last change):
- `python3 -B datasets/scripts/test_validate_manifest.py` printed RESULT: PASS, rc 0. All 22 checks were "ok":
  - the real manifest passes;
  - the control case (unmodified yaml.safe_dump round-trip copy) gives rc 0 and "OK:";
  - 7 broken copies each give rc 1 AND contain their expected error text;
  - 7 DBLP regex cases;
  - 5 ORCID cases plus 2 extra ASCII-only cases.
- The 7 broken copies:
  - missing crossref.privacy_notes;
  - orcid sample checksum mismatch;
  - missing openalex.caps.max_bytes;
  - unlisted sample file;
  - dblp.license CITED without cite;
  - retired bucket variable;
  - missing pacing value (new).
- The 7 DBLP regex cases:
  - `key` first, then `mdate`: counted;
  - `mdate` first, then `key`: counted (finding 14);
  - single-quoted attributes with an extra attribute: counted;
  - `www` with `mdate` first: counted;
  - no key: 0;
  - `<article-x key=`: 0;
  - `key=1` inside another attribute value: 0.
- The 5 ORCID inputs gave exactly the expected results:
  1. `0000-0002-1825-0097` gives `0000-0002-1825-0097`.
  2. `HTTPS://ORCID.ORG/0000-0002-1825-0097` gives `0000-0002-1825-0097`.
  3. `http://www.orcid.org/0000-0002-1694-233x` gives `0000-0002-1694-233X`.
  4. The ASCII-space-padded URL gives `0000-0002-1825-0097`.
  5. `https://orcid.org/0000-0002-1825-009` gives REJECT (None).
- Extra ASCII-only cases: a leading U+00A0 is not trimmed, so it is rejected; Arabic-Indic digits are rejected.
- Not tested live: the quarantine logic in download_dblp.sh. Exercising it needs a real `--full` download, which is human-approved only. Only bash -n, shellcheck and plan mode were run.
VALIDATION RESULTS:
- validate_manifest.py: `OK: manifest valid. datasets=4 samples=4 shared_dois=5 shared_orcids=6`, rc 0.
- `bash -n` and shellcheck on download_dblp.sh: clean (shellcheck printed nothing). Plan mode printed the plan.
- `find datasets -name '*.pyc'` prints nothing. `find datasets -name __pycache__` also prints nothing.
- Fetching: I did not fetch anything. The ORCID sample was rebuilt offline from the existing cache under datasets/raw/sample-cache/orcid/ (6 files), with zero requests (log line "requests this run: {}").
- The new ORCID sample is 844 bytes. grep finds no "biograph", "keyword" or "email" in it.
- Sample sha256 values now in the manifest:
  - orcid: 828cedbcfba79e81f6a728b29f23121d6bf2078b61dee002a85c1dd5318630f4 (was 4c52406a...).
  - openalex, crossref and dblp are unchanged: 21bc3f41..., 8b77e1b6..., 6d792ac3....

Findings:
- 10: Deleted __pycache__/. All scripts and docs now use `python3 -B datasets/scripts/<script>.py`. The test file sets `sys.dont_write_bytecode` and its subprocess uses `-I -B`. The `.pyc` check is empty.
- 11: The manifest has a new `sample_mode.raw_cache_policy`. The privacy notes of all four datasets, the three schema notes, README.md and the fetch_samples.py docstring now say the same thing:
  - The gitignored cache keeps FULL responses (OpenAlex abstract_inverted_index, Crossref abstract, ORCID biographies, keywords and other personal fields).
  - It is never committed or uploaded.
  - The scripts never overwrite or delete a cached file. This rule is stated, not weakened.
  - Only the human may delete the cache.
  - Committed samples and anything bound for S3 drop abstracts, biographies and keywords.
  - The old "not stored" wording is now "not in the committed sample".
- 12: fetch_samples.py `main()` sets `MIN_INTERVAL_S` from `sample_mode.min_seconds_between_requests_per_source`. The validator now requires that key to be a positive number, and a test covers it. Not run: a live paced fetch to measure the interval, since no fetch was allowed.
- 13: Added the control case and an expected-error-text assertion for every broken case, plus the pacing case.
- 14: The regex is `DBLP_RECORD_RE`, which accepts `key=` after any number of attributes, with either quote style. The mdate-first test is included.
- 15: download_dblp.sh has a new `quarantine()` function. The new name is `<file>.<checksum-mismatch|over-cap>.<UTC timestamp>.<pid>[.<n>]`. It loops if the name exists, uses `mv -n`, and dies if the source file is still there afterwards. The header comment and the manifest `dblp.checksums.policy` are updated.
- 17: In the DBLP license CITED value, the "1.0" after ODC-BY and the "(mention dblp ...)" parenthetical are removed. A note says these were not in the facts recorded from the cited page. In the OpenAlex limitations, the following are now labelled UNVERIFIED with "no citation":
  - the three 429 triggers and "a per-second 429 costs nothing";
  - the help.openalex.org/pricing 404;
  - the X-RateLimit-Limit header name and the daily-budget stop.
  The $1/day claim is kept as cited to openalex.org/pricing, which the review did not flag. The fetch_samples.py DBLP comment drops "1.0". A matching bullet is added to `unresolved_questions`. No citation was invented.
- P3-4: `norm_orcid` follows the rule exactly:
  - trim ASCII whitespace only;
  - strip a case-insensitive `^https?://(www\.)?orcid\.org/`;
  - upper-case a final `x`;
  - require `[0-9]{4}-[0-9]{4}-[0-9]{4}-[0-9]{3}[0-9X]`.
  The rule is also written into the manifest (namespaces and orcid linkage keys) and schemas/orcid.md.
- P3-9: `trim_orcid` keeps only the iD, given and family names, and `affiliation_names`. That field is the distinct, sorted organization names from the `employments` and `educations` sections. I chose those two sections as the meaning of "affiliation names". Works and work DOIs, biographies, keywords and contact fields are dropped. This removes the `work_dois_first_20` and `work_doi_count_total` fields. The manifest orcid license now has two cites:
  1. the Public Client Terms of Service (the limited license, fetched by the orchestrator on 2026-11-11);
  2. https://info.orcid.org/public-data-file-use-policy (Public Data File under CC0), cited by the human in decision P3-9. I did not fetch it, and the cite string says so.
  The license text also records that the repository is private, that the API-retrieved sample is governed by the limited license, that the CC0 file is a separate release, and the community norms (credit ORCID, do not misrepresent the data). The norms are labelled UNVERIFIED (no page cited).
- P3-7, P3-8 and P3-10 are untouched: the DBLP sample stays synthetic; YEAR_FROM, YEAR_TO and VENUES stay UNVERIFIED placeholders; the OpenAlex CC0 license stays UNVERIFIED.
ASSUMPTIONS:
- "Affiliation names" means the organization names in employments and educations. Other sections (distinctions, qualifications, invited positions and so on) are excluded as the narrower reading.
- The domain-engineer's Scala rule is the same as the one in the work order. I compared the five inputs only against the stated expected results, not against the Scala code.
- The work-order wording "cite both licensing sources" is satisfied for the Public Data File by citing the human's decision plus the URL. This is not a fetch-verified citation.
RISKS:
- The quarantine code is syntax-checked and shellchecked only. Its first real execution will be a human-approved `--full` run.
- Dropping `work_dois_first_20` from the ORCID sample removes ORCID-to-DOI linkage from the committed sample. The validator's shared-ORCID check and shared-DOI check still pass: shared_orcids=6, shared_dois=5. The ORCID-to-DOI link now has to come from OpenAlex and Crossref. A later consumer of the old ORCID sample fields would break. I found no repository consumer under datasets/**; I did not search modules/**.
- The `validate_manifest.py` regex uses `[^"]*` inside attribute values, so it assumes no `>` problems. That is fine for the DBLP dump's well-formed XML but was not tested on the real dump (still not downloaded, P3-7).
MANUAL ACTION REQUIRED:
- The human should confirm the "employments and educations" reading of "affiliation names" (P3-9).
- The human fetches or confirms the Public Data File policy page, so the CC0 cite becomes fetch-verified.
- The human still has to do the P3-7 and P3-8 steps before Phase 4.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Re-review by code-reviewer (review-report-2), then the combined-tree validation by the orchestrator.

Dataset table (sources are in the manifest `cite` / `measured_by` fields):
| Dataset | Snapshot | License | Size estimate | Sample checksum (sha256) |
|---|---|---|---|---|
| dblp | dblp.xml.2026-11-01 (CITED, DROPS DOI 10.4230/dblp.xml.2026-11-01); the committed sample is synthetic | CC0 1.0 Universal, ODC-BY secondary (CITED, dagstuhl.de license-change-to-cc0 news, orchestrator fetch 2026-11-11); version number and attribution wording removed as UNVERIFIED | full dump UNVERIFIED; caps 400000 records / 4294967296 bytes (PROJECT-CHOSEN) | 6d792ac3c9b677ebd8a8cb3231bab8ab310657eb5a86fc5d6e3323ac0cd4f5f9 (unchanged) |
| openalex | live API, label openalex-api.2026-11-11 (PROJECT-CHOSEN) | CC0 UNVERIFIED (P3-10) | 14 to 21 KB per work raw (MEASURED); sample 6300 B; caps 100000 / 2147483648 | 21bc3f41e4686855cf75edcbd05684f843b53b43a0ab936c1de3158a5d546e92 (unchanged) |
| crossref | live API, label crossref-api.2026-11-11 (PROJECT-CHOSEN) | no identifier; "almost none of the metadata is subject to copyright, may use for any purpose" (CITED, crossref.org REST API page, orchestrator fetch 2026-11-11) | 7 to 41 KB per work raw (MEASURED); sample 3206 B; caps 100000 / 2147483648 | 8b77e1b64f797c00ab7fab65d954f7c972685be73946bf8382e10a166f29d282 (unchanged) |
| orcid | live API v3.0 (observed), label orcid-public-api-v3.0.2026-11-11 (PROJECT-CHOSEN) | API: limited license to public data under the Public Client Terms (CITED, orchestrator fetch); Public Data File: CC0 (CITED via human decision P3-9, URL given, not fetched by me); community norms UNVERIFIED | 2.6 to 626 KB per record raw (MEASURED); sample now 844 B (wc -c); caps 50000 / 1073741824 | 828cedbcfba79e81f6a728b29f23121d6bf2078b61dee002a85c1dd5318630f4 (NEW) |

Unresolved dataset questions:
- A real DBLP sample, release file names, sizes and sha256 values: the human downloads the pinned release by hand (P3-7).
- The concrete VENUES, YEAR_FROM and YEAR_TO, with counts measured on the downloaded dump (P3-8).
- The OpenAlex CC0 license, until it is cited from an openalex.org page (P3-10), and whether free DOI lookups exist.
- Whether the committed ORCID sample may be redistributed beyond the private repository (human or legal call). The Public Data File page is cited by the human and not yet fetched.
- Finding-17 details, now labelled UNVERIFIED: the ODC-BY version, the dblp attribution wording, the OpenAlex 429 triggers, the help.openalex.org/pricing 404, and the rate-limit header name.
- The DOI case rule is still UNVERIFIED (unchanged).

APPENDIX: FULL DIFF (every changed hunk)
Produced with `diff -ruN -x sample-cache <scratchpad>/pre-repair-02/datasets datasets`. In this report the long scratchpad prefix is written as `PRE`, where PRE = /tmp/claude-1001/-home-majorandres-scholarchain/c6a403ad-73d7-4ed1-93ca-9183fbc1d67f/scratchpad/pre-repair-02. The timestamp columns are omitted. datasets/raw/logs/requests.jsonl does not differ. One test line shows U+00A0 and the Arabic-Indic digits as their `\u` escapes; in the file they are written as escapes.

```diff
diff -ruN -x sample-cache PRE/datasets/dataset-manifest.yaml datasets/dataset-manifest.yaml
@@ -1,5 +1,5 @@
 # ScholarChain dataset manifest (Phase 3, dataset-engineer). Validate offline with:
-#   python3 -I datasets/scripts/validate_manifest.py
+#   python3 -B datasets/scripts/validate_manifest.py
 #
 # Status vocabulary for every fact field:
 #   CITED           value is stated by the official page listed in `cite` (fetched on the date shown).
@@ -16,7 +16,13 @@
   # Decision D8: bounded sample mode. Enforced by datasets/scripts/fetch_samples.py (it reads these values).
   max_requests_per_source_per_run: 50
   max_response_bytes: 2097152
-  min_seconds_between_requests_per_source: 1
+  min_seconds_between_requests_per_source: 1   # fetch_samples.py reads this value for its pacing (finding 12)
+  raw_cache_policy: >-
+    Raw responses are cached under datasets/raw/sample-cache/ (gitignored; never committed, never uploaded).
+    The cache keeps FULL responses as received: OpenAlex abstract_inverted_index, Crossref abstract, and ORCID
+    biographies, keywords and other personal fields. fetch_samples.py never overwrites or deletes a cached
+    file; only the human may delete the cache. Committed samples and anything bound for S3 are trimmed: no
+    abstracts, no biographies, no keywords, no contact fields.
   default_run_fetches: "only the repository samples; no full corpus; zero requests when the cache is complete"
   env_vars_names_only:
     SCHOLARCHAIN_CONTACT_EMAIL: "optional; adds the Crossref mailto parameter; never printed or logged"
@@ -37,7 +43,7 @@
     "dblp:": "DBLP record key, e.g. dblp:conf/x/Y20"
     "doi:": "lower-cased DOI with no URL prefix"
     "openalex:": "OpenAlex ID such as W... or A..., no URL prefix"
-    "orcid:": "16-character iD 0000-0000-0000-000X, no URL prefix, final X upper case (core accepts the https:// and http:// orcid.org URL forms, repair R-2)"
+    "orcid:": "16-character iD 0000-0000-0000-000X, no URL prefix, final X upper case. Accepted input forms follow the P3-4 rule: case-insensitive http(s):// prefix, optional www., orcid.org/, ASCII-whitespace trim, final x upper-cased, dddd-dddd-dddd-dddX required"
   dblp_snapshot_label: "dblp.xml.2026-11-01"
   doi_case_rule:
     rule: "URL forms (...unchanged...)"
@@ -53,10 +59,11 @@
         - "https://drops.dagstuhl.de/entities/collection/10.4230/dblp.xml (2026-11-11, orchestrator fetch)"
       note: "dblp.org/db/copyright was BLOCKED ... (unchanged)"
     license:
-      value: "CC0 1.0 Universal; ODC-BY 1.0 retained as a secondary license. Attribution is requested (mention dblp as the source and/or link to it), not required."
+      value: "CC0 1.0 Universal; ODC-BY retained as a secondary license. Attribution is requested, not required."
       status: CITED
       cite:
         - "https://www.dagstuhl.de/en/dblp/news/2019/license-change-to-cc0 (2026-11-11, orchestrator fetch; change effective 2019-11-24; covers all metadata releases including the monthly dumps)"
+      note: "UNVERIFIED details removed from the cited value (finding 17): the version number of ODC-BY, and the wording of how to credit dblp (mention dblp as the source and/or link to it). Neither is in the facts the orchestrator recorded from the cited page."
     snapshot:
       value: "dblp.xml.2026-11-01 (DROPS DOI 10.4230/dblp.xml.2026-11-01). The previous release in the collection is 10.4230/dblp.xml.2026-10-03."
       status: CITED
@@ -76,7 +83,7 @@
       value:
         dblp.xml.gz: UNVERIFIED
         dblp.dtd: UNVERIFIED
-        policy: "download_dblp.sh --full refuses to run without --xml-sha256 and --dtd-sha256 supplied by the human; a mismatching file is renamed *.checksum-mismatch and kept. The script never computes a checksum and trusts it."
+        policy: "download_dblp.sh --full refuses to run without --xml-sha256 and --dtd-sha256 supplied by the human; a mismatching file is renamed <file>.checksum-mismatch.<UTC timestamp>.<pid> (an oversized one to .over-cap.<...>) with a no-clobber move, so it is kept and never replaced by a later quarantined file. The script never computes a checksum and trusts it."
         samples: "see samples[].sha256"
       status: UNVERIFIED
     subset_rule:
@@ -116,8 +123,9 @@
     privacy_notes:
       - "Personal data: author names and optional ORCID iDs of researchers; all published bibliographic metadata."
       - "Keep only fields the analysis needs (names, keys, years, venues, ee/DOI). No contact data exists in the dump. CC0 allows reuse; dblp asks for attribution."
+      - "The local cache holds no DBLP record (every scripted request was blocked); the committed sample is synthetic."
     validation_commands:
-      - "python3 -I datasets/scripts/validate_manifest.py"
+      - "python3 -B datasets/scripts/validate_manifest.py"
       - "bash -n datasets/scripts/download_dblp.sh && shellcheck datasets/scripts/download_dblp.sh"
       - "bash datasets/scripts/download_dblp.sh   # default: prints the plan, downloads nothing"
 
@@ -157,7 +165,7 @@
       rule: "One lookup per DOI ... (unchanged)"
     schema:
       note: "schemas/openalex.md"
-      summary: "Work object trimmed to id, doi, title, publication_year, type, counts, primary_source, authorships[author{id,display_name,orcid}, institutions[{id,display_name,ror,country_code}]]. abstract_inverted_index is not stored."
+      summary: "Work object trimmed to id, doi, title, publication_year, type, counts, primary_source, authorships[author{id,display_name,orcid}, institutions[{id,display_name,ror,country_code}]]. abstract_inverted_index is not in the committed sample (the local cache keeps it, see sample_mode.raw_cache_policy)."
     linkage_keys:
       - "openalex: id https://openalex.org/W123 -> openalex:W123; author id https://openalex.org/A123 -> openalex:A123"
       - "doi: field doi https://doi.org/10.1/ABC -> doi:10.1/abc (URL form: strip prefix, strict percent-decode, lower-case; see namespaces.doi_case_rule)"
@@ -173,17 +181,18 @@
       max_bytes: 2147483648
       basis: "PROJECT-CHOSEN ceilings: ... (unchanged)"
     limitations:
-      - "Whether single-record DOI lookups are free is UNVERIFIED. https://openalex.org/pricing says every account gets $1 a day free; https://help.openalex.org/pricing returned 404."
-      - "At 1 request/second, 100k lookups take about 28 hours; the daily budget (X-RateLimit-Limit header) could stop it earlier. Batch filter requests were not evaluated."
+      - "Whether single-record DOI lookups are free is UNVERIFIED. https://openalex.org/pricing says every account gets $1 a day free (2026-11-11, orchestrator fetch). UNVERIFIED: that https://help.openalex.org/pricing returned 404 (not re-checked, no citation)."
+      - "At 1 request/second, 100k lookups take about 28 hours (arithmetic). UNVERIFIED: that a daily budget, reported in an X-RateLimit-Limit response header, could stop the run earlier; the header name and the budget behaviour are not cited. Batch filter requests were not evaluated."
       - "A live API is not a reproducible snapshot; store raw responses and their checksums."
-      - "Rate limits: 429 has three triggers (daily budget, per-second pace, new-account pacing); a per-second 429 costs nothing."
+      - "UNVERIFIED (no citation): the claim that an HTTP 429 has three triggers (daily budget, per-second pace, new-account pacing) and that a per-second 429 costs nothing. The script treats any 429 as a stop for that source."
     privacy_notes:
       - "Personal data: author display names, OpenAlex author IDs, ORCID iDs, institution affiliations."
-      - "Keep only those fields. Do not store abstracts or raw affiliation strings."
+      - "The committed sample and anything bound for S3 keep only those fields: no abstracts, no raw affiliation strings."
+      - "The gitignored local cache (datasets/raw/sample-cache/openalex/) keeps the full responses, including abstract_inverted_index and raw affiliation strings. It is never committed or uploaded, is never overwritten by the scripts, and the human may delete it."
       - "A free API key would be a secret handled via SCHOLARCHAIN_OPENALEX_API_KEY; none is needed or used."
     validation_commands:
-      - "python3 -I datasets/scripts/validate_manifest.py"
-      - "python3 -I datasets/scripts/fetch_samples.py --stage assemble   # offline"
+      - "python3 -B datasets/scripts/validate_manifest.py"
+      - "python3 -B datasets/scripts/fetch_samples.py --stage assemble   # offline"
 
   crossref:
     source:
@@ -192,7 +201,7 @@
       measured_by: "..."
       note: "R-5 repair: ..."
     license:
-      value: "No license identifier is stated. Crossref states 'almost none of the metadata is subject to copyright, and you may use it for any purpose.' Some abstracts may be copyrighted by publishers or authors; abstracts are NOT stored."
+      value: "No license identifier is stated. Crossref states 'almost none of the metadata is subject to copyright, and you may use it for any purpose.' Some abstracts may be copyrighted by publishers or authors; abstracts are NOT in the committed sample (the gitignored local cache keeps full responses, see sample_mode.raw_cache_policy)."
       status: CITED
       cite: ["https://www.crossref.org/documentation/retrieve-metadata/rest-api/ (2026-11-11, orchestrator fetch)"]
     snapshot:
@@ -241,10 +250,11 @@
       - "Affiliations are free text."
     privacy_notes:
       - "Personal data: author given and family names, optional ORCID, free-text affiliations."
-      - "Keep only those. Abstracts are not stored (copyright). The mailto value is never written to logs, files or reports."
+      - "The committed sample and anything bound for S3 keep only those: no abstracts (copyright), no reference list. The mailto value is never written to logs, files or reports."
+      - "The gitignored local cache (datasets/raw/sample-cache/crossref/) keeps the full responses, including the abstract field when Crossref returns one. It is never committed or uploaded, is never overwritten by the scripts, and the human may delete it."
     validation_commands:
-      - "python3 -I datasets/scripts/validate_manifest.py"
-      - "python3 -I datasets/scripts/fetch_samples.py --stage assemble   # offline"
+      - "python3 -B datasets/scripts/validate_manifest.py"
+      - "python3 -B datasets/scripts/fetch_samples.py --stage assemble   # offline"
 
   orcid:
     source:
@@ -253,9 +263,12 @@
       measured_by: "..."
       note: "R-5 repair: ..."
     license:
-      value: "No open data license. ORCID grants 'a limited license to use any Registry data marked public' subject to the Public Client Terms of Service. The terms forbid continuously polling the Registry and implying ORCID affiliation or endorsement. No data attribution requirement was stated on the page."
+      value: "Two sources (decision P3-9). (1) The anonymous Public API: ORCID grants 'a limited license to use any Registry data marked public' subject to the Public Client Terms of Service, which forbid continuously polling the Registry and implying ORCID affiliation or endorsement; no data attribution requirement was stated on the page. (2) ORCID's annual Public Data File is released under CC0, per ORCID's public data file use policy. The sample is retrieved through the API, so (1) governs it; (2) is a separate release and is cited for context only. The repository is private. ORCID community norms apply: credit ORCID as the source and do not misrepresent the data."
       status: CITED
-      cite: ["https://info.orcid.org/public-client-terms-of-service/ (2026-11-11, orchestrator fetch)"]
+      cite:
+        - "https://info.orcid.org/public-client-terms-of-service/ (2026-11-11, orchestrator fetch; the limited license and the polling and endorsement terms)"
+        - "https://info.orcid.org/public-data-file-use-policy (cited by the human in decision P3-9, docs/agent-runs/phase-03/decisions.md; the CC0 statement for the Public Data File; dataset-engineer did not fetch this page)"
+      note: "UNVERIFIED: the community norms (credit ORCID, do not misrepresent the data) come from the human's decision P3-9, with no page cited for them."
     snapshot:
       value: "No pinned snapshot: live API. Sample label orcid-public-api-v3.0.2026-11-11 (retrieval date)."
       status: PROJECT-CHOSEN
@@ -264,7 +277,7 @@
       status: UNVERIFIED
       note: "Observed in our run; no fetched page documents content negotiation."
     size_estimate:
-      value: "Observed raw /record responses 2.6 KB to 626 KB per iD (MEASURED, 6 iDs); trimmed sample 2026 bytes for 6 iDs."
+      value: "Observed raw /record responses 2.6 KB to 626 KB per iD (MEASURED, 6 iDs); trimmed sample 844 bytes for 6 iDs (rebuilt under P3-9; was 2026 bytes with work DOIs)."
       status: MEASURED
       measured_by: "datasets/raw/logs/requests.jsonl (bytes column) and wc -c on datasets/samples/orcid/records_sample.jsonl"
     s3_prefixes:
@@ -281,10 +294,10 @@
       rule: "One /record request per distinct ORCID iD ... (unchanged)"
     schema:
       note: "schemas/orcid.md"
-      summary: "Trimmed to orcid-identifier.path, person.name given-names and family-name, and the DOI external IDs of the works summaries (first 20 and total count). Emails, addresses, biography, keywords and other personal fields are not stored."
+      summary: "Decision P3-9: trimmed to orcid-identifier.path, person.name given-names and family-name, and the organization names of the employments and educations sections (affiliation_names, distinct, sorted). Works and their DOIs, biography, keywords, emails, addresses, other names and every other section are not in the committed sample (the local cache keeps the full responses, see sample_mode.raw_cache_policy)."
     linkage_keys:
-      - "orcid: orcid-identifier.path (bare iD) -> orcid:<iD>"
-      - "doi: activities-summary.works.group[].external-ids with external-id-type doi -> doi:<lower-case> (external-id-value is taken as the bare or doi: form: strip 'doi:' if present, lower-case, no decoding; a URL-form value follows namespaces.doi_case_rule)"
+      - "orcid: orcid-identifier.path (bare iD) -> orcid:<iD>. Normalization rule (decision P3-4, the same in core's Scala): strip a case-insensitive http:// or https:// prefix, optionally followed by www., then orcid.org/; trim ASCII whitespace only; upper-case a final x; require dddd-dddd-dddd-dddX with ASCII digits, else reject."
+      - "affiliation: affiliation_names are free-text organization names, not identifiers (no institution namespace is defined in this phase)"
     update_method:
       value: "Anonymous API only: ... (unchanged)"
       status: PROJECT-CHOSEN
@@ -299,12 +312,13 @@
       - "Only data marked public is returned; many iDs expose little."
       - "The 25,000/day anonymous quota is per IP address."
     privacy_notes:
-      - "Personal data: researcher name and iD, plus DOIs of public works."
-      - "The terms grant a limited license, not an open one. Redistribution of the committed sample is an assumption to confirm: it holds 6 public records limited to name, iD and work DOIs. See unresolved_questions."
-      - "Do not imply ORCID endorsement. Do not poll continuously. Do not store emails, addresses or biographies."
+      - "Personal data in the committed sample (decision P3-9): researcher name, iD and affiliation (organization) names, 6 public records. Biographies, keywords, contact fields and work lists are dropped."
+      - "The gitignored local cache (datasets/raw/sample-cache/orcid/) keeps the FULL /record responses, including biographies and keywords (up to 626 KB each). It is never committed or uploaded, is never overwritten by the scripts, and the human may delete it. Committed samples and anything bound for S3 drop biographies, keywords and contact fields."
+      - "The API terms grant a limited license, not an open one; the Public Data File is CC0 but is a different release (see license). The repository is private. Redistribution beyond the repository is an open question (unresolved_questions)."
+      - "Do not imply ORCID endorsement. Do not poll continuously. Credit ORCID and do not misrepresent the data (community norms, decision P3-9)."
     validation_commands:
-      - "python3 -I datasets/scripts/validate_manifest.py"
-      - "python3 -I datasets/scripts/fetch_samples.py --stage assemble   # offline"
+      - "python3 -B datasets/scripts/validate_manifest.py"
+      - "python3 -B datasets/scripts/fetch_samples.py --stage assemble   # offline"
 
 samples:
   - path: samples/dblp/dblp_synthetic_sample.xml
@@ -336,17 +350,18 @@
     source_dataset: orcid
     format: jsonl
     synthetic: false
-    sha256: 4c52406a9fb98d6c86232f4aeb4c2149342e12ab2300ca0415cfea9ed192696c
+    sha256: 828cedbcfba79e81f6a728b29f23121d6bf2078b61dee002a85c1dd5318630f4
     record_count: 6
-    license: "ORCID Public Client Terms of Service limited license for public data (cited); redistribution in this repository is an UNVERIFIED assumption"
-    provenance: "Fetched 2026-11-11 by datasets/scripts/fetch_samples.py from https://pub.orcid.org/v3.0/<iD>/record, trimmed to name, iD and work DOIs"
+    license: "ORCID Public Client Terms of Service limited license for public data (cited); the Public Data File CC0 (cited via decision P3-9) is a separate release; the repository is private; wider redistribution is an UNVERIFIED assumption"
+    provenance: "Fetched 2026-11-11 by datasets/scripts/fetch_samples.py from https://pub.orcid.org/v3.0/<iD>/record, rebuilt offline from the local cache under decision P3-9 (zero new requests), trimmed to iD, names and affiliation names"
 
 unresolved_questions:
   - "Real DBLP sample: ... (unchanged)"
   - "DBLP release file names, sizes and checksums ... (unchanged)"
   - "Subset parameters YEAR_FROM, YEAR_TO and VENUES are undecided, so the pool size and the 25k/100k/400k tiers are not measured."
   - "OpenAlex license (CC0) is UNVERIFIED beyond a page description; OpenAlex free DOI lookups are UNVERIFIED."
-  - "ORCID: whether the committed sample may be redistributed under the Public Client Terms is a human or legal call. Version v3.0 is observed, not documented."
+  - "ORCID: whether the committed sample may be redistributed beyond the private repository under the Public Client Terms is a human or legal call. Version v3.0 is observed, not documented. The Public Data File CC0 page was cited by the human (P3-9) and not fetched by dataset-engineer."
+  - "Details labelled UNVERIFIED by repair-02 (finding 17): the ODC-BY version and the attribution wording for dblp, OpenAlex 429 triggers, the help.openalex.org/pricing 404, and the OpenAlex rate-limit header name."
   - "Throughput: 100k Crossref lookups at 1/s take about 28 hours; ... (unchanged)"
   - "DOI case rule is UNVERIFIED (see namespaces.doi_case_rule)."
   - "The dblp sample snapshot label ... (unchanged)"
```
(In the manifest hunks above, lines marked "(unchanged)" or "..." are context lines abbreviated for this report only. Every added or removed line is exact.)

```diff
diff -ruN -x sample-cache PRE/datasets/README.md datasets/README.md
@@ -8,12 +8,14 @@
 | `schemas/` | yes | schema notes and linkage-key tables per source |
 | `samples/` | yes | small legal samples, each listed with sha256 in the manifest |
 | `scripts/` | yes | `fetch_samples.py`, `download_dblp.sh`, `validate_manifest.py` |
-| `raw/`, `downloads/`, `snapshots/` | no (gitignored) | request cache and log, full downloads |
+| `raw/`, `downloads/`, `snapshots/` | no (gitignored) | request cache and log, full downloads. The cache keeps FULL responses (abstracts, ORCID biographies and keywords). It is never committed or uploaded, the scripts never overwrite it, and the human may delete it. Committed samples drop all of those. |
 
 Commands (none needs a secret):
 
-- `python3 -I datasets/scripts/validate_manifest.py` validates the manifest offline.
-- `python3 -I datasets/scripts/fetch_samples.py` bounded sample mode: at most 50 requests per source per run,
+- Run every script from the repository root as `python3 -B datasets/scripts/<script>.py` (no bytecode is written).
+- `python3 -B datasets/scripts/validate_manifest.py` validates the manifest offline;
+  `python3 -B datasets/scripts/test_validate_manifest.py` tests it and the ORCID rule.
+- `python3 -B datasets/scripts/fetch_samples.py` bounded sample mode: at most 50 requests per source per run,
   1 request/second, cached, so a second run makes no request. Never downloads a corpus.
 - `bash datasets/scripts/download_dblp.sh` prints the plan and the `aws s3 cp` commands. A full download needs
   `--full`, human approval, human-supplied URLs, checksums and a byte cap. Uploads are done by the human.

diff -ruN -x sample-cache PRE/datasets/samples/orcid/records_sample.jsonl datasets/samples/orcid/records_sample.jsonl
@@ -1,6 +1,6 @@
-{"family_name": "Guestrin", "given_names": "Carlos", "orcid": "0000-0001-6348-5939", "work_doi_count_total": 4, "work_dois_first_20": ["10.1038/s41586-025-08661-4", "10.1093/gigascience/giz053", "10.1145/3654923", "10.1162/99608f92.c0e75932"]}
-{"family_name": "LeCun", "given_names": "Yann", "orcid": "0000-0002-1992-2684", "work_doi_count_total": 0, "work_dois_first_20": []}
-{"family_name": "Grover", "given_names": "Aditya", "orcid": "0000-0002-4217-6624", "work_doi_count_total": 0, "work_dois_first_20": []}
-{"family_name": "Leskovec", "given_names": "Jure", "orcid": "0000-0002-5411-923X", "work_doi_count_total": 170, "work_dois_first_20": ["10.1002/aaai.12085", "10.1007/11731139_44", "10.1007/978-3-642-18009-5_7", "10.1007/978-3-642-33765-9_59", "10.1007/s10115-013-0693-z", "10.1016/j.inffus.2018.09.012", "10.1016/j.neuron.2021.06.007", "10.1016/j.socnet.2012.01.003", "10.1017/cbo9781139924801", "10.1017/nws.2014.3", "10.1037/met0000105", "10.1038/jp.2017.20", "10.1038/nature23018", "10.1038/s41467-021-21770-8", "10.1038/s41467-021-25725-x", "10.1038/s41467-021-27522-y", "10.1038/s41562-020-01046-9", "10.1038/s41586-020-2923-3", "10.1038/s41586-023-05881-4", "10.1038/s41586-023-06757-3"]}
-{"family_name": "Bengio", "given_names": "Yoshua", "orcid": "0000-0002-9322-3515", "work_doi_count_total": 20, "work_dois_first_20": ["10.1007/s10710-017-9314-z", "10.1016/j.neunet.2019.06.009", "10.1016/s2589-7500(20)30133-3", "10.1038/s41467-023-37180-x", "10.1038/s41570-022-00363-z", "10.1038/s41588-025-02124-2", "10.1038/s41593-025-01881-x", "10.1039/d3dd00002h", "10.1039/d4dd00023d", "10.1039/d5dd00441a", "10.1109/jproc.2021.3058954", "10.1109/tnnls.2021.3057453", "10.1145/3736425.3770110", "10.1287/ijoc.2021.1091", "10.3847/1538-4357/ad9ded", "10.61737/xsgm9843", "10.61737/yrcp3187", "10.64898/2025.12.19.695616", "10.70777/si.v2i2.14755", "10.70777/si.v2i5.15569"]}
-{"family_name": "Ghemawat", "given_names": "Sanjay", "orcid": "0009-0005-6843-3093", "work_doi_count_total": 0, "work_dois_first_20": []}
+{"affiliation_names": ["Stanford University"], "family_name": "Guestrin", "given_names": "Carlos", "orcid": "0000-0001-6348-5939"}
+{"affiliation_names": ["ESIEE", "New York University", "Sorbonne Université"], "family_name": "LeCun", "given_names": "Yann", "orcid": "0000-0002-1992-2684"}
+{"affiliation_names": [], "family_name": "Grover", "given_names": "Aditya", "orcid": "0000-0002-4217-6624"}
+{"affiliation_names": ["Carnegie Mellon University", "Cornell University", "Stanford University"], "family_name": "Leskovec", "given_names": "Jure", "orcid": "0000-0002-5411-923X"}
+{"affiliation_names": ["McGill University", "Université de Montréal"], "family_name": "Bengio", "given_names": "Yoshua", "orcid": "0000-0002-9322-3515"}
+{"affiliation_names": [], "family_name": "Ghemawat", "given_names": "Sanjay", "orcid": "0009-0005-6843-3093"}

diff -ruN -x sample-cache PRE/datasets/schemas/crossref.md datasets/schemas/crossref.md
@@ -16,7 +16,9 @@
 | `reference-count`, `is-referenced-by-count` | counts | change over time |
 | `author[]` | `given`, `family`, `sequence`, `ORCID`, `affiliation[]` (names only in the sample) | `ORCID` was null for all sampled authors; when present it is a URL |
 
-Not stored: `abstract` (publishers or authors may hold copyright), the `reference` list.
+Not in the committed sample: `abstract` (publishers or authors may hold copyright), the `reference` list. The
+gitignored local cache keeps the full responses (including `abstract` where present); it is never committed or
+uploaded, the scripts never overwrite it, and the human may delete it.
 
 ## Linkage keys
 

diff -ruN -x sample-cache PRE/datasets/schemas/openalex.md datasets/schemas/openalex.md
@@ -16,7 +16,9 @@
 | `authorships[]` | `author_position`, `author{id, display_name, orcid}`, `institutions[]` | `author.id` may be null (observed for one author in the sample) |
 | `institutions[]` | `{id, display_name, ror, country_code}` | |
 
-Not stored: `abstract_inverted_index`, raw affiliation strings, referenced work lists.
+Not in the committed sample: `abstract_inverted_index`, raw affiliation strings, referenced work lists. The
+gitignored local cache keeps the full responses (including `abstract_inverted_index`); it is never committed or
+uploaded, the scripts never overwrite it, and the human may delete it.
 
 ## Linkage keys
 

diff -ruN -x sample-cache PRE/datasets/schemas/orcid.md datasets/schemas/orcid.md
@@ -11,10 +11,12 @@
 |---|---|---|
 | `orcid` | `orcid-identifier.path` | bare iD -> `orcid:<iD>` |
 | `given_names`, `family_name` | `person.name.given-names.value`, `person.name.family-name.value` | either may be null |
-| `work_dois_first_20` | `activities-summary.works.group[].external-ids.external-id[]` with type `doi` | lower-cased, sorted, at most 20 |
-| `work_doi_count_total` | same path, distinct count | |
+| `affiliation_names` | `activities-summary.{employments,educations}.affiliation-group[].summaries[].*.organization.name` | distinct, sorted, free text, not identifiers |
 
-Not stored: emails, addresses, biography, keywords, employment and education details, other external IDs.
+Not in the committed sample (decision P3-9): biography, keywords, emails, addresses and other contact fields,
+other names, works and their DOIs, and every other section. The gitignored local cache under
+`raw/sample-cache/orcid/` keeps the full responses, including biographies and keywords. It is never committed or
+uploaded, the scripts never overwrite it, and the human may delete it.
 
 ## Linkage keys
 
@@ -22,9 +24,10 @@
 |---|---|
 | `0000-0002-1992-2684` | `orcid:0000-0002-1992-2684` |
 | `https://orcid.org/0000-0002-1992-2684` (in OpenAlex) | `orcid:0000-0002-1992-2684` |
-| `10.1145/3654923` (work DOI) | `doi:10.1145/3654923` |
 
-The iD's last character may be `X` (checksum digit); keep it upper case.
+The iD's last character may be `X` (checksum digit); keep it upper case. One rule (decision P3-4, the same in
+core): strip a case-insensitive `http://` or `https://` prefix, optionally followed by `www.`, then `orcid.org/`;
+trim ASCII whitespace only; upper-case a final `x`; require `dddd-dddd-dddd-dddX`, otherwise reject.
 
 ## Access and terms
 
@@ -35,5 +38,7 @@
 
 ## Privacy
 
-Personal data kept: name, iD and public work DOIs. See the manifest's `privacy_notes` and the open question on
-redistributing the committed sample.
+Personal data kept in the committed sample: name, iD and affiliation names. Licence sources (the API's limited
+license, and the Public Data File's CC0 as a separate release) and ORCID's community norms (credit ORCID, do not
+misrepresent the data) are in the manifest's `datasets.orcid.license`. See also its `privacy_notes` and the open
+question on redistributing the committed sample.

diff -ruN -x sample-cache PRE/datasets/scripts/download_dblp.sh datasets/scripts/download_dblp.sh
@@ -12,8 +12,10 @@
 #   --dtd-url URL --dtd-sha256 HEX     (dblp.dtd)
 #   --max-bytes N                      (hard ceiling per file; there is no default)
 # The checksums must come from the human (from the official release), never from this script. A file
-# whose sha256 differs is renamed to *.checksum-mismatch and kept, never deleted. An existing verified
-# file is left untouched, so a rerun changes nothing. Raw snapshots are never overwritten.
+# whose sha256 differs is renamed to <file>.checksum-mismatch.<UTC timestamp>.<pid> (an oversized one to
+# <file>.over-cap.<...>) and kept, never deleted and never replaced by a later quarantined file (unique
+# suffix, no-clobber move). An existing verified file is left untouched, so a rerun changes nothing.
+# Raw snapshots are never overwritten.
 set -euo pipefail
 
 SNAPSHOT="dblp.xml.2026-11-01"
@@ -90,6 +92,21 @@
 
 mkdir -p "${DEST}"
 
+# Move a rejected download aside under a unique name and never replace an earlier quarantined file:
+# <out>.<tag>.<UTC timestamp>.<pid>[.<n>], with a no-clobber move. Prints the new path.
+quarantine() {
+  local src="$1" out="$2" tag="$3" stamp dest n=0
+  stamp="$(date -u +%Y%m%dT%H%M%SZ)"
+  dest="${out}.${tag}.${stamp}.$$"
+  while [ -e "${dest}" ]; do
+    n=$((n + 1))
+    dest="${out}.${tag}.${stamp}.$$.${n}"
+  done
+  mv -n -- "${src}" "${dest}"
+  [ ! -e "${src}" ] || die "could not move ${src} aside without replacing an existing file"
+  printf '%s' "${dest}"
+}
+
 fetch_one() {
   local url="$1" want="$2" name="$3"
   local out="${DEST}/${name}" part="${DEST}/${name}.part"
@@ -106,11 +123,15 @@
     --user-agent "ScholarChainSnapshotFetcher/0.1" -o "${part}" "${url}"
   local size have
   size="$(wc -c < "${part}")"
-  [ "${size}" -le "${max_bytes}" ] || { mv "${part}" "${out}.over-cap"; die "${name} is ${size} bytes, over --max-bytes; kept as ${out}.over-cap"; }
+  local kept
+  if [ "${size}" -gt "${max_bytes}" ]; then
+    kept="$(quarantine "${part}" "${out}" over-cap)"
+    die "${name} is ${size} bytes, over --max-bytes; kept as ${kept}"
+  fi
   have="$(sha256sum "${part}" | cut -d' ' -f1)"
   if [ "${have}" != "${want}" ]; then
-    mv "${part}" "${out}.checksum-mismatch"
-    die "sha256 mismatch for ${name}: got ${have}; kept as ${out}.checksum-mismatch"
+    kept="$(quarantine "${part}" "${out}" checksum-mismatch)"
+    die "sha256 mismatch for ${name}: got ${have}; kept as ${kept}"
   fi
   mv "${part}" "${out}"
   printf 'downloaded: %s (%s bytes, sha256 verified)\n' "${out}" "${size}"

diff -ruN -x sample-cache PRE/datasets/scripts/fetch_samples.py datasets/scripts/fetch_samples.py
@@ -2,9 +2,18 @@
 """Bounded sample fetcher and assembler for the ScholarChain datasets (Phase 3, decisions D1, D2, D8).
 
 Default mode fetches only what datasets/samples needs, at most `sample_mode.max_requests_per_source_per_run`
-requests per source per run (read from datasets/dataset-manifest.yaml), one request per second per source.
-It never downloads a full corpus. Raw responses are cached under datasets/raw/sample-cache/ (gitignored,
-never overwritten or deleted), so a second run makes zero requests and rewrites nothing.
+requests per source per run and at least `sample_mode.min_seconds_between_requests_per_source` seconds between
+requests to one source (both read from datasets/dataset-manifest.yaml). It never downloads a full corpus.
+
+Local cache and privacy (exactly what is kept):
+  * Raw responses are cached under datasets/raw/sample-cache/ (gitignored). The cache keeps the FULL
+    responses as received, including OpenAlex abstract_inverted_index, Crossref abstract, and ORCID
+    biographies, keywords and other personal fields. It is never committed and never uploaded.
+  * A cached file is never overwritten or deleted by this script, so a second run makes zero requests and
+    rewrites nothing. Only the human may delete the cache; a deleted entry is fetched again on the next run.
+  * Committed samples (datasets/samples/) and anything bound for S3 are trimmed by the assemble stage:
+    no abstracts, no biographies, no keywords, no contact fields. The ORCID sample keeps only the iD,
+    names and affiliation (organization) names (decision P3-9).
 
 Stages: dblp, crossref, openalex, orcid (network, cached), assemble (offline, writes datasets/samples/).
 
@@ -12,7 +21,7 @@
   SCHOLARCHAIN_CONTACT_EMAIL        optional, adds the Crossref `mailto` parameter
   SCHOLARCHAIN_OPENALEX_API_KEY     optional, sent as a bearer header to OpenAlex (a secret)
 
-Run with: python3 -I datasets/scripts/fetch_samples.py [--stage STAGE ...] [--retry-failed]
+Run with: python3 -B datasets/scripts/fetch_samples.py [--stage STAGE ...] [--retry-failed]
 """
 import argparse
 import json
@@ -35,7 +44,7 @@
 LOG = DATASETS / "raw" / "logs" / "requests.jsonl"
 SAMPLES = DATASETS / "samples"
 USER_AGENT = "ScholarChainSampleFetcher/0.1 (course project; bounded sample mode)"
-MIN_INTERVAL_S = 1.0
+MIN_INTERVAL_S = 1.0  # fallback; main() replaces it with the manifest's sample_mode.min_seconds_between_requests_per_source
 
 # Real DBLP record keys to try. A key that does not exist is cached as a failure and not retried.
 DBLP_KEYS = [
@@ -77,9 +86,19 @@
     return s.lower()
 
 
+ASCII_WS = " \t\n\r\f\v"
+
+
 def norm_orcid(raw):
-    s = re.sub(r"^https?://orcid\.org/", "", raw.strip(), flags=re.I)
-    return s.upper() if re.fullmatch(r"\d{4}-\d{4}-\d{4}-\d{3}[\dXx]", s) else None
+    """The single ORCID rule (decision P3-4), the same as core's Scala version. Trim ASCII whitespace only,
+    strip a case-insensitive http:// or https:// prefix, optionally followed by www., then orcid.org/,
+    upper-case a final x, and require dddd-dddd-dddd-dddX with ASCII digits. Returns the bare iD, or None
+    for REJECT."""
+    s = raw.strip(ASCII_WS)
+    s = re.sub(r"^https?://(www\.)?orcid\.org/", "", s, flags=re.I)
+    if s.endswith("x"):
+        s = s[:-1] + "X"
+    return s if re.fullmatch(r"[0-9]{4}-[0-9]{4}-[0-9]{4}-[0-9]{3}[0-9X]", s) else None
 
 
 def safe(name):
@@ -263,18 +282,26 @@
     }
 
 
+AFFILIATION_SECTIONS = ("employments", "educations")
+
+
 def trim_orcid(r):
+    """Decision P3-9: keep only the iD, the names and the affiliation (organization) names. Biographies,
+    keywords, contact fields, other names, works and every other section are dropped."""
     ident = (r.get("orcid-identifier") or {}).get("path")
     nm = ((r.get("person") or {}).get("name") or {})
     given = (nm.get("given-names") or {}).get("value")
     family = (nm.get("family-name") or {}).get("value")
-    dois = []
-    for g in ((r.get("activities-summary") or {}).get("works") or {}).get("group", []):
-        for e in (g.get("external-ids") or {}).get("external-id", []):
-            if (e.get("external-id-type") or "").lower() == "doi" and e.get("external-id-value"):
-                dois.append(norm_doi(e["external-id-value"]))
-    return {"orcid": ident, "given_names": given, "family_name": family,
-            "work_dois_first_20": sorted(set(dois))[:20], "work_doi_count_total": len(set(dois))}
+    orgs = []
+    acts = r.get("activities-summary") or {}
+    for sec in AFFILIATION_SECTIONS:
+        for g in (acts.get(sec) or {}).get("affiliation-group", []):
+            for summ in g.get("summaries", []):
+                for body in summ.values():
+                    name = ((body or {}).get("organization") or {}).get("name")
+                    if name:
+                        orgs.append(name)
+    return {"orcid": ident, "given_names": given, "family_name": family, "affiliation_names": sorted(set(orgs))}
 
 
 def stage_assemble():
@@ -296,7 +323,7 @@
             parts.append(ET.tostring(child, encoding="unicode").strip())
     if parts:
         text = ('<?xml version="1.0" encoding="UTF-8"?>\n<!-- Real DBLP records fetched 2026-11-11 from the DBLP '
-                'record API. CC0 1.0 (secondary ODC-BY 1.0). Not synthetic. -->\n<dblp>\n'
+                'record API. CC0 1.0 (secondary ODC-BY). Not synthetic. -->\n<dblp>\n'
                 + "\n".join(parts) + "\n</dblp>\n")
         if write_if_changed(SAMPLES / "dblp" / "dblp_real_sample.xml", text):
             changed.append("dblp")
@@ -310,7 +337,9 @@
     ap.add_argument("--retry-failed", action="store_true", help="re-request cached failures")
     ap.add_argument("--max-requests", type=int, help="lower the per-source cap for this run (never raises it)")
     a = ap.parse_args()
+    global MIN_INTERVAL_S
     cfg = dict(load_manifest()["sample_mode"])
+    MIN_INTERVAL_S = float(cfg["min_seconds_between_requests_per_source"])
     if a.max_requests is not None:
         cfg["max_requests_per_source_per_run"] = min(cfg["max_requests_per_source_per_run"], a.max_requests)
     stages = a.stage or ["dblp", "crossref", "openalex", "orcid", "assemble"]

Binary files PRE/datasets/scripts/__pycache__/fetch_samples.cpython-310.pyc and datasets/scripts/__pycache__/fetch_samples.cpython-310.pyc differ
```
(The last line is how diff -ruN shows the deleted `.pyc`; the file and its directory are gone, and `find datasets -name '*.pyc'` prints nothing.)

```diff
diff -ruN -x sample-cache PRE/datasets/scripts/test_validate_manifest.py datasets/scripts/test_validate_manifest.py
@@ -1,9 +1,15 @@
 #!/usr/bin/env python3
-"""Negative tests for validate_manifest.py (decision D6). Works on scratch copies in a temporary directory;
-committed files are never changed. Exit code 0 when the validator passes the real manifest and fails every
-deliberately broken copy.
+"""Tests for validate_manifest.py and the ORCID rule of fetch_samples.py (decisions D6, P3-3, P3-4).
 
-Usage: python3 -I datasets/scripts/test_validate_manifest.py
+Manifest cases work on scratch copies in a temporary directory; committed files are never changed.
+  * a CONTROL case (an unmodified copy, round-tripped through yaml.safe_dump) must pass with rc 0;
+  * every broken copy must fail with rc 1 AND print the expected error text, so a case cannot pass for an
+    unrelated reason;
+  * the DBLP record regex is tested with key= in first and later attribute positions (mdate first);
+  * the ORCID normalization is tested with the five agreed inputs (identical to core's Scala tests).
+Exit code 0 when all pass.
+
+Usage: python3 -B datasets/scripts/test_validate_manifest.py
 """
 import shutil
 import subprocess
@@ -11,14 +17,19 @@
 import tempfile
 from pathlib import Path
 
-import yaml
+sys.dont_write_bytecode = True
+import yaml  # noqa: E402
 
 DATASETS = Path(__file__).resolve().parent.parent
-VALIDATOR = DATASETS / "scripts" / "validate_manifest.py"
+SCRIPTS = DATASETS / "scripts"
+VALIDATOR = SCRIPTS / "validate_manifest.py"
+sys.path.insert(0, str(SCRIPTS))
+import fetch_samples  # noqa: E402
+import validate_manifest  # noqa: E402
 
 
 def run(root):
-    p = subprocess.run([sys.executable, "-I", str(VALIDATOR), "--root", str(root)], capture_output=True, text=True)
+    p = subprocess.run([sys.executable, "-I", "-B", str(VALIDATOR), "--root", str(root)], capture_output=True, text=True)
     return p.returncode, p.stdout.strip()
 
 
@@ -35,44 +46,94 @@
     (root / "dataset-manifest.yaml").write_text(yaml.safe_dump(m, sort_keys=False), encoding="utf-8")
 
 
+ORCID_CASES = [
+    ("0000-0002-1825-0097", "0000-0002-1825-0097"),
+    ("HTTPS://ORCID.ORG/0000-0002-1825-0097", "0000-0002-1825-0097"),
+    ("http://www.orcid.org/0000-0002-1694-233x", "0000-0002-1694-233X"),
+    ("  https://orcid.org/0000-0002-1825-0097 ", "0000-0002-1825-0097"),
+    ("https://orcid.org/0000-0002-1825-009", None),
+]
+
+
 def main():
     failures = 0
+
+    def check(label, ok, detail=""):
+        nonlocal failures
+        print("%s: %s %s" % ("ok  " if ok else "FAIL", label, detail))
+        failures += not ok
+
     rc, out = run(DATASETS)
-    print("real manifest: rc=%d  %s" % (rc, out))
-    failures += rc != 0
+    check("real manifest", rc == 0, "rc=%d  %s" % (rc, out))
+
     with tempfile.TemporaryDirectory() as tmp:
-        cases = {}
+        root, m = scratch(tmp, "control")
+        save(root, m)
+        rc, out = run(root)
+        check("control: unmodified round-trip copy passes", rc == 0 and out.startswith("OK:"), "rc=%d %s" % (rc, out[:80]))
+
+        cases = []  # (label, root, expected error text)
         root, m = scratch(tmp, "missing_field")
         del m["datasets"]["crossref"]["privacy_notes"]
         save(root, m)
-        cases["missing field (crossref.privacy_notes)"] = root
+        cases.append(("missing field (crossref.privacy_notes)", root, "crossref: missing or empty field 'privacy_notes'"))
         root, m = scratch(tmp, "checksum")
         save(root, m)
         with open(root / "samples" / "orcid" / "records_sample.jsonl", "a", encoding="utf-8") as f:
             f.write("{}\n")
-        cases["sample checksum mismatch (orcid sample edited)"] = root
+        cases.append(("sample checksum mismatch (orcid sample edited)", root,
+                      "sample samples/orcid/records_sample.jsonl: sha256 mismatch"))
         root, m = scratch(tmp, "cap")
         del m["datasets"]["openalex"]["caps"]["max_bytes"]
         save(root, m)
-        cases["missing cap (openalex.caps.max_bytes)"] = root
+        cases.append(("missing cap (openalex.caps.max_bytes)", root,
+                      "openalex.caps.max_bytes must be a positive integer (missing cap)"))
         root, m = scratch(tmp, "unlisted")
         save(root, m)
         (root / "samples" / "dblp" / "extra.xml").write_text("<dblp/>", encoding="utf-8")
-        cases["unlisted sample file"] = root
+        cases.append(("unlisted sample file", root, "sample file samples/dblp/extra.xml is not listed in the manifest"))
         root, m = scratch(tmp, "cited")
         m["datasets"]["dblp"]["license"]["cite"] = []
         save(root, m)
-        cases["CITED fact without citation (dblp.license)"] = root
+        cases.append(("CITED fact without citation (dblp.license)", root, "dblp.license: CITED needs a cite list"))
         root, m = scratch(tmp, "rawbucket")
         old_var = "SCHOLARCHAIN_" + "RAW" + "_BUCKET"
         m["datasets"]["dblp"]["s3_prefixes"][0] = "s3://${%s}/raw/dblp/x/" % old_var
         save(root, m)
-        cases["retired bucket variable in s3_prefixes (R-4)"] = root
-        for label, root in cases.items():
+        cases.append(("retired bucket variable in s3_prefixes (R-4)", root, "retired bucket variable"))
+        root, m = scratch(tmp, "pacing")
+        del m["sample_mode"]["min_seconds_between_requests_per_source"]
+        save(root, m)
+        cases.append(("missing pacing value (sample_mode.min_seconds_between_requests_per_source)", root,
+                      "sample_mode.min_seconds_between_requests_per_source must be a positive number"))
+        for label, root, expected in cases:
             rc, out = run(root)
-            first = out.splitlines()[:3]
-            print("broken: %s -> rc=%d %s" % (label, rc, " | ".join(x.strip() for x in first)))
-            failures += rc == 0
+            check("broken: %s" % label, rc == 1 and expected in out,
+                  "rc=%d expected-text-present=%s" % (rc, expected in out))
+
+    # DBLP record regex: key= in any attribute position (finding 14).
+    xml_cases = [
+        ('<article key="a/b/C1" mdate="2020-01-01">', 1),
+        ('<article mdate="2020-01-01" key="a/b/C2">', 1),
+        ("<inproceedings mdate='2020-01-01' publtype='x' key='a/b/C3'>", 1),
+        ('<www mdate="2020-01-01" key="homepages/x/Y">', 1),
+        ('<article mdate="2020-01-01">', 0),
+        ('<article-x key="a">', 0),
+        ('<article mdate="k key=1">', 0),
+    ]
+    for text, want in xml_cases:
+        got = validate_manifest.count_records(Path("x.xml"), text)
+        check("dblp record regex %s" % text, got == want, "got %d want %d" % (got, want))
+    validate_manifest.errors.clear()
+
+    # ORCID normalization: the five agreed inputs (decision P3-4).
+    for raw, want in ORCID_CASES:
+        got = fetch_samples.norm_orcid(raw)
+        check("orcid %r" % raw, got == want, "got %r want %r" % (got, want))
+    # Unicode whitespace is not trimmed and non-ASCII digits are rejected (ASCII-only rule).
+    check("orcid unicode space is not trimmed", fetch_samples.norm_orcid(" 0000-0002-1825-0097") is None)
+    check("orcid non-ASCII digits rejected", fetch_samples.norm_orcid("٠٠٠٠-0002-1825-0097") is None)
+
     print("RESULT:", "PASS" if failures == 0 else "FAIL (%d)" % failures)
     return 1 if failures else 0
 

diff -ruN -x sample-cache PRE/datasets/scripts/validate_manifest.py datasets/scripts/validate_manifest.py
@@ -6,7 +6,7 @@
 is listed, exists, matches its sha256 and record count, and carries a license; synthetic samples are
 labelled in the manifest and in the file; identifiers link across the four sources.
 
-Usage: python3 -I datasets/scripts/validate_manifest.py [--root DATASETS_DIR] [--manifest FILE]
+Usage: python3 -B datasets/scripts/validate_manifest.py [--root DATASETS_DIR] [--manifest FILE]
 Exit code 0 when valid, 1 when any check fails.
 """
 import argparse
@@ -26,6 +26,10 @@
 STATUSES = {"CITED", "UNVERIFIED", "PROJECT-CHOSEN", "MEASURED"}
 DBLP_TYPES = "article|inproceedings|proceedings|book|incollection|phdthesis|mastersthesis|www|data"
 
+# A record start tag whose key attribute may be in any position (for example mdate before key).
+_ATTR = r"""\s+[A-Za-z_:][\w:.-]*\s*=\s*(?:"[^"]*"|'[^']*')"""
+DBLP_RECORD_RE = r"""<(?:%s)(?:%s)*?\s+key\s*=\s*(?:"[^"]*"|'[^']*')""" % (DBLP_TYPES, _ATTR)
+
 errors = []
 
 
@@ -80,7 +84,7 @@
             except ValueError:
                 err("%s line %d is not valid JSON" % (path.name, i))
         return n
-    return len(re.findall(r"<(?:%s)\s+key=" % DBLP_TYPES, text))
+    return len(re.findall(DBLP_RECORD_RE, text))
 
 
 def dois_in(text, kind):
@@ -125,6 +129,9 @@
             err("sample_mode.%s must be a positive integer" % k)
     if isinstance(sm.get("max_requests_per_source_per_run"), int) and sm["max_requests_per_source_per_run"] > 50:
         err("sample_mode.max_requests_per_source_per_run exceeds the D8 limit of 50")
+    pace = sm.get("min_seconds_between_requests_per_source")
+    if not (isinstance(pace, (int, float)) and not isinstance(pace, bool) and pace > 0):
+        err("sample_mode.min_seconds_between_requests_per_source must be a positive number (fetch_samples.py reads it)")
     ds = m.get("datasets") or {}
     for name in DATASETS:
         if name not in ds:
```

Note on the manifest hunk: for readability I abbreviated six unchanged context lines of that hunk with "(unchanged)". The 6 other datasets/samples files (openalex, crossref, dblp samples), raw/logs/requests.jsonl, and the cache are not changed.