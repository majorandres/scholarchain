STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: ScholarChain Phase 3, repair-03 follow-up, read-only re-review (docs/agent-runs/phase-03/repair-03-prompt.md, "Follow-up in the same session"). I checked N1 to N6 and finding 16 / P3-4 under the P3-16 step order, checked the pinned IDs, checked fences and process, looked for new defects, and assessed the DTD the orchestrator flagged.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: Reported, not observed. Source: logs/repair-03-validation.log.
- `sbt -batch check` rc=0. It reports "Passed: Total 107" for each test run: StableIdSpec 31, ValidationSpec 31, WireContractSpec 27, ConfigSpec 18. It ends with "Test marker updated after 9 passing test tasks".
- `validate_manifest.py`: "OK ... shared_dois=5 shared_orcids=6", rc=0.
- `test_validate_manifest.py`: RESULT: PASS, including the three new lines "orcid prefix rejects U+017F / U+0131 / U+0130".
- The `.pyc` find printed nothing.
- `git status --short` is unchanged from repair-02: `.gitignore` and `build.sbt` modified; `.claude/settings.local.json.bak`, `datasets/`, `docs/agent-runs/phase-03/` and `modules/` untracked.
- Also reported, not observed:
  - domain-engineer's mutation runs: 5 failures, then 1 for N5 after the rewrite.
  - dataset-engineer's run before the fix: RESULT: FAIL (3).
VALIDATION RESULTS:
- I read both raw patches, both reports and the validation log in full.
- I read the current files: StableIds.scala, Hashing.scala, Validation.scala, the EvidenceItem to AnswerResponse validators in Records.scala, ValidationSpec.scala in full, and the relevant parts of StableIdSpec.scala.
- On the dataset side I read fetch_samples.py (`norm_orcid`), download_dblp.sh, the relevant parts of the manifest, and `.gitignore`.
- **Pins.** The only StableIdSpec hunk in diff-core-repair-03.patch is `@@ -441,4 +441,79 @@`, which adds lines and removes none. WireContractSpec.scala, Samples.scala and `src/test/resources/wire/**` do not appear in the patch. The patch excludes only `target`.
  - StableIdSpec.scala:10-122 still holds the repair-02 pins: sc-evidence 3a8ca90d…, sc-gedge b3909048…, sc-plan 99457459…, sc-bundle 0ba32dfb…, sc-claim 064ddad5…, sc-response 74d04865…, plus the edge, chunk, work, researcher, venue, run, candidate, decision and mention pins.
  - No pinned value changed, ASCII or otherwise.
  - This matches the code:
    - NFC leaves ASCII unchanged.
    - In `queryPlanId`, Map keys are unique, so `.distinct` does nothing and sorting by (key, value) equals sorting by key.
- **Fences.** Every file in diff-core-repair-03.patch is under `modules/core/`. Every file in diff-dataset-repair-03.patch is under `datasets/`, including the DTD. No other tree changed, according to the patches and `git status`.
ASSUMPTIONS:
- I cannot run Python or the JVM.
  - The P3-16 comparison below relies on the documented semantics of Python `re.IGNORECASE | re.ASCII` on str patterns, and of Java `(?i)` without `UNICODE_CASE`. In Java, `ASCII.toLower` leaves code points ≥ 0x80 unchanged.
  - The orchestrator's log reports that both test suites pass on the combined tree.
