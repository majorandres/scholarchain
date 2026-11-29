#!/usr/bin/env python3
"""Group 3, retrieval (Y6, H-3, H-10). Experiment E, 2 repeats, T questions only (question_index 8 to 15).

Usage: python3 -B experiments/evaluation/g3_retrieval.py [--out-root DIR]
Writes only <out-root>/3-retrieval/.
"""
import argparse
import csv
import datetime
import hashlib
import json
import os
import re
import sys
from collections import Counter

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import inputcheck  # noqa: E402

LIST = "experiments/evaluation/inputs/g3.list"
INPUT_PATHS = inputcheck.verify(LIST)  # first action

import g1_common as C  # noqa: E402
import g1_stats as S  # noqa: E402

FOLDER = "3-retrieval"
QFILE = "load-tests/questions-e.txt"
E_ID = "run-20261127T192158Z-69d41a627267"
RUN = "docs/agent-runs/phase-15/evidence/p15-w2/experiments/exp-e-retrieval-modes-2rep/" + E_ID + "/"
EX = "docs/agent-runs/phase-15/evidence/p15-w2/experiments/exp-e-retrieval-modes-2rep-extra/"
AUDIT = EX + "05-audit-scan-masked.json"
T06B = EX + "06b-T-entities.json"
PERQ = EX + "02-per-question.tsv"
SBTLOG = "docs/agent-runs/phase-15/evidence/p15-demo/experiments/block-a/07-sbt-check.log"
RAG = "modules/rag/src/main/scala/org/scholarchain/rag/"
SEM_STAGE = RAG + "SemanticStage.scala"
SEM_CTX = RAG + "SemanticContext.scala"
AUDIT_SCALA = RAG + "Audit.scala"
RUNTIME = RAG + "Runtime.scala"
SERVICE_REC = "modules/core/src/main/scala/org/scholarchain/core/ServiceRecords.scala"
DEFAULTS = "modules/core/src/main/resources/scholarchain-defaults.conf"
COLLECTION_REPORT = "docs/agent-runs/phase-15/agent-report-experiment-engineer-exp-e2rep-collection.md"
LABEL = "aws"
MODES = ["fused", "graph", "vector"]
SEM_MODES = ["fused", "vector"]
KS = [1, 3, 5, 10]
REPEATS = [0, 1]
T_FIRST, T_LAST = 8, 15
ANSI = re.compile(r"\x1b\[[0-9;]*m")
SCOPE = "aws/E 2-repeat T questions (question_index 8-15), run " + E_ID
TS_FMT = "%Y-%m-%dT%H:%M:%S.%fZ"


def repo(p):
    return os.path.join(inputcheck.repo_root(), p)


def read_lines(p):
    with open(repo(p), encoding="utf-8") as f:
        return f.read().split("\n")


def find_lines(path, needle):
    return [i + 1 for i, t in enumerate(read_lines(path)) if needle in t]


def ts(s):
    return datetime.datetime.strptime(s, TS_FMT)


