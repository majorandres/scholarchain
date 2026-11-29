"""Group 4, answer quality (phase 16, Y6 and Y7). Standard library only.

Run:  python3 -B experiments/evaluation/g4_answers.py [--out-root DIR]
Test-only options: --list PATH (an alternative input list), --ratings PATH (a ratings file that is
checked against the entry for docs/agent-runs/phase-16/human-ratings.csv in the INPUTS file named by
SC_INPUTS_SHA256).

Writes only <out-root>/4-answers/. Three labelled sets, never pooled: local (the recorded replay),
local-live (the human's Phase 9 ask runs on r4) and aws (the Phase 15 audit bundles).
"""
import argparse
import collections
import csv
import hashlib
import io
import json
import os
import random
import re
import statistics
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import inputcheck  # noqa: E402
import g4_util as U  # noqa: E402

LIST_REL = "experiments/evaluation/inputs/g4.list"
RATINGS_REL = "docs/agent-runs/phase-16/human-ratings.csv"
GROUP_DIR = "4-answers"
SHEET_SEED = 20261129
BOOT_SEED = 16004

E15 = "docs/agent-runs/phase-15/evidence/"
REPLAY = "modules/rag/target/p9-w4-r1-replay.log"
BENCH = "modules/rag/src/test/resources/benchmark/benchmark-v1.jsonl"
BENCH_SCALA = "modules/rag/src/main/scala/org/scholarchain/rag/Benchmark.scala"
VERIFIER = "modules/rag/src/main/scala/org/scholarchain/rag/Verifier.scala"
ENUMS = "modules/core/src/main/scala/org/scholarchain/core/Enums.scala"
ASK = "modules/rag/target/ask-audit/tables/EvidenceBundle.jsonl"
W2_EB = E15 + "p15-w2/dynamodb/EvidenceBundle.json"
W1X = E15 + "p15-w1/experiments/w1-runtime-extra/"
W2X = E15 + "p15-w2/experiments/"
E_X = W2X + "exp-e-retrieval-modes-2rep-extra/"

SOURCE_NOTES = {
    "F-api attempt 1": "Attempt 1 is a failed run (RUNNER-FAILED, nothing was stopped); its answers are real queries and stay in the set.",
    "F-api attempt 2": "Includes jobs created during the outage window; 3 late bundles come from the collection's bundle window, not the job rows.",
    "E vector": "Vector-only retrieval returns no graph facts, so claims are DESCRIPTIVE and cannot be VERIFIED (descriptive() in Verifier.scala); this is the designed outcome of the mode.",
    "E graph": "Graph-only retrieval returns no semantic entries.",
    "smoke (window 2)": "Includes the cold-start abstention of smoke A (03:21:21Z, graph read did not finish within 10000 ms).",
    "D c10": "Admitted jobs only: most of the load at this level was refused with 429 and has no audit bundle.",
    "D c50": "Admitted jobs only: most of the load at this level was refused with 429 and has no audit bundle.",
}
PHASE14_NOTE = ("Phase 14 item, not a Phase 15 query: created 2026-11-25 at about 22Z during the 22:51Z full smoke on run 8 "
                "(docs/agent-runs/phase-14/human-gate.md:15; decision Y7 names Phase 15 queries). Reported as a separate figure, never pooled.")
PHASES = (("phase15", "15", "primary figure: the Phase 15 items"), ("phase14", "14", "separate figure: the Phase 14 items (run 8 smoke), never pooled with Phase 15"))
# Decision H-11 (docs/agent-runs/phase-16/orchestrator-notes.md): several answers were near-identical, so the human
# rated them in five groups, and the items of a group share scores. Group id -> item ids.
RATING_GROUPS = (("G1", ("R01", "R11")), ("G2", ("R02", "R12")), ("G3", ("R03", "R04", "R07", "R08")), ("G4", ("R05", "R09", "R10")), ("G5", ("R06",)))
NOT_INDEPENDENT = ("The 12 ratings are not independent: one rater rated five groups of near-identical answers, and the items of a group share scores "
                   "(decision H-11, docs/agent-runs/phase-16/orchestrator-notes.md). Only 12 answers were archived: the QuerySession TTL is 24 h and the export was not made in time (decision H-8).")
FALLBACK_CHECK = []  # (E spend row key, wildcard match equals the fallback's bundle)
ARGS = None
ALLOWED = set()
ROOT = inputcheck.repo_root()


def rd(rel):
    if rel not in ALLOWED:
        raise SystemExit("g4: read of a file that is not in g4.list: %s" % rel)
    with open(os.path.join(ROOT, rel), encoding="utf-8", newline="") as f:
        return f.read()


def rd_json(rel):
    return json.loads(rd(rel))


def rd_tsv(rel):
    return list(csv.DictReader(io.StringIO(rd(rel)), delimiter="\t"))


def find_line(rel, needle):
    for i, line in enumerate(rd(rel).split("\n"), 1):
        if needle in line:
            return i
    raise SystemExit("g4: cannot cite %r in %s (the source changed?)" % (needle, rel))


def sha256_text(t):
    return hashlib.sha256(t.encode("utf-8")).hexdigest()


# ---------------------------------------------------------------------------------------------
# claim classes (the mapping is stated in claim-type-mapping.json)
NUMERIC_TYPES = ("METRIC", "BRIDGE", "TEAM_SIZE")
HOP_REASONS = ("hop-in-evidence", "hop-not-in-bundle")
PATH_REASONS = ("path-length-equals-record", "no-path-within-bound", "path-found-in-evidence", "path-not-found-in-evidence")
STATUSES = ("VERIFIED", "PARTIALLY_SUPPORTED", "UNSUPPORTED", "CONFLICTING")


def mapping_doc():
    return {
        "source": "claim types: %s:%d; verdict rules by type: %s:%d (byType)" % (
            ENUMS, find_line(ENUMS, "sealed trait ClaimType"), VERIFIER, find_line(VERIFIER, "private def byType")),
        "identifier_accuracy": {
            "claim_types": ["IDENTITY"],
            "rule": "%s:%d identity(): VERIFIED only if every subject id is in an Identity evidence item" % (VERIFIER, find_line(VERIFIER, "private def identity(")),
        },
        "numerical_accuracy": {
            "claim_types": list(NUMERIC_TYPES),
            "rule": "METRIC and BRIDGE: %s:%d metric(); TEAM_SIZE: %s:%d teamSize(). A value must equal the stored record in the stated window." % (
                VERIFIER, find_line(VERIFIER, "private def metric("), VERIFIER, find_line(VERIFIER, "private def teamSize(")),
        },
        "graph_path_validity": {
            "claim_types": ["PATH_HOP"],
            "rule": "%s:%d hop(): a whole path (pathLength or noPathWithin, wholePath() at :%d) or one hop (singleHop() at :%d)" % (
                VERIFIER, find_line(VERIFIER, "private def hop("), find_line(VERIFIER, "private def wholePath("), find_line(VERIFIER, "private def singleHop(")),
            "form_by_reason": {"edge_hop": list(HOP_REASONS), "whole_path": list(PATH_REASONS), "undetermined": "any other reason (value-differs, window-differs, missing-field, no-matching-evidence, core-validation-failed)"},
        },
        "coauthor_edge_validity": {
            "claim_types": ["METRIC", "PATH_HOP"],
            "rule_audit_sets": "the claim cites at least one COAUTHOR_EDGE evidence item of its own bundle (a joint-publication count or a one-hop path claim reads that item). The verifier has no separate claim type for an edge: singleHop() at %s:%d reads CoauthorEdge items, and the edge-weight form of metric() (auxMetric, :%d) reads 'edge' facts." % (
                VERIFIER, find_line(VERIFIER, "private def singleHop("), find_line(VERIFIER, "private def auxMetric(")),
            "rule_replay": "the replay log does not list the cited evidence, so only PATH_HOP claims with a one-hop reason (hop-in-evidence, hop-not-in-bundle) count: a lower bound that leaves out edge-weight METRIC claims",
        },
        "supporting_publication_validity": {
            "claim_types": ["PUBLICATION"],
            "rule": "%s:%d publication(): VERIFIED only if the work id is in a Publication evidence item" % (VERIFIER, find_line(VERIFIER, "private def publication(")),
        },
        "extra_types_reported_per_type": {
            "COMMUNITY": "%s:%d community()" % (VERIFIER, find_line(VERIFIER, "private def community(")),
            "WINDOW": "%s:%d window()" % (VERIFIER, find_line(VERIFIER, "private def window(")),
            "DESCRIPTIVE": "%s:%d descriptive(): semantic-only is PARTIALLY_SUPPORTED, never VERIFIED without graph evidence" % (VERIFIER, find_line(VERIFIER, "private def descriptive(")),
        },
        "contradiction_rate": {
            "definition": "claims with status CONFLICTING / all claims. %s:%d (strength 0, 'a conflicting claim contradicts the evidence'). Field: verification[].status in the audit bundle, the claim status in the replay log." % (
                ENUMS, find_line(ENUMS, "case object Conflicting")),
        },
    }