- "Only Write or Edit" is checked only as far as the evidence goes: the reports, the patches and file mtimes. I have no transcripts.
- The authorship of the DTD is inferred, not established (see below).
RISKS:
- `queryPlanId` keeps two parameters whose keys are equal only after NFC, for example `Map("á"->"1", "á"->"2")`, as two pairs with the same key. The ID is deterministic, but the plan is semantically ambiguous. Parameter names are allowlisted ASCII at runtime (rag), so the risk is low.
- The manifest still says the DBLP DTD "was not obtained" (`dataset-manifest.yaml:105`, `schemas/dblp.md:7`), and the `dblp.dtd` checksum is UNVERIFIED (`:85`). If the human did download it (see below), the P3-7 follow-up should record its sha256 and re-check the UNVERIFIED element list against it.
- `.claude/settings.local.json.bak` is still untracked and not ignored. Stage paths explicitly at the phase commit.
MANUAL ACTION REQUIRED:
- Human: confirm that you placed `datasets/raw/dblp/2026-11-01/dblp-2023-06-28.dtd` yourself, as part of the P3-7 manual download, and disclose it in the phase record. If you did not, treat it as an unexplained write in the repository and route it to incident-responder before the phase commit.
- Human: optionally run `chmod 644` on that file (mode 777, world-writable). It is gitignored and local only.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human gate for Phase 3: accept, record the DTD disclosure, then the phase commit with explicitly staged paths.

VERDICT: APPROVE

No CRITICAL or MAJOR finding. N1 to N6 and finding 16 / P3-4 are closed. One MINOR finding remains (F1). It existed before this repair and does not block.

## Status of N1 to N6 and P3-4

| Item | Status | Evidence |
|---|---|---|
| N1 | CLOSED | Python: `fetch_samples.py:98` uses `flags=re.I \| re.A`. Python test: `test_validate_manifest.py` adds the three P3-15 inputs, written as real `\u` escapes this time. Scala test: `StableIdSpec.scala:445-452`, the same three inputs. The Scala regex `(?i)` was already ASCII-only, so the Scala test is a regression pin. The reported `(?iu)` mutation is plausibly caught: Java's UNICODE_CASE folds ſ→S, ı→I and İ→i. |
| N2 | CLOSED | `StableIdSpec.scala:454-463`: leading, trailing and prefixed U+001C must be rejected; VT and FF are trimmed. The `raw.trim` mutation would strip U+001C (≤ U+0020), and the input would then be accepted, so the test fails under the mutation. |
| N3 | CLOSED | `Hashing.scala:95-96` NFC-normalizes elements before `.distinct.sorted`. `StableIds.scala:306-310` applies NFC to plan keys and values, then removes duplicates and sorts by (key, value). Every list-sorting ID builder goes through `sortedDistinct` (Grep: lines 166, 232, 257, 289, 315, 319 and 324) or the new plan code. The test at `StableIdSpec.scala:465-518` covers evidence, bundle, claim, response, graph edge and plan, with the reviewer's `b` vs `á` case written composed and decomposed. Without NFC, the raw sort puts decomposed `a`+U+0301 (0x61) before `b` (0x62), while composed `á` (0xC3) sorts after `b`, so the test would fail. |
| N4 | CLOSED | `Records.scala:577-581` (bundle), `:610-614` (plan), `:638` (claim) and `:672-676` (response) go through `Checks.recomputed` (`Validation.scala:65-72`). The test at `ValidationSpec.scala:298-317` covers the reviewer's exact input, `plan.copy(parameters = Map("researcherId" -> ResearcherB))`, plus field changes for each record and the U+001F path. |
| N5 | CLOSED | `Records.scala:548` rejects an empty or blank `Some` value. The test at `ValidationSpec.scala:267-284` recomputes the ID for `Some("")`, so only the new rule can reject it. `None` with a matching ID stays valid. |
| N6 | CLOSED | The manifest `:229` crossref `subset_rule` now matches `sample_mode.raw_cache_policy` (`:20-25`). Grep finds no remaining "never stored" or "not stored" under `datasets/`. |
| 16 / P3-4 (under P3-16) | CLOSED | Step-by-step comparison below. |

## P3-16 step order: Scala `normalizeOrcid` (StableIds.scala:107-117) vs Python `norm_orcid` (fetch_samples.py:92-101)

