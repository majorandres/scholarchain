STATUS: BLOCKED-ON
OWNER: test-engineer
WORK ORDER: Phase 4, wave 2. Adversarial and cross-module tests against the wave-1 jobs J01, J02, J03, J04, J07 and J08 on the LocalJobRunner, under `tests/**` only (sbt project `integrationTests`).

Read this first. All 121 integrationTests pass in `sbt check`, and I observed `sbt check` pass after my last change ("Test marker updated after 9 passing test tasks"). Eight of the 121 are production-defect tests (the correct behaviour is asserted, marked `defect(...)`, which is munit `.fail` unless `-Dscholarchain.showDefects=true`). Each shows its real assertion failure with that flag. They are 7 defects in total and are routed to hadoop-engineer (details under BLOCKED-ON EVIDENCE). Eight tests with `defect(...)` cover seven distinct defects, because ADV-1.26 to 1.29 are four of them. Count: 1.26, 1.27, 1.28, 1.29, 3.19, 7.10, 8.08, 8.10 = 8 tests. No build change is strictly required, but one is recommended (item 8 in the evidence).

FILES CREATED (path, lines, sha256; all new, nothing outside `tests/**`):
- tests/adversarial/AdvSupport.scala, 335, eb26a863d7b3406c158d9d196d4a4a13f68496fc77a335e8c339c807f9e79e08
- tests/adversarial/MalformedXmlSpec.scala, 465, 7917a62cf8d45bb49feea50f3eb5f5838cb22d0fbf46feec2acad95e42d9e4ed
- tests/adversarial/UnicodeEntitySpec.scala, 240, 2ad17de16db397eb4bb8c994b809af57b8dd7dedce299078e6b24096a507ed3b
- tests/adversarial/MissingFieldsSpec.scala, 291, 68b3c6851c7bcfb841d1cb93c5b7603699548af993800e5f1259b42bce975262
- tests/adversarial/DuplicateIdentifierSpec.scala, 424, 59365012a071986ec12000901de6975abf9e4ed2517fc6e0e3d82fe54e7c6670
- tests/adversarial/CommonNamesSpec.scala, 132, 8d85e1736cb86d7335088b11fe2af34583dece57db9d31879f44abc006b66eb4
- tests/adversarial/GiantTeamSpec.scala, 182, 1918b640cc1016230d2c18ee3d930130864b4801afebf6eee30dccca86d5f532
- tests/adversarial/SplitBoundarySpec.scala, 347, 8a29f4dcbbdb9974275655bc95cea6630a990253be86bf611ba7e642630da174
- tests/adversarial/resources/logback-test.xml, 11, 298e4cb3dca2b773d4606f4ffc88afc92e4cd49f82e47053cdcfb450ebd990dd (quiets Hadoop DEBUG logging; LocalJobRunner at WARN)
- tests/integration/PipelineDeterminismSpec.scala, 301, bdb519a935c958bf39716b1301ca6440604bd63510891e1f08dd534c67e18c56
(Archive with `git diff --no-index /dev/null <file>`. Ignore `tests/target/`.)
FILES MODIFIED: none outside the files above.

Deviations (shell or sbt writes, by rule 6):
1. `sbt integrationTests/Test/scalafmt` reformatted my own test files (twice). That is a tool write, as in earlier waves.
2. I ran one pointless `python3 -I -` command that printed a string and wrote nothing.
3. The guard blocked one read-only command that used `awk` and a `for ... "$f"` loop (X1 false positive). I replaced it with `grep`, `wc` and `sha256sum` and did not work around the block.
4. Fixtures are generated into temp directories by the tests, not stored as files, because the Write tool cannot emit raw ISO-8859-1 bytes. The tests also read `datasets/samples/**` (read only).

COMMANDS RUN (observed): `sbt integrationTests/testOnly <suite>` many times; `sbt -Dscholarchain.showDefects=true integrationTests/testOnly ...`; `sbt integrationTests/Test/scalafmtCheck` and `.../scalafmt`; `sbt 'eval java.lang.Runtime.getRuntime.maxMemory'` (1073741824); `sbt -J-Xmx3g check` (passed); `sbt check` (the final run, passed). Read-only: grep, sed, wc, sha256sum, cat, git status.

