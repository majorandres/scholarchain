# Phase 03 — human decisions

Reviewer: Andres Popoca. These answer review-report.md (findings 1 to 17) and the "Not routed: for the human gate" items in reconciliation.md. They refine prompt.md. Where they conflict, these decisions take precedence.

## Review findings
- **P3-1. Fix MAJOR findings 1 to 3 now, inside v1.** No producer or loader depends on v1 yet, so the `:v1` tags stay. The frozen examples and pinned hashes are updated in the same change.
  - Finding 1: `graphEdgeId` also hashes the window key (`windowKey`, or "" when the record has no window), placed after the policy version. The GraphEdge validator recomputes it the same way.
  - Finding 2: `evidenceId` also hashes the window key and the metric version, each "" when absent, placed after the content hash. The EvidenceItem validator recomputes it the same way.
  - Finding 3: a MatchDecision with any outcome other than ACCEPTED must have `chosenId = None`. Add a failing case to the tests for each of CONFLICT, REJECTED and UNRESOLVED.
  - The spec's graph edge ID principle names type, endpoints, policy version and evidence. Adding the window refines it, because GraphEdge carries a window. Record this in the stable-ID documentation.
- **P3-2. domain-engineer minors, all fixed in the same round:**
  - Finding 4: a DBLP researcher ID must be `dblp:homepages/…`, and a DBLP work ID must not be.
  - Finding 5: pin NFC and byte order at the point where IDs are built. Use a test with a precomposed and a decomposed name that yield the same researcher ID, and a non-ASCII pair whose UTF-16 and UTF-8 orders differ.
  - Finding 6: an isolation test that references a variable that is always set (for example `${?PATH}`) in a synthetic file, with an empty Map.
  - Finding 7: freeze one wire example containing a `None`, in whatever encoding uPickle 4.4.3 produces now.
  - Finding 8: `resolve` returns only the `scholarchain` subtree. No other environment variable may appear in the returned Config. Test it with a fake secret variable.
  - Finding 9: encode each query parameter as two parts, key then value, sorted by key. This is unambiguous, because parts cannot contain the separator.
  - Finding 16: P3-4 below.
- **P3-3. dataset-engineer minors, all fixed in the same round:**
  - Finding 10: delete `datasets/scripts/__pycache__/`. Run the scripts with `PYTHONDONTWRITEBYTECODE=1` or `python3 -B`. P3-5 adds the ignore pattern.
  - Finding 11: the privacy notes must say exactly what is kept. The gitignored local cache keeps full responses, including abstracts and ORCID biographies. It is never committed or uploaded, and the human may delete it. Committed samples and anything bound for S3 drop abstracts, biographies and keywords. Do not weaken the cache's "never overwritten" rule silently: state it.
  - Finding 12: fetch_samples.py reads the pacing value from the manifest.
  - Finding 13: add a control case (an unmodified round-trip, expecting rc 0), and assert the expected error text for each broken case.
  - Finding 14: the DBLP record regex accepts `key=` in any attribute position. Test it with `mdate` first.
  - Finding 15: a quarantined file is never replaced. Use a unique suffix and no-clobber moves.
  - Finding 17: each listed detail is either cited or labelled UNVERIFIED.
- **P3-4. One ORCID normalization rule (finding 16), the same in Python and Scala:**
  - Strip a case-insensitive `http://` or `https://` prefix, optionally followed by `www.`, then `orcid.org/`.
  - Trim ASCII whitespace only.
  - Upper-case a final `x`.
  - Require `dddd-dddd-dddd-dddX`.
  - Add the same five sample inputs as tests on both sides, with the same expected outputs or rejections.
- **P3-5. build-engineer backlog in the same round, which closes Phase 2 P2-13.**
  - `.gitignore`: add `__pycache__/` and `*.pyc`, and the M2 comment (secret-bearing patterns are ignored everywhere on purpose).
  - build.sbt: the M3 wording (the list is not exhaustive) and the M4 comment (core has no version-specific source directories).

## Gate items not routed by the orchestrator
- **P3-6. Enrichment caps compared with the 400k tier: keep the caps.**
  - The scalability tiers (25k, 100k and 400k DBLP works) measure the DBLP-only pipeline: parsing, normalization, the coauthor graph and the Spark metrics.
  - DOI-driven enrichment (OpenAlex, Crossref, ORCID) applies to the integrated functional run of at least 100k works, which is the run entity resolution and RAG use.
  - The experiment report states this split. It stays within the instructor's approval of bounded, DOI-driven subsets.
  - Phase 8 risk, not decided now: Crossref single-DOI requests at 1 per second take about 28 hours for 100k DOIs. Plan OpenAlex batch DOI filters first, and send Crossref only the DOIs that OpenAlex lacks.
- **P3-7. The DBLP sample stays synthetic for Phase 3.** It is labelled synthetic in the sample and the manifest.
  - Before Phase 4, the human downloads the pinned release (10.4230/dblp.xml.2026-11-01) from Dagstuhl DROPS by hand and records its sha256.
  - dataset-engineer then derives a real sample from it, keeping the synthetic edge-case records that real data does not cover.
  - Hadoop's parser tests need the real dump anyway.
- **P3-8. Subset rule.** The shape is a fixed venue set plus a year range, with the tiers nested by year range inside the same venue set. The windows used for the experiments are 2015–2019 and 2020–2024.
  - dataset-engineer proposes the concrete venue list together with counts measured on the downloaded dump (P3-7).
  - The human approves the list before Phase 4 wave 1.
  - Until then, YEAR_FROM, YEAR_TO and VENUES stay UNVERIFIED placeholders.
