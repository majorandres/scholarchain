# Phase 05 — entity resolution

Work order: the course specification's Phase 5 text (upstream 0x1DOCD00D/ScholarChain at a139f4a, README.md lines 1213-1237), quoted verbatim below. It is followed by the ScholarChain decisions E1 to E16, which refine the spec text and take precedence where the two differ.

The pure normalization, blocking-key and feature functions already exist in `entityResolutionKeys` (Phase 4). The Phase 4 decisions still apply (docs/agent-runs/phase-04/decisions.md, especially P4-1, P4-2, P4-9, P4-20 to P4-24, P4-28 and P4-32).

```text
Use the entity-resolution-engineer agent to implement the ScholarChain entity-resolution subsystem against the Phase 3 contracts and Phase 4 MatchCandidate records.

Required behavior:
- Exact identifier rules for DOI, arXiv ID, ORCID, OpenAlex ID, Semantic Scholar ID, and repository URL.
- Normalization for Unicode, punctuation, whitespace, title markup, initials, name order, and DOI prefixes.
- Feature functions for researcher-name similarity, initials, author order, coauthor overlap, affiliation compatibility, ORCID or external IDs, title similarity, year distance, venue compatibility, citation-neighborhood evidence when available, and source reliability.
- A versioned scoring policy.
- Separate thresholds for accepted, rejected, and unresolved results.
- Conflict detection when authoritative identifiers disagree.
- LLM adjudication only for a bounded unresolved band.
- Strict JSON schema for LLM adjudication with accept, reject, and abstain outcomes.
- No LLM call may alter source records or create an identifier not present in the candidates.
- Cache LLM adjudications by input hash, prompt version, model version, and policy version.
- Produce accepted, rejected, unresolved, and conflict outputs.
- Generate a review queue for human-labeled evaluation examples.

Evaluation requirements:
- At least 200 manually reviewed candidate pairs.
- Precision, recall, F1, confusion matrix, and coverage, reported separately for researcher-identity resolution and work resolution when both are implemented.
- Metrics by match path: exact ID, deterministic bibliographic, probabilistic, and LLM-adjudicated.
- Error analysis with at least ten false positives and ten false negatives when available.
- Threshold sensitivity analysis.

Run sbt check and the gold-set evaluation.
Report the policy version, feature definitions, thresholds, model and prompt versions, confusion matrix, unresolved rate, and representative errors.
```

## Shape of the phase
The phase runs as two sessions with a human step between them.
- **Part A** (this work order, sections A0 to A3) builds everything, fetches the tier-main enrichment, runs the chain and the policy, and writes the review queue. It then stops.
- **Human labeling** of the gold set comes next.
- **Part B** (section B) runs the LLM adjudication and the evaluation, then the review and the human gate.

The orchestrator runs Part A only, unless the human says the labels exist.

## Decisions
- **E1. Entity resolution is cross-source. DBLP identity comes from dblp.** Phase 4 measured it: every author name of a selected work has a dblp `homepages/` record, and dblp gives each person one unique name string.
  - A DBLP mention whose exact decoded name (with any four-digit suffix) is a name of a person homepage is that person.
  - This is the exact path through a new `dblpname` namespace (E5). It is not probabilistic.
  - Names that belong to a non-person homepage (P4-24: disambiguation, group, noshow) are never indexed. Their mentions get no dblp identity unless another identifier, such as an ORCID attribute, links them.
  - Probabilistic matching covers only cross-source pairs: OpenAlex, Crossref and ORCID records against DBLP and against each other.
- **E2. J06 skips same-source pairs.**
  - New core key `scholarchain.hadoop.skipSameSourcePairs`, default true.
  - J06 skips a candidate pair whose two members come from the same source dataset. The skip happens before features are computed, and the pairs are counted.
  - Within one source, that source's own identifiers are authoritative: dblp names, OpenAlex author IDs, DOIs.
  - This answers P4-28's volume question for Phase 5. tier-small gave 15.9M candidates, almost all DBLP-DBLP. The block cap stays 1000 unless the tier-main counts say otherwise.