# ---------------------------------------------------------------------------------------------
# set A: the replay log
def parse_replay():
    text = rd(REPLAY)
    lines = text.split("\n")
    blocks = []
    cur = None
    summary_at = None
    for i, line in enumerate(lines, 1):
        m = re.match(r"^\[(b\d+)\] (.*)$", line)
        if m:
            cur = {"id": m.group(1), "question": m.group(2), "line": i, "plans": None, "resolved": None, "claims": [],
                   "abstention": None, "candidates": [], "answer": "", "answerStatus": None, "counts": None}
            blocks.append(cur)
            continue
        if line.startswith("benchmark model layer (replay)"):
            summary_at = i
            cur = None
            continue
        if cur is None:
            continue
        if cur.get("_in_answer"):
            cur["answer"] += "\n" + line
            continue
        if line.startswith("  plans: "):
            cur["plans"] = line[len("  plans: "):]
        elif line.startswith("  resolved:"):
            cur["resolved"] = line[len("  resolved:"):].strip()
        elif line.startswith("  verification: "):
            kv = dict(re.findall(r"([A-Z_]+|answerStatus)=([A-Za-z_]+|\d+)", line))
            cur["counts"] = {k: int(kv.get(k, 0)) for k in STATUSES}
            cur["answerStatus"] = kv.get("answerStatus")
        elif line.startswith("    claim "):
            mm = re.match(r"^    claim ([A-Z_]+) ([A-Z_]+) \(([^)]*)\)$", line)
            if not mm:
                raise SystemExit("g4: unparsed claim line %d: %r" % (i, line))
            cur["claims"].append({"type": mm.group(1), "status": mm.group(2), "reason": mm.group(3), "line": i})
        elif line.startswith("  abstention: "):
            cur["abstention"] = line[len("  abstention: "):].strip()
        elif line.startswith("    candidate "):
            cur["candidates"].append(line.split()[1])
        elif line.startswith("  answer: "):
            cur["answer"] = line[len("  answer: "):]
            cur["_in_answer"] = True
    if summary_at is None:
        raise SystemExit("g4: replay summary not found")
    summ = {}
    for j in range(summary_at - 1, summary_at + 5):
        ln = lines[j]
        mm = re.match(r"^  (planner operation accuracy|resolution and abstention accuracy|claims VERIFIED): [0-9.]+% \((\d+)/(\d+)\)$", ln)
        if mm:
            summ[mm.group(1)] = (int(mm.group(2)), int(mm.group(3)), j + 1)
        mm = re.match(r"^  replay refused: (\d+)$", ln)
        if mm:
            summ["replay refused"] = (int(mm.group(1)), None, j + 1)
    return blocks, summ, summary_at


def replay_questions():
    blocks, summ, summary_at = parse_replay()
    bench = {}
    for ln in rd(BENCH).strip().split("\n"):
        d = json.loads(ln)
        if d.get("kind") == "header":
            continue
        bench[d["id"]] = d
    rows = []
    for b in blocks:
        q = bench[b["id"]]
        ops = [] if b["plans"] in (None, "none") else [re.match(r"^([A-Z_]+)\(", p.strip()).group(1) for p in b["plans"].split(", ")]
        resolved = sorted([x.strip() for x in (b["resolved"] or "").split(",") if x.strip()])
        # the rules of ModelLayer.evaluate (Benchmark.scala): operations sorted equal; outcome per expected abstention
        ops_ok = sorted(ops) == sorted(q["expectedOperations"])
        exp_abs = q.get("expectedAbstention")
        if exp_abs is not None:
            out_ok = b["abstention"] == exp_abs and (exp_abs != "AMBIGUOUS_RESEARCHER" or sorted(b["candidates"]) == sorted(q.get("expectedCandidates", [])))
        else:
            out_ok = b["abstention"] is None and resolved == sorted(q["expectedResolved"])
        refused = b["abstention"] == "MODEL_FAILURE" and "replay refused" in b["answer"]
        rows.append({
            "id": b["id"], "line": b["line"], "category": q["category"], "ops": ops, "ops_ok": ops_ok, "out_ok": out_ok,
            "expected_abstention": exp_abs, "abstention": b["abstention"], "answerStatus": b["answerStatus"],
            "claims": b["claims"], "counts": b["counts"], "refused": refused, "expected_ops": q["expectedOperations"],
            "resolved": resolved, "expected_resolved": sorted(q["expectedResolved"]), "answer_chars": len(b["answer"]),
        })
    return rows, summ, summary_at


# ---------------------------------------------------------------------------------------------
# sets B and C: audit bundles
def audit_of(bundle_json_text):
    return json.loads(bundle_json_text)


def answers_from_audit(j, set_label, source, bundle_id=None):
    ev = {e["evidenceId"]: e["evidenceType"] for e in j.get("evidence", [])}
    abst = j.get("abstention")
    reason = abst.get("reason") if isinstance(abst, dict) else abst
    claims = []
    for v in j.get("verification", []):
        cited = sorted(set(ev.get(i, "UNKNOWN") for i in v.get("evidenceIds", [])))
        claims.append({
            "type": v["claimType"], "stated": v.get("statedClaimType"), "status": v["status"], "reason": v["reason"],
            "cites": cited, "cites_edge": "COAUTHOR_EDGE" in cited,
        })
    return {
        "set": set_label, "source": source, "queryId": j["queryId"], "bundleId": j.get("bundleId", bundle_id),
        "createdAt": j["createdAt"], "answerStatus": j.get("answerStatus"), "abstention": reason,
        "claims": claims, "questionSha256": j["questionSha256"], "retrievalMode": j.get("retrievalMode"),
    }


def local_live():
    out = []
    n_rows = 0
    for ln in rd(ASK).strip().split("\n"):
        r = json.loads(ln)
        n_rows += 1
        j = audit_of(r["bundle_json"]["S"])
        if "auditVersion" in j:
            out.append(answers_from_audit(j, "local-live", "ask-audit", r["bundle_id"]["S"]))
    return out, n_rows


def question_texts():
    """sha256 -> list of (source, text). Committed files, plus the strings recovered by hash."""
    cands = collections.defaultdict(list)

    def add(src, t):
        t = t.strip()
        if t and not t.startswith("#"):
            cands[sha256_text(t)].append((src, t))

    for rel in ("load-tests/questions-default.txt", "load-tests/questions-e.txt", E15 + "p15-w1-records/experiments/a-questions.txt"):
        for i, ln in enumerate(rd(rel).split("\n"), 1):
            add("%s:%d" % (rel, i), ln)
    smoke = rd("scripts/smoke-test.sh").split("\n")
    for i, ln in enumerate(smoke, 1):
        m = re.search(r'(?:default_aws_question|question)="([^"$]+\?)"', ln)
        if m and "Who are" in m.group(1):
            add("scripts/smoke-test.sh:%d" % i, m.group(1))
    # Not in any committed file: the question of the window-2 smokes (47 characters, the plan names Radu Timofte and 2024).
    # The text below was reconstructed and is accepted only because its full sha256 equals the audit's questionSha256.
    for t in ("Who has Radu Timofte collaborated with in 2024?",):
        cands[sha256_text(t)].append(("reconstructed (full sha256 equal to the audit questionSha256; not in any committed file)", t))
    return cands