- **P3-9. ORCID sample: keep it small and minimal.**
  - Keep only the iD, names and affiliation names. Drop biographies, keywords and contact fields.
  - The anonymous API's terms grant a limited license to public data. ORCID's annual Public Data File is released under CC0 (https://info.orcid.org/public-data-file-use-policy). The repository is private.
  - Cite both and follow ORCID's community norms: credit ORCID and do not misrepresent the data.
- **P3-10. The OpenAlex CC0 license stays UNVERIFIED** until it is cited from an openalex.org page. Nothing in Phase 3 depends on it.
- **P3-11. Provisional values are accepted as provisional.** That covers the algorithm defaults (domain assumption 4) and the enum members (assumption 6).
  - Later owners (entity-resolution-engineer, spark-engineer, rag-engineer) request changes through domain-engineer.
  - A change to a wire enum bumps the schema version.

## After repair-02 (review-report-2.md, APPROVE with N1 to N6)
- **P3-15. Fix N1 to N6 now, in a small repair-03.** N3 and N5 touch the v1 ID formulas, and after Phase 4 they could only be fixed under a v2 prefix. The others cost a few lines each.
  - N1: Python uses `re.ASCII` with IGNORECASE. Both sides add the same test: `httpſ://orcid.org/0000-0002-1825-0097`, and the `orcıd` and `orcİd` forms, are all rejected.
  - N2: a Scala test with a leading C0 control character (for example U+001C), which `String.trim` would strip and the ASCII-whitespace rule must not.
  - N3: every list of ID parts is NFC-normalized before it is sorted and de-duplicated. Add the reviewer's `b` versus `á` case, written with both composed and decomposed `á`, which must give one ID.
  - N4: the validators recompute the plan, bundle, claim and response IDs from their fields, as they already do for edges and evidence.
  - N5: `metricVersion = Some("")` is invalid. The validator rejects an empty metric version, so `None` remains the only way to say "absent". No formula change is needed.
  - N6: remove or correct the stale sentence at dataset-manifest.yaml:229 to match the P3-3 cache policy.
- **P3-16. The P3-4 step order, stated exactly:**
  1. Trim ASCII whitespace.
  2. Strip a case-insensitive (ASCII-only) `http://` or `https://` prefix, an optional `www.`, then `orcid.org/`.
  3. Upper-case a final `x`.
  4. Require `dddd-dddd-dddd-dddX`.
  This is the order both implementations already use.
- **P3-17. "Affiliation names" in P3-9** means the organization names from employments and educations, as dataset-engineer read it.
- **P3-18. Process lapses accepted and recorded.** They are domain-engineer's python3 heredoc writes and dataset-engineer's undisclosed `sed -i`. Both stayed inside their own paths, and the committed diff is the evidence.
  - In repair-03, files change only through Write or Edit, and any shell write is a reported deviation.
  - The combined validation run by the orchestrator on the final tree is the authoritative check.

## After repair-03 (review-report-3.md, APPROVE)
- **P3-19. The DBLP files under datasets/raw/dblp/2026-11-01/ are the human's P3-7 manual download, not an incident.** The human downloaded the files by hand from Dagstuhl DROPS on 2026-11-11, during repair-03, and moved them in from a plain shell with the planning session's help. Both are gitignored. The sizes, published MD5s and sha256 values below were checked by the human against the DROPS pages.
  - dblp-2026-11-01.xml.gz:
    - 1,116,142,729 bytes; `gzip -t` OK;
    - MD5 18ad5db59592406ec74289975c4b44cb, which matches https://drops.dagstuhl.de/entities/artifact/10.4230/dblp.xml.2026-11-01;
    - sha256 0376ad019b216553faff0a14e1757b2d4c7a3b84c1beacf0511ef83695211b18.
  - The XML declares ISO-8859-1 and `<!DOCTYPE dblp SYSTEM "dblp-2023-06-28.dtd">`. The real records put `mdate` before `key`, which confirms finding 14.
  - dblp-2023-06-28.dtd:
    - 13,134 bytes;
    - MD5 96e4283e71886dec2173718957293648, which matches https://drops.dagstuhl.de/entities/artifact/10.4230/dblp.xml.dtd.2023-06-28;
    - sha256 03ec35cb34a4227572a0e89da407b06b6e44a6cc23e19cabc3b49b702a5f897d.
  - The orchestrator's timeline is correct: the .xml.gz arrived after the pre-repair snapshot. review-report-3.md is kept verbatim. Its statement that the .xml.gz was already present before the repair is wrong, but its conclusion stands.
- **P3-20. F1 and the manifest's DBLP entry move to Phase 4, wave 0, before any producer exists.**
  - domain-engineer: the four validators (CoauthorEdge, GraphEdge, EvidenceItem, RunManifest) report a field containing U+001F as a validation problem instead of throwing.
  - dataset-engineer: update the manifest's DBLP entry with the P3-19 facts (DTD obtained, the checksums now cited); derive a real DBLP sample from the dump; and propose the venue list with measured counts (P3-8).
- **P3-21. Phase commit.** Files are added by explicit path. `.claude/settings.local.json.bak` is the human's local settings backup and is not committed.

## Process
- **P3-12. Missing diffs.** Neither agent pasted its full diff. The orchestrator's per-file archives (diff-core.patch and diff-dataset.patch) are accepted as the evidence. The repair-02 reports must include their full diffs.
- **P3-13. The guard's false blocks** recorded in reconciliation.md are accepted as known limits. No change is made in this phase.
- **P3-14. The aws-api MCP retirement notice** is already a Phase 1 remaining risk, to revisit in Phase 12. The github MCP failure is P2-16.