def secs(a, b):
    return (a - b).total_seconds()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out-root", default=None)
    args = ap.parse_args()
    out_root = C.resolve_out_root(args.out_root, inputcheck.repo_root())
    outd = C.group_dir(out_root, FOLDER)
    sums = inputcheck.read_sums(inputcheck.inputs_sums_path())

    # ---------------------------------------------------------------- questions and labels
    qlines = read_lines(QFILE)
    questions = [l for l in qlines if l.strip() and not l.startswith("#")]
    assert len(questions) == 16
    qsha = {hashlib.sha256(q.encode("utf-8")).hexdigest(): i for i, q in enumerate(questions)}
    targets = {}
    tpat = re.compile(r"^#\s+T(\d)\s+(researcher-profile:\S+)\s*$")
    for i, l in enumerate(qlines):
        m = tpat.match(l)
        if m:
            targets[T_FIRST + int(m.group(1))] = (m.group(2), i + 1)
    assert sorted(targets) == list(range(T_FIRST, T_LAST + 1)), targets

    def target_id(key):
        return key[len("researcher-profile:"):-len(":all")]

    # ---------------------------------------------------------------- the E requests (primary raw files)
    rec = json.load(open(repo(RUN + "run-record.json"), encoding="utf-8"))
    requests = []
    for mode in MODES:
        meta = json.load(open(repo(RUN + "metrics/load-%s/run-meta.json" % mode), encoding="utf-8"))
        assert meta["retrievalMode"] == mode and meta["requestsRecorded"] == 32
        for w in (0, 1):
            with open(repo(RUN + "metrics/load-%s/requests-w%d.tsv" % (mode, w)), encoding="utf-8", newline="") as f:
                for r in csv.DictReader(f, delimiter="\t"):
                    r["mode"] = mode
                    r["start_dt"] = ts(r["start_utc"])
                    r["qidx"] = int(r["question_index"])
                    r["total"] = float(r["time_total_s"])
                    r["seq"] = int(r["seq"])
                    r["worker"] = int(r["worker"])
                    assert r["retrieval_mode"] == mode
                    requests.append(r)
    # repeat = rank of the start time among the two requests of (mode, question)
    byq = {}
    for r in requests:
        byq.setdefault((r["mode"], r["qidx"]), []).append(r)
    repeat_seq_agree = True
    for k, lst in byq.items():
        lst.sort(key=lambda r: (float(r["start_epoch_s"]), r["worker"], r["seq"]))
        assert len(lst) == 2, k
        for i, r in enumerate(lst):
            r["repeat"] = i
            if r["seq"] // 8 != i:
                repeat_seq_agree = False
    t_requests = [r for r in requests if T_FIRST <= r["qidx"] <= T_LAST]
    assert len(t_requests) == 48
    non200 = [r for r in t_requests if r["http_status"] != "200"]
    http_all_200 = not non200

    # ---------------------------------------------------------------- the audit bundles
    audit = json.load(open(repo(AUDIT), encoding="utf-8"))
    bundles = []
    masked_hash_matches = []

    def qidx_of(sha):
        """Index of the question whose sha256 equals `sha`. The Phase 15 masking replaced any 12-digit decimal
        run, also inside a hex hash, by <account-id>; such a hash matches with that part as a 12-character wildcard."""
        if sha in qsha:
            return qsha[sha]
        if "<account-id>" in sha:
            rx = re.compile(".{12}".join(re.escape(p) for p in sha.split("<account-id>")))
            hit = [i for h, i in qsha.items() if rx.fullmatch(h)]
            if len(hit) == 1:
                masked_hash_matches.append(hit[0])
                return hit[0]
        return None

    for it in audit["Items"]:
        b = json.loads(it["bundle_json"]["S"])
        b["_created"] = ts(b["createdAt"])
        b["_mode"] = b.get("retrievalMode", "fused")  # Audit.scala: the default mode (fused) is omitted
        b["_qidx"] = qidx_of(b["questionSha256"])
        bundles.append(b)
    run_start = ts(rec["startedUtc"].replace("Z", ".000Z"))
    run_end = ts(rec["endedUtc"].replace("Z", ".000Z")) + datetime.timedelta(seconds=30)
    in_window = [b for b in bundles if run_start <= b["_created"] <= run_end]
    bkeyed = {}
    for b in in_window:
        bkeyed.setdefault((b["_mode"], b["_qidx"]), []).append(b)

    link = []
    used = set()
    link_problems = []
    for r in sorted(t_requests, key=lambda r: (r["mode"], r["qidx"], r["repeat"])):
        cands = [b for b in bkeyed.get((r["mode"], r["qidx"]), [])
                 if -2.0 <= secs(b["_created"], r["start_dt"]) <= r["total"] + 10.0]
        if len(cands) != 1:
            link_problems.append((r["mode"], r["qidx"], r["repeat"], len(cands)))
            link.append((r, None))
            continue
        b = cands[0]
        if b["queryId"] in used:
            link_problems.append((r["mode"], r["qidx"], r["repeat"], "audit row used twice"))
        used.add(b["queryId"])
        link.append((r, b))
    n_linked = sum(1 for _, b in link if b is not None)
    other_in_window = [b for b in in_window if b["queryId"] not in used]
    graph_runs = sorted({b["run"]["runId"] for _, b in link if b is not None})

    # ---------------------------------------------------------------- 06b cross-check
    t06b = json.load(open(repo(T06B), encoding="utf-8"))
    d06 = {(e["qidx"], e["mode"], e["repeat"]): e for e in t06b}
    cross_rows = []
    cross_diff = 0
    for r, b in link:
        k = (r["qidx"], r["mode"], r["repeat"])
        e = d06.get(k)
        keys = [x["key"] for x in b["semantic"]["entries"]] if b else None
        abst = b.get("abstention") if b else None
        checks = {
            "resolvedResearcherIds": e is not None and b is not None and e["resolvedResearcherIds"] == b["resolvedResearcherIds"],
            "answerStatus": e is not None and b is not None and e["answerStatus"] == b.get("answerStatus"),
            "abstention": e is not None and b is not None and (e["abstention"] is None) == (abst is None),
            "semanticKeys_equal_first_5": e is not None and b is not None and e["semanticKeys"] == keys[:5],
        }
        diff = [n for n, ok in checks.items() if not ok]
        cross_diff += len(diff)
        cross_rows.append([r["mode"], r["qidx"], r["repeat"], "yes" if e is not None else "no",
                           ";".join(diff) if diff else "", len(e["semanticKeys"]) if e else "", len(keys) if keys is not None else ""])
    c06_rows_ok = len(d06) == 48

    # per-question TSV (derived) agrees with the primary request files on HTTP status
    perq_diff = 0
    with open(repo(PERQ), encoding="utf-8", newline="") as f:
        for row in csv.DictReader(f, delimiter="\t"):
            if int(row["qidx"]) < T_FIRST:
                continue
            m = [r for r in t_requests if r["mode"] == row["mode"] and r["qidx"] == int(row["qidx"]) and r["repeat"] == int(row["repeat"])]
            if len(m) != 1 or m[0]["http_status"] != row["http"] or m[0]["answer_status"] != row["answer_status"]:
                perq_diff += 1

    # ---------------------------------------------------------------- rank order evidence
    mono_ok = 0
    mono_n = 0
    tie_break_ok = True
    entry_counts = {m: Counter() for m in MODES}
    doc_types = {m: Counter() for m in MODES}
    max_entries = 0
    for _, b in link:
        if b is None:
            continue
        ent = b["semantic"]["entries"]
        entry_counts[b["_mode"]][len(ent)] += 1
        max_entries = max(max_entries, len(ent))
        for e in ent:
            doc_types[b["_mode"]][e["documentType"]] += 1
        sc = [e["score"] for e in ent]
        if len(sc) > 1:
            mono_n += 1
            if all(sc[i] >= sc[i + 1] for i in range(len(sc) - 1)):
                mono_ok += 1
            for i in range(len(ent) - 1):
                if sc[i] == sc[i + 1] and ent[i]["key"] > ent[i + 1]["key"]:
                    tie_break_ok = False

    # ---------------------------------------------------------------- ranks
    ranked = []
    rank = {}
    found = {}
    for r, b in link:
        qk = (r["mode"], r["qidx"], r["repeat"])
        tkey, tline = targets[r["qidx"]]
        keys = [x["key"] for x in b["semantic"]["entries"]] if b else []
        rk = (keys.index(tkey) + 1) if tkey in keys else None
        rank[qk] = rk
        fnd = b is not None and target_id(tkey) in b["resolvedResearcherIds"]
        found[qk] = fnd
        ranked.append([r["mode"], r["qidx"], r["repeat"], tkey, b["queryId"][-12:] if b else "", len(keys),
                       rk if rk is not None else "", "yes" if fnd else "no", b.get("answerStatus") if b else "",
                       r["http_status"], ";".join(keys)])
    C.write_csv(os.path.join(outd, "ranked-results.csv"),
                ["mode", "question_index", "repeat", "target_vector_key", "query_id_tail", "semantic_entries_returned",
                 "rank_of_target", "target_in_resolvedResearcherIds", "answer_status", "http_status", "returned_keys_in_rank_order"],
                sorted(ranked, key=lambda x: (x[0], x[1], x[2])))
    C.write_csv(os.path.join(outd, "link-check.csv"),
                ["mode", "question_index", "repeat", "http_status", "request_start_utc", "bundle_created_utc", "delta_ms",
                 "question_sha256_matches_index", "answer_status"],
                [[r["mode"], r["qidx"], r["repeat"], r["http_status"], r["start_utc"],
                  b["createdAt"] if b else "", int(round(secs(b["_created"], r["start_dt"]) * 1000)) if b else "",
                  "yes" if b and b["_qidx"] == r["qidx"] else "no", b.get("answerStatus") if b else ""]
                 for r, b in link])
    C.write_csv(os.path.join(outd, "crosscheck-06b-T-entities.csv"),
                ["mode", "question_index", "repeat", "row_in_06b", "differing_fields", "keys_in_06b", "keys_in_audit"],
                sorted(cross_rows, key=lambda x: (x[0], x[1], x[2])))
    C.write_csv(os.path.join(outd, "entries-returned.csv"),
                ["mode", "entries_returned", "bundles"],
                [[m, n, c] for m in MODES for n, c in sorted(entry_counts[m].items())])
    C.write_csv(os.path.join(outd, "entries-by-document-type.csv"),
                ["mode", "document_type", "entries"],
                [[m, dt, c] for m in MODES for dt, c in sorted(doc_types[m].items())])

    # ---------------------------------------------------------------- recall and MRR
    qs = list(range(T_FIRST, T_LAST + 1))
    rec_vals = {}
    mrr_vals = {}
    rows_rk = []
    for m in SEM_MODES:
        for rp in REPEATS:
            for K in KS:
                hits = sum(1 for q in qs if rank[(m, q, rp)] is not None and rank[(m, q, rp)] <= K)
                lo, hi = S.wilson(hits, len(qs))
                rec_vals[(m, rp, K)] = (hits, hits / len(qs), lo, hi)
                rows_rk.append([m, rp, "recall@%d" % K, hits, len(qs), C.f6(hits / len(qs)), C.f6(lo), C.f6(hi)])
            mr = sum((1.0 / rank[(m, q, rp)]) if rank[(m, q, rp)] is not None else 0.0 for q in qs) / len(qs)
            mrr_vals[(m, rp)] = mr
            rows_rk.append([m, rp, "MRR", "", len(qs), C.f6(mr), "", ""])
    C.write_csv(os.path.join(outd, "recall-mrr-by-mode-repeat.csv"),
                ["mode", "repeat", "measure", "hits", "questions", "value", "wilson_lo", "wilson_hi"], rows_rk)
    # the data behind the plot: mean over the two repeats, with both repeat values
    plot_rows = []
    for m in SEM_MODES:
        for K in KS:
            v0 = rec_vals[(m, 0, K)][1]
            v1 = rec_vals[(m, 1, K)][1]
            plot_rows.append([m, K, C.f6(v0), C.f6(v1), C.f6((v0 + v1) / 2), C.f6(min(v0, v1)), C.f6(max(v0, v1))])
    C.write_csv(os.path.join(outd, "recall-at-k.csv"),
                ["mode", "K", "recall_repeat0", "recall_repeat1", "recall_mean", "recall_min", "recall_max"], plot_rows)
    plt = C.setup_matplotlib()
    fig, ax = plt.subplots(figsize=(7.5, 4.4))
    width = 0.36
    for j, (m, color) in enumerate([("fused", "#3b6ea5"), ("vector", "#c0504d")]):
        xs = [i + (j - 0.5) * width for i in range(len(KS))]
        means = [(rec_vals[(m, 0, K)][1] + rec_vals[(m, 1, K)][1]) / 2 for K in KS]
        ax.bar(xs, means, width=width, color=color, alpha=0.75, label="%s (mean of 2 repeats)" % m)
        for rp, mk in ((0, "o"), (1, "s")):
            ax.plot(xs, [rec_vals[(m, rp, K)][1] for K in KS], mk, color="black", ms=4,
                    label="repeat %d" % rp if j == 0 else None)
    ax.set_xticks(range(len(KS)))
    ax.set_xticklabels(["recall@%d" % K for K in KS])
    ax.set_ylim(0, 1.1)
    ax.set_ylabel("fraction of the 8 T questions with the target in the top K")
    ax.set_title("Experiment E, T questions (AWS): recall@K, fused and vector (graph mode returns no entries)", fontsize=8)
    ax.legend(fontsize=7, loc="lower right")
    fig.tight_layout()
    C.save_png(plt, fig, os.path.join(outd, "recall-at-k.png"))

    # graph-only: found-target rate (separate, labelled figure)
    ft_rows = []
    ft_vals = {}
    for m in MODES:
        per = []
        for rp in REPEATS:
            h = sum(1 for q in qs if found[(m, q, rp)])
            per.append(h)
            ft_rows.append([m, rp, h, len(qs), C.f6(h / len(qs))])
        tot = sum(per)
        lo, hi = S.wilson(tot, 2 * len(qs))
        ft_vals[m] = (per, tot, lo, hi)
        ft_rows.append([m, "pooled", tot, 2 * len(qs), C.f6(tot / (2 * len(qs)))])
    C.write_csv(os.path.join(outd, "found-target-rate.csv"), ["mode", "repeat", "found", "questions", "rate"], ft_rows)

    # ---------------------------------------------------------------- code citations
    cite = {
        "cap_take": find_lines(SEM_STAGE, ".take(limits.maxCandidates * 2)"),
        "rank_sort": find_lines(SEM_STAGE, "sortBy(h => (h.distance, h.key))"),
        "per_index_query": find_lines(SEM_STAGE, "v.query(ix, q, limits.maxCandidates, filter)"),
        "ctx_rank": find_lines(SEM_CTX, "hits.zipWithIndex"),
        "ctx_omit": find_lines(SEM_CTX, "else omitted += 1"),
        "audit_entries": find_lines(AUDIT_SCALA, "in.semanticEntries.map(h =>"),
        "audit_mode_default_omitted": find_lines(AUDIT_SCALA, "in.retrievalMode == RetrievalMode.Default"),
        "mode_vector_no_graph": find_lines(RUNTIME, "if (mode == RetrievalMode.Vector) Nil"),
        "mode_graph_no_semantic": find_lines(RUNTIME, "if (mode == RetrievalMode.Graph)"),
        "mode_default": find_lines(SERVICE_REC, "val Default: RetrievalMode = Fused"),
        "maxCandidates": find_lines(DEFAULTS, "maxCandidates = 5"),
        "maxChars": find_lines(DEFAULTS, "semanticContext { maxChars = 12000 }"),
    }
    for k, v in cite.items():
        assert v, "code line not found: " + k

    def cl(path, key):
        return "%s:%d" % (path, cite[key][0])

    # fixture figure (cited)
    log = read_lines(SBTLOG)
    fx = {}
    for ln_no in (2019, 2020):
        t = ANSI.sub("", log[ln_no - 1]).strip()
        fx[ln_no] = t
    assert "recall@1: 90.0% (9/10)" in fx[2019] and "recall@3: 100.0% (10/10)" in fx[2020], fx

    # ---------------------------------------------------------------- measures
    ms = []
    srcs_rank = [AUDIT + "#/Items/*/bundle_json/semantic/entries", T06B,
                 "experiments/results/phase-16/3-retrieval/ranked-results.csv"]

    def add(mid, val, unit, n, method, scope, sources, note, interval=None, status=None, label=LABEL):
        ms.append(C.measure("g3." + mid, C.r6(val) if isinstance(val, float) else val, unit, n, method, label, scope,
                            sources, note, interval, status))

    for m in SEM_MODES:
        for K in KS:
            for rp in REPEATS:
                hits, v, lo, hi = rec_vals[(m, rp, K)]
                add("recall_at_%d.%s.repeat%d" % (K, m, rp), v, "fraction", len(qs),
                    "targets in the first %d returned entries / 8 T questions; Wilson 95 %% (n = 8, small)" % K,
                    SCOPE + ", mode " + m + ", repeat %d" % rp, srcs_rank,
                    "Hits %d of 8. Target = the T0..T7 vector key in the header of load-tests/questions-e.txt (lines %s)." % (
                        hits, ",".join(str(targets[q][1]) for q in qs)),
                    {"level": 0.95, "method": "wilson-score", "lo": C.r6(lo), "hi": C.r6(hi)})
            v0, v1 = rec_vals[(m, 0, K)][1], rec_vals[(m, 1, K)][1]
            extra = ""
            if K == 10:
                extra = (" recall@10 is measurable because the audit lists up to %d entries (cap 2 x maxCandidates = 10, %s; "
                         "maxCandidates = 5, %s). Entries returned per bundle in this run: %s. The derived 06b-T-entities.json "
                         "keeps only the first 5 keys, so it cannot give recall@10; the raw audit scan can." % (
                             max_entries, cl(SEM_STAGE, "cap_take"), cl(DEFAULTS, "maxCandidates"),
                             json.dumps({m2: dict(sorted(entry_counts[m2].items())) for m2 in SEM_MODES})))
            add("recall_at_%d.%s.mean" % (K, m), (v0 + v1) / 2, "fraction", 2 * len(qs),
                "mean of the two repeats; variability = the two repeat values", SCOPE + ", mode " + m, srcs_rank,
                "Repeat 0 = %.4f, repeat 1 = %.4f (range %.4f to %.4f). 8 questions per repeat; the repeats are the same "
                "questions asked twice, so they show model/run variability, not a sample of new questions.%s" % (
                    v0, v1, min(v0, v1), max(v0, v1), extra),
                {"level": None, "method": "two repeat values", "lo": C.r6(min(v0, v1)), "hi": C.r6(max(v0, v1))})
        for rp in REPEATS:
            add("mrr.%s.repeat%d" % (m, rp), mrr_vals[(m, rp)], "reciprocal rank", len(qs),
                "mean over 8 T questions of 1/rank of the target in the returned entries (0 if absent)",
                SCOPE + ", mode " + m + ", repeat %d" % rp, srcs_rank,
                "Rank = 1-based position in semantic.entries[], which is rank order (see rank_order_evidence).")
        a, b_ = mrr_vals[(m, 0)], mrr_vals[(m, 1)]
        add("mrr.%s.mean" % m, (a + b_) / 2, "reciprocal rank", 2 * len(qs),
            "mean of the two repeats; variability = the two repeat values", SCOPE + ", mode " + m, srcs_rank,
            "Repeat 0 = %.4f, repeat 1 = %.4f." % (a, b_),
            {"level": None, "method": "two repeat values", "lo": C.r6(min(a, b_)), "hi": C.r6(max(a, b_))})
    add("recall_at_k.graph", None, None, 0, "not applicable", SCOPE + ", mode graph", [cl(RUNTIME, "mode_graph_no_semantic")],
        "not applicable: graph mode returns no semantic entries (by design, %s). The audit shows 0 entries in all 16 graph "
        "bundles." % cl(RUNTIME, "mode_graph_no_semantic"), None, "not applicable")
    for m in MODES:
        per, tot, lo, hi = ft_vals[m]
        add("found_target_rate.%s" % m, tot / (2 * len(qs)), "fraction", 2 * len(qs),
            "target researcher ID in resolvedResearcherIds / (8 questions x 2 repeats); Wilson 95 %", SCOPE + ", mode " + m,
            [AUDIT + "#/Items/*/bundle_json/resolvedResearcherIds", "experiments/results/phase-16/3-retrieval/found-target-rate.csv"],
            "SEPARATE FIGURE, not recall@K and never pooled with it: it says the name resolver found the researcher named in the "
            "question, not that retrieval ranked the target. Per repeat: %d/8 and %d/8. Repeats are not independent samples." % (
                per[0], per[1]),
            {"level": 0.95, "method": "wilson-score", "lo": C.r6(lo), "hi": C.r6(hi)})
    for nm, reason in [
        ("recall_at_k.G_questions", "not measured (H-3): the G questions (question_index 0 to 7) have no retrieval labels"),
        ("precision_at_k", "not measured: one relevant unit per question, no graded labels"),
        ("ndcg", "not measured: one relevant unit per question, no graded labels"),
        ("opensearch_comparison", "not implemented"),
    ]:
        ms.append(C.not_measured("g3." + nm, SCOPE, reason, [QFILE], LABEL))
    # fixture
    ms.append(C.measure("g3.fixture.recall_at_1", 0.9, "fraction", 10, "cited, not recomputed", "fixture",
                        "Phase 8 fixture (BenchmarkSpec)", ["%s:2019" % SBTLOG], "Log line 2019: '%s'." % fx[2019], None, "cited"))
    ms.append(C.measure("g3.fixture.recall_at_3", 1.0, "fraction", 10, "cited, not recomputed", "fixture",
                        "Phase 8 fixture (BenchmarkSpec)", ["%s:2020" % SBTLOG], "Log line 2020: '%s'." % fx[2020], None, "cited"))
    # run facts
    add("http_status.T_requests", sum(1 for r in t_requests if r["http_status"] == "200") / 48.0, "fraction", 48,
        "T requests with HTTP 200 / 48", SCOPE, [RUN + "metrics/load-fused/requests-w0.tsv", RUN + "metrics/load-graph/requests-w0.tsv",
                                                RUN + "metrics/load-vector/requests-w0.tsv"],
        "All T requests returned HTTP 200: %s. Non-200: %s. (The one HTTP 202 of E is a G question: fused, question_index 7.) "
        "Derived per-question TSV agrees with the primary request files on all 48 T rows: %s." % (
            http_all_200, [(r["mode"], r["qidx"], r["repeat"], r["http_status"]) for r in non200], perq_diff == 0))
    add("link.bundles_linked", n_linked / 48.0, "fraction", 48, "T requests linked to exactly one audit bundle / 48", SCOPE,
        [AUDIT, RUN + "metrics/load-*/requests-w*.tsv", "experiments/results/phase-16/3-retrieval/link-check.csv"],
        "Link rule: bundle mode = retrievalMode (absent = fused, %s); questionSha256 = sha256 of the question line at "
        "question_index; createdAt within [request start - 2 s, start + time_total + 10 s] and inside the run window "
        "[%s, %s + 30 s]; repeat = order of start time (equals seq // 8 within a worker: %s). The Phase 15 collection "
        "used the same fields and the idempotency key (%s). Problems: %s. Other audit rows inside the run window (not T): %d. "
        "Data-quality finding: the Phase 15 masking of the audit scan replaced a 12-digit decimal run inside a hash by "
        "<account-id>; %d audit rows (question_index %s) carry such a masked questionSha256 and were matched with a "
        "12-character wildcard, each to exactly one question." % (
            cl(AUDIT_SCALA, "audit_mode_default_omitted"), rec["startedUtc"], rec["endedUtc"], repeat_seq_agree,
            COLLECTION_REPORT, link_problems, len(other_in_window), len(masked_hash_matches),
            sorted(set(masked_hash_matches))))
    add("crosscheck.06b_T_entities", 1.0 - (cross_diff / (48.0 * 4)), "fraction", 48 * 4,
        "fields of 06b-T-entities.json equal to the same fields recomputed from the audit scan / 192 checks", SCOPE,
        [T06B, "experiments/results/phase-16/3-retrieval/crosscheck-06b-T-entities.csv"],
        "Checked per row: resolvedResearcherIds, answerStatus, abstention presence, semanticKeys equal to the first 5 audit keys. "
        "Differing field checks: %d; rows in 06b: %d (expected 48)." % (cross_diff, len(d06)))
    add("rank_order_evidence", mono_ok / float(mono_n) if mono_n else None, "fraction", mono_n,
        "bundles whose entry scores are non-increasing in array order / bundles with 2+ entries", SCOPE,
        [cl(SEM_STAGE, "rank_sort"), cl(SEM_CTX, "ctx_rank"), cl(AUDIT_SCALA, "audit_entries")],
        "Code: hits are sorted by (distance, key) ascending (%s) and cut at 2 x maxCandidates (%s); the context builder numbers "
        "them in that order and drops only the last entries when the character budget is full (%s, %s); the audit writes the "
        "context entries in order (%s). Data: scores non-increasing in %d of %d bundles; equal scores ordered by key: %s. "
        "The entries come from all five vector indexes, so non-profile entries use up ranks; entries by document type: %s." % (
            cl(SEM_STAGE, "rank_sort"), cl(SEM_STAGE, "cap_take"), cl(SEM_CTX, "ctx_rank"), cl(SEM_CTX, "ctx_omit"),
            cl(AUDIT_SCALA, "audit_entries"), mono_ok, mono_n, tie_break_ok,
            json.dumps({m: dict(sorted(doc_types[m].items())) for m in SEM_MODES})))
    ms.append(C.measure("g3.run_record", None, None, None, "run facts", LABEL, SCOPE,
                        [RUN + "run-record.json", AUDIT], "Experiment E run %s (experimentId %s), commit %s, region %s, window %s to %s, state %s. "
                        "Graph run(s) in the 48 linked bundles: %s." % (
                            E_ID, rec["experimentId"], rec["commit"], rec["region"], rec["startedUtc"], rec["endedUtc"],
                            rec["state"], ", ".join(graph_runs)), None, "described"))

    summary = {
        "group": FOLDER,
        "schema": "phase16-summary@1",
        "label": LABEL,
        "run": {"experimentRunId": E_ID, "experimentId": rec["experimentId"], "commit": rec["commit"], "region": rec["region"],
                "startedUtc": rec["startedUtc"], "endedUtc": rec["endedUtc"], "state": rec["state"],
                "graphRunIds": graph_runs, "questionsFile": QFILE, "tQuestionIndexes": [T_FIRST, T_LAST],
                "targets": {str(q): {"vectorKey": targets[q][0], "headerLine": targets[q][1]} for q in qs}},
        "decisions": {"recallAt10": "Measured. The work order said 'not measured: at most 5 entries returned'. The evidence differs: "
                                    "the code cap is 2 x maxCandidates = 10 and the audit lists up to %d entries; the 5-key limit is in the "
                                    "derived 06b file only." % max_entries,
                      "entriesReturnedPerMode": {m: dict(sorted(entry_counts[m].items())) for m in MODES},
                      "codeCitations": {k: "%s" % v for k, v in cite.items()}},
        "linkProblems": link_problems,
        "httpAll200": http_all_200,
        "repeatEqualsSeqDiv8": repeat_seq_agree,
        "otherBundlesInRunWindow": len(other_in_window),
        "inputsRead": [{"path": p, "sha256": sums[p]} for p in INPUT_PATHS],
        "measures": ms,
    }
    C.write_json(os.path.join(outd, "summary.json"), summary)
    if link_problems or cross_diff or not http_all_200:
        sys.stderr.write("g3: reported problems: link=%s cross06b=%d non200=%d\n" % (link_problems, cross_diff, len(non200)))


if __name__ == "__main__":
    main()