def aws_set():
    d = rd_json(W2_EB)
    items = d["Items"]
    audit = []
    evidence_rows = 0
    for it in items:
        j = audit_of(it["bundle_json"]["S"])
        if "auditVersion" in j:
            audit.append((it["bundle_id"]["S"], it["query_id"]["S"], j))
        else:
            evidence_rows += 1
    # dedupe: the table key is (bundle_id, query_id); bundle_id alone is shared by repeats of one question
    uniq = {}
    for b, q, j in audit:
        uniq[(b, q)] = j
    distinct_bundle_ids = len(set(b for b, _ in uniq))
    # w1 scan: the same rows seen earlier
    w1 = rd_json(W1X + "raw-evidencebundle-scan.json")["Items"]
    w1_audit = [(it["bundle_id"]["S"], it["query_id"]["S"]) for it in w1 if "auditVersion" in audit_of(it["bundle_json"]["S"])]
    w1_dups = sum(1 for k in w1_audit if k in uniq)
    # exclusion: before 2026-11-26 (the two bundles of Phase 14 run 8)
    excluded = [(k, j) for k, j in uniq.items() if j["createdAt"] < "2026-11-26"]
    kept = {k: j for k, j in uniq.items() if j["createdAt"] >= "2026-11-26" and j["createdAt"] < "2026-11-29"}
    info = {
        "items_in_scan": len(items), "audit_bundles": len(audit), "evidence_rows": evidence_rows,
        "unique_by_bundle_id_and_query_id": len(uniq), "distinct_bundle_ids": distinct_bundle_ids,
        "w1_scan_audit_rows": len(w1_audit), "w1_scan_rows_already_in_w2_scan": w1_dups,
        "excluded_phase14_run8": sorted(j["createdAt"] for _, j in excluded), "kept": len(kept),
        "by_date": dict(sorted(collections.Counter(j["createdAt"][:10] for j in kept.values()).items())),
    }
    return kept, info, uniq


def attribute(kept):
    """Assign every kept bundle to a source. Returns {queryId: (source, rule)} and notes."""
    by_q = {j["queryId"]: j for j in kept.values()}
    by_created = {}
    for j in kept.values():
        by_created.setdefault(j["createdAt"], []).append(j["queryId"])
    src = {}
    notes = []

    def put(q, s, rule):
        if q in by_q and q not in src:
            src[q] = (s, rule)
            return True
        return False

    # window 1: audit-per-query.json holds the 7 in-window queries; the idempotency key tells smoke from load
    sess = rd_json(W1X + "raw-querysession-scan.json")["Items"]
    idem = {}
    for it in sess:
        p = json.loads(it["payload"]["S"])
        if "idempotencyKey" in p:
            idem[p["queryId"]] = p["idempotencyKey"]
    for r in rd_json(W1X + "audit-per-query.json"):
        q = r["queryId"]
        key = idem.get(q, "")
        if key.startswith("smoke-"):
            put(q, "W1 smoke", "window-1 audit-per-query.json; idempotency key prefix smoke-")
        elif key.startswith("load-"):
            put(q, "W1 load", "window-1 audit-per-query.json; idempotency key prefix load-")
    # E: queryId in the spend table
    e_rows = rd_tsv(E_X + "04-spend-E-per-request.tsv")
    e_by_q = {}
    for r in e_rows:
        if r["queryId"] in by_q:
            put(r["queryId"], "E " + r["mode"], "queryId in exp-e 04-spend-E-per-request.tsv")
            e_by_q[r["queryId"]] = (r["mode"], r["group"], int(r["qidx"]), int(r["repeat"]))
    unlinked_rows = [r for r in e_rows if r["queryId"] not in by_q]
    # the E rows whose spend-table queryId is not in the scan: link by nearest start time inside the E run window
    rec = rd_json(W2X + "exp-e-retrieval-modes-2rep/run-20261127T192158Z-69d41a627267/run-record.json")
    lo, hi = rec["startedUtc"].replace("Z", ""), rec["endedUtc"].replace("Z", "")
    resid = sorted((j["createdAt"], j["queryId"]) for j in kept.values() if j["queryId"] not in src and lo <= j["createdAt"][:19] <= hi)
    per_q = {(r["mode"], r["group"], int(r["qidx"]), int(r["repeat"])): r for r in rd_tsv(E_X + "02-per-question.tsv")}
    for r in unlinked_rows:
        k = (r["mode"], r["group"], int(r["qidx"]), int(r["repeat"]))
        notes.append("E spend row %s/%s/q%s/r%s has queryId not in the scan" % k)
    taken = set()
    cand_pairs = []
    for r in unlinked_rows:
        k = (r["mode"], r["group"], int(r["qidx"]), int(r["repeat"]))
        st = per_q[k]["start_utc"].replace("Z", "")
        for ca, q in resid:
            # clock offset between the runner and the server is about 1 s (Phase 15); allow 5 s
            d = abs(_secs(ca[:23]) - _secs(st[:23]))
            if d <= 5.0:
                cand_pairs.append((d, k, q))
    for d, k, q in sorted(cand_pairs):
        if k in taken or q in src:
            continue
        taken.add(k)
        # D-W1E-2: also try the wildcard match (the account token read as 12 unknown characters) of the spend row's masked queryId
        sq = next(r["queryId"] for r in unlinked_rows if (r["mode"], r["group"], int(r["qidx"]), int(r["repeat"])) == k)
        wild = [x for x in by_q if "<account-id>" in sq and re.fullmatch(".{12}".join(re.escape(p) for p in sq.split("<account-id>")), x)]
        agrees = len(wild) == 1 and wild[0] == q
        FALLBACK_CHECK.append((k, agrees))
        put(q, "E " + k[0], "E run window; linked to the unmatched spend row by nearest start time (%.2f s); wildcard match of the masked spend queryId %s" % (
            d, "agrees" if agrees else "DISAGREES (%d matches)" % len(wild)))
        e_by_q[q] = k
    # D: exact createdAt of the audit row listed in 04-jobs-per-request.tsv
    for r in rd_tsv(W2X + "exp-d-query-load-extra/04-jobs-per-request.tsv"):
        qs = by_created.get(r["auditCreatedAt"], [])
        if len(qs) == 1:
            put(qs[0], "D c" + r["level"], "createdAt equals auditCreatedAt in exp-d 04-jobs-per-request.tsv")
    # F-api: job rows (queryId), then the collection's bundle window
    for r in rd_json(W2X + "exp-f-api-task-stop-extra/11-job-rows.json"):
        q = r.get("queryId")
        if q:
            put(q, "F-api " + ("attempt 1" if r["attempt"] == "attempt1" else "attempt 2"), "queryId in exp-f 11-job-rows.json")
    for r in rd_json(W2X + "exp-f-api-task-stop-extra/11-bundles-window.json"):
        q = r["queryId"]
        if q in by_q and q not in src and by_q[q]["createdAt"] >= "2026-11-28T03:31:17":
            put(q, "F-api attempt 2", "queryId in exp-f 11-bundles-window.json, created after the start of attempt 2 (03:31:17Z), not in the job rows")
    # smokes and block C
    for name, f in (("A", "job-A.json"), ("B", "job-B.json")):
        p = json.loads(rd_json(W2X + "smoke-after-start-extra/" + f)["Item"]["payload"]["S"])
        put(p["queryId"], "smoke (window 2)", "queryId in smoke-after-start-extra/" + f)
    sm = rd_json(E15 + "p15-w2-records/experiments/smoke-p15-w2/smoke-record.json")["createdUtc"].replace("Z", "")
    for j in kept.values():
        if j["queryId"] not in src and _secs(sm) - 90 <= _secs(j["createdAt"][:19]) <= _secs(sm):
            put(j["queryId"], "smoke (window 2)", "createdAt within 90 s before smoke-p15-w2 record createdUtc %sZ" % sm)
    cq = rd_json(E15 + "p15-w2-records/experiments/demo-c/14-result.json")["queryId"]
    put(cq, "block C demo", "queryId in demo-c/14-result.json")
    return src, e_by_q, notes


def _secs(ts):
    """Seconds of day plus a date offset, for differences inside one run (ISO 'YYYY-MM-DDTHH:MM:SS(.fff)')."""
    d, t = ts.split("T")
    y, m, dd = [int(x) for x in d.split("-")]
    hh, mm, ss = t.split(":")
    days = (y * 372 + m * 31 + dd)
    return days * 86400 + int(hh) * 3600 + int(mm) * 60 + float(ss)


# ---------------------------------------------------------------------------------------------
# measures
def tally(claims):
    c = collections.Counter(x["status"] for x in claims)
    return {s: c.get(s, 0) for s in STATUSES}


def type_table(claims):
    out = {}
    for t in sorted(set(x["type"] for x in claims)):
        out[t] = tally([x for x in claims if x["type"] == t])
    return out


def pairs_by_answer(answers, pred_ok, pred_all=lambda c: True):
    pr = []
    for a in answers:
        cs = [c for c in a["claims"] if pred_all(c)]
        if cs:
            pr.append((sum(1 for c in cs if pred_ok(c)), len(cs)))
    return pr