TEST RESULTS (final `sbt check`, default 1 GiB sbt heap):
- integrationTests: Passed 121, Failed 0, Errors 0. Skipped 0 (the 8 defect tests count as passed because `.fail` inverts them).
- core: 142 passed on each Scala version. entityResolutionKeys: 54. hadoop: 82. No failures. scalafmtCheck passed. Marker updated.
- Earlier `sbt check` runs, kept for the record: runs 1 and 2 failed at the default 1 GiB heap (item 8). Run 1 logged `OutOfMemoryError: Java heap space`, which broke the "J07 failed: NA" in my CommonNamesSpec. Run 2 failed hadoop-engineer's own `DblpInputJobSpec` "a plain file is split into several map tasks" (job failed, reason NA). Both were mine to fix. I fixed them by serializing my suites (below). With `-J-Xmx3g`, check passed before that fix.

Counts per suite (observed, `sbt check` output):
- MalformedXmlSpec 30; UnicodeEntitySpec 14; MissingFieldsSpec 19; DuplicateIdentifierSpec 15; CommonNamesSpec 7; GiantTeamSpec 11; SplitBoundarySpec 14; PipelineDeterminismSpec 11. Sum = 121. Each: 0 failed, 0 ignored.

Coverage by requirement (every case, with input and expected result)
ADV-1 Malformed XML (MalformedXmlSpec). One J01 job runs over a file that mixes good records G1 to G4 with bad ones and garbage text between records. Each case is then checked on its own.
- 1.01 Neighbouring good records G1 to G4 are emitted with the right titles.
- 1.02 `<title>` closed by `</article>`: reject `malformed_xml`.
- 1.03 `&mdash;` (not in the DTD): `malformed_xml`.
- 1.04 XXE: top DOCTYPE binds `xxe` to `file:///etc/passwd`, record uses `&xxe;`: `malformed_xml`, and "root:" appears in no output.
- 1.05 A DOCTYPE with an entity inside a record: `malformed_xml`, "INJECTED" is not expanded.
- 1.06 CDATA `a < b && c > d`: accepted, title is that text.
- 1.07 A comment inside a record is skipped.
- 1.08 `note="x>y"` attribute: accepted.
- 1.09 Nested `<booktitle>` is not a `<book>` record.
- 1.10 No key and empty key: `missing_key`, counter MISSING_KEY.
- 1.11 Key with a space, key with non-ASCII byte 0xDC: `invalid_key`.
- 1.12 Duplicate attribute, `&#1;`, raw 0x01, raw 0x00: `malformed_xml`.
- 1.13 Self-closing record: `missing_title`.
- 1.14 `</article >`: accepted.
- 1.15 3000-level inline nesting: accepted or `malformed_xml`, never a crash.
- 1.16 Conservation: INPUT_RECORDS = ACCEPTED + rejected frames; REJECTED_RECORDS = the number of reject lines; every `REJECT_<REASON>` counter equals its `rejects/<reason>/` line count.
- 1.17 Garbage between records produces no record and no reject.
- 1.18 Raw `<book ` inside text: that record rejected, Before and After records survive.
- 1.19 Truncated final record: `unterminated_record` with its key, REJECT_UNTERMINATED_RECORD=1, the earlier record kept.
- 1.20 File ends inside a start tag: `unterminated_record`.
- 1.21 Empty file, header only, 50 kB of random bytes (seed 441): no failure, only the one real record.
- 1.22 A 30 kB record, limit 2000: reject `oversize_record`, counter OVERSIZE_RECORD_BYTES_REJECTED=1, excerpt at most 410 characters, neighbours survive.
- 1.23 Limit boundary at 1000 bytes: max-1 and max accepted, max+1 oversize.
- 1.24 Restricted record types: `unsupported_record_type`.
- 1.25 No orphan mentions.
- 1.30 No NUL frame marks in any output.
- 1.26 to 1.29 are the defect tests.
ADV-2 Unicode and entities (UnicodeEntitySpec).
- 2.01 Raw ISO-8859-1 bytes 0xFC, 0xE9, 0xC5, 0xF6 decode correctly.
- 2.02 Named entities (`&uuml;`, `&eacute;`, `&Aring;`, `&ouml;`, `&szlig;`) equal the raw forms.
- 2.03 Decimal and hex references, astral `&#x1F600;`, CJK `&#x5F20;&#x4F1F;`.
- 2.04 Decomposed `Müller`: rawName kept verbatim; normalizedName equals `Hashing.normalizeKey` of the precomposed form; different mention IDs.
- 2.05 Confusables (Cyrillic а U+0430, fullwidth W U+FF37): not folded, distinct normalizedNames and mention IDs; a double space collapses.
- 2.06 Three spellings of one venue (`Universit&eacute;`, `Universite&#x301;`, `UNIVERSIT&Eacute;`) give one venue ID equal to `StableIds.venueId` of both NFC and NFD, and one venue record.
- 2.07 `&amp;uuml;`, `&lt;b&gt;`, `&amp;#252;`, `&quot;` are decoded once.
- 2.08 CRLF, tab and runs of spaces collapse.
- 2.09 `&#0;`, `&#xD800;`, `&#x110000;`, `&#xFFFE;`, `&uuml` (no semicolon), `&;`, `&#;`, `&notanentity;`: all `malformed_xml`.
- 2.10 The tail record survives.
- 2.11 Mention ID depends only on source, snapshot, key and position.
- 2.12 Valid UTF-8 JSON round trip.
- 2.13 A UTF-8 file with `scholarchain.dblp.input.charset=UTF-8` decodes correctly.
- 2.14 The default charset is ISO-8859-1.
ADV-3 Missing fields (MissingFieldsSpec; J01, J07, J08 chain).
- 3.01 No year: year None.
- 3.02 `20x5`: work kept without year, reject `invalid_value`.
- 3.03 No, empty or blank title, and a `data` record: `missing_title`.
- 3.04 No authors: team of size 0, no pair, WORKS_WITHOUT_AUTHORS=3.
- 3.05 An empty author element is skipped with `invalid_value`; positions 0 and 2 kept; pair (0,2).
- 3.06 Blank-only authors.
- 3.07 No ee or url: only the DBLP ID.
- 3.08 A non-DOI ee is ignored.
- 3.09 Two DOI spellings give `doi:10.1000/abc.def` once.
- 3.10 `%ZZ`: `invalid_identifier`, work kept.
- 3.11 ORCID attribute: good, URL form, bad check digit (rejected), blank.
- 3.12 Editors are not authors (EDITOR_ELEMENTS_NOT_EMITTED=2).
- 3.13 No venue is invented.
- 3.14 No mdate is accepted.
- 3.15 www without name: `missing_name`; named www gives a researcher with its ORCID.
- 3.16 Conservation.
- 3.17 Exact pairs per work.
- 3.18 No self-pair.
- 3.19 is a defect test.
ADV-4 Duplicate IDs and conflicts (DuplicateIdentifierSpec). Inputs: two DBLP files, OpenAlex, Crossref and ORCID JSONL, J01, J02, J03, J04.
- 4.01 A key three times identical: 1 work, 2 duplicates, mentions not tripled.
- 4.02 Later mdate wins, conflict counted.
- 4.03 20 same-mdate ties plus Diff: the winner does not depend on file order; CONFLICT_RECORDS=22.
- 4.04 File order changes no J01 output (same run ID), rejects included.
- 4.05 J02: identical OpenAlex line twice gives DUPLICATE=1; changed line gives CONFLICT=1.
- 4.06 One DOI on DBLP, OpenAlex and Crossref works gives one match group, sources [crossref, dblp, openalex].
- 4.07 DOI spellings differing in case or host give one key.
- 4.08 One DOI with two DBLP keys and two OpenAlex IDs is in `exact-conflicts` with conflictNamespaces [dblp, openalex], and never in `exact-matches`.
- 4.09 Two DBLP persons sharing an ORCID are a conflict in [dblp].
- 4.10 One ORCID on 2 DBLP mentions, 1 OpenAlex mention and 1 ORCID record is one match group.
- 4.11 "Wei Wang" mentions without IDs are never indexed.
- 4.12 A key is in exactly one of matches and conflicts.
- 4.13 J04 is order independent.
- 4.14 J03 fed the same works twice reports `duplicate_index_entry` and keeps one entry.
- 4.15 Five works on one DOI with maxBlockSize 2: conflict group truncated; the 2 smallest members kept; 3 in `oversize-groups`; OVERSIZE_BLOCKS=1; LARGEST_GROUP_SIZE=5; nothing dropped.
ADV-5 Common names (CommonNamesSpec). 200 "Wei Wang" papers, a 4-author paper with variants, and ORCID cases.
- 5.01 Every mention has its own ID.
- 5.02 Suffixes 0001 and 0002 are preserved, with normalized names "wei wang 0001", "wei wang 0002", "wei wang".
- 5.03 No researcher is made from a name.
- 5.04 Four variants in one paper: 6 pairs, no self-pair.
- 5.05 Total 210 pairs.
- 5.06 Only the ORCID links the two "Wei Wang 0001" mentions (S1, S2), not S4 or the plain ones; UNMATCHED_KEYS=1.
- 5.07 Normalized names in author-papers.
ADV-6 Giant teams (GiantTeamSpec). 300 authors, every tenth is "Wei Wang"; cap 50 from `HadoopConfig` defaults.
- 6.00 Default cap is 50.
- 6.01 All 300 mentions are kept.
- 6.02 J07 team of 300 emitted, oversize, in author order; OVERSIZE_AUTHOR_TEAMS=1; 303 author-papers.
- 6.03 J08 over cap: 44850 pairs in `oversize-pairs`, the small team's 3 in `coauthor-pairs`; OVERSIZE_PAIRS=44850.
- 6.04 Exactly n(n-1)/2 distinct position pairs, canonical order, each mention in 299 pairs, no self-pair.
- 6.05 team-stats totals and maxima.
- 6.06 Cap raised to 300: 44853 pairs, none oversize.
- 6.07 The sets are identical either way.
- 6.08 Boundary: team of 20 with cap 20 is normal; with cap 19 it is oversize.
- 6.09 Team sizes 1 and 2: 0 and 1 pair.
- 6.10 A cap of 1 is refused by core's `ConfigLoader` and by `Jobs.newJob` (IllegalArgumentException).
ADV-7 Split boundaries (SplitBoundarySpec). Through `DblpXmlInputFormat`, the real `getSplits` and the real RecordReader; the expected list of keys is built from the generated text.
- 7.00 The 11 frames (glued, `>` in attribute, self-closing, Latin-1, unterminated, `<book` after `<booktitle>`) are read once unsplit.
- 7.01 Every byte offset 1 to size-1 as a two-way split: result equals the unsplit read.
- 7.02 Boundaries at +1, +2, +5, mid, end-2, end-1 inside every record.
- 7.03 Sampled three-way boundaries (strides 19 and 23).
- 7.04 `getSplits` at every size 1 to 200 bytes.
- 7.05 `getSplits` at larger sizes up to the whole file.
- 7.06 J01 as a real job with split sizes 53, 97, 211, 509: equal to the single-split job (counters, outputs with run ID masked, reject dirs).
- 7.07, 7.08, 7.09 bzip2, two files (2500 records, all glued on one line; and one per line), random-noise titles for several blocks. 32 split sizes each, more than 20 giving more than one split; 40 seeded random two-way boundaries at compressed offsets; J01 with 5 splits emits all 2500 works.
- 7.10 is a defect test.
ADV-8 Determinism (PipelineDeterminismSpec). J01, J02, J03, J04, J07, J08 over the 3 repository samples, the OpenAlex, Crossref and ORCID samples, and an adversarial DBLP file (duplicate, conflict, malformed, Unicode, shared DOI and ORCID, a 70-author team).
- 8.01 Three distinct run IDs.
- 8.02 Two run IDs: every output directory equal with the run ID masked.
- 8.03 Counters equal.
- 8.04 and 8.05 A third run with 3 reducers, reversed input order and reversed record order: same outputs and counters.
- 8.06 A run ID appears in no other run's output.
- 8.07 The adversarial file did what it was built to do.
- 8.09 team-stats equal once task IDs are masked.
- 8.11 team-stats totals and maxima equal across reducer counts.
- 8.08 and 8.10 are defect tests.
Excluded from 8.02 and 8.04 because of the defects below: `j01` and `j02` `rejects/duplicate_record` and `rejects/conflicting_record`, and `j08/team-stats`.

