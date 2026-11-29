"""Group 7: reproducibility.

Run: python3 -B experiments/evaluation/g7_reproducibility.py [--out-root DIR]
Writes only <out-root>/7-reproducibility/. Reads the files of inputs/g7.list, plus (g7_masked.py) every file of every group list.

Parts: (1) replay of the bounded pipeline, compared on disk between the 2-core and 4-core B runs
with the run ID, timing, timestamp, path and cluster-ID fields set aside; (2) deployment from the
approved plan (deploy record against plan record); (3) the clean checkout and the regeneration
check, which this script does not compute (status "see validation log").
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import inputcheck  # noqa: E402

LIST = "experiments/evaluation/inputs/g7.list"
PATHS = inputcheck.verify(LIST)  # first action

import argparse  # noqa: E402
import collections  # noqa: E402
import csv  # noqa: E402
import json  # noqa: E402
import re  # noqa: E402

import g6_lib  # noqa: E402  (sanitize only)
import g7_compare as C  # noqa: E402

GROUP_DIR = "7-reproducibility"
OUT_REL = "experiments/results/phase-16/7-reproducibility"
E15 = "docs/agent-runs/phase-15/evidence"
BASE = E15 + "/p15-w2/experiments"
A_EXTRA = BASE + "/exp-b-scale-2core-extra"
B_EXTRA = BASE + "/exp-b-scale-4core-extra"
CITED = B_EXTRA + "/15-determinism-b4-vs-b2.txt"
P14_DEPLOY = "docs/agent-runs/phase-14/evidence/phase-14-close/records/deploy-record.json"
LOG_REL = "docs/agent-runs/phase-16/logs/phase-16-validation.log"
DIFF_CAP = 40  # listed differing leaves per environment file


def write_csv(path, header, rows):
    with open(path, "w", encoding="utf-8", newline="") as f:
        w = csv.writer(f, lineterminator="\n")
        w.writerow(header)
        for r in rows:
            w.writerow(r)


def read(rel):
    with open(os.path.join(inputcheck.repo_root(), rel), encoding="utf-8", errors="replace") as f:
        return f.read()


def kind_for(name_or_rel, in_run_folder):
    if in_run_folder:
        if name_or_rel in ("metrics/pipeline/pipeline-record.json", "run-record.json"):
            return "run-record"
        return "environment"
    nn = name_or_rel[:2]
    if nn in ("06", "08", "09"):
        return "pipeline-output"
    if nn in ("10", "11"):
        return "analysis-note"
    return "environment"


def leaves_of(rel):
    text = read(rel)
    name = os.path.basename(rel)
    if rel.endswith((".json", ".jsonl")):
        try:
            return C.json_leaves(text, rel.endswith(".jsonl")), ("jsonl" if rel.endswith(".jsonl") else "json")
        except ValueError:
            # an empty or non-JSON file (for example a 0-byte policy answer): compared as text lines
            return C.text_leaves(text, name), "text(not valid JSON)"
    return C.text_leaves(text, name), "text"


def find_run_dir(prefix):
    runs = sorted({re.match(r"^(%s/run-[^/]+)/" % re.escape(prefix), p).group(1) for p in PATHS
                   if re.match(r"^%s/run-[^/]+/" % re.escape(prefix), p)})
    return runs[0] if runs else None


def plan_records():
    """name -> (path, dict) for every *.record in the input list."""
    out = {}
    for p in PATHS:
        if p.endswith(".record"):
            d = {}
            for l in read(p).split("\n"):
                if "=" in l:
                    k, _, v = l.partition("=")
                    d[k.strip()] = v.strip()
            if "name" in d:
                out[d["name"]] = (p, d)
    return out


def deploy_check(rel, plans, set_name):
    d = json.loads(read(rel))
    name = d.get("planName", "")
    pr = plans.get(name)
    row = {"set": set_name, "deploy_record": rel, "planName": name, "result": d.get("result", ""),
           "lastStep": d.get("lastStep", ""), "commit_deploy": d.get("commit", ""),
           "approvedPlanSha256": d.get("approvedPlanSha256", ""),
           "deploy_has_clean_tree_field": "yes" if any(("tree" in k.lower() or "clean" in k.lower()) for k in d) else "no"}
    if pr is None:
        row.update({"plan_record": "", "commit_plan": "", "plan_sha256": "", "commit_equal": "no plan record",
                    "sha_equal": "no plan record", "tree_infra_scripts": "", "tree_all": "", "clean_tree": "no plan record"})
    else:
        p, f = pr
        ce = "yes" if d.get("commit", "") == f.get("commit", "") else "NO"
        se = "yes" if d.get("approvedPlanSha256", "") == f.get("plan_sha256", "") else "NO"
        clean = "yes" if (f.get("tree_infra_scripts") == "clean" and f.get("tree_all") == "clean") else "NO"
        row.update({"plan_record": p, "commit_plan": f.get("commit", ""), "plan_sha256": f.get("plan_sha256", ""),
                    "commit_equal": ce, "sha_equal": se, "tree_infra_scripts": f.get("tree_infra_scripts", ""),
                    "tree_all": f.get("tree_all", ""), "clean_tree": clean})
    return row


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out-root", default=os.path.join(inputcheck.repo_root(), "experiments", "results", "phase-16"))
    args = ap.parse_args()
    out = os.path.join(args.out_root, GROUP_DIR)
    os.makedirs(out, exist_ok=True)

    # ------------------------------------------------------------ part 1: replay
    pairs = []  # (pair_id, kind, rel_a, rel_b)
    names_a = {os.path.basename(p): p for p in PATHS if os.path.dirname(p) == A_EXTRA}
    names_b = {os.path.basename(p): p for p in PATHS if os.path.dirname(p) == B_EXTRA}
    by_nn_a = {n[:2]: n for n in names_a}
    by_nn_b = {n[:2]: n for n in names_b}
    no_counterpart = []
    for nn in sorted(set(by_nn_a) | set(by_nn_b)):
        if nn in by_nn_a and nn in by_nn_b:
            pairs.append(("extra/" + nn, kind_for(by_nn_a[nn], False), names_a[by_nn_a[nn]], names_b[by_nn_b[nn]]))
        else:
            n = by_nn_a.get(nn) or by_nn_b.get(nn)
            no_counterpart.append((n, "2core-extra" if nn in by_nn_a else "4core-extra"))
    ra = find_run_dir(BASE + "/exp-b-scale-2core")
    rb = find_run_dir(BASE + "/exp-b-scale-4core")
    rel_a = {p[len(ra) + 1:]: p for p in PATHS if p.startswith(ra + "/")}
    rel_b = {p[len(rb) + 1:]: p for p in PATHS if p.startswith(rb + "/")}
    for r in sorted(set(rel_a) & set(rel_b)):
        pairs.append(("run/" + r, kind_for(r, True), rel_a[r], rel_b[r]))
    for r in sorted(set(rel_a) ^ set(rel_b)):
        no_counterpart.append((rel_a.get(r) or rel_b.get(r), "run folder one side only"))
    pairs.sort(key=lambda t: t[0])

    file_rows = []
    diff_rows = []
    aside_total = collections.Counter()
    kind_tot = collections.defaultdict(collections.Counter)
    for pid, kind, pa, pb in pairs:
        la, fmt = leaves_of(pa)
        lb, _ = leaves_of(pb)
        st, diffs, aside = C.compare_leaves(la, lb)
        cap = len(diffs) if kind in ("pipeline-output", "run-record") else DIFF_CAP
        for (k, a, b, how) in diffs[:cap]:
            diff_rows.append([pid, kind, how, g6_lib.sanitize(k, 120), g6_lib.sanitize(a, 100), g6_lib.sanitize(b, 100)])
        for (path, rule), n in aside.items():
            aside_total[(kind, pid, path, rule)] += n
        file_rows.append([pid, kind, fmt, st["total"], st["equal_raw"], st["equal_normalized"], st["set_aside"],
                          st["differ"], st["only_in_one"], st["raw_unequal"], min(cap, len(diffs)),
                          "yes" if len(diffs) > cap else "no", pa, pb])
        for k in ("total", "equal_raw", "equal_normalized", "set_aside", "differ", "only_in_one", "raw_unequal"):
            kind_tot[kind][k] += st[k]
        kind_tot[kind]["files"] += 1
        if st["differ"] or st["only_in_one"]:
            kind_tot[kind]["files_differing"] += 1
    write_csv(os.path.join(out, "replay-files.csv"),
              ["pair", "kind", "format", "leaves_union", "equal_raw", "equal_after_normalization", "set_aside",
               "differ", "only_in_one_side", "raw_unequal", "differences_listed", "list_truncated", "file_2core", "file_4core"],
              file_rows)
    write_csv(os.path.join(out, "replay-differences.csv"),
              ["pair", "kind", "how", "leaf", "value_2core", "value_4core"], sorted(diff_rows, key=lambda r: (r[0], r[3])))
    write_csv(os.path.join(out, "replay-setaside.csv"),
              ["kind", "pair", "field", "rule", "leaves_set_aside"],
              [[k, p, f, r, n] for (k, p, f, r), n in sorted(aside_total.items())])
    write_csv(os.path.join(out, "replay-setaside-rules.csv"), ["rule", "definition"], [[k, v] for k, v in C.RULES.items()])
    write_csv(os.path.join(out, "replay-no-counterpart.csv"), ["file", "side"], sorted(no_counterpart))

    # the Phase 15 check: cite its method and result
    ctext = read(CITED).split("\n")
    cited = {"file": CITED, "lines": []}
    parsed = {}
    for i, l in enumerate(ctext, 1):
        keep = (l.startswith("Method:") or l.startswith("Export report:") or l.startswith("Differing leaves")
                or l.startswith("OVERALL") or "identical in file order" in l or l.startswith("Second check"))
        if keep:
            cited["lines"].append({"line": i, "text": g6_lib.sanitize(l, 400)})
        m = re.match(r"Export report: (\d+) leaf values \(B-4core\), (\d+) \(B-2core\); differing leaves: (\d+)", l)
        if m:
            parsed.update({"leaves_b4": int(m.group(1)), "leaves_b2": int(m.group(2)), "differing_leaves": int(m.group(3)), "line": i})
        m = re.match(r"Differing leaves excluding run-ID/path/time-like names: (\d+)", l)
        if m:
            parsed["differing_excluding_runid_time"] = int(m.group(1))
        if l.startswith("OVERALL"):
            parsed["overall_line"] = i
            parsed["overall_text"] = l.strip()
    unit_files = []
    for i, l in enumerate(ctext, 1):
        m = re.match(r"([a-z-]+\.jsonl): lines B4 (\d+) B2 (\d+) equal (True|False)", l)
        if m:
            unit_files.append({"file": m.group(1), "lines_b4": int(m.group(2)), "lines_b2": int(m.group(3)), "line": i})
    cited["parsed"] = parsed
    cited["unit_files"] = unit_files
    cited["note"] = ("The five semantic-unit JSONL files are not on disk in the archive; their equality after dropping the top-level runId "
                     "is cited from this Phase 15 check (method in the Method: line), not recomputed")
    row08 = next((r for r in file_rows if r[0] == "extra/08"), None)
    ours = {"leaves_union": row08[3] if row08 else None, "raw_unequal": row08[9] if row08 else None,
            "differ_after_set_aside": row08[7] if row08 else None, "set_aside": row08[6] if row08 else None}
    cited["compare_08_export_report"] = {
        "ours": ours,
        "equals_earlier_figure": bool(row08 and parsed and ours["leaves_union"] == parsed.get("leaves_b4")
                                      and ours["raw_unequal"] == parsed.get("differing_leaves")),
        "earlier_source": "%s:%s" % (CITED, parsed.get("line"))}
    with open(os.path.join(out, "replay-cited-check.json"), "w", encoding="utf-8", newline="\n") as f:
        json.dump(cited, f, indent=2, sort_keys=True, ensure_ascii=False)
        f.write("\n")

    # ------------------------------------------------------------ part 2: deployment from the approved plan
    plans = plan_records()
    dep = []
    dep.append(deploy_check(P14_DEPLOY, plans, "primary (Phase 14 deploy)"))
    support = [p for p in PATHS if os.path.basename(p).startswith("deploy-record") and p.endswith(".json") and p != P14_DEPLOY]
    for p in sorted(support):
        dep.append(deploy_check(p, plans, "supporting (Phase 15 deploys)"))
    cols = ["set", "deploy_record", "planName", "result", "lastStep", "commit_deploy", "commit_plan", "commit_equal",
            "approvedPlanSha256", "plan_sha256", "sha_equal", "tree_infra_scripts", "tree_all", "clean_tree",
            "deploy_has_clean_tree_field", "plan_record"]
    write_csv(os.path.join(out, "deploy-checks.csv"), cols + ["label"], [[r[c] for c in cols] + ["aws"] for r in dep])

    import g7_masked as MV  # local import: keeps the line numbers cited in g7_masked.py's join inventory
    mv = MV.run(out)
    # ------------------------------------------------------------ summary
    measures = []

    def m(mid, value, unit, n, method, note, sources, label, status=None, interval=None, scope=None):
        d = {"id": mid, "value": value, "unit": unit, "n": n, "interval": interval, "method": method,
             "label": label, "scope": scope or "Phase 15 B runs (2 and 4 core nodes) / Phase 14 and 15 deploys",
             "sources": sources, "note": note}
        if status:
            d["status"] = status
        measures.append(d)

    po = kind_tot["pipeline-output"]
    m("g7.replay.pipeline_output_leaves_differ", po["differ"] + po["only_in_one"], "leaves", po["total"],
      "leaf-by-leaf comparison of 06, 08 and 09 of the two B runs, with run ID, timing, timestamp, path and cluster-ID fields set aside "
      "(rules in replay-setaside-rules.csv, fields in replay-setaside.csv)",
      "equal raw %d, equal after normalisation %d, set aside %d, differ %d, only on one side %d. Files that differ are in replay-files.csv. "
      "A6 resource scaling run on the same input, jar and configuration" % (po["equal_raw"], po["equal_normalized"], po["set_aside"], po["differ"], po["only_in_one"]),
      [OUT_REL + "/replay-files.csv", OUT_REL + "/replay-differences.csv", OUT_REL + "/replay-setaside.csv"], "aws")
    if row08:
        m("g7.replay.08_export_report_leaves_differ", row08[7] + row08[8], "leaves", row08[3],
          "same comparison for 08-export-report.json only",
          "raw unequal %d (the run ID plus the timingsMillis leaves), all set aside; the earlier Phase 15 figure is %s (differing leaves %s of %s) -> %s"
          % (row08[9], CITED + ":" + str(parsed.get("line")), parsed.get("differing_leaves"), parsed.get("leaves_b4"),
             "equal" if cited["compare_08_export_report"]["equals_earlier_figure"] else "NOT equal"),
          [OUT_REL + "/replay-files.csv", OUT_REL + "/replay-cited-check.json", CITED + ":" + str(parsed.get("line"))], "aws")
    row06 = next((r for r in file_rows if r[0] == "extra/06"), None)
    if row06:
        m("g7.replay.06_s3_prefix_leaves_differ", row06[7] + row06[8], "leaves", row06[3],
          "06-s3-prefix-sizes.txt read as prefix/objects and prefix/bytes leaves",
          "object counts and byte sizes of the S3 prefixes of the two runs; differing prefixes are listed in replay-differences.csv. "
          "The cause is not stated in the files and is not inferred here", [OUT_REL + "/replay-differences.csv"], "aws")
    m("g7.replay.pipeline_output_files_differing", po["files_differing"], "files", po["files"],
      "pipeline-output files (06, 08, 09) with at least one differing leaf after set-aside",
      "units files (the five semantic-unit JSONL) are not on disk: cited from the Phase 15 check %s, overall result: %s" % (CITED, parsed.get("overall_text")),
      [OUT_REL + "/replay-files.csv", OUT_REL + "/replay-cited-check.json"], "aws")
    rr = kind_tot["run-record"]
    m("g7.replay.run_record_leaves_differ", rr["differ"] + rr["only_in_one"], "leaves", rr["total"],
      "pipeline-record.json and run-record.json of the two run folders",
      "these differ by design in the experiment ID, manifest, cluster size and limits; listed in replay-differences.csv",
      [OUT_REL + "/replay-differences.csv"], "aws")
    en = kind_tot["environment"]
    m("g7.replay.environment_leaves_differ", en["differ"] + en["only_in_one"], "leaves", en["total"],
      "cluster, step, CloudWatch, cost and sampling files of the two runs",
      "expected to differ (cluster size is the experiment's variable); the first %d per file are listed" % DIFF_CAP,
      [OUT_REL + "/replay-files.csv"], "aws")
    prim = dep[0]
    m("g7.deploy.phase14_plan_sha_match", 1 if prim["sha_equal"] == "yes" else 0, "boolean", 1,
      "deploy record approvedPlanSha256 against the plan record plan_sha256 (plan %s)" % prim["planName"],
      "commit equal: %s; plan record tree fields: infra_scripts=%s all=%s; the deploy record has no clean-tree field (deploy_has_clean_tree_field=%s)"
      % (prim["commit_equal"], prim["tree_infra_scripts"], prim["tree_all"], prim["deploy_has_clean_tree_field"]),
      [OUT_REL + "/deploy-checks.csv", P14_DEPLOY, prim["plan_record"]], "aws")
    sup = dep[1:]
    m("g7.deploy.phase15_plan_sha_match", sum(1 for r in sup if r["sha_equal"] == "yes"), "deploys", len(sup),
      "same check for each Phase 15 deploy record",
      "commit equal %d of %d; clean tree per plan record %d of %d; deploys whose result is not PASS: %s"
      % (sum(1 for r in sup if r["commit_equal"] == "yes"), len(sup), sum(1 for r in sup if r["clean_tree"] == "yes"), len(sup),
         ", ".join(sorted("%s=%s" % (r["planName"], r["result"]) for r in sup if r["result"] != "PASS")) or "none"),
      [OUT_REL + "/deploy-checks.csv"], "aws")
    msrc = [OUT_REL + "/masked-values.csv", OUT_REL + "/masked-values-hex.csv", OUT_REL + "/masked-joins.csv", "experiments/results/phase-16/INPUTS.sha256"]
    mscope = "every file of every group list (%d files, %d lists verified), mask tokens of the Phase 15 archiving: <account-id>, <registry>, <bucket:NAME> (decision H-16)" % (mv["files_scanned"], mv["lists_verified"])
    m("g7.masked.occurrences", sum(mv["by_context"].values()), "token occurrences", mv["files_with_token"],
      "count of mask tokens in all inputs, by context (hex-adjacent: a hex digit directly before or after the token; account-context: in an ARN, an ECR host or a field named account or owner; other)",
      "by context %s; by token %s; files holding a token: %d of %d. Per file: masked-values.csv" % (
          json.dumps(mv["by_context"], sort_keys=True), json.dumps(mv["by_token"], sort_keys=True), mv["files_with_token"], mv["files_scanned"]),
      msrc[:1], "local", scope=mscope)
    m("g7.masked.hex_adjacent_occurrences", mv["hex_adjacent"], "occurrences", len(mv["hex_files"]),
      "mask tokens with a hex digit directly before or after them: the mask broke a hash or a hex ID",
      "files: %s. One row per occurrence: masked-values-hex.csv" % ", ".join(mv["hex_files"]), msrc[1:2], "local", scope=mscope)
    m("g7.masked.joins_inventoried", mv["joins"], "joins", mv["joins"],
      "MANUAL inventory of the joins in g1_*.py to g7_*.py and their helpers (read from the code); not a computed list",
      "outcomes: %s. Within-file grouping and de-duplication, and citations of lines found by a text search, are not joins. Per join: masked-joins.csv" % json.dumps(mv["outcomes"], sort_keys=True),
      msrc[2:3], "local", scope=mscope)
    m("g7.masked.joins_exposed", mv["joins_exposed"], "joins", mv["joins"],
      "inventoried joins with a mask token in at least one input file of either side (computed from the data)",
      "exposed means a token is in an input, not that a key is masked", msrc[2:3], "local", scope=mscope)
    m("g7.masked.joins_affected", mv["joins_affected"], "joins", mv["joins"],
      "inventoried joins with at least one key value that holds a mask token (key values extracted from the data)",
      "affected: %s" % "; ".join("%s (group %s, %s:%s, %d masked key values) -> %s" % tuple(a) for a in mv["affected"]) if mv["affected"] else "none",
      msrc[2:3], "local", scope=mscope)
    m("g7.masked.affected_keys_resolved_uniquely", mv["keys_resolved_uniquely"], "masked key values", mv["keys_resolved_total"],
      "masked key values of the affected joins that match exactly one full value on the other side of the join, with the mask token read as 12 unknown characters",
      "%d of %d. One row per masked key value: masked-key-resolution.csv (decision D-W1E-2)" % (mv["keys_resolved_uniquely"], mv["keys_resolved_total"]),
      [OUT_REL + "/masked-key-resolution.csv"], "local", scope=mscope)
    m("g7.masked.only_w1a_affected", mv["only_w1a_affected"], "boolean", mv["joins"],
      "true when the only affected join is group 3's question-11 link (g3-02, found by W1-A)",
      "false means at least one other join has a masked key; see joins_affected and masked-joins.csv", msrc[2:3], "local", scope=mscope)
    m("g7.clean_checkout_build", None, "n/a", None, "not computed by this script",
      "see validation log: %s (the Wave 1b sbt clean check summary)" % LOG_REL, [LOG_REL], "local", status="see validation log")
    m("g7.regenerate_tables_and_plots", None, "n/a", None, "not computed by this script",
      "see validation log: %s (the regeneration check runs after the freeze, Y8)" % LOG_REL, [LOG_REL], "local", status="see validation log")
    measures.sort(key=lambda d: d["id"])
    with open(os.path.join(out, "summary.json"), "w", encoding="utf-8", newline="\n") as f:
        json.dump({"group": "7-reproducibility", "measures": measures,
                   "set_aside_rules": dict(C.RULES)}, f, indent=2, sort_keys=True, ensure_ascii=False)
        f.write("\n")
    print("g7: %d file pairs compared, %d deploy records checked -> %s" % (len(pairs), len(dep), GROUP_DIR))
    return 0


if __name__ == "__main__":
    sys.exit(main())