def interval_for(k, n, pairs, seed):
    """Cluster bootstrap over answers; Wilson when k is 0 or n, where the bootstrap has zero width."""
    if n <= 0:
        return None
    if k in (0, n):
        return U.wilson(k, n)
    return U.cluster_bootstrap_ratio(pairs, seed)


def set_measures(sid, label, answers, scope, sources, edge_rule, seed):
    ms = []
    claims = [c for a in answers for c in a["claims"]]
    N = len(claims)
    T = tally(claims)
    ans_with_claims = [a for a in answers if a["claims"]]
    M = U.measure

    def rate(mid, k, n, method, note="", interval=None, unit="share of claims", extra_src=()):
        ms.append(M(mid, U.ratio(k, n), unit, n, method, label, scope, list(sources) + list(extra_src), note=note, interval=interval))

    ms.append(M(sid + ".answers", len(answers), "answers", len(answers), "count of audit or replay answers in the set", label, scope, sources,
                note="answers with at least one claim: %d; abstained: %d; answerStatus counts: %s" % (
                    len(ans_with_claims), sum(1 for a in answers if a["abstention"]),
                    json.dumps(dict(sorted(collections.Counter(str(a["answerStatus"]) for a in answers).items())), sort_keys=True))))
    ms.append(M(sid + ".claims", N, "claims", N, "count of verification entries", label, scope, sources,
                note="status counts: " + json.dumps(T, sort_keys=True)))
    iv = interval_for(T["VERIFIED"], N, pairs_by_answer(answers, lambda c: c["status"] == "VERIFIED"), seed)
    rate(sid + ".claim_support_rate.verified", T["VERIFIED"], N, "VERIFIED claims / all claims (answers with an abstention contribute no claims)",
         note="interval resamples answers (claims cluster within an answer); Wilson instead when every claim has, or none has, the status", interval=iv)
    iv = interval_for(T["VERIFIED"] + T["PARTIALLY_SUPPORTED"], N, pairs_by_answer(answers, lambda c: c["status"] in ("VERIFIED", "PARTIALLY_SUPPORTED")), seed + 1)
    rate(sid + ".claim_support_rate.verified_or_partial", T["VERIFIED"] + T["PARTIALLY_SUPPORTED"], N,
         "(VERIFIED + PARTIALLY_SUPPORTED) claims / all claims", interval=iv)
    tt = type_table(claims)
    for t, tl in tt.items():
        n = sum(tl.values())
        ms.append(M("%s.claim_support_rate.by_type.%s" % (sid, t), U.ratio(tl["VERIFIED"], n), "share of claims of the type", n,
                    "VERIFIED / claims of this type", label, scope, sources,
                    note="status counts: " + json.dumps(tl, sort_keys=True) + "; no interval (small n or one cluster)"))

    def validity(mid, pred, what, note=""):
        cs = [c for c in claims if pred(c)]
        tl = tally(cs)
        n = len(cs)
        iv2 = interval_for(tl["VERIFIED"], n, pairs_by_answer(answers, lambda c: c["status"] == "VERIFIED", pred), seed + 2)
        ms.append(M(mid, U.ratio(tl["VERIFIED"], n), "share of claims", n, "VERIFIED / " + what, label, scope, sources,
                    note=(note + " status counts: " + json.dumps(tl, sort_keys=True)).strip(), interval=iv2,
                    status=None if n else "not measured: no claims of this kind in the set"))
        return tl

    validity(sid + ".validity.coauthor_edge", edge_rule, "claims that assert a stored coauthor edge",
             "rule: see claim-type-mapping.json (coauthor_edge_validity).")
    validity(sid + ".validity.graph_path", lambda c: c["type"] == "PATH_HOP", "PATH_HOP claims (one-hop and whole-path forms)")
    validity(sid + ".validity.graph_path.whole_path_form", lambda c: c["type"] == "PATH_HOP" and c["reason"] in PATH_REASONS,
             "PATH_HOP claims with a whole-path reason")
    validity(sid + ".validity.supporting_publication", lambda c: c["type"] == "PUBLICATION", "PUBLICATION claims")
    validity(sid + ".accuracy.identifier", lambda c: c["type"] == "IDENTITY", "IDENTITY claims")
    validity(sid + ".accuracy.numerical", lambda c: c["type"] in NUMERIC_TYPES, "METRIC, BRIDGE and TEAM_SIZE claims")
    # contradiction
    ms.append(M(sid + ".contradiction_rate", U.ratio(T["CONFLICTING"], N), "share of claims", N,
                "claims with status CONFLICTING / all claims (field verification[].status or the replay claim status)", label, scope, sources,
                note="CONFLICTING claims: %d. Answers with at least one: %d of %d answers with claims." % (
                    T["CONFLICTING"], sum(1 for a in ans_with_claims if any(c["status"] == "CONFLICTING" for c in a["claims"])), len(ans_with_claims)),
                interval=interval_for(T["CONFLICTING"], N, pairs_by_answer(answers, lambda c: c["status"] == "CONFLICTING"), seed + 3)))
    # abstentions
    ab = collections.Counter(a["abstention"] for a in answers if a["abstention"])
    ms.append(M(sid + ".abstentions.observed", sum(ab.values()), "answers", len(answers), "count of answers with an abstention, by reason",
                label, scope, sources, note="reasons: " + json.dumps(dict(sorted(ab.items())), sort_keys=True)))
    return ms, tt, T


def edge_rule_audit(c):
    return c["type"] in ("METRIC", "PATH_HOP") and c["cites_edge"]


def edge_rule_replay(c):
    return c["type"] == "PATH_HOP" and c["reason"] in HOP_REASONS


def claims_csv_rows(answers):
    rows = []
    for a in answers:
        for i, c in enumerate(a["claims"]):
            rows.append([a["set"], a["source"], a["queryId"], i, c["type"], c.get("stated") or "", c["status"], c["reason"],
                         ";".join(c.get("cites", [])), c.get("cites_edge", False)])
    return rows


# ---------------------------------------------------------------------------------------------
# rating sheet
def rating_items(aws_by_q, texts):
    items = []
    # 9 sessions in the window-1 scan
    scan = rd_json(W1X + "raw-querysession-scan.json")["Items"]
    jobs = {}
    for k, it in enumerate(scan):
        p = json.loads(it["payload"]["S"])
        if p.get("jobId") and isinstance(p.get("result"), dict):
            jobs[p["queryId"]] = (p, "%sraw-querysession-scan.json#/Items/%d/payload (session_id %s)" % (W1X, k, it["session_id"]["S"]))
    masked = rd_json(W1X + "masked-rows.json")["querySessionRows"]
    mjobs = {}
    for r in masked:
        p = json.loads(r["payload"])
        if p.get("jobId") and isinstance(p.get("result"), dict):
            mjobs[p["queryId"]] = p["result"]["answerText"]
    same = sorted(jobs) == sorted(mjobs) and all(jobs[q][0]["result"]["answerText"] == mjobs[q] for q in jobs)
    for q in sorted(jobs):
        items.append({"queryId": q, "answer": jobs[q][0]["result"]["answerText"], "pointer": jobs[q][1]})
    # block C
    r14 = rd_json(E15 + "p15-w2-records/experiments/demo-c/14-result.json")
    items.append({"queryId": r14["queryId"], "answer": r14["answer"]["answerText"], "pointer": E15 + "p15-w2-records/experiments/demo-c/14-result.json#/answer/answerText"})
    for f in ("job-A.json", "job-B.json"):
        p = json.loads(rd_json(W2X + "smoke-after-start-extra/" + f)["Item"]["payload"]["S"])
        items.append({"queryId": p["queryId"], "answer": p["result"]["answerText"], "pointer": W2X + "smoke-after-start-extra/%s#/Item/payload/result/answerText" % f})
    for it in items:
        j = aws_by_q.get(it["queryId"])
        it["bundleId"] = j["bundleId"] if j else None
        it["createdAt"] = j["createdAt"] if j else None
        it["questionSha256"] = j["questionSha256"] if j else None
        cands = texts.get(it["questionSha256"], []) if j else []
        it["question"] = cands[0][1] if cands else None
        it["question_source"] = cands[0][0] if cands else None
    return items, same, len(jobs)


