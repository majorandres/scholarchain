# Phase 04 — raw ingestion and Hadoop MapReduce

Work order: the course specification's Phase 4 text and "Detailed Hadoop requirements" (upstream 0x1DOCD00D/ScholarChain at a139f4a), quoted verbatim below, followed by the ScholarChain decisions. Where the decisions refine the spec text, the decisions take precedence. Phase 3's decisions (docs/agent-runs/phase-03/decisions.md) still apply.

```text
Use the hadoop-engineer agent to implement the ScholarChain Hadoop MapReduce pipeline.

Required jobs:

1. DBLP record extraction
- Read complete DBLP publication records without splitting an XML record across mappers.
- Support the selected DBLP record types present in the chosen snapshot.
- Extract DBLP key, title, author sequence, year, venue fields, ee links, URLs, and record type.
- Emit valid normalized WorkRecord and AuthorMention records.

2. External source normalization
- Implement one normalizer per selected dataset.
- Map source fields into shared contracts without losing source-specific IDs.
- Preserve author identifiers, affiliations, topic identifiers, abstracts, and work identifiers when available.
- Write malformed and unsupported records to versioned reject outputs.

3. Exact identifier extraction and join preparation
- Normalize DOI, arXiv, ORCID, OpenAlex, Semantic Scholar, and other selected identifiers.
- Emit exact-identifier keys and duplicate or conflict counters.

4. Researcher and work blocking
- Emit bounded candidate blocks using normalized names, initials, coauthor context, title, year, venue, affiliation, and source.
- Prevent pathological common-name or title blocks from overwhelming reducers.

5. Candidate feature construction
- Join records within blocks.
- Compute deterministic match features.
- Emit MatchCandidate records rather than final guesses hidden inside logs.

6. Publication team extraction
- Emit one publication-team record containing the ordered author mentions for every retained work.
- Emit author-paper records keyed by author mention and work ID.
- Emit candidate unordered coauthor pairs for every paper with at least two authors.
- A paper with n authors generates n * (n - 1) / 2 candidate pairs before duplicates are consolidated.
- Preserve work ID, year, author position, and source provenance on every pair record.
- Count and report unusually large author teams because they can create quadratic pair expansion.

7. Graph export preparation
- Emit partitioned work, author-mention, team, pair-candidate, topic, institution, and other selected enrichment files for Spark.

Required operational behavior:
- Hadoop counters for input, accepted, rejected, duplicate, conflict, oversize block, oversize author team, emitted pair, missing key, and schema failure records.
- Explicit partition strategy.
- Idempotent output paths containing run ID and dataset snapshot.
- No mutable shared state across map or reduce tasks.
- Compression for intermediate outputs.
- Deterministic outputs for deterministic inputs.
- Unit tests for parsers, pair generation, normalization, and key functions.
- Mini-cluster or local integration tests for representative jobs.
- A bounded EMR smoke-run script owned by the infrastructure workflow, not by this agent.

Run sbt check and the local bounded pipeline.
Report job graph, mapper and reducer key-value contracts, partition counts, counters, rejected records, output paths, maximum observed team size, largest pair expansion, and the largest observed blocking group.
```

Required Hadoop data flow:

```text
DBLP XML --------------------> DBLP parser --------------------------+
                                                                    |
OpenAlex/ORCID/etc. ---------> source normalizers ------------------+--> identity-link inputs
                                                                    |
publication teams -----------> author-paper and pair expansion -----+--> coauthor pair candidates
                                                                    |
all normalized records ------> blocking-key mappers ----------------+--> candidate identity groups
                                                                    |
all prepared records -----------------------------------------------+--> S3 curated MapReduce output
```

Detailed Hadoop requirements:

