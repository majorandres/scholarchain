#!/usr/bin/env python3
"""Group 1, entity resolution (Y5, A7, A8). Reads the frozen Phase 5 results; reruns nothing.

Usage: python3 -B experiments/evaluation/g1_entity_resolution.py [--out-root DIR]
Writes only <out-root>/1-entity-resolution/.
"""
import argparse
import csv
import hashlib
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import inputcheck  # noqa: E402

LIST = "experiments/evaluation/inputs/g1.list"
INPUT_PATHS = inputcheck.verify(LIST)  # first action: refuse to run on a changed input

import g1_common as C  # noqa: E402
import g1_stats as S  # noqa: E402

FOLDER = "1-entity-resolution"
B3 = "docs/agent-runs/phase-05/b3-results-final/"
EVAL_JSON = B3 + "evaluation.json"
EVAL_MD = B3 + "evaluation.md"
LABELS = B3 + "labels-v2-corrected.csv"
FNCSV = B3 + "false-negatives.csv"
FPCSV = B3 + "false-positives.csv"
LLM = B3 + "llm-path.json"
SUMMARY5 = B3 + "summary.json"
SUMS = B3 + "SHA256SUMS"
HGATE = "docs/agent-runs/phase-05/human-gate.md"
DECISIONS = "docs/agent-runs/phase-05/decisions.md"

SEED = 160001
RESAMPLES = 10000
TYPES = ["researcher", "work"]
SCOPES = ["all", "exact_id", "deterministic_bibliographic", "probabilistic", "llm_adjudicated", "exact_group_check"]
PATHS = ["exact_id", "deterministic_bibliographic", "probabilistic", "llm_adjudicated"]
TOL = 1e-9
LABEL = "local"

HARD_NEG_DEF = (
    "Hard negative = a labelled non-match that reached the candidate stage, meaning it has a decision "
    "record (any outcome). It is the non-match row of the scope's confusion matrix. exact_group_check "
    "pairs have no decision record (cluster-level checks on complete J04 exact groups, which J05 collapses "
    "before J06), so they are not hard negatives; their labelled non-matches are reported separately as "
    "nonMatchesWithoutDecisionRecord."
)


def repo(p):
    return os.path.join(inputcheck.repo_root(), p)


def read_lines(p):
    with open(repo(p), encoding="utf-8") as f:
        return f.read().split("\n")


def load_json(p):
    with open(repo(p), encoding="utf-8") as f:
        return json.load(f)


def sha(p):
    return inputcheck.sha256_file(repo(p))


def scope_node(ev, t, scope):
    base = ev["resolutionBefore"][t]
    if scope == "all":
        return base["all"], "/resolutionBefore/%s/all" % t
    if scope == "exact_group_check":
        return base["exact_group_check"], "/resolutionBefore/%s/exact_group_check" % t
    return base["byPath"][scope], "/resolutionBefore/%s/byPath/%s" % (t, scope)


def same(a, b):
    if a is None or b is None:
        return a is None and b is None
    return abs(float(a) - float(b)) <= TOL


def compute(cm):
    mt, nm = cm["match"], cm["non-match"]
    cells = [mt[k] for k in ("ACCEPTED", "REJECTED", "CONFLICT", "UNRESOLVED")] + [
        nm[k] for k in ("ACCEPTED", "REJECTED", "CONFLICT", "UNRESOLVED")
    ]
    pos = sum(cells[0:4])
    neg = sum(cells[4:8])
    n = pos + neg
    tp = cells[0]
    fp = cells[4]
    unresolved = cells[3] + cells[7]
    decided_pos = pos - cells[3]
    prec_n = tp + fp
    r = {
        "cells": cells,
        "positives": pos,
        "negatives": neg,
        "n": n,
        "tp": tp,
        "fp": fp,
        "precisionN": prec_n,
        "precision": (tp / prec_n) if prec_n else None,
        "recallCandidateN": pos,
        "recallCandidate": (tp / pos) if pos else None,
        "recallDecidedN": decided_pos,
        "recallDecided": (tp / decided_pos) if decided_pos else None,
        "f1": S.f1_from_counts(tp, fp, pos),
        "coverage": ((n - unresolved) / n) if n else None,
        "unresolvedRate": (unresolved / n) if n else None,
        "unresolved": unresolved,
    }
    return r