- **E3. tier-main enrichment is fetched now, bounded, and the human runs the fetch (A1).** The source facts were checked on 2026-11-12 against help.openalex.org and openalex.org/about:
  - OpenAlex data is CC0 ("Our data is CC0", openalex.org/about). This closes P3-10.
  - A single-entity GET by DOI is free and unlimited.
  - Keyless list and filter calls have a budget of $0.10/day, which is 1,000 calls. A free key gives $1/day.
  - The rate is 10 requests/second without a key and 30 with one.

  Enrichment covers tier-main only (P3-6).
- **E4. Snapshot labels for the fetched data are fixed now.** They are `openalex-api.tier-main.v1`, `crossref-api.tier-main.v1` and `orcid-public-api-v3.0.tier-main.v1`.
  - The retrieval dates, counts and sha256 values go into a receipt file and the manifest (P4-3: labels come verbatim from the manifest).
- **E5. Exact identifier rules: one normalizer per namespace, all in core (StableIds), in one place.**
  - Existing: `dblp`, `doi`, `openalex`, `orcid`.
  - Added: `dblpname`, `arxiv` (new-style `YYMM.NNNNN` and old-style `archive/NNNNNNN`, version suffix stripped, `arXiv:` and abs/pdf URL forms accepted), `s2` (Semantic Scholar paper ID, 40 hex characters, or CorpusId), and `repo` (a repository URL normalized to lower-case host plus path, no scheme, no trailing `.git` or slash; only github.com, gitlab.com and bitbucket.org).
  - Each rule gets accept and reject tests.
  - The report says which namespaces occur in the tier-main data. S2 is not fetched, so its rule is tested but unused.
- **E6. The match paths and the policy (`er-policy-v1`) are frozen before any label exists.** The paths are:
  1. **Exact ID.** A complete J04 group (`exact-matches/` only; P4-1, P4-20) is must-link. A conflict or truncated group is never merged. Its members become CONFLICT or UNRESOLVED outputs.
  2. **Deterministic bibliographic.** Two works resolved as the same work (exact DOI or arXiv) whose mentions sit at the same author position with compatible names (same family-name key and compatible initials, from `entityResolutionKeys`) are accepted. If positions disagree but a compatible name appears exactly once on each side, that is accepted too. Anything else goes to path 3.
  3. **Probabilistic.** A score in [0,1] from the candidate's features, with versioned weights. The weights are either hand-set from domain reasoning or fitted only on silver pairs from exact identifiers, with the identifier features removed. They are never fitted on the gold set. The report gives the formula and the weights.
  4. **LLM-adjudicated.** Only candidates in the unresolved band (E9).

  The thresholds `acceptThreshold` and `rejectThreshold` are core configuration. The values used for the first run are written into the policy version before labeling. Changing a threshold after labels exist needs a new policy version, and the report marks it "chosen with gold labels".
- **E7. Clustering with cannot-links, deterministic.** Must-link edges come from E6 paths 1, 2 and accepted 3/4. They are unioned in descending score, with ties broken by `candidateId` byte order. An edge that would put two of these in one cluster becomes a CONFLICT output and is not merged:
  - two different DBLP homepages;
  - two different ORCIDs;
  - two different OpenAlex author IDs from one work;
  - two mentions of the same source work (the Phase 4 same-work rule).

  The canonical researcher ID of a cluster is, in order:
  1. its dblp homepage ID;
  2. else its ORCID researcher ID;
  3. else its OpenAlex author ID;
  4. else a hashed ID of its smallest member.

  Works follow the same rule with DOI, then the DBLP key, then the OpenAlex ID.
- **E8. Outputs, all versioned with the policy version:**
  - `accepted/`, `rejected/`, `unresolved/` and `conflict/` hold MatchDecision records. `chosenId` is set only on ACCEPTED (P3-1).
  - `assignments/` holds one new core record per mention and per source work: entity ID, resolved canonical ID, match path, policy version, provenance. Phase 6 reads it to build the graph.
  - `never-compared/` holds the P4-9 records: oversize-block members and missing-key rejects as UNRESOLVED, with their reasons and counts.
  - `summary.json` holds counts per path and outcome, the unresolved rate and the cluster-size histogram.

  Output goes under `modules/entity-resolution/target/` or a configured base, never the repository.