1. **Trim ASCII whitespace.**
   - Scala `trimAsciiWhitespace` (`:88-96`): U+0020, U+0009, U+000A, U+000D, U+000C and U+000B.
   - Python `raw.strip(" \t\n\r\f\v")`: the same six code points.
   - Both trim first and never again. Identical.
2. **Strip the prefix.**
   - Scala: `"(?i)^https?://(www\\.)?orcid\\.org/".r.findFirstIn(t)`, then `substring(p.length)`.
   - Python: `re.sub(r"^https?://(www\.)?orcid\.org/", "", s, flags=re.I | re.A)`.
   - Both are anchored at the start without MULTILINE, so at most one strip.
   - Both are ASCII-only case-insensitive: Java without UNICODE_CASE, Python with re.ASCII. The ſ, ı, İ and Kelvin-sign folds are disabled on both sides.
   - Identical.
3. **Upper-case a final x.** Both use `endsWith("x")` and replace the last character with `X`. Identical.
4. **Require the shape.**
   - Scala: `matches("^[0-9]{4}-[0-9]{4}-[0-9]{4}-[0-9]{3}[0-9X]$")`.
   - Python: `re.fullmatch(r"[0-9]{4}-…[0-9X]", s)` with no flags.
   - Both are whole-string matches with explicit ASCII digit ranges. A trailing line terminator that was not trimmed (U+0085, U+2028) fails on both sides.
   - Identical.
5. **Rejection.** Scala throws IllegalArgumentException and Python returns None. The behaviour is equivalent.

The documentation follows the P3-16 order in all three updated places: the manifest at `:46` and `:299`, and `schemas/orcid.md`. A note, not a finding: the Scala scaladoc (`StableIds.scala:98-106`) lists the right order but still cites only P3-4 and says "case-insensitive" without "(ASCII-only)". The N1 test pins the behaviour.

## New-defect check on the repair

- **`Checks.recomputed`** takes its expected value by name, evaluates it inside `try`, and turns an IllegalArgumentException into a violation. It is correct for the four validators that use it. The four validators that already recomputed IDs before this repair do not use it (F1).
- **`queryPlanId`** is deterministic. It changes nothing for ASCII or already-NFC input. Sorting by (key, value) makes the order total when two keys collide after NFC. See RISKS for the semantic side.
- **The adapted ValidationSpec test** ("a supported claim must cite evidence", `:341-357`) is not weakened.
  - The Supported and Weakened cases still assert the specific text "at least one evidence ID".
  - The Unsupported positive case now carries a recomputed claimId, so it still proves that an Unsupported claim without evidence is valid.
- **Masking.** I checked every `assertRejected` fragment in ValidationSpec against the new message "… does not match the stable ID formula for its fields". None of the earlier tests can now pass because of the new recompute message instead of the rule it targets. The fragments are specific (for example "provenance", "metricVersion" and "evidenceIds"), and none of them is a substring of that message.
- **PublicationTeam.** Its validator (`Records.scala:190`) now compares against an NFC-normalized `sortedDistinct`. Researcher IDs are ASCII by regex, so this has no effect.

## Process and fences

- domain-engineer:
  - It reports Edit-only changes. Mutation reverts were also done with Edit.
  - Formatting ran as `sbt core/scalafmt core/Test/scalafmt`. `sbt core/scalafmt` is allowed by its role tools (`.claude/agents/domain-engineer.md:29`); `core/Test/scalafmt` is not listed, but it has the same scope. This was disclosed.
  - The patch matches the report.
  - "No pinned value changed" is confirmed above.
- dataset-engineer:
  - It reports Edit-only changes and lists only read-only commands (`sed -n`, `grep`, `ls`, `find`, `git status`).
  - Its four changed files match the patch.
  - This time its claim about `\u` escapes is accurate.
