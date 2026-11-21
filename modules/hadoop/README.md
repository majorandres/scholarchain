# modules/hadoop: first-stage MapReduce jobs

Owner: hadoop-engineer. Phase 4. Nine real Hadoop MapReduce jobs (J01 to J09) written against Hadoop's
Java API from Scala 3 (Hadoop 3.4.2, `Provided`, matching EMR 7.14.0). The module has no Spark code.
Spark reads the J09 outputs. Blocking keys and match features are not defined here: J05 and J06 call the
pure functions of `entityResolutionKeys` (`modules/entity-resolution/keys`).

Every job has `main(args)` (a `--name value` command line run through Hadoop's `ToolRunner`, so the
generic options such as `-D mapreduce.job.counters.max=200` work; see "Running") and a `run(...)` method
that tests use with the LocalJobRunner. J05 is a chain of rounds, each a MapReduce job.

## Job graph

```text
DBLP XML (.xml, .xml.bz2, .xml.gz) --J01--> works, author-mentions, researchers, venues, institutions,
                                            affiliation-links, work-links, source-record-details,
                                            non-person-homepages
OpenAlex / Crossref / ORCID JSONL  --J02--> works, author-mentions, researchers, venues, institutions,
                                            topics, work-topic-links, affiliation-links,
                                            work-links (OpenAlex `ids.arxiv`, when present),
                                            source-record-details
works + author-mentions + researchers (J01, J02)
  + non-person-homepages + work-links (J01, J02)  --J03--> identifier-index
identifier-index                                  --J04--> exact-matches, exact-conflicts,
                                                           exact-truncated, oversize-groups
works + author-mentions (J01, J02)                --J07--> publication-teams, author-papers,
                                                           mention-blocking-inputs,
                                                           work-blocking-inputs
publication-teams                                 --J08--> coauthor-pairs, oversize-pairs, team-stats
mention-/work-blocking-inputs (J07) + venues (J01, J02) + the J04 output root
                                                  --J05--> blocks, oversize-blocks,
                                                           oversize-block-summaries  (rounds)
blocks (J05, all rounds)                          --J06--> candidates (MatchCandidate)
J01, J02, J04, J06, J07, J08 (+ match decisions, optional)
                                                  --J09--> the Spark export datasets
```

Order of execution: J01 and J02 first; J03 then J04; J07 then J08; J05 needs J07 (and optionally the J01/J02
venues and the J04 output root); J06 needs J05; J09 last. J03/J04, J07/J08 are independent of each other.

### J04 directories and what Phase 5 may use (P4-1)

| J04 output | Holds | Use in Phase 5 |
|---|---|---|
| `exact-matches/` | **Complete** groups without conflict: at most `maxBlockSize` members, so `memberCount` equals the number of listed members, and no two members of one kind hold disjoint sets of another identifier namespace. | The only must-link evidence. |
| `exact-conflicts/` | Groups where two listed members of one kind hold disjoint, non-empty sets in another namespace (for example two DBLP persons with one ORCID). A group over the cap whose listed members clash is here too, with `truncated` true: the clash is evidence whatever the cap. | Conflict evidence. Never a merge. |
| `exact-truncated/` | Groups with more than `maxBlockSize` members and no clash among the listed members. The record lists the smallest `maxBlockSize` members, `truncated` is true and `memberCount` is the full count. | Unresolved. Never a merge. |
| `oversize-groups/` | One line for each member of a truncated group beyond `maxBlockSize` (each once, also when its input line was duplicated). | Members of an unresolved group. |

**Precedence: a conflict comes first (P4-20, the human's "conflict first" choice for P4-1).** J04 decides a
group's directory in this order: (1) a group whose kept members clash goes to `exact-conflicts/`, also when it
is over the cap, and then its `truncated` flag is true and `memberCount` is the full count; (2) otherwise a
group over the cap goes to `exact-truncated/`; (3) otherwise `exact-matches/`. So `exact-truncated/` holds only
over-cap groups with no clash among the kept members, and only `exact-matches/` is must-link. A detected
conflict is stronger evidence than "incomplete", so Phase 5 reads it as a conflict.

**The never-dropped rule (P4-2, P4-22).** J05 never collapses a member of a conflict group or of a truncated
group. That means every member: the members that the group record lists (`exact-conflicts/`,
`exact-truncated/`) and the members that J04 evicted to `oversize-groups/`. It holds also when the member is in
a complete group (`exact-matches/`) as well: the other group does not make the member droppable. J05 reads
all four directories below the J04 root for this.

A group over the cap is never in `exact-matches/`, whatever its listed members look like. J09 exports the
three group directories as three datasets (`exact-identifier-groups`, `exact-identifier-conflicts`,
`exact-identifier-truncated`).

Extension rule for a new job: build it with `Jobs.newJob`, take mapper and reducer from `BaseMapper` and
`BaseReducer`, and use `Rejector`, `JsonSink` and the counter names of `C`, so counters, rejects,
compression, partitioning and output paths come out the same.

## Common rules (all jobs)

| Topic | Rule |
|---|---|
| Output path | `<base>/<job>/snapshot=<snapshot>/run=<run segment>/`, built with core's `HadoopConfig.jobOutputPath` from the real run ID. The run segment is `HadoopConfig.runSegment(runId)` (`sc-run-v1-<hex>`: no `:`, which Hadoop's path code would read as a scheme); `HadoopConfig.runIdFromSegment` goes back. The run ID inside every record's provenance is unchanged. `<base>` is `scholarchain.hadoop.outputBase` (env `SCHOLARCHAIN_HADOOP_OUTPUT_BASE`) or `s3://<storage.buckets.curated>/<storage.prefixes.hadoop>` (`HadoopConfig.resolvedOutputBase`). Locally it is a directory under `target/` or `/tmp`. No bucket name is written in code. |
| Output format | JSON lines (core's uPickle wire format), one gzip file per task per output directory: `<dir>/part-r-NNNNN.gz` (reducer), `<dir>/part-m-NNNNN.gz` (mapper side outputs such as rejects and oversize pairs). |
| Map-output compression | `DefaultCodec` (pure Java zlib, no native library). |
| Partitioner | `NaturalKeyPartitioner` in every job: FNV-1a (stable across JVMs) of the key text before the first U+0000, modulo the number of reducers. |
| Reducers | `scholarchain.hadoop.numReducers` (default 2, env `SCHOLARCHAIN_HADOOP_NUM_REDUCERS`). |
| Configuration keys | All from core's `hadoop` section (`scholarchain-defaults.conf`, overridden by the environment variable in the table; `--max-team-size`, `--max-block-size`, `--reducers` override the first three for one run). They are never constants in this module, and a Hadoop `-D <job key>=<value>` on the command line beats the configured value (P4-10). See "Configuration keys" below. |
| Snapshot labels | Every record's `provenance.snapshot` is the manifest label of its input, verbatim (decision P4-3). J01 takes one label for each input (with more than one input, one label or `--snapshot-dblp` is refused, P4-23), J02 one for each source. A run with a missing label is refused, and the run's snapshot is never used in its place. See "Snapshot labels" below. |
| Generic options | Every `main` runs through `ToolRunner`: `-D name=value` (for example `-D mapreduce.job.counters.max=200`), `-conf`, `-fs`, `-files` go before the job's own `--name value` options. |
| Provenance | Every record carries `Provenance(sourceDataset, snapshot, sourceRecordId, runId, policyVersion, schemaVersion)`. Policy versions: `hadoop-j01-dblp-extract-v1`, `hadoop-j02-source-normalize-v1`, `hadoop-j03-exact-identifier-index-v1`, `hadoop-j04-exact-identifier-join-v1`, `hadoop-j05-blocking-key-v1`, `hadoop-j06-candidate-join-v1`, `hadoop-j07-publication-team-v1`, `hadoop-j08-coauthor-pair-expansion-v1`, `hadoop-j09-graph-candidate-export-v1`. |
| Rejects | `rejects/<reason>/` below the job output, a `RejectRecord` (schemaVersion 1) per rejected record: job, reason, source dataset, snapshot, source record ID, detail, a clipped excerpt, run ID, policy version. Counter `REJECTED_RECORDS` and one `REJECT_<REASON>` counter per reason. Nothing is dropped silently. |
| No shared state | Tasks read an immutable copy of the parameters from the Hadoop `Configuration`. Per-task fields (a parser, a sink, a local maximum) are never shared. Cross-task sums are counters. A maximum (largest team, group, block) is not a counter: each task that tracks one writes a row to `_task-stats/` (next section), and the driver folds the rows after the job (P4-11). |
| `_task-stats/` | A per-task statistics output. For the job output `<dir>/run=<r>/` the rows are `<dir>/_task-stats/run=<r>/<m or r>-<task index>.json` (a J05 round `<dir>/round=NN/` has `<dir>/_task-stats/round=NN/`). A row is `{schemaVersion, job, runId, kind, task, maxima, histograms}`. **Before a job starts, and only when the job's output path does not exist (a rerun that Hadoop will refuse leaves the completed run's rows and summary alone), the driver deletes that output's own `_task-stats/<run=...|round=NN>/` directory (P4-26 8a)**, so a rerun of the same output, for example after only `run=<r>/` was deleted and the earlier run had more reducers, never folds the stale rows (such as `r-000004.json`) into its maxima; only the rows of the current run are read. After the job the driver reads the rows of that job and run, takes the largest value of each name, adds it to `JobResult.counters` under its plain name (`LARGEST_TEAM_SIZE`, `LARGEST_PAIR_EXPANSION`, `LARGEST_GROUP_SIZE`, `LARGEST_BLOCK_BEFORE_REKEY`, `LARGEST_BLOCK_AFTER_REKEY`, `LARGEST_OVERSIZE_BLOCK`), prints it as `max NAME = value`, sums each histogram over the rows (bucket by bucket), prints it, and writes `job-summary.json` (`maxima`, all `counters`, and `histograms`) next to the rows. A histogram (P4-28) has at most 26 buckets: the bucket of a size is the smallest power of two that is at least the size (`1`, `2`, `4`, ..., `16777216`), and every size above 2^24 is `gt_16777216`; buckets are listed in increasing order. J05 records two (see J05). The rows are a sibling of the output directory because their number follows the number of tasks, which is a property of the cluster, not of the data; the output directory itself stays equal for equal input. The number of Hadoop counters no longer depends on the number of tasks, so `mapreduce.job.counters.max` is not a limit of the job. A task retry overwrites its own row. |
| Determinism | Equal input gives equal records. Sorting happens in the shuffle and in explicit tie-breaks (latest `mdate`, then a content hash that does not contain the run ID; smallest members by byte order). Tests compare the sorted records of two runs with different run IDs, ignoring the run ID. |
| Identifier normalization | DOI and ORCID are normalized only by core (`StableIds`). Names, blocking keys and match features come only from `entityResolutionKeys`. |
| Privacy | Abstracts and raw affiliation strings are never read into an output. Core's `SourceRecordDetails` validator rejects field names that contain `abstract` or `raw_affiliation`. An affiliation is an `Institution` and an `AffiliationLink`. |
| Counters | Group `scholarchain`. Common: `INPUT_RECORDS`, `ACCEPTED_RECORDS`, `REJECTED_RECORDS`, `DUPLICATE_RECORDS`, `CONFLICT_RECORDS`, `OVERSIZE_BLOCKS`, `OVERSIZE_AUTHOR_TEAMS`, `EMITTED_PAIRS`, `MISSING_KEY`, `SCHEMA_FAILURES`. |