- **E9. LLM adjudication.**
  - Provider `anthropic` (the current core default), model `claude-haiku-5-5` (core key, new), effort `low`, structured output with a strict JSON schema (`output_config.format`). The client is the official Java SDK `com.anthropic:anthropic-java`, added by build-engineer at the latest stable version on Maven Central (3.3.0 or later), for the `entityResolution` project only. No raw HTTP client.
  - Input: the two records' compared fields as JSON, which is untrusted data, never instructions, plus the feature values. The system prompt is a versioned file under `modules/entity-resolution/src/main/resources/adjudication/` (`prompt-v1`).
  - Output schema: `decision` (`accept`, `reject` or `abstain`), `citedFields` (a non-empty list, each an input field name), `confidence` (0 to 1) and `reasonCodes` (a list from a fixed enum).
  - A response is rejected and recorded as ABSTAIN with reason `invalid_response` when it:
    - fails the schema;
    - cites a field that is not in the input;
    - is a refusal, or stops with `max_tokens`.

    No identifier can enter through the LLM: the decision is pairwise, and the output has no ID field.
  - Bound: `maxAdjudicationsPerRun` (core, run value 300) and `maxTokensPerRun` (existing). Every gold pair in the unresolved band is adjudicated first, so the LLM path can be evaluated. The remaining budget goes to the other band candidates in `candidateId` hash order. The rest stay UNRESOLVED and are counted.
  - Cost: at Haiku 5.5 rates ($0.10 / $0.50 per million input / output tokens), 300 calls cost well under $0.50. The report gives the measured tokens and dollars.
- **E10. The cache** is a JSONL file keyed by SHA-256 over the canonical input JSON, the prompt version, the model ID and the policy version. A cache hit makes no API call.
  - The cache of the evaluation run is committed at `modules/entity-resolution/adjudications/adjudications-v1.jsonl`, so the evaluation reproduces offline without an API key.
  - It holds only public bibliographic fields and model outputs.
- **E11. Secrets.** The client reads `ANTHROPIC_API_KEY` from the environment only.
  - No agent reads, prints or logs it, or checks it beyond "set or not set".
  - Unit and integration tests use a fake client.
  - Real calls happen only in Part B, in a command the human runs in a plain shell with the key set (B2).
- **E12. The review queue (end of Part A).**
  - It is generated from the tier-main run with policy v1, before any label exists, and sampled by score and path only.
  - It holds at least 260 pairs, so that 200 or more remain usable after the human skips unclear ones:
    - about 160 researcher pairs and 100 work pairs;
    - each stratified across paths 1 to 3, with path 3 split into accept, reject and unresolved bands (the unresolved band oversampled).
  - It also includes about 30 negatives from blocking (same block, never accepted) and about 20 exact-path pairs as a check.
  - Sampling is deterministic, by hash of `candidateId` with a fixed seed.
  - Each row has:
    - the candidate ID;
    - both source record IDs, with a dblp or openalex.org or doi.org link for each side;
    - names, positions, coauthors (first 8), affiliations, titles, venues, years and identifiers;
    - the feature values;
    - **no** score, path or outcome, so the labeler isn't anchored.
  - Files: `modules/entity-resolution/gold/review-queue-v1.csv`, plus a readable `review-queue-v1.md`.
  - The human fills `gold/labels-v1.csv` with `candidateId,label,notes`, where the label is `match`, `non-match` or `unsure`.
- **E13. No leakage.**
  - Only the evaluation entry point reads `gold/`. A test fails if any class in the policy, scoring, clustering or adjudication packages references the gold path or the evaluation package.
  - Thresholds and weights are frozen before labeling (E6).
  - The LLM never sees a label.