- **The orchestrator's DTD observation.** `datasets/raw/dblp/2026-11-01/dblp-2023-06-28.dtd` lies inside dataset-engineer's tree and is gitignored (`.gitignore:46`). In my assessment it bears on no finding, no fence and no part of the validation. The evidence points to a manual acquisition by the human under P3-7, not an agent write:
  - No script in the repository writes that path or file name. `download_dblp.sh` writes `datasets/downloads/dblp.xml.2026-11-01/dblp.dtd` (`:23`, `:141`). `fetch_samples.py` writes only under `raw/sample-cache/`. Grep finds no "2023" or "xml/release" in the scripts.
  - The sibling file `datasets/raw/dblp/2026-11-01/dblp-2026-11-01.xml.gz` exists, uses the same non-script naming, and does not appear in the patch. So it was already in the pre-repair snapshot, unchanged, which suggests the human downloaded it by hand.
  - Neither report nor transcript mentions the file (the orchestrator's grep). Its mtime of 20:29:59 is after dataset-engineer's last edit at 20:27:50.
  - Mode 777 is unusual for an agent's tool write.
  - Neither validator reads `raw/dblp/`, so it does not affect the gate evidence.
  - The human should confirm and disclose it (MANUAL ACTION). If it was not the human, it becomes an incident question.

## FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| F1 | MINOR (existed before this repair) | `modules/core/src/main/scala/org/scholarchain/core/Records.scala:316-317` (CoauthorEdge), `:475-484` (GraphEdge), `:532-540` (EvidenceItem), `:727-729` (RunManifest) | `EvidenceItem.validator.validate(evidence.copy(metricVersion = Some("v\u001f1")))`, or `graphEdge.copy(policyVersion = "p\u001f1")` | `StableIds.*` throws IllegalArgumentException from `Hashing.canonicalString`, so the validator throws instead of returning a violation. This contradicts the contract the repair introduced in `Validation.scala:62-64` ("a violation, not an exception"), which only the four new recomputes follow. `Wire.read` still returns a Left (NonFatal catch, `Validation.scala:106-107`), but with a misleading "cannot parse" message. A loader that calls `validate` directly to route rejects would crash instead of writing the record to its rejected output. | domain-engineer | Re-read all four sites: none is wrapped in `Checks.recomputed` or a try. The guards only cover the pair, window, hash and SHA checks. `nonEmpty("metricVersion", "v\u001f1")` passes, so control reaches `evidenceId` |

## FINDINGS BY OWNER
- domain-engineer: F1 (MINOR, optional; wrap the four older recomputes in `Checks.recomputed` before Phase 4 producers exist)
- dataset-engineer: none
- build-engineer: none
- human: DTD authorship disclosure (gate item, not a finding)

## Relevant paths
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/StableIds.scala
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/Hashing.scala
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/Validation.scala
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/Records.scala
- /home/majorandres/scholarchain/modules/core/src/test/scala/org/scholarchain/core/StableIdSpec.scala
- /home/majorandres/scholarchain/modules/core/src/test/scala/org/scholarchain/core/ValidationSpec.scala
- /home/majorandres/scholarchain/datasets/scripts/fetch_samples.py
- /home/majorandres/scholarchain/datasets/scripts/test_validate_manifest.py
- /home/majorandres/scholarchain/datasets/scripts/download_dblp.sh
- /home/majorandres/scholarchain/datasets/dataset-manifest.yaml
- /home/majorandres/scholarchain/datasets/schemas/orcid.md
- /home/majorandres/scholarchain/datasets/raw/dblp/2026-11-01/dblp-2023-06-28.dtd
- /home/majorandres/scholarchain/docs/agent-runs/phase-03/diff-core-repair-03.patch
- /home/majorandres/scholarchain/docs/agent-runs/phase-03/diff-dataset-repair-03.patch
- /home/majorandres/scholarchain/docs/agent-runs/phase-03/logs/repair-03-validation.log

Note for the user: the aws-api MCP server reports that it is deprecated. The migration guide is https://github.com/awslabs/mcp/blob/main/src/aws-api-mcp-server/MIGRATION.md (already tracked as a Phase 12 item).
