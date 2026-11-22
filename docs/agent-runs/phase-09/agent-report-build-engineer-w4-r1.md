STATUS: COMPLETE
OWNER: build-engineer
WORK ORDER: Phase 9, wave 4 repair round, review finding 13. In `build.sbt` `assemblySettings`, the META-INF LICENSE/NOTICE merge used first-wins, so `services/assembly` dropped the NOTICE and LICENSE texts of all but one jar. Fix it with a strategy that keeps every text.
FILES CREATED: none in the repository. Evidence log: /home/majorandres/scholarchain/project/target/p9-w4-r1-build-evidence.log (generated output under `target/`). Scratch helper outside the repo: /tmp/claude-1001/-home-majorandres-scholarchain/3bf0062b-4577-45eb-856d-b7004d0466a0/scratchpad/lic.py.
FILES MODIFIED: /home/majorandres/scholarchain/build.sbt (one case in the shared `assemblySettings` merge function)
COMMANDS RUN:
- `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt services/assembly` before the change. Log: /home/majorandres/scholarchain/project/target/p9-w4-r1-before-build.log
- Two further `sbt services/assembly` runs. The first two attempts at a custom strategy failed to compile, so I abandoned that approach. The last run is after the final edit. Log: /home/majorandres/scholarchain/project/target/p9-w4-r1-after-build.log
- `jar tf` on the services jar, and `python3 -I lic.py <jar>` to count the texts in each LICENSE/NOTICE entry.
- `XDG_RUNTIME_DIR=/tmp/claude-1001/x sbt check` after the last edit. Log: /home/majorandres/scholarchain/project/target/p9-w4-r1-check.log
- Two Guard blocks hit. `unzip -l` was read as a shell write to the repository root, so I switched to `jar tf` and Python's `zipfile`. A command naming `.claude/.last-test-run` was blocked. I did not retry that one and did not touch the marker. Only `markTestRun` wrote it.
TEST RESULTS: `sbt check` finished `[success] Total time: 827 s (0:13:47.0)` at 12:31:39 AM. The log line is `Test marker updated after 9 passing test tasks`. Per-task totals, all with Failed 0 and Errors 0: 274, 50 (1 ignored), 238, 306 (1 ignored), 212, 57, 328, 377, 201, 274. The nine test-marker tasks are the nine projects. Scalafmt check passed.
VALIDATION RESULTS: The after-jar contains the texts of many source jars. Full table in /home/majorandres/scholarchain/project/target/p9-w4-r1-build-evidence.log.
- `META-INF/NOTICE`: 223 bytes before, 6875 bytes after.
- `META-INF/NOTICE.txt`: 1169 bytes with 2 "This product includes" paragraphs before, 39746 bytes with 68 after. It now holds NOTICE text from 68 sources.
- `META-INF/LICENSE.txt`: 1159 bytes before, 398279 bytes after. It holds 136 "Apache License" headers (0 before).
- `META-INF/LICENSE`: 301 bytes before, 58076 bytes after.
- `META-INF/FastDoubleParser-LICENSE`: 11358 bytes before, 14586 bytes after.
- sbt-assembly's merge summary went from 111 files merged "First" and 7 "Concat" to 22 "First" and 96 "Concat". Jar hash changed from 0b47c72f696b217ce64d477fbf4f3e190003df4f to bcf210f7aa4e0bfd76046c23830c44909e9684ce.
- The jar grew from 82380475 to 82394877 bytes (+14502).
- No other merge case changed.
ASSUMPTIONS: The finding's "de-duplication of identical content" is a preference. Keeping all texts is the legal requirement.
RISKS:
- `MergeStrategy.concat` does not de-duplicate byte-identical copies, so `META-INF/LICENSE.txt` repeats the Apache text (398 KB, +14.5 KB compressed in the jar). It is harmless but not minimal.
- The orchestrator asked for concat with de-duplication. That was not achievable from `build.sbt`. In sbt-assembly 2.5.0, `MergeStrategy` is a sealed trait and `MergeStrategy.apply` is `private[sbtassembly]`. My two compile attempts failed with "illegal inheritance from sealed trait MergeStrategy" and "method apply ... cannot be accessed". A custom strategy would need a hack file in `package sbtassembly` under `project/`, tied to plugin internals. I did not do that. Say so if you want it.
- `filterDistinctLines` was rejected. It de-duplicates by line, so it would delete repeated and blank lines inside license texts and scramble them.
- Distinct license texts are joined with sbt-assembly's default concat separator. They are not delimited per source jar.
MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: code-reviewer re-review of finding 13. The diff is `build.sbt`, packaging only. No version value or module source was touched. The marker was updated by `sbt check`.

DIFF (/home/majorandres/scholarchain/build.sbt, in `assemblySettings`):
```
         case p
             if p.startsWith("META-INF/") &&
               Seq("LICENSE", "NOTICE").exists(p.toUpperCase.contains) =>
-          MergeStrategy.first
+          // Concatenate every source jar's text (Apache-2.0 asks that NOTICE texts be kept).
+          // filterDistinctLines would drop repeated lines inside license texts, and the plugin's
+          // MergeStrategy is sealed, so a custom de-duplicating strategy is not possible.
+          MergeStrategy.concat
```
The `*.kotlin_module` case (first), the `META-INF/services/` concat, and every other case are untouched. The rule is still limited to `META-INF/`.

Version ledger: unchanged. sbt-assembly stays at 2.5.0 in /home/majorandres/scholarchain/project/plugins.sbt. No version value was touched.
Module graph: unchanged and matches CLAUDE.md.
Environment inputs: none added.
Packaging: the `services/assembly` fat jar, with the LICENSE/NOTICE entries now merged by `MergeStrategy.concat`. Evidence in /home/majorandres/scholarchain/project/target/p9-w4-r1-build-evidence.log.
