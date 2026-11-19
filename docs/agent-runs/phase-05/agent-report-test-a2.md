STATUS: BLOCKED-ON (entity-resolution-engineer). My three E1 test updates are done and green. `sbt check` is not green because of two entityResolution specs, so the marker was not updated.
OWNER: test-engineer
WORK ORDER: Phase 05, Part A, wave A2 follow-up. Update ADV-4.11, ADV-5.06 and ADV-10.02 to the decided E1 and E2 behaviour.

FILES CREATED: none
FILES MODIFIED (Write/Edit only, tests/** only):
- /home/majorandres/scholarchain/tests/adversarial/DuplicateIdentifierSpec.scala
- /home/majorandres/scholarchain/tests/adversarial/CommonNamesSpec.scala
- /home/majorandres/scholarchain/tests/adversarial/SpilledCollapseSpec.scala

COMMANDS RUN:
- `sbt "integrationTests/testOnly ...DuplicateIdentifierSpec ...CommonNamesSpec ...SpilledCollapseSpec"`: 28 passed, 0 failed.
- The same SpilledCollapseSpec run with the mutation (see Exposed defects).
- `sbt check` three times (the last, after the scalafmt fix, wrote check3.log).
- `sbt integrationTests/test`.
- One Bash call was blocked by the guard on a `set` inside a grep pattern (K2). A second was blocked because the command text named the test-run marker file (M1). I reran each as a simpler command. No workaround.

TEST RESULTS:
- Observed counts:

| Project | Passed | Failed |
|---|---|---|
| core | 172 | 0 |
| entityResolutionKeys | 57 | 0 |
| entityResolution | 113 | 2 |
| hadoop | 201 | 0 (not rerun by me; figure from the A2 report; no hadoop file changed) |
| integrationTests | 132 | 0 |

- `integrationTests` was run alone after `sbt check` stopped at the entityResolution failure. Before this change, integrationTests had 3 failures out of 130.
- The marker `.claude/.last-test-run` was NOT updated, because `sbt check` did not pass.
- Failing entityResolution specs, names only:
  - `PolicySpec` ("the policy file is frozen: a change needs a new policy version", PolicySpec.scala:122)
  - `ResolveSpec` ("summary.json holds counts per path and outcome, the unresolved rate and the histogram", ResolveSpec.scala:219)
- The A2 report listed 4 failing specs. Only these 2 failed in my run.

VALIDATION RESULTS:
- The first `sbt check` failed on scalafmt for CommonNamesSpec.scala. I shortened four long lines by hand with Edit. scalafmtCheck then passed.

Counts and what changed in each test:
1. **ADV-4.11 (DuplicateIdentifierSpec)**, now "E1: an ID-less mention gets no external-ID entry, only its exact dblpname key; non-DBLP mentions get none".
   - Every ID-less DBLP mention has exactly one index entry, `dblpname:<rawName>`, so no orcid, doi or other ID is fabricated.
   - Every DBLP mention has exactly one `dblpname` key.
   - OpenAlex mentions have none.
   - `DBLPNAME_MENTION_KEYS` equals the number of DBLP mentions.
   - `DBLPNAME_EXCLUDED_MENTION_NAMES` is 0.
   - There is no `dblpname:Wei Wang` group.
   - The original check that the two ORCID mentions keep the names "Wei Wang 0001" and "Wei Wang 0002" is kept.
   - New ADV-4.11b covers a non-person name, with its own small J01 and J03 run. A disambiguation page "Pin Chen" gets no `dblpname` key and is counted as an excluded mention name. A mention and a person homepage with the exact name "Real Person" share one `dblpname` group (MENTION and RESEARCHER).
2. **ADV-5.06 (CommonNamesSpec).** I found the reason for 415: it is the new `dblpname` keys only. There are 412 DBLP mentions, each getting one key, plus 3 ORCID entries (X twice, Z once). 412 + 3 = 415. This test did not need `--non-person-homepages` to pass, because the library `run(...)` defaults it to Nil. The CLI requires it.
   - ADV-5.06a is new: without non-person pages, the index has 412 `dblpname` keys, 3 ORCID entries and 415 entries in total.
   - ADV-5.06 now builds a J01 disambiguation page for the bare name "Wei Wang" and passes its `non-person-homepages/` to J03.
     - 202 bare "Wei Wang" mentions are excluded (200 plus 2 in paper Four).
     - 210 keys are indexed, plus 3 ORCID entries, so 213 index entries in total.
     - `dblpname:Wei Wang` is absent from the index.
     - `Wei Wang 0001` has 4 keys and `Wei Wang 0002` has 2.
     - J04 exact matches are exactly `dblpname:Wei Wang 0001`, `dblpname:Wei Wang 0002` and `orcid:X`. There are no conflicts.
     - The ORCID group is still exactly S1 and S2.
     - S4 (0001, no ORCID) joins only the exact-name group.
     - No bare-name mention is in any group.
     - UNMATCHED_KEYS is 205.
3. **ADV-10.02 (SpilledCollapseSpec), scenario C.** I gave u the name "... 0001" and w the name "... 0002". p and q keep the base name and the ORCID.
   - Blocking strips the suffix, so p, q, u and w still block together.
   - ADV-10.00 gets a new fixture guard. In each scenario C, u and w are in no exact group. Every exact group of p is exactly {p, q}, and the `orcid:` group exists.
   - Everything E15 required in A0 is kept: p and q present, the collapse at the finer level, the `{p,u}` or `{q,u}` block, the comparison with collapse disabled, and `EXACT_GROUP_MEMBERS_COLLAPSED` of at least `scenarios`.
   - I did not change scenarios A and B. They pass, but their no-ID mentions share the exact name, so their dblpname groups exceed the cap-2 groups. They still pass for their intended reasons, so I left them. If you want them cleaned the same way, say so.

Coverage by requirement:
- E1: ADV-4.11, 4.11b, 5.06, 5.06a, and ADV-10.00 (scenario C guard).
- E2: not touched; J06 is not in these three specs.
- P4-21: ADV-10.02, still failing on mutation (below).
- ADV-4 and ADV-5: nothing merged by name.

Exposed defects:
- None in production code.
- Mutation evidence for ADV-10.02, as you asked. I temporarily pointed the "collapse on" J05 run at `exactRoots = Nil`, instead of `List(j04.outputPath)`. The result:

```
==> X SpilledCollapseSpec.ADV-10.02 (P4-21) p and q reach the same finer-level block and the exact pair collapses there
munit.FailException: tests/adversarial/SpilledCollapseSpec.scala:236 assertion failed
236:    assert(run._2.counter("EXACT_GROUP_MEMBERS_COLLAPSED") >= scenarios.toLong)
[error] Failed: Total 4, Failed 1, Errors 0, Passed 3
```

- I then restored the file; `TEMP-MUTATION` count is 0. The unmutated spec passes.

ASSUMPTIONS:
- The blocking key strips the four-digit suffix. This was confirmed by scenario C passing, not only by reading Names.scala.
- A dblpname group and an ORCID group with the same members, p and q, is acceptable.

RISKS:
- Residual risk: `sbt check` stops at the first failing project, so I confirmed integrationTests with a separate run, not inside `check`.
- Residual risk: scenarios A and B still rely on cap-2 truncation of larger dblpname groups. That is not wrong, but it is less clean than C.
- The bare-name exclusion in ADV-5.06 depends on the J01 non-person page keeping its author names in the details field `author`. A change to that field would fail the test, which is intended.

MANUAL ACTION REQUIRED: none.

BLOCKED-ON OWNER: entity-resolution-engineer.
BLOCKED-ON EVIDENCE: entityResolution/test, 2 of 115 failed: `PolicySpec` (PolicySpec.scala:122) and `ResolveSpec` (ResolveSpec.scala:219). Log: /tmp/claude-1001/-home-majorandres-scholarchain/b9dd18bd-c936-4158-8e31-8ef815356e38/scratchpad/check3.log. That agent's work was still in progress.

NEXT GATE: once entity-resolution-engineer's specs are green, rerun `sbt check` and confirm it updates the marker. integrationTests is already green at 132 passed.
