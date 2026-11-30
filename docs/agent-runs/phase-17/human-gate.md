# Phase 17 — Human gate (2026-11-29)

**Decision: ACCEPTED.** Phase 17 (documentation, final review and release) passes the gate:
- the documents: `README.md`; `docs/deliverables.md` (the deliverable index, D01 to D20); `docs/spark-driver-collects.md`;
  the Part A documents finished in Part B (`docs/api.md`, `architecture.md`, `data-lineage.md`, `demo-script.md`,
  `runbook.md`, `service-limits.md`, `threat-model.md`); `docs/evaluation.md` (N-2 to N-9 and the billed totals);
- the final report: `reports/final-report.md`;
- the release manifest: `reports/releases/release-manifest.json` (sha256 `b8cfc45afe60db3c…69fa`, 7 fields without a
  record);
- the incident record's citations: `docs/incidents/2026-11-28-f-api-task-stop.md`;
- the orchestrator's account: `final-report.md`;
- the decisions: `orchestrator-notes.md` (Part A, P17-H1 to P17-H10, and "B4").

The final tag `v1.0` goes on the commit that holds the manifest. The accepted commit is in `commit.txt`:
`3250337b875c840118aa45ba0d20b964498882e8`.

## What the human checked
- **The clean checkout:** the human made the `git archive` copy of `7fb89aa` (P17-H1). test-engineer's
  `sbt -batch clean check` there exited 0 (2026-11-29 19:12:34Z to 19:54:18Z): 2,775 tests, 2,767 passed, 0 failed,
  8 skipped, 1 ignored, equal to the Phase 16 clean checkout. The human copied the log as
  `logs/clean-checkout-check.log` (sha256 `cbd3920c3809…34da4`, equal to the reported value).
- **The replay logs:** the human copied 39 files into `logs/` (P17-H2). The orchestrator checked the 37 reported
  hashes (37 OK) and byte-compared the other two.