def sheet_header():
    return [
        "# ScholarChain answer rating sheet (phase 16, decision Y7). Rate the TEXT ONLY.",
        "# For each row fill usefulness and clarity with an integer from 1 to 5. The note is optional.",
        "# Do not open rating-key.csv until you are done. Judge only the question and the answer text in this row.",
        "# USEFULNESS: does the answer help a reader who asked this question?",
        "#   1 = not useful: it does not address the question, or gives the reader nothing to use",
        "#   3 = partly useful: it addresses the question, but with gaps, or the useful part is mixed with noise",
        "#   5 = very useful: it fully addresses the question with specific content the reader can use directly",
        "# CLARITY: is the answer easy to read and understand?",
        "#   1 = unclear: confusing, contradictory or hard to follow",
        "#   3 = understandable with effort: some awkward, repetitive or cluttered passages",
        "#   5 = very clear: well organised and precise, no effort needed",
        "# Answers are shown exactly as the service returned them, including any trailing notes. Some rows may repeat an answer.",
        "# Item ids carry no meaning. The order was shuffled with seed %d." % SHEET_SEED,
    ]


def write_sheet(path, rows):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="") as f:
        for h in sheet_header():
            f.write(h + "\n")
        w = csv.writer(f, lineterminator="\n")
        w.writerow(["item_id", "question", "answer", "usefulness", "clarity", "note"])
        for r in rows:
            w.writerow([r["item_id"], r["question"], r["answer"], "", "", ""])


def read_ratings(text, expected_ids):
    lines = [ln for ln in text.split("\n") if not ln.startswith("#")]
    rdr = csv.DictReader(io.StringIO("\n".join(lines)))
    errs = []
    need = ("item_id", "usefulness", "clarity")
    if rdr.fieldnames is None or any(n not in rdr.fieldnames for n in need):
        raise SystemExit("g4: ratings file needs the columns item_id, usefulness, clarity")
    got = {}
    for r in rdr:
        iid = (r["item_id"] or "").strip()
        if not iid:
            continue
        if iid in got:
            errs.append("duplicate item_id " + iid)
        vals = {}
        for dim in ("usefulness", "clarity"):
            s = (r[dim] or "").strip()
            if not re.match(r"^[1-5]$", s):
                errs.append("%s: %s must be an integer 1 to 5, got %r" % (iid, dim, s))
            else:
                vals[dim] = int(s)
        got[iid] = {"usefulness": vals.get("usefulness"), "clarity": vals.get("clarity"), "note": (r.get("note") or "").strip()}
    for iid in expected_ids:
        if iid not in got:
            errs.append("missing item_id " + iid)
    for iid in got:
        if iid not in expected_ids:
            errs.append("unknown item_id " + iid)
    if errs:
        sys.stderr.write("g4: ratings file invalid:\n  " + "\n  ".join(errs) + "\n")
        sys.exit(2)
    return got


def stats_of(vals):
    return {"n": len(vals), "mean": sum(vals) / len(vals), "median": statistics.median(vals), "min": min(vals), "max": max(vals),
            "stdev": statistics.stdev(vals) if len(vals) > 1 else None}