def interval_check(node, key, succ, n):
    """Recompute a Wilson interval and compare with Phase 5's node[key]."""
    lo, hi = S.wilson(succ, n)
    p5 = node[key]
    ok = (
        p5["successes"] == succ
        and p5["n"] == n
        and p5["defined"] == (n > 0)
        and same(p5["lower"], lo)
        and same(p5["upper"], hi)
    )
    return lo, hi, ok


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out-root", default=None)
    args = ap.parse_args()
    out_root = C.resolve_out_root(args.out_root, inputcheck.repo_root())
    outd = C.group_dir(out_root, FOLDER)

    ev = load_json(EVAL_JSON)
    llm = load_json(LLM)
    s5 = load_json(SUMMARY5)

    # --- integrity of the frozen Phase 5 folder: every file read here equals its SHA256SUMS line
    sums = inputcheck.read_sums(repo(SUMS))
    sums_check = []
    for name in ["evaluation.json", "evaluation.md", "false-negatives.csv", "false-positives.csv",
                 "labels-v2-corrected.csv", "llm-path.json", "summary.json"]:
        ok = sums.get(name) == sha(B3 + name)
        sums_check.append({"file": name, "equalsSHA256SUMS": ok})
        if not ok:
            sys.stderr.write("g1: %s differs from the Phase 5 SHA256SUMS\n" % name)
            sys.exit(2)

    # --- label file counts and consistency with the Phase 5 human gate (human-gate.md:42)
    lab_counts = {}
    with open(repo(LABELS), encoding="utf-8", newline="") as f:
        rd = csv.DictReader(f)
        rows_labels = list(rd)
    for row in rows_labels:
        lab_counts[row["label"]] = lab_counts.get(row["label"], 0) + 1
    corrected = sum(1 for row in rows_labels if row["corrected"] != "false")
    gate_lines = read_lines(HGATE)
    dec_lines = read_lines(DECISIONS)
    md_lines = read_lines(EVAL_MD)

    # --- per scope computation
    table = []
    cm_rows = []
    interval_rows = []
    measures = []
    diffs = []
    byts = {}
    for ti, t in enumerate(TYPES):
        for scope in SCOPES:
            node, ptr = scope_node(ev, t, scope)
            m = compute(node["confusionMatrix"])
            src_ptr = EVAL_JSON + "#" + ptr
            assert node["labeledPairs"] == m["n"], (t, scope)
            is_group = scope == "exact_group_check"
            hard = 0 if is_group else m["negatives"]
            no_rec_neg = m["negatives"] if is_group else 0
            # Wilson intervals (recomputed) against Phase 5's
            plo, phi, pok = interval_check(node, "precisionInterval", m["tp"], m["precisionN"])
            rlo, rhi, rok = interval_check(node, "recallAmongCandidatePairsInterval", m["tp"], m["recallCandidateN"])
            dlo, dhi, dok = interval_check(node, "recallAmongDecidedPairsInterval", m["tp"], m["recallDecidedN"])
            # equality with Phase 5's point values
            eq = {
                "precision": same(m["precision"], node["precision"]),
                "recallCandidate": same(m["recallCandidate"], node["recallAmongCandidatePairs"]),
                "recallDecided": same(m["recallDecided"], node["recallAmongDecidedPairs"]),
                "f1": same(m["f1"], node["f1"]),
                "coverage": same(m["coverage"], node["coverage"]),
                "unresolvedRate": same(m["unresolvedRate"], node["unresolvedRate"]),
                "precisionInterval": pok,
                "recallCandidateInterval": rok,
                "recallDecidedInterval": dok,
            }
            for k, v in eq.items():
                if not v:
                    diffs.append("%s/%s/%s differs from Phase 5" % (t, scope, k))
            # bootstrap F1
            seed_text = "%d:%s:%s" % (SEED, t, scope)
            bs = S.bootstrap_f1(m["cells"], seed_text, RESAMPLES)
            prim = bs["primary"]
            zf = bs["zeroFilled"]
            m.update({"bootstrap": bs})
            small_p = m["precisionN"] < 30
            small_r = m["recallCandidateN"] < 30
            table.append((t, scope, m, hard, no_rec_neg, (plo, phi), (rlo, rhi), (dlo, dhi), prim, zf, bs, small_p, small_r, eq, src_ptr))
            byts[(t, scope)] = table[-1]
            # confusion matrix long rows
            names = [("match", k) for k in ("ACCEPTED", "REJECTED", "CONFLICT", "UNRESOLVED")] + [
                ("non-match", k) for k in ("ACCEPTED", "REJECTED", "CONFLICT", "UNRESOLVED")
            ]
            for (lab, outc), cnt in zip(names, m["cells"]):
                cm_rows.append((t, scope, lab, outc, cnt))

    # ---------------- CSV outputs
    hdr = [
        "entity_type", "scope", "labelled_pairs", "positives", "negatives", "hard_negatives",
        "non_matches_without_decision_record", "accepted_match", "accepted_non_match",
        "precision", "precision_n", "precision_wilson_lo", "precision_wilson_hi",
        "recall_candidate", "recall_candidate_n", "recall_candidate_wilson_lo", "recall_candidate_wilson_hi",
        "recall_decided", "recall_decided_n", "recall_decided_wilson_lo", "recall_decided_wilson_hi",
        "f1", "f1_bootstrap_lo", "f1_bootstrap_hi", "f1_bootstrap_defined_replicates",
        "f1_bootstrap_undefined_replicates", "f1_zero_filled_lo", "f1_zero_filled_hi",
        "coverage", "unresolved_rate", "small_n_precision", "small_n_recall", "equals_phase5",
    ]
    rows = []
    for (t, scope, m, hard, nrn, pw, rw, dw, prim, zf, bs, sp, sr, eq, ptr) in table:
        rows.append([
            t, scope, m["n"], m["positives"], m["negatives"], hard, nrn, m["tp"], m["fp"],
            C.f6(m["precision"]), m["precisionN"], C.f6(pw[0]), C.f6(pw[1]),
            C.f6(m["recallCandidate"]), m["recallCandidateN"], C.f6(rw[0]), C.f6(rw[1]),
            C.f6(m["recallDecided"]), m["recallDecidedN"], C.f6(dw[0]), C.f6(dw[1]),
            C.f6(m["f1"]), C.f6(prim[0] if prim else None), C.f6(prim[1] if prim else None),
            bs["definedReplicates"], bs["undefinedReplicates"],
            C.f6(zf[0] if zf else None), C.f6(zf[1] if zf else None),
            C.f6(m["coverage"]), C.f6(m["unresolvedRate"]),
            "yes" if sp else "no", "yes" if sr else "no",
            "yes" if all(eq.values()) else "no",
        ])
    C.write_csv(os.path.join(outd, "scope-table.csv"), hdr, rows)
    C.write_csv(os.path.join(outd, "confusion-matrices.csv"),
                ["entity_type", "scope", "label", "outcome", "count"], cm_rows)

    # ---------------- plot: researcher precision and recall per path, Wilson 95 %
    plt = C.setup_matplotlib()
    plot_scopes = ["all"] + PATHS
    plot_rows = []
    for scope in plot_scopes:
        (t, sc, m, hard, nrn, pw, rw, dw, prim, zf, bs, sp, sr, eq, ptr) = byts[("researcher", scope)]
        plot_rows.append(("precision", scope, m["precision"], pw[0], pw[1], m["precisionN"], m["tp"]))
        plot_rows.append(("recall_candidate", scope, m["recallCandidate"], rw[0], rw[1], m["recallCandidateN"], m["tp"]))
    C.write_csv(
        os.path.join(outd, "researcher-precision-recall-by-path.csv"),
        ["metric", "scope", "value", "wilson_lo", "wilson_hi", "n", "successes"],
        [[a, b, C.f6(c), C.f6(d), C.f6(e), f, g] for (a, b, c, d, e, f, g) in plot_rows],
    )
    fig, ax = plt.subplots(figsize=(8.5, 4.6))
    width = 0.38
    for j, (metric, color, lab) in enumerate([("precision", "#3b6ea5", "precision"),
                                              ("recall_candidate", "#c0504d", "recall (candidate pairs)")]):
        xs, ys, lo, hi, ns = [], [], [], [], []
        for i, scope in enumerate(plot_scopes):
            row = [r for r in plot_rows if r[0] == metric and r[1] == scope][0]
            if row[2] is None:
                ax.text(i + (j - 0.5) * width, 0.02, "n=0", ha="center", fontsize=7, rotation=90)
                continue
            xs.append(i + (j - 0.5) * width)
            ys.append(row[2])
            lo.append(row[2] - row[3])
            hi.append(row[4] - row[2])
            ns.append(row[5])
        ax.bar(xs, ys, width=width, color=color, alpha=0.75, label=lab)
        ax.errorbar(xs, ys, yerr=[lo, hi], fmt="none", ecolor="black", capsize=3, lw=1)
        for x, y, n in zip(xs, ys, ns):
            ax.text(x, min(y + 0.03, 1.07), "n=%d" % n, ha="center", fontsize=7)
    ax.set_xticks(range(len(plot_scopes)))
    ax.set_xticklabels([s.replace("_", "\n") for s in plot_scopes], fontsize=8)
    ax.set_ylim(0, 1.25)
    ax.set_ylabel("value (Wilson 95 % interval)")
    ax.set_title("Researcher resolution, Phase 5 gold set (local, frozen): precision and recall per path", fontsize=9)
    ax.legend(fontsize=8, loc="upper center", ncol=2)
    fig.tight_layout()
    C.save_png(plt, fig, os.path.join(outd, "researcher-precision-recall-by-path.png"))

    # ---------------- statements (limits, unsure pairs)
    def line(lines, no):
        return lines[no - 1].strip()

    unsure = {
        "total": ev["unsureLeftOut"],
        "researcher": ev["resolutionBefore"]["researcher"]["unsureLeftOut"],
        "work": ev["resolutionBefore"]["work"]["unsureLeftOut"],
        "labelFileCounts": dict(sorted(lab_counts.items())),
        "labelFileRows": len(rows_labels),
        "labelsCorrected": corrected,
        "howLeftOut": "Pairs labelled 'unsure' are excluded from every confusion matrix cell and from every "
                      "denominator: 294 labelled pairs, 5 unsure, 289 scored (evaluation.md:3). They are not "
                      "counted as match or non-match and are not imputed.",
        "evidence": [
            {"source": EVAL_JSON + "#/unsureLeftOut", "text": str(ev["unsureLeftOut"])},
            {"source": EVAL_JSON + "#/resolutionBefore/researcher/unsureLeftOut", "text": str(ev["resolutionBefore"]["researcher"]["unsureLeftOut"])},
            {"source": EVAL_JSON + "#/resolutionBefore/work/unsureLeftOut", "text": str(ev["resolutionBefore"]["work"]["unsureLeftOut"])},
            {"source": EVAL_MD + ":3", "text": line(md_lines, 3)},
            {"source": EVAL_MD + ":7", "text": line(md_lines, 7)},
            {"source": EVAL_MD + ":27", "text": line(md_lines, 27)},
            {"source": HGATE + ":42", "text": line(gate_lines, 42)},
        ],
    }
    assert "unsure" in md_lines[2].lower() and "unsure" in md_lines[6].lower() and "unsure" in md_lines[26].lower()
    limit_lines = [
        (HGATE, [29, 40, 43, 95]),
        (DECISIONS, [49, 50, 51, 52, 53, 54, 55, 56, 57, 96, 97, 105, 106]),
    ]
    limits_evidence = []
    for pth, nos in limit_lines:
        ls = read_lines(pth)
        for no in nos:
            limits_evidence.append({"source": "%s:%d" % (pth, no), "text": line(ls, no)})
    limits_evidence.append({"source": EVAL_JSON + "#/recallStatement", "text": ev["recallStatement"]})
    limits_evidence.append({"source": EVAL_JSON + "#/pairsWithoutDecisionRecord", "text": str(ev["pairsWithoutDecisionRecord"])})
    limits289 = {
        "scoredPairs": ev["labeledPairsUsed"],
        "composition": "159 researcher + 9 researcher exact_group_check + 96 work + 25 work exact_group_check = 289",
        "selection": "The 294 pairs are the review queue (review-queue-v2.csv), not a random sample of all "
                     "candidates. Researcher pairs follow the E12 strata under policy v2 (about 170); work "
                     "pairs are all 74 scored v1 work pairs rescored, 25 DOI-linked exact pairs and 25 "
                     "id_differs:doi pairs sampled by hash (decisions.md:49-54). One labeller labelled all "
                     "294 pairs in about 1.5 hours (human-gate.md:40). Rates on this sample are rates "
                     "among queue pairs, not population rates; see populationUnresolvedRate for the "
                     "contrast.",
        "smallN": "Several paths have n < 30 for precision or recall; the intervals, not the point values, "
                  "carry the information (see scope-table.csv columns small_n_*).",
        "workHalf": "Work resolution has one labelled match among candidate pairs (rejected on the exact-ID "
                    "path), so work precision, recall and F1 are mostly undefined (human-gate.md:93).",
        "evidence": limits_evidence,
    }

    # ---------------- measures
    cite = [EVAL_JSON, EVAL_MD, LABELS]
    for (t, scope, m, hard, nrn, pw, rw, dw, prim, zf, bs, sp, sr, eq, ptr) in table:
        sc = "%s/%s" % (t, scope)
        base_src = [ptr, EVAL_MD]
        kind = "cluster-level check on complete J04 exact groups, no decision record" if scope == "exact_group_check" \
            else "candidate pairs with a decision record"
        if scope == "all":
            kind = "all labelled pairs with a decision record (exact_group_check excluded)"
        same_txt = "Equals Phase 5 (%s)." % (EVAL_JSON + ptr_only(ptr)) if all(eq.values()) else \
            "DIFFERS from Phase 5: %s" % [k for k, v in eq.items() if not v]

        def mk(mid, val, unit, n, method, note, interval=None, status=None):
            measures.append(C.measure("g1.%s.%s.%s" % (t, scope, mid), C.r6(val) if isinstance(val, float) else val,
                                      unit, n, method, LABEL, sc, base_src, note + " " + same_txt if mid not in
                                      ("labelled_pairs", "positives", "negatives", "hard_negatives") else note,
                                      interval, status))

        mk("labelled_pairs", m["n"], "pairs", m["n"], "count from the confusion matrix", "Scope: " + kind + ".")
        mk("positives", m["positives"], "pairs", m["n"], "count: labelled matches", "Labelled matches in the scope.")
        mk("negatives", m["negatives"], "pairs", m["n"], "count: labelled non-matches", "Labelled non-matches in the scope.")
        mk("hard_negatives", hard, "pairs", m["n"], "count: non-match row of the confusion matrix",
           HARD_NEG_DEF + ((" Here %d labelled non-matches have no decision record." % nrn) if nrn else ""))
        for mid, val, nn, lo_hi, nm in [
            ("precision", m["precision"], m["precisionN"], pw, "accepted pairs"),
            ("recall_candidate", m["recallCandidate"], m["recallCandidateN"], rw, "labelled matches"),
            ("recall_decided", m["recallDecided"], m["recallDecidedN"], dw, "labelled matches that are not UNRESOLVED"),
        ]:
            if val is None:
                mk(mid, None, "fraction", nn, "Wilson 95 %", "Undefined: the denominator (%s) is 0." % nm,
                   None, "undefined")
            else:
                mk(mid, val, "fraction", nn, "ACCEPTED matches / denominator; Wilson 95 % interval",
                   "Denominator: %s, n=%d%s." % (nm, nn, " (small n, below 30)" if nn < 30 else ""),
                   {"level": 0.95, "method": "wilson-score", "lo": C.r6(lo_hi[0]), "hi": C.r6(lo_hi[1])})
        if m["f1"] is None:
            mk("f1", None, "fraction", m["n"], "harmonic mean of precision and recall (candidate pairs)",
               "Undefined (precision or recall has a zero denominator).", None, "undefined")
        else:
            mk("f1", m["f1"], "fraction", m["n"],
               "harmonic mean of precision and recall (candidate pairs); percentile bootstrap 95 %%, %d resamples, seed %s"
               % (RESAMPLES, bs["seed"]),
               "Bootstrap resamples the %d labelled pairs of the scope from the multiset its confusion matrix "
               "defines (F1 depends only on the cell counts). %d of %d replicates have a defined F1 (Phase 5 "
               "convention: undefined when no pair is accepted or no match exists); the interval is over those. "
               "Sensitivity: counting a replicate with matches but no accepted pair as F1 = 0 gives [%s, %s]."
               % (m["n"], bs["definedReplicates"], RESAMPLES, C.f6(zf[0]) if zf else "n/a", C.f6(zf[1]) if zf else "n/a"),
               ({"level": 0.95, "method": "percentile-bootstrap", "lo": C.r6(prim[0]), "hi": C.r6(prim[1]),
                 "resamples": RESAMPLES, "seed": bs["seed"], "definedReplicates": bs["definedReplicates"]}
                if prim else None),
               None if prim else "interval undefined")
        mk("coverage", m["coverage"], "fraction", m["n"], "(pairs - UNRESOLVED) / pairs",
           "Share of labelled pairs with a decision other than UNRESOLVED." if m["n"] else "Undefined (no pairs).",
           None, None if m["n"] else "undefined")
        mk("unresolved_rate", m["unresolvedRate"], "fraction", m["n"], "UNRESOLVED pairs / pairs",
           "UNRESOLVED labelled pairs: %d." % m["unresolved"] if m["n"] else "Undefined (no pairs).",
           None, None if m["n"] else "undefined")

    # the negative result, stated on its own
    rll = byts[("researcher", "llm_adjudicated")]
    m_ll, pw_ll, rw_ll = rll[2], rll[5], rll[6]
    measures.append(C.measure(
        "g1.negative_result.researcher_llm_adjudicated_recall", C.r6(m_ll["recallCandidate"]), "fraction",
        m_ll["recallCandidateN"], "ACCEPTED matches / labelled matches; Wilson 95 %", LABEL,
        "researcher/llm_adjudicated", [rll[14], EVAL_MD + ":19", EVAL_MD + ":82"],
        "NEGATIVE RESULT, kept. Recall of the LLM-adjudicated path among candidate pairs is %.3f [%.3f, %.3f], "
        "n = %d (1 accepted of 40 labelled matches; 37 stay UNRESOLVED, 2 REJECTED). Phase 5 reported the same "
        "figure (evaluation.md:82)." % (m_ll["recallCandidate"], rw_ll[0], rw_ll[1], m_ll["recallCandidateN"]),
        {"level": 0.95, "method": "wilson-score", "lo": C.r6(rw_ll[0]), "hi": C.r6(rw_ll[1])}))

    # population versus sample unresolved rate
    for t in TYPES:
        u = s5["unresolvedRate"][t]
        measures.append(C.measure(
            "g1.%s.population_unresolved_rate" % t, C.r6(u["rate"]), "fraction", u["decisions"],
            "unresolved decisions / all decisions of the resolve run", LABEL, t + "/population",
            [SUMMARY5 + "#/unresolvedRate/" + t],
            "Population rate over every decision of the Phase 5 resolve run (%d of %d). It is NOT the unresolved "
            "rate of the labelled sample (see the scope rows), because the review queue over-samples the "
            "uncertain band." % (u["unresolved"], u["decisions"])))
    for t in TYPES:
        a = llm["appliedInResolveRun"][t]
        measures.append(C.measure(
            "g1.%s.llm_abstention_rate" % t, C.r6(a["abstentionRate"]), "fraction", a["answers"],
            "(abstain + invalid_response) / answers applied in the resolve run", LABEL, t + "/llm_adjudicated",
            [LLM + "#/appliedInResolveRun/" + t],
            "Context for the LLM path. Answers by type: %s." % json.dumps(a["byAnswer"], sort_keys=True)))

    # cross-checks
    fn_rows = list(csv.DictReader(open(repo(FNCSV), encoding="utf-8", newline="")))
    fp_rows = list(csv.DictReader(open(repo(FPCSV), encoding="utf-8", newline="")))
    exp_fn = {}
    for t in TYPES:
        cm = ev["resolutionBefore"][t]["all"]["confusionMatrix"]["match"]
        exp_fn[t] = cm["REJECTED"] + cm["CONFLICT"] + cm["UNRESOLVED"]
    got_fn = {t: sum(1 for r in fn_rows if r["kind"] == t) for t in TYPES}
    cross = {
        "falseNegativeRows": len(fn_rows),
        "falseNegativesFromMatrices": exp_fn,
        "falseNegativeRowsByKind": got_fn,
        "falseNegativesEqual": got_fn == exp_fn and len(fn_rows) == ev["falseNegatives"],
        "falsePositiveRows": len(fp_rows),
        "falsePositivesEqualEvaluationJson": len(fp_rows) == ev["falsePositives"],
        "labelCountsEqualHumanGate": {
            "fileCounts": dict(sorted(lab_counts.items())),
            "humanGateLine": line(gate_lines, 42),
            "matchTotalEqual": lab_counts.get("match") == (
                sum(byts[(t, s)][2]["positives"] for t in TYPES for s in ("all", "exact_group_check"))),
            "nonMatchTotalEqual": lab_counts.get("non-match") == (
                sum(byts[(t, s)][2]["negatives"] for t in TYPES for s in ("all", "exact_group_check"))),
            "unsureEqual": lab_counts.get("unsure") == ev["unsureLeftOut"],
        },
        "scoredPairsEqual289": sum(byts[(t, s)][2]["n"] for t in TYPES for s in ("all", "exact_group_check")) == 289,
    }
    for k in ("falseNegativesEqual", "falsePositivesEqualEvaluationJson", "scoredPairsEqual289"):
        if not cross[k]:
            diffs.append("cross-check failed: " + k)
    for k, v in cross["labelCountsEqualHumanGate"].items():
        if k.endswith("Equal") and not v:
            diffs.append("cross-check failed: labels " + k)

    summary = {
        "group": FOLDER,
        "schema": "phase16-summary@1",
        "label": LABEL,
        "definitions": {
            "hardNegative": HARD_NEG_DEF,
            "precision": "ACCEPTED labelled matches / ACCEPTED pairs (n = accepted pairs).",
            "recall_candidate": "ACCEPTED labelled matches / labelled matches with a decision record (Phase 5 'recall among candidate pairs').",
            "recall_decided": "ACCEPTED labelled matches / labelled matches that are not UNRESOLVED.",
            "f1": "Harmonic mean of precision and recall among candidate pairs; undefined when either is undefined (Phase 5).",
            "coverage": "(labelled pairs - UNRESOLVED) / labelled pairs.",
            "unresolved_rate": "UNRESOLVED labelled pairs / labelled pairs.",
            "exact_group_check": "Labelled pairs with no decision record (cluster-level checks on complete J04 exact groups); kept separate, as in Phase 5.",
        },
        "seed": SEED,
        "bootstrapResamples": RESAMPLES,
        "bootstrapSeedPerScope": "random.Random('<seed>:<entity type>:<scope>')",
        "equalsPhase5": not any("differs from Phase 5" in d for d in diffs),
        "differencesFromPhase5": [d for d in diffs],
        "unsurePairs": unsure,
        "limitsOf289Pairs": limits289,
        "frozenFolderChecks": sums_check,
        "crossChecks": cross,
        "inputsRead": [{"path": p, "sha256": sha(p)} for p in INPUT_PATHS],
        "measures": measures,
        "notRerun": "Nothing in entity resolution is rerun, tuned or changed (A8). Per-pair rows were not read; "
                    "the bootstrap resamples from the confusion-matrix multiset.",
    }
    C.write_json(os.path.join(outd, "summary.json"), summary)
    if diffs:
        sys.stderr.write("g1: differences reported: %s\n" % diffs)


def ptr_only(ptr):
    return "#" + ptr


if __name__ == "__main__":
    main()