Assumptions:
- Hadoop-local record types are parsed as generic ujson on stable field names, all in the `Out` object in AdvSupport.scala (`teams`, `groups`, `oversize`, `index`), so they are one place to adjust when domain-engineer moves them into core.
- Core records are read through `Wire.read` with core's validators.
- Configuration comes from `ConfigLoader.load` with an injected fake env map; the real environment is never read.
- Two DBLP works with different keys on one DOI are an exact conflict in the `dblp` namespace (J04 rule). I tested it as designed.

RISKS:
- `sbt check` at the default 1 GiB sbt heap is memory tight. The cause is the unforked, parallel test suites running real MapReduce jobs, plus the 100 MB map sort buffer that hadoop's own `TestSupport.localConf` leaves at its default. I mitigated on my side: 8 MB sort buffer in my `localConf`, and a global semaphore (`SerialSuite`) that runs my 8 suites one at a time. With that, check passed once at the default heap. A concurrent hadoop-module test can still fail if the heap is exhausted. See recommendation 8.
- `sbt check` takes about 3.5 minutes (SplitBoundarySpec about 2 minutes).
- The `defect(...)` tests are green while the defects exist. When hadoop-engineer fixes one, its `.fail` test turns red ("expected failure, test passed"), and it must be changed to a normal test (test-engineer).

