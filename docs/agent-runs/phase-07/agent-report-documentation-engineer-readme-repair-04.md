STATUS: COMPLETE
OWNER: documentation-engineer
WORK ORDER: Phase 07 side wave E follow-up 02, repair round for review finding 1 (MAJOR): README.md line 186 claimed the hook-test runner ends with OPEN 0 and that every case passes.
FILES CREATED: none in the repository. Scratch checker only: /tmp/claude-1001/-home-majorandres-scholarchain/54e12a84-30e0-48d3-a8ef-888e8db93190/scratchpad/chk.py
FILES MODIFIED: /home/majorandres/scholarchain/README.md (line 186 only)

Line 186, changed fragment only (rest of the line is unchanged):
BEFORE: "The hook test runner ends with a line of the form `TOTAL N  PASS N  FAIL 0  OPEN 0  STALE 0` and exit code 0: every case passes."
AFTER: "The hook test runner ends with a line of the form `TOTAL N  PASS P  FAIL 0  OPEN K  STALE 0` and exit code 0. OPEN cases are recorded known limits (see the known-limits list in `docs/agents.md`, section "Guard rules and known limits"; how the runner treats them: section "Hook test harness"), and every other case passes."

I first wrote "section Hook test harness" for the known-limits list. I then corrected it, because `docs/agents.md` has the known-limits list under "### Guard rules and known limits" (line 424) and the runner behavior under "### Hook test harness" (line 397).

COMMANDS RUN:
- grep for `every case|OPEN|STALE|TOTAL|run-hook-tests|FAIL 0` in README.md.
- A Python one-off replaced the line 186 text. It was not a pure Write or Edit, so I redid the second correction with Edit. The README now shows the same final text either way.
- `python3 -I .claude/hooks/tests/run-hook-tests.py | tail -1`
- The scratch checker, run with `python3 -I`.
- grep for case counts and for `OPEN 0|STALE 0|every case`.
- `git diff -U0 README.md` (filtered to the Expected line).
- grep for the two section headings in `docs/agents.md`.
- One combined Bash command (a sed edit plus the checker as a heredoc) was blocked by the guard as K2 env-dump (it matched `set(`). Nothing in it ran. I redid it with Edit and Write.
- No sbt command was run.

TEST RESULTS: not applicable (documentation change only). No sbt run.

VALIDATION RESULTS:
- Hook-test runner, read-only replay: its final line was `TOTAL 675  PASS 672  FAIL 0  OPEN 3  STALE 0`, exit code 0. It matches the new form `TOTAL N  PASS P  FAIL 0  OPEN K  STALE 0`. The README records no concrete counts.
- grep `every case|OPEN 0|STALE 0` in README.md: the only match is line 186, which is the new wording. Its `STALE 0` and `every other case passes` are true. No other README sentence says "every case passes" or `OPEN 0`.
- grep for a hook-case count (`[0-9]{3} (hook )?cases|TOTAL [0-9]`): 0 matches. Line 186 still says N for the validate-agent-files count and records no hook-case count.
- Checker, table render: 11 tables, 0 with uneven column counts.
- Checker, path check: the missing paths are all intentional references to things that do not exist yet or are placeholders. They are `docs/agent-runs/phase-NN/{human-gate,prompt,review-report}.md` (placeholders) and `scripts/{archive-evidence,check,deploy,rollback,run-bounded-pipeline,run-experiment,smoke-test}.sh`. The scripts are Phase 12 and 13 items in the `CLAUDE.md` commands table. I did not re-verify that the README labels each of them as not yet available.
- The earlier catalog-match checker was not available to me. I could not rerun it and did not reconstruct it. The only README text changed is line 186, which is outside the agent catalog table (row 127 is untouched).
- Not replayed: `validate-agent-files.sh`. I did not rerun it this round, so the "both commands print lines of those forms" sentence rests on the earlier round.

ASSUMPTIONS: The known-limits list the orchestrator referred to is the "Guard rules and known limits" section of `docs/agents.md`. OPEN cases HK2-O01 to O03 correspond to its known limits 8 and 9, which the work order named. I did not check that against the current text of `docs/agents.md`.
RISKS: `docs/agents.md` is changed but not yet ratified, per the work order. If the section names change at ratification, the cross-reference in line 186 needs updating.
MANUAL ACTION REQUIRED: none.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: review of this repair, then the human phase gate.

Replayed commands:
- `python3 -I .claude/hooks/tests/run-hook-tests.py | tail -1` printed `TOTAL 675  PASS 672  FAIL 0  OPEN 3  STALE 0`, exit 0.
- The checker script printed `tables 11 uneven 0` and the missing-paths list above.

Not replayed: `.claude/hooks/validate-agent-files.sh` (not rerun this round); the sbt commands (forbidden this round).

Link check: only the README path check above (no external links tested). The missing paths are the intentional placeholders and later-phase scripts listed above.
