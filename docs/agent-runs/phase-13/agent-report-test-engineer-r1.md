STATUS: COMPLETE
OWNER: test-engineer
WORK ORDER: Phase 13 repair round, gate rerun (r1): scripts/check.sh and a runtime masking check of sc_mask_registry
FILES CREATED: none in the repository. The only file I wrote is the test script /tmp/claude-1001/p13-r1/mask-test.sh. Logs are in /tmp/claude-1001/p13-r1/. I also created the directory /tmp/claude-1001/p13-r1/x for XDG_RUNTIME_DIR.
FILES MODIFIED: none
COMMANDS RUN:
- mkdir -p /tmp/claude-1001/p13-r1/x
- XDG_RUNTIME_DIR=/tmp/claude-1001/x bash scripts/check.sh, run in the background with output in /tmp/claude-1001/p13-r1/r1-check.log. The last line of the log is rc=0.
- bash /tmp/claude-1001/p13-r1/mask-test.sh
- Read-only grep, tail and ps commands to read the log and the function, and to check for leftover processes.
TEST RESULTS:
Step 1, scripts/check.sh, rc=0. Its lines:
- CHECK-GATE 1 agent-system PASS
- CHECK-GATE 2 shell PASS (it now also covers the experiments/** and load-tests/** shell files)
- CHECK-GATE 3 terraform PASS
- RESULT: PASS 6 manifest(s) valid
- CHECK-GATE 4 schemas PASS
- CHECK-GATE 5 sbt-check PASS
- CHECK-RECORD /tmp/scholarchain-records/check-record.json result=PASS
- RESULT: PASS every gate passed

sbt totals, from the final "Passed: Total" line of each project in the Gate 5 run. Failed and Errors were 0 on every line:
- 360, 212, 396 (1 ignored), 57, 451, 123, 510, 375 and 201 tests passed, in that order.
- The 50-test line (1 ignored) came before the repeated 360, 212, 396, 57, 451, 123, 510, 375 and 201 lines. The log does not name the project behind each line, so I cannot map the totals to projects.
- The log has nine "Total 0" lines for projects with no tests. They came from the Gate 5 run.
- Ignored in total: 2 lines show 1 ignored (396 and 50). The 396 line appears twice.
- Failed 0 and Errors 0 everywhere. There was no [error] line.

Step 2, masking check, runtime: PASS. I wrote /tmp/claude-1001/p13-r1/mask-test.sh with the Write tool. It sources scripts/lib/common.sh by absolute path and feeds synthetic text through sc_mask_registry. The guard did not block it. I used only the FAKE account 123456789012 and made no AWS call.

| Input line | Output line |
|---|---|
| arn:aws:iam::123456789012:role/x | arn:aws:iam::<account-id>:role/x |
| scholarchain-raw-123456789012-us-east-1 | scholarchain-raw-<account-id>-us-east-1 |
| 123456789012.dkr.ecr.us-east-1.amazonaws.com/x | <registry>/x |
| 123456789012-123456789012 | <account-id>-<account-id> |
| no number on this line | no number on this line (unchanged) |

- The output contains no 123456789012.
- The output contains <account-id>.
- The plain line is unchanged.
- The script printed PASS and exited 0.
- The ECR host becomes <registry> rather than <account-id>. The function documents this. The account number is still gone.
- Both numbers in the "one character apart" line are masked, because the function runs the account substitution twice.

Step 3: a final ps for java, sbt and ServiceMain, run after check.sh exited, showed no process. An earlier ps, taken while check.sh was still running, showed java processes. Those belonged to the run and were gone at the end.
VALIDATION RESULTS: All five check.sh gates passed. The masking check passed. No gate failed, so I have no failure to route.
ASSUMPTIONS: The "Total 0" and "Ignored 1" lines are as the log prints them. I did not trace them to individual projects.
RISKS: The masking test covers one synthetic sample. It does not cover real Terraform or AWS output, which has other shapes, such as 12-digit numbers glued to letters. By design those are not masked, because they are alphanumeric runs such as hex digests.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer review of the repair round, then the human gate.

Counts: sbt passed, failed and skipped per project are the totals listed above, with 0 failed and 0 errors, and the 2 ignored tests (the 396 and 50 lines). Gate 4 reports 6 manifests valid.
Coverage by requirement: review finding 4 (a runtime check of sc_mask_registry) is covered. The Gate 2 extension to experiments/** and load-tests/** shell files passed.
Exposed defects: none.
Residual risk: as above.