```text
For each job, document:
- Input format.
- Input key and value.
- Mapper output key and value.
- Combiner behavior when used.
- Partitioner behavior.
- Reducer input and output.
- Counter names.
- Reject conditions.
- Expected number of reducers.
- S3 input and output prefixes.
- Compression codec.
- Idempotency rule.
- Test fixture.

J01 DblpExtractJob            DBLP XML -> normalized DBLP WorkRecord
J02 SourceNormalizeJob        OpenAlex/Crossref/OpenCitations/arXiv/S2/PWC -> normalized source records
J03 ExactIdentifierIndexJob   normalized records -> DOI, arXiv, ORCID, OpenAlex, and S2 keyed indexes
J04 ExactIdentifierJoinJob    keyed indexes -> exact matches and exact conflicts
J05 BlockingKeyJob            unmatched records -> bounded title, author, year, venue, and coauthor blocks
J06 CandidateJoinJob          blocks -> MatchCandidate feature records
J07 PublicationTeamJob        normalized DBLP works -> author-paper records and publication-team records
J08 CoauthorPairExpansionJob  publication teams -> unordered coauthor pair candidates with work and year provenance
J09 GraphCandidateExportJob   normalized records, match decisions, authorship, and pair candidates -> Spark-ready collaboration inputs

The DBLP XML reader must not assume that arbitrary byte splits align with publication elements. Students may implement or adapt an XML input format that synchronizes on complete top-level records. The parser must be tested against entity declarations, multiline titles, Unicode, missing optional fields, repeated authors, and records near split boundaries.

A giant reducer group is a correctness and availability risk. The blocking design must include maximum block size, fallback keys, counters, and a policy for oversize groups. Simply allocating a larger reducer is not a strategy.
```

Gate (spec): at least two real MapReduce jobs execute, not local collection operations disguised as MapReduce; the DBLP parser handles record boundaries correctly; pair generation passes hand-checkable papers with 1, 2, 3 and larger author lists; counters and reject outputs are visible; repeated runs with the same input produce equivalent logical output; sample results contain provenance; the test engineer adds adversarial XML, Unicode, missing-field, duplicate-ID, common-name and giant-team cases; the code reviewer returns APPROVE.

## The pinned DBLP release (human download, Phase 3 decision P3-19)
Local path, gitignored: `datasets/raw/dblp/2026-11-01/`.

| File | Bytes | sha256 |
|---|---|---|
| dblp-2026-11-01.xml.gz | 1,116,142,729 | 0376ad019b216553faff0a14e1757b2d4c7a3b84c1beacf0511ef83695211b18 |
| dblp-2023-06-28.dtd | 13,134 | 03ec35cb34a4227572a0e89da407b06b6e44a6cc23e19cabc3b49b702a5f897d |

- The XML declares `encoding="ISO-8859-1"` and `<!DOCTYPE dblp SYSTEM "dblp-2023-06-28.dtd">`. Records put `mdate` before `key`. Characters outside Latin-1 appear as entities defined in the DTD.
- Both MD5s match the DROPS pages cited in P3-19. Source: https://drops.dagstuhl.de/entities/artifact/10.4230/dblp.xml.2026-11-01. The DTD is DOI 10.4230/dblp.xml.dtd.2023-06-28.
- No agent downloads, moves, modifies or uploads these files. Agents read them only through dataset-engineer's scripts.

## Execution: four waves in one session
The orchestrator runs the waves in order. Inside a wave, it delegates the listed agents in parallel; their paths do not overlap. A later-wave agent that finds a defect from an earlier wave returns BLOCKED-ON the owner, and the orchestrator routes the repair before continuing. Every agent changes files only with Write or Edit, and reports any shell write as a deviation.

