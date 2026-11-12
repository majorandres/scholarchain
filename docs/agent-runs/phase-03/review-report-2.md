STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: ScholarChain Phase 3, repair-02 follow-up, read-only re-review (docs/agent-runs/phase-03/repair-02-prompt.md, "Follow-up"). Checked findings 1 to 17 and P3-4, P3-5 and P3-9 against decisions.md, looked for new defects, checked fences and process, and gave a verdict.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: Reported, not observed. Source: logs/repair-02-validation.log.
- `sbt -batch check` rc=0. Each run reports "Passed: Total 102" twice: StableIdSpec 28, ValidationSpec 29, WireContractSpec 27, ConfigSpec 18, once each for core (Scala 3) and sparkAnalytics (2.12). It ends with "Test marker updated after 9 passing test tasks".
- `validate_manifest.py`: "OK ... shared_dois=5 shared_orcids=6".
- `test_validate_manifest.py`: RESULT: PASS, with 22 ok lines.
- The `.pyc` find printed nothing.
- `git status` shows only `.gitignore` and `build.sbt` modified, and `datasets/`, `modules/`, `docs/agent-runs/phase-03/` and `.claude/settings.local.json.bak` untracked.
- The domain report's old-code run ("Total 99, Failed 8") and its three mutation runs are also reported, not observed.
VALIDATION RESULTS:
- I read every changed file in full, plus the three raw patches, the three reports and the log:
  - StableIds.scala, Records.scala, Configuration.scala and Hashing.scala;
  - all four specs, Samples.scala, and the changed wire JSON files;
  - the manifest, the four scripts, the ORCID sample, `.gitignore`, and the relevant parts of `build.sbt`.
- I checked that no old pin value (695dfd9f, 5fd4cade, ef2f776d, 5d7f077e, ed67f9ea, 26f13f7e) remains anywhere outside docs/.
- The six new pins appear consistently in StableIdSpec and in all seven changed wire files (21 occurrences).
- Every frozen example and Sample that uses a DBLP ID follows the split. `dblp:homepages/...` appears only as a researcher, node, plan parameter or evidence subject. `dblp:conf/...` appears only as a work or evidence subject.
ASSUMPTIONS:
- I cannot compute SHA-256, so I did not recompute any of these values:
  - sc-evidence 3a8ca90d…, sc-gedge b3909048…, sc-plan 99457459…, sc-bundle 0ba32dfb…, sc-claim 064ddad5… and sc-response 74d04865…;
  - the new ORCID sample sha256 828cedbc….
  domain-engineer reports an independent `sha256sum` match for the evidence and plan IDs only. The gedge, bundle, claim and response pins are checked only against the code's own output: the gedge test recomputes through `Hashing.hashedId`. The ORCID sample sha256 is checked by the validator run, which is reported.
