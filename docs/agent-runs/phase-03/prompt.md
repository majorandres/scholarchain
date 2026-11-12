# Phase 03 — contracts, configuration, and dataset manifest

Work order: the course specification's Phase 3 text (upstream 0x1DOCD00D/ScholarChain at a139f4a), quoted verbatim below, followed by the ScholarChain decisions. Where the decisions refine the spec text, the decisions take precedence.

```text
Use the dataset-engineer and domain-engineer, in separate delegated work orders, to create the ScholarChain data contracts and dataset manifest.

Dataset-engineer work:
- Create datasets/dataset-manifest.yaml for DBLP and every selected enrichment dataset.
- Include source, license, snapshot, format, size estimate, S3 prefixes, checksums, subset rule, schema, linkage keys, update method, limitations, privacy notes, and validation commands.
- Create bounded download and sample-generation scripts under datasets/scripts.
- Create representative legal sample files under datasets/samples, small enough for the repository.
- Create schema notes under datasets/schemas.
- Scripts must be idempotent and must not download a full corpus by default.

Domain-engineer work:
- Create immutable Scala domain records for WorkRecord, AuthorMention, CanonicalResearcher, AuthorshipRecord, PublicationTeam, CoauthorPairCandidate, CoauthorEdge, ResearcherMetrics, Venue, Institution, Topic, Provenance, MatchDecision, GraphNode, GraphEdge, EvidenceItem, EvidenceBundle, QueryPlan, AnswerClaim, and AnswerResponse.
- Define stable researcher, work, edge, evidence, and run ID functions.
- Define enums for source type, match outcome, evidence type, collaboration metric, query operation, and verification status.
- Define a configuration loader using environment variables plus versioned HOCON or YAML files. Do not hardcode bucket names, endpoints, thresholds, model IDs, AWS account IDs, graph windows, or bridge-algorithm parameters.
- Create serialization and schema-version tests.
- Freeze representative JSON wire examples in contract tests.
- Add validation that rejects missing provenance, invalid confidence ranges, unsupported schema versions, malformed stable IDs, invalid undirected pair ordering, and time windows where start year exceeds end year.

Run sbt check.
Report sample serialized records, stable ID formulas, pair canonicalization rule, configuration precedence, schema versions, and known unresolved dataset questions.
```

Required stable ID principles:

```text
work ID: namespace plus authoritative source ID when available
researcher ID: canonical external identifier when validated, otherwise a versioned ScholarChain identity ID
coauthor edge ID: hash of canonical ordered researcher IDs plus graph-window and policy version
chunk or profile ID: hash of entity ID, source version, document type, ordinal when needed, and text hash
graph edge ID: hash of edge type, canonical endpoints, policy version, and source evidence
run ID: timestamp-independent unique identifier stored with an immutable run manifest
```

