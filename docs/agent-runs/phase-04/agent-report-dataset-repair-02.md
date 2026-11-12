STATUS: COMPLETE
OWNER: dataset-engineer
WORK ORDER: Phase 04 repair-02, Wave A, P4-24. Add one disambiguation and one group www homepage record, copied byte-for-byte from the pinned dump, to datasets/samples/dblp/dblp_real_sample.xml. Update the checksum and counts. Add a schema note.

FILES CREATED: none under datasets/**. Scratch files (disclosed) in /tmp/claude-1001/-home-majorandres-scholarchain/03b257b0-19da-404c-be3b-e91e204850fa/scratchpad/: find_hp.py, verify.py, rec_disambiguation.bin, rec_group.bin.
FILES MODIFIED (all by Edit):
- /home/majorandres/scholarchain/datasets/samples/dblp/dblp_real_sample.xml
- /home/majorandres/scholarchain/datasets/dataset-manifest.yaml
- /home/majorandres/scholarchain/datasets/schemas/dblp.md
Nothing else changed. README.md has no sample count or checksum, so it needed no change. No test pins the real sample's count or checksum.

COMMANDS RUN:
- `python3 -B <scratchpad>/find_hp.py`: one streaming pass over the pinned dump. It took 2m05s and fetched nothing from the network. It picked the smallest www homepages/ record of each publtype and wrote the bytes to the scratchpad.
- `python3 -B <scratchpad>/verify.py`: streams the dump and the sample with dblp_stream.records and compares the record bytes.
- `python3 -B datasets/scripts/validate_manifest.py`
- `python3 -B datasets/scripts/test_validate_manifest.py` and `python3 -B datasets/scripts/test_make_dblp_subsets.py`. These are the only test_*.py files.
- grep/wc/sha256sum/git diff (read-only).

TEST RESULTS:
- test_validate_manifest.py: RESULT: PASS.
- test_make_dblp_subsets.py: RESULT: PASS.

VALIDATION RESULTS:
- Manifest validation: `OK: manifest valid. datasets=4 samples=5 shared_dois=5 shared_orcids=6`. It checks record_keys and record_types against the file.
- Byte-identity check (the output of verify.py; columns are key, dump bytes, dump sha256, sample sha256, equal):
  ```
  homepages/27/0 126 5af32554553c4dce18e2b7161c03183596d5216e7e4a5a42fb70ff2ac130924a 5af32554553c4dce18e2b7161c03183596d5216e7e4a5a42fb70ff2ac130924a True
  homepages/439/8834 120 ad2ca906bf87c9c07e8f7af02fb14a087ca44d8a440b5851603212401e405f80 ad2ca906bf87c9c07e8f7af02fb14a087ca44d8a440b5851603212401e405f80 True
  ```
- The two records:
  - `homepages/27/0` (publtype="disambiguation"): 4 lines, 126 bytes, sample lines 249-252.
  - `homepages/439/8834` (publtype="group"): 4 lines, 120 bytes, sample lines 253-256.
  - Both sit between `homepages/52/2073` and `journals/cai/Nissan98`.
- The sample's new sha256 is `997b5ca042129b25f3b22a7faa8209e86fada4cf41fd3484d1bc65d4dcf2ddb1`.
- The sample is now 10,861 bytes, up from 10,613. The old sha256 was 8cdd2a08b76426b2dac112eca5c37b2b1dfd254fbc6e34e5f25c1e2fa8fce593.
- Record count is 25, up from 23. A grep for top-level record start tags also gives 25. It is far under the 60-record limit.
- No .pyc or __pycache__ files were found under datasets/ (find output was empty).

ASSUMPTIONS:
- I chose the smallest record of each publtype in the whole dump, not only in the tiers.
- The whole-dump counts for www records with a homepages/ key are disambiguation 35,695, group 561 and noshow 104 (my scan). The work order's 11,353 and 11 are tier counts, so the two numbers do not conflict. The schema note cites my whole-dump numbers.
- extract_dblp_real_sample.py was not changed. It does not select these two records, so a rerun would not reproduce the 25-record file. The manifest provenance says so. It also refuses to overwrite the existing file.

RISKS:
- Hadoop tests that read the real sample (modules/hadoop/src/test/**) may assert a record count of 23, a www count of 2, or a www count equal to the persons count. The real sample now has 25 records, 4 www records, 2 person homepages and 2 non-person homepages. I did not open those tests, so the orchestrator should route them to hadoop-engineer. They also need the P4-24 `non-person-homepages/` expectation: 1 disambiguation and 1 group.
- Other consumers of the sample outside datasets/** that pin its sha256 would also need an update. I did not check.
- The tier files were not touched and the tier cut was not rerun.

MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none.
BLOCKED-ON EVIDENCE: none.
NEXT GATE: The orchestrator runs `sbt check`, which I did not run. After a pass, it routes any hadoop-engineer test adjustments and then proceeds to Wave B.

Dataset table:
| dataset | snapshot | license | size | checksum | source |
|---|---|---|---|---|---|
| DBLP real sample | dblp.xml.2026-11-01 | CC0 1.0 (manifest datasets.dblp.license) | 10,861 B, 25 records | sha256 997b5ca0...2ddb1 | sha256sum and wc -c on the file; the manifest now matches |
| DBLP dump (unchanged) | 2026-11-01 | CC0 | 1,116,142,729 B | 0376ad019b21...1b18 | verified by dblp_stream before reading |

Unresolved dataset questions: none new.

Diff (my changes; the full `git diff -- datasets/` also contains earlier phase-4 work, and the sample is untracked, so it has no git diff). Every edit is below.

dblp_real_sample.xml (insert before the `<article ... key="journals/cai/Nissan98">` line):
```
+<www mdate="2024-12-29" key="homepages/27/0" publtype="disambiguation">
+<author>Yu Xu</author>
+<title>Home Page</title>
+</www>
+<www mdate="2026-09-25" key="homepages/439/8834" publtype="group">
+<author>Meta</author>
+<title>Home Page</title>
+</www>
```

dataset-manifest.yaml:
```
-    sha256: 8cdd2a08b76426b2dac112eca5c37b2b1dfd254fbc6e34e5f25c1e2fa8fce593
-    record_count: 23
+    sha256: 997b5ca042129b25f3b22a7faa8209e86fada4cf41fd3484d1bc65d4dcf2ddb1
+    record_count: 25
provenance: appended after "Record separators are newlines; record bytes are unchanged.":
+ " Phase 4 repair-02 (P4-24) then added the two smallest www homepage records with publtype=\"disambiguation\" (homepages/27/0, 126 bytes) and publtype=\"group\" (homepages/439/8834, 120 bytes) from the same verified dump, inserted before the last article with the Edit tool and byte-compared with the dump's records (a one-off read-only streaming scan, not extract_dblp_real_sample.py, which does not select them)."
edge_cases: after "(homepages/52/2073);" inserted
+ "non-person www homepages with a publtype attribute, which are not persons (P4-24): publtype=\"disambiguation\" (homepages/27/0) and publtype=\"group\" (homepages/439/8834);"
record_keys:
       - homepages/52/2073
+      - homepages/27/0
+      - homepages/439/8834
       - journals/cai/Nissan98
notes line: "holds 23 real records" -> "holds 25 real records"
open_questions line: "dblp_real_sample.xml, 23 records)" -> "dblp_real_sample.xml, 25 records)"
```

schemas/dblp.md:
```
-from 23 real records in `samples/dblp/dblp_real_sample.xml`
+from 25 real records in `samples/dblp/dblp_real_sample.xml`
+- A `www` homepage record that carries a `publtype` attribute (`disambiguation`, `group`, `noshow`) is not a person
+  (P4-24). `disambiguation` pages list colliding names, `group` pages describe a group. Real examples in the sample:
+  `homepages/27/0` (disambiguation) and `homepages/439/8834` (group). A whole-dump scan on 2026-11-12 found 35,695
+  disambiguation, 561 group and 104 noshow `www` records with a `homepages/` key.
```