- The Python-versus-Scala regex comparison (N1) relies on the documented semantics of Python `re.IGNORECASE` for str patterns and of Java `Pattern.CASE_INSENSITIVE` without `UNICODE_CASE`. I did not execute it.
- P3-4 lists "strip prefix" before "trim", but sample 4 can only pass if trimming comes first. Both implementations trim first and never trim again after stripping, so they agree with each other. Read literally in the decision's order, `https://orcid.org/ 0000-0002-1825-0097` would be accepted. Both implementations reject it. The manifest (line 299) and `schemas/orcid.md` list the steps in the decision's order. The human may want to state the order explicitly.
RISKS:
- No producers exist yet. After Phase 4, any of the MINOR ID-encoding items (N3, N5) would need a v2 prefix to fix.
- The manifest's shared vocabulary (`namespaces."dblp:"`, line 43) still describes `dblp:` only as "DBLP record key, e.g. dblp:conf/x/Y20". It does not state the P3-2 rule that researcher IDs must be `dblp:homepages/...` keys, so Phase 4 producers should read core's rule.
- Python `norm_orcid` does not verify the ORCID check digit. Core's ID builders do. An iD with a bad check digit can therefore reach the ORCID fetch list even though core rejects it. This is outside the P3-4 rule, so I list it as a risk only.
- `.claude/settings.local.json.bak` (the human's) is untracked and not ignored. A `git add -A` at the phase commit would commit it. No path-map row covers it.
MANUAL ACTION REQUIRED:
- Human: stage paths explicitly at the phase commit. Do not use `git add -A`, because of the `.bak` file above.
- Human: confirm the "employments and educations" reading of affiliation names (P3-9), as dataset-engineer asked.
- Human: optionally route N1 to N6 as a MINOR repair round. None of them blocks.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human gate for Phase 3 (accept with the MINOR backlog, or route N1 to N6), then the phase commit.

VERDICT: APPROVE

No CRITICAL or MAJOR finding remains:
- The three MAJOR findings (1 to 3) are closed.
- Every remaining item is MINOR: a residual ORCID divergence on exotic inputs, a weak test, encoding edge cases, and one stale sentence.
- P3-4 / finding 16 is technically OPEN because the two implementations differ on non-ASCII case-folding inputs (N1).

## Status of findings and decisions

| Item | Status | Evidence |
|---|---|---|
| 1 graph edge ID ignores window | CLOSED | `StableIds.scala:212-234`: the window key, or "", is hashed after the policy version. The validator recomputes it at `Records.scala:476-488`. Tests: `ValidationSpec.scala:237-255` and `StableIdSpec.scala:285-315`. The scaladoc refinement note required by P3-1 is at `StableIds.scala:208-210`. |
| 2 evidence ID ignores window and metric version | CLOSED | `StableIds.scala:243-258`: window key then metric version, after the content hash. The validator is at `Records.scala:531-543`. Tests: `ValidationSpec.scala:257-265` and `StableIdSpec.scala:317-342`. |
| 3 chosenId on a non-ACCEPTED decision | CLOSED | `Records.scala:287-289`. One failing case each for CONFLICT, REJECTED and UNRESOLVED at `ValidationSpec.scala:227-235`. The CONFLICT case in the existing test was adjusted at `:216-218`. |
| 4 DBLP researcher versus work | CLOSED | `StableIds.scala:367-382` (`isDblpResearcher` and `isDblpWork`, used by `isResearcherId` and `isWorkId`). Tests: `StableIdSpec.scala:371-380` and `ValidationSpec.scala:267-276`. All frozen examples follow the split. |
| 5 NFC and byte order where IDs are built | CLOSED per P3-2 | `StableIdSpec.scala:382-412`. The two mutations (removing `.map(nfc)`, `compareTo`) are reported as caught. The residual multi-element-list gap is N3. |
| 6 isolation from the real environment | CLOSED | `ConfigSpec.scala:229-242` (`${?PATH}`, empty Map). The `setUseSystemEnvironment(true)` mutation is reported as caught. |
| 7 None wire encoding | CLOSED | `wire/WorkRecordNoOptionals.json` (`"year": null, "venueId": null`). It is checked by `WireContractSpec.scala:36` with `assertEquals(frozen, written)` at `:29`, which fails if None is omitted instead. |
| 8 resolve leaks env | CLOSED | `Configuration.scala:155` `.withOnlyPath(Root)`. Test: `ConfigSpec.scala:244-255`. `scholarchain.conf` references no API-key variable. The only callers of `resolve` are `load` and the tests. `configHash` and `parse` already read the `scholarchain` subtree. |
| 9 queryPlanId k=v ambiguity | CLOSED | `StableIds.scala:303-307`: key and value become separate parts, sorted by key. Test: `StableIdSpec.scala:414-422`. |
| 10 stray .pyc | CLOSED | No `*.pyc` exists in the tree (Glob). `.gitignore:19-21`. Scripts use `-B`, and the harness sets `sys.dont_write_bytecode` (`test_validate_manifest.py:20`). |
| 11 privacy notes overstate | CLOSED for the privacy notes | Manifest `:20-25`, `:189-191`, `:252-254`, `:315-316`; schema notes; README. One stale contradicting sentence remains at manifest `:229` (N6). |
| 12 hardcoded pacing | CLOSED | `fetch_samples.py:340-342` reads the manifest value. `validate_manifest.py:132-134` requires it to be positive. A test case covers it. |
| 13 weak manifest harness | CLOSED | Control case at `test_validate_manifest.py:69-73`. Expected-text assertions at `:75-112`. Each expected string matches the validator's message format. |
| 14 key= position | CLOSED | `validate_manifest.py:30-31` and `:87`. Seven regex cases at `test_validate_manifest.py:114-127`, including mdate first. |
| 15 quarantine overwrite | CLOSED (not executed) | `download_dblp.sh:97-108` and `:127-135`: unique timestamp, PID and counter suffix, `mv -n`, and a check that the source is gone. Only `bash -n`, shellcheck and plan mode were run (reported). |
| 16 ORCID normalizers differ | OPEN (MINOR residual) | The five inputs and the whitespace set now agree. The prefix case-folding still differs on non-ASCII input (N1), and the Scala test cannot detect a revert to `String.trim` (N2). |
| 17 uncited specifics | CLOSED | Manifest `:62` (DBLP license value cut back), `:66`, `:184-187` (UNVERIFIED labels), `:364`. |
| P3-4 | OPEN (MINOR) | As finding 16. See the comparison below. |
| P3-5 | CLOSED | `.gitignore:11-15` (M2) and `:19-21`; `build.sbt` header comment (M3) and core comment (M4). `diff-build-repair-02.patch` changes only comments and the two ignore patterns: no setting, dependency or version. The M4 claim matches `build.sbt:118-125`. |
| P3-9 | CLOSED | `samples/orcid/records_sample.jsonl` holds only `orcid`, `given_names`, `family_name` and `affiliation_names`. `fetch_samples.py:285-304`. Both licence sources are cited at manifest `:265-271`, with the community norms labelled UNVERIFIED. The sample was rebuilt offline (reported: zero requests). |

## P3-4: Scala versus Python, character by character

- **Trim set.** Scala `StableIds.scala:89-90` trims `' ' '\t' '\n' '\r' '\f' '\u000B'`. Python `fetch_samples.py:89` trims `" \t\n\r\f\v"`. These are identical: U+0020, U+0009, U+000A, U+000D, U+000C and U+000B. Both trim only before stripping the prefix.
- **Prefix.** Both use `^https?://(www\.)?orcid\.org/`, anchored and stripped at most once. Scala uses `(?i)`, which is ASCII-only in Java unless `UNICODE_CASE` is set. Python uses `re.I` on a str pattern, which applies Unicode case folding. **They differ (N1).**
- **Final x.** Both use `endsWith("x")` and replace only the last character with `X`. Identical.
- **Shape.** Both use `[0-9]{4}-[0-9]{4}-[0-9]{4}-[0-9]{3}[0-9X]`, with ASCII digits and a full match (Java `matches` with `^...$`, Python `fullmatch`). Identical. A trailing line terminator that is not trimmed fails in both.
- **Rejection.** Scala throws `IllegalArgumentException`. Python returns `None`. The semantics are equivalent.
- **Five samples.** Both sides pass all five (reported): `StableIdSpec.scala:424-443` and `test_validate_manifest.py:49-55`, `:129-135`.

## New defects and other items

**N1 (MINOR, P3-4 divergence).**
- Location: `fetch_samples.py:98` versus `StableIds.scala:85`.
- Failing inputs: `"httpſ://orcid.org/0000-0002-1825-0097"` (U+017F), `"https://orcıd.org/0000-0002-1825-0097"` (U+0131), `"https://orcİd.org/0000-0002-1825-0097"` (U+0130).
- Python's Unicode IGNORECASE matches these letters to `s` and `i`, strips the prefix and returns `0000-0002-1825-0097`. Scala's ASCII-only `(?i)` does not strip, the shape check fails, and the input is rejected.
- Fix: add `re.ASCII` (`flags=re.I | re.A`) in Python, and add one such input as a test on both sides.

**N2 (MINOR, test weakness).**
- Location: `StableIdSpec.scala:440-442`.
- The "ASCII whitespace only" cases use U+00A0 and U+2003. Java `String.trim` does not trim either of them.
- If `trimAsciiWhitespace(raw)` were replaced with `raw.trim` (the old behaviour), every Scala test would still pass. Scala would then accept `"\u001C0000-0002-1825-0097"`, while Python rejects it.
- Fix: add a C0 control case such as U+001C.

**N3 (MINOR, contract gap behind finding 5).**
- Location: `Hashing.scala:45` and `:92`; `StableIds.scala:166`, `:232`, `:257`, `:306`, `:311`, `:315` and `:320`.
- List-valued parts are sorted and de-duplicated on raw strings (`ByteOrder.sortedDistinct`, `sortBy(_._1)`) before `canonicalString` applies NFC.
- Example: `evidenceId(Publication, h, None, None, List("doi:10.1000/b", "doi:10.1000/á"))` and the same call with `"doi:10.1000/á"` give different IDs.
  - The raw sorts put the parts in opposite order (0x62 < 0xC3, but 0x61 < 0x62).
  - After NFC, the canonical strings therefore differ.
  - `isDoi` accepts both forms (`\S+`).
- Researcher, mention and hashed IDs are ASCII by regex, so pairs are unaffected. Evidence subject IDs with non-ASCII DOIs and plan parameter keys are affected.
- Fix: NFC before sorting and de-duplicating. A fix after Phase 4 needs v2.

**N4 (MINOR, existed before this repair).**
- Location: `Records.scala:600-607`.
- The QueryPlan validator checks only the `sc-plan` prefix and never recomputes `planId`. EvidenceBundle (`:572-584`), AnswerClaim and AnswerResponse do not recompute their IDs either.
- Example: `plan.copy(parameters = Map("researcherId" -> ResearcherB))`, keeping the old `planId`, validates. So would a plan whose ID was built with the retired `k=v` encoding.
- Fix: recompute `planId` in the validator, as GraphEdge and EvidenceItem now do.

**N5 (MINOR, introduced by the new encoding).**
- Location: `StableIds.scala:256` and `Records.scala:544-553`.
- `metricVersion = Some("")` and `None` both hash as "", and the validator accepts `Some("")`.
- Two items that differ only in that field share an ID, so an idempotent loader's stored value flips between null and "".
- Fix: reject an empty `metricVersion` when it is present.

**N6 (MINOR, finding 11 residual).**
- Location: `dataset-manifest.yaml:229` (crossref `subset_rule`).
- It says "Abstracts are never stored.", which contradicts `sample_mode.raw_cache_policy` (`:20-25`) and the crossref privacy note (`:254`): the cache keeps abstracts.

## Fences

- **domain-engineer.** Every patch header in `diff-core-repair-02.patch` is under `modules/core/`. Hashing.scala was edited and restored during the mutation runs and is absent from the patch, which matches the report's claim that it is byte-identical. All three mutations are reverted in the current files:
  - `Configuration.scala:154` is `false`;
  - `Hashing.scala:100` uses `ByteOrder.compare`;
  - `Hashing.scala:45` keeps `.map(nfc)`.
- **dataset-engineer.** Every header in `diff-dataset-repair-02.patch` is under `datasets/`.
- **build-engineer.** Only `.gitignore` and `build.sbt` changed: comments plus two ignore patterns. No setting, dependency or version changed, and `project/Dependencies.scala` was not touched.
- No ownership violation.

## Fail-before claims

These are plausible on reading the old code:
- **Findings 1, 2, 3, 4, 8 and 9.** On the old code, `assertRejected` returns no violation, or the IDs are equal.
- **Finding 16.** Input 2 fails on the old case-sensitive prefix.
- **Findings 5 and 6.** These tests pin existing behaviour, so they pass on the old code. The reported mutations would make them fail.
- **Finding 7.** This is a freeze, and the report says so.
- The tests that call the new signatures cannot compile against the old code. The report discloses this.

## Process items

- **Python heredoc (domain-engineer).** domain-engineer wrote its first batch of test additions with a `python3` heredoc, which breaks its law 6 (`.claude/agents/domain-engineer.md:47`). Impact is low:
  - the content is fully visible as `+` lines in the orchestrator's patch (for example `diff-core-repair-02.patch:411`, `:425`, `:722`);
  - the files are inside modules/core;
  - scalafmt was later run, and `sbt check` includes the format check (reported).
  The guard cannot see writes made by an interpreter (known limit 1), so the fence was not enforced for those writes. The lapse was self-disclosed.
- **Shell writes (dataset-engineer).** dataset-engineer ran `sed -i` on five files and `rm -r datasets/scripts/__pycache__` through Bash. Its law 7 (`dataset-engineer.md:44-45`) allows only Write or Edit, or its own scripts' outputs. The `rm` carried out decision P3-3 and cannot be done with Write or Edit. The `sed -i` is an undisclosed deviation, though the command is listed. Both stayed inside `datasets/**`, and the effects are in the patch.
- **Dataset report inaccuracy.** The dataset report says the NBSP and Arabic-Indic test inputs are written as `\u` escapes in the file. They are raw characters (`test_validate_manifest.py:134-135`; Grep found no `\u0`). No behavioural impact.
- **Build-engineer's sbt run.** build-engineer's `sbt check` at 19:42 reports 88 tests, the old counts, so it predates the domain test additions. The three agents ran in parallel on one tree. The only evidence for the combined tree is the orchestrator's log (102 tests per cross-build). build-engineer also wrote its change from the task message without reading decisions.md. Its output still matches P3-5.

## FINDINGS (ranked, most severe first)

| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| N1 | MINOR | `datasets/scripts/fetch_samples.py:98` vs `modules/core/.../StableIds.scala:85` | `"httpſ://orcid.org/0000-0002-1825-0097"`, or `orcıd` / `orcİd` | Python accepts and Scala rejects, so P3-4's single rule is not identical on every input | dataset-engineer (add `re.ASCII`); domain-engineer (add the matching Scala test) | Re-read both regexes and flags. Python 3 IGNORECASE folds ſ→s and ı/İ→i; Java `(?i)` is ASCII-only |
| N2 | MINOR | `StableIdSpec.scala:440-442` | Mutation `trimAsciiWhitespace(raw)` → `raw.trim` | All tests still pass, so a revert that diverges from Python on C0 controls (`"\u001C…"`) goes undetected | domain-engineer | `String.trim` trims only ≤U+0020, so it trims neither U+00A0 nor U+2003 |
| N3 | MINOR | `Hashing.scala:45,92`; `StableIds.scala:232,257,306` | `evidenceId(..., List("doi:10.1000/b","doi:10.1000/á"))` vs the same with `"á"` | NFC-equivalent inputs give different IDs, because sorting happens before NFC | domain-engineer | Traced byte order: 0x62<0xC3 and 0x61<0x62 give opposite part orders after NFC |
| N4 | MINOR | `Records.scala:600-607` | `plan.copy(parameters = Map("researcherId" -> ResearcherB))` with the old `planId` | A mismatched or stale `planId` validates. Bundle, claim and response IDs are not recomputed either | domain-engineer | Re-read the validator: prefix check only. This existed before the repair |
| N5 | MINOR | `StableIds.scala:256`; `Records.scala:544-553` | EvidenceItem with `metricVersion = Some("")` vs `None`, all else equal | Same evidence ID, both valid; the stored field flips on upsert | domain-engineer | `getOrElse("")`; no check for an empty `metricVersion` |
| N6 | MINOR | `datasets/dataset-manifest.yaml:229` | Read against `:20-25` and `:254` | Stale "Abstracts are never stored" contradicts the cache policy that finding 11 fixed | dataset-engineer | Grep: the only remaining "never/not stored" |

## FINDINGS BY OWNER
- domain-engineer: N1 (the Scala test), N2, N3, N4, N5
- dataset-engineer: N1 (the fix), N6
- build-engineer: none

## Relevant paths
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/StableIds.scala
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/Records.scala
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/Hashing.scala
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/Configuration.scala
- /home/majorandres/scholarchain/modules/core/src/test/scala/org/scholarchain/core/StableIdSpec.scala
- /home/majorandres/scholarchain/modules/core/src/test/scala/org/scholarchain/core/ValidationSpec.scala
- /home/majorandres/scholarchain/modules/core/src/test/scala/org/scholarchain/core/ConfigSpec.scala
- /home/majorandres/scholarchain/modules/core/src/test/resources/wire/WorkRecordNoOptionals.json
- /home/majorandres/scholarchain/datasets/scripts/fetch_samples.py
- /home/majorandres/scholarchain/datasets/scripts/test_validate_manifest.py
- /home/majorandres/scholarchain/datasets/scripts/validate_manifest.py
- /home/majorandres/scholarchain/datasets/scripts/download_dblp.sh
- /home/majorandres/scholarchain/datasets/dataset-manifest.yaml
- /home/majorandres/scholarchain/datasets/samples/orcid/records_sample.jsonl
- /home/majorandres/scholarchain/.gitignore
- /home/majorandres/scholarchain/build.sbt