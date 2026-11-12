STATUS: BLOCKED-ON
OWNER: domain-engineer
WORK ORDER: Phase 04 repair-01, Wave A, P4-10 core part (HOCON keys, HadoopConfig fields, validation, ConfigSpec tests)

The core work is done and `core/test` passes (145/145). `sbt check` does NOT pass overall. The only failures are 3 hadoop tests on the sample data. They are outside `modules/core`, and I did not touch them.

BLOCKED-ON OWNER: hadoop-engineer (with dataset-engineer, whose Wave A sample change is the probable cause)
BLOCKED-ON EVIDENCE: `sbt check` failed in `hadoop / Test / test` (132 tests, 3 failed). The failing tests are:
- `modules/hadoop/src/test/scala/org/scholarchain/hadoop/dblp/DblpParserSpec.scala`: "every record of the real sample parses (23); the synthetic sample has one undeclared entity".
- `modules/hadoop/src/test/scala/org/scholarchain/hadoop/dblp/DblpMappingSpec.scala:36`: "every record of the samples maps, or is rejected with a reason (only GarciaB20)".
- `modules/hadoop/src/test/scala/org/scholarchain/hadoop/DblpExtractJobSpec.scala:75`: "J01 on the synthetic sample: multiline title, repeated author, www, one undeclared entity".
- All three are `ComparisonFailException` on sample counts and rejects.
- None of these tests reads any `HadoopConfig` field. Everything else passed: core 145, spark 54, entityResolution 121, and integrationTests 145 (in the earlier run).
- A first full run failed only 2 of these 3 (`DblpMappingSpec`, `DblpExtractJobSpec`). The second run added `DblpParserSpec`. That points to the sample files changing while I worked. `datasets/**` is being edited in parallel in Wave A (P4-14 touches the synthetic sample's entity). I did not read the sample files or check this.
- I did not run these tests against a reverted core, so I have not proven they fail without my change. The evidence above says they are unrelated.

FILES CREATED: none

FILES MODIFIED (all under /home/majorandres/scholarchain/modules/core/src):
- main/resources/scholarchain-defaults.conf
- main/resources/scholarchain.conf
- main/scala/org/scholarchain/core/Configuration.scala
- test/scala/org/scholarchain/core/ConfigSpec.scala

COMMANDS RUN:
- Read-only greps over the hadoop code.
- `sbt core/scalafmt check`: failed scalafmtCheck on ConfigSpec.scala, which was then formatted.
- `sbt core/Test/scalafmt check`: this ran the whole check. It formatted the test file and ended with the 3 hadoop failures.
- `sbt "hadoop/testOnly ...DblpMappingSpec ...DblpExtractJobSpec"`: 2 failed.
- `sbt core/Test/scalafmtCheck core/test`: passed, 145/145.
- `sbt check` (final): failed in hadoop only, as above.
- One `python3 -` heredoc edit attempt was blocked by the guard (class W4, relative write target). Nothing was written. I redid the edits with the Edit tool.

DEVIATIONS: no shell writes. The only file writes were through Edit. `sbt core/Test/scalafmt` reformatted `ConfigSpec.scala`, which is in my owned path.

TEST RESULTS:
- `core/test` passes with 145 tests, including 3 new ones.
- scalafmt check passes for core.
- The new tests fail without the change, because the new `HadoopConfig` fields and keys do not exist (compile error).

VALIDATION RESULTS:
- Defaults load with today's values.
- Environment overrides work.
- Each invalid value is rejected with a message naming the key.
- A non-boolean `skipSameWorkPairs` value is rejected as a configuration error.

ASSUMPTIONS:
- The look-behind default is 262144, which is 4 x 65536. The hadoop code computes it as `4L * maxMarkup` when the key is unset.
- Only one cross-field rule is implied by the code: the look-behind default follows the markup limit. I did NOT enforce `lookBehind >= markup` or `markup <= record`, because the code does not require them. Tests may use a small look-behind. A look-behind of 0 is accepted.
- Positive means > 0 for the record, markup and side-table limits. Look-behind must be >= 0.

RISKS:
- The explicit look-behind default (262144) is now fixed and no longer follows the markup limit. If hadoop wants "4 x markup unless set", it must leave the key unset on its side, or compute it itself.
- `HadoopConfig` gained 5 trailing fields with defaults. Hadoop's construction at `modules/hadoop/src/main/scala/org/scholarchain/hadoop/Params.scala:118`, `HadoopConfig(team, block, reducers, base)`, still compiles unchanged. It silently takes the defaults, not the configured values. hadoop-engineer's Wave B work must read the new fields.

MANUAL ACTION REQUIRED: none from me. The human or orchestrator must decide who fixes the 3 hadoop sample tests before the `sbt check` gate. They are likely to settle once dataset-engineer's samples are final.

NEXT GATE: the orchestrator re-runs `sbt check` after Wave A (dataset-engineer) settles, then routes the hadoop part (Wave B). If hadoop-engineer's tests still fail with stable samples, that is a hadoop finding.

Current hard-coded values, read-only (paths are under /home/majorandres/scholarchain/modules/hadoop/src/main/scala/org/scholarchain/hadoop):

| Setting | Location | Current value |
|---|---|---|
| DBLP record limit | `dblp/DblpXmlInputFormat.scala:22-23` (key `scholarchain.dblp.input.maxRecordBytes`), read at line 91 | `16 * 1024 * 1024` = 16777216 |
| Markup limit | `dblp/DblpRecordScanner.scala:34` (`DefaultMaxMarkupBytes`); key `scholarchain.dblp.input.maxMarkupBytes` at `DblpXmlInputFormat.scala:32`, read at lines 92-93 | `64 * 1024` = 65536 |
| Look-behind | `dblp/DblpXmlInputFormat.scala:38` (key `scholarchain.dblp.input.lookBehindBytes`), read at line 94 | `4L * maxMarkup` = 262144, not a literal |
| Side-table limit | `BlockingJobs.scala:39-40` (key `scholarchain.j05.maxSideTableEntries`), used at lines 83-87 | 5000000 |
| Same-work skip | `CandidateJoinJob.scala:33` (key `scholarchain.j06.skipSameWorkPairs`), read at line 56 | `true`. The defaults at lines 235 and 251 and the CLI flag `skip-same-work-pairs` at line 269 also default to true. |

Per P4-10, `KeyParams.V1` was left alone and not added.

CONTRACT CHANGES:
- No record, wire format, stable ID or hash changed. `ScholarChainConfig.hadoop` now has 5 more fields.
- Consumers: hadoop (`Params.scala:118` and `HadoopSettings` in Wave B), and `tests/` (`AdvSupport.scala:111` goes through `JobParams.fromHadoopConfig`, which is unaffected).
- Configuration keys (names only; accessor on `HadoopConfig` in parentheses; default; override environment variable):
  - `hadoop.dblpMaxRecordBytes` (`dblpMaxRecordBytes`: Int), default 16777216, `SCHOLARCHAIN_HADOOP_DBLP_MAX_RECORD_BYTES`
  - `hadoop.dblpMaxMarkupBytes` (`dblpMaxMarkupBytes`: Int), default 65536, `SCHOLARCHAIN_HADOOP_DBLP_MAX_MARKUP_BYTES`
  - `hadoop.dblpLookBehindBytes` (`dblpLookBehindBytes`: Long), default 262144, `SCHOLARCHAIN_HADOOP_DBLP_LOOK_BEHIND_BYTES`
  - `hadoop.maxSideTableEntries` (`maxSideTableEntries`: Int), default 5000000, `SCHOLARCHAIN_HADOOP_MAX_SIDE_TABLE_ENTRIES`
  - `hadoop.skipSameWorkPairs` (`skipSameWorkPairs`: Boolean), default true, `SCHOLARCHAIN_HADOOP_SKIP_SAME_WORK_PAIRS`
  - Existing keys unchanged: `hadoop.maxTeamSize`, `hadoop.maxBlockSize`, `hadoop.numReducers`, `hadoop.outputBase`.
- Stable ID formulas: unchanged.

DIFF (summary, because the whole hadoop section and `HadoopConfig` are uncommitted Phase 04 work, so `git diff` shows them as entirely new; the lines below are my additions):

`scholarchain-defaults.conf`, `hadoop { }` additions:
```
    # DBLP input limits (P4-10): today's values from DblpXmlInputFormat and DblpRecordScanner.
    dblpMaxRecordBytes = 16777216
    dblpMaxMarkupBytes = 65536
    # 4 x dblpMaxMarkupBytes: more than the longest markup, so the state at a split start is exact.
    dblpLookBehindBytes = 262144
    # Entry cap of each J05 side table, and the J06 same-work pair skip.
    maxSideTableEntries = 5000000
    skipSameWorkPairs = true
```
`scholarchain.conf`, `hadoop { }` additions:
```
    dblpMaxRecordBytes = ${?SCHOLARCHAIN_HADOOP_DBLP_MAX_RECORD_BYTES}
    dblpMaxMarkupBytes = ${?SCHOLARCHAIN_HADOOP_DBLP_MAX_MARKUP_BYTES}
    dblpLookBehindBytes = ${?SCHOLARCHAIN_HADOOP_DBLP_LOOK_BEHIND_BYTES}
    maxSideTableEntries = ${?SCHOLARCHAIN_HADOOP_MAX_SIDE_TABLE_ENTRIES}
    skipSameWorkPairs = ${?SCHOLARCHAIN_HADOOP_SKIP_SAME_WORK_PAIRS}
```
`Configuration.scala` (scaladoc for the five fields added):
```
final case class HadoopConfig(
    maxTeamSize: Int, maxBlockSize: Int, numReducers: Int, outputBase: Option[String],
    dblpMaxRecordBytes: Int = 16777216,
    dblpMaxMarkupBytes: Int = 65536,
    dblpLookBehindBytes: Long = 262144L,
    maxSideTableEntries: Int = 5000000,
    skipSameWorkPairs: Boolean = true
)
```
Loader: after `opt(c, "hadoop.outputBase")` it adds `c.getInt("hadoop.dblpMaxRecordBytes")`, `c.getInt("hadoop.dblpMaxMarkupBytes")`, `c.getLong("hadoop.dblpLookBehindBytes")`, `c.getInt("hadoop.maxSideTableEntries")` and `c.getBoolean("hadoop.skipSameWorkPairs")`.

Validation, after the `numReducers` check:
```
Checks.positive("hadoop.dblpMaxRecordBytes", ...), Checks.positive("hadoop.dblpMaxMarkupBytes", ...),
if (dblpLookBehindBytes >= 0L) Nil else List("hadoop.dblpLookBehindBytes must be >= 0"),
Checks.positive("hadoop.maxSideTableEntries", ...)
```
`ConfigSpec.scala` adds 3 tests:
- Defaults equal today's values.
- Environment overrides (including look-behind 0 and skip false).
- Invalid values are rejected: record 0, markup -1, look-behind -1, side table 0 (each names its key), and skip "maybe".
