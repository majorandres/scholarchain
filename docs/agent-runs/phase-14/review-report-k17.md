STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 14, decision K17. Read-only review of the uncommitted change to `scripts/emr/er-resolve.sh` and `infra/terraform/README.md` (Java 17 binary selection and version gate).
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: Reported, not observed. The author says no wrapper or shell test harness exists, and that they checked the gate with throwaway stubs outside the repository. Those stubs are not in the repo, so I could not check them. I confirmed that no harness exists: the only file under `scripts/**` with "test" in its name is `scripts/smoke-test.sh`. `scripts/check.sh` gate 2 runs only `bash -n` and shellcheck on `scripts/emr/*.sh` (lines 12, 118, 120). I did not see either of them run.
VALIDATION RESULTS: I read in full `/home/majorandres/scholarchain/scripts/emr/er-resolve.sh` and `/home/majorandres/scholarchain/scripts/emr/fetch-and-run.sh`, `/home/majorandres/scholarchain/infra/terraform/README.md` lines 455-484, the failure handling in `/home/majorandres/scholarchain/infra/terraform/modules/workflow/main.tf` (lines 23-38), and searched `scripts/**` and `infra/terraform/**` for `java`. Findings by review point:
- Version parsing. I traced the regex at line 164 against these first lines: `openjdk version "17.0.13" 2024-10-15 LTS` gives 17; `openjdk version "1.8.0_402"` gives 8 and fails; `java version "21" 2023-09-19 LTS` gives 21; `java version "21.0.1"` gives 21; `openjdk version "17-ea"` / `"17-internal"` gives 17; `openjdk version "1.8.0-adoptopenjdk"` gives 8. All are correct. When a `Picked up ...` line comes first, the gate fails closed; see finding 1.
- nounset and pipefail. `${JAVA_HOME:-}` is guarded, and `${JAVA_HOME}` is read only after the `-n` test passes, because `&&` short-circuits inside `[[ ]]` (line 153). `${BASH_REMATCH[3]:-}` is safe. `|| true` inside the command substitution (line 161) stops a non-zero `-version` from aborting the script under `set -e`. The non-numeric check comes before `-lt` and short-circuits (line 170). A bare `java` that is missing is refused at line 157. I found no unbound-variable or errexit hazard.
- Ordering. The gate is in STEP 1 (lines 149-173). It runs before `mktemp`, the jar download, the destination listing and the S3 copy-in, so it fails before any costly work.
- Exit code. `fail ... 2` matches the existing precedent at line 286. The state machine treats every non-zero step the same way: `ActionOnFailure = CANCEL_AND_WAIT` and `Catch States.ALL` in `modules/workflow/main.tf` lines 28 and 37-38. `fetch-and-run.sh` passes the wrapper's exit code through (line 45). So 1 versus 2 has no effect on control flow. Header drift is in finding 2.
- Launch line (lines 281-282). It still has `timeout "${left_s}"`, `-Xmx${heap_mb}m`, `-XX:+ExitOnOutOfMemoryError`, and the `124` and `137/3` handling at lines 284-289. Only `java` became `"${java_bin}"`.
- Other bare `java` calls. There are none in `scripts/**` outside `er-resolve.sh` (`fetch-and-run.sh`, `hadoop-job.sh` and all stage-args JSON). Under `infra/terraform/**`, the only `java` command is `var.java_command` in `modules/runtime_compute/variables.tf:205-209`. That is the ECS container entrypoint, not a command on an EMR node.
- README sentence (lines 470-473). It is accurate. The selection order matches lines 151-158. "stops before any download when the major version is below 17" is true, because the gate is in STEP 1, before the STEP 2 fetch.
- Secrets and hardcoded values. None were added. The fixed path `/usr/lib/jvm/jre-17/bin/java` is the human's decision. Its fallback is safe: when JAVA_HOME or PATH resolves to Java 8, the gate fails closed and the step never launches on the wrong JVM.
ASSUMPTIONS: The `java -version` output forms come from known OpenJDK and Corretto launcher behaviour. I did not observe them on the node. I took the background facts (Java 8 on PATH, Java 17 at the fixed path) as given.
RISKS: The version gate has no test in the repository. The author's stub check is unverified. CLAUDE.md's rule that every behaviour change ships with a failing-first test is not met here. The human scoped requirement 3 to "if a harness exists", so I report this as a risk, not a finding. `run-bounded-pipeline.sh` computes the wrapper sha256 from a clean tree, so this change cannot run until the human commits it.
MANUAL ACTION REQUIRED: none from review. The human decides whether to accept the MINOR findings or route them.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human phase-14 review of decision K17, then the human commits so the wrapper sha256 matches, then a bounded EMR rerun by the human.