## Execution: two agents in parallel
The orchestrator delegates two separate work orders at the same time, one to dataset-engineer and one to domain-engineer. Their paths do not overlap (datasets/** versus modules/core/**). Neither waits for the other. Where the domain records need a dataset fact, such as a source ID format, domain-engineer models it generically and lists it under ASSUMPTIONS. The orchestrator reconciles the two reports before the gate. A mismatch goes back to its owner as a repair work order.

## Shared decisions (both agents)
- **S1. Datasets: DBLP plus three enrichments: OpenAlex, Crossref and ORCID.** This is the spec's recommended minimum portfolio. The instructor approved bounded, DOI-driven subsets of the enrichments (course Q&A, 2026-11-03).
- **S2. Scale: DBLP subsets at several sizes.** Use at least 100,000 works for the integrated functional run, plus at least two other sizes for the scalability experiments (for example 25k, 100k and 400k). The instructor approved a graph below 1M edges, provided the actual counts are reported and the experiments show scaling across dataset sizes (2026-11-03).
- **S3. LLM and embedding providers are configuration, not code.** The provider switch has two settings: Bedrock, or the instructor-approved fallback of the Anthropic API for synthesis and adjudication plus Voyage AI for embeddings. Bedrock quotas are 0 on this account. Model IDs and the embedding dimension are versioned configuration. Nothing is hardcoded.

## dataset-engineer decisions
- **D1. Subset rule.** DBLP is the seed. A DBLP subset is selected by a deterministic, documented rule (venue set and year range, or record-type and year range), applied to one pinned DBLP snapshot. The enrichments are driven by DOIs: OpenAlex and Crossref records are fetched for DBLP works that have a DOI, and ORCID records for ORCID iDs found in OpenAlex or Crossref authorships. Each source has a hard cap in the manifest (records and bytes), and the scripts enforce it.
- **D2. Retrieval.** Scripts under datasets/scripts are idempotent, resumable, rate-limited and capped. The default run fetches only the repository samples. A full DBLP download (dblp.xml.gz and dblp.dtd) needs an explicit flag and verifies its checksum. Raw data goes to a gitignored local directory. Uploading to S3 is a human step (decision F), so the scripts print the exact `aws s3 cp` commands instead of running them.
- **D3. API etiquette and secrets.** Any contact email for the Crossref or OpenAlex polite pool comes from an environment variable whose name is documented, never from a committed value. If a source needs an API key, it is a secret handled under CLAUDE.md Security invariants. Check each source's current access terms. If a term cannot be confirmed, mark it UNVERIFIED in the manifest and list it under ESCALATIONS.
- **D4. No invented facts.** Each license, snapshot date, size, endpoint and schema field must cite its official documentation URL, or carry the label UNVERIFIED. The orchestrator fetches the official license and access pages and pastes them into this work order when the agent asks. The reviewer checks this gate item.
- **D5. Samples.** datasets/samples holds a small legal sample from each of the four sources, with matching identifiers across them. The DBLP sample must contain the parser edge cases the spec lists: entity declarations, multiline titles, Unicode, missing optional fields, repeated authors and several record types. Each source's personal data is limited to public fields the analysis needs. Record the privacy notes per dataset.
- **D6. Manifest validation.** A validation script checks that every required manifest field exists for every dataset, that the checksums of committed samples match, and that the caps are present. It runs without network access.

- **D7. Source facts gathered by the human (2026-11-11).** These are starting points, not proof. Cite the URL in the manifest. Where a fact is listed here as unconfirmed, keep it UNVERIFIED unless your own run shows otherwise.
  - **DBLP.** Metadata, including the XML dumps and the API, is CC0 1.0, with ODC-BY 1.0 as a secondary license. dblp asks for attribution but does not require it. Sources: https://dblp.org/db/copyright and https://www.dagstuhl.de/en/dblp/news/2019/license-change-to-cc0.
    - Monthly releases are archived at Dagstuhl DROPS (https://drops.dagstuhl.de/entities/collection/10.4230/dblp.xml). Pin the November 2026 release, DOI 10.4230/dblp.xml.2026-11-01.
    - File names, sizes and checksums are unconfirmed.
    - dblp.org runs bot protection (Anubis), and it blocked an automated fetch. If your sample script is blocked, do not try to get around it. Record the block, and use a fallback: the dblp.uni-trier.de mirror, or a DBLP sample built by hand from the DTD and marked as synthetic (see D8).
  - **OpenAlex.** Basic queries work with no key: about 10 requests/second and a small free daily budget. A free key raises this to 30 requests/second and a 10× budget. The key is passed as `api_key=` or `Authorization: Bearer`. Source: https://help.openalex.org/api-reference/authentication.
    - Treat any key as a secret, read from a documented environment variable, and make the scripts work without one.
    - Single-record lookups by DOI are reported as free, but this is unconfirmed (see the pricing page).
    - The CC0 data license is unconfirmed. Verify it at https://openalex.org or mark it UNVERIFIED.
  - **Crossref.** No sign-up is needed. "Almost none of the metadata is subject to copyright"; abstracts may be copyrighted, so do not store abstracts. Source: https://www.crossref.org/documentation/retrieve-metadata/rest-api/.
    - The polite pool uses `mailto=`. Single-record limits: 5/s public and 10/s polite. List queries: 1/s with 1 connection on the public pool. Sources: https://crossref.org/blog/announcing-changes-to-rest-api-rate-limits/ and https://crossref.org/documentation/retrieve-metadata/rest-api/access-and-authentication/.
    - Use single-DOI requests at 1 request/second, and honour the x-rate-limit headers.
  - **ORCID.** The anonymous public API (pub.orcid.org v3.0) needs no token: 12 requests/second and 25,000 reads/day per IP. Source: https://info.orcid.org/faq/what-are-the-api-limits/.
    - The terms grant a limited license to Registry data marked public; they do not say CC0. Source: https://info.orcid.org/public-client-terms-of-service/.
    - The terms forbid continuous polling and implying ORCID endorsement.
    - Use the anonymous API only. Do not register credentials.
- **D8. Network use in this phase.** dataset-engineer may run its own scripts under datasets/scripts in bounded sample mode. That mode makes at most 50 requests per source per run, with the rates above, and fetches only what datasets/samples needs.
  - No script needs a secret or a contact email to run. `SCHOLARCHAIN_CONTACT_EMAIL` (name only) adds Crossref `mailto` when it is set.
  - Synthetic records are allowed only for parser edge cases that real data does not cover, or when a source blocks scripted access. Each synthetic record must be labelled synthetic in the sample file and in the manifest.

## domain-engineer decisions
- **C1. Scala 2.12 compatibility.** core compiles as Scala 3 in `core` and as Scala 2.12 inside `sparkAnalytics`, which compiles core's main and test sources directly (Phase 2 decision P2-1; CLAUDE.md Version compatibility). The spec's "enums" become sealed traits with case objects. Use no Scala 3-only syntax: no `enum`, `given`/`using`, extension methods, braceless syntax, or top-level definitions. Put Scala sources only under `modules/core/src/{main,test}/scala`. Do not use version-specific directories (`scala-2/`, `scala-3/`) or Java sources; the build rejects Java sources (P2-13, M4). Do not name a package `project` (P2-13, M1). Plain `sbt check` compiles and tests core under both compilers in one session.
- **C2. Records.** Every record the spec lists, plus MatchCandidate (Hadoop to entity resolution) and a RunManifest (commit SHA, dataset snapshot, configuration hash, output locations). Every record carries Provenance (source dataset, snapshot, source record ID, run ID, schema or policy version) and a schema version.
- **C3. Stable IDs.** Follow the spec's principles. The hash is SHA-256 over a documented canonical byte encoding: UTF-8, NFC-normalized, with a fixed separator, namespace-prefixed and versioned (for example `sc-researcher:v1:<hex>`). Validated external IDs are used as-is with a namespace (`orcid:`, `openalex:`, `doi:`, `dblp:`). Freeze the formulas in contract tests with known input and output pairs.
- **C4. Pair canonicalization.** For an undirected pair, `researcherA < researcherB` by a documented byte-order comparison of the IDs. A self-pair is invalid. Validation rejects both a reversed order and a self-pair.
- **C5. Configuration.** HOCON (Typesafe Config) for versioned files, with environment variables taking precedence. Document the precedence order: built-in defaults, then the versioned file, then environment variables. It covers buckets and prefixes, Region, store endpoints, graph windows, entity-resolution thresholds, bridge and community algorithm parameters, the LLM and embedding provider switch with model IDs and the embedding dimension, LLM token and concurrency budgets, and dataset caps. Secrets appear only as `${VAR_NAME}` references. A configuration test fails on a missing required value.
- **C6. Validation.** Implement every validation rule the spec lists, plus confidence values in [0, 1] and MatchOutcome limited to ACCEPTED, REJECTED, UNRESOLVED and CONFLICT.
- **C7. Wire examples.** Use uPickle. Freeze one JSON example per record under modules/core/src/test/resources. Each contract test round-trips the example and fails if a field is renamed or a schema version changes.

## Validation and report
- `sbt check` passes, observed after the last change.
- The manifest validation passes offline.
- Each agent reports what the spec asks for: sample serialized records, the stable ID formulas, the pair rule, configuration precedence, schema versions, unresolved dataset questions, and the per-source caps and expected counts.
- Use the standard report contract and include the full diff. The orchestrator saves each returned report verbatim as docs/agent-runs/phase-03/agent-report-dataset.md and agent-report-domain.md, because subagents cannot write there.
- After both reports, the orchestrator reconciles them (see Execution).

## Follow-up in the same session: code review
Use the code-reviewer agent, read-only, on the whole Phase 3 diff, against this work order and the gate checklist below. Rank the findings and give APPROVE or REQUEST_CHANGES. The orchestrator saves the verdict verbatim as docs/agent-runs/phase-03/review-report.md. Commit nothing. Stop at the human gate.

## Human gate checklist
- Every record has provenance.
- The wire contract tests pass on Scala 3 and 2.12.
- Manifest validation passes.
- No script fetches large files by default.
- The pair-ordering and time-window tests pass.
- code-reviewer: APPROVE, including the check that no license, identifier or source is invented.
