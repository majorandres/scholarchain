# ScholarChain final report

**Student:** Andres Popoca, apopo4@uic.edu

**Code commit:** `7fb89aa`. No code, test, prompt, Terraform or script file changed in Phase 17. The Phase 16
gate commit is `9709369`. The release manifest, [reports/releases/release-manifest.json](releases/release-manifest.json),
names this code commit.

**Demonstration video:** https://youtu.be/WXBWYnAM2uk

**Start here:** [README.md](../README.md) (what the project is, and the exact commands) and
[docs/deliverables.md](../docs/deliverables.md) (the deliverable index, D01 to D20, each with its files and
evidence, or "not delivered" with the reason).

## Reading guide

This report follows the 25 sections of the course specification's "Final report structure", in that order, as
connected paragraphs. Every number links to the file that holds it: the frozen raw outputs under
[`experiments/results/phase-16/`](../experiments/results/phase-16/), the results write-up
[docs/evaluation.md](../docs/evaluation.md), a phase gate or report under
[`docs/agent-runs/`](../docs/agent-runs/README.md), or a design document. A result carries one of the
instructor's labels (condition A11): `local` (computed from local files, including the local 102k-work run, which
is extra evidence only), `local (fixture world)` (the Phase 9 recorded replay, whose benchmark and world are test
resources written by this project), `local-live` (the human's live Phase 9 runs on the local graph), `fixture`
(a figure from a test fixture, cited and not recomputed), or `aws` (evidence from the human's Phase 14 and 15 runs
on AWS with real DBLP data). The EMR comparison is resource scaling on two fixed-size clusters, not automatic
elasticity (condition A6). Negative results stay in the text.

One kind of marker is visible in this file. The facts that arrived later in Phase 17 (the billed totals after the
final cleanup, the provider-console totals, the costs before and after credits, the cleanup inventories and
rehearsal, the clean-checkout test counts, the factory counts for phases 16 and 17, the release manifest and the
local command replay) are filled in, and no placeholder for them remains in this file (the replay is in README
section 11, the manifest in section "Release manifest (Z9)"). `[HUMAN B4: ...]` marks the human's own edits: the university email, the video link, the
repository URL, the final tag name and the Phase 17 commit. Nothing behind a marker has been guessed.

**The deployed application no longer exists.** The runtime (Neptune, the API service, the worker service, the HTTP API,
the NAT gateway) was destroyed by the human's toggles-off deploy on 2026-11-28 (apply ended 04:45:04Z; [Phase 15
human gate](../docs/agent-runs/phase-15/human-gate.md), "Nothing left running"). The final AWS cleanup was planned for
Monday 2026-11-30 and the human ran it on 2026-11-29 (section 25; [log](../docs/agent-runs/phase-17/logs/cleanup-final.log)). Every `aws` result below was measured while the stack was up, and was archived under
[`docs/agent-runs/phase-15/evidence/`](../docs/agent-runs/phase-15/evidence/). All 22 demonstration items were
recorded, on two dates (the human's statement P17-H8, [orchestrator notes](../docs/agent-runs/phase-17/orchestrator-notes.md), section "P17-H8"):
items 11, 14, 15, 18 and the item 22 before-listing on 2026-11-28 on the full stack; items 9, 10, 12, 13, 19, 20 and 21 on
2026-11-29 before the final cleanup (corrected by P17-H10, [orchestrator notes](../docs/agent-runs/phase-17/orchestrator-notes.md), section "P17-H10": items 9, 12, 13 and 19 were recorded
on 2026-11-29, 03:53 to 04:05 UTC, from archived local files, not live AWS reads, and the video labels them ARCHIVED; for 9, an archived `emr-steps.csv` and the Hadoop README job graph; for 12, `RunLedger.json` and `EvidenceBundle.json`
of Phase 15; for 13, the human's saved smoke-run bundle `bundle-parsed-8.json`, which is not in the repository; for 19, the dashboard definition in the observability Terraform module and `metrics.json`; items 10 and 20 were not live recordings either; the
live recordings are only items 11, 14, 15, 18, the item 22 before-listing and segment 22b); and a segment 22b at 20:03 UTC on 2026-11-29 after the cleanup
(the `RESULT: PASS` line, the inventory line counts 189 and 39, and a live read-only post-cleanup check: all counts 0 except
the 3 kept buckets). The recording is not in the repository, and the script for it is the [demo script](../docs/demo-script.md).

---

## 1. Problem and motivation

The course asks one central question about scientific collaboration: which researchers have collaborated with the
largest and most diverse sets of coauthors, how strongly connected are researchers through direct and indirect
coauthorship, and which researchers act as bridges between otherwise separate communities. A plain publication count
cannot answer this. A researcher with a hundred papers and three collaborators is structurally different from one
with thirty papers and eighty collaborators, and a researcher with few direct coauthors can still be the only link
between two groups. The answer therefore has to come from a graph, computed at a scale that does not fit one
machine's memory, over time windows, with the uncertainty of author identity kept visible instead of hidden.

ScholarChain turns DBLP plus open enrichment datasets into a temporal weighted coauthorship graph. It computes the
collaboration metrics with Hadoop MapReduce and Apache Spark on Amazon EMR, loads the results into Neptune, DynamoDB,
S3 and S3 Vectors, and answers collaboration questions through a runtime that returns explanations backed by an
evidence bundle. The second motivation is methodological: the whole repository was produced by a controlled agentic
workflow, in which specialist Claude agents write disjoint parts, hooks and tests constrain them, and a human
ratifies each phase. The question that this project tests is whether such a workflow can produce a correct,
reproducible, cost-bounded system, and what evidence there is that it did. Sections 4 to 6 and 19 answer that.

The scale was reduced with the instructor's written approval ([approval of 2026-11-19](../docs/agent-runs/instructor-approval-2026-11-19.md),
conditions A1 to A11): AWS runs at about 10k and about 50k real DBLP works instead of 100k, at most 10k vectors, an
EMR comparison on two cluster sizes, the 294-pair gold set as the held-out entity-resolution evaluation, and the
Anthropic and Voyage APIs with the Bedrock switch kept. The same reply set a $25 ceiling that includes AWS before
credits and all external API cost. Section 20 reports that this ceiling is not met on the strict basis. The submission deadline is one more
instructor-approved deviation: the specification says Wednesday 2026-11-25 23:00 CST, and the instructor announced an extension to Monday
2026-11-30 20:00 CST (a Teams announcement; the human relayed it on 2026-11-24, [Phase 14 decisions](../docs/agent-runs/phase-14/decisions.md)
lines 618 to 622, K28, and [Phase 14 final report](../docs/agent-runs/phase-14/final-report.md) line 66; no screenshot is in the repository).

## 2. The three collaboration research questions and required metrics

The specification splits the central problem into three questions. The first asks which researchers have the broadest
collaboration networks and which publish with the largest author teams, which separates breadth from output. The second
asks how connected researchers are: direct collaborators, shortest coauthorship paths, connected components and their
sizes, and the number of hops between researchers, with sampled estimates of effective diameter instead of collecting
the graph on one machine. The third asks which researchers connect otherwise separate communities, which needs a
community assignment, at least one bridge measure, and k-core or coreness to tell a peripheral high-degree researcher
from one embedded in a dense structure.

For every canonical researcher the system computes six separate quantities, never merged into one score: `P_r`,
the publications attributed to the researcher; `C_r`, the distinct coauthors; `T_r`, the total coauthor occurrences;
`A_r`, the average coauthors per publication (`T_r / P_r`, computed from integers so it is reproducible); `M_r`, the
maximum coauthors on one publication, with the work IDs that produced it; and `W_r`, the weighted degree, where an edge
weight is the number of joint publications. Every metric row carries its time window, the metric version and the run ID
([modules/spark/README.md](../modules/spark/README.md), "Job 3"). For connectivity, Spark computes component
membership and sizes, sampled shortest-path statistics with their evidence steps, and an effective diameter. For the
third question it computes communities by label propagation, bridge measures (cross-community degree and the
participation coefficient) and coreness. A temporal comparison job compares two windows. The metric definitions are
fixed in `spark-metrics-v1`, and a change to a definition must bump that version, with a test that the run ID changes
([Phase 6 gate](../docs/agent-runs/phase-06/human-gate.md), decision F1).

## 3. Dataset selection and licenses

The dataset manifest ([datasets/dataset-manifest.yaml](../datasets/dataset-manifest.yaml)) lists four sources: DBLP,
OpenAlex, Crossref and ORCID. DBLP is one pinned XML snapshot (`dblp.xml.2026-11-01`, downloaded by the human). It is
the backbone because it gives complete author lists per work, which is what coauthorship needs. OpenAlex contributes
canonical author candidates, institutions and topics. ORCID gives strong identity evidence where public identifiers
exist. Crossref strengthens work matching. These are the specification's recommended portfolio for the collaboration
questions. The specification's other candidates (OpenCitations, arXiv, Semantic Scholar, Papers with Code) were not
selected.

The licenses, as the manifest records them: DBLP is CC0 1.0 (ODC-BY retained as secondary). OpenAlex is CC0, which
the human verified against the openalex.org pages on 2026-11-12 (manifest, "RESOLVED in phase 5"). Crossref states that
almost none of its metadata is subject to copyright, and abstracts are not in the committed samples. ORCID is the
weakest case: the public API grants a limited license under its Public Client Terms, the Public Data File is CC0 but
a different release, the repository is private, and redistribution beyond the repository is an open, unverified
question in the manifest.

The data was cut into nested tiers by year before any Hadoop job ran ([Phase 4 gate](../docs/agent-runs/phase-04/human-gate.md)):
tier-small 56,345 works, tier-main 101,934 and tier-large 394,713 (the three tiers the Phase 4 gate lists). A fourth
tier, tier-tiny with 10,000 works, was added later and is a sampled tier, not a year cut: it is the 10,000 works of
tier-small with the lowest sha256 of the DBLP record key, cut on 2026-11-26 under rule `dblp-subset-v3` (decision D1,
Phase 15; [dataset-manifest.yaml](../datasets/dataset-manifest.yaml) line 86,
[enrichment-coverage.md](../datasets/coverage/enrichment-coverage.md) line 75, [datasets/README.md](../datasets/README.md) line 26). The enrichment coverage on
tier-main, label `local`, is in [datasets/coverage/enrichment-coverage.md](../datasets/coverage/enrichment-coverage.md):
OpenAlex looked up all 75,938 DOIs, 75,913 answered ok, and 99.93 percent of works with a DOI can be joined to a stored
record; the Crossref list is the OpenAlex misses plus a 3,000-DOI hash sample, so its figures describe the sampling, not
Crossref; and 53.83 percent of tier-main author mentions carry an ORCID iD. **A plain limit follows.** The enrichment
joins were exercised in the local tier-main run. Both AWS runs (A at 10,000 works and B at about 56,000 works) used the
`dblp-only` profile, so OpenAlex, Crossref and ORCID were not part of the AWS measurements
([Phase 15 summary](../experiments/results/phase-15/summary.md), section 12 "Limitations"; instructor condition A4 is
"stated, not an AWS-run measurement" in the [Phase 15 final report](../docs/agent-runs/phase-15/final-report.md), section 5).

## 4. Agentic software factory architecture

The factory has a human architect, an orchestrator and 18 specialist agents. The orchestrator is the main Claude Code
session. It has no role file. It decomposes work, invokes exactly one owning subagent, reads its report, routes
`BLOCKED-ON` findings and saves each report verbatim. Subagents never call one another, so every dependency between
specialists passes through the orchestrator and through a written report. Each subagent starts with a fresh context and
receives its role file, [CLAUDE.md](../CLAUDE.md) (the shared project memory, which imports the ownership map), and a
work order. Reports, committed contracts and the evidence folders are the only memory that crosses sessions. The
build-time diagram and the role list are in [docs/architecture.md](../docs/architecture.md), section 1, and the 18 role
files are under [`.claude/agents/`](../.claude/agents/).

Four hooks and a permission list constrain the agents, all registered in `.claude/settings.json`. `guard-dangerous.sh`
runs before every tool call and blocks destructive commands, secret reads, the wrong AWS profile and writes outside an
agent's path fence. `verify-tests-ran.sh` refuses to let an agent or the main thread finish while a checked source file
is newer than the test marker, and the marker is written only by the sbt `markTestRun` task after tests pass.
`format-scala.sh` formats written Scala, and `validate-agent-files.sh` validates the agent system. The guard is a lexical
filter, and [docs/agents.md](../docs/agents.md) records 15 known limits and the false blocks that follow from it. The
real backstops are the permission prompts and read-only IAM on the `scholarchain-ro` profile. Agents hold only that
profile: every AWS write, from `terraform apply` to a task stop, was run by the human in a separate terminal with the
admin profile (decision F).