VERDICT: APPROVE

FINDINGS (ranked, most severe first)
| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MINOR | /home/majorandres/scholarchain/scripts/emr/er-resolve.sh:161-164 | The step environment sets `_JAVA_OPTIONS`, `JAVA_TOOL_OPTIONS` or `JDK_JAVA_OPTIONS` (for example `_JAVA_OPTIONS=-Xss4m`). Java 17 then prints `Picked up _JAVA_OPTIONS: -Xss4m` first and `openjdk version "17.0.13" ...` second. Line 162 keeps only the first line (`${java_out%%$'\n'*}`), so the regex never sees the version line. | `java_major` stays empty, and the gate exits 2 with "not Java 17 or newer (version line: Picked up ...)" on a valid Java 17. This is a false failure. It fails closed and before any costly work, and nothing in this repo sets those variables today. The fix would be to match the `version "` line anywhere in `java_out` instead of only the first line. | infra-engineer | Re-read lines 161-170. Searched the repo for `JAVA_TOOL_OPTIONS` and `_JAVA_OPTIONS`: they appear only in `build.sbt` comments, so no EMR configuration or bootstrap sets them. |
| 2 | MINOR | /home/majorandres/scholarchain/scripts/emr/er-resolve.sh:42-44 (and 171) | Java below 17. Line 171 prints `RESULT: FAIL ...` and exits 2. | The header's exit-code contract defines 2 as "REFUSED", and its list of causes does not name the Java version gate. Line 40 also says the last line is PASS or FAIL. The text and the code disagree, but line 286 already sets this precedent, and the state machine handles every non-zero exit the same way (`workflow/main.tf:28,37-38`). The impact is documentation only: an operator reading the header may expect `RESULT: REFUSED` for exit 2. | infra-engineer | Re-read lines 40-44, 71-78, 171 and 286, and `workflow/main.tf` lines 23-38. |
| 3 | MINOR | /home/majorandres/scholarchain/scripts/emr/er-resolve.sh:18; /home/majorandres/scholarchain/infra/terraform/README.md:473 | Reading the header or the README. | Line 18 of the header is about 170 characters, against roughly 110 for the lines around it. The K17 note splits step 2's sentence, so "(no --run-id and no --adjudications ...)" now trails the Java note. README line 473 is also much longer than the lines around it. This is a readability issue only; shellcheck does not check line length. | infra-engineer | Re-read header lines 16-19 and README lines 470-473. |

FINDINGS BY OWNER
infra-engineer: 1, 2, 3

---
## Re-check (round 2, after infra-engineer's fixes), verbatim

STATUS: COMPLETE
OWNER: code-reviewer
WORK ORDER: Phase 14, decision K17, re-check. Re-review the revised uncommitted change to `scripts/emr/er-resolve.sh` (the header, the exit-code contract, and the STEP 1 java gate) and `infra/terraform/README.md` (the K17 sentence) against my three earlier MINOR findings, and check the new loop for regressions.
FILES CREATED: none
FILES MODIFIED: none
COMMANDS RUN: none (no shell tool)
TEST RESULTS: Reported, not observed. The author reports stub checks run outside the repository for these cases: j8, garbage, j17, a "Picked up" line then 17, and a "Picked up" line then 1.8. I cannot verify them, and they are not in the repository. No wrapper test harness exists. `scripts/check.sh` gate 2 runs only `bash -n` and shellcheck, and I did not see either run.
VALIDATION RESULTS: I re-read `/home/majorandres/scholarchain/scripts/emr/er-resolve.sh` lines 1-200 and searched it for `java_bin`, `ExitOnOutOfMemoryError` and `line`. I re-read `/home/majorandres/scholarchain/infra/terraform/README.md` lines 464-479.