S3 prefixes are configuration keys, never literals. Raw input prefix: `scholarchain.storage.prefixes.raw`
(env `SCHOLARCHAIN_PREFIX_RAW`). Hadoop output prefix: `scholarchain.storage.prefixes.hadoop` (env
`SCHOLARCHAIN_PREFIX_HADOOP`). Both are below `scholarchain.storage.buckets.curated` (env
`SCHOLARCHAIN_BUCKET_CURATED`). In the tables, `<hadoop prefix>/<job dir>/` stands for
`s3://<curated bucket>/<hadoop prefix>/<job>/snapshot=<s>/run=<r>/`. A job's input is the output directory of an
earlier job, given as a path on the command line.

## Per-job contracts (H7)

### J01 DblpExtractJob (`org.scholarchain.hadoop.DblpExtractJob`)

| Item | Contract |
|---|---|
| Purpose | DBLP XML to normalized DBLP records |
| Command line | `--input a,b` and `--input-snapshots la,lb`: **one snapshot label for each input**, verbatim from the manifest (see "Snapshot labels"). With one input, `--snapshot-dblp L` may stand for `--input-snapshots L`. **With two or more inputs every input needs its own label (P4-23): one label, `--snapshot-dblp`, or no label is refused**, because one label on two datasets is a wrong provenance. **An `--input` that is a glob or a directory expanding to more than one file is refused too, whatever the labels**, because one label would cover several files; pass each DBLP file as its own `--input` with its own label. A refused run exits with code 2 before any job starts. Also `--dtd`, `--record-types`. A record, its mention IDs and its rejects carry the label of the input that its split belongs to; a duplicate or conflict reject carries the label of the kept version. |
| Input format | `DblpXmlInputFormat` (custom). `.xml`, `.xml.bz2` (splittable by bzip2 block), `.xml.gz` (one split). ISO-8859-1 decoding (`scholarchain.dblp.input.charset`). Records longer than `hadoop.dblpMaxRecordBytes` (default 16 MiB) are not buffered. |
| Input key / value | `LongWritable` byte offset of the record's start tag; `Text` the record's XML, from `<` of the start tag to `>` of the end tag. A mark (NUL-prefixed) in front of the text means an oversize record, an unterminated record, or a notice about an unterminated comment or declaration. |
| Record boundaries | Found by tag, never by line (`</incollection><incollection ...>` on one line). A split owns the records whose start tag lies in it and reads a record to its end tag across the boundary. All ten DTD types: article, inproceedings, proceedings, book, incollection, phdthesis, mastersthesis, www, person, data. |
| Markup | A comment or declaration between records is skipped. Inside a record a comment and a CDATA section are copied as they are, so `</article>` or a record start tag inside them does not end or forge a record. Markup longer than `hadoop.dblpMaxMarkupBytes` (default 64 KiB) or with no end is read as plain text, the records after it are read, and the loss risk is a reject `unterminated_markup`. An uncompressed split starts `hadoop.dblpLookBehindBytes` (default 262144 = 4 times the markup limit) before its start, so it knows whether it starts inside a comment, declaration or CDATA section; output does not depend on split points. Limit: a bzip2 split has no look-behind. |
| Entities | Declared in the DTD (`dblp-2023-06-28.dtd`, bundled as a resource, or a file given with `--dtd`), never fetched. Substituted before an XML parser with DTD and external entities disabled parses the record; a CDATA section is not substituted. An undeclared entity rejects the record. |
| Mapper output | key `W\|dblp\|<record key>` (record), `V\|<venue ID>`, `I\|<institution ID>` or `T\|<topic ID>` (shared entities); value `ExtractBundle` JSON (`work`, `mentions`, `researcher`, `venue`, `institutions`, `topics`, typed links, `details`, a version string `mdate\|contentHash`) |
| Combiner | none (values are single bundles per key; nothing to combine) |
| Partitioner | `NaturalKeyPartitioner` on the whole key |
| Reducer input / output | all bundles of one key. Keeps the version with the latest `mdate` (tie: larger content hash, which does not contain the run ID). Writes `works/`, `author-mentions/`, `researchers/`, `venues/`, `institutions/`, `affiliation-links/`, `work-links/`, `source-record-details/`, `non-person-homepages/`. Identical copies go to `rejects/duplicate_record/`; differing copies go to `rejects/conflicting_record/`, whose excerpt is the losing version's own content (its work or researcher JSON with the run ID replaced by `<run>`, clipped to 400 characters), while the detail names the kept version (P4-13, item 9). An entity is written once, with the smallest source record ID as its provenance. |
| Core records | `WorkRecord` (`dblp:<key>`, DOI as external ID), `AuthorMention` (author order = position, `orcid:<id>` from the author `orcid` attribute, name as printed with its dblp suffix), `CanonicalResearcher` for a `www` or `person` record **without a `publtype`** (H10: `dblp:homepages/...`, name variants, ORCID from the `orcid.org` url), `Venue`, `Institution` and `AffiliationLink` (researcher to institution) from `<note type="affiliation">`, `WorkLink` (`ee`, `url`, `crossref`), `SourceRecordDetails` |
| Counters | `INPUT_RECORDS`, `ACCEPTED_RECORDS` (distinct source records), `REJECTED_RECORDS`, `DUPLICATE_RECORDS`, `CONFLICT_RECORDS`, `MISSING_KEY`, `SCHEMA_FAILURES`, `OVERSIZE_RECORD_BYTES_REJECTED`, `UNTERMINATED_MARKUP`, `INVALID_IDENTIFIERS`, `INVALID_YEARS` (year problems only), `EMPTY_AUTHOR_ELEMENTS`, `EDITOR_ELEMENTS_NOT_EMITTED`, `WORKS_EMITTED`, `MENTIONS_EMITTED`, `RESEARCHERS_EMITTED`, `VENUES_EMITTED`, `INSTITUTIONS_EMITTED`, `AFFILIATION_LINKS_EMITTED`, `WORK_LINKS_EMITTED`, `DETAILS_EMITTED`, `NON_PERSON_HOMEPAGES` and one counter per `publtype`: `NON_PERSON_HOMEPAGES_DISAMBIGUATION`, `NON_PERSON_HOMEPAGES_GROUP`, `NON_PERSON_HOMEPAGES_NOSHOW`, and `NON_PERSON_HOMEPAGES_OTHER` for any other value (bounded, so the number of counters does not depend on the data; the record keeps its own `publtype`) |
| Non-person homepages (P4-24) | A `www`/`person` record with any non-blank `publtype` (`disambiguation`, `group`, `noshow`, ...) is not a person. It makes **no** `CanonicalResearcher`, no `Institution`, no `AffiliationLink`, so it reaches no J03 index entry, no J04 group and no J05 blocking input (J03 reads `researchers/`; J09 exports `researchers/`). Its `SourceRecordDetails` (which carries `publtype`) is written to `source-record-details/` as for every record and, in addition, to the versioned output **`non-person-homepages/`**, counted by `NON_PERSON_HOMEPAGES` and the per-`publtype` counter. The record is not a reject. The page's author names are kept in the details field `author` (an ordinary record has them as mentions; a non-person page has none), because J03 reads `non-person-homepages/` and leaves exactly those names out of the `dblpname` index (E1, see J03). J09 does not export `non-person-homepages/` (nor `source-record-details/`). Tier-small has 11,354 `disambiguation` pages among its 126,711 homepages (P4-24, run log). A homepage without a `publtype` is a researcher only when its key starts with `homepages/`; a `www` or `person` key outside `homepages/` fails the researcher ID rule and becomes the reject `invalid_key` (pinned by a test). |
| Reject conditions | `malformed_xml` (broken markup, undeclared entity), `unterminated_record`, `unterminated_markup`, `oversize_record`, `unsupported_record_type` (not in `scholarchain.dblp.recordTypes`), `missing_key`, `invalid_key`, `missing_title`, `missing_name` (person without a name), `schema_failure` (a core validator failed), `invalid_identifier` (bad ORCID or DOI: the value is left out, the record is kept), `invalid_value` (year not a number, empty author), `duplicate_record`, `conflicting_record` |
| Expected reducers | `numReducers` (2 by default) |
| Prefixes | in: `<raw prefix>/dblp/...` (tier files `dblp-<tier>.xml.bz2`); out: `<hadoop prefix>/j01-dblp-extract/` |
| Compression | input as given (bz2/gz/none); map output `DefaultCodec`; output gzip |
| Idempotency | The path holds the snapshot and run ID; a rerun with the same run ID needs a fresh output (Hadoop refuses an existing path); the same input gives the same logical records |
| Test fixture | `datasets/samples/dblp/dblp_real_sample.xml` (25 real records: 21 publications, 2 person homepages, and since P4-24 one `disambiguation` and one `group` homepage), tested by `DblpExtractJobSpec` ("P4-24"), `dblp_synthetic_sample.xml` (11 records, all of which parse), `src/test/resources/dblp/fixture_teams.xml`, `src/test/resources/dblp/fixture_undeclared_entity.xml` (a labelled test fixture, not a sample: one record with an entity that the DTD does not declare), generated documents with CDATA, comments and DOCTYPE in `DblpMarkupSpec` and `DblpDefectJobSpec` |

