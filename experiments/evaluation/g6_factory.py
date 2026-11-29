"""Group 6: the agentic software factory, mined from docs/agent-runs/phase-00 .. phase-15.

Run: python3 -B experiments/evaluation/g6_factory.py [--out-root DIR]
Writes only <out-root>/6-factory/. Reads only the files named in inputs/g6.list (Markdown files).
Deterministic: sorted rows, no timestamps, no absolute paths, fixed plot settings.
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import inputcheck  # noqa: E402

LIST = "experiments/evaluation/inputs/g6.list"
PATHS = inputcheck.verify(LIST)  # first action: refuses to run on a changed input

import argparse  # noqa: E402
import collections  # noqa: E402
import csv  # noqa: E402
import json  # noqa: E402

import g6_lib as L  # noqa: E402

GROUP_DIR = "6-factory"
# Decision H-12 (docs/agent-runs/phase-16/orchestrator-notes.md): the human supplied only the three repair-round counts
# (HUMAN_COUNTS_REL). Every other count that needs a human judgment is not asked for again: it is a known limit.
HAG = "not derived (needs human judgment)"
NOT_DERIVED_NOTE = "not derived, needs human judgment, a known limit (decision H-12)"
HUMAN_COUNTS_REL = "docs/agent-runs/phase-16/human-factory-counts.csv"
LABEL = "local"
SEV_ORDER = list(L.SEVERITY_WORDS)
OUT_REL = "experiments/results/phase-16/6-factory"
REPORT_KINDS = ("agent-report", "review-report")


def write_csv(path, header, rows):
    with open(path, "w", encoding="utf-8", newline="") as f:
        w = csv.writer(f, lineterminator="\n")
        w.writerow(header)
        for r in rows:
            w.writerow(r)


def kind_of(base):
    if base.startswith("agent-report"):
        return "agent-report"
    if base.startswith("review-report"):
        return "review-report"
    if base == "human-gate.md":
        return "human-gate"
    return "other"


def read_human_counts():
    """{(count_id, phase, agent): (value, note)} from the human's file (decision H-12); {} when it is not in g6.list.

    The file is hash-verified with the rest of g6.list. Format errors, duplicates and a non-integer value stop the run.
    The accepted keys are checked against the script's own list of human-supplied slots in main().
    """
    if HUMAN_COUNTS_REL not in PATHS:
        return {}
    out = {}
    with open(os.path.join(inputcheck.repo_root(), HUMAN_COUNTS_REL), encoding="utf-8", newline="") as f:
        rdr = csv.DictReader(f)
        want = ["count_id", "phase", "agent", "value", "note"]
        if rdr.fieldnames != want:
            sys.stderr.write("g6: %s needs the columns %s, got %s\n" % (HUMAN_COUNTS_REL, want, rdr.fieldnames))
            sys.exit(2)
        for r in rdr:
            try:
                key = (r["count_id"].strip(), str(int(r["phase"].strip())), r["agent"].strip())
                val = int(r["value"].strip())
            except (ValueError, AttributeError):
                sys.stderr.write("g6: %s has a row with a non-integer phase or value: %r\n" % (HUMAN_COUNTS_REL, r))
                sys.exit(2)
            if key in out:
                sys.stderr.write("g6: %s has a duplicate row %s\n" % (HUMAN_COUNTS_REL, key))
                sys.exit(2)
            out[key] = (val, r["note"].strip())
    return out


def load():
    root = inputcheck.repo_root()
    docs = []
    for rel in PATHS:
        sp = L.split_path(rel)
        if sp is None:
            continue
        phase, rest = sp
        if phase > 15:
            continue
        lines = L.read_lines(os.path.join(root, rel))
        top = "/" not in rest
        docs.append({"phase": phase, "rel": rel, "rest": rest, "base": rest.split("/")[-1],
                     "top": top, "kind": kind_of(rest.split("/")[-1]) if top else "subfolder",
                     "lines": lines})
    docs.sort(key=lambda d: (d["phase"], d["rest"]))
    return docs


def short(d):
    """File as 'phase-NN/<name>' for the evidence CSVs (repo-relative below docs/agent-runs)."""
    return "phase-%02d/%s" % (d["phase"], d["rest"])


def agent_of(d):
    return (L.agent_from_owner(d["lines"]) or L.agent_from_filename(d["base"]) or "(no OWNER line)")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out-root", default=os.path.join(inputcheck.repo_root(), "experiments", "results", "phase-16"))
    args = ap.parse_args()
    out = os.path.join(args.out_root, GROUP_DIR)
    os.makedirs(out, exist_ok=True)

    docs = load()
    phases = list(range(16))
    counts = []     # (count_id, phase, agent, value, rule)

    # ------------------------------------------------------------------ coverage
    cov = collections.Counter()
    cov_top = collections.Counter()
    for d in docs:
        cov[d["phase"]] += 1
        if d["top"]:
            cov_top[d["phase"]] += 1
    write_csv(os.path.join(out, "coverage.csv"), ["phase", "md_files_read", "md_files_top_level"],
              [[p, cov[p], cov_top[p]] for p in phases])

    # ------------------------------------------------------------------ count 2: BLOCKED-ON events
    ev2 = []
    events = []  # counted events
    for d in docs:
        bl = L.blocked_on_lines(d["lines"])
        if not bl:
            continue
        agent = agent_of(d)
        for k, ln in enumerate(bl):
            text = L.sanitize(d["lines"][ln - 1])
            if d["kind"] in REPORT_KINDS and k == 0:
                oln, oval = L.blocked_on_owner_text(d["lines"], ln - 1)
                cat = L.owner_category(oval, agent)
                tg = ";".join(L.owner_targets(oval, agent))
                ev2.append([d["phase"], short(d), ln, text, agent, "yes", "first STATUS: BLOCKED-ON line of a report file",
                            oln, L.sanitize(oval, 160), cat, tg])
                events.append({"phase": d["phase"], "agent": agent, "cat": cat, "file": short(d), "line": ln})
            elif d["kind"] in REPORT_KINDS:
                ev2.append([d["phase"], short(d), ln, text, agent, "no", "second line in the same report file (one event per file)",
                            "", "", "", ""])
            else:
                ev2.append([d["phase"], short(d), ln, text, agent, "no",
                            "report quoted inside a non-report file (%s), not a second event" % d["kind"], "", "", "", ""])
    ev2.sort(key=lambda r: (r[0], r[1], r[2]))
    write_csv(os.path.join(out, "evidence-2.csv"),
              ["phase", "file", "line", "text", "agent", "counted", "reason", "owner_line", "owner_text",
               "owner_category", "owner_targets"], ev2)
    c2 = collections.Counter((e["phase"], e["agent"]) for e in events)
    for (p, a), n in sorted(c2.items()):
        counts.append(("2.blocked_on_events", p, a, n,
                       "STATUS: BLOCKED-ON at line start in an agent-report or review-report file; one event per file"))
    for p in phases:
        counts.append(("2.blocked_on_events", p, "ALL", sum(1 for e in events if e["phase"] == p),
                       "same rule, all agents"))
    counts.append(("2.blocked_on_events", "ALL", "ALL", len(events), "same rule, all phases 00-15"))

    # ------------------------------------------------------------------ count 3: guard blocks, ownership refusals
    ev3 = []
    blocks = []
    for d in docs:
        if not d["top"]:
            continue
        agent = agent_of(d) if d["kind"] in REPORT_KINDS else ""
        for ln, cls, hook in L.guard_block_lines(d["lines"]):
            counted = "yes" if d["kind"] in REPORT_KINDS else "no"
            reason = ("recorded in an agent or review report" if counted == "yes"
                      else "recorded in a %s file (orchestrator or human text), may repeat a report: not counted" % d["kind"])
            ev3.append([d["phase"], short(d), ln, L.sanitize(d["lines"][ln - 1]), "block-message", cls, hook, agent, counted, reason])
            blocks.append({"phase": d["phase"], "agent": agent, "cls": cls, "hook": hook, "counted": counted,
                           "file": short(d), "line": ln, "text": L.sanitize(d["lines"][ln - 1])})
        if d["kind"] in ("human-gate", "agent-report", "review-report") or d["base"] in ("final-report.md",):
            pass
        if d["kind"] == "human-gate" or d["base"] == "final-report.md":
            for ln in L.guard_mention_lines(d["lines"]):
                ev3.append([d["phase"], short(d), ln, L.sanitize(d["lines"][ln - 1]), "mention", "", "", "", "no",
                            "prose mention in a gate or final report, not an event"])
        if d["kind"] in REPORT_KINDS:
            for ln in L.ownership_phrase_lines(d["lines"]):
                ev3.append([d["phase"], short(d), ln, L.sanitize(d["lines"][ln - 1]), "ownership-phrase", "", "", agent,
                            "no", "ownership wording in a report, a candidate only: not classified (%s)" % NOT_DERIVED_NOTE])
    for e in events:
        if e["cat"] == "names-another-agent":
            ev3.append([e["phase"], e["file"], e["line"], "BLOCKED-ON event whose BLOCKED-ON OWNER names another agent",
                        "ownership-refusal", "", "", e["agent"], "yes",
                        "STATUS: BLOCKED-ON with an OWNER that names an agent other than the reporter"])
    ev3.sort(key=lambda r: (r[0], r[1], r[2], r[4]))
    write_csv(os.path.join(out, "evidence-3.csv"),
              ["phase", "file", "line", "text", "kind", "class", "hook", "agent", "counted", "reason"], ev3)
    counted_blocks = [b for b in blocks if b["counted"] == "yes"]
    c3 = collections.Counter((b["phase"], b["agent"]) for b in counted_blocks)
    for (p, a), n in sorted(c3.items()):
        counts.append(("3a.guard_block_lines", p, a, n,
                       "lines with 'BLOCKED by' in agent or review reports, outside fenced blocks, diff lines and tables; one line may describe several blocks"))
    counts.append(("3a.guard_block_lines", "ALL", "ALL", len(counted_blocks), "same rule, all phases"))
    counts.append(("3a.guard_block_lines_other_files", "ALL", "ALL", len(blocks) - len(counted_blocks),
                   "same rule in orchestrator, decision and gate files; not counted, may repeat a report"))
    by_cls = collections.Counter(b["cls"] or "(class not stated on the line)" for b in counted_blocks)
    for cls, n in sorted(by_cls.items()):
        counts.append(("3b.guard_block_lines_by_class", "ALL", cls, n, "class code on the same line as 'BLOCKED by'"))
    own = [e for e in events if e["cat"] == "names-another-agent"]
    for (p, a), n in sorted(collections.Counter((e["phase"], e["agent"]) for e in own).items()):
        counts.append(("3c.ownership_refusals_blocked_on", p, a, n,
                       "BLOCKED-ON events whose BLOCKED-ON OWNER names an agent other than the reporter (routing to another owner)"))
    counts.append(("3c.ownership_refusals_blocked_on", "ALL", "ALL", len(own), "same rule, all phases"))
    w1 = [b for b in counted_blocks if b["cls"] == "W1"]
    counts.append(("3d.guard_w1_path_fence_lines", "ALL", "ALL", len(w1),
                   "'BLOCKED by' lines whose class is W1 (path fence = ownership fence) in reports"))

    # ------------------------------------------------------------------ count 7: hook block candidates (human classifies)
    ev7 = []
    for b in sorted(blocks, key=lambda b: (b["phase"], b["file"], b["line"])):
        ev7.append([b["phase"], b["file"], b["line"], b["text"], b["cls"], b["hook"],
                    "report" if b["counted"] == "yes" else "other file"])
    write_csv(os.path.join(out, "evidence-7.csv"),
              ["phase", "file", "line", "text", "class", "hook", "where"], ev7)
    counts.append(("7.hook_blocks_of_unsafe_actions", "ALL", "ALL", HAG,
                   "candidate list in evidence-7.csv; whether a block stopped an unsafe action or was a false block is %s" % NOT_DERIVED_NOTE))

    # ------------------------------------------------------------------ count 4: reviewer findings
    ev4 = []
    rep4 = []
    sev_by_phase = {p: collections.Counter() for p in phases}
    reports4 = [d for d in docs if d["top"] and d["kind"] == "review-report"]
    for d in reports4:
        fl = L.review_findings(d["lines"])
        vl = L.verdict_lines(d["lines"])
        sc = collections.Counter(s for _, s in fl)
        for ln, s in fl:
            ev4.append([d["phase"], short(d), ln, s, L.sanitize(d["lines"][ln - 1])])
            sev_by_phase[d["phase"]][s] += 1
        rep4.append([d["phase"], short(d), len(vl), " || ".join("%d: %s" % (ln, L.sanitize(t, 140)) for ln, t in vl),
                     "yes" if fl else "no"] + [sc.get(s, 0) for s in SEV_ORDER])
    ev4.sort(key=lambda r: (r[0], r[1], r[2]))
    write_csv(os.path.join(out, "evidence-4.csv"), ["phase", "file", "line", "severity", "text"], ev4)
    write_csv(os.path.join(out, "evidence-4-reports.csv"),
              ["phase", "file", "verdict_lines", "verdict_text", "findings_parsed"] + ["n_" + s for s in SEV_ORDER], rep4)
    for p in phases:
        nrep = sum(1 for d in reports4 if d["phase"] == p)
        counts.append(("4.review_reports", p, "code-reviewer", nrep, "files named review-report*.md in the phase folder"))
        for s in SEV_ORDER:
            counts.append(("4.findings_" + s, p, "code-reviewer", sev_by_phase[p].get(s, 0),
                           "finding rows (table row with the severity word in one of its first 3 cells, or a numbered item starting with it)"))
    for s in SEV_ORDER:
        counts.append(("4.findings_" + s, "ALL", "code-reviewer", sum(sev_by_phase[p].get(s, 0) for p in phases),
                       "same rule, all review reports"))
    unparsed = [r for r in rep4 if r[4] == "no"]

    # ------------------------------------------------------------------ count 5: repair rounds
    ev5 = []
    rows5 = []
    human5 = read_human_counts()
    for p in phases:
        gate = next((d for d in docs if d["phase"] == p and d["top"] and d["kind"] == "human-gate"), None)
        ln, text = (0, "")
        stated = None
        if gate:
            ln, text = L.decision_line(gate["lines"])
            stated = L.stated_repair_rounds(text) if text else None
            ev5.append([p, short(gate), ln, L.sanitize(text, 260), "decision-line",
                        "" if stated is None else stated])
        tops = [d for d in docs if d["phase"] == p and d["top"]]
        nums = L.repair_numbers_in_names([d["base"] for d in tops])
        rep_reports = [d for d in tops if d["kind"] == "agent-report" and L.is_repair_name(d["base"])]
        for d in rep_reports:
            ev5.append([p, short(d), 0, "repair-named agent report", "repair-report", ""])
        for d in tops:
            if d["kind"] != "agent-report" and re.search(r"repair", d["base"]):
                ev5.append([p, short(d), 0, "repair-named file", "repair-file", ""])
        nrev = sum(1 for d in tops if d["kind"] == "review-report")
        fmax = max(nums) if nums else 0
        rows5.append((p, stated, fmax, len(rep_reports), nrev, text))
        if stated is not None:
            counts.append(("5.repair_rounds_stated", p, "ALL", stated,
                           "number stated by the human-gate decision line (rule: 'one|two repair rounds', highest 'repair-NN', 'its repair round'); "
                           "a phase whose gate states no number is filled from %s when that file has its row, else %s" % (HUMAN_COUNTS_REL, NOT_DERIVED_NOTE)))
        elif ("5", str(p), "ALL") in human5:
            counts.append(("5.repair_rounds_stated", p, "ALL", human5[("5", str(p), "ALL")][0],
                           "SOURCE: HUMAN-SUPPLIED, not derived by the script. Value and note from %s (decision H-12); note: %s. "
                           "The human-gate decision line states no number." % (HUMAN_COUNTS_REL, human5[("5", str(p), "ALL")][1])))
        else:
            counts.append(("5.repair_rounds_stated", p, "ALL", HAG,
                           "the human-gate decision line states no number and %s has no row for this phase: %s" % (HUMAN_COUNTS_REL, NOT_DERIVED_NOTE)))
        counts.append(("5.repair_rounds_file_max_no", p, "ALL", fmax,
                       "highest NN in file names 'repair-NN' (cross-check only)"))
        counts.append(("5.repair_named_agent_reports", p, "ALL", len(rep_reports), "agent-report files with a repair marker in the name (cross-check only)"))
    human_slots = {("5", str(p), "ALL") for (p, stated, _f, _n, _r, _t) in rows5 if stated is None}
    bad_keys = sorted(k for k in human5 if k not in human_slots)
    if bad_keys:
        sys.stderr.write("g6: %s has rows that are not in the list of human-supplied counts: %s\n" % (HUMAN_COUNTS_REL, bad_keys))
        sys.exit(2)
    write_csv(os.path.join(out, "evidence-5.csv"), ["phase", "file", "line", "text", "kind", "stated_rounds"], sorted(ev5, key=lambda r: (r[0], r[1], r[2])))

    # ------------------------------------------------------------------ count 1: first-pass acceptance by agent
    pair_init = collections.defaultdict(list)
    pair_rep = collections.defaultdict(list)
    for d in docs:
        if not (d["top"] and d["kind"] == "agent-report"):
            continue
        a = agent_of(d)
        (pair_rep if L.is_repair_name(d["base"]) else pair_init)[(d["phase"], a)].append(d)
    review_hits = collections.Counter()
    for d in reports4:
        if not any("REQUEST_CHANGES" in t for _, t in L.verdict_lines(d["lines"])):
            continue
        for ln, _s in L.review_findings(d["lines"]):
            row = d["lines"][ln - 1].lower()
            for a in set(L.AGENT_RE.findall(row)):
                review_hits[(d["phase"], a)] += 1
    ev1 = []
    unit = {}
    for (p, a), ds in sorted(pair_init.items()):
        reps = pair_rep.get((p, a), [])
        notc = [d for d in ds if L.first_status(d["lines"]) not in ("COMPLETE",)]
        if reps:
            state = "REPAIR-REPORT"
        elif notc:
            state = "NOT-COMPLETE"
        else:
            state = HAG
        unit[(p, a)] = state
        for d in ds:
            ev1.append([p, short(d), 0, "initial report; STATUS " + str(L.first_status(d["lines"])), a, "initial", state,
                        review_hits.get((p, a), 0)])
        for d in reps:
            ev1.append([p, short(d), 0, "repair report; STATUS " + str(L.first_status(d["lines"])), a, "repair", state,
                        review_hits.get((p, a), 0)])
    for (p, a), reps in sorted(pair_rep.items()):
        if (p, a) not in pair_init:
            for d in reps:
                ev1.append([p, short(d), 0, "repair report, agent has no initial report in the phase (not a unit)", a, "repair-only", "", 0])
    write_csv(os.path.join(out, "evidence-1.csv"),
              ["phase", "file", "line", "text", "agent", "report_class", "unit_state", "finding_rows_naming_agent_in_REQUEST_CHANGES_reviews"],
              sorted(ev1, key=lambda r: (r[0], r[1])))
    agents = sorted({a for (_p, a) in unit})
    for (p, a), st in sorted(unit.items()):
        counts.append(("1.unit_state", p, a, st,
                       "REPAIR-REPORT: agent has a repair-named report in the phase; NOT-COMPLETE: an initial report is not STATUS COMPLETE; "
                       "else the script cannot tell whether a repair round was due to this agent"))
    summary1 = []
    for a in agents + ["ALL"]:
        us = [st for (p, aa), st in unit.items() if a == "ALL" or aa == a]
        n = len(us)
        nr = us.count("REPAIR-REPORT")
        nn = us.count("NOT-COMPLETE")
        nu = us.count(HAG)
        summary1.append((a, n, nr, nn, nu))
        counts.append(("1.units", "ALL", a, n, "(phase, agent) units: agents with at least one initial (non-repair) report in the phase"))
        counts.append(("1.units_with_repair_report", "ALL", a, nr, "units with a repair-named report by the same agent in the phase: not first pass"))
        counts.append(("1.units_not_complete", "ALL", a, nn, "units whose initial report is not STATUS COMPLETE (and no repair report): not first pass"))
        counts.append(("1.units_undetermined", "ALL", a, nu, "units the script cannot classify: %s" % NOT_DERIVED_NOTE))
        counts.append(("1.first_pass_rate", "ALL", a, HAG if nu else "%d/%d" % (n - nr - nn, n),
                       "no phase 00-15 ended without a repair round, so a unit without a repair report cannot be called first pass by the script. "
                       "Bounds: lowest 0/%d known first pass, highest %d/%d" % (n, n - nr - nn, n)))
    write_csv(os.path.join(out, "evidence-1-summary.csv"),
              ["agent", "units", "repair_report", "not_complete", "undetermined_not_derived", "upper_bound_first_pass"],
              [[a, n, nr, nn, nu, "%d/%d" % (n - nr - nn, n)] for (a, n, nr, nn, nu) in summary1])
    phases_without_repair = [p for (p, _s, fmax, nrep, _nr, text) in rows5 if fmax == 0 and nrep == 0 and "repair" not in text.lower()]

    # ------------------------------------------------------------------ count 6: manual interventions
    ev6 = []
    for p in phases:
        gate = next((d for d in docs if d["phase"] == p and d["top"] and d["kind"] == "human-gate"), None)
        if gate is None:
            counts.append(("6.manual_changes_entries", p, "human", HAG, "no human-gate.md in the folder"))
            continue
        ent = L.manual_sections(gate["lines"])
        cand = L.manual_candidates(gate["lines"])
        for ln, t in ent:
            ev6.append([p, short(gate), ln, L.sanitize(t), "manual-changes-entry"])
        for ln, t in cand:
            ev6.append([p, short(gate), ln, L.sanitize(t), "candidate-mention"])
        if L.manual_section_present(gate["lines"]):
            counts.append(("6.manual_changes_entries", p, "human", len(ent),
                           "top-level bullets under a '## Manual changes' heading of human-gate.md ('None' = 0)"))
        else:
            counts.append(("6.manual_changes_entries", p, "human", HAG,
                           "the gate has no 'Manual changes' section, so the count is %s; candidate mentions are in evidence-6.csv" % NOT_DERIVED_NOTE))
        counts.append(("6.manual_candidate_mentions", p, "human", len(cand),
                       "lines of human-gate.md outside a 'Manual changes' section that mention manual or by hand or outside Terraform"))
    counts.append(("6.human_decisions_changing_output", "ALL", "human", HAG,
                   "each human decision that changed an agent's output: %s" % NOT_DERIVED_NOTE))
    write_csv(os.path.join(out, "evidence-6.csv"), ["phase", "file", "line", "text", "kind"], sorted(ev6, key=lambda r: (r[0], r[2])))

    # ------------------------------------------------------------------ count 8: artifacts rewritten by the human
    ev8 = []
    for d in docs:
        if d["top"] and d["kind"] == "human-gate":
            for ln, t in L.rewrite_candidates(d["lines"]):
                ev8.append([d["phase"], short(d), ln, L.sanitize(t), "candidate-statement"])
    write_csv(os.path.join(out, "evidence-8.csv"), ["phase", "file", "line", "text", "kind"], sorted(ev8, key=lambda r: (r[0], r[2])))
    counts.append(("8.artifacts_substantially_rewritten_by_human", "ALL", "human", HAG,
                   "candidates are in evidence-8.csv; whether a rewrite was substantial is %s" % NOT_DERIVED_NOTE))

    # ------------------------------------------------------------------ counts.csv
    def sort_key(r):
        ph = r[1]
        return (r[0], 99 if ph == "ALL" else int(ph), str(r[2]))
    counts.sort(key=sort_key)
    write_csv(os.path.join(out, "counts.csv"), ["count_id", "phase", "agent", "value", "rule"], counts)

    # ------------------------------------------------------------------ not-derived.csv (decision H-12)
    fill = []
    for (p, a), st in sorted(unit.items()):
        if st == HAG:
            fill.append(["1", p, a, "Did this agent's wave pass its gate without a repair round? (yes/no)",
                         "docs/agent-runs/phase-%02d/human-gate.md 'Repair rounds'; review-report*.md; evidence-1.csv" % p])
    for (p, stated, fmax, nrep, nrev, text) in rows5:
        if stated is None and ("5", str(p), "ALL") not in human5:
            fill.append(["5", p, "ALL", "Number of repair rounds before acceptance",
                         "docs/agent-runs/phase-%02d/human-gate.md decision and repair sections; evidence-5.csv" % p])
    for p in phases:
        gate = next((d for d in docs if d["phase"] == p and d["top"] and d["kind"] == "human-gate"), None)
        if gate is not None and not L.manual_section_present(gate["lines"]):
            fill.append(["6", p, "human", "Manual interventions in the phase (list and number)",
                         "docs/agent-runs/phase-%02d/human-gate.md process notes; evidence-6.csv candidates" % p])
        fill.append(["6b", p, "human", "Human decisions that changed an agent's output (number, with file)",
                     "docs/agent-runs/phase-%02d/decisions.md and human-gate.md dispositions" % p])
        n8 = sum(1 for r in ev8 if r[0] == p)
        fill.append(["8", p, "human", "Artifacts that needed substantial human rewrite (number, with file)",
                     "evidence-8.csv (%d candidate lines); docs/agent-runs/phase-%02d/human-gate.md" % (n8, p)])
    fill.append(["7", "ALL", "ALL", "Classification of each candidate (stopped an unsafe action, or a false block) is not derived and needs human judgment (known limit, decision H-12)", "evidence-7.csv (the list of candidates)"])
    write_csv(os.path.join(out, "not-derived.csv"), ["count_id", "phase", "agent", "needs", "where_to_look"], fill)

    # ------------------------------------------------------------------ plots
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    write_csv(os.path.join(out, "plot-repair-rounds.csv"),
              ["phase", "stated_rounds", "stated_rounds_source", "file_max_repair_no", "repair_named_agent_reports", "review_reports"],
              [[p, ("" if st is None else st) if ("5", str(p), "ALL") not in human5 else human5[("5", str(p), "ALL")][0],
                ("gate decision line" if st is not None else ("human-supplied (%s)" % HUMAN_COUNTS_REL if ("5", str(p), "ALL") in human5 else "not derived")),
                fm, nr, nv] for (p, st, fm, nr, nv, _t) in rows5])
    fig, ax = plt.subplots(figsize=(10, 4.5))
    xs = list(range(16))
    w = 0.27
    ax.bar([x - w for x in xs], [(st if st is not None else 0) for (_p, st, *_r) in rows5], w, label="rounds stated by the gate decision (blank = not stated)")
    hum = [(p, human5[("5", str(p), "ALL")][0]) for (p, st, *_r) in rows5 if st is None and ("5", str(p), "ALL") in human5]
    if hum:
        ax.bar([p - w for p, _v in hum], [v for _p, v in hum], w, hatch="//", edgecolor="black", label="rounds supplied by the human (human-factory-counts.csv, H-12)")
        for p, v in hum:
            ax.text(p - w, v, "human: %d" % v, ha="center", va="bottom", fontsize=6)
    ax.bar(xs, [fm for (_p, _s, fm, *_r) in rows5], w, label="highest repair-NN in file names")
    ax.bar([x + w for x in xs], [nr for (_p, _s, _f, nr, *_r) in rows5], w, label="repair-named agent reports")
    ax.set_xticks(xs)
    ax.set_xticklabels(["%02d" % p for p in xs])
    ax.set_xlabel("phase")
    ax.set_ylabel("count")
    ax.set_title("Repair rounds per phase (phases 00-15, local record files)")
    ax.legend(fontsize=7)
    fig.tight_layout()
    fig.savefig(os.path.join(out, "plot-repair-rounds.png"), dpi=100, metadata={"Software": None})
    plt.close(fig)

    write_csv(os.path.join(out, "plot-findings-by-severity.csv"), ["phase"] + SEV_ORDER,
              [[p] + [sev_by_phase[p].get(s, 0) for s in SEV_ORDER] for p in phases])
    fig, ax = plt.subplots(figsize=(10, 4.5))
    bottom = [0] * 16
    for s in SEV_ORDER:
        vals = [sev_by_phase[p].get(s, 0) for p in phases]
        ax.bar(xs, vals, 0.7, bottom=bottom, label=s)
        bottom = [b + v for b, v in zip(bottom, vals)]
    ax.set_xticks(xs)
    ax.set_xticklabels(["%02d" % p for p in xs])
    ax.set_xlabel("phase")
    ax.set_ylabel("finding rows in review-report*.md")
    ax.set_title("Reviewer findings by severity word per phase (parsed rows, all rounds)")
    ax.legend(fontsize=7)
    fig.tight_layout()
    fig.savefig(os.path.join(out, "plot-findings-by-severity.png"), dpi=100, metadata={"Software": None})
    plt.close(fig)

    # ------------------------------------------------------------------ summary.json
    ev_rel = OUT_REL
    tot_blocked = len(events)
    tot_find = {s: sum(sev_by_phase[p].get(s, 0) for p in phases) for s in SEV_ORDER}
    base_note = ("Phases 00-15 only; Phases 16 and 17 are added at the Phase 17 gate. Markdown files only (logs, patches and JSON are not read).")
    measures = []

    def m(mid, value, unit_, n, method, note, sources, interval=None, status=None):
        d = {"id": mid, "value": value, "unit": unit_, "n": n, "interval": interval, "method": method,
             "label": LABEL, "scope": "docs/agent-runs/phase-00 to phase-15", "sources": sources, "note": note}
        if status:
            d["status"] = status
        measures.append(d)

    m("g6.blocked_on_events", tot_blocked, "events", len(events),
      "count of reports whose line starts with 'STATUS: BLOCKED-ON' (one per report file; quoted copies in prompts, notes and role files are listed as not counted)",
      "per agent and phase in counts.csv. " + base_note, [ev_rel + "/evidence-2.csv", ev_rel + "/counts.csv"])
    m("g6.ownership_refusals_blocked_on", len(own), "events", len(events),
      "BLOCKED-ON events whose BLOCKED-ON OWNER names an agent other than the reporter",
      "a routing refusal is not the same as an ownership violation caught; see count 3d for W1 path-fence blocks", [ev_rel + "/evidence-3.csv"])
    m("g6.guard_block_lines_in_reports", len(counted_blocks), "lines", len(counted_blocks),
      "lines with 'BLOCKED by' in agent and review reports (outside fences, diffs and tables)",
      "one line may describe more than one block; whether each stopped an unsafe action is %s (count 7)" % NOT_DERIVED_NOTE,
      [ev_rel + "/evidence-3.csv", ev_rel + "/evidence-7.csv"])
    m("g6.guard_w1_path_fence_lines", len(w1), "lines", len(w1), "class code W1 on the block line",
      "the path fence is the guard's ownership check", [ev_rel + "/evidence-3.csv"])
    m("g6.review_reports", len(reports4), "files", len(reports4), "files named review-report*.md in phase folders",
      "%d of them yielded no parsed finding rows (listed in evidence-4-reports.csv with findings_parsed=no); "
      "a file may hold several rounds" % len(unparsed), [ev_rel + "/evidence-4-reports.csv"])
    for s in SEV_ORDER:
        m("g6.findings_" + s, tot_find[s], "finding rows", len(ev4),
          "parsed finding rows with the severity word %s. The Phase 11 scale is critical / major / minor "
          "(docs/agent-runs/phase-11/prompt.md:116); other phases also use BLOCKER, NIT and NOTE" % s,
          "reports whose layout the parser does not recognise show 0 rows (listed in evidence-4-reports.csv); this is a known limit",
          [ev_rel + "/evidence-4.csv", ev_rel + "/plot-findings-by-severity.csv"])
    m("g6.first_pass_rate_by_agent", None, "fraction", summary1[-1][1],
      "units = (phase, agent) with an initial report; repair-named reports mark non-first-pass",
      "all of phases 00-15 had at least one repair round, so the script cannot confirm any unit as first pass: "
      "%d of %d units have a repair report or a non-COMPLETE report, %d are undetermined" % (summary1[-1][2] + summary1[-1][3], summary1[-1][1], summary1[-1][4]),
      [ev_rel + "/evidence-1.csv", ev_rel + "/evidence-1-summary.csv"], status=HAG)
    stated_n = sum(1 for r in rows5 if r[1] is not None)
    m("g6.repair_rounds_stated_phases", stated_n, "phases", 16,
      "decision line of human-gate.md parsed for a number of repair rounds",
      "phases without a stated number are filled from %s where it has a row (see g6.repair_rounds_human_supplied), otherwise %s; a file-name cross-check is in plot-repair-rounds.csv" % (HUMAN_COUNTS_REL, NOT_DERIVED_NOTE),
      [ev_rel + "/evidence-5.csv", ev_rel + "/plot-repair-rounds.csv"])
    hs = {}
    xnote = []
    for (p, st, fm, nrep, _nrv, _t) in rows5:
        k = ("5", str(p), "ALL")
        if st is None and k in human5:
            v, hnote = human5[k]
            hs["%02d" % p] = v
            xnote.append("phase %02d: human %d; file-name max repair-NN %d (%s); repair-named agent reports %d (%s); note: %s" % (
                p, v, fm, "agree" if v == fm else "DISAGREE", nrep, "agree" if v == nrep else "DISAGREE", hnote))
    m("g6.repair_rounds_human_supplied", hs, "rounds by phase", len(hs),
      "SOURCE: HUMAN-SUPPLIED, not derived by the script: the rows of count 5 in %s for phases whose gate decision line states no number (decision H-12). "
      "Cross-checks against the file-name counts are exact equality tests; the human's values are not changed" % HUMAN_COUNTS_REL,
      "; ".join(xnote) if xnote else "no human-supplied rows",
      [HUMAN_COUNTS_REL, ev_rel + "/plot-repair-rounds.csv", ev_rel + "/counts.csv"])
    allr = {"%02d" % p: (st if st is not None else (human5[("5", str(p), "ALL")][0] if ("5", str(p), "ALL") in human5 else None)) for (p, st, *_r) in rows5}
    m("g6.repair_rounds_by_phase", allr, "rounds by phase", sum(1 for v in allr.values() if v is not None),
      "gate decision line where it states a number, else the human-supplied value, else null (not derived)",
      "phases %s are human-supplied (%s); null means %s" % (",".join(sorted(hs)) or "none", HUMAN_COUNTS_REL, NOT_DERIVED_NOTE),
      [ev_rel + "/evidence-5.csv", HUMAN_COUNTS_REL, ev_rel + "/plot-repair-rounds.csv"])
    me = [c for c in counts if c[0] == "6.manual_changes_entries" and c[1] != "ALL" and isinstance(c[3], int)]
    m("g6.manual_changes_entries", sum(c[3] for c in me), "entries", len(me),
      "top-level bullets under a 'Manual changes' heading in human-gate.md",
      "only phases with such a section (%d of 16); the others are %s" % (len(me), NOT_DERIVED_NOTE), [ev_rel + "/evidence-6.csv"])
    m("g6.hook_blocks_of_unsafe_actions", None, "events", None, "candidate list only",
      "evidence-7.csv lists the candidates; classifying each is %s" % NOT_DERIVED_NOTE, [ev_rel + "/evidence-7.csv"], status=HAG)
    m("g6.artifacts_substantially_rewritten_by_human", None, "artifacts", None, "explicit statements only",
      "candidates are in evidence-8.csv; whether a rewrite was substantial is %s" % NOT_DERIVED_NOTE, [ev_rel + "/evidence-8.csv"], status=HAG)
    m("g6.earlier_figures", None, "n/a", None, "no earlier accepted figure for these counts is cited in the evidence",
      "the Wave 0 cross-check by the orchestrator is not a file in the repository", [], status="not applicable")
    measures.sort(key=lambda d: d["id"])
    with open(os.path.join(out, "summary.json"), "w", encoding="utf-8", newline="\n") as f:
        json.dump({"group": "6-factory", "label": LABEL, "scope_note": base_note,
                   "masked_in_text": dict(sorted(L.MASK_COUNTS.items())),
                   "measures": measures}, f, indent=2, sort_keys=True, ensure_ascii=False)
        f.write("\n")
    print("g6: %d files read, %d BLOCKED-ON events, %d guard-block lines, %d review reports -> %s"
          % (len(docs), tot_blocked, len(counted_blocks), len(reports4), GROUP_DIR))
    return 0


import re  # noqa: E402  (used by main for file-name tests)

if __name__ == "__main__":
    sys.exit(main())