### Wave 0 (parallel): prerequisites
- **domain-engineer** (modules/core/**):
  - F1 (P3-20): the CoauthorEdge, GraphEdge, EvidenceItem and RunManifest validators report a U+001F field as a validation problem instead of throwing. Add one test for each validator.
  - H10: make sure a core record can carry a DBLP person (homepage) record: the homepage key as a `dblp:homepages/…` researcher ID, the name variants including dblp's four-digit disambiguation suffix, the ORCID when present, and provenance. Reuse an existing record if one fits (for example CanonicalResearcher). Otherwise add one, with a schema version, a frozen wire example and a contract test.
  - Report which record carries it, so hadoop-engineer can use it.
- **dataset-engineer** (datasets/**):
  - P3-20: update the manifest's DBLP entry with the facts above. The DTD is obtained; cite the checksums against the DROPS pages, and mark them MEASURED where you recompute them.
  - D-real: add `datasets/samples/dblp/dblp_real_sample.xml`, a small set of real records (at most 60) copied byte-for-byte from the pinned dump. Keep the dump's XML declaration and DOCTYPE, so it is a valid DBLP document. Cover every record type present in the dump, including `www` homepage records, an author with an `orcid` attribute, a disambiguated author name (`… 0001`), entities, a multiline title and a record with missing optional fields. Keep the synthetic file for the edge cases that real data does not cover. Update the checksums and the validation.
  - D-split: write `datasets/scripts/make_dblp_subsets.py`.
    - It streams the pinned `.xml.gz` once, without decompressing it to disk.
    - It applies a subset rule from a small committed config file, `datasets/subsets/rule.yaml`: record types, year range, venue list and nested tiers.
    - It writes each tier as a valid DBLP XML document, with the same declaration and DOCTYPE, and with records copied byte-for-byte. Output goes to `datasets/raw/dblp/2026-11-01/subsets/<tier>/dblp-<tier>.xml.bz2`; bzip2 is splittable in Hadoop.
    - It refuses to run unless the input sha256 matches the table above.
    - It prints the counts per tier (works, distinct author names, and the sum of n(n-1)/2 for teams up to the team cap).
    - Test it on the real sample.
    - Do **not** cut the real tiers yet. The venue list needs human approval (P3-8).
  - D-venues: write and run `datasets/scripts/count_dblp_venues.py`, a single streaming pass over the pinned dump.
    - Count works per venue (the `conf/<x>/` or `journals/<x>/` key prefix), year and record type, for 2010–2024. Write the full table under the gitignored raw folder.
    - Commit `datasets/subsets/venue-proposal.md` with two or three coherent venue-set options, for example databases and data mining, or ML and AI.
    - For each option, give the measured works for the nested year-range tiers (for example 2023–2024, 2020–2024 and 2015–2024), the distinct author names, and the estimated coauthor pairs. Each option must reach about 25k, about 100k and at least 400k works, with the pair estimate shown against the instructor's approved scale (a graph below 1M edges is acceptable if the counts are reported).
    - This pass reads the full 1.1 GB dump. It may run for minutes, and it is the only full-dump read in this phase.
  - Run every Python script as `python3 -B datasets/scripts/<script>.py`.

### Wave 1 (parallel, after wave 0 passes `sbt check` and the manifest validation)
- **hadoop-engineer** (modules/hadoop/**): J01, J02, J03, J04, J07 and J08, under the decisions below.
- **entity-resolution-engineer**, delegated order for modules/entity-resolution/keys/** only:
  - pure normalization functions for Unicode, punctuation, whitespace, title markup, initials, name order and the dblp four-digit disambiguation suffix;
  - blocking-key functions with fallback keys;
  - deterministic match-feature functions;
  - unit tests for all of them.
  The module stays dependency-free. DOI and ORCID normalization stay in core (StableIds), in one place: do not duplicate them. No scoring policy, thresholds, LLM or I/O; those belong to Phase 5.

### Wave 2 (parallel, after wave 1 passes `sbt check`)
- **hadoop-engineer:** J05 BlockingKeyJob and J06 CandidateJoinJob, calling the entityResolutionKeys functions, then J09 GraphCandidateExportJob.
- **test-engineer** (tests/**): adversarial tests against the wave 1 jobs: malformed XML, Unicode and entities, missing fields, duplicate IDs, common names, giant teams, and a record that straddles a split boundary at every byte offset of a small file.

### Wave 3: local pipeline, then review
- hadoop-engineer runs the local bounded pipeline J01 to J09 on the repository samples (real and synthetic DBLP, plus the three enrichments) twice, with the same input and two run IDs, and shows that the outputs are logically equivalent.
- The orchestrator then runs the code-reviewer follow-up below.

## Decisions
- **H1. Runtime match.** The jobs use Hadoop's Java MapReduce API from Scala 3, with Hadoop 3.4.2 `Provided` to match EMR 7.14.0. The assembly jar includes the Scala 3 library. There is no Spark code in this module. Local runs use the LocalJobRunner or a mini-cluster, started through sbt (`sbt "hadoop/runMain …"` or tests).
- **H2. DBLP input format.**
  - A custom InputFormat and RecordReader that synchronize on complete top-level record elements (article, inproceedings, proceedings, book, incollection, phdthesis, mastersthesis, www, person and data, which are the DTD's full list) across split boundaries.
  - Decode as ISO-8859-1, per the XML declaration. Resolve entities from the DTD, which is supplied as a job resource or file and never fetched at runtime.
  - Read `.xml`, `.xml.bz2` (splittable) and `.xml.gz` (one split, for tests only).
  - Tests cover a record crossing a split boundary, entity declarations, multiline titles, Unicode, missing optional fields, repeated authors and every selected record type.
- **H3. Subsets are cut before Hadoop (replaces the earlier "subset inside J01").** A single `.gz` cannot be split across mappers, so dataset-engineer's make_dblp_subsets.py writes one bzip2 XML file per tier (D-split), and J01 parses whatever tier it is given. Each scalability experiment then runs the whole chain on its tier.
- **H4. Pair expansion.** For a paper with n ≥ 2 authors, emit exactly n(n-1)/2 canonically ordered pairs, using core's pair rule, with the work ID, year, author positions and provenance. Hand-checked fixtures cover 1, 2, 3 and 10 or more authors.
- **H5. Giant teams and blocks.** The maximum team size and the maximum block size are configuration values (core's HOCON), never constants.
  - A paper above the team cap still produces its publication-team record. Its pair expansion goes to a versioned oversize output and increments a counter; it is never silently dropped.
  - Oversize blocks are re-keyed with the fallback keys. A block that is still oversize goes to a versioned oversize output.
  - Report the largest team, the largest pair expansion and the largest block.
  - Run one fixture with deliberately low caps, so that the oversize paths actually execute.
- **H6. Outputs.**
  - Paths: `<base>/<job>/snapshot=<snapshot>/run=<runId>/`. The base comes from configuration; locally it is a gitignored directory under target/ or `/tmp`.
  - Format: JSON lines (core's uPickle wire format), one gzip-compressed part file per reducer. Spark reads these with explicit schemas.
  - Map output compression uses a pure-Java codec (DefaultCodec), so no native library is needed.
  - Rejects go to `rejects/<reason>/`.
  - Reruns with the same input produce logically equivalent output, and a test checks this by comparing sorted records, ignoring run IDs.
- **H7. Contract documentation.** For every job, document everything the "Detailed Hadoop requirements" list asks for, in modules/hadoop/README.md. An S3 prefix is a configuration key, never a literal bucket.
- **H8. EMR.** The bounded EMR smoke-run script belongs to infra-engineer (Phase 12/13). This phase's gate is the local bounded run. Record the EMR run as a pending gate item, not as a failure.
- **H9. Build changes inside this phase.** If a job needs a build change, such as Test-scope Hadoop runtime or mini-cluster jars, `fork := true`, or `--add-opens` javaOptions for Hadoop on Java 17, the agent returns BLOCKED-ON build-engineer.
  - The orchestrator delegates exactly that change to build-engineer. Any new library is pinned in project/Dependencies.scala at the latest stable version on Maven Central, shown from the Maven Central listing.
  - No other build change. Each one is recorded in the reports.
- **H10. DBLP person records.**
  - J01 also emits the `www` homepage records (key `homepages/…`) as the core person record from wave 0, listing the name variants and any ORCID.
  - Author elements may carry an `orcid` attribute; preserve it on the AuthorMention.
  - These are exact identity links for J03 and J04, and the researcher IDs follow Phase 3's `dblp:homepages/…` rule.
- **H11. Local resources only.** No network access, no AWS and no S3 in this phase. Every input is a repository sample or a file under the gitignored raw folder.

## Validation and report
- `sbt check` passes, observed after the last change of each wave.
- The manifest validation and its test pass after wave 0.
- The local bounded pipeline runs J01 to J09 twice. Report every counter from both runs.
- Report what the spec asks for: the job graph, the mapper and reducer key-value contracts, partition counts, counters, rejects, output paths, the maximum team size, the largest pair expansion and the largest blocking group.
- Each agent uses the standard report contract and includes its full diff. The orchestrator saves each report verbatim as `docs/agent-runs/phase-04/agent-report-<agent>-wave<N>.md`, and also saves raw per-file diffs and the validation logs under `docs/agent-runs/phase-04/` and `logs/`. Phase 3 is committed, so archive diffs with git only: use `git diff` for tracked files and `git diff --no-index /dev/null <file>` for new ones. No snapshot copies are needed. These match the unattended allow rules.

## Follow-up in the same session: code review
Use the code-reviewer agent, read-only, on the whole Phase 4 diff, against this work order, the spec gate and the checklist below. Rank the findings and give APPROVE or REQUEST_CHANGES. The orchestrator saves the verdict verbatim as `docs/agent-runs/phase-04/review-report.md`. Commit nothing. Stop at the human gate.

## Human gate checklist
- At least two real MapReduce jobs execute. All nine run through the MapReduce API.
- The DBLP parser handles record boundaries at every offset in the boundary test.
- The pair-generation fixtures pass.
- Counters and rejects are visible, and the oversize paths executed in the low-cap fixture.
- A repeated run is logically equivalent.
- The samples and outputs carry provenance.
- test-engineer's adversarial cases pass.
- The venue proposal exists with measured counts. The human picks an option, and the tiers are cut after the gate.
- code-reviewer: APPROVE.