- **E14. Evaluation (Part B).** The evaluation reports, separately for researcher and work resolution, and by match path:
  - precision, recall, F1, the confusion matrix and coverage;
  - a threshold sensitivity table for accept and reject from 0.05 to 0.95, step 0.05;
  - at least ten false positives and ten false negatives with traced source IDs, when that many exist;
  - **blocking recall on silver pairs**: of the cross-source pairs linked by an exact ORCID or DOI, the share that blocking put into the same candidate set. This bounds recall from below without human labels.

  Recall on the gold set is stated as "recall among candidate pairs". The raw results are kept as files for Phase 16.
- **E15. Phase 4 housekeeping (P4-32) rides along in A0.**
  - hadoop-engineer: MINOR 1 (clear `_task-stats/` only after the output check passes), NIT 6 (refuse one label for a multi-file input) and NITs 2 and 3 (README and scaladoc).
  - domain-engineer: NIT 5.
  - test-engineer: ADV-10.02 asserts that p and q are both present and collapse at the finer level, and it fails with collapse disabled.
- **E16. Wire rule (P4-7).** From the Phase 4 commit on, a change to an existing wire record or wire enum bumps its schema version. New records, new namespaces and new config keys are additions. domain-engineer lists every addition in its report.

## Part A: execution
The orchestrator runs the waves in order and the agents within a wave in parallel. Files change only through Write or Edit; a shell write is a reported deviation. Every behaviour change comes with a test that fails before it and passes after it. A defect in another agent's paths returns BLOCKED-ON that owner.