Earlier findings:
- Finding 1 (the "Picked up" line causes a false failure) is fixed. Lines 168-177 scan every line and stop at the first one that matches `version "N[.M]`. Traced: a `Picked up _JAVA_OPTIONS: -Xss4m` line, then `openjdk version "17.0.13" ...`, gives major 17 and passes. A "Picked up" line, then `openjdk version "1.8.0_402"`, gives major 8 and fails. When nothing matches, lines 178-180 fall back to the first output line for the message, and line 182 prints `none` when that is empty.
- Finding 2 (the header's exit-code contract did not describe the gate) is fixed. Header lines 43-47 now say that the java gate and resolve's refusal print `RESULT: FAIL` and exit 2. That matches lines 182 and 297 (`fail ... 2`). No exit code changed in the code.
- Finding 3 (overlong lines) is fixed in the script header: lines 16-20 are rewrapped to about 110 characters, and the run-ID parenthetical is back in step 2's sentence. The README rewrap produced a new long line; see residual finding 1.

Regression checks on the new loop:
- nounset: `read -r line` assigns `line`, to an empty string at end of input, before `[[ -n "${line}" ]]` runs, so `line` is never unbound. `${BASH_REMATCH[3]:-}` and `${java_line:-none}` are guarded. `line` is used nowhere else in the script.
- errexit: a failing `while` condition and an `[[ ]]` test used as an `if` condition do not trigger errexit. `|| true` inside the command substitution at line 165 stops a non-zero `-version` from aborting the script.
- pipefail: the block has no pipeline, because the input is a here-string, not a pipe.
- Empty output: the here-string yields one empty line, which does not match. `java_line` falls back to an empty string, so the message says "version line: none", and the script exits 2.
- No trailing newline: a here-string always appends a newline, so the last line is still read. The `|| [[ -n ... ]]` branch is redundant but harmless.
- Version line not first: handled. The loop takes the first matching line wherever it is.
- False major from a non-version line: possible only through an options value that the JVM echoes. See residual finding 2.

Other checks:
- The launch line (line 292) still has `timeout "${left_s}"`, `-Xmx${heap_mb}m` and `-XX:+ExitOnOutOfMemoryError`.
- The gate still runs in STEP 1, before `mktemp` and every download.
- The README sentence (lines 470-474) is still accurate.
- No secret, account ID or environment-specific value was added.
ASSUMPTIONS: The JVM output forms come from known OpenJDK and Corretto behaviour. I did not observe them on the node. Bash `read` sets its variable to an empty string at end of input, which is documented bash behaviour.
RISKS: There is no in-repository test of the gate. The author's stubs are unverified. The human scoped requirement 3 to "if a harness exists", so I record this as a risk, not a finding. Header line 41 still says the last line is `RESULT: PASS or RESULT: FAIL` and does not mention `REFUSED`. That wording predates this change and was not part of the fix.
MANUAL ACTION REQUIRED: none from review. The human decides whether to accept the residual MINOR findings.
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Human phase-14 review of K17, then the human commits so the wrapper sha256 matches, then a bounded EMR rerun by the human.

VERDICT: APPROVE

FINDINGS (ranked, most severe first)
| # | Severity | File:line | Failing input | Impact | Owning agent | Verification |
|---|---|---|---|---|---|---|
| 1 | MINOR | /home/majorandres/scholarchain/infra/terraform/README.md:474 | Reading the README. | The rewrap moved the S3 URI onto a line that is about 150 characters long ("refuses a destination prefix that already holds objects, copies the output back to `s3://<curated>/<resolved prefix>/er-resolve/snapshot=<s>/run=<seg>/`"). The lines around it are about 110. This is cosmetic only. Earlier finding 3 is fixed in the script but has this residue in the README. | infra-engineer | Re-read README lines 470-476. |
| 2 | MINOR | /home/majorandres/scholarchain/scripts/emr/er-resolve.sh:169 | Java 8 is selected, and the step environment holds an options value with the literal text `version "21`, for example `JAVA_TOOL_OPTIONS='-Dbanner=version\ "21"'`. The JVM prints `Picked up JAVA_TOOL_OPTIONS: -Dbanner=version "21"` before `openjdk version "1.8.0_402"`. The regex is unanchored and the loop stops at the first match. | The major is read as 21 on a Java 8 JVM, so the gate passes. Steps 2-5 then download the jar and the chain inputs, and the launch fails with UnsupportedClassVersionError (exit 1). That is the pre-K17 failure, after the costly work. The input is contrived and operator-controlled, and nothing in this repository sets these variables. Anchoring the regex to the start of the line (`^(openjdk\|java) version "`) would close it. | infra-engineer | Re-read lines 165-183. An earlier repo search found no `JAVA_TOOL_OPTIONS`, `_JAVA_OPTIONS` or `JDK_JAVA_OPTIONS` setting outside `build.sbt` comments. |

FINDINGS BY OWNER
infra-engineer: 1, 2