**The committed hook tests.** The guard and the other hooks have a reproducible, committed test harness:
[`.claude/hooks/tests/`](../.claude/hooks/tests/) (`run-hook-tests.py` and `cases.jsonl`, documented under "Hook test
harness" in [docs/agents.md](../docs/agents.md)). `cases.jsonl` has 696 lines at this commit, observed
with `wc -l`: 675 are cases (one JSON object per line) and 21 are comment or blank lines. The harness was ported in Phase 1 repair 05 from earlier scripts, as the next paragraph states.

**An accurate account of what the Phase 1 reports cite (autograder E03).** The Phase 1 agent reports name check
scripts and scratch case files that lived in each session's scratchpad directory (`/tmp/claude-1001/<session>/scratchpad/`),
outside the repository, and that were never committed. The reports say so themselves. The paths are listed below with
the report line that names them. All report files are in [`docs/agent-runs/phase-01/`](../docs/agent-runs/phase-01/), and
`<scratchpad>` stands for the session-specific directory.

| Scratch path (not in the repository) | Named at (file:line) |
|---|---|
| `<scratchpad>/g3/test_hooks.py` (hook behaviour cases) | `agent-report-group-3.md:16`, `:34`; `agent-report-repair-01.md:15`, `:29`; `agent-report-repair-02.md:26`; `agent-report-repair-05-attempt-1.md:46`; `agent-report-repair-05a.md:647` |
| `<scratchpad>/g3/test_validator.py` | `agent-report-group-3.md:16`, `:35`; `agent-report-repair-01.md:32`; `agent-report-repair-02.md:27` |
| `<scratchpad>/g3/audit_g3.py` | `agent-report-group-3.md:16`, `:39`, `:147`; `agent-report-repair-01.md:16`, `:33`; `agent-report-repair-02.md:28` |
| `<scratchpad>/g3/linerefs.py`, `<scratchpad>/g3/guard_extracted.py` | `agent-report-group-3.md:16` |
| `<scratchpad>/ownership_check.py` | `agent-report-group-1.md:13`, `:89`; `agent-report-group-2.md:49`, `:62`, `:63`, `:170`; `agent-report-group-3.md:37`, `:146`; `agent-report-repair-01.md:17`, `:34`; `agent-report-repair-02.md:29` |
| `<scratchpad>/agent_check.py` | `agent-report-group-2.md:45`, `:61`; `agent-report-group-3.md:23`, `:38`; `agent-report-repair-01.md:35`; `agent-report-repair-02.md:30` |
| `<scratchpad>/binscan.py` | `agent-report-group-2.md:44`, `:57`; `agent-report-group-3.md:26`; `agent-report-repair-01.md:21` |
| `<scratchpad>/repair02/acyclic.py`, `<scratchpad>/repair02/routing_probe.py` | `agent-report-repair-02.md:6`, `:7`, `:18`, `:19`, `:31`, `:84`, `:128` |
| `<scratchpad>/mcp_audit.py` (two versions, repair 3 and repair 4) | `agent-report-repair-03.md:6`, `:14`; `agent-report-repair-04.md:6`, `:11`, `:14`, `:132` |
| `<scratchpad>/gen_cases.py` (the generator that ported the old cases into `cases.jsonl`) | `agent-report-repair-05a.md:698` ("not committed") |
| `<scratchpad>/pb/`, `adhoc.jsonl` (repair 05b) | `agent-report-repair-05b.md:500`; `agent-report-repair-05b-2.md:341` |
| `<scratchpad>/adhoc3.jsonl`, `<scratchpad>/adhoc7.jsonl` | `agent-report-repair-05b-2.md:21`, `:186`; `agent-report-repair-05b-3.md:23`, `:24`, `:172` |
| `<scratchpad>/c1/adhoc.jsonl` | `agent-report-repair-05c-1.md:21`, `:220` |
| `<scratchpad>/c2/adhoc.jsonl`, `<scratchpad>/gen/gen_c2.py` | `agent-report-repair-05c-2.md:17`, `:18`, `:215` |
| `<scratchpad>/gen/obs_with.py` | `agent-report-repair-05b-2.md:18`, `:27`; `agent-report-repair-05b-3.md:16`; `agent-report-repair-05c-1.md:20`; `agent-report-repair-05c-2.md:17`; `agent-report-repair-05d.md:4`, `:22` |
| `<scratchpad>/gen/cmp_obs.py` | `agent-report-repair-05c-1.md:19`, `:20`; `agent-report-repair-05c-2.md:17`; `agent-report-repair-05d.md:4`, `:22` |
| `<scratchpad>/d/gen/gen_d.py`, `gen/compile_hooks.py`, `gen/adhoc.jsonl` | `agent-report-repair-05d.md:4`, `:22`, `:23`, `:28`, `:225` |
| `<scratchpad>/rollback-repair-06/` (`probe-cases.jsonl`, `compare.py`, `before-v.txt`, `after-v.txt`, `obs-old.jsonl`, `obs-new.jsonl`) | `agent-report-repair-06.md:4`, `:12`, `:16`, `:24` |

The reports state the location in their own words. `agent-report-group-3.md:16`: "Scratchpad only (not
repository)". `agent-report-group-2.md:42`: "Scratchpad only, not repository files". `agent-report-repair-01.md:4` and
`agent-report-repair-02.md:4`: "FILES CREATED: none in the repository". `agent-report-repair-03.md:6`: "One validation
script outside the repo, in the session scratchpad". `agent-report-repair-04.md:132`: "Neither script is in the
repository." `agent-report-repair-05a.md:698`: "gen_cases.py (not committed)". `agent-report-repair-05d.md:4`:
"Scratch files only, outside the repository". `agent-report-repair-06.md:4`: "Scratch only, outside the
repository". Two consequences follow, stated without softening. First, those scripts cannot be rerun from a clean
checkout, so the pass counts quoted in those reports (for example "288 of 288" hook cases, `agent-report-repair-02.md:26`,
and "123 OK" for the audit, `agent-report-repair-02.md:28`) are archived claims, not reproducible results. Second, the
reproducible check of the hook behaviour is the committed harness `.claude/hooks/tests/`, which Phase 1 repair 05 built
by recovering the old cases (`agent-report-repair-05a.md:647`, "recovered from the phase-01 Group 3 harness
test_hooks.py"), and `.claude/hooks/validate-agent-files.sh`, which validates the agent system. Both are committed.

## 5. Authority and ownership design

Ownership is a table of path globs, each with exactly one owning agent, kept in [docs/agents.md](../docs/agents.md)
("Path ownership map"). Core types belong to domain-engineer, the Hadoop jobs to hadoop-engineer, blocking keys and match
policy to entity-resolution-engineer, the Spark module to spark-engineer, the stores to storage-engineer, the runtime
workflow and prompts to rag-engineer, the routes to service-engineer, Terraform and scripts to infra-engineer,
experiments to experiment-engineer, cross-module tests to test-engineer, and this report to documentation-engineer.
Reviewers are read-only. `docs/agent-runs/**` is human-owned evidence. A path that matches no row or two rows is
ambiguous and stops the agent. An agent asked to change another owner's path declines, names the owner and returns
`BLOCKED-ON`.

The reason for this design is that a coding agent with a broad write scope can pass its own tests by editing them. The
fences remove that option. Unit and contract tests belong to the module owner, while adversarial and cross-module tests
belong to a different agent, test-engineer, who may not edit production code, so a failing test stays in place until the
owner fixes the defect ([docs/agents.md](../docs/agents.md), decision B). Constitutional files (`CLAUDE.md`,
`docs/agents.md`, `.claude/**`, `.mcp.json`) can be changed only by factory-engineer as a diff and take effect only after
the human ratifies it and restarts the session. The module dependency graph is acyclic and encoded in the build: nine sbt
projects, with Spark on Scala 2.12 and `core` cross-built for both Scala versions, under the instructor-approved
deviation recorded in [CLAUDE.md](../CLAUDE.md) ("Version compatibility").

The ownership rule produced routing, and the record shows it working. Across Phases 0 to 15 there are 46 `BLOCKED-ON`
events, and 25 of them name a different agent as owner
([evaluation 7.2](../docs/evaluation.md#72-measured), id `g6.ownership_refusals_blocked_on`). Those 25 are routing
refusals, not ownership violations caught. The number of ownership violations that the guard actually caught is not
derived, because it needs a human to classify 51 candidate lines
([evaluation 9.1](../docs/evaluation.md#91-not-measured-not-applicable-or-null-in-a-summaryjson)). A real boundary
decision appears in Phase 1: the human split blocking keys between entity-resolution-engineer (the pure functions, in a
dependency-free sub-project) and hadoop-engineer (the MapReduce jobs that call them), so that Hadoop never depends on
entity resolution ([docs/agents.md](../docs/agents.md), decision 1).

## 6. Human gates and repair loops

Every phase ends at a human gate. The human reads the reports, the diffs and the review verdicts, reruns checks on
throwaway copies outside Claude Code, and then writes `human-gate.md` (what was reviewed, accepted, changed by hand,
and left as risk) and records the accepted commit in `commit.txt`. Nothing is committed by an agent. A phase is committed
by the human, one phase per commit, and the table below lists the accepted commit of each phase from its `commit.txt`.

| Phase | Subject | Gate decision (from the gate file) | Gate-recorded repair rounds | Accepted commit |
|---|---|---|---|---|
| [00](../docs/agent-runs/phase-00/human-gate.md) | seed agent | accepted | 1 | `83973f1` |
| [01](../docs/agent-runs/phase-01/human-gate.md) | the factory (agents, hooks, permissions) | accepted | 7 | `efdf605` |
| [02](../docs/agent-runs/phase-02/human-gate.md) | skeleton, build, quality gates | accepted | 2 | `06dbb2c` |
| [03](../docs/agent-runs/phase-03/human-gate.md) | contracts, configuration, dataset manifest | accepted after repair-03 | 3 | `6f96a96` |
| [04](../docs/agent-runs/phase-04/human-gate.md) | ingestion and Hadoop MapReduce | accepted after repair-02 | 2 | `eaf54f8` |
| [05](../docs/agent-runs/phase-05/human-gate.md) | entity resolution and gold-set evaluation | accepted after Part B repair-01 | 3 (human value) | `20673c3` |
| [06](../docs/agent-runs/phase-06/human-gate.md) | Spark analytics | accepted after repair-01 and repair-02 | 2 | `fd6cd14` |
| [07](../docs/agent-runs/phase-07/human-gate.md) | storage layer and loader | accepted after repair-01 | 1 | `38937aa` |
| [08](../docs/agent-runs/phase-08/human-gate.md) | embeddings and semantic context | accepted after repair-01 | 1 | `850fbb0` |
| [09](../docs/agent-runs/phase-09/human-gate.md) | Graph-RAG runtime | accepted after wave 4 and its repair round | 1 | `f71f9d8` |
| [10](../docs/agent-runs/phase-10/human-gate.md) | RESTful microservices | accepted after wave 4 and its repair round | 1 | `263e5a7` |
| [11](../docs/agent-runs/phase-11/human-gate.md) | adversarial tests, full review | accepted after two repair rounds | 2 | `d5f0f0d` |
| [12](../docs/agent-runs/phase-12/human-gate.md) | Terraform and scripts | accepted after repair-01 | 1 | `aa5e784` |
| [13](../docs/agent-runs/phase-13/human-gate.md) | build, deploy and experiment automation | accepted after one repair round | 1 | `a35a919` |
| [14](../docs/agent-runs/phase-14/human-gate.md) | apply and deploy through approval | accepted, cost overrun recorded | 0 (human value) | `86d43a4` |
| [15](../docs/agent-runs/phase-15/human-gate.md) | pipeline runs and elasticity experiments | accepted, A10 NOT MET on the strict basis | 1 (human value) | `c12541f` |
| [16](../docs/agent-runs/phase-16/human-gate.md) | evaluation | accepted | not in the table | `9709369` |

The repair-round column is the number stated on the gate decision line, or the human's value for phases 05, 14 and 15
([evaluation 7.2](../docs/evaluation.md#72-measured), [`human-factory-counts.csv`](../docs/agent-runs/phase-16/human-factory-counts.csv)).
It counts rounds recorded at the gate, not review-and-repair cycles inside a wave: "phase 14 = 0" means no repair round
at the gate, not no repairs, because Phase 14 has two in-wave REQUEST_CHANGES reviews and four repair-named reports.

The loop itself is the same each time. An owner writes. test-engineer writes adversarial tests where the work order
asks. code-reviewer returns APPROVE or REQUEST_CHANGES with findings that cite file, line, failing input, impact and
owner. A repair goes to the owner in a fresh invocation, with a test that fails before the fix and passes after it, and
a re-review follows. Several loops are visible in the gates. In Phase 11 the new adversarial tests exposed seven defects
(a blank secret ID accepted, configuration refusals that repeated raw values, vectors from another embedding model used
as current context, a stalled client able to block the HTTP service, and three Spark crashes on empty input), and the
owning agents fixed them ([Phase 11 gate](../docs/agent-runs/phase-11/human-gate.md), "What is accepted"). In Phase 5
the human confirmed the reviewer's two major findings by reading the code before the repair
([Phase 5 gate](../docs/agent-runs/phase-05/human-gate.md), "What was reviewed"). In Phase 14 the human rejected
a Terraform plan (plan 12, K30) that showed an unexplained Cloud Map replacement, and it was never applied
([Phase 14 gate](../docs/agent-runs/phase-14/human-gate.md)).

Human steps that agents cannot take are explicit: ratifying constitutional changes, running `terraform apply`,
`destroy` and cleanup, labelling the gold set, committing each phase, and any step that needs the admin AWS profile.
The authorship is individual, so no team contribution table is needed. For the record: the architecture, the work
orders, the decisions, the gold-set labels, the ratings, the ratification and the commits are the human's; the agents
produced the code, tests, Terraform, scripts, experiments and documents under those orders.

## 7. Hadoop pipeline

The first stage is nine real MapReduce jobs, written against Hadoop's Java MapReduce API from Scala 3
([modules/hadoop/README.md](../modules/hadoop/README.md)): J01 DBLP extract, J02 source normalize, J03 exact-identifier
index, J04 exact-identifier join, J07 publication team, J08 coauthor-pair expansion, J05 blocking key, J06 candidate join,
and J09 graph-candidate export. They parse DBLP by record (a custom `DblpXmlInputFormat` finds record boundaries at any
split offset and was tested across bzip2 splits), normalize, extract author teams, expand each team into canonically
ordered pairs, build blocking keys with the functions from the `entityResolutionKeys` sub-project, and join candidates.
MapReduce suits the work because the DBLP file is one large XML file split by tag, and because blocking and pair generation
are group-by-key problems whose group sizes must be capped and reported. Oversize teams and blocks are re-keyed or
counted, rejects are written to versioned outputs, and each job writes per-task statistics, so nothing is dropped
silently.

The local real-scale run on tier-small (2024, 56,345 works; label `local`) completed all nine jobs in 4,581 s on a
single-machine runner, with 751,715 emitted pairs, 69,106 oversize pairs from 22 teams, 15,917,551 match candidates and
24,606 exact-match groups, and no conflicting or truncated groups ([Phase 4 gate](../docs/agent-runs/phase-04/human-gate.md),
"Real-scale run"). A repeated run was compared and found logically equal, and a negative control differed. On AWS (label
`aws`) the same jobs ran as EMR steps under Step Functions: run A on the 10,000-work slice took 2,453 s end to end, and
the 50k runs 3,467 s on two core nodes and 2,069 s on four, with every one of the 12 steps COMPLETED
([evaluation 6.2](../docs/evaluation.md#62-measured), [`emr-steps.csv`](../experiments/results/phase-16/5-performance/emr-steps.csv)).
The Phase 14 run 8 on the same slice (commit `89712b4`) succeeded in 39 m 21 s
([Phase 14 final report](../docs/agent-runs/phase-14/final-report.md), section 2); it ran on a different commit and a
cluster with managed scaling, so it is not comparable to the Phase 15 fixed-size runs.

## 8. Entity-resolution method and evaluation

Entity resolution keeps uncertainty. Exact identifiers (ORCID, DOI) are authoritative: a conflict of two different
identifiers is rejected before scoring, a conflict group becomes CONFLICT, and two mentions kept apart never share a
canonical ID. The pipeline then scores candidate pairs with the pure feature functions, and only a bounded unresolved
band goes to an LLM adjudicator (`claude-haiku-5-5`, prompt `prompt-v1`, strict schema, at most 300 calls and a 650k token
bound). The adjudicator may abstain, an invalid response is recorded as abstention, and it can never name an identifier
that is not among the candidates. The cache key holds the input, prompt, model and policy
([Phase 5 gate](../docs/agent-runs/phase-05/human-gate.md), spec gate table). The policy is `er-policy-v2`. Entity
resolution is cross-source for DBLP identity, and a decision is a versioned record with an outcome of ACCEPTED, REJECTED,
UNRESOLVED or CONFLICT.

The evaluation is a held-out set. The human labelled all 294 pairs on 2026-11-17 in about 1.5 hours, on a page that
showed two records side by side and no score or outcome. No agent wrote a label, and the policy, thresholds and prompt
were frozen before labelling. 289 pairs are scored, because 5 labelled "unsure" are left out of every cell and
denominator. Phase 16 recomputed everything from the frozen files without rerunning or tuning entity resolution
([evaluation section 2](../docs/evaluation.md#22-measured); source
[`1-entity-resolution/summary.json`](../experiments/results/phase-16/1-entity-resolution/summary.json)). Label `local`.
For researcher pairs, precision is 1.000 (Wilson 0.912 to 1.000, 40 accepted pairs), but recall among candidate pairs is
0.444 (0.346 to 0.547, 90 labelled matches) and F1 is 0.615 (0.509 to 0.707): 37 of the 90 labelled matches are UNRESOLVED
and 11 are CONFLICT, which is the cost of not merging uncertain pairs. Coverage is 0.704. By path, the deterministic
bibliographic path reaches F1 0.974 and the probabilistic path 0.800.

The negative results are large and are kept. The LLM-adjudicated path accepted 1 of 40 labelled matches (recall 0.025),
37 of the 40 are UNRESOLVED, and the population abstention rate is 0.838; the raw files do not say why. For work pairs the
gold set has one labelled match in the scored paths, and it was REJECTED because the OpenAlex record also carries a thesis
DOI, so work precision, recall and F1 are mostly undefined and say little about work matching. The 25-pair work
`exact_group_check` result of 1.000 is a cluster-level check, not comparable to candidate-pair metrics. The two false
positives in the whole gold set are both in the researcher exact-group check, where one ORCID is shared by two people
([evaluation 2.2](../docs/evaluation.md#22-measured)). The population unresolved rate over all 12,002,394 researcher
decisions is 0.003989. One known limit is not fixable under the held-out rule: two works with the same title and year and
reversed author order are ACCEPTED (score 0.9866) under both policy versions
([evaluation 10.1](../docs/evaluation.md#101-threats-listed-in-decision-y10)).

## 9. Spark coauthorship graph, collaboration metrics, paths, communities, bridge analysis, and temporal analytics

Spark consumes the Hadoop and entity-resolution outputs from S3 and runs eleven jobs
([modules/spark/README.md](../modules/spark/README.md)): canonical tables, the windowed coauthorship graph, the six
collaboration metrics, connected components, sampled shortest paths with their evidence steps and an effective diameter,
label-propagation communities, bridges, k-core, the temporal comparison, bounded semantic summaries, and the exports in
Parquet and Neptune CSV with a load manifest. Spark is the right engine because these are iterative joins and
aggregations over a graph larger than one machine's comfortable memory, and the architecture forbids collecting the full
graph or all-pairs paths on the driver. Every `.collect` in the module, what it brings to the driver and the bound that
keeps it small is listed in [docs/spark-driver-collects.md](../docs/spark-driver-collects.md). The k-core is computed by
a distributed h-index iteration (decision K22).

On the accepted local run r4 (102k works; label `local`; run ID `sc-run:v1:08187dc4...`, metric version
`spark-metrics-v1`), the [Phase 6 gate](../docs/agent-runs/phase-06/human-gate.md) records 241,088 researchers (51,427
unresolved), 1.27M coauthor edges in window `all`, a largest component holding 88 percent of researchers, an effective
diameter of 7 from 64 sampled sources, and 25,763 communities in scope `resolved` for window `all`; all 33 invariants are
0, and two runs agreed in 32 of 32 tables. Phase 16 then checked the Neptune load export of that run
([evaluation section 3](../docs/evaluation.md#32-measured), label `local`): referential integrity is 1.0 for all seven
edge labels, there are no duplicate IDs or self-pairs, canonical order holds for all 2,600,504 `COAUTHORED_WITH` edges,
and the support check passes for all 2,600,504 edges (3,209,815 supporting works examined). A negative control shows
the check can fail: 13 of 200,000 mismatched pairs passed. The 30-edge provenance audit traced 30 of 30 edges through
seven steps to a DBLP source key. Two orphan rates are not zero: 0.342508 of venues (224 of 654, venues no exported work
uses) and 0.046603 of institutions. The support check proves that stored evidence agrees with stored authorship, not
that authorship agrees with the DBLP XML.

On AWS (label `aws`) the graph from the 50k run was loaded into Neptune with 8,306,611 vertices and 19,796,466 edges,
and the loader's own verification found 12 of 12 counts equal and 0 failures in 200 sampled edges
([evaluation 3.2](../docs/evaluation.md#32-measured)). The structural checks above were not run on the 50k graph, because
its export is not on disk. The Spark step took 1,200 s on the 10k run, and 1,966 s and 842 s on the 50k runs with two and
four core nodes ([evaluation 6.2](../docs/evaluation.md#62-measured)). A Phase 6 finding is carried as a known limit: the
Spark run ID hashes inputs, configuration and version labels, not code ([Phase 6 gate](../docs/agent-runs/phase-06/human-gate.md),
F1).

## 10. Storage architecture

Each store holds what it is good at. Neptune holds the graph and answers neighbour, path, component and community
questions through parameterized openCypher templates held as constants, with caller values passed only as parameters,
so user text never becomes database code. DynamoDB holds small keyed records that need conditional writes: the run
ledger, the entity-link cache, query sessions and job records, evidence bundles and the artifact registry (five on-demand
tables). The conditional create is what makes loading idempotent and makes the `Idempotency-Key` header safe under
concurrent requests. Ordinary S3, in seven purpose-specific buckets (raw, curated, graph, rag, artifacts, reports, logs),
holds the batch hand-off files, the long evidence text and the archive, and separate buckets let IAM be scoped by purpose
and let cleanup keep the evidence buckets ([docs/architecture.md](../docs/architecture.md), section 3). S3 is also the
only channel between batch stages, so a stage never depends on another's code.

The loader is idempotent. In Phase 7 (local fake stores, label `local`) a second load skipped every stage and the store
files were byte-identical before and after, and the first load matched the export manifest exactly: 1,217,177 vertices,
4,725,500 edges, 200 of 200 sampled edges verified, 1,052 artifact items and 1,069,310 entity-link items, with 0 rejects
([Phase 7 gate](../docs/agent-runs/phase-07/human-gate.md)). On AWS, the Neptune load of the 50k graph took about 58
minutes on a db.r6g.large in Phase 14 and about 62 minutes in Phase 15, against about 30 minutes planned
([Phase 14 gate](../docs/agent-runs/phase-14/human-gate.md), [Phase 15 cost log](../docs/agent-runs/phase-15/cost-log.md)).
The first Neptune choice, a db.t4g.medium, ran out of memory during the bulk load twice, and the loads need a
db.r6g.large (decision K31). The storage contract suite runs against fakes, and the AWS-tagged storage suite is the one ignored test in the check
(the [Phase 11 gate](../docs/agent-runs/phase-11/human-gate.md) assigns it to the human, after the base apply; this report does
not cite a record of that run).

## 11. S3 Vectors and optional OpenSearch design

S3 Vectors holds the semantic layer without a cluster: five indexes of 1024 dimensions, one per document type
(researcher-profile, collaboration-community, paper-abstract, collaboration-path and topic-institution-summary), at most
10,000 vectors in total under condition A5. The deployed runs wrote 9,500 `voyage-4-lite` vectors in all: 500 in Phase 14,
2,000 paper vectors for run A, and 4,000 profile and 3,000 paper vectors for run B ([Phase 15 final report](../docs/agent-runs/phase-15/final-report.md),
section 1; [Phase 14 final report](../docs/agent-runs/phase-14/final-report.md), section 2). Long text stays in ordinary
S3, and the vector metadata holds only compact fields and S3 pointers. The embedding step is idempotent: in the local Phase
8 run 9,550 units were embedded with 77 calls and 2,964,658 tokens, and a second run skipped all of them with no Voyage call
([Phase 8 gate](../docs/agent-runs/phase-08/human-gate.md), label `local`). Vector similarity only retrieves context, and is
never treated as proof of a coauthorship edge: a semantic item cannot verify a typed claim.

Retrieval on AWS (label `aws`; experiment E, 8 target questions asked twice) reached recall@1, @3, @5 and @10 of 1.000
and MRR 1.000 for the fused and the vector-only mode, with a Wilson lower bound of 0.676 per repeat
([evaluation 4.2](../docs/evaluation.md#42-measured), [`recall-at-k.csv`](../experiments/results/phase-16/3-retrieval/recall-at-k.csv)).
This is a ceiling, not an achievement to lean on: the questions name the researcher, so the result is close to a name
lookup, and the fused and vector-only rows are one measurement, because the runtime builds the semantic entries the same
way in both modes ([evaluation 4.1](../docs/evaluation.md#41-method)). **OpenSearch was not implemented** and not
deployed: there is no OpenSearch module in Terraform, and the comparison the specification mentions as optional was not
made ([infra/terraform/README.md](../infra/terraform/README.md), "Optional OpenSearch: not deployed";
[evaluation 9.1](../docs/evaluation.md#91-not-measured-not-applicable-or-null-in-a-summaryjson)). Graph-only retrieval
returns no semantic entries by design, so recall is not applicable there.

## 12. Runtime collaboration-analysis agents

The runtime workflow is ten stages in a fixed order, and only two of them call a model
([modules/rag/README.md](../modules/rag/README.md)): a query planner, a researcher resolver, collaboration metrics, a
path finder, a community analyst, semantic context, an evidence builder, answer synthesis, claim verification and an
audit stage. The planner maps a question to allowlisted operations and parameterized templates, so the model never writes
database code, and retrieved text is untrusted data. The metric, path and community stages are deterministic reads from
the graph and metric stores, so no model computes or alters a metric. Synthesis produces typed claims that must cite
evidence IDs, and the verifier, which is code and not a prompt, labels each claim VERIFIED, PARTIALLY_SUPPORTED,
UNSUPPORTED or CONFLICTING, removes or weakens what the evidence does not support, and abstains with a reason when
needed. The audit stage writes the bundle, with prompt and model versions, so the evidence chain is the proof and hidden
reasoning is neither stored nor exposed.

Answer quality was evaluated in three sets that are never pooled ([evaluation section 5](../docs/evaluation.md#52-measured)).
The recorded replay of 52 benchmark questions (label `local (fixture world)`) verified 0.901 of 243 claims (0.850 to
0.945), with identifier accuracy 0.951 and graph-path validity 0.968. The weak spots are named and kept: numerical accuracy
is 0.893 because all 15 misses are TEAM_SIZE claims (6 of 21 verified), abstention precision is 0.727 (8 of 11 abstentions
were expected, with false abstentions on b37, b38 and b44), and DESCRIPTIVE claims are 0.286 supported. The live Phase 9
runs on the local graph (label `local-live`; 20 answers, 9 abstained, 102 claims) verified 0.853. The Phase 15 AWS queries
(label `aws`; 271 answers, 1,518 claims) verified 0.940 (0.921 to 0.957), with 0.992 numerical accuracy (8 unsupported of
973), 155 of 155 identifier claims, 636 of 636 coauthor-edge claims and 121 of 121 graph-path claims; the claim-level
intervals at 100 percent are not reliable and are given as counts. The contradiction rate is 0 in all three sets, but this
evaluation did not test that the verifier can ever return CONFLICTING. The demonstration includes one unsupported-claim test
([demo item 16](../docs/demo-script.md)). The Bedrock provider exists in code
(`SCHOLARCHAIN_LLM_PROVIDER=bedrock`) but was **not exercised** on AWS: Bedrock quotas are 0 on this account, so the
Anthropic API was used with the instructor's approval, and the task roles grant no Bedrock permission in the committed
Terraform ([docs/architecture.md](../docs/architecture.md), section 2).

## 13. Microservice architecture and API

The services are a thin HTTP layer over the `rag` and `storage` modules. One image serves three route groups (query,
evidence and graph), each with its own bulkheaded executor, and the course deployment runs all three in a single `api` ECS
service behind an API Gateway HTTP API with IAM (SigV4) authentication, a VPC link and Cloud Map, so no domain, certificate
or hourly load balancer is needed. Splitting the groups into separate ECS services is a configuration change
(`ServiceMain --groups`), not a code change, and a route of a group that is not running returns 404
([modules/services/README.md](../modules/services/README.md), "Deployment shape"). That split was not deployed.
**What the records show about the deployed units.** Terraform defines four task definitions
([variables.tf](../infra/terraform/modules/runtime_compute/variables.tf) lines 119 to 168, with
[main.tf](../infra/terraform/modules/runtime_compute/main.tf)), built from three ECR repositories (`api`, `worker` and
`loader`). Two of them ran as ECS services: `api` (serving the query, evidence and graph route groups) and
`worker-service` (the queue-scaled service, which holds for 1800 seconds and runs no application code, decision H1).
The other two, `loader` and the embedding `worker`, are task definitions that the human ran on demand as one-off ECS
tasks. The records for this are [the deployment report](../reports/deployments/2026-11-23-course.md) (revisions of
`api` and `worker-service`), the [Phase 14 human gate](../docs/agent-runs/phase-14/human-gate.md) (the image tag in all
three repositories) and the [Phase 15 approvals](../docs/agent-runs/phase-15/human-approvals.md) (line 27: "api + worker
services"). Whether this meets the specification's baseline item "At least three independently deployable runtime
services exist" is the human's judgment. This report does not claim that it is met or that it is not met. There are ten routes
([docs/api.md](../docs/api.md)): `GET /healthz`, `/readyz` and `/metrics`; `POST /v1/query` (synchronous 200 or
asynchronous 202); `GET /v1/jobs/{jobId}` and its `/result`; `GET /v1/explain/{queryId}`; `GET /v1/evidence/{evidenceId}`;
and the graph node and neighbours routes. Every error carries a request ID and a trace ID, a repeated `Idempotency-Key`
returns the stored job, and a job whose task died reads as FAILED `JOB_ABANDONED` after a staleness window.

Two limits come from measurement. The first is the gateway's 30 s integration timeout against the service's synchronous
query timeout. The verdict in [service-limits.md](../docs/service-limits.md#api-gateway-30-second-integration-timeout-verdict)
is that the conflict is refuted for the deployed configuration: Terraform sets the synchronous timeout to 25000 ms on the
api task (decision K6), and no request over 30 s went through the gateway. The 60000 ms default in
`scholarchain-defaults.conf` remains a known limit, and behaviour above 30 s was not exercised. The second is latency: the
experiment D median latency of an HTTP 200 at one request at a time was 17.4 s, so synchronous queries can run near the
limits above, and the asynchronous path is the safe one ([evaluation 6.2](../docs/evaluation.md#62-measured), label `aws`). Under load, the admission limit refused requests
with HTTP 429 instead of queueing them (section 17). The route behaviour is covered by contract tests with example files in
`modules/services/src/test/resources/contracts/`, and the complete answer, evidence and explain path was recorded live in
Phase 15 (8 of 8 claims VERIFIED; [Phase 15 gate](../docs/agent-runs/phase-15/human-gate.md), "The live demonstration").

## 14. Terraform architecture

All infrastructure is Terraform under [`infra/terraform/`](../infra/terraform/README.md): a bootstrap stack that holds the
state bucket, and a `course` environment of modules (`foundation`, `iam`, `network`, `data_lake`, `dynamodb`, `s3_vectors`,
`ecr`, `emr`, `workflow`, `neptune`, `runtime_compute`, `messaging`, `observability` and `budget_audit`, under
[`infra/terraform/modules/`](../infra/terraform/modules/)). Two toggles
(`analytics_enabled` and `runtime_enabled`) are off by default, so the hourly and costly resources (the EMR cluster,
Neptune, the Fargate services and the NAT gateway) exist only inside a run window, and a toggles-off plan destroys exactly
31 resources and no store. The stateful stores have deletion protection off, and Neptune skips its final snapshot, because the
course environment is ephemeral and rebuilt from S3 (decisions T11 and I-11, stated as a risk, not a goal). Encryption uses
AWS-managed keys, not a customer-managed KMS key (decision T5), and EMR encryption in transit and on local disk is off, as a
stated gap (I-7). The evidence buckets are in their own module instance so that cleanup can keep them.

The plan discipline is the part worth reporting. Only the human applies, with the admin profile, and only a saved plan
whose sha256 the human typed. Before each approval a second reader examined the plan line by line, and the orchestrator
recomputed the checksum ([Phase 14 gate](../docs/agent-runs/phase-14/human-gate.md); [Phase 15 gate](../docs/agent-runs/phase-15/human-gate.md)).
The Phase 12 plans were 160 to add with both toggles off and 193 with both on (194 in the Phase 13 rerun), none to change
or destroy ([Phase 12 gate](../docs/agent-runs/phase-12/human-gate.md); [Phase 13 gate](../docs/agent-runs/phase-13/human-gate.md)).
In Phase 14 the human applied the plans recorded in the [deployment report](../reports/deployments/2026-11-23-course.md),
including the base stack (plan sha256 `675f7bb5...4207`), and rejected plan 12. Phase 15's last plan, `p15-w2-toggles-off`
(sha256 `d887224b...b412`; 31 deletes, 0 creates, updates or replaces; [approvals record](../docs/agent-runs/phase-15/human-approvals.md),
section W2-T), is the plan that produced the current deployed state. Deploy records show a matching plan checksum in 1 of 1
Phase 14 record and 6 of 6 Phase 15 records, and two Phase 15 deploys did not pass cleanly
([evaluation 8.2](../docs/evaluation.md#82-measured)): `p15-w1-analytics-on` failed at apply because EMR rejects a managed
scaling policy with minimum equal to maximum (decision W1-K1), and `p15-w2-runtime-on` ended DEPLOYED-SMOKE-FAILED because
the deploy's own smoke ran before the Neptune load finished.

## 15. Build, deployment, experiment, and reproduction automation

Every operation is a source-controlled script under [`scripts/`](../scripts/): `check.sh` (the full non-cloud validation,
including Terraform `fmt` and `validate`), `package.sh` (jars and the image, recording the commit and the tree state), `plan.sh`
(a non-destructive plan with a recorded checksum), `deploy.sh` (applies a plan that was approved by its checksum), `smoke-test.sh`,
`run-bounded-pipeline.sh`, `run-experiment.sh`, `archive-evidence.sh`, `rollback.sh` and `cleanup.sh`. `rollback.sh`, `cleanup.sh`
and `archive-evidence.sh` refuse inside an agent session, and `cleanup.sh` accepts only the human's admin profile for its destroy
mode, so the AWS-writing steps are the human's. The build is `sbt check`:
format check, compile, the tests of every project including `integrationTests`, the AWS-free contract tests, and then
`markTestRun`. The runbook ([docs/runbook.md](../docs/runbook.md)) orders the steps for deployment, smoke tests, common failures,
rollback, incident escalation and cleanup. **GitHub Actions workflows were not implemented**: there is no `.github/workflows/`
directory, and the scripts are the authoritative interface ([infra/terraform/README.md](../infra/terraform/README.md), decision
U11).

Reproducibility results, from the Phase 16 evaluation ([evaluation section 8](../docs/evaluation.md#82-measured)). A clean
`git archive` copy of commit `062bc7b` passed `sbt -batch clean check` (label `local`; 46 min 52 s; 2,775 tests, 0 failed,
8 skipped, 1 ignored; AWS-free contract tests 50 passed). The same pass for the final code commit `7fb89aa` is a Phase 17 gate
item, and it passed (label `local`; test-engineer's report [agent-report-test-engineer-b3t.md](../docs/agent-runs/phase-17/agent-report-test-engineer-b3t.md), log [clean-checkout-check.log](../docs/agent-runs/phase-17/logs/clean-checkout-check.log)): `sbt -batch clean check` once in a `git archive` copy of `7fb89aa` made by the human, 2026-11-29 19:12:34Z to 19:54:18Z, exit 0, final line `[success] Total time: 1156 s (0:19:16.0)`; scalafmt check passed; no `[error]` lines; nine test tasks, one pass: 2,775 tests (the sum of the Total lines), of which 2,767 passed, 8 skipped and 1 ignored, 0 failed, 0 errors (test-engineer's report lines 25 and 27 give the two passed counts that differ from the totals, 448 of 450 and 457 of 463; counted as in Phase 16); contract tests 50 passed, 0 failed, 1 ignored (`AwsStoresContractSuite` ignored, so no live AWS path ran); `Test marker updated after 9 passing test tasks`. The test task runs twice (about 19 minutes per pass), as observed before. The counts equal the Phase 16 clean checkout of `062bc7b` line for line (2,775, 0 failed, 8 skipped, 1 ignored). The summary lines print no project names, so no count is attributed to a project. Every table and plot of the evaluation
regenerated byte for byte after the freeze (86 of 86 files equal). The bounded pipeline replay is only partly shown: the export
report and the semantic-unit line counts are equal across the two 50k runs, but 18 of 40 S3 prefix-size leaves differ between the
2-core and the 4-core run, for a reason the files do not give ([evaluation 10.8](../docs/evaluation.md#108-a-reproducibility-finding-the-two-50k-runs-differ-in-s3-sizes-h-15-c-7)).
The commands of the README were replayed locally in Phase 17 (waves B2 and B1-fill, 2026-11-29, code commit `7fb89aa`, tree dirty with document
edits only; logs under [docs/agent-runs/phase-17/logs/replay/](../docs/agent-runs/phase-17/logs/replay/); the table is
[README section 11](../README.md#11-replay-record-who-ran-which-command)). `scripts/check.sh` printed `RESULT: PASS every gate passed` (38.6 min, exit 0;
[25-check.log](../docs/agent-runs/phase-17/logs/replay/25-check.log)). Its sbt "Passed: Total" lines, as printed and unlabeled by project, are 57, 360, 450, 212, 463, 123, 534, 201 and 375,
all with Failed 0 and Errors 0. The log holds three test runs, in this order: the `test` block (lines 1453 to 3133), the `contractTests` block (lines 3135 to 3162: nine "No tests to run" lines with Total 0, then
Total 50, Ignored 1, from the three `*ContractSuite` suites), and a second full pass of the nine projects (lines 5158 to 6050) that `markTestRun` runs, because it reruns `(Test / test)` for every project (`build.sbt` lines 366 to 374); the log ends with "Test marker updated after 9 passing test tasks". So the nine counts appear twice. Why the check alias runs the tests twice is an observation for build-engineer, not a finding of this report. `Q15ModelOutputSpec`: 16 tests, 0 failed. Hook tests: 675 total, 672 pass, 0 fail, 3 open
(`HK2-O01` to `HK2-O03`, known limits 8 and 9); `validate-agent-files.sh` OK (18 agents, 5 commands, 18 matrix rows, 675 cases). `scripts/package.sh --allow-dirty` (a deviation, because of the parallel document edits):
`RESULT: PASS`, nothing pushed, local image `scholarchain/services:7fb89aa58ad7`. The local smoke test passed 6 of 6, but only after the service was started as a host process from the jar of the packaged image,
with about 15 placeholder settings and `--root`: the documented `sbt ... ServiceMain --store fixture` form was not replayed as written (it hides those settings behind `...`), the image alone cannot run fixture mode,
and a container on Docker Desktop for WSL cannot serve the host's loopback (smoke test FAIL, exit 1, kept as a negative result; [README section 9](../README.md#9-known-limits), "Phase 17"). In wave B1-fill: the dangerous-command probe
(`-k G-015`) passed, `terraform fmt -check` and `validate` passed in all three roots, the README's fixture `curl` returned HTTP 200 with `answerStatus` `VERIFIED`, and `run-experiment.sh --check-only` was **refused** because the
tree was dirty (the success path of `--check-only` was not replayed). The AWS commands (plan, deploy, the pipeline, experiments, cleanup) cannot be
replayed by an agent, and are documented from the human's runs with the record file and date.

## 16. Security and threat model

[docs/threat-model.md](../docs/threat-model.md) covers the seven threats the specification names, each with the controls in the
code, the tests that cover it and the residual risk. In short: prompt injection is limited by the allowlisted plan operations,
parameterized templates, typed claims that must cite evidence IDs, and the rule that retrieved text is data; data poisoning by
conflict-preserving entity resolution and provenance on every record; credential exposure by Secrets Manager injection, log
redaction tests and the guard's secret-read rules; over-permission by scoped IAM (EMR may delete only in three buckets, the
loader writes only its own tables); denial of service by bulkheaded executors, the admission limit and the gateway throttle;
destructive commands by the guard, deny rules and read-only IAM for agents; and provenance tampering by content hashes and stable
IDs. The residual risks that the threat model carries into this report are in its section 8: planner misses and unverified text
outside typed claim fields; consistent forged identifiers undetected, and the reordered-author merge; keys held as environment
variables in the container and AWS CLI errors that can show an account ID; no authorization model beyond IAM, wildcard
resources where AWS has no resource-level support, and IAM that is not behaviour-tested; stalled connections past the front
pool and the 30 s gateway timeout; guard known limits 1 to 14 and limit 15 (auto and bypass mode have no permission prompt);
and evidence IDs that lack the run ID, a Spark run ID that ignores code, and unversioned curated and graph buckets.

Two statements about secrets are bounded to their evidence. No real key was found in the committed history: the orchestrator's read-only scan on
2026-11-29 of all 136 commits (`git rev-list --all`) found the Anthropic-style key prefix only in three fake sentinel forms (9 occurrences) and the AWS access-key prefixes
only in one fake form (4 occurrences)
([orchestrator notes](../docs/agent-runs/phase-17/orchestrator-notes.md), "Orchestrator key scan"). The tree holds
those strings as test fixtures for the redaction and leak tests, for example `tests/adversarial/Q15Support.scala:77`, and
in the archived Phase 9 test diff `docs/agent-runs/phase-09/diff-tests.patch:2579`; the README names the places that the
scans and the two reviews found, by file and line, without reproducing the values ([README section 10](../README.md#10-security)). That scan covered only
the Anthropic-style and AWS access-key forms. The final review's tree scan covered more and found two Voyage-style
fake values and a public AWS documentation example secret, also listed in the README
(`docs/agent-runs/phase-17/review-report.md`, Part B check 8). The re-review found a third Voyage-style fake value at
`modules/services/src/test/scala/org/scholarchain/services/AuthHealthSpec.scala:518` and its archived copy at
`docs/agent-runs/phase-10/diff-services.patch:5048` ([review-report-2.md](../docs/agent-runs/phase-17/review-report-2.md), Part A
finding 4); the README lists it too, so the README names every place that the two reviews found, not more than that. Second, by rule no agent reads or prints `ANTHROPIC_API_KEY` or `VOYAGE_API_KEY`, and the gates of Phases 5, 8 and 9 state that the real model
and embedding calls of those phases were the human's. The account number appears as `<account-id>` in committed evidence, and the gates record the scans before each commit. The
account-number exposures that did happen were in session transcripts only, and are listed in the [Phase 14
gate](../docs/agent-runs/phase-14/human-gate.md).

## 17. Elasticity experiments

All results here are labelled `aws` and come from the human's Phase 15 runs, with one run per level, so no interval is given for
any latency, delay or cost ([evaluation 6.1](../docs/evaluation.md#61-method); the summary is
[experiments/results/phase-15/summary.md](../experiments/results/phase-15/summary.md), derived tables under
[`derived/`](../experiments/results/phase-15/derived/)). The elasticity claim is narrow, and the report keeps it narrow.

**EMR resource scaling (experiments A and B).** The same 50k-work input, jar and configuration ran on two fixed-size clusters
(no managed-scaling policy, because EMR rejected one with minimum equal to maximum). The pipeline took 3,467 s on 2 core nodes and
2,069 s on 4, a ratio of 1.676, and the Spark step 1,966.2 s against 842.1 s, a ratio of 2.335, for twice the nodes; node-hours
were 2.900 and 2.917 ([evaluation 6.2](../docs/evaluation.md#62-measured), [`emr-runs.csv`](../experiments/results/phase-16/5-performance/emr-runs.csv)).
The explanation that the Spark step gained more than the node ratio because 2 core nodes gave 4 executor slots and 4 core nodes
gave 12 is a hypothesis, unverified. Two points do not establish a scaling law, and this is resource scaling, not automatic
elasticity (condition A6). The B manifests' literal `configurationHash` rule cannot match by construction, because the hash
covers the cluster ID, the run paths and the run label; A6 is met in substance ([Phase 15 gate](../docs/agent-runs/phase-15/human-gate.md)).

**Worker scale-out and scale-in (experiment C).** The embedding-worker ECS service scales on SQS queue depth with a target
tracking policy (target 10 messages). In run 2 the alarm fired 264.5 s after the seed ended, the desired count became 2 within
0.2 s of the alarm, and two tasks were running within 37.5 s (an upper bound, sampled every 30 s). Scale-in took 360 s from the low
alarm to desired 0. This is the measured elastic event. It is also weak: the run ended RUNNER-FAILED because the runner's purge
and reset hit read timeouts, the human purged the queue by hand at about 19:51Z, the scale-in was observed afterwards by read-only
polls, and run 1 failed on a runner fault (the sampler file already existed). It tests the scaling policy, not queue drain, because
no consumer reads the embedding queue ([evaluation 6.2](../docs/evaluation.md#62-measured), `plot-c-markers.csv`).

**Query load (experiment D).** At concurrency 1, 10 and 50 (a level of 100 was not run, by decision, so D has three levels, one
fewer than the specification's "at least four"), the API did not scale out: desired and running stayed at 1, the maximum 1-minute
CPU was 22.15 percent against a target of 60, and AlarmHigh stayed OK. The admission control shed load instead: 36 of 60 requests
got an application HTTP 429 at c10 and 168 of 200 at c50, with 20 more gateway 429 at c50, and at c50 no request returned HTTP 200
(non-2xx rate 0.950, Wilson 0.910 to 0.973, though requests in a burst are not independent). The API's scaling delay is therefore
unmeasured, and overload protection acted before scaling could ([evaluation 6.2 and 6.3](../docs/evaluation.md#62-measured),
[`d-per-level.csv`](../experiments/results/phase-16/5-performance/d-per-level.csv)).

**Failure and recovery (experiment F, API variant).** The human stopped the one running API task. The gateway outage was 34.0 s
(15 gateway 5xx), the replacement was serving `/readyz` 36.2 s after the stop, and the service was steady after 73.7 s. Of four jobs
in flight, three finished and one was lost; 8 of 60 load requests got HTTP 500 and were replayed. The worker-stop variant of F and
the 4-repeat variant of E were not run, by decision (the cut order in the Phase 15 gate). Dead-letter behaviour is not shown, because
no consumer reads the queues ([evaluation 9.1](../docs/evaluation.md#91-not-measured-not-applicable-or-null-in-a-summaryjson)).
Section 21 gives the incident.

## 18. Retrieval and answer evaluation

The retrieval result is in section 11 and the answer-quality result in section 12, with their raw files. This section states how
far to trust them. The instructor's condition requires evaluation data not to be produced by the prompt that wrote the answer, and
the claim verdicts come from the deterministic verifier (code), with a human rating on top. The ratings are weak evidence: one rater
rated 12 answers, not the 20 planned, because the answer text lives only in QuerySession rows whose 24-hour TTL had expired before
the export, and near-identical answers were rated in five groups that share scores. The 10 Phase 15 items are 4 independent
judgements, with a mean usefulness of 3.7 over items (3.25 over groups) and clarity 3.4. The two lowest-rated groups are the
abstentions (usefulness 2, and 1 for the answer whose graph read timed out at 10,000 ms), while every answer with claims was rated 5
for usefulness ([evaluation 5.4 and 5.5](../docs/evaluation.md#54-measured-human-ratings)). Together with the 0.896 agreement of the
answer status between the two E repeats (43 of 48 pairs; variability, not an interval), they show a pattern and support no statistical
statement. E vector-only has a support rate of exactly 0.000, by design, because vector retrieval returns no graph facts, so its claims
are DESCRIPTIVE; the E fused rate (0.813) is lower than graph-only (0.987), and the raw files do not say why
([evaluation 5.2 and 5.3](../docs/evaluation.md#52-measured)). The AWS answer set mixes load, smoke and experiment answers from two graph
runs (10k and 50k), so its overall rates describe that mix, not a user workload. Nothing about G-question retrieval, precision at K or
nDCG was measured, for lack of labels.

## 19. Agentic factory evaluation

Phase 16 mined the Markdown reports of Phases 0 to 15 ([evaluation section 7](../docs/evaluation.md#72-measured), label `local`,
[`summary.json`](../experiments/results/phase-16/6-factory/summary.json), [`counts.csv`](../experiments/results/phase-16/6-factory/counts.csv);
every count lists its source lines in `evidence-1.csv` to `evidence-8.csv`). Measured: 46 `BLOCKED-ON` events, 25 of them routing refusals
that name a different owner; 35 report lines containing the text "BLOCKED by", which is a lower bound because the rule is case-sensitive and
at least 19 more guard blocks are recorded in other wording in Phase 15 reports; 60 review report files; 424 parsed reviewer findings
(BLOCKER 1, CRITICAL 0, MAJOR 64, MINOR 288, NIT 60, NOTE 11); and 18 "Manual changes" entries in the gates, an approximate count. The
gate-recorded repair rounds, by phase, add to 29 (the sum of the table in section 6, computed here). The severity scale differs between phases,
so counts across phases are approximate. These are counts of events, not a rate of success.

**What could not be derived.** Seventy-five factory counts are "not derived (needs human judgment)", and this is a known limit, not asked for
again ([evaluation 9.2](../docs/evaluation.md#92-factory-counts-not-derived-needs-human-judgment)): first-pass acceptance by agent (32 units; the
script's rule gives bounds only, 0 to 32 of 76 units), manual interventions in phases without a "Manual changes" section (10), human decisions that
changed an agent's output (16), the classification of each hook-block candidate as an unsafe action stopped or a false block (1), and artifacts that
needed substantial human rewrite (16). The number of ownership violations caught is also not derived. The factory counts for Phases 16 and 17 are added
at the Phase 17 gate, recorded in the Phase 17 orchestrator report, [docs/agent-runs/phase-17/final-report.md](../docs/agent-runs/phase-17/final-report.md), section "Factory counts".

**The four categories the specification requires.** The evidence supports these statements and no more.

*Agent-generated and accepted without code change.* No per-artifact count exists. At gate level, 15 of the 16 phases have one or more repair rounds
recorded, and Phase 14 records none, though it has in-wave repairs ([evaluation 7.3](../docs/evaluation.md#73-interpretation)). What the records do show
is individual changes that passed review untouched: the Phase 14 fixes K29 (Neptune egress) and K30 (Cloud Map lifecycle) each ended in code-reviewer
APPROVE with no findings and were committed as reviewed (`review-report-k29.md` and `review-report-k30.md` in [`docs/agent-runs/phase-14/`](../docs/agent-runs/phase-14/)),
and the 14 Phase 14 commits were each reviewed before the human committed them. These are examples, not a rate.

*Agent-generated and repaired by another agent.* The repair is done by the owner of the path, in a fresh invocation, on findings from code-reviewer,
test-engineer or the human. The reviewer never edits. Cross-agent repair is visible where one agent's tests exposed another's defect: Phase 11's seven
defects were found by test-engineer's adversarial tests and by review and fixed by domain-engineer, rag-engineer, service-engineer and spark-engineer.
The 29 gate-recorded rounds are the aggregate. Phase 14 adds in-wave cycles (two REQUEST_CHANGES reviews, k22 and k31-k32, and four repair-named reports),
and Phase 15 six REQUEST_CHANGES reviews and seven repair-named reports ([evaluation 7.2](../docs/evaluation.md#72-measured)).

*Agent-generated and manually edited.* Manual editing is allowed if disclosed, and these are all the disclosures in the gates.
Phase 0: none; the work order was re-sent after an indirect first prompt. Phase 1: the human wrote the gate file and repair records `repair-03.md`,
`repair-04.md` and `repair-05-07.md`, appended `repair-05-decisions.md`, copied the c-2 report by hand from the session cache, added five Bash allow rules
to the uncommitted `.claude/settings.local.json` for an unattended overnight run, created `ProbeSample.scala` by hand to trigger the stop hook and deleted
it, and corrected the Claude Code environment before the phase; the gate states "No constitutional file was edited by hand". Phases 2 to 5: the human's
`settings.local.json` rules, the Docker integration, the manual DBLP download and tier files (gitignored), a throwaway-copy check that build-engineer could
not run, and recorded agent lapses against "files change only through Write or Edit" (a `python3` heredoc write by domain-engineer and a `sed -i` by
dataset-engineer in Phase 3, two shell writes in Phase 4, a shell edit of `fetch_enrichment.py` in Phase 5). Phase 5: the human ran the real model calls in a
plain shell. Phase 6 onward: the human appended accepted-commit lines to the gate files of phases 00 to 05 and 12; the Phase 6 `sed -i`. Phase 14: read-only
IAM added to the operator user outside Terraform (K8, K16), EMR clusters terminated by hand (K13 and later), and the toggles-off deploy started before the
preflight reported. Phase 15: the C queue purge at about 19:51Z, Neptune stopped (19:59Z) and started (about 03:10Z) outside Terraform, the F-api task stop, one
orchestrator heredoc into `cost-log.md` and one experiment-engineer heredoc edit of its own script, and the summary saved by the human after a subagent write was
refused. Phases 9 to 13: agent-reported rule breaks (shell or Python file edits instead of Write or Edit, a period of two concurrent `sbt check` runs, leftover watchers), each listed in its gate, none outside the
agent's own paths. Phase 16: the human's QuerySession scan, the clean-checkout `git archive` and the copy of its log, and the ratings; one `python3` heredoc edit by an experiment-engineer run and one denied
heredoc edit that was redone with Edit; and the correction of one sentence in `docs/evaluation.md` authorised outside the repair-round count (H-21). **Phase 17**: the student's name, Andres Popoca, is recorded in this file and the README (decision P17-H3), the human types the
university email into them (Z3, no agent writes an email address), adds the video link, copies the large logs into
`docs/agent-runs/phase-17/logs/` (agents cannot write there), makes the `git archive` of `7fb89aa` for the clean-checkout run, and will fix the Part A report's `RISKS:`
line at the gate (the line there still reads as a list of defects, `agent-report-documentation-engineer-a1.md` line 43; the human's change is future, not done). **Phase 17 manual steps, as recorded in the [orchestrator notes](../docs/agent-runs/phase-17/orchestrator-notes.md).** Done by the human: the `git archive` copy of `7fb89aa` for the clean-checkout run (P17-H1); the copies of the replay logs, the link-check log and the cleanup logs and inventories into `docs/agent-runs/phase-17/logs/` (P17-H2, P17-H7); the evidence archive before the cleanup; the cleanup rehearsal and the final cleanup; the post-cleanup check; the billed-total readings (P17-H7, [billed-totals.md](../docs/agent-runs/phase-17/billed-totals.md)); the name given for the README (P17-H3); the deadline decision (P17-H5); the copy of the clean-checkout log into `docs/agent-runs/phase-17/logs/clean-checkout-check.log` (done during the re-review; sha256 `cbd3920c…34da4`); the correction of the demonstration recording status (P17-H8, applied in the erratum run); and, as a **disclosed manual redaction of evidence (decision P17-H9)**, the masking of 22 lines of `docs/agent-runs/phase-17/logs/cleanup-final.log` in place with `<account-id>` before the commit (the original stays outside the repository; `grep -c` for the shortened-ID pattern now prints 0 on the file; no digit is quoted here). Still to come at wave B4: the university email (Z3), the demonstration video link, the repository URL, the final tag, the fix of the Part A report's `RISKS:` line, and the commit and push. **Phase 17 process record (a rule slip, disclosed):** in wave B2 the
documentation-engineer replay run reissued some commands that the guard had blocked (read-only listings, `for` loops, `awk` programs and a `timeout N bash -c` wrapper) through helper scripts it wrote under
`/tmp` (`run.sh`, `wait.sh`, `scan.sh`, `serve.sh`). That is the pattern of known limit 1 in `docs/agents.md` (the guard does not see inside a script an agent writes and runs), and the work orders say
not to retry or work around a block. Every output went under `/tmp`; no repository file and no AWS resource was touched, so it is recorded as a rule slip and not as a safety event. Source:
[agent-report-documentation-engineer-b2.md](../docs/agent-runs/phase-17/agent-report-documentation-engineer-b2.md), "Guard blocks" and the orchestrator notes at its end. Hand edits to constitutional files: none.

*Human-authored prompts, labels, decisions and explanations.* The work orders (`prompt.md` per phase: the specification's text plus numbered human decisions),
every `decisions.md`, every `human-gate.md` with its ratification statement, the 294 entity-resolution labels, the 12 answer ratings, the repair-round counts
for phases 05, 14 and 15, and every AWS write. The human drafted the work orders with a separate Claude Code planning session outside the repository, which
read repository files, ran the hook tests and validator read-only, and wrote only the files the gates list (decisions, repair prompts and gate records). It wrote
no label, no agent-owned path and no constitutional file ([Phase 1 gate](../docs/agent-runs/phase-01/human-gate.md), "Process notes").

## 20. Cost analysis

The ceiling is $25 for "AWS resource consumption before credits are applied and all external API expenses"
([instructor approval](../docs/agent-runs/instructor-approval-2026-11-19.md), condition A10). All figures below are estimates or posted
amounts as the cost logs state them, with their source. The billed totals read on 2026-11-29 are at the end of this section; they are as posted and not final (the November invoice is final only in December).

**Per phase, as recorded.**

| Phase | Estimate or posted figure | Source |
|---|---|---|
| 5 (LLM adjudication, local) | $0.0735 (505,961 tokens in, 45,875 out) | [Phase 5 gate](../docs/agent-runs/phase-05/human-gate.md) |
| 8 (Voyage, local) | 2,970,530 tokens, inside Voyage's free tokens | [Phase 8 gate](../docs/agent-runs/phase-08/human-gate.md) |
| 9 (model spend, local) | about $0.19 | [Phase 9 gate](../docs/agent-runs/phase-09/human-gate.md) |
| 12 (bootstrap stack only) | not stated in the gate; one S3 state bucket applied | [Phase 12 gate](../docs/agent-runs/phase-12/human-gate.md) |
| 7, 10, 11, 13 | no AWS, Anthropic or Voyage spend (the gates state "none") | gates 07, 10, 11, 13 |
| 14 (apply and deploy) | bound $3, raised to $5, $7 and $9; estimate at close about $9.5 to $10.5, about $0.5 to $1.5 over the bound | [Phase 14 cost log](../docs/agent-runs/phase-14/cost-log.md), [gate](../docs/agent-runs/phase-14/human-gate.md) |
| 15 window 1 | estimate about $1.85 typical with tax; Nov 26 posted $1.98 pre-tax | [Phase 15 cost log](../docs/agent-runs/phase-15/cost-log.md), [gate](../docs/agent-runs/phase-15/human-gate.md) |
| 15 window 2 | estimate about $6.4 with tax; projection about $6.1 to $6.7 with tax | same |
| 16 (evaluation) | $0, no AWS, Anthropic or Voyage call | [Phase 16 gate](../docs/agent-runs/phase-16/human-gate.md) |

Posted amounts before window 2 (Cost Explorer, usage only, pre-tax): Nov 23 $1.39, Nov 24 $5.00, Nov 25 $3.15, Nov 26 $1.98, in all $11.53, or about $13.26
with tax. The Phase 14 baseline, reported by the human on 2026-11-23 for 2026-11-01 to 2026-11-24 ([Phase 14 cost log](../docs/agent-runs/phase-14/cost-log.md) lines 8 and 9), was $32.07 billed before credits and $32.07 after credits, with $27.86 of it the Neptune charge described
below ([Phase 14 cost log](../docs/agent-runs/phase-14/cost-log.md), "Baseline"). Per-experiment estimates are in
[evaluation 6.2](../docs/evaluation.md#62-measured) (for example run A $0.55, B 2-core $0.83, B 4-core $1.12 in the manifests, against cost-log cluster-time
figures of about $0.80, $0.86 and $1.44), and they are not billed amounts. The B 4-core cluster ran about $0.3 over its manifest estimate, a negative result kept.
The Phase 14 overrun came from a runtime window of about 5.8 h instead of 3 h, because two defects (K33 and K34) were found live while a db.r6g.large Neptune billed,
and from a bulk-load I/O cost that was never estimated. The Phase 15 window-2 overrun came from the B 4-core cluster's idle wait, a 62-minute Neptune load, a 7.3 h
break with Neptune stopped instead of 3.5 h, and the block C recording.

**Model and embedding spend** is tracked separately from the AWS bill: Phase 15 window 2 about $0.65 to $0.70 (E $0.2026 for 96 requests, D $0.1159 for 42 admitted jobs,
F-api $0.3254), window 1 about $0.02, with Voyage about 367k tokens in window 1 and about 2.1M document tokens in window 2 ("price basis not confirmed")
([Phase 15 cost log](../docs/agent-runs/phase-15/cost-log.md)). These are audit-token estimates, not provider invoices.

**A10 is NOT MET on the strict basis.** This is the Phase 15 gate's decision, unchanged at Phase 16. Its two figures, quoted exactly as the gate states them
([Phase 15 human gate](../docs/agent-runs/phase-15/human-gate.md), "Instructor conditions"):

> **A10, NOT MET on the strict basis.** The ceiling is $25 for "AWS before credits plus all API costs". The November
> AWS bill is about $50.80 with tax. That includes the Nov 21-22 accident, an accidental Neptune db.r8g.xlarge
> I/O-Optimized deploy outside the project: $27.86 pre-tax. Project-only, the AWS figure is about $18.8 with tax, with
> model and Voyage spend on top. The project's own cost rule (L11) leaves the accident out. The instructor has not
> agreed to that exclusion, and this record does not claim so.

The Phase 15 final report adds that the accident was about $32.0 with tax and that the orchestrator's earlier projection was about $19.4 to $19.95 with tax
([Phase 15 final report](../docs/agent-runs/phase-15/final-report.md), section 5, row A10). The Phase 14 cost log describes the same $27.86 as "an unrelated
personal project (its cluster is deleted)", while the Phase 15 gate calls it an accidental deploy outside the project. The two descriptions of its origin differ, both are the
human's records, and the amount is the same in both.

**Billed totals (label `aws`, billed, as posted).** The human read the consoles on 2026-11-29 after 13:38 CST; the figures are recorded verbatim in
[`billed-totals.md`](../docs/agent-runs/phase-17/billed-totals.md), and no agent made a cloud or provider call. Time window: November 2026 month to date. The figures lag about a day, so they may not include the hours
of the 2026-11-29 cleanup, and the November invoice is final only in December. AWS before credits: **$50.87**, from the Billing console cost-by-service view: Neptune $31.05, EC2 compute $6.90, EC2 other $2.92, EMR $1.55,
others $1.88 (together $44.30 before tax), and tax $6.57. The "others" line is not broken down further. The Phase 15 reading of about $50.80 with tax (above) is the earlier figure for the same bill.

**Condition A10, both bases, as recorded.**
- **Strict** (AWS before credits plus all API costs): $50.87 + $0.95 + $0.00 = **$51.82**, above the $25 ceiling. **A10 is NOT MET on this basis.**
- **Project-only:** the bill includes the 2026-11-21 to 22 accidental Neptune deploy outside the project ($27.86 pre-tax, per the Phase 15 gate). Without it, AWS is about $18.9 with tax, and about $19.85 with the API costs,
  under the $25 ceiling. **The instructor has not agreed to that exclusion**, and this report does not claim it.

**Costs before and after credits (condition A11).** $50.87 before credits. An AWS Student Builder promotional credit of $50.00 has $0.57 remaining, so $49.43 was applied. The amount out of pocket is about $1.44. The
Phase 14 baseline of 2026-11-23 ($32.07 before and after credits, above) is the earlier reading.

**Anthropic and Voyage totals from the provider consoles.** Anthropic **$0.95** for November month to date (console "data as of Nov 29, 6:33 PM UTC"). Voyage **$0.00** for November (`voyage-4-lite`). These are the human's console
readings; the audit-token estimates above are not provider invoices.

## 21. Failures and incident analysis

Failures are kept in the record because they are the evidence that the gates worked and that the system was run for real.

**The incident.** INC-2026-11-28-F-API is the planned stop of the one running API task ([incident record](../docs/incidents/2026-11-28-f-api-task-stop.md)). The human ran
`aws ecs stop-task`; the gateway returned 14 HTTP 500s and one 503 for 34.0 s while the Cloud Map integration had no target; ECS replaced the task unaided on the same task
definition revision, so no rollback was run or needed. Four jobs were in flight; three finished and one, `75e8b9da`, stayed RUNNING and reads as FAILED `JOB_ABANDONED` after 300,000 ms,
with no audit row. The cause is partly designed and partly a defect: the shutdown hook has no drain, no readiness flip and no `awaitTermination`, and `runJob` catches only `NonFatal`, so an
interrupted job gets no terminal write (`ServiceMain.scala:148-151`, `HttpLayer.scala:284` and `:400-404`, `QueryService.scala:508-514`). Two of the record's explanations are hypotheses and are
marked so: the late SIGTERM and the cause of the truncated log line. The exercise also had a measurement flaw: all 844 job polls got HTTP 403, because the colon in the job path is mis-signed by
`curl --aws-sigv4`, a cause found by elimination and not reproduced, so the runner's job counts are not measurements and the true numbers come from QuerySession rows. The human decided
that no code changes are made before submission (decision W2-X), so this is a known limit (section 23). The incident record lists the follow-up owners and preventive tests.

**Phase 14 (apply and deploy), where failures were frequent and each is a decision.** The first analytics-on apply was rejected because EMR does not support `m5.large` (K9). The second cluster
terminated with errors because the EMR service role was denied `ec2:CreateNetworkInterface` for a missing tag (K10, K11). Run 1 failed because the primary node had no TCP 9443 egress to the EMR
service (K12 to K14). Later runs failed on entity resolution picking the wrong Java (K17), on a Spark input that required an adjudication cache (K18), and on Spark loading empty datasets (K21); the
human terminated clusters by hand after runs 1 and 4 (K13, K20). The k-core and a stage timeout were reworked for run 7 (K22, K24), and an exports stage was added (K26, K27). The first Neptune bulk load
failed because the security group had no egress to S3 (K29), a perpetual provider diff on the Cloud Map service made plan 12 unapproved (K30), the load ran out of memory on db.t4g.medium (K31), a
reload guard mishandled Neptune's 400 answer for an unknown load (K32, K33), and `curl --aws-sigv4` mis-signed paths with `%3A`, which made the smoke checks fail with 403 until an in-script signer
replaced it (K34). The final full smoke passed 6 of 6, and runs 1 to 7 are the failed, cancelled or export-less attempts of the AP7 sequence ([Phase 14 final report](../docs/agent-runs/phase-14/final-report.md),
sections 2 and 3; [deployment report](../reports/deployments/2026-11-23-course.md), "Decisions K9 to K25").

**Phase 15 (experiments).** Runner faults: C run 1 (the sampler file already existed; fixed in commit `60cd923` with a regression test), C run 2 (one-attempt reads under transient timeouts; manual purge),
F-api attempt 1 (the human-action block went only to `runner.log`, so the gate timed out), and the 403 job polls above. Infrastructure and process: the first window-1 apply failed (W1-K1), the first
toggles-off was refused, the first window-1 load attempt failed, and the first smoke after the Neptune start abstained on a 10 s graph timeout, probably a cold start. The deploy records `p15-w1-analytics-on` (FAIL at apply)
and `p15-w2-runtime-on` (DEPLOYED-SMOKE-FAILED) are in [evaluation 8.2](../docs/evaluation.md#82-measured). The Phase 15 gate lists the guard false blocks for factory-engineer, and the shell writes
against "files change only through Write or Edit" (one by the orchestrator and one by experiment-engineer, both disclosed).

**The November 21 and 22 accident, as the gates record it.** An accidental Neptune db.r8g.xlarge I/O-Optimized deploy on Nov 21-22, outside the project, cost $27.86 pre-tax, about $32.0 with tax
at the bill's 14.9 percent tax rate; "nothing of it has run since" ([Phase 15 cost log](../docs/agent-runs/phase-15/cost-log.md), "L11 basis"; [Phase 15 gate](../docs/agent-runs/phase-15/human-gate.md)). It is the
reason A10 is not met on the strict basis (section 20). It is not a failure of the pipeline that this report describes, and it is not hidden.

**Earlier phases.** The failures are in each gate: the Phase 1 guard needed seven repair rounds, the Phase 6 coauthor edge file carried a list-valued field that Neptune's bulk loader rejects (finding 1, fixed in
Phase 7), the Phase 5 evaluation had two defects in how `resolve` applied the cache, and Phase 3's DBLP sample had to be synthetic because dblp.org served challenge pages to scripts.

## 22. Threats to validity

The full list is [evaluation section 10](../docs/evaluation.md#10-threats-to-validity); these are the threats that most change how to read the results. The gold set is small and its selection over-samples
the uncertain band: 40 accepted researcher pairs give a precision interval down to 0.912, one human labelled every pair, and the work half has one labelled match, so work-matching quality is not shown.
The runs are scaled down: the AWS graphs are about 10k and about 56k works with at most 10k vectors, and the 102k-work local run is extra evidence only (A11). The benchmark and the retrieval questions were
written by the same project, so there is no independent benchmark, and the retrieval questions name the researcher, which puts retrieval at a ceiling that cannot separate the modes. The EMR comparison has two
sizes and one run each, with no interval, and both AWS runs used the `dblp-only` profile, so the enrichment datasets are not in the AWS measurements. The AWS answer set pools answers from two graph runs and the
answer rows do not record which. Model nondeterminism changed the answer status in 5 of 48 repeated queries. The ratings come from one rater on 12 answers. Several intervals are not presented as valid, because they
treat clustered claims or repeated questions as independent, and the plain counts are given instead ([evaluation 10.9](../docs/evaluation.md#109-statistical-intervals)). The Phase 15 archive masked 12-digit runs as
`<account-id>`, which landed inside hashes in some files; Phase 16 inventoried 68 joins by hand, found 2 affected, and both were handled with no figure changed, though a join missed by hand is not excluded
([evaluation 10.7](../docs/evaluation.md#107-masked-values-in-the-phase-15-archive-h-16-c-5)). The two 50k runs differ in S3 sizes in 18 of 40 leaves. The reviewer's alternative explanation for those byte
differences, alongside the part-file guess that the on-disk object counts weaken (equal for 14 of the 16 byte differences), is a recorded Phase 17 carry; neither explanation is verified
([evaluation 10.8](../docs/evaluation.md#108-a-reproducibility-finding-the-two-50k-runs-differ-in-s3-sizes-h-15-c-7)). The factory counts have the limits stated in section 19, including the lower-bound guard count and the
repair-round basis. The A10 ceiling is not met on the strict basis (section 20).

## 23. Limitations

Stated plainly, grouped by kind.

**Not implemented.** OpenSearch (no module, no comparison). GitHub Actions workflows (no `.github/workflows/`). A queue consumer for the embedding queue, so no queue drain and no dead-letter behaviour is shown.
An SQS query queue (the asynchronous path runs in the process, with state in QuerySession). Glue Data Catalog, EventBridge rules and interface VPC endpoints. Automatic EMR elasticity (the comparison is resource scaling).
The Bedrock provider path is implemented in code but was not exercised, and the Terraform task roles grant no Bedrock permission. Separately deployed runtime services: two ECS services ran (`api`, with the three route groups, and the queue-scaled `worker-service`), and two task definitions (`loader` and the embedding `worker`) ran as one-off tasks (section 13); whether that meets the baseline item "at least three independently deployable runtime services" is the human's judgment.
([docs/architecture.md](../docs/architecture.md), "Optional components not implemented").

**Not run, by decision.** Experiment D at concurrency 100, the worker variant of experiment F, and the 4-repeat variant of experiment E. The decision is the cut order recorded in the Phase 15 gate, taken to stay near the
cost ceiling.

**Not measured.** Billed totals before the Phase 17 fill-in; retrieval on the 8 G questions, precision at K and nDCG; abstention quality on the AWS and local-live sets; structural graph checks on the 50k graph; any interval
for latency, delay, throughput or cost; and the factory counts listed in section 19 ([evaluation section 9](../docs/evaluation.md#9-missing-data)).

**Known defects, not fixed (no code change before submission).** From the incident and the Phase 15 gate (carried with owners in the [Phase 15 final report](../docs/agent-runs/phase-15/final-report.md), section 7): graceful
shutdown of the API (no drain, an interrupted job gets no terminal write; owner service-engineer); the colon-path signing and stateless polls in `load-tests/async-probe.sh:236`, `:353` and `:356-358`, the gate block that reaches only
`runner.log` (`experiments/runners/api-task-stop.sh:265-277` with `scripts/run-experiment.sh:180-187`) and the one-attempt reads in `experiments/runners/queue-scaling.sh:108-124`, `:156-190` and `:277-285` (owner
experiment-engineer); an explicit ECS `stopTimeout`, which is not set, so the 30 s default applies (owner infra-engineer); and the two test gaps in `experiments/tests/test_derive_phase15_tables.py:175-193` against
`experiments/scripts/derive_phase15_tables.py:94` and `:693` (finding N2, owner experiment-engineer). The Phase 16 review's defects in the frozen raw outputs ([evaluation 10.11](../docs/evaluation.md#1011-known-defects-in-the-frozen-raw-outputs-not-fixed-y9))
stay as known limits: no answer row records its graph run (A-F3), some claim intervals are too narrow (A-F4), the pooled n=16 intervals (A-F5), the guard-block rule is case-sensitive (B-2), hardcoded notes in the factory script
contradict the human's Phase 14 value (B-5), the ownership-violation count is missing (B-11), the group scripts can overwrite frozen outputs on a default rerun (B-12), and other source-note and wording defects (B-4, B-6, B-13 to B-17, B-20, A-F6, A-N1).
No `-v2` folder was written. One observation is for the build owner: one `sbt check` runs the tests twice (evaluation 8.2).
**A masking gap in the cleanup script's log filter (found by the Phase 17 re-review, owner infra-engineer, not fixed: Phase 17 allows no script change).** `sc_mask_registry` in `scripts/lib/common.sh` replaces only whole 12-digit runs, and Terraform's "Still destroying" lines shorten IDs longer than 80 characters in the middle, so the first and last three digits of the account number stayed on 22 lines of `docs/agent-runs/phase-17/logs/cleanup-final.log` ([review-report-2.md](../docs/agent-runs/phase-17/review-report-2.md), Part B finding 1). The human masked those lines in place before the commit (decision P17-H9; the manifest carries the hash of the redacted file). A future cleanup log needs the same check until infra-engineer fixes the filter ([README section 9](../README.md#9-known-limits)).

**Design limits.** The reordered-author merge in entity resolution; a Spark run ID that ignores code; evidence IDs that lack the run ID; no authorization model beyond IAM; the 30 s gateway timeout against a longer synchronous
query timeout; planner misses (b37, b38, b44) and TEAM_SIZE and DESCRIPTIVE claims that the verifier rarely supports; `sc-mention` IDs that cannot be hop endpoints, so a true path through an unresolved author is removed;
and a name lookup that abstains past 10,000 name matches. The guard is a lexical filter with 15 recorded known limits, and its backstop is a permission prompt that auto and bypass modes skip ([docs/agents.md](../docs/agents.md), limit 15).
The deployed environment is ephemeral by design: deletion protection is off and Neptune skips its final snapshot.

## 24. Lessons learned

The records support a few lessons, each tied to where it showed. Fakes and contract tests did not find the integration faults that mattered. Everything that passed in Phases 7 to 13 locally (the loader, the services, the Terraform
plans) still failed in Phase 14 on a security group with no egress, an IAM role missing a tag condition, a Neptune instance too small for the load, and a signer that mis-encodes a colon. Each was found live and fixed in minutes of
code, but each cost runtime hours, which is why Phase 14 exceeded its bound. The practical rule that the human adopted at the gate is to turn the runtime off before any code fix instead of billing while it waits. The cost toggles
worked as designed: nothing billed by the hour once they were off.

Measuring the experiment is as important as running it. Experiment F's job polls returned 403 for 844 of 844 requests, and only the rows read afterwards from the store gave the true job states. Experiment D showed that the API
protects itself by shedding load before it scales, so the elasticity target was not reached with that load shape, and C was the only measured scale-out and scale-in. The EMR comparison gained more than the node ratio and the reason
is a hypothesis, not a result. The evaluation document therefore keeps "measured" apart from "interpretation" in every group, and the negative results stay in the same text.

Gate counts are weak proxies. The repair-round count at the gate and the number of repair-named reports disagree for three phases, the guard-block rule undercounts, and no first-pass rate could be derived. What the gates did
do reliably was force a human to read each diff and each plan before it took effect, and the clearest evidence of value is in individual catches: a rejected Terraform plan, the reviewer findings fixed with a test that failed first, and
defects such as the Neptune list-valued edge field found before any AWS spend. The record shows the ownership rule producing `BLOCKED-ON` routes (25 refusals) but cannot show how many unsafe edits the fences or the stop hook prevented,
because that count is not derived (section 19); what it does show is the guard's false blocks, listed in `docs/agents.md` and reported in the gates of phases 3, 4, 5, 10, 14 and 15. The Phase 1 repair rounds also show a lesson about evidence: the scratch check scripts of Phase 1 were not committed (section 4), and the reproducible
harness only existed because a later repair recovered the cases, so a check that is not in the repository is a claim.

Finally, honesty about scale and cost shaped the result. The instructor's approval of scaled-down runs came with conditions, and the project did not meet one of them (A10) on the strict basis. An accident outside the project accounted for most of
the November bill, and the project's own rule excluded it, which the instructor has not agreed to. The report therefore states both figures and leaves the judgment to the instructor.

## 25. Reproduction and cleanup instructions

**Reproduce.** [README.md](../README.md) gives the exact commands: prerequisites, formatting, compiling, tests, packaging, the Terraform plan commands, the deployment path, the bounded data run, query examples, the reproduction of the agentic
workflow, and the cleanup path. [docs/runbook.md](../docs/runbook.md) gives the operating order and the common failures. The local commands (format, compile, `sbt check`, packaging, the local smoke test, `terraform fmt` and `validate`, script
`--help`) were replayed in Phase 17 ([results and log paths in section 15](#15-build-deployment-experiment-and-reproduction-automation), and [README section 11](../README.md#11-replay-record-who-ran-which-command)). The AWS commands were not replayed by an agent; they are documented from the human's runs in Phases 14 and 15, citing the record file and the date: for example
the plans and deploys in the [deployment report](../reports/deployments/2026-11-23-course.md) and [`human-approvals.md`](../docs/agent-runs/phase-14/human-approvals.md), and the experiment runs in the [Phase 15 final report](../docs/agent-runs/phase-15/final-report.md).
The `scripts/run-bounded-pipeline.sh` and `scripts/archive-evidence.sh` commands need the admin profile for writes and were run only by the human.

**What was deployed, destroyed and kept (Z11).** The environment is `course` in `us-east-1`. The archived approved plan for the final state is `p15-w2-toggles-off`
(sha256 `d887224b0709b8ce5e1079da4308f41143be9b623e58e9174195ea83eb79b412`, 0 to add, 0 to change, 31 to destroy; its plan record is
[`p15-w2-toggles-off.record`](../docs/agent-runs/phase-15/evidence/p15-w2/plans/p15-w2-toggles-off.record), the plan text is next to it, and the approval is in
[`human-approvals.md`](../docs/agent-runs/phase-15/human-approvals.md), W2-T). It was applied by the human (deploy exit 0, RESULT PASS, apply ended 04:45:04Z on 2026-11-28), and it destroyed Neptune
(9 resources), the network additions (NAT gateway, Elastic IP and the app default route; 3) and the runtime compute (19, including the API and worker services and the HTTP API). The post-deploy check found no NAT, Elastic IP, EC2, ECS
task, EMR cluster, Neptune or load balancer ([Phase 15 final report](../docs/agent-runs/phase-15/final-report.md), section 9). What stays after that deploy: the base stack as designed, namely 8 S3 buckets, 1 S3 Vectors bucket
with 5 indexes, 5 DynamoDB tables on demand, 4 SQS queues (all empty), 3 ECR repositories, the 2 secrets, the log groups with 14-day retention and the dashboard, none of which bills by the hour. The Terraform configuration still validates (`terraform validate` is part of
`scripts/check.sh`, replayed in Phase 17 wave B2: gate 3 PASS, with `Success! The configuration is valid.` in `bootstrap`, `envs/course` and `envs/emulator`, and the offline `terraform test` suites passed, 5 and 4 tests; and again by hand in wave B1-fill, `terraform fmt -check -recursive` and `validate` exit 0 in the three roots, [L11-terraform.log](../docs/agent-runs/phase-17/logs/replay/L11-terraform.log)). The Neptune graph is not kept (no final snapshot). A reload needs the graph exports in the `graph` bucket, and the default cleanup deletes that bucket, so after it nothing can be
reloaded without a new EMR run ([Phase 15 final report](../docs/agent-runs/phase-15/final-report.md), section 8, item 3).

**What `scripts/cleanup.sh` deletes and keeps** ([script header](../scripts/cleanup.sh)). It is for the human only, with the admin profile, from a plain shell, and it never prompts. `--list-only` prints the inventory and what would be deleted and
kept, and changes nothing. With `--yes-destroy-course` it deletes every hourly and costly resource and the regenerable buckets with their contents (raw, curated, graph, rag, artifacts), and it keeps the evidence buckets (reports and logs) and the state
bucket. The kept buckets still expire objects by lifecycle rules (logs after 30 days, reports noncurrent versions after 30 days), so the evidence is copied first with `scripts/archive-evidence.sh`. Deleting the evidence buckets too needs
`--delete-evidence-buckets` with an archive location and a verified checksum manifest. Every Terraform step is a saved, printed plan that the script refuses if it adds, destroys or replaces anything unexpected, and its terminal output masks the account
number as `<account-id>`. A destroy is final and has no rollback. Nothing required for grading is deleted before it is archived in the repository: the evidence copies are under [`docs/agent-runs/phase-14/evidence/`](../docs/agent-runs/phase-14/evidence/) and
[`docs/agent-runs/phase-15/evidence/`](../docs/agent-runs/phase-15/evidence/).

**Cleanup rehearsal and inventories (D20).** Everything in this block is the human's run of 2026-11-29, read from the saved logs; documentation-engineer did not replay it. The planned date had been Monday 2026-11-30.
- **Evidence archive before the cleanup:** `archive-evidence.sh --phase 17 --label p17-final --export-dynamodb` (`scholarchain-ro`), RESULT: PASS ([`archive-record.json`](../docs/agent-runs/phase-17/evidence/p17-final/archive-record.json)):
  `RunLedger` 113 items ([`RunLedger.json`](../docs/agent-runs/phase-17/evidence/p17-final/dynamodb/RunLedger.json), `Count` line 7583) and `EvidenceBundle` 787 items ([`EvidenceBundle.json`](../docs/agent-runs/phase-17/evidence/p17-final/dynamodb/EvidenceBundle.json), `Count` line 16467), both `truncated=false` (the human's account, [orchestrator-notes.md](../docs/agent-runs/phase-17/orchestrator-notes.md); the exports carry no `NextToken`); checksums in [`evidence-manifest.sha256`](../docs/agent-runs/phase-17/evidence/p17-final/evidence-manifest.sha256). The three files in `evidence/p17-final/records/`
  are leftovers in `/tmp/scholarchain-records` from 2026-11-23 at commit `e7930203`, not Phase 17 runs.
- **Rehearsal** ([`cleanup-rehearsal.log`](../docs/agent-runs/phase-17/logs/cleanup-rehearsal.log); `scripts/cleanup.sh --list-only`, `AWS_PROFILE=scholarchain-ro`, out-dir `/tmp/scholarchain-cleanup-list`): PRECHECK 0 to add, 16 to change, 0 to destroy; RESULT: PASS list only; 150 DELETE and 13 KEEP
  ([`will-delete.txt`](../docs/agent-runs/phase-17/logs/cleanup/will-delete.txt), [`will-keep.txt`](../docs/agent-runs/phase-17/logs/cleanup/will-keep.txt)); destroy plan 0 to add, 0 to change, 150 to destroy, with nothing in `module.data_lake_evidence`.
- **Final cleanup** ([`cleanup-final.log`](../docs/agent-runs/phase-17/logs/cleanup-final.log); `--yes-destroy-course`, the human with the admin profile in a plain shell, out-dir `/tmp/scholarchain-cleanup-final`, without `--delete-evidence-buckets`): RESULT: PASS.
  Inventory 189 entries before ([`inventory-before.txt`](../docs/agent-runs/phase-17/logs/cleanup/inventory-before.txt)) and 39 after ([`inventory-after.txt`](../docs/agent-runs/phase-17/logs/cleanup/inventory-after.txt)), which are the 13 evidence-module resources plus 26 data sources.
  The change apply reported "11 changed" against 16 planned. The human assumes that the other 5 bucket policies, shown as "known after apply", came out identical; **that is not confirmed**. The destroy reported "150 destroyed".
- **Retained, and why.** The 13 resources of `module.data_lake_evidence`: for each of the reports and logs buckets, the bucket, lifecycle configuration, ownership controls, bucket policy, public access block and server-side encryption configuration (12), and the versioning
  resource of the reports bucket (1). They are kept so the evidence survives; the lifecycle rules still expire logs after 30 days and noncurrent report versions after 30 days. The 26 data sources (IAM policy documents, caller identity, availability zones) are not
  resources and hold nothing in AWS. The state bucket from `infra/terraform/bootstrap` is outside the course state and kept; it holds the Terraform state. The project creates no KMS key, and the script's cleanup mode deletes the two secret containers without a recovery window
  ([runbook section 9](../docs/runbook.md), from the script and module, not replayed); the post-cleanup check counts zero ScholarChain secrets.
- **Post-cleanup check** ([`post-cleanup-check.log`](../docs/agent-runs/phase-17/logs/cleanup/post-cleanup-check.log); read-only counts in us-east-1, 2026-11-29 19:40 UTC): zero EMR clusters, Neptune clusters, ECS clusters, running or pending EC2 instances, NAT gateways, Elastic IPs, load balancers, VPC endpoints,
  ScholarChain DynamoDB tables, ECR repositories, secrets, S3 vector buckets and Step Functions state machines. Three ScholarChain buckets remain: state, reports and logs. The account also holds resources of an unrelated project, outside this state and untouched.
  The deployed application no longer exists, and nothing bills by the hour. The "planned cleanup date" of the specification's submission list is therefore 2026-11-29, the date it was done.

---

## Errata: experiments/results/phase-15/summary.md stays frozen

[`experiments/results/phase-15/summary.md`](../experiments/results/phase-15/summary.md) is not edited in Phase 17, because
[`experiments/results/phase-16/INPUTS.sha256`](../experiments/results/phase-16/INPUTS.sha256) line 741 pins its sha256
(`fff6718aad0af0fe0b1e398b23376c6c950fae32520db6d073dee1931ee26266`), and Phase 16's reproducibility check depends on that pin. The file was hashed on 2026-11-29 and equals the pinned value. Editing it would make Phase 16's frozen
input check report a difference, and no experiment-engineer wave exists in Phase 17.

**Deviation from the Phase 15 gate disposition G1.** G1 directed that "the summary's A10 row" be updated to the gate's
decision in a Phase 17 edit pass ([Phase 15 human gate](../docs/agent-runs/phase-15/human-gate.md) lines 80 to 81;
[Phase 15 final report](../docs/agent-runs/phase-15/final-report.md) lines 128 to 130). This report does not do that,
for the reason above (the pin at `INPUTS.sha256` line 741). The human decided this on 2026-11-29 (decision P17-H4: the
summary stays frozen, and the corrections are an errata table). The orchestrator had first recorded the errata approach
as a default pending that answer (`docs/agent-runs/phase-17/orchestrator-notes.md`, reconciliation difference 1).
The corrections below are therefore recorded here, with the correct citations. Line numbers are those of the frozen file; the review report
([`review-report-2.md`](../docs/agent-runs/phase-15/review-report-2.md)) numbers the same text 59 lines higher ("S L372" is line 313 of the file, matched by text).

| Review finding | Where in the frozen summary | What is wrong | Correct citation |
|---|---|---|---|
| N1 | line 313 (`README.md:98`) and line 395 (`README.md` "Known limits" `:250`) | Both cite the root `README.md`, but the cited text is in the services README. | The read-time staleness rule (a stale QUEUED or RUNNING job reads as FAILED `JOB_ABANDONED`) is `modules/services/README.md:95-98`. "Known limits" is `modules/services/README.md:250` ("## Known limits"). That README has no task-stop or SIGTERM entry, and the project-level entry is in the root README section 9 "Known limits" ([README.md](../README.md)). The incident record's three matching citations were corrected in Phase 17 ([`agent-report-incident-responder-b0.md`](../docs/agent-runs/phase-17/agent-report-incident-responder-b0.md)). |
| N3 | line 413 (A1 row; cites `phase-14/final-report.md:27, :34` for "tier-small, 56,345 works and 250,678 mentions") | The Phase 14 final report names `ap7-tier-small-8` (line 27) and 250,678 author mentions (line 34) but gives no works count. | The 56,345 works figure is `experiments/manifests/exp-b-scale-2core.json:47` (`"sliceWorks": 56345`) and the Phase 14 decisions record ([`decisions.md`](../docs/agent-runs/phase-14/decisions.md)), and the [Phase 4 gate](../docs/agent-runs/phase-04/human-gate.md) ("56,345" works for tier-small). The figure itself is true. |
| N4 | line 428 ("A, B2, B4, C and F-attempt run folders have none") and line 12 (the extension list) | F attempt 2's run folder does hold `metrics/SHA256SUMS`, and the same sentence lists "F's `metrics/`" as having sums, so the sentence should say F attempt 1. Line 12's list of copied extensions omits `yml`. | `scripts/archive-evidence.sh` copies `json`, `jsonl`, `txt`, `log`, `csv`, `md`, `sha256`, `record`, `yaml`, `yml` and `tsv` (lines 174 to 181 of the script). |
| A10 row | line 422 (the A10 row) and line 359 ("A10: OPEN, a human decision at the gate") | The summary says OPEN and "Not marked met". | The Phase 15 gate decision is **NOT MET on the strict basis** ([Phase 15 gate](../docs/agent-runs/phase-15/human-gate.md), "Instructor conditions"), unchanged at Phase 16. Section 20 gives both figures. |
| N2 | `experiments/tests/test_derive_phase15_tables.py:175-193` | Two mutations still pass all 12 tests: `parse_ts` without `.astimezone(timezone.utc)` (`experiments/scripts/derive_phase15_tables.py:94`) and the removed `scrub` call at `:693`. | **Known limit, not fixed.** It is a test change, forbidden in Phase 17. It is a regression risk only; today's outputs are correct per the reviewer's recomputation. |

## Release manifest (Z9)

The release manifest is [reports/releases/release-manifest.json](releases/release-manifest.json), written from records only, each value copied from an archived report or an observed output with its source. The manifest cannot hold the hash of the commit that contains it, so it
names the code commit that the final `sbt clean check` ran on, `7fb89aa`, and the final tag goes on the commit that carries the manifest (v1.0). Documentation-only commits after the code commit change no built artifact.
A field for which no record exists is left empty in the manifest and listed here (the manifest's `fieldsWithoutRecord` array), not filled by hand:

1. `codeCommit.finalTag`: the human creates the tag on the commit that carries the manifest; no tag exists yet.
2. The image digest of plan `p14-k31-runtime-on-15`: the deployment report records the plan and the deploy but no digest, and its deploy record is not archived. Its task-definition revisions (`api:3`, `worker-service:3`, `loader:3`) are filled from the state-before of plan 16.
3. The digests of the first two runtime deploys (tags `89712b4e3e39` and `11ecc73fab98`) come from the deployment report, not from an archived deploy-record file, because later deploys overwrote those records.
4. `applyOutcome` of the two approved plans whose apply result no record read states (`p15-w1-analytics-on-2` and `p15-w2-b2-on`; it is `null` in the manifest); the approval notes record approval, not the apply result. The other plans' results are filled from the deployment report's Plans table.
5. The sha256 of the two plans that `cleanup.sh` made and applied itself (the change plan and the destroy plan): its log prints counts only, and the plan files stayed in `/tmp`.
6. `models.llm.temperature`: `scholarchain-defaults.conf` holds no temperature setting.
7. A pinned snapshot ID for OpenAlex, Crossref and ORCID: they are live APIs, and the manifest records the project-chosen label and the retrieval date.

Items that an earlier version of this list showed as gaps were filled in the P17-H9 erratum run from records already in the repository: the repository copy of the clean-checkout log (the human copied it; sha256 `cbd3920c…34da4`, recomputed and equal to test-engineer's value), the apply outcomes of 11 more plans, the loader task-definition revisions of all six runtime deploys (from the archived plan texts), plan 15's `api` and `worker-service` revisions, and the schema version IDs (from each schema file's `title`). The manifest's test counts read 2,775 tests (the sum of the Total lines), 2,767 passed, 8 skipped, 1 ignored, 0 failed, 0 errors. The manifest's hash of `logs/cleanup-final.log` is that of the file after the human's redaction (decision P17-H9, see the limitations and the manual-edits record).

The images and the ECR repositories named in the manifest no longer exist: the final cleanup of 2026-11-29 deleted them. The manifest also records, labelled as local and not deployed, the Phase 17 package build of `7fb89aa`. The records it draws on are the deploy and package records
([`docs/agent-runs/phase-15/evidence/p15-w2/records/`](../docs/agent-runs/phase-15/evidence/p15-w2/records/)), the approved plan checksums (above), the dataset manifest, the run IDs in the Phase 15 summary, the Phase 16 `SHA256SUMS`, and the final
clean-checkout log (Phase 17).