- **The cleanup (P17-H7):**
  - before it, the evidence archive `evidence/p17-final/` (RunLedger 113 items, EvidenceBundle 787, both
    truncated=false; `sha256sum -c` rc=0);
  - the rehearsal, `cleanup.sh --list-only` with `scholarchain-ro`: PRECHECK 0 to add, 16 to change, 0 to destroy;
    150 DELETE, 13 KEEP; nothing in the evidence module;
  - the final cleanup (admin profile, plain shell): RESULT: PASS; inventory **189 entries before, 39 after** (13
    evidence-module resources and 26 data sources); "150 destroyed";
  - the change apply reported **"11 changed" against 16 planned**. The other 5 (bucket policies shown as "known after
    apply") are assumed identical. This is **not confirmed** and is recorded as observed;
  - the read-only post-cleanup check (19:40:18Z) found no EMR, Neptune, ECS, EC2, NAT, Elastic IP, load balancer, VPC
    endpoint, ScholarChain DynamoDB table, ECR repository, secret, vector bucket or state machine. The 3 kept
    ScholarChain buckets remain (state, reports, logs).
- **The billed totals:** read by the human in the consoles after 13:38 CST (`billed-totals.md`, recorded verbatim; the
  orchestrator's arithmetic check found every sum equal). See A10 below.
- **The masked cleanup log (P17-H9):** `logs/cleanup-final.log` has 8,421 lines, 22 lines masked with `<account-id>`
  and 0 shortened-ID fragments left; sha256 `ebd9824bef39f7a07695c11fe496e9cac2d221e3f3d195cb41c22c94f76496fa`. The
  orchestrator's re-scan agrees, and the manifest carries this hash.
- **The reviews:**
  - Part A: APPROVE, 4 minor, 7 nit (`review-report-a.md`), fixed in Part B;
  - B3-r (two code-reviewer runs split by scope): combined REQUEST_CHANGES. Part A had 2 MAJOR (the deadline record;
    the service count), 6 MINOR and 10 NIT; Part B was APPROVE, 6 minor, 6 nit (`review-report.md`);
  - one repair round (documentation-engineer and incident-responder);
  - B3-r2 (the re-review): REQUEST_CHANGES, 3 MAJOR (two leftover fill markers; a partial account number in the
    cleanup log; the demonstration recording dates), 4 MINOR, 11 NIT (`review-report-2.md`);
  - the erratum authorized at P17-H9, outside the repair-round count;
  - B3-r3 (the final reviewer's check): **APPROVE**, with 1 MINOR and 5 NIT, none blocking (`review-report-3.md`);
  - the P17-H10 erratum (the demonstration recording labels) came after B3-r3 and has no reviewer check. The
    orchestrator diffed it against the saved originals and re-scanned the changed files
    (`agent-report-documentation-engineer-erratum-2.md`).
- **The autograder (V1 1.0.8):** the addendum items E03, K01/K02, V01, A01 and W01 are covered in the documents. E01
  and a new FAIL, W02 (the README heading), were fixed by the human at this gate (below).
- **What is committed:** before the commit, the orchestrator scanned the paths in `final-report.md` section 6 (the 15
  changed or new files outside this folder, and all of this folder, logs and evidence included), this draft included:
  - no AWS, Anthropic, Voyage or GitHub key value and no private key; `ANTHROPIC_API_KEY` and `VOYAGE_API_KEY`
    never appear with a value;
  - no account number: no ARN with one, no `amazonaws.com/` followed by a digit, no shortened Terraform ID. The only
    12-digit words are the placeholders `000000000000`, `111111111111` and `123456789012`, the RFC 4122 example tail and
    the three restored Phase 16 hash fragments, all quoted in the reviewers' lists;
  - the only email address is the human's university email, typed by the human at `README.md:3`,
    `reports/final-report.md:3` and `docs/deliverables.md:436`. The other email-shaped strings are `git@github.com`,
    `noreply@anthropic.com`, `user@github.com` and package or file names (`…-mcp-server@1.6.0` and similar,
    `query-planner@1.md`);
  - no `[P17 FILL` marker outside this folder;
  - 73 lines in 15 files hold `/home/<user>/…` paths (10 archived agent and review reports, 5 replay logs), the class
    accepted at the Phase 16 gate;
  - after the P17-H10 erratum, the four changed documents (README.md, docs/demo-script.md, reports/final-report.md,
    docs/deliverables.md), its archived report, `orchestrator-notes.md`, this folder's `final-report.md` and this file
    were scanned again with the same result (the human's email moved from `docs/deliverables.md:434` to :436).

## What is accepted
- **The spec's final gate** (`final-report.md` section 1):
  1. `sbt clean check` from a clean checkout: PASS;
  2. Terraform validates, and the final state is documented (39 entries): PASS;
  3. the README commands were replayed: PASS, with the stated exceptions;
  4. the bounded pipeline can be rerun: documented, not rerun in Phase 17 (the stack is destroyed);
  5. the query and evidence examples work: PASS locally, recorded on AWS (Phases 14 and 15);
  6. the final reviewer returns APPROVE: PASS (`review-report-3.md`); the text-only P17-H10 erratum came after it;
  7. the cleanup was rehearsed: PASS, and the real cleanup followed;
  8. the release manifest: delivered, with the 7 fields without a record listed in `fieldsWithoutRecord`.
- **The deliverables** (`docs/deliverables.md`):
  - delivered: D02 to D11, D13, D15 to D18 and D20;
  - D01 is complete with the push and the tag;
  - D12 is partly delivered: no Terraform security scan was run (Checkov, tflint and tfsec were not installed, T15);
  - D14 is delivered with its gaps listed;
  - D19 is pending the video link: https://youtu.be/WXBWYnAM2uk.
- **Baseline items stated, not claimed:**
  - both AWS pipeline runs used the `dblp-only` profile; the enrichment datasets are only in the local tier-main run;
  - "at least three independently deployable runtime services": **partly met** (the human's judgment). Two
    long-running ECS services (`api`, `worker-service`) and two one-off task definitions (`loader`, the embedding
    `worker`) ran. Three independently deployable long-running services are not claimed.
- **Known limits carried, not fixed** (no code, test, prompt, Terraform or script change in this phase): README
  section 9, `docs/evaluation.md` 10.11, `docs/spark-driver-collects.md`, and `final-report.md` section 5.

## Decisions recorded in this phase
- **P17-H1 (clean copy):** the human made `/tmp/claude-1001/p17-clean` with `git archive 7fb89aa`, as in Phase 16
  (H-9).
- **P17-H2 (log copies):** the human copied the agents' logs into `logs/`, as in Phase 16 (H-23).
- **P17-H3 (name):** the README gives the student's name as Andres Popoca. The human typed the university email (Z3);
  no agent wrote an email address.
- **P17-H4 (Phase 15 summary):** `experiments/results/phase-15/summary.md` stays frozen, because Phase 16 pins it in
  `INPUTS.sha256`. N1, N3, N4 and the A10 row are corrected in an errata table in the final report, and the original
  text is not edited. N2 (two test gaps) is a known limit.
- **P17-H5 (deadline):** an instructor-announced extension (Teams) to Monday 2026-11-30, 8:00 PM CST, with no
  screenshot. Phase 14 had already recorded the extension (K28, `phase-14/decisions.md:618-622`).
- **P17-H6 (schedule):** everything finished on Sunday 2026-11-29. The cleanup fields were filled from the human's
  inventory output that day.
- **P17-H7 (cleanup and billed totals):** the human's cleanup and console readings, as above.
- **P17-H8 (demonstration recording dates):**
  - items 11, 14, 15, 18 and the item 22 before-listing: 2026-11-28, on the full stack;
  - items 9, 10, 12, 13, 19, 20 and 21: 2026-11-29, before the final cleanup. The statement that items 12, 13 and 19
    were recorded live against the base stack was wrong; P17-H10 corrects it;
  - segment 22b: 20:03 UTC on 2026-11-29, after the cleanup.

  The human's statement is the only record; the recording is not in the repository.
- **P17-H9 (the B3-r2 findings):** the human masked the 22 lines of the cleanup log. One erratum run, outside the
  repair-round count (the Phase 16 H-21 precedent), fixed every B3-r2 finding, blocking and non-blocking. A short
  code-reviewer check of the erratum gave the final verdict (B3-r3).
- **P17-H10 (correction of P17-H8, found while assembling the video):** the human checked the recordings of items 9,
  12, 13 and 19 (2026-11-29, 03:53 to 04:05 UTC, before the cleanup). None is a live AWS read; each runs jq, column or
  grep on archived local files (9: an `emr-steps.csv` and the Hadoop README job graph; 12: the Phase 15 `RunLedger.json`
  and `EvidenceBundle.json`; 13: the saved smoke-run bundle `bundle-parsed-8.json`, which is not in the repository;
  19: the dashboard definition in `infra/terraform/modules/observability/main.tf` and the Phase 15 `metrics.json`). The
  video now labels them ARCHIVED. The live recordings are items 11, 14, 15, 18 and the item 22 before-listing
  (2026-11-28), plus segment 22b after the cleanup. One narrow, text-only erratum by documentation-engineer, outside
  the repair-round count (the Phase 16 H-21 precedent), corrected every place that called them live:
  `docs/demo-script.md` (the recording status, the recording-order rows B, C and E, the item table rows 9, 10, 12, 13,
  19 and 20, the item sections 9, 10, 12, 13, 19 and 20, and "Gaps and risks"), `reports/final-report.md:43-46`,
  `docs/deliverables.md:333-336` and, in a follow-up after the orchestrator's re-scan, `README.md:23`. Items 10 and 20
  are now also stated as not live. This fixed B3-r3 NIT 4 (`agent-report-documentation-engineer-erratum-2.md`).
- **At this gate (B4):**
  - five of the six B3-r3 findings stay as they are, on record in `review-report-3.md`; NIT 4 was fixed by the
    P17-H10 erratum (see Dispositions);
  - three services: partly met, as above;
  - repository visibility: an instructor-announced rule, posted in the course Teams channel on 2026-11-19 (the same
    channel as the deadline extension), with no screenshot. The repository link is submitted only through the Teams
    assignment; the repository must be public and clonable without authentication at the deadline and during
    grading, or the project scores zero; only the last commit before the deadline counts. The repository stayed
    private during development, as the spec asks, and is made public only for submission, after a full-history scan
    for keys, email addresses and the account ID. **The scan is done** (2026-11-29, the human's scan, read-only, all
    136 commits, `git log --all -p --text` plus the commit metadata):
    - account ID: 0 full, 0 shortened Terraform fragments, 0 `amazonaws.com/` followed by digits; the only 12-digit
      numbers in ARNs are the placeholders `000000000000`, `111111111111` and `123456789012`;
    - email: no personal address. The only addresses are the human's university address (as commit author),
      `noreply@anthropic.com`, `github.com` addresses and an `example.invalid` address;
    - commit metadata: all 272 author and committer emails are the human's university address;
    - keys: only the K01/K02 fake sentinels (the Anthropic-style and Voyage-style forms); no AWS key ID or secret, no
      GitHub token, no private key;
    - binaries: 8 generated plot PNGs, no screenshots.

## Instructor conditions
- **A10 (the $25 cost ceiling): NOT MET on the strict basis.**
  - Strict ("AWS before credits plus all API costs"): AWS $50.87 + Anthropic $0.95 + Voyage $0.00 = **$51.82**.
  - Project-only: about **$19.85**, without the accidental Neptune deploy of 2026-11-21 to 22, which was outside the
    project ($27.86 before tax, Phase 15 gate). **The instructor has not agreed to that exclusion, and it is not
    claimed.**
  - AWS credits applied: $49.43; out of pocket: about $1.44.
  - The figures lag about a day and may miss the cleanup hours. The November invoice is final only in December.
- **Deadline:** the instructor-announced extension to Monday 2026-11-30, 8:00 PM CST (P17-H5).
- **Repository visibility:** the instructor-announced rule of 2026-11-19 (Teams, no screenshot; B4): the link only
  through the Teams assignment; the repository public and clonable without authentication at the deadline and during
  grading, or the project scores zero; only the last commit before the deadline counts. The spec asks for a private
  repository (spec README.md:431, :2765, :3010); the repository stayed private during development and is made public
  only for submission, after a full-history scan for keys, email addresses and the account ID.

## Cost
- No agent made an AWS, Anthropic or Voyage call in Phase 17 (decision F). The AWS actions were the human's: the
  evidence archive, the cleanup rehearsal, the final cleanup, the post-cleanup check and the demonstration recordings.
  Their cost is in the billed totals above, as far as it is already posted.

## Dispositions
- **The six B3-r3 findings** (documentation-engineer; `review-report-3.md`): five carried, not fixed; NIT 4 fixed.
  1. MINOR, carried: the manifest leaves the apply outcome of plans n=20 (`p15-w1-analytics-on-2`) and n=23
     (`p15-w2-b2-on`) empty and lists them as without a record, although the Phase 15 deploy-stdout logs record PASS;
  2. NIT, carried: the manifest says `Assets.scala` reads and enforces the answer@1 and semantic-context@1 schemas, but
     the code loads neither (the ID values are correct);
  3. NIT, carried: the masking known limit (README.md:669, reports/final-report.md:827) says the first and last three
     digits stayed on 22 lines; the last three stayed on 14 of them;
  4. NIT, **fixed by the P17-H10 erratum**: docs/demo-script.md called item 20 a "live view"; it now says item 20 was
     not a live recording;
  5. NIT, carried: the Phase 17 row of docs/deliverables.md counts 13 agent reports; the folder now holds 15, because
     the two errata reports were saved after the count;
  6. NIT, carried: reports/final-report.md:570-572 says the account-number exposures were "in session transcripts
     only", which contradicts its own disclosure of the 22 masked log lines.
- **Known limits for their owners** (no change in Phase 17):
  - infra-engineer: `sc_mask_registry` in `scripts/lib/common.sh` masks only whole 12-digit runs, so Terraform's
    shortened IDs kept a partial account number. Any future archive of Terraform output needs a scan for shortened
    IDs;
  - factory-engineer: the guard false blocks met in this phase (`orchestrator-notes.md`, "Guard false blocks met in
    Part B") and the worktree K3 read root (Part A);
  - experiment-engineer: the `docs/evaluation.md` 10.11 defects and Phase 15 N2;
  - spark-engineer: the Spark driver-collect limits (`docs/spark-driver-collects.md`);
  - service-engineer or domain-engineer: the 60000 ms `syncTimeoutMs` default (the deployed api overrides it to 25000,
    K6);
  - the human (a constitutional change): the aws-api MCP server is retired upstream (V-H15). The migration guide is
    https://github.com/awslabs/mcp/blob/main/src/aws-api-mcp-server/MIGRATION.md.

  `final-report.md` section 5 and README section 9 have the list.

## Process notes and disclosures
- **Manual interventions, disclosed:**
  - the Part A worktree and its merge (Z13);
  - the clean-checkout copy (P17-H1) and the log copies (P17-H2, the cleanup logs and inventories, the clean-checkout
    log);
  - the evidence archive, the cleanup rehearsal, the final cleanup and the post-cleanup check (P17-H7);
  - the in-place masking of 22 lines of `logs/cleanup-final.log` (P17-H9), a redaction of evidence. The unmasked
    original stays outside the repository, in `/tmp`;
  - the human's correction of their own P17-H8 statement after checking the recordings (P17-H10).
- **The human's edits at this gate (B4):**
  - the university email (`README.md:3`, `reports/final-report.md:3`, `docs/deliverables.md:436`);
  - the repository URL (https://github.com/majorandres/scholarchain), the final tag name `v1.0`, and the
    instructor-access entry (`docs/deliverables.md:37`);
  - E01: line 43 of `agent-report-documentation-engineer-a1.md` now starts with a plain `RISKS:` (one line changed);
  - W02, a new FAIL from autograder V1 1.0.8: Phase 17 had renamed the README heading to `## 4. Reproducing the
    agentic workflow`, and the check needs the exact name. The human renamed it to `## Reproducing the agentic
    workflow` and fixed the contents link at `README.md:36`. None of the three Part B reviews caught it;
  - the anchor at `docs/deliverables.md:57`, which still pointed at the old heading after the W02 rename, now links to
    `../README.md#reproducing-the-agentic-workflow` (found by the orchestrator's B4 check).
- **Orchestrator redactions in this folder,** each disclosed in place: the reviewer name in
  `agent-report-documentation-engineer-b1a.md`; the fake key prefixes in `orchestrator-notes.md` and
  `review-report.md`; the partial account digits quoted in `review-report-2.md`; the human's email address, quoted
  twice in `agent-report-documentation-engineer-erratum-2.md`.
- **Orchestrator errors, corrected and told to the human:**
  - the first scan of the cleanup log looked only for whole 12-digit words and missed the partial account number in
    shortened Terraform IDs. B3-r2 found it, and the human masked it before any commit;
  - reconciliation difference 9 said the deadline extension was not recorded; K28 already recorded it;
  - Part A note item 3 (the 30 s gateway conflict) missed the 25000 ms override (K6); it is refuted for the deployed
    configuration;
  - a message meant for B1-a was sent to B1-c's run;
  - a first link-target check resolved targets from the wrong folder;
  - the P17-H10 work order said README.md carried no live claim; the grep had matched README.md:23, but only the
    line's first 160 characters were read. The orchestrator's re-scan found it, and the same erratum run fixed it.
- **Rule slips, disclosed by the agents:**
  - B2 reissued guard-blocked read-only commands through helper scripts under `/tmp`;
  - B1-fill tried a heredoc write of `README.md`, which was blocked; nothing was written;
  - Part A: A1 tried a `sed -i` on its own file, which was blocked; it then used Edit.
- **Guard blocks:** reported by the agents and the orchestrator, none worked around (`final-report.md`, "Factory
  counts").

## Next
- After the upload: the video link in the `[HUMAN B4: demonstration video link]` markers (README.md:22, :580, :838,
  :851; docs/demo-script.md:34, :98, :475; docs/deliverables.md:329; reports/final-report.md:9; and this file).
- The commit, by explicit paths (`final-report.md` section 6). The new files of this folder need `git add -f`, because
  `.git/info/exclude` lists it.
- The tag `v1.0` on the commit that holds the manifest, and the push.
- `commit.txt`, and the accepted commit in the `[HUMAN B4: Phase 17 accepted commit]` markers (README.md:91;
  docs/deliverables.md:77, :425; this file).