MANUAL ACTION REQUIRED: none.

BLOCKED-ON OWNER: hadoop-engineer (production defects 1 to 7), build-engineer (recommendation 8, optional)
BLOCKED-ON EVIDENCE (observed with `-Dscholarchain.showDefects=true`):
1. ADV-1.26, `tests/adversarial/MalformedXmlSpec.scala`. DblpEntities.substitute rewrites `&uuml;` inside CDATA. Input: `<title><![CDATA[R&uuml;diger]]></title>`. Expected title `R&uuml;diger`, observed `R&#252;diger`.
2. ADV-1.27 and 1.28, same file. DblpRecordScanner ignores CDATA. Input A: `<title><![CDATA[x </article> y]]></title></article>`. Expected title `x </article> y`; observed no work (the record ends at the `</article>` in CDATA). Input B: a CDATA holding `</article><article ... key="journals/adv/Forged">...`. Expected no `Forged` work; observed assertion failure (a forged record is created). The real DBLP dump has no CDATA, so severity is low.
3. ADV-1.29, same file. An unterminated `<!--` between records swallows the rest of the file silently. Input: `Before`, then `<!-- never closed`, then records `Lost1`, `Lost2`. Observed: no work for Lost1 or Lost2, no reject, job success ("two records vanished with no counter, no reject"). Expected: read them or flag the loss.
4. ADV-3.19, `MissingFieldsSpec.scala`. INVALID_YEARS counts every `invalid_value` note, not only years. `DblpExtractMapper` increments `C.InvalidYears` on any `invalid_value`. Input: one `<year>20x5</year>` and two records with an empty or blank `<author>`. Expected INVALID_YEARS=1, observed 3.
5. ADV-7.10, `SplitBoundarySpec.scala`. A split that starts inside a comment reads record-like text in it as a record. Input: `<article key="journals/sp/C1">`, `<!-- <article mdate=... key="inside/comment"><title>x</title></article> -->`, `<article key="journals/sp/C2">`. The unsplit read gives [C1, C2]. A two-way split at byte offsets 178 to 182 yields an extra record `inside/comment` (observed offsets 178, 179, 180, 181, 182). Output depends on the split points. Same class of problem for a DOCTYPE or CDATA.
6. ADV-8.08, `PipelineDeterminismSpec.scala` (the root cause of the run-ID dependence). The version string is `mdate|sha256(payload)` and the payload includes the provenance run ID (`DblpMapping.contentVersion`, `NormalizeSupport.bundle`). Consequences: (a) the kept version of a conflict with the same mdate differs between runs of the same input (24 same-mdate pairs, run attempts 1, 2, 3: `works` differ after masking the run ID); (b) the `detail` of `rejects/duplicate_record` and `rejects/conflicting_record` contains that hash (e.g. `identical copy of version 2024-01-01|sha256:266d3804...` in one run and `sha256:102cee97...` in another for the same input). Violates "deterministic inputs produce deterministic outputs" and the rerun-equivalence rule. Fix: hash a payload without run-dependent fields.
7. ADV-8.10, same file. J08 `team-stats` has `provenance.sourceRecordId` = a Hadoop local task ID (e.g. `task_local546444824_0050_m_000001`), so two identical runs differ after masking the run ID. Expected equal. (The rows also follow the number of J07 part files; that part is only checked by total, 8.11.)
8. Recommendation to build-engineer (not blocking `sbt check`, which passes with my mitigation): `sbt check` at the default 1 GiB sbt heap is near its limit. Suggested change in the root `build.sbt` for `integrationTests`: `Test / parallelExecution := false`, or `Test / fork := true` with `Test / javaOptions += "-Xmx2g"` (the same shape as the `sparkAnalytics` settings). Optionally a `.jvmopts` with `-Xmx3g`. Observed: `sbt -J-Xmx3g check` passed on the unmitigated suite; the unmitigated suite at 1 GiB failed twice (an OutOfMemoryError, then hadoop's DblpInputJobSpec).

NEXT GATE: hadoop-engineer fixes defects 1 to 7 (the six distinct causes), via the orchestrator; then test-engineer converts the corresponding `defect(...)` tests to normal tests and reruns `sbt check`. After that code-reviewer for Phase 4, together with wave 3 (local run of J01 to J09 twice). The wave-1 domain-engineer move of the Hadoop-local record types into core needs only the `Out` helper in `tests/adversarial/AdvSupport.scala` adjusted.

## Exposed defects
(Owner for all seven: hadoop-engineer. Details and failing inputs are in BLOCKED-ON EVIDENCE items 1 to 7 above.)
- ADV-1.26 | CDATA with `&uuml;` | `R&#252;diger` instead of `R&uuml;diger` | hadoop-engineer
- ADV-1.27 | CDATA with `</article>` | record ends early, no work | hadoop-engineer
- ADV-1.28 | CDATA with a forged `<article>` | forged work created | hadoop-engineer
- ADV-1.29 | unterminated `<!--` | following records vanish with no reject | hadoop-engineer
- ADV-3.19 | empty author elements | INVALID_YEARS=3 instead of 1 | hadoop-engineer
- ADV-7.10 | split inside a comment | phantom record at offsets 178 to 182 | hadoop-engineer
- ADV-8.08 | same-mdate conflict, duplicate and conflict reject text | depends on run ID | hadoop-engineer
- ADV-8.10 | team-stats provenance | Hadoop local task ID as sourceRecordId | hadoop-engineer

## Residual risk
- Not covered: EMR or real S3 or HDFS (no network, no AWS); bzip2 splits only at sampled and swept sizes, not every compressed offset; the 3 million-pair scale; J05, J06 and J09 (wave 2 of hadoop-engineer, not yet written); arXiv, Semantic Scholar, OpenCitations and PWC (no normalizers).
- Memory: a hostile record up to the 16 MiB default limit is truncated to 16 MiB and put in the mapper value; I tested the limit with a 2000-byte setting, not with the default.
- The tests rely on `datasets/samples/**` existing at the repository root.