# ---------------------------------------------------------------------------------------------
def main():
    global ARGS, ALLOWED
    ap = argparse.ArgumentParser()
    ap.add_argument("--out-root", default=os.path.join(ROOT, "experiments", "results", "phase-16"))
    ap.add_argument("--list", default=LIST_REL)
    ap.add_argument("--ratings", default=None)
    ARGS = ap.parse_args()
    ALLOWED = set(inputcheck.verify(ARGS.list))
    out = os.path.join(os.path.abspath(ARGS.out_root), GROUP_DIR)
    os.makedirs(out, exist_ok=True)
    M = U.measure
    measures = []
    mp = mapping_doc()
    U.write_json(os.path.join(out, "claim-type-mapping.json"), mp)

    # ---- (a) local: the recorded replay
    rows, summ, summary_at = replay_questions()
    L_A = "local"
    scope_a = "the recorded replay of benchmark-v1 (52 questions, recording-v1.jsonl 94a30fde), a fixture world"
    src_a = ["%s:1-%d" % (REPLAY, summary_at + 4)]
    claims_a_all = [c for r in rows for c in r["claims"]]
    verified_a = sum(1 for c in claims_a_all if c["status"] == "VERIFIED")
    ops_ok = sum(1 for r in rows if r["ops_ok"])
    out_ok = sum(1 for r in rows if r["out_ok"])
    refused = sum(1 for r in rows if r["refused"])
    recon = {
        "claims VERIFIED": (verified_a, len(claims_a_all)),
        "planner operation accuracy": (ops_ok, len(rows)),
        "resolution and abstention accuracy": (out_ok, len(rows)),
    }
    for k, (a, b) in recon.items():
        la, lb, ln = summ[k]
        measures.append(M("recon.replay.%s" % k.replace(" ", "_"), (a, b) == (la, lb), "boolean (recomputed equals the log's own summary line)", b,
                          "recomputed from the parsed question blocks, compared with the log's summary line", L_A, scope_a, ["%s:%d" % (REPLAY, ln)],
                          note="recomputed %d/%d; log line %d states %d/%d" % (a, b, ln, la, lb)))
    measures.append(M("recon.replay.replay_refused", refused == summ["replay refused"][0], "boolean", len(rows),
                      "answers with abstention MODEL_FAILURE and 'replay refused' in the text", L_A, scope_a, ["%s:%d" % (REPLAY, summ["replay refused"][2])],
                      note="recomputed %d; log states %d" % (refused, summ["replay refused"][0])))
    # the ModelLayer rules, cited
    rule_src = "%s:%d (ModelLayer.evaluate)" % (BENCH_SCALA, find_line(BENCH_SCALA, "def evaluate(q: BenchmarkQuestion, runtime: Runtime)"))
    fails = [r for r in rows if not (r["ops_ok"] and r["out_ok"])]
    measures.append(M("replay.planner_operation_accuracy", U.ratio(ops_ok, len(rows)), "share of questions", len(rows),
                      "plan operations sorted equal expectedOperations (rule: " + rule_src + ")", L_A, scope_a, src_a + [BENCH],
                      note="failing question ids: " + ",".join(r["id"] for r in rows if not r["ops_ok"]), interval=U.wilson(ops_ok, len(rows), unit="questions")))
    measures.append(M("replay.resolution_and_abstention_accuracy", U.ratio(out_ok, len(rows)), "share of questions", len(rows),
                      "abstention equals expectedAbstention (and candidates for AMBIGUOUS_RESEARCHER), or no abstention and resolved ids equal expectedResolved",
                      L_A, scope_a, src_a + [BENCH], note="failing question ids: " + ",".join(r["id"] for r in rows if not r["out_ok"]),
                      interval=U.wilson(out_ok, len(rows), unit="questions")))
    # set measures
    answers_a = []
    for r in rows:
        answers_a.append({"set": "local", "source": "replay", "queryId": r["id"], "answerStatus": r["answerStatus"] if r["answerStatus"] != "none" else None,
                          "abstention": r["abstention"], "claims": [dict(c, stated=None, cites=[], cites_edge=False) for c in r["claims"]]})
    ms, tt_a, T_a = set_measures("replay", L_A, answers_a, scope_a, src_a, edge_rule_replay, BOOT_SEED)
    measures += ms
    # abstention quality (replay), against the expected abstentions of benchmark-v1
    cm = collections.Counter()
    agree = 0
    exp_abs_n = 0
    for r in rows:
        ea = r["expected_abstention"] is not None
        ab = r["abstention"] is not None
        cm[(ea, ab)] += 1
        if ea:
            exp_abs_n += 1
            if ab and r["abstention"] == r["expected_abstention"]:
                agree += 1
    matrix = {"expected_abstain=yes,abstained=yes": cm[(True, True)], "expected_abstain=yes,abstained=no": cm[(True, False)],
              "expected_abstain=no,abstained=yes": cm[(False, True)], "expected_abstain=no,abstained=no": cm[(False, False)]}
    prec = U.ratio(cm[(True, True)], cm[(True, True)] + cm[(False, True)])
    rec_ = U.ratio(cm[(True, True)], cm[(True, True)] + cm[(True, False)])
    fp_ids = [r["id"] for r in rows if r["abstention"] and r["expected_abstention"] is None]
    fn_ids = [r["id"] for r in rows if r["expected_abstention"] and not r["abstention"]]
    measures.append(M("replay.abstention.confusion_matrix", matrix, "questions", len(rows), "expected abstention (benchmark-v1 expectedAbstention) x observed abstention",
                      L_A, scope_a, src_a + [BENCH], note="false abstentions (abstained, none expected): %s; missed abstentions: %s" % (",".join(fp_ids) or "none", ",".join(fn_ids) or "none")))
    measures.append(M("replay.abstention.precision", prec, "share of abstentions", cm[(True, True)] + cm[(False, True)], "expected-and-observed / observed abstentions", L_A, scope_a, src_a + [BENCH],
                      interval=U.wilson(cm[(True, True)], cm[(True, True)] + cm[(False, True)], unit="questions")))
    measures.append(M("replay.abstention.recall", rec_, "share of expected abstentions", exp_abs_n, "expected-and-observed / expected abstentions", L_A, scope_a, src_a + [BENCH],
                      interval=U.wilson(cm[(True, True)], exp_abs_n, unit="questions")))
    measures.append(M("replay.abstention.reason_agreement", U.ratio(agree, cm[(True, True)]), "share of correctly abstained questions", cm[(True, True)],
                      "observed reason equals expectedAbstention among questions that were expected to abstain and did", L_A, scope_a, src_a + [BENCH],
                      note="agreeing: %d of %d" % (agree, cm[(True, True)])))
    write_csv_rows = []
    for r in rows:
        write_csv_rows.append([r["id"], r["line"], r["category"], ";".join(r["ops"]), ";".join(r["expected_ops"]), r["ops_ok"], ";".join(r["resolved"]),
                               ";".join(r["expected_resolved"]), r["expected_abstention"] or "", r["abstention"] or "", r["out_ok"], r["answerStatus"],
                               len(r["claims"]), sum(1 for c in r["claims"] if c["status"] == "VERIFIED"), r["answer_chars"]])
    U.write_csv(os.path.join(out, "replay-questions.csv"),
                ["id", "log_line", "category", "ops", "expected_ops", "ops_ok", "resolved", "expected_resolved", "expected_abstention", "abstention",
                 "outcome_ok", "answerStatus", "claims", "claims_verified", "answer_chars"], write_csv_rows)
    U.write_csv(os.path.join(out, "claims-replay.csv"), ["set", "source", "id", "claim_index", "type", "stated_type", "status", "reason", "cites", "cites_edge"],
                claims_csv_rows(answers_a))

    # ---- (b) local-live
    live, live_rows = local_live()
    L_B = "local-live"
    scope_b = "the human's Phase 9 ask runs on the r4 graph (ask-audit EvidenceBundle table, %d rows)" % live_rows
    src_b = [ASK + "#/bundle_json/verification"]
    ms, tt_b, T_b = set_measures("live", L_B, live, scope_b, src_b, edge_rule_audit, BOOT_SEED + 10)
    measures += ms
    measures.append(M("live.abstention.quality", None, "n/a", sum(1 for a in live if a["abstention"]), "no expected-abstention labels", L_B, scope_b, src_b,
                      note="abstention quality: not measured: no expected-abstention labels", status="not measured: no expected-abstention labels"))
    demoted_b = sum(1 for a in live for c in a["claims"] if c["stated"] not in (None, c["type"]))
    measures.append(M("live.claims_reclassified", demoted_b, "claims", sum(len(a["claims"]) for a in live), "claims whose statedClaimType differs from claimType", L_B, scope_b, src_b,
                      note="the verifier demoted these claims to DESCRIPTIVE after the core validator refused them"))
    U.write_csv(os.path.join(out, "claims-local-live.csv"), ["set", "source", "id", "claim_index", "type", "stated_type", "status", "reason", "cites", "cites_edge"], claims_csv_rows(live))

    # ---- (c) aws
    kept, info, all_uniq = aws_set()
    L_C = "aws"
    scope_c = "Phase 15 audit bundles created 2026-11-26 to 2026-11-28 (windows 1 and 2), deduped by (bundle_id, query_id)"
    src_c = [W2_EB + "#/Items/*/bundle_json/verification"]
    src, e_by_q, notes = attribute(kept)
    n_agree = sum(1 for _k, a in FALLBACK_CHECK if a)
    measures.append(M("aws.e.masked_queryid_fallback_agrees_with_wildcard", n_agree, "spend rows", len(FALLBACK_CHECK),
                      "E spend rows whose masked queryId is not in the scan and is linked by nearest start time: the wildcard match (account token = 12 unknown characters) against the scan's queryIds is exactly one bundle and equals the fallback's bundle",
                      "aws", "Phase 15 audit bundles created 2026-11-26 to 2026-11-28 (windows 1 and 2), deduped by (bundle_id, query_id)", [E_X + "04-spend-E-per-request.tsv", W2_EB],
                      note="%d of %d agree. Rows: %s. Group 7 join g4-06." % (n_agree, len(FALLBACK_CHECK), "; ".join("%s/%s/q%s/r%s %s" % (k + (("agrees" if a else "DISAGREES"),)) for k, a in FALLBACK_CHECK))))
    if n_agree != len(FALLBACK_CHECK):
        sys.stderr.write("g4: a wildcard match disagrees with the nearest-start-time fallback; stop\n")
        sys.exit(3)
    aws_answers = []
    for (b, q), j in sorted(kept.items(), key=lambda kv: (kv[1]["createdAt"], kv[0][1])):
        s, rule = src.get(j["queryId"], ("unattributed", "no rule matched"))
        aws_answers.append(dict(answers_from_audit(j, "aws", s, b), rule=rule))
    ms, tt_c, T_c = set_measures("aws", L_C, aws_answers, scope_c, src_c, edge_rule_audit, BOOT_SEED + 20)
    measures += ms
    measures.append(M("aws.abstention.quality", None, "n/a", sum(1 for a in aws_answers if a["abstention"]), "no expected-abstention labels", L_C, scope_c, src_c,
                      note="abstention quality: not measured: no expected-abstention labels", status="not measured: no expected-abstention labels"))
    demoted_c = sum(1 for a in aws_answers for c in a["claims"] if c["stated"] not in (None, c["type"]))
    measures.append(M("aws.claims_reclassified", demoted_c, "claims", sum(len(a["claims"]) for a in aws_answers), "claims whose statedClaimType differs from claimType", L_C, scope_c, src_c,
                      note="demoted to DESCRIPTIVE after the core validator refused them (reason core-validation-failed)"))
    # definition of the set
    unattrib = sum(1 for a in aws_answers if a["source"] == "unattributed")
    measures.append(M("aws.set.definition", info["kept"], "audit bundles", info["kept"],
                      "audit bundles (auditVersion present) with createdAt from 2026-11-26 to 2026-11-28, key (bundle_id, query_id)", L_C, scope_c, [W2_EB],
                      note=("scan items %d = %d audit bundles + %d evidence rows. Excluded: %d bundles created %s (Phase 14 run 8). bundle_id alone is NOT unique: %d distinct bundle ids for %d audit bundles, because a bundle id is shared by repeats of the same question, so deduping by bundleId alone would drop %d distinct queries; query_id is unique (%d). "
                            "The window-1 scan holds %d audit rows, %d of them already in the window-2 scan. By date: %s. Unattributed to a source: %d.") % (
                          info["items_in_scan"], info["audit_bundles"], info["evidence_rows"], len(info["excluded_phase14_run8"]), ",".join(info["excluded_phase14_run8"]),
                          info["distinct_bundle_ids"], info["unique_by_bundle_id_and_query_id"], info["unique_by_bundle_id_and_query_id"] - info["distinct_bundle_ids"],
                          info["unique_by_bundle_id_and_query_id"], info["w1_scan_audit_rows"], info["w1_scan_rows_already_in_w2_scan"], json.dumps(info["by_date"], sort_keys=True), unattrib)))
    U.write_json(os.path.join(out, "aws-set-definition.json"), dict(info, unattributed=unattrib, notes=notes))
    # by source
    by_src = collections.defaultdict(list)
    for a in aws_answers:
        by_src[a["source"]].append(a)
    rows_src = []
    for s in sorted(by_src):
        ans = by_src[s]
        cl = [c for a in ans for c in a["claims"]]
        t = tally(cl)
        ab = collections.Counter(a["abstention"] for a in ans if a["abstention"])
        rows_src.append([s, len(ans), sum(ab.values()), json.dumps(dict(sorted(ab.items())), sort_keys=True), len(cl), t["VERIFIED"], t["PARTIALLY_SUPPORTED"], t["UNSUPPORTED"], t["CONFLICTING"],
                         U.ratio(t["VERIFIED"], len(cl)), ans[0]["createdAt"], ans[-1]["createdAt"]])
        measures.append(M("aws.by_source.%s.claim_support_rate" % s.replace(" ", "_"), U.ratio(t["VERIFIED"], len(cl)), "share of claims", len(cl), "VERIFIED / claims, per source", L_C, scope_c, src_c,
                          note="answers %d, abstentions %s, status counts %s, createdAt %s to %s. %s" % (len(ans), json.dumps(dict(sorted(ab.items())), sort_keys=True), json.dumps(t, sort_keys=True), ans[0]["createdAt"], ans[-1]["createdAt"], SOURCE_NOTES.get(s, "")),
                          status=None if cl else "not measured: no claims in this source"))
    U.write_csv(os.path.join(out, "aws-by-source.csv"), ["source", "answers", "abstained", "abstention_reasons", "claims", "verified", "partially_supported", "unsupported", "conflicting",
                                                       "verified_rate", "first_createdAt", "last_createdAt"], rows_src)
    type_rows = []
    for sname, tt in (("local", tt_a), ("local-live", tt_b), ("aws", tt_c)):
        for t, tl in tt.items():
            type_rows.append([sname, t, sum(tl.values())] + [tl[x] for x in STATUSES])
    U.write_csv(os.path.join(out, "claims-by-type.csv"), ["label", "claim_type", "claims", "verified", "partially_supported", "unsupported", "conflicting"], type_rows)
    rules = sorted(set((a["source"], a["rule"]) for a in aws_answers))
    U.write_json(os.path.join(out, "aws-source-rules.json"), {"rules": [{"source": s, "rule": r, "answers": sum(1 for a in aws_answers if a["source"] == s and a["rule"] == r)} for s, r in rules]})
    U.write_csv(os.path.join(out, "aws-answers.csv"), ["queryId", "bundleId", "createdAt", "source", "rule", "answerStatus", "abstention", "claims"],
                [[a["queryId"], a["bundleId"], a["createdAt"], a["source"], a["rule"], a["answerStatus"], a["abstention"], len(a["claims"])] for a in aws_answers])
    U.write_csv(os.path.join(out, "claims-aws.csv"), ["set", "source", "id", "claim_index", "type", "stated_type", "status", "reason", "cites", "cites_edge"], claims_csv_rows(aws_answers))
    # reconciliation: E audit status per (mode, group) against the Phase 15 collection report
    pmg = rd_json(E_X + "02-per-mode-group.json")["cells"]
    per_q = {(r["mode"], r["group"], int(r["qidx"]), int(r["repeat"])): r for r in rd_tsv(E_X + "02-per-question.tsv")}
    q_to_ans = {a["queryId"]: a for a in aws_answers}
    e_status = {}
    for q, k in e_by_q.items():
        a = q_to_ans.get(q)
        if a:
            e_status[k] = "ABSTAIN:" + a["abstention"] if a["abstention"] else str(a["answerStatus"])
    mism = []
    for cell, d in sorted(pmg.items()):
        mode, group = cell.split("/")
        mine = collections.Counter(v for k, v in e_status.items() if k[0] == mode and k[1] == group)
        theirs = {}
        for s, n in d["auditAnswerStatus"].items():
            theirs[s if s != "null" else None] = n
        mine_stat = collections.Counter()
        for k, v in e_status.items():
            if k[0] == mode and k[1] == group:
                mine_stat[None if v.startswith("ABSTAIN:") else v] += 1
        if dict(mine_stat) != theirs:
            mism.append("%s: recomputed %s, Phase 15 %s" % (cell, dict(mine_stat), theirs))
    measures.append(M("recon.e_audit_status_per_mode_group", not mism, "boolean", len(pmg), "audit answerStatus counts per (mode, group) recomputed from the bundles, compared with 02-per-mode-group.json auditAnswerStatus",
                      L_C, scope_c, [E_X + "02-per-mode-group.json#/cells"], note=("equal in all %d cells" % len(pmg)) if not mism else "; ".join(mism)))
    # E variability between repeat 0 and repeat 1
    var_rows = []
    same = diff = 0
    for mode in ("fused", "graph", "vector"):
        for qi in range(0, 16):
            ks = [k for k in per_q if k[0] == mode and k[2] == qi]
            if not ks:
                continue
            g = ks[0][1]
            s0, s1 = e_status.get((mode, g, qi, 0)), e_status.get((mode, g, qi, 1))
            if s0 is None or s1 is None:
                var_rows.append([mode, g, qi, s0 or "NO AUDIT", s1 or "NO AUDIT", "not comparable"])
                continue
            eq = s0 == s1
            same += eq
            diff += (not eq)
            var_rows.append([mode, g, qi, s0, s1, "same" if eq else "different"])
    U.write_csv(os.path.join(out, "aws-e-repeat-variability.csv"), ["mode", "group", "question_index", "repeat0_answerStatus", "repeat1_answerStatus", "comparison"], var_rows)
    npairs = same + diff
    measures.append(M("aws.e.repeat_agreement", U.ratio(same, npairs), "share of (mode, question) pairs", npairs,
                      "answerStatus (audit; an abstention counts as ABSTAIN:reason) of repeat 0 equals repeat 1, per (mode, question_index)", L_C,
                      "experiment E, 2 repeats x 3 modes x 16 questions", [E_X + "02-per-question.tsv", E_X + "04-spend-E-per-request.tsv"],
                      note="same %d, different %d, not comparable %d. Differing pairs are listed in aws-e-repeat-variability.csv. One run per repeat: this is variability between two draws, not an interval." % (
                          same, diff, sum(1 for r in var_rows if r[5] == "not comparable")), interval=U.wilson(same, npairs, unit="answer pairs")))

    # ---- rating sheet and key
    texts = question_texts()
    # every audit bundle of the scan, including the 2 excluded Phase 14 bundles, so that every rated item links to its verdict
    aws_by_q = {j["queryId"]: answers_from_audit(j, "aws", "scan", None) for j in all_uniq.values()}
    aws_full = {j["queryId"]: j for j in all_uniq.values()}
    items, masked_same, n_sess = rating_items(aws_full, texts)
    usable = [it for it in items if it["question"]]
    skipped = [it for it in items if not it["question"]]
    usable.sort(key=lambda it: it["queryId"])
    random.Random(SHEET_SEED).shuffle(usable)
    for i, it in enumerate(usable, 1):
        it["item_id"] = "R%02d" % i
    write_sheet(os.path.join(out, "rating-sheet.csv"), usable)
    key_rows = []
    phase_of = {}
    for it in usable:
        phase14 = bool(it["createdAt"] and it["createdAt"] < "2026-11-26")
        phase_of[it["item_id"]] = "14" if phase14 else "15"
        key_rows.append([it["item_id"], phase_of[it["item_id"]], it["queryId"], it["bundleId"], it["pointer"], it["question_source"], it["createdAt"],
                         PHASE14_NOTE if phase14 else ""])
    U.write_csv(os.path.join(out, "rating-key.csv"), ["item_id", "phase", "queryId", "bundleId", "source_pointer", "question_source", "answer_createdAt", "note"], key_rows)
    lk = []
    for it in usable:
        t = it["answer"]
        lk.append((re.findall(r"\b\d{12}\b", t), re.findall(r"[\w.+-]+@[\w-]+\.[\w.-]+", t), t))
    n_dig = sum(len(x[0]) for x in lk)
    n_mail = sum(len(x[1]) for x in lk)
    if n_dig or n_mail:
        sys.stderr.write("g4: the rating texts hold %d 12-digit numbers and %d email patterns; stop\n" % (n_dig, n_mail))
        sys.exit(2)
    dup_groups = collections.Counter(it["answer"] for it in usable)
    n_dup = sum(1 for it in usable if dup_groups[it["answer"]] > 1)
    n_note_removed = sum(1 for it in usable if re.search(r"claim\(s\) were removed", it["answer"]))
    n_partial = sum(1 for it in usable if "[partially supported" in it["answer"])
    measures.append(M("rating_sheet.items", len(usable), "items", len(items), "all full answers archived from the Phase 15 AWS queries (fewer than 20 exist, so all are used), shuffled with seed %d" % SHEET_SEED,
                      L_C, "Phase 15 AWS answers with full text in the archive", [W1X + "raw-querysession-scan.json", E15 + "p15-w2-records/experiments/demo-c/14-result.json",
                                                                              W2X + "smoke-after-start-extra/job-A.json", W2X + "smoke-after-start-extra/job-B.json"],
                      note=("9 window-1 sessions (%d with answer text; masked-rows.json holds the same answers: %s), 1 block C result, 2 smoke job results. Skipped for an unrecoverable question: %d. "
                            "Items sharing identical answer text: %d. Items with an in-text verifier note ('claim(s) were removed'): %d; with '[partially supported': %d. The 48 E 'G' answer openings in 06-G-entities.json are cut at 160 characters or less and are excluded. "
                            "2 of the 9 window-1 sessions are Phase 14 run 8 answers created on 2026-11-25 (see rating-key.csv). Why only %d: the QuerySession TTL is 24 h and the human's read-only scan at about 05:15Z on 2026-11-29 found 0 items; the export was not made in time (decision H-8).") % (
                          n_sess, masked_same, len(skipped), n_dup, n_note_removed, n_partial, len(usable))))
    recovered = collections.Counter(("committed file" if not it["question_source"].startswith("reconstructed") else "reconstructed by full sha256 match, not in any committed file") for it in usable)
    measures.append(M("rating_sheet.question_recovery", dict(sorted(recovered.items())), "items", len(usable), "questionSha256 of the linked audit bundle matched against sha256 of committed question texts", L_C,
                      "rating sheet", [W2_EB], note="items by how the question text was recovered; rating-key.csv gives the source of each"))

    # ---- ratings join
    expected = [it["item_id"] for it in usable]
    ratings_text = None
    if ARGS.ratings:
        if not os.environ.get(inputcheck.OVERRIDE_ENV):
            raise SystemExit("g4: --ratings is test-only and needs SC_INPUTS_SHA256")
        with open(ARGS.ratings, "rb") as f:
            data = f.read()
        want = inputcheck.read_sums(inputcheck.inputs_sums_path()).get(RATINGS_REL)
        if want != hashlib.sha256(data).hexdigest():
            sys.stderr.write("g4: test ratings file hash differs from the override INPUTS entry\n")
            sys.exit(2)
        ratings_text = data.decode("utf-8")
    elif RATINGS_REL in ALLOWED:
        ratings_text = rd(RATINGS_REL)
    if ratings_text is None:
        for pname, pcode, pdesc in PHASES:
            n_p = sum(1 for v in phase_of.values() if v == pcode)
            for dim in ("usefulness", "clarity"):
                measures.append(M("ratings.%s.%s" % (pname, dim), None, "score 1 to 5", n_p, "n, mean, median, min, max and standard deviation of the human ratings, " + pdesc, L_C,
                                  "rating sheet, Phase %s items (%d)" % (pcode, n_p), [RATINGS_REL],
                                  note="pending human ratings: %s is not in g4.list yet. %s" % (RATINGS_REL, NOT_INDEPENDENT), status="pending human ratings"))
    else:
        got = read_ratings(ratings_text, expected)
        by_item = {it["item_id"]: it for it in usable}
        jr = []
        for iid in expected:
            it = by_item[iid]
            a = aws_by_q.get(it["queryId"])
            t = tally(a["claims"]) if a else {s: 0 for s in STATUSES}
            jr.append([iid, phase_of[iid], it["queryId"], got[iid]["usefulness"], got[iid]["clarity"], got[iid]["note"], a["answerStatus"] if a else "", a["abstention"] if a else "",
                       len(a["claims"]) if a else 0, t["VERIFIED"], t["PARTIALLY_SUPPORTED"], t["UNSUPPORTED"], t["CONFLICTING"]])
        U.write_csv(os.path.join(out, "ratings-joined.csv"), ["item_id", "phase", "queryId", "usefulness", "clarity", "note", "verifier_answerStatus", "verifier_abstention", "claims", "verified",
                                                             "partially_supported", "unsupported", "conflicting"], jr)
        # decision H-11: the items of a rating group must carry identical scores; otherwise stop
        by_row = {r[0]: r for r in jr}
        gerrs = []
        grp_rows = []
        grp_of = {}
        seen_items = []
        for gid, members in RATING_GROUPS:
            seen_items.extend(members)
            miss = [i for i in members if i not in by_row]
            if miss:
                gerrs.append("%s: items not in the sheet: %s" % (gid, ",".join(miss)))
                continue
            for dim, col in (("usefulness", 3), ("clarity", 4)):
                if len({by_row[i][col] for i in members}) != 1:
                    gerrs.append("%s: %s differs within the group: %s" % (gid, dim, ", ".join("%s=%s" % (i, by_row[i][col]) for i in members)))
            if len({by_row[i][1] for i in members}) != 1:
                gerrs.append("%s: the items are from different phases" % gid)
            if gerrs and gerrs[-1].startswith(gid):
                continue
            first = by_row[members[0]]
            grp_rows.append([gid, "/".join(members), first[1], first[3], first[4]])
            for i in members:
                grp_of[i] = gid
        if sorted(seen_items) != sorted(expected):
            gerrs.append("the groups do not cover the sheet's items exactly once")
        if gerrs:
            sys.stderr.write("g4: rating groups (decision H-11) invalid:\n  " + "\n  ".join(gerrs) + "\n")
            sys.exit(2)
        U.write_csv(os.path.join(out, "ratings-groups.csv"), ["group", "items", "phase", "usefulness", "clarity"], grp_rows)
        for pname, pcode, pdesc in PHASES:
            prow = [r for r in jr if r[1] == pcode]
            if not prow:
                continue
            grow = [g for g in grp_rows if g[2] == pcode]
            measures.append(M("ratings.%s.items" % pname, len(prow), "items", len(prow), "number of rated items, %s" % pdesc, L_C, "rating sheet, Phase %s items (%d)" % (pcode, len(prow)),
                              [RATINGS_REL], note=NOT_INDEPENDENT))
            measures.append(M("ratings.%s.independent_judgements" % pname, len(grow), "groups", len(grow),
                              "number of rating groups (decision H-11), each a set of near-identical answers with shared scores, %s" % pdesc, L_C,
                              "rating sheet, Phase %s items (%d)" % (pcode, len(prow)), [RATINGS_REL, "docs/agent-runs/phase-16/orchestrator-notes.md"],
                              note="groups: %s. %s" % ("; ".join("%s=%s" % (g[0], g[1]) for g in grow), NOT_INDEPENDENT)))
            for dim, col in (("usefulness", 3), ("clarity", 4)):
                st = stats_of([r[col] for r in prow])
                for k in ("n", "mean", "median", "min", "max", "stdev"):
                    measures.append(M("ratings.%s.%s.%s" % (pname, dim, k), st[k], "items" if k == "n" else "score 1 to 5", st["n"],
                                      "%s of the human ratings over items, %s (stdev is the sample standard deviation)" % (k, pdesc), L_C, "rating sheet, Phase %s items (%d)" % (pcode, st["n"]),
                                      [RATINGS_REL], note="one rater, no inter-rater agreement; every group counted by its items, so larger groups weigh more. " + NOT_INDEPENDENT + ("; " + PHASE14_NOTE if pcode == "14" else "")))
                gcol = 3 if dim == "usefulness" else 4
                measures.append(M("ratings.%s.%s.mean_over_groups" % (pname, dim), sum(g[gcol] for g in grow) / len(grow), "score 1 to 5", len(grow),
                                  "mean over rating groups, each group counted once (decision H-11), %s" % pdesc, L_C, "rating sheet, Phase %s groups (%d)" % (pcode, len(grow)),
                                  [RATINGS_REL, "docs/agent-runs/phase-16/orchestrator-notes.md"],
                                  note="compare with the mean over items (%.6f). %s" % (st["mean"], NOT_INDEPENDENT) + ("; " + PHASE14_NOTE if pcode == "14" else "")))
                groups = collections.defaultdict(list)
                for r in prow:
                    groups[r[6] or ("ABSTAIN:" + r[7])].append(r[col])
                for gname in sorted(groups):
                    measures.append(M("ratings.%s.%s.mean_by_verifier_status.%s" % (pname, dim, gname), sum(groups[gname]) / len(groups[gname]), "score 1 to 5", len(groups[gname]),
                                      "mean rating of the Phase %s items whose linked audit bundle has this answerStatus (or abstention)" % pcode, L_C, "rating sheet, Phase %s items" % pcode,
                                      [RATINGS_REL], note="small groups; descriptive only. " + NOT_INDEPENDENT))

    measures.append(M("rating_sheet.seed", SHEET_SEED, "seed", len(usable), "random.Random(seed).shuffle over items sorted by queryId", L_C, "rating sheet", []))
    measures.append(M("bootstrap.seed", BOOT_SEED, "seed", 0, "base seed of the cluster bootstrap intervals (set offsets 0, 10 and 20; measure offsets 0 to 3)", "local", "all sets", []))
    measures.sort(key=lambda m: m["id"])
    U.write_json(os.path.join(out, "summary.json"), measures)
    print("g4: wrote %d measures, %d rating items, to %s" % (len(measures), len(usable), GROUP_DIR))


if __name__ == "__main__":
    main()