### J02 SourceNormalizeJob (`org.scholarchain.hadoop.SourceNormalizeJob`)

| Item | Contract |
|---|---|
| Purpose | OpenAlex, Crossref and ORCID records to the shared contracts. One normalizer and one mapper class per source (`OpenAlexNormalizeMapper`, `CrossrefNormalizeMapper`, `OrcidNormalizeMapper`, selected with `MultipleInputs`). The spec's other sources (OpenCitations, arXiv, S2, PWC) are not selected for this project. |
| Command line | `--openalex`, `--crossref`, `--orcid` (comma-separated inputs) and, for each source that is given, its label: `--snapshot-openalex`, `--snapshot-crossref`, `--snapshot-orcid`. A source with input and no label refuses the run (exit code 2, or `IllegalArgumentException` from `configure`); there is no fallback to the run's snapshot (P4-3). |
| Input format | `TextInputFormat`, one JSON object per line |
| Input key / value | `LongWritable` offset; `Text` the line |
| Mapper output | key `W\|<source>\|<source record ID>`, `V\|<venue ID>`, `I\|<institution ID>` or `T\|<topic ID>`; value `ExtractBundle` JSON |
| Combiner / partitioner | none / `NaturalKeyPartitioner` |
| Reducer | the same as J01 (`BundleReducer`): `works/`, `author-mentions/`, `researchers/`, `venues/`, `institutions/`, `topics/`, `work-topic-links/`, `affiliation-links/`, `source-record-details/` |
| Source-specific IDs | OpenAlex work `openalex:W...` (DOI as external ID), author `openalex:A...`, venue `openalex:S...`, institution `openalex:I...`, topic `openalex:T...`, concept `openalex:C...`; Crossref work `doi:...`; ORCID researcher `orcid:...`; author ORCIDs become `orcid:` external IDs of the mention |
| Typed records | OpenAlex: `Institution` (ID, name, country) and `AffiliationLink` (mention to institution) for every institution of an authorship; `Topic` and `WorkTopicLink` (with score) for every `topics` and `concepts` entry; the ROR IDs go to the details as `institution_ror`. Crossref: an `Institution` named from each author affiliation (`sc-institution` ID) and an `AffiliationLink`. ORCID: an `Institution` for each affiliation name and an `AffiliationLink` from the researcher. Abstracts are never read. The institution names are also the mention's `affiliation` text (a core field). |
| Details | citation and reference counts, ISSN, publisher, container title, primary source ID and ISSN-L, ROR IDs |
| Counters | the J01 set, plus `BLANK_LINES`, `TOPICS_EMITTED`, `WORK_TOPIC_LINKS_EMITTED` |
| arXiv link (E5) | An OpenAlex record with `ids.arxiv` writes a `WorkLink` (`linkType` `arxiv`, the value as printed) to `work-links/` (`WORK_LINKS_EMITTED`); J03 normalizes it through core. The tier-main fetch selects no `ids`, so those records carry no link; the arXiv DOI form needs none (J03 reads it from the work's DOI). |
| Input files | plain or compressed by extension. A multi-member gzip file (the fetched enrichment files, one member per flush) is read in full; `Phase5HadoopSpec` pins it. A gzip file is not splittable: one map task reads one file. |
| Reject conditions | `malformed_json`, `missing_key` (no id/DOI/ORCID), `invalid_key` (not a valid work ID), `invalid_identifier` (bad ORCID), `missing_title`, `missing_name`, `schema_failure`, `duplicate_record`, `conflicting_record`, `invalid_value` (an authorship without a name, a topic without a label, an institution without ID or name). With no `mdate` in these sources, a conflict is decided by the content hash (without the run ID). |
| Reducers / codec / idempotency | as J01 |
| Prefixes | in: `<raw prefix>/openalex/...`, `crossref/...`, `orcid/...`; out: `<hadoop prefix>/j02-source-normalize/` |
| Test fixture | `datasets/samples/openalex/works_sample.jsonl`, `crossref/works_sample.jsonl`, `orcid/records_sample.jsonl`; a generated OpenAlex line with topics and concepts |

### J03 ExactIdentifierIndexJob (`org.scholarchain.hadoop.ExactIdentifierIndexJob`)

| Item | Contract |
|---|---|
| Purpose | normalized records to identifier-keyed index entries |
| Input format | `TextInputFormat` over the J01/J02 `works/`, `author-mentions/` and `researchers/` directories (gzip read by extension); one mapper class per record type (`WorkIndexMapper`, `MentionIndexMapper`, `ResearcherIndexMapper`) |
| Input key / value | `LongWritable` offset; `Text` one core record, validated with core's `Wire.read` |
| Command line | `--works`, `--mentions`, `--researchers` (at least one), `--non-person-homepages` (J01 `non-person-homepages/`; required with `--mentions` or `--researchers`, the directory may be empty) and `--work-links` (J01 and J02 `work-links/`, optional) |
| Namespaces | the entity's own IDs: `doi`, `orcid` (check digit verified), `dblp`, `openalex`; and two namespaces that J03 derives (core `StableIds.identifierKey`, one normalizer for each): `dblpname` and `arxiv`. `s2` and `repo` have a rule in core and no selected source, so they do not occur. A new namespace is added in `IdentifierKeys.namespaceOf` and core `Ids` |
| `dblpname` (E1) | The exact decoded author name of a DBLP record, with any four-digit suffix (`dblpname:Wei Wang 0003`), is the key. Indexed for (a) every **DBLP mention** (`rawName`) and (b) every `<author>` name of a **DBLP person homepage** (`CanonicalResearcher.displayName` and `nameVariants`, aliases included). dblp gives each person one unique name string, so J04 joins a mention to its homepage researcher by this key. OpenAlex, Crossref and ORCID names are never indexed here (`provenance.sourceDataset` must be `dblp`). Names of a non-person homepage (side table read from `non-person-homepages/` details field `author`, `NON_PERSON_NAMES_LOADED`) are left out for homepages and mentions alike: counted in `DBLPNAME_EXCLUDED_HOMEPAGE_NAMES` and `DBLPNAME_EXCLUDED_MENTION_NAMES`, written to `rejects/non_person_name/`, not indexed. A name core refuses (a control character) is `invalid_identifier`. The entry's `entityExternalIds` stay the entity's own IDs, so a clash of ORCIDs or DBLP keys inside a `dblpname` group is a conflict (J04). A group of more than `maxBlockSize` entities is `exact-truncated/` (never must-link, P4-1). |
| `arxiv` (E5) | A work gets an `arxiv:` key (`arxiv:2301.12345`, `arxiv:hep-th/9901001`, version stripped, by core's normalizer) from (a) an `arxiv.org` abs or pdf URL in a DBLP `<ee>` or `<url>` link (`work-links/` of J01), (b) a link of type `arxiv` (OpenAlex `ids.arxiv`, J02 `work-links/`), (c) a work DOI `10.48550/arXiv.<id>`. **Choice:** the DataCite DOI 10.48550/arXiv.\<id\> names the preprint with arXiv ID \<id\>, so it is the same identifier and is read as that arXiv ID; the DOI stays indexed as `doi:` too. Consequence: a preprint (arXiv DOI) and a published version (publisher DOI) with one arXiv ID have disjoint DOI sets, so J04 reports an `exact-conflicts/` group (`conflictNamespaces` `doi`), not a match. Two DBLP records with one arXiv ID likewise conflict in `dblp`. A value that looks like arXiv but fails core's rule is `invalid_identifier`. Side table: the works with an arXiv-type link (`ARXIV_LINK_WORKS_LOADED`, at most `hadoop.maxSideTableEntries`). |
| Mapper output | key `<identifier>\u0000<kind>\u0000<entity ID>` (kind WORK, MENTION or RESEARCHER); value core `IdentifierIndexEntry` JSON, validated before it is written |
| Combiner / partitioner | none / `NaturalKeyPartitioner` on the identifier (text before the first U+0000) |
| Reducer | one call per (identifier, kind, entity). One entry is written to `identifier-index/`. An identical extra copy is a duplicate (`rejects/duplicate_index_entry/`), a copy with a different identifier set is a conflict (`rejects/conflicting_index_entry/`) |
| Counters | `INPUT_RECORDS`, `ACCEPTED_RECORDS`, `INDEX_ENTRIES`, `DUPLICATE_RECORDS`, `CONFLICT_RECORDS`, `INVALID_IDENTIFIERS`, `SCHEMA_FAILURES`, `SKIPPED_DERIVED_IDENTIFIERS` (an `sc-` ID is not an external identifier); E1: `DBLPNAME_MENTION_KEYS`, `DBLPNAME_HOMEPAGE_KEYS`, `DBLPNAME_EXCLUDED_MENTION_NAMES`, `DBLPNAME_EXCLUDED_HOMEPAGE_NAMES`; E5: `ARXIV_KEYS_FROM_LINKS`, `ARXIV_KEYS_FROM_DOIS`; maxima from `_task-stats/`: `NON_PERSON_NAMES_LOADED`, `ARXIV_LINK_WORKS_LOADED` |
| Reject conditions | `schema_failure`, `invalid_identifier` (identifier in no known namespace, an unusable arXiv value or dblp name), `non_person_name`, `duplicate_index_entry`, `conflicting_index_entry` |
| Reducers / codec / idempotency | as J01 |
| Prefixes | in and out below `<hadoop prefix>`: `j01-dblp-extract/`, `j02-source-normalize/` in; `j03-exact-identifier-index/` out |
| Test fixture | J01 on the synthetic DBLP sample plus J02 on the three enrichment samples; hand-built entries |

### J04 ExactIdentifierJoinJob (`org.scholarchain.hadoop.ExactIdentifierJoinJob`)

| Item | Contract |
|---|---|
| Purpose | index entries to exact matches and exact conflicts |
| Input format | `TextInputFormat` over the J03 `identifier-index/` directory |
| Input key / value | `LongWritable` offset; `Text` one `IdentifierIndexEntry` (validated) |
| Mapper output | key `<identifier>\u0000<kind>\u0000<entity ID>`; value the entry |
| Combiner / partitioner / sort | none / `NaturalKeyPartitioner` on the identifier / secondary sort: `NaturalKeyGroupingComparator` groups by the identifier, the sort is the byte order of the whole key, so the entities of a group arrive in byte order of (kind, ID) and a copy of an entity is next to it |
| Reducer | all entities of one identifier. The first `maxBlockSize` distinct entities are held (the smallest, whatever the arrival order); each later one goes once to `oversize-groups/` and counts in `memberCount`. A copy of an entity, also of one beyond the cap, counts as `DUPLICATE_RECORDS` only: it is not a member and has no second oversize line. Fewer than two entities: not a match (`UNMATCHED_KEYS`). More than `maxBlockSize` entities (`OVERSIZE_BLOCKS`): never `exact-matches/`; `exact-truncated/` (`EXACT_TRUNCATED_GROUPS`), or `exact-conflicts/` when the listed members clash. Two listed members of one kind with disjoint, non-empty sets in another namespace: `exact-conflicts/` (for example two DBLP persons with one ORCID). Otherwise `exact-matches/`. A conflict is never merged (`ExactIdentifierGroup.isConflict`). See "J04 directories". |
| Output records | core `ExactIdentifierGroup` (identifier, namespace, members `(kind, ID)`, member count, truncated, source datasets, conflict namespaces, provenance) and `OversizeGroupMember`, validated before they are written |
| Counters | `INPUT_RECORDS`, `ACCEPTED_RECORDS`, `EXACT_MATCH_GROUPS`, `EXACT_CONFLICT_GROUPS`, `EXACT_TRUNCATED_GROUPS`, `CONFLICT_RECORDS`, `DUPLICATE_RECORDS`, `OVERSIZE_BLOCKS`, `UNMATCHED_KEYS`, `SCHEMA_FAILURES`; maximum from `_task-stats/`: `LARGEST_GROUP_SIZE` (the largest group, distinct entities) |
| Reject conditions | `schema_failure` (a line that is not a valid index entry, or a group that fails core's validator) |
| Reducers / codec / idempotency | as J01 |
| Prefixes | in: `<hadoop prefix>/j03-exact-identifier-index/`; out: `.../j04-exact-identifier-join/` |
| Test fixture | the J03 output of the samples; hand-built entries for conflicts and an oversize group |

### J05 BlockingKeyJob (`org.scholarchain.hadoop.BlockingKeyJob`)

J05 is a chain of MapReduce rounds. A re-key needs a new shuffle, so each round is one job; round `N`
writes `<base>/j05-blocking-key/snapshot=<s>/run=<r>/round=NN/`.

| Item | Contract |
|---|---|
| Purpose | records that J04 did not match exactly to bounded candidate blocks (researcher/mention blocking and work blocking) |
| Input format | round 0: `TextInputFormat` over J07's `mention-blocking-inputs/` (`MentionBlockMapper`) and `work-blocking-inputs/` (`WorkBlockMapper`); later rounds: `TextInputFormat` over the previous round's `pending/` (`PendingBlockMapper`) |
| Input key / value | `LongWritable` offset; `Text` one `MentionBlockingInput` or `WorkBlockingInput` (J07), or one `BlockEntry` |
| Inputs on the command line | `--mention-inputs`, `--work-inputs` (J07 output directories), `--venues` (J01/J02 `venues/`), and **`--j04-output <J04 output root>`** (P4-2). J05 reads `exact-matches/`, `exact-conflicts/`, `exact-truncated/` and `oversize-groups/` below the root itself (P4-22); the caller passes nothing else, so a conflict group cannot be forgotten. A root that has none of these directories collapses nothing. |
| Side tables | The mappers join the venue names (`scholarchain.j05.venues`, venue ID to name). The reducers read J04's groups (`scholarchain.j05.exactRoots`): for each mention and work, the complete groups that hold it, and the set of members of conflict and truncated groups. Mappers no longer exclude anything: every mention and work emits its own keys, so a member of an exact group meets other records under its own name variant. A table above `hadoop.maxSideTableEntries` (default 5,000,000) fails the task. |
| Exact-group collapse (P4-2, P4-21, P4-22) | The members of a block arrive in ID order. A member is *collapsed* when it is in a complete group (`exact-matches/`), every complete group that holds it already has a blocked member in this block (the first, which is the smallest, was blocked), and it is in no conflict group and no truncated group (listed or evicted to `oversize-groups/`). A collapsed member does not count toward `maxBlockSize`; the exact match already links it. **A collapse is final only in a block that ends within the cap (P4-21).** Mechanism: the reducer keeps the collapsed members in the same bounded buffer as the blocked ones, each marked as collapsed. The buffer holds at most `maxBlockSize` blocked and at most `maxBlockSize` collapsed members (at most 2 x `maxBlockSize` + 2 entries are buffered, whatever the size of the block). If the block ends with both counts within the cap, the collapsed members are dropped and counted. If either count passes the cap, the block *spills*: a collapse buffer that overflows is a spill like an oversize block (`OVERSIZE_BLOCKS`). On a spill the collapse is void: every member, the collapsed ones and every member that arrives afterwards, is re-keyed to the next finer level (or listed in `oversize-blocks/` at the last level, so an oversize block names every member, collapsed or not), and at the finer level the collapse is applied again from the start, with that block's own members. So a member that was only a collapse candidate in a block that spilled meets the other records of its finer block (the reviewer's example: with cap 2, m1 (group G), x, y, m2 (G), u with u and m2 sharing a year: the pair (u, m2) forms at the year level). `EXACT_GROUP_MEMBERS_COLLAPSED` counts only final drops, never a member that a spill re-keyed. The groups seen in one block are bounded by `maxSideTableEntries`; beyond it a group is not tracked (`EXACT_COLLAPSE_UNTRACKED_GROUPS`) and its later members are blocked. A group whose members have different name variants collapses only where they share a block. |
| Mapper output | key `<blocking key>\u0000<entity ID>` (the key of `BlockingKeys.ResearcherV1` or `WorkV1` at the member's level; one key per member, or several at the year, venue and coauthor levels); value `BlockEntry` JSON `{kind, level, member}`. A member with no key at level 0 is rejected as `missing_blocking_key` (`MISSING_KEY`). |
| Combiner | none |
| Partitioner | `NaturalKeyPartitioner` on the blocking key (the part before U+0000) |
| Sort and grouping | secondary sort: `NaturalKeyGroupingComparator` groups by the blocking key; the sort is the byte order of the whole key, so the members of a group arrive in ID order and copies of one member are adjacent |
| Reducer input / output | all members of one blocking key. One member: `SINGLETON_BLOCKS`. 2 to `maxBlockSize` members: one `BlockRecord` in `blocks/` (members in ID order). More than `maxBlockSize` members that are not collapsed, or more than `maxBlockSize` collapsed ones (`OVERSIZE_BLOCKS`): the group is never held, only a bounded buffer is kept (see the collapse row); every member, collapsed ones included, is re-keyed with `BlockingScheme.refine` to the next finer level that gives it a key (`pending/`, `REKEYED_MEMBERS`) or, with no finer key or at the last level, written to `oversize-blocks/` (`OVERSIZE_MEMBERS`, reason `no_finer_key` or `last_level_oversize`). Each oversize group has a record in `oversize-block-summaries/`, whose `blockSize` is the number of distinct members that arrived, collapsed ones included. The driver starts the next round while members were re-keyed, at most one round per key level (5 for researchers, 4 for works). |
| Output records | `BlockRecord` (each `BlockMember` carries `source`, the wire name of its record's source dataset; J06 uses it for the same-source skip, E2), `OversizeBlockMember`, `OversizeBlockSummary`, and the `BlockEntry` lines of `pending/` (Hadoop-local, schemaVersion 1, with provenance; a `BlockEntry` carries `schemaVersion` and the provenance of the J07 record it came from, with the J05 run ID and policy version, P4-13 item 11) |
| Counters | `INPUT_RECORDS`, `ACCEPTED_RECORDS`, `BLOCK_KEYS_EMITTED`, `BLOCKS_EMITTED`, `BLOCK_MEMBERS_EMITTED`, `SINGLETON_BLOCKS`, `DUPLICATE_MEMBERS`, `EXACT_GROUP_MEMBERS_COLLAPSED`, `EXACT_COLLAPSE_UNTRACKED_GROUPS`, `OVERSIZE_BLOCKS`, `REKEYED_BLOCKS`, `REKEYED_MEMBERS`, `OVERSIZE_MEMBERS`, `OVERSIZE_FINAL_BLOCKS`, `MISSING_KEY`, `MISSING_VENUE_NAME`, `SCHEMA_FAILURES`; the counter `EXACT_MATCHED_EXCLUDED` of the first version is gone. `EXACT_GROUP_MEMBERS_COLLAPSED` counts only final drops (a block that ended within the cap). Maxima from `_task-stats/`: `LARGEST_GROUP_SIZE` (any round; for a spilled block all arrived members, else the blocked members), `LARGEST_BLOCK_BEFORE_REKEY` (level 0), `LARGEST_BLOCK_AFTER_REKEY` (largest emitted block), `LARGEST_OVERSIZE_BLOCK` (the largest number of distinct members that arrived in a block that ended oversize at the last level or had members with no finer key, i.e. a block counted in `OVERSIZE_FINAL_BLOCKS` and listed in `oversize-blocks/`; 0 when every spilled block could be re-keyed, even if `OVERSIZE_BLOCKS` is not 0). `BlockingResult.counters` adds the rounds (maxima: the largest). |
| Block-size histograms (P4-28) | Two histograms in each round's `_task-stats/round=NN/job-summary.json` under `histograms` (and printed by the driver, and in `JobResult.histograms`; `BlockingResult.histograms` sums the rounds): `blockSizeArrived` (for each blocking key, the number of distinct members that reached it, collapsed ones included) and `blockSizeBlocked` (the members the block holds after the final collapse; for a spilled block the same as arrived). Buckets are powers of two, `1` to `16777216`, and `gt_16777216`, in increasing order, summed over the reducers. Each blocking key counts once, so in each round the bucket counts add up to `SINGLETON_BLOCKS` + `BLOCKS_EMITTED` + the records of `oversize-block-summaries/`. Phase 5 uses them with the candidate count to choose `maxBlockSize` (P4-28). |
| Reject conditions | `missing_blocking_key`, `schema_failure` |
| Expected reducers | `numReducers` per round |
| Prefixes | in: `<hadoop prefix>/j07-publication-team/`, `j01-dblp-extract/` and `j02-source-normalize/` (venues), `j04-exact-identifier-join/` (the root); out: `.../j05-blocking-key/round=NN/` |
| Compression | map output `DefaultCodec`, output gzip |
| Idempotency | run ID in the path; the output does not depend on the reducer count or the arrival order (a test compares two run IDs and two reducer counts) |
| Test fixture | `BlockingSpec`: 24 "Wei Wang" papers (one block of 24, `maxBlockSize` 5, split by the year level), 7 works titled "Editorial" (still oversize after the last level), 7 mentions of one author with no finer key, one author with no key; `ExactCollapseSpec`: J04's real output into J05, with a complete group whose members share a key (collapsed), the same group with one member under another name variant (blocked), the review-finding-2 conflict example, truncated groups, and the block cap; `CollapseSpillSpec`: the P4-21 cap-2 example (m1, x, y, m2, u), a collapse buffer that overflows and the last-level listing, the P4-22 member that is in a complete and a truncated group (listed e1, evicted e3), the block-size histograms, and the stale `_task-stats/` rows; `BlockSideTablesSpec`: the group table; `ExportSpec`: the samples with J04's root |

### J06 CandidateJoinJob (`org.scholarchain.hadoop.CandidateJoinJob`)

| Item | Contract |
|---|---|
| Purpose | blocks to `MatchCandidate` records with match features |
| Input format | `TextInputFormat` over the `round=*/blocks/` directories of J05 (`CandidateJoinJob.blockDirs`) |
| Input key / value | `LongWritable` offset; `Text` one `BlockRecord` |
| Join | the pairs inside a block: each member is prepared once with `MatchFeatures.prepare`, then `researcherFeatures` or `workFeatures` (feature version `f1`) give the features of each pair. A block has at most `maxBlockSize` members, so at most `maxBlockSize` * (`maxBlockSize` - 1) / 2 pairs. A block above the cap (not written by J05) is rejected as `oversize_block`. Two mentions of one work are not paired (`hadoop.skipSameWorkPairs`, default true; `--skip-same-work-pairs true|false` overrides it for one run): the authors of one work are distinct people. They are counted in `SAME_WORK_PAIRS_SKIPPED`. **Same-source skip (E2):** a pair whose two members come from the same source dataset is skipped before any feature is computed (`hadoop.skipSameSourcePairs`, default true; `--skip-same-source-pairs true|false` overrides it for one run). Within a source its own identifiers are authoritative (dblp names, OpenAlex author IDs, DOIs), so Phase 5 matches across sources only. The source of a member is `BlockMember.source`, the wire name of `provenance.sourceDataset` of the J07 input that J05 blocked; an empty value (a block written before Phase 5) is unknown and never skipped. The pairs are counted in `SAME_SOURCE_PAIRS_SKIPPED` and are not in `PAIRS_EXPANDED`. |
| Mapper output | key `<left ID>\u0000<right ID>` (canonical byte order, mention-mention or work-work); value `MatchCandidate` JSON (`candidateId = StableIds.matchCandidateId(left, right, blockingKey)`, the `f1.` features, the blocking key, provenance), validated by core |
| Combiner | none |
| Partitioner | `NaturalKeyPartitioner` on the left ID |
| Reducer | all candidates of one pair, one for each blocking key that put the two together. The one with the byte-order smallest blocking key is written to `candidates/`; the others are counted (`DUPLICATE_CANDIDATES`) and written to `rejects/duplicate_candidate/` |
| Counters | `INPUT_RECORDS`, `ACCEPTED_RECORDS`, `PAIRS_EXPANDED` (before de-duplication), `CANDIDATES_EMITTED`, `DUPLICATE_CANDIDATES`, `SAME_WORK_PAIRS_SKIPPED`, `SAME_SOURCE_PAIRS_SKIPPED`, `SELF_PAIRS_DROPPED`, `OVERSIZE_BLOCKS`, `SCHEMA_FAILURES` |
| Reject conditions | `schema_failure` (not a block, wrong member count, unknown kind, a candidate that fails core's validator), `oversize_block`, `duplicate_candidate` |
| Expected reducers | `numReducers` |
| Prefixes | in: `<hadoop prefix>/j05-blocking-key/.../round=NN/blocks/`; out: `.../j06-candidate-join/` |
| Compression / idempotency | as J01 |
| Test fixture | `BlockingSpec` (the year-bucket pairs of the Wei Wang block, the oracle counts the distinct pairs), hand-built bad blocks; `ExportSpec` |

### J07 PublicationTeamJob (`org.scholarchain.hadoop.PublicationTeamJob`)

| Item | Contract |
|---|---|
| Purpose | works and author mentions to publication teams, author-paper records and the blocking inputs of J05 |
| Input format | `TextInputFormat` over `works/` and `author-mentions/` (`WorkTeamMapper`, `MentionTeamMapper`) |
| Input key / value | `LongWritable` offset; `Text` one `WorkRecord` or `AuthorMention` |
| Mapper output | key work ID; value `W` or `M` followed by the JSON |
| Combiner / partitioner | none / `NaturalKeyPartitioner` |
| Reducer | all records of one work. One core `MentionTeam` per retained work in `publication-teams/` (also with no author), one core `AuthorPaperRecord` per mention in `author-papers/`, both validated. A team above `maxTeamSize` is written with `oversize = true` and counted. One `WorkBlockingInput` per work in `work-blocking-inputs/` and one `MentionBlockingInput` per mention in `mention-blocking-inputs/` (printed names of the other authors, cut to `maxTeamSize`; `COAUTHORS_TRUNCATED`). Mentions without a work: `rejects/orphan_mention/`. A team that lists the same normalized name more than once: one line in `rejects/repeated_author_in_team/` for each (work, normalized name), and the team record is kept whole (P4-8). The normalization is `Names.parse(...).canonicalWithSuffix` of `entityResolutionKeys`, so "Yoshua Bengio" and "Bengio, Yoshua" are one name and "Wei Wang 0001" and "Wei Wang 0002" are two; a name with no family part is not compared. The line is bounded: the detail names the normalized name, the count and the first 20 positions, the excerpt the distinct printed names, clipped to 400 characters. The J06 same-work skip is unchanged. |
| Counters | `INPUT_RECORDS`, `ACCEPTED_RECORDS`, `TEAMS_EMITTED`, `AUTHOR_PAPERS_EMITTED`, `WORKS_WITHOUT_AUTHORS`, `OVERSIZE_AUTHOR_TEAMS`, `REPEATED_AUTHOR_NAMES` (one for each reject line), `COAUTHORS_TRUNCATED`, `DUPLICATE_RECORDS`, `CONFLICT_RECORDS`, `SCHEMA_FAILURES`; maximum from `_task-stats/`: `LARGEST_TEAM_SIZE` |
| Reject conditions | `schema_failure`, `orphan_mention`, `duplicate_work`, `duplicate_mention`, `conflicting_work`, `conflicting_mention`, `repeated_author_in_team` |
| Expected reducers / codec / idempotency | as J01 |
| Prefixes | in: `<hadoop prefix>/j01-dblp-extract/`, `j02-source-normalize/`; out: `.../j07-publication-team/` |
| Test fixture | `src/test/resources/dblp/fixture_teams.xml` through J01 (teams of 0, 1, 2, 3, 4 with a repeated author, and 12 authors) |

### J08 CoauthorPairExpansionJob (`org.scholarchain.hadoop.CoauthorPairExpansionJob`)

| Item | Contract |
|---|---|
| Purpose | publication teams to unordered coauthor pair candidates |
| Input format | `TextInputFormat` over `publication-teams/` |
| Input key / value | `LongWritable` offset; `Text` one core `MentionTeam` (validated) |
| Pairs | n(n-1)/2 for a team of n, one per i < j in author order, endpoints are mention IDs ordered by core's `UndirectedPair.canonicalWithPositions` (byte order), each position kept with its mention, work ID, year and provenance. Every pair is validated with core's validator. A self-pair (equal mention IDs) is dropped by core's rule and counted in `SELF_PAIRS_DROPPED`. |
| Mapper output | key `<mention A>\u0000<mention B>\u0000<work ID>`; value `CoauthorPairCandidate` JSON. A team above `maxTeamSize` does not enter the shuffle: its pairs go to `oversize-pairs/` (all of them) and `OVERSIZE_TEAMS`, `OVERSIZE_PAIRS` count them. |
| Combiner / partitioner | none / `NaturalKeyPartitioner` (first mention of the key) |
| Reducer | one call per pair; writes `coauthor-pairs/`; extra identical copies are duplicates (`rejects/duplicate_pair/`), different copies conflicts (`rejects/conflicting_pair/`). Duplicates between different works are consolidated later, by Spark. |
| Largest team, largest expansion | the maxima `LARGEST_TEAM_SIZE` and `LARGEST_PAIR_EXPANSION` (from `_task-stats/`, not counters), and one `TeamStats` record per map task in `team-stats/`. Its source record ID is `team-stats:<input file name>@<split start>`: it names the input and is the same in every run. |
| Counters | `INPUT_RECORDS`, `ACCEPTED_RECORDS`, `EMITTED_PAIRS`, `OVERSIZE_TEAMS`, `OVERSIZE_PAIRS`, `SELF_PAIRS_DROPPED`, `DUPLICATE_RECORDS`, `CONFLICT_RECORDS`, `SCHEMA_FAILURES`; maxima from `_task-stats/`: `LARGEST_TEAM_SIZE`, `LARGEST_PAIR_EXPANSION` |
| Reject conditions | `schema_failure`, `duplicate_pair`, `conflicting_pair` |
| Expected reducers / codec / idempotency | as J01 |
| Prefixes | in: `<hadoop prefix>/j07-publication-team/`; out: `.../j08-coauthor-pair-expansion/` |
| Test fixture | the J07 output of `fixture_teams.xml`; a second run with `maxTeamSize = 3` executes the oversize paths |

### J09 GraphCandidateExportJob (`org.scholarchain.hadoop.GraphCandidateExportJob`)

| Item | Contract |
|---|---|
| Purpose | the outputs of J01 to J08, and optionally match decisions, to partitioned Spark-ready datasets in core's JSON-lines wire format |
| Input format | `TextInputFormat` over the dataset directories; the dataset of a split is the one whose input directory (`scholarchain.j09.input.<dataset>`, comma-separated, qualified) contains the split's file |
| Input key / value | `LongWritable` offset; `Text` one core record, validated with its core validator (`Wire.read`) |
| Datasets (input directory -> output directory, record) | `works` (J01/J02 `works/`, `WorkRecord`), `author-mentions` (`AuthorMention`), `researchers` (`CanonicalResearcher`), `venues` (`Venue`), `topics` (`Topic`), `institutions` (`Institution`), `work-topic-links` (`WorkTopicLink`), `affiliation-links` (`AffiliationLink`), `work-links` (`WorkLink`), `mention-teams` (J07 `publication-teams/`, `MentionTeam`), `author-papers` (`AuthorPaperRecord`), `coauthor-pair-candidates` (J08 `coauthor-pairs/`, `CoauthorPairCandidate`), `coauthor-pair-candidates-oversize` (J08 `oversize-pairs/`, kept apart), `exact-identifier-groups` (J04 `exact-matches/`: complete groups, the only must-link evidence), `exact-identifier-conflicts` (J04 `exact-conflicts/`), `exact-identifier-truncated` (J04 `exact-truncated/`: unresolved, never a merge), `exact-identifier-oversize-members` (J04 `oversize-groups/`), `match-candidates` (J06 `candidates/`, `MatchCandidate`), `match-decisions` (optional, `MatchDecision`) |
| Mapper output | key `<natural key>\u0000<dataset>` (the natural key is the record's ID, or its parts joined with U+0001; for venues, topics, institutions and researchers it includes the source dataset, so two sources that describe one entity both stay); value `<output directory>\u0000<line>` |
| Combiner | none |
| Partitioner | `NaturalKeyPartitioner` on the natural key: every dataset is hash-partitioned over all reducers |
| Reducer input / output | all copies of one record. Written once to `<dataset>[/partition_year=<year>]/part-r-NNNNN.gz`. Identical extra copies go to `rejects/duplicate_export_record/`, differing copies (a conflict) to `rejects/conflicting_export_record/` with the byte-larger line kept. |
| Partitioning (H6, H7) | Hash of the natural key into `numReducers` gzip parts per dataset. In addition `works`, `mention-teams`, `author-papers`, `coauthor-pair-candidates` and `coauthor-pair-candidates-oversize` are partitioned by year in Hive style: `partition_year=2019`, so Spark prunes by time window. The partition column is `partition_year` so it does not clash with the `year` field in the records. A record with no year goes to `partition_year=__HIVE_DEFAULT_PARTITION__`, which Spark reads as null. Spark reads each dataset with an explicit schema from core's records. |
| Match decisions | None exist before Phase 5. The input is optional (`--match-decisions`) and the job works without it. `_export-manifest.json` (hidden from Spark's listing by the underscore) lists every dataset, its directory, partitioning, record count, input directories, and whether decisions were included. |
| Counters | `INPUT_RECORDS`, `ACCEPTED_RECORDS`, `REJECTED_RECORDS`, `SCHEMA_FAILURES`, `DUPLICATE_RECORDS`, `CONFLICT_RECORDS`, and `EXPORTED_<DATASET>` for each dataset (for example `EXPORTED_WORKS`, `EXPORTED_COAUTHOR_PAIR_CANDIDATES`, `EXPORTED_MATCH_CANDIDATES`) |
| Reject conditions | `schema_failure` (a line that fails its core validator), `unknown_dataset`, `duplicate_export_record`, `conflicting_export_record` |
| Expected reducers | `numReducers` |
| Prefixes | in: `<hadoop prefix>/j01-dblp-extract/` ... `j08-coauthor-pair-expansion/`; out: `.../j09-graph-candidate-export/<dataset>/` (Spark input) |
| Compression / idempotency | gzip; run ID in the path; two runs give equal sorted records |
| Test fixture | `ExportSpec`: the chain J01 to J09 on the real and synthetic DBLP samples plus the OpenAlex, Crossref and ORCID samples, a hand-built decisions file with a duplicate and a malformed line |

## Running

### Locally (the whole chain)

```text
bash modules/hadoop/scripts/run-local-chain.sh LABEL RUNHEX64 [MAXTEAM [MAXBLOCK [REDUCERS]]]
```

`modules/hadoop/scripts/run-local-chain.sh` is the driver for the whole chain J01 to J09 on the repository
samples. It runs the nine jobs one after the other, passes the manifest snapshot labels (one per J01 input)
and J04's output root to J05, and writes below `modules/hadoop/target/local-chain/run-LABEL/`. `RUNHEX64` is
64 hex digits (the run ID is `sc-run:v1:RUNHEX64`); the same input with another `RUNHEX64` must give a
logically equal result (`RunCompare`). Put Hadoop generic options in the environment variable
`HADOOP_GENERIC_OPTS`, for example `HADOOP_GENERIC_OPTS="-D mapreduce.job.counters.max=200"`. The script
submits nothing to AWS and uses no network.

### Locally (the DBLP-only tier chain)

```text
bash modules/hadoop/scripts/run-tier-chain.sh LABEL RUNHEX64 TIERFILE [MAXTEAM [MAXBLOCK [REDUCERS]]]
```

`modules/hadoop/scripts/run-tier-chain.sh` is the second driver (P4-26 item 6, amending P4-12): the DBLP-only
chain for a tier file (`datasets/raw/dblp/2026-11-01/subsets/tier-*/dblp-tier-*.xml.bz2`), for real-scale
smoke runs. It runs J01, J03, J04, J07, J08, J05, J06 and J09 (no J02) as one `sbt` command per job, prints
the wall seconds of each job, and writes below `modules/hadoop/target/tier-chain/run-LABEL/`. Like the local
chain it passes the manifest label of its input (`dblp.xml.2026-11-01`, the dump and the tiers cut from it) and
J04's output root to J05 (`--j04-output`), and uses `REDUCERS` (default 2). `SnapshotLabelsSpec` checks the
labels on the command lines of both drivers against the manifest, and that both pass `--j04-output`.
It submits nothing to AWS and uses no network.

### Locally (tier-main plus the fetched enrichment, phase 5)

```text
bash modules/hadoop/scripts/run-tier-main-chain.sh LABEL RUNHEX64 [MAXTEAM [MAXBLOCK [REDUCERS]]]
```

`modules/hadoop/scripts/run-tier-main-chain.sh` runs the full chain J01 to J09 on DBLP tier-main plus the three
fetched sources, each with its E4 label: `openalex-api.tier-main.v1`, `crossref-api.tier-main.v1` and
`orcid-public-api-v3.0.tier-main.v1` (DBLP keeps `dblp.xml.2026-11-01`). The inputs are fixed paths below
`datasets/raw/` (the tier-main bz2 file and `works.jsonl.gz`, `works.jsonl.gz`, `records.jsonl.gz` of the
three fetched labels, multi-member gzip); the script exits 2 when one is missing. Environment:
`CEILING_SECONDS` (default 14400) is the wall-time ceiling for the whole chain, each job gets what is left
and the script exits 3 when it is used up; `SKIP_SAME_SOURCE_PAIRS=true|false` overrides
`hadoop.skipSameSourcePairs` for J06. It writes below `modules/hadoop/target/tier-main-chain/run-LABEL/` and
prints the wall seconds of each job. `SnapshotLabelsSpec` checks its labels against the manifest. Run it in
the background. It submits nothing to AWS and uses no network.

### Locally (one job)

Hadoop is a `Provided` dependency, so it is not on the runtime classpath of `hadoop/runMain`, which fails
with `NoClassDefFoundError`. The form that works runs the class from the test classpath, which includes
the provided libraries:

```text
sbt "hadoop/Test/runMain org.scholarchain.hadoop.DblpExtractJob -D mapreduce.job.counters.max=200 \
  --input <file> --input-snapshots <label> --snapshot <s> --run-id <sc-run:v1:...> --output-base <dir>"
```

Generic options (`-D name=value`) go first; the job's own options follow. Exit code: 0 when the job
succeeded, 1 when it failed, 2 when its options or inputs are refused (a missing snapshot label, for
example). The output lists every counter, then `max NAME = value` for the job maxima.

Options of every job: `--snapshot` (the run's snapshot: it names the output directory and is the
provenance snapshot of the records that J03 to J09 derive), `--run-id`, `--output-base`, and
`--max-team-size`, `--max-block-size`, `--reducers`, which override the configuration for a bounded local
run. Each job's own options are in its `main`: J01 `--input`, `--input-snapshots` (one label per input), `--dtd`,
`--record-types`; J02 `--openalex`, `--crossref`, `--orcid` and `--snapshot-openalex`,
`--snapshot-crossref`, `--snapshot-orcid`; J03 `--works`, `--mentions`, `--researchers`,
`--non-person-homepages`, `--work-links`; J04 `--index`;
J05 `--mention-inputs`, `--work-inputs`, `--venues`, `--j04-output` (J04's output root); J06
`--j05-output`, `--skip-same-work-pairs`, `--skip-same-source-pairs`; J07 `--works`, `--mentions`; J08 `--teams`; J09 `--j01`,
`--j02`, `--j04`, `--j06`, `--j07`, `--j08`, `--match-decisions`.

### EMR

`sbt packageJobs` builds the assembly jar for EMR (Hadoop is `Provided`). EMR runs it with
`hadoop jar <jar> org.scholarchain.hadoop.<Job> <generic options> <job options>`, with the same options as
above (H8). No agent submits EMR steps; the human runs the approved command.

## Configuration keys

All come from core's `hadoop` section (`scholarchain-defaults.conf`); the environment variable overrides
the value, and a job's `-D <job key>=<value>` overrides both for one run. The jobs read them through
`HadoopSettings`. Nothing is written in the code as a threshold.

| Core key | Default | Environment variable | Job key (for `-D`) | Used by |
|---|---|---|---|---|
| `hadoop.maxTeamSize` | 50 | `SCHOLARCHAIN_HADOOP_MAX_TEAM_SIZE` | `scholarchain.hadoop.maxTeamSize` | J07, J08 |
| `hadoop.maxBlockSize` | 1000 | `SCHOLARCHAIN_HADOOP_MAX_BLOCK_SIZE` | `scholarchain.hadoop.maxBlockSize` | J04, J05, J06 |
| `hadoop.numReducers` | 2 | `SCHOLARCHAIN_HADOOP_NUM_REDUCERS` | `scholarchain.hadoop.numReducers` | all |
| `hadoop.outputBase` | none | `SCHOLARCHAIN_HADOOP_OUTPUT_BASE` | `scholarchain.hadoop.outputBase` | all (`--output-base` overrides) |
| `hadoop.dblpMaxRecordBytes` | 16777216 | `SCHOLARCHAIN_HADOOP_DBLP_MAX_RECORD_BYTES` | `scholarchain.dblp.input.maxRecordBytes` | J01 input format |
| `hadoop.dblpMaxMarkupBytes` | 65536 | `SCHOLARCHAIN_HADOOP_DBLP_MAX_MARKUP_BYTES` | `scholarchain.dblp.input.maxMarkupBytes` | J01 input format |
| `hadoop.dblpLookBehindBytes` | 262144 | `SCHOLARCHAIN_HADOOP_DBLP_LOOK_BEHIND_BYTES` | `scholarchain.dblp.input.lookBehindBytes` | J01 input format |
| `hadoop.maxSideTableEntries` | 5000000 | `SCHOLARCHAIN_HADOOP_MAX_SIDE_TABLE_ENTRIES` | `scholarchain.j05.maxSideTableEntries` | J05 tables |
| `hadoop.skipSameWorkPairs` | true | `SCHOLARCHAIN_HADOOP_SKIP_SAME_WORK_PAIRS` | `scholarchain.j06.skipSameWorkPairs` | J06 |
| `hadoop.skipSameSourcePairs` | true | `SCHOLARCHAIN_HADOOP_SKIP_SAME_SOURCE_PAIRS` | `scholarchain.j06.skipSameSourcePairs` | J06 (E2) |

`hadoop.dblpLookBehindBytes` must be greater than `hadoop.dblpMaxMarkupBytes` (core's `ConfigLoader.validate`
rule, P4-26 8b; the default look-behind 262144 is 4 times the default markup limit). `HadoopSettings.fromEnv`
reads only the `hadoop` section, so it applies the same `hadoop` rules with the same messages instead of
calling `validate`, which needs the storage, LLM and embedding keys too; `UnitSpec` tests the rule on both.

The blocking-key parameters (`KeyParams.V1`) are part of the versioned key definition `k1` of
`entityResolutionKeys`; changing them means a new key version, like the normalization versions (P4-10).

## Snapshot labels

Every record carries the manifest label of its input in `provenance.snapshot`, verbatim from
`datasets/dataset-manifest.yaml`. A test (`SnapshotLabelsSpec`) reads the manifest as text and checks that
every label used here appears in it, and that the labels on the **command lines** of `run-local-chain.sh` and
`run-tier-chain.sh` (the `--input-snapshots` and `--snapshot-<source>` values, and the run's snapshot; not the
comment header) are exactly the expected ones and have the shape of a manifest label. The test fails when one
of them is changed, for example to `openalex.sample.2026-11-11`.

| Input | Label |
|---|---|
| the DBLP dump and the tiers cut from it | `dblp.xml.2026-11-01` |
| `datasets/samples/dblp/dblp_real_sample.xml` | `dblp-real-sample.2026-11-11` |
| `datasets/samples/dblp/dblp_synthetic_sample.xml` | `dblp-synthetic-sample.2026-11-11` |
| OpenAlex sample | `openalex-api.2026-11-11` |
| Crossref sample | `crossref-api.2026-11-11` |
| ORCID sample | `orcid-public-api-v3.0.2026-11-11` |

The tier-main enrichment (phase 5, decision E4) has three more labels, used by `run-tier-main-chain.sh` and
in the manifest: `openalex-api.tier-main.v1`, `crossref-api.tier-main.v1`,
`orcid-public-api-v3.0.tier-main.v1`.

J01 takes one label for each `--input` (`--input-snapshots`); with more than one input, every input needs its
own label, and one label or `--snapshot-dblp` is refused (P4-23). J02 takes one for each source
(`--snapshot-openalex`, `--snapshot-crossref`, `--snapshot-orcid`). A run with a missing label is refused;
the run's `--snapshot` is never used in its place. The run's snapshot only names the output directories
and stamps the records that J03 to J09 derive; the local chain uses `dblp.xml.2026-11-01` for it.

## DTD resource

`src/main/resources/dblp/dblp-2023-06-28.dtd` is the dblp DTD (CC0), supplied with the job and never
fetched. It is a byte-identical copy of the pinned original, sha256
`03ec35cb34a4227572a0e89da407b06b6e44a6cc23e19cabc3b49b702a5f897d` (13,134 bytes; the pinned file is in the
gitignored `datasets/raw/dblp/2026-11-01/` and is never modified). `DblpParserSpec` asserts that the
resource's sha256 equals the value that the manifest records for the DTD, and, when the pinned file is
present, that the bytes are equal (P4-14). The earlier copy lacked the trailing white space of 28 lines
(sha256 `e7f065ac...`). Only the entity declarations are used.

## Known limits

- A bzip2 split has no look-behind. A block boundary that falls inside a comment, declaration or CDATA
  section can read a record-like text in it as a record. DBLP dumps have no such markup inside records.
  Uncompressed splits are exact for markup up to `maxMarkupBytes`.
- Per-task maxima are rows in `_task-stats/`, not counters (P4-11), so the number of counters does not
  grow with the number of tasks. The statistics directory is a sibling of the job output directory: a
  copy of the output directory alone loses the rows (the maxima are also in the driver's printed report
  and in `job-summary.json`).
- J05 loads the venue names (mappers) and J04's groups (reducers) into memory. Each table has a cap
  (`hadoop.maxSideTableEntries`) and the task fails above it. Above that scale the join needs a
  reduce-side step. The collapse of exact-group members works inside one block: members of a group that
  share no block key are all blocked (the volume saving applies only where they share a key). A collapse
  is void in a block that spills (P4-21): its members are re-keyed with the rest, so the saving applies
  only to blocks that end within the cap.
- A truncated or conflict group never collapses (P4-22): the members it lists and the members J04 evicted
  to `oversize-groups/` all reach blocking, also when they are in a complete group as well. They are
  unresolved for Phase 5, which uses only `exact-matches/` as must-link evidence.
- J01 writes the `SourceRecordDetails` of every record without validating them with core's validator, so a
  record with a blank `rel:*` field is kept in `source-record-details/` as it is. J09 does not export
  `source-record-details/` or `non-person-homepages/`.
- J06 computes the features of all pairs of a block in the mapper. The cost is bounded by
  `maxBlockSize`^2 / 2 pairs per block. Pairs that occur under several keys are computed once per key.
- A block that is still oversize at the last level, and a member with no finer key, are written to
  `oversize-blocks/` and are not compared. That is the policy for common-name and common-title blocks;
  Phase 5 decides what to do with them.
- Year, venue, coauthor and affiliation levels split a block, so two records of one person in different
  year buckets are only compared when an earlier level held them together (recall trade-off, see the
  `entityResolutionKeys` README).

## Notes on the data

- The synthetic DBLP sample (`GarciaB20`) uses `&times;`, which the pinned DTD declares (P4-14 replaced
  an undeclared `&mdash;`), so all 11 records parse. The reject example for an undeclared entity is the
  labelled test fixture `src/test/resources/dblp/fixture_undeclared_entity.xml`, which J01 rejects as
  `malformed_xml`. The DOCTYPE name is ignored because the DTD is a job resource.
- Editors are not authors: `proceedings` and `book` editors are counted
  (`EDITOR_ELEMENTS_NOT_EMITTED`) and kept in `source-record-details/`, not emitted as mentions.
- `normalizedName` of a mention is core's `Hashing.normalizeKey` of the name as printed. The richer
  name normalization of `entityResolutionKeys` is applied in J05 and J06.