### A0 (parallel)
- **domain-engineer** (modules/core/**):
  - E5: the namespaces, with their normalizers and tests;
  - the E8 assignment record, with its wire example and contract test;
  - the core keys `hadoop.skipSameSourcePairs`, `llm.adjudicationModel` (`claude-haiku-5-5`), `llm.adjudicationEffort` (`low`) and `entityResolution.promptVersion` (`prompt-v1`), with validation;
  - E15 NIT 5;
  - the E16 list.
- **dataset-engineer** (datasets/**):
  - Write `datasets/scripts/fetch_enrichment.py` (E3, E4):
    - **Inputs:** the tier-main DOIs, extracted from the tier-main bz2 `<ee>` DOI links, stream only. ORCIDs come from the tier-main homepages and the fetched OpenAlex authorships.
    - **OpenAlex:**
      - keyless, single-entity `GET /works/doi:<doi>` at ≤ 8 requests/second, with `select` limited to the fields J02 maps;
      - with `OPENALEX_API_KEY` set in the human's shell instead, batched `filter=doi:a|b|…` calls of 50 at ≤ 25 requests/second;
      - the script never prints the key.
    - **Crossref:** only the DOIs OpenAlex lacks, at 1 request/second, at most 3,000.
    - **ORCID:** the anonymous public API, at ≤ 5 requests/second, at most 2,000 iDs, minimal fields (P3-9).
    - **Run rules:**
      - `--dry-run` prints the request counts and the time estimate;
      - it refuses to start without `--i-approve-network`;
      - it is resumable, with an append-only cache;
      - responses are written as gzip JSONL under `datasets/raw/<source>/<label>/`, one record per line in the same shape as the Phase 3 samples, so J02 reads both unchanged;
      - it writes `fetch-receipt.json` with the counts, the failures, the dates and the sha256 values.
    - Test it offline with recorded fixtures.
  - Register the E4 labels in the manifest. Their source facts cite the URLs above. The P3-10 status becomes VERIFIED.
  - Run every script as `python3 -B`. The agent fetches nothing.
- **build-engineer:** add `com.anthropic:anthropic-java` (E9) to `project/Dependencies.scala` and the `entityResolution` project only. Show the Maven Central version listing in the report.
- **hadoop-engineer** (modules/hadoop/**): the E15 items.
- **test-engineer** (tests/**): the E15 item.

### A1, after A0 passes `sbt check`: the human fetch, in parallel with A2
The orchestrator stops and asks the human to run, in a plain shell:

```
python3 -B datasets/scripts/fetch_enrichment.py --dry-run
python3 -B datasets/scripts/fetch_enrichment.py --i-approve-network
```

Keyless, this takes about 3 to 4 hours, mostly OpenAlex at 8 requests/second, and it resumes after an interruption. The orchestrator continues with A2 meanwhile, and starts A3 when the human says the fetch receipt exists.

### A2 (parallel)
- **hadoop-engineer:**
  - E1: J03 indexes `dblpname` for DBLP mentions and person homepages. It reads `non-person-homepages/` from J01 and leaves those names out.
  - E5: J03 indexes `arxiv` from DBLP `<ee>` and the OpenAlex `ids`, where present.
  - E2: the J06 same-source skip, with its counter.
  - Tests for all three.
- **entity-resolution-engineer** (modules/entity-resolution/**):
  - E6 to E14 in code: policy v1, paths 1 to 3, clustering, the outputs, the adjudication client with a fake-client test suite, the cache, the review-queue generator, the evaluation tool and the leakage test.
  - One CLI with subcommands `resolve`, `queue`, `adjudicate` and `evaluate`, documented in `modules/entity-resolution/README.md`.
  - Develop against the repository samples and the tier-small outputs; the real input arrives in A3.
  - Report the exact policy formula, the weights and the thresholds before A3 runs.

### A3, after A2 passes `sbt check` and the fetch receipt exists
- **hadoop-engineer:**
  - Run the full chain on tier-main, with DBLP plus the three fetched sources and their E4 labels, in the background, with a ceiling of 4 hours. Use `run-tier-chain.sh`, extended for enrichment inputs.
  - Report every counter, the wall time per job, the candidate count by kind, and the `exact-*` and `non-person-homepages/` counts.
- **entity-resolution-engineer:**
  - Run `resolve` (policy v1) on the tier-main outputs, then `queue`.
  - Report the counts per path and outcome, the unresolved rate, the cluster-size histogram, the conflict count and the never-compared count.
- Then **stop for the human labeling gate.**
  - Commit nothing.
  - Save the reports verbatim as `agent-report-<agent>-a<N>.md`, and the diffs as `diff-<area>-part-a.patch` against a pre-A0 snapshot.
  - Save `logs/part-a-validation.log` with:
    - `sbt check`;
    - the manifest validation and the dataset tests;
    - the `.pyc` check;
    - `git status --short`.

## Human labeling gate (between Part A and Part B)
- The human labels `gold/review-queue-v1.csv` into `gold/labels-v1.csv`, records the time spent, and confirms that no agent wrote a label.
- The human checks that the queue rows carry no score, path or outcome.

## Part B: execution (a new session, started by the human)
- **B1. test-engineer** (tests/**): cross-module tests:
  - a conflict never merges;
  - an abstention stays UNRESOLVED;
  - a fabricated or uncited field is rejected;
  - the cache keying changes when any of the four key parts changes;
  - the leakage test from E13 is present and fails on a planted reference.
- **B2. LLM adjudication, run by the human** in a plain shell with `ANTHROPIC_API_KEY` set:

  ```
  sbt "entityResolution/runMain <main> adjudicate --max 300"
  ```

  The exact command comes from the README. The run writes the cache (E10) and prints the calls, tokens and dollars. The orchestrator then reads only the output files.
- **B3. entity-resolution-engineer:** run `resolve` again with the adjudications, then `evaluate`. Report everything E14 and the spec ask for, plus the real API calls and their cost.
- **B4.** `sbt check`, then a code-reviewer pass on the whole Phase 5 change against HEAD (`phase-04` commit.txt). The review checks:
  - E1 to E16;
  - the spec gate;
  - explicitly, that no label leaks into matching (E13);
  - that no secret is read or logged (E11).

  Save it as `review-report.md`. Commit nothing, and stop at the human gate.

## Human gate checklist
- Exact-ID conflicts never merge silently (E6, E7, B1).
- The LLM can abstain, and invalid responses become ABSTAIN (E9, B1).
- Gold examples trace back to their source records (E12).
- Gold labels are human-reviewed, the labeling time is recorded, and no agent wrote a label.
- Precision and recall are reported separately, per entity kind and per path (E14).
- code-reviewer: APPROVE, including the leakage check (E13).
