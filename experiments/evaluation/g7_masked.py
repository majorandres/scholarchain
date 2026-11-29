"""Masked-value audit (decision H-16), called by g7_reproducibility.py.

The Phase 15 evidence archive replaced account numbers by mask tokens (scripts/archive-evidence.sh, step 5/7; and
sc_mask_registry in scripts/lib/common.sh, used by scripts/deploy.sh and scripts/run-bounded-pipeline.sh). The
experiment collections also masked some of their own copies. In one case the mask landed inside a hash (question 11's
questionSha256, group 3, found by W1-A). This module answers two questions for the write-up:

  (a) where do mask tokens occur in the inputs of all groups, and which occurrences touch a hex digit
      (outputs masked-values.csv and masked-values-hex.csv);
  (b) which joins of the Phase 16 scripts match on a value that could carry a mask token
      (output masked-joins.csv).

THE INVENTORY OF JOINS (the JOINS table below) IS MANUAL: it was read from the code of g1_*.py to g7_*.py, g1_common.py,
g1_stats.py, g4_util.py, g6_lib.py, g7_compare.py and g7_masked.py. The line numbers are those of the scripts when the
table was written. Within-file grouping, de-duplication and sorting are not joins and are not listed; neither are
citations of a code or document line found by a text search (find_line, find_lines), which link no records. What is
computed from the data: which input files hold a mask token, how many key values of each side hold one, and, for a
masked key, whether the other side holds the same string or exactly one string that fits it when the token is read as 12
unknown characters.

Input handling: every group list (inputs/g*.list) is hash-verified through inputcheck.verify, the union of their files is
the set that is read, and that set must equal the entries of INPUTS.sha256 (otherwise the run stops). The script files
themselves are not read. Standard library only. Deterministic: sorted rows, no timestamps, no absolute paths.
"""
import csv
import glob
import hashlib
import json
import os
import re
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import inputcheck  # noqa: E402

ROOT = inputcheck.repo_root()
EVAL_REL = "experiments/evaluation"

# The mask tokens of the Phase 15 archiving.
#   <account-id>   archive-evidence.sh step 5/7 and sc_mask_registry: the caller's account number (anywhere in a file, no
#                  boundary) and every 12-digit number bounded by non-alphanumerics (the collections used a similar rule)
#   <registry>     sc_mask_registry: an ECR registry host name (NNNNNNNNNNNN.dkr.ecr.REGION.amazonaws.com)
#   <bucket:NAME>  run-bounded-pipeline.sh: a bucket name replaced by its purpose in the recorded output locations
TOKEN_RE = re.compile(rb"<account-id>|<registry>|<bucket:[A-Za-z0-9_-]+>")
HEX = set(b"0123456789abcdefABCDEF")
RUN_BREAK = re.compile(rb"[^\s\"'\\,;{}\[\]()]*$")
RUN_AFTER = re.compile(rb"^[^\s\"'\\,;{}\[\]()]*")
KEY_BEFORE = re.compile(rb"\\*\"([A-Za-z_][A-Za-z0-9_.-]*)\\*\"\s*:\s*\\*\"?$")
ACCOUNT_KEY_BEFORE = re.compile(rb"(account|owner)[A-Za-z0-9_.-]*\\*\"?\s*[:=]\s*\\*\"?[^\s\"'\\,;{}]*$", re.I)
WINDOW = 600
VALUE_HALF = 90
METHOD = "manual inventory read from the code; masked-key counts computed from the input data"


def family(tok):
    t = tok.decode("ascii")
    return "<bucket:*>" if t.startswith("<bucket:") else t


def group_lists():
    """Sorted repo-relative paths of the group list files (g0-common.list and g1 to g7)."""
    return sorted(os.path.relpath(p, ROOT).replace(os.sep, "/") for p in glob.glob(os.path.join(ROOT, EVAL_REL, "inputs", "g*.list")))


def verified_inputs():
    """({list: sorted paths}, sorted union). Every list is verified (hash) first; the union must equal INPUTS.sha256."""
    per = {}
    union = set()
    for lp in group_lists():
        per[lp] = inputcheck.verify(lp)
        union.update(per[lp])
    listed = set(inputcheck.read_sums(inputcheck.inputs_sums_path()))
    if union != listed:
        sys.stderr.write("g7_masked: the union of the group lists differs from INPUTS.sha256 (%d only in the lists, %d only in INPUTS.sha256); run inputs.py build\n"
                         % (len(union - listed), len(listed - union)))
        sys.exit(2)
    return per, sorted(union)


def _run_around(data, s, e):
    ls = data.rfind(b"\n", 0, s) + 1
    prefix = data[max(ls, s - WINDOW):s]
    run_start = RUN_BREAK.search(prefix).start()
    return prefix, run_start, prefix[run_start:], RUN_AFTER.search(data[e:e + WINDOW]).group(0)


def classify(data, s, e, tok):
    """hex-adjacent | account-context | other, for the token at data[s:e]."""
    before = data[s - 1] if s > 0 else None
    after = data[e] if e < len(data) else None
    if (before is not None and before in HEX) or (after is not None and after in HEX):
        return "hex-adjacent"
    prefix, _rs, run_head, run_tail = _run_around(data, s, e)
    low = (run_head + tok + run_tail).lower()
    if tok.startswith(b"<registry>") or b".dkr.ecr." in low or low.startswith(b"arn:") or b"arn:aws" in low:
        return "account-context"
    if ACCOUNT_KEY_BEFORE.search(prefix):
        return "account-context"
    return "other"


def field_of(data, s, e):
    prefix, run_start, _h, _t = _run_around(data, s, e)
    m = KEY_BEFORE.search(prefix[:run_start])
    return m.group(1).decode("ascii", "replace") if m else ""


def stored_value(data, s, e):
    """The maximal run of non-delimiter characters around the token, cut to a window around the token when it is long."""
    _p, _rs, head, tail = _run_around(data, s, e)
    tok = data[s:e]
    h = head.decode("utf-8", "replace")
    t = tail.decode("utf-8", "replace")
    k = tok.decode("utf-8", "replace")
    if len(h) > VALUE_HALF:
        h = "..." + h[-VALUE_HALF:]
    if len(t) > VALUE_HALF:
        t = t[:VALUE_HALF] + "..."
    return h + k + t


def write_csv(path, header, rows):
    with open(path, "w", encoding="utf-8", newline="") as f:
        w = csv.writer(f, lineterminator="\n")
        w.writerow(header)
        for r in rows:
            w.writerow(r)


# ---------------------------------------------------------------------------------------------------------
# Key extractors: the key values of one side of a join, read from the data.
#   ("json_fields", [names])   value of every field with one of these names, anywhere in the text (also inside JSON that
#                              is stored as a string, and in the DynamoDB form {"S": "..."})
#   ("json_keys",)             every JSON field name
#   ("regex", pattern)         group 1 (or the whole match) of every match
#   ("tsv_col", [names]) / ("csv_col", [names])   the values of these columns (a csv header suffix after ':' is dropped)
#   ("paths",)                 the file path of the file itself (the key is a file name)
#   ("constants", [values])    keys fixed in the code (nothing to read)
#   ("lines_sha256",)          sha256 of every non-empty, non-comment line (a key computed from question texts)
#   ("lines_matching", [text]) every line that holds one of the texts (the text pattern used to link)
# ---------------------------------------------------------------------------------------------------------
def extract(how, text, rel):
    kind = how[0]
    if kind == "json_fields":
        out = []
        for n in how[1]:
            rx = r'\\*"%s\\*"\s*:\s*(?:\{\s*\\*"S\\*"\s*:\s*)?\\*"([^"\\]*)' % re.escape(n)
            out.extend(m.group(1) for m in re.finditer(rx, text))
        return out
    if kind == "json_keys":
        return [m.group(1) for m in re.finditer(r'\\*"([^"\\]+)\\*"\s*:', text)]
    if kind == "regex":
        out = []
        for m in re.finditer(how[1], text):
            out.append(m.group(1) if m.re.groups else m.group(0))
        return out
    if kind in ("tsv_col", "csv_col"):
        rd = csv.reader(text.split("\n"), delimiter="\t" if kind == "tsv_col" else ",")
        try:
            header = [h.split(":")[0] for h in next(rd)]
        except StopIteration:
            return []
        idx = [header.index(n) for n in how[1] if n in header]
        return [row[i] for row in rd if row for i in idx if i < len(row)]
    if kind == "paths":
        return [rel]
    if kind == "constants":
        return list(how[1])
    if kind == "lines_sha256":
        return [hashlib.sha256(ln.strip().encode("utf-8")).hexdigest() for ln in text.split("\n") if ln.strip() and not ln.startswith("#")]
    if kind == "lines_matching":
        return [ln for ln in text.split("\n") if any(t in ln for t in how[1])]
    raise ValueError("unknown extractor " + kind)


def has_token(text):
    return TOKEN_RE.search(text.encode("utf-8", "replace")) is not None


# ---------------------------------------------------------------------------------------------------------
# The join inventory. MANUAL (see the module text). One entry per join:
#   id, group, script, line, where (the code text at that line), keys, left and right (repo-relative files or prefixes
#   that select input files), the extractor of each side, and `handling`: how the code deals with a masked key. The
#   outcome says "affected, handled" only when the data show a masked key AND `handling` is given.
# ---------------------------------------------------------------------------------------------------------
E15 = "docs/agent-runs/phase-15/evidence/"
W2EB = E15 + "p15-w2/dynamodb/EvidenceBundle.json"
W2RL = E15 + "p15-w2/dynamodb/RunLedger.json"
W1X = E15 + "p15-w1/experiments/w1-runtime-extra/"
W2X = E15 + "p15-w2/experiments/"
EX = W2X + "exp-e-retrieval-modes-2rep-extra/"
ERUN = W2X + "exp-e-retrieval-modes-2rep/run-20261127T192158Z-69d41a627267/"
DX = W2X + "exp-d-query-load-extra/"
FX = W2X + "exp-f-api-task-stop-extra/"
CX = W2X + "exp-c-embedding-backlog-extra/"
R4 = "modules/spark/target/w3-r4/out/run=sc-run-v1-08187dc437c8d6af50d513c6b44ed4368472efc7430096fbfdc45703cf718231/"
P5 = "docs/agent-runs/phase-05/b3-results-final/"
P15 = "experiments/results/phase-15/"
PH = "docs/agent-runs/phase-"
RUNID_ANY = r'sc-run[:-]v1[:-][^"\\\s,;]+'
QID = ("json_fields", ["queryId", "query_id"])

JOINS = []


def add(jid, group, script, line, where, keys, left, right, how_left, how_right, handling=""):
    JOINS.append({"id": jid, "group": group, "script": script, "line": line, "where": where, "keys": keys,
                  "left": left, "right": right, "how_left": how_left, "how_right": how_right, "handling": handling})


# ---- group 1 ----
add("g1-01", "1", "g1_entity_resolution.py", 151, 'ok = sums.get(name) == sha(B3 + name)', "file name",
    [P5 + "SHA256SUMS"], [P5 + "evaluation.json", P5 + "evaluation.md", P5 + "false-negatives.csv", P5 + "false-positives.csv", P5 + "labels-v2-corrected.csv", P5 + "llm-path.json", P5 + "summary.json"],
    ("regex", r"(?m)(?<=  )\S+$"), ("paths",))
add("g1-02", "1", "g1_entity_resolution.py", 439, 'got_fn = {t: sum(1 for r in fn_rows if r["kind"] == t) for t in TYPES}', "entity type (kind)",
    [P5 + "false-negatives.csv", P5 + "false-positives.csv"], [P5 + "evaluation.json"],
    ("csv_col", ["kind"]), ("constants", ["researcher", "work"]))
add("g1-03", "1", "g1_entity_resolution.py", 163, 'lab_counts[row["label"]] = lab_counts.get(row["label"], 0) + 1', "label class (match, non-match, unsure)",
    [P5 + "labels-v2-corrected.csv"], [P5 + "evaluation.json", "docs/agent-runs/phase-05/human-gate.md"],
    ("csv_col", ["label"]), ("constants", ["match", "non-match", "unsure"]))
add("g1-04", "1", "g1_entity_resolution.py", 416, 'u = s5["unresolvedRate"][t]', "entity type",
    [P5 + "summary.json", P5 + "llm-path.json"], [P5 + "evaluation.json"],
    ("json_keys",), ("constants", ["researcher", "work"]))

# ---- group 2 (the r4 export holds no mask token; the RunLedger does) ----
add("g2-01", "2", "g2_graph.py", 167, 'sums.get(R4 + "/" + p) != mfiles[p]["sha256"]', "file path (and sha256)",
    [R4 + "load-manifest.json"], [R4 + "export/neptune/", R4 + "export/evidence/"],
    ("json_fields", ["path"]), ("paths",))
add("g2-02", "2", "g2_graph.py", 310, 'fi = ids.get(src)', "vertex id (edge ~from and ~to against vertex ~id)",
    [R4 + "export/neptune/edges/"], [R4 + "export/neptune/vertices/"],
    ("csv_col", ["~from", "~to"]), ("csv_col", ["~id"]))
add("g2-03", "2", "g2_graph.py", 337, 'if key in author_pairs:', "(researcher id, work id) of an AUTHORED edge against a coauthor edge's supporting work",
    [R4 + "export/neptune/edges/AUTHORED"], [R4 + "export/evidence/coauthor/"],
    ("csv_col", ["~from", "~to"]), ("json_fields", ["src", "dst"]))
add("g2-04", "2", "g2_graph.py", 456, 'idx = eidx.get(k)', "edge id (evidence shard line against COAUTHORED_WITH edge row)",
    [R4 + "export/evidence/coauthor/"], [R4 + "export/neptune/edges/COAUTHORED_WITH"],
    ("json_fields", ["edgeId"]), ("csv_col", ["~id"]))
add("g2-05", "2", "g2_graph.py", 360, 'wc = wcode.get(win)', "window label",
    [R4 + "export/neptune/edges/COAUTHORED_WITH", R4 + "export/evidence/coauthor/"], [R4 + "load-manifest.json"],
    ("csv_col", ["window"]), ("json_fields", ["label"]))
add("g2-06", "2", "g2_graph.py", 341, 'work_year.get(ti, -2)', "work vertex id (AUTHORED ~to against Work ~id)",
    [R4 + "export/neptune/edges/AUTHORED"], [R4 + "export/neptune/vertices/Work"],
    ("csv_col", ["~to"]), ("csv_col", ["~id"]))
add("g2-07", "2", "g2_graph.py", 497, 'widx = ids.get(w)', "work id (supporting work of a coauthor edge against Work vertex)",
    [R4 + "export/evidence/coauthor/"], [R4 + "export/neptune/vertices/Work"],
    ("json_fields", ["supportingWorkIds"]), ("csv_col", ["~id"]))
add("g2-08", "2", "g2_graph.py", 555, 'for vid, i in ids.items():', "vertex id (every vertex against the endpoints of all edges)",
    [R4 + "export/neptune/vertices/"], [R4 + "export/neptune/edges/"],
    ("csv_col", ["~id"]), ("csv_col", ["~from", "~to"]))
add("g2-09", "2", "g2_graph.py", 600, 'tgt = derived_to.get(widx)', "work vertex id (sampled supporting work against DERIVED_FROM and the dblp source key)",
    [R4 + "export/evidence/coauthor/"], [R4 + "export/neptune/edges/DERIVED_FROM", R4 + "export/neptune/vertices/Work"],
    ("json_fields", ["supportingWorkIds"]), ("csv_col", ["~from", "sourceWorkIds"]))
add("g2-10", "2", "g2_graph.py", 618, 'cnt = report["counters"]', "export-report counter name (for example export.vertices[label=Work])",
    [R4 + "export/export-report.json"], [R4 + "export/neptune/"],
    ("json_keys",), ("constants", ["export.vertices[label=*]", "export.edges[label=*]"]))
add("g2-11", "2", "g2_graph.py", 577, 'snap_ok_id = snapshot_row.get("~id") == run_id', "run id (DatasetSnapshot vertex against the manifest)",
    [R4 + "export/neptune/vertices/DatasetSnapshot"], [R4 + "load-manifest.json"],
    ("csv_col", ["~id"]), ("json_fields", ["runId"]))
add("g2-12", "2", "g2_graph.py", 690, 'named = [j + 1 for j in list(range(lo - 1, hi))', "spec name (coverage-map lines against spec files)",
    [PH + "11/coverage-map.md"],
    ["modules/spark/src/test/scala/org/scholarchain/spark/", "tests/integration/KnownGraphReadSpec.scala"],
    ("regex", r"\w+Spec"), ("paths",))
add("g2-13", "2", "g2_graph.py", 695, 'pat = re.compile(r"Test run', "spec name (sbt log lines against spec names)",
    [E15 + "p15-demo/experiments/block-a/07-sbt-check.log"], ["modules/spark/src/test/scala/org/scholarchain/spark/", "tests/integration/KnownGraphReadSpec.scala"],
    ("regex", r"Test run .*\.(\w+Spec) finished"), ("paths",))
add("g2-14", "2", "g2_graph.py", 713, 'if rid.startswith("sc-run:v1:2966a78ff0e0")', "run id prefix and stage name (RunLedger item against the 50k run)",
    [W2RL], ["docs/agent-runs/phase-15/human-approvals.md"],
    ("regex", r'sc-run:v1:[^"\\\s]+'), ("regex", r"sc-run:v1:[0-9a-f]{12}"))
add("g2-15", "2", "g2_graph.py", 1027, 'r["runIdPrefix"].startswith("sc-run:v1:29e274d2eb")', "run id prefix (approvals line 163 against the RunLedger verify item)",
    ["docs/agent-runs/phase-15/human-approvals.md"], [W2RL],
    ("regex", r"sc-run:v1:[0-9a-f]{10}"), ("regex", r'sc-run:v1:[^"\\\s]+'))

# ---- group 3 ----
add("g3-01", "3", "g3_retrieval.py", 88, 'qsha = {hashlib.sha256', "question text (sha256) and the T number of a header line against the question index",
    ["load-tests/questions-e.txt"], ["load-tests/questions-e.txt"],
    ("lines_sha256",), ("lines_sha256",))
add("g3-02", "3", "g3_retrieval.py", 156, 'b["_qidx"] = qidx_of(b["questionSha256"])', "questionSha256 of an audit bundle against the sha256 of a question line",
    [EX + "05-audit-scan-masked.json"], ["load-tests/questions-e.txt"],
    ("json_fields", ["questionSha256"]), ("lines_sha256",),
    "the masked hash is read as a pattern with the token as 12 unknown characters and must match exactly one question hash (qidx_of, W1-A)")
add("g3-03", "3", "g3_retrieval.py", 169, 'cands = [b for b in bkeyed.get((r["mode"], r["qidx"]), [])', "(retrieval mode, question index) plus a time window; the question index of a bundle comes from join g3-02",
    [ERUN + "metrics/"], [EX + "05-audit-scan-masked.json"],
    ("tsv_col", ["retrieval_mode", "question_index"]), ("json_fields", ["retrievalMode"]))
add("g3-04", "3", "g3_retrieval.py", 191, 'e = d06.get(k)', "(question index, mode, repeat) of a linked bundle against a 06b row",
    [ERUN + "metrics/"], [EX + "06b-T-entities.json"],
    ("tsv_col", ["question_index", "retrieval_mode"]), ("json_fields", ["qidx", "mode", "repeat"]))
add("g3-05", "3", "g3_retrieval.py", 212, 'm = [r for r in t_requests if r["mode"] == row["mode"]', "(mode, question index, repeat) of the per-question table against the request files",
    [EX + "02-per-question.tsv"], [ERUN + "metrics/"],
    ("tsv_col", ["mode", "qidx", "repeat"]), ("tsv_col", ["retrieval_mode", "question_index"]))
add("g3-06", "3", "g3_retrieval.py", 248, 'rk = (keys.index(tkey) + 1) if tkey in keys else None', "target vector key (header line of the questions file) against the returned entry keys",
    ["load-tests/questions-e.txt"], [EX + "05-audit-scan-masked.json"],
    ("regex", r"researcher-profile:\S+"), ("json_fields", ["key"]))
add("g3-07", "3", "g3_retrieval.py", 250, 'fnd = b is not None and target_id(tkey) in b["resolvedResearcherIds"]', "target researcher id (header line) against resolvedResearcherIds of the bundle",
    ["load-tests/questions-e.txt"], [EX + "05-audit-scan-masked.json"],
    ("regex", r"researcher-profile:(\S+):all"), ("regex", r'\\*"resolvedResearcherIds\\*"\s*:\s*\[[^\]]*\]'))

# ---- group 4 ----
add("g4-01", "4", "g4_answers.py", 212, 'q = bench[b["id"]]', "benchmark question id (replay log block against benchmark-v1)",
    ["modules/rag/target/p9-w4-r1-replay.log"], ["modules/rag/src/test/resources/benchmark/benchmark-v1.jsonl"],
    ("regex", r"(?m)^\[(b\d+)\]"), ("json_fields", ["id"]))
add("g4-02", "4", "g4_answers.py", 239, 'ev = {e["evidenceId"]: e["evidenceType"] for e in j.get("evidence", [])}', "evidenceId (a claim's evidenceIds against the evidence list of its own bundle)",
    [W2EB, "modules/rag/target/ask-audit/tables/EvidenceBundle.jsonl"], [W2EB, "modules/rag/target/ask-audit/tables/EvidenceBundle.jsonl"],
    ("regex", r'\\*"evidenceIds\\*"\s*:\s*\[[^\]]*\]'), ("json_fields", ["evidenceId"]))
add("g4-03", "4", "g4_answers.py", 569, 'cands = texts.get(it["questionSha256"], []) if j else []', "questionSha256 of an audit bundle against the sha256 of a committed question text",
    [W2EB], ["load-tests/questions-default.txt", "load-tests/questions-e.txt", E15 + "p15-w1-records/experiments/a-questions.txt"],
    ("json_fields", ["questionSha256"]), ("lines_sha256",),
    "the masked hash is read as a pattern with the token as 12 unknown characters and must match exactly one question hash")
add("g4-04", "4", "g4_answers.py", 311, 'w1_dups = sum(1 for k in w1_audit if k in uniq)', "(bundle_id, query_id) of the window-1 scan against the window-2 scan",
    [W1X + "raw-evidencebundle-scan.json"], [W2EB],
    ("json_fields", ["bundle_id", "query_id"]), ("json_fields", ["bundle_id", "query_id"]))
add("g4-05", "4", "g4_answers.py", 349, 'key = idem.get(q, "")', "queryId (window-1 audit rows against the query sessions, then against the audit bundles of the scan)",
    [W1X + "audit-per-query.json", W1X + "raw-querysession-scan.json"], [W2EB],
    QID, QID)
add("g4-06", "4", "g4_answers.py", 358, 'if r["queryId"] in by_q:', "queryId (experiment E spend row against the audit bundles of the scan)",
    [EX + "04-spend-E-per-request.tsv"], [W2EB],
    ("tsv_col", ["queryId"]), QID,
    "a spend row whose queryId is not in the scan is linked to an unattributed bundle by the nearest request start time inside the E run window (5 s tolerance), join g4-07; group 4 measure aws.e.masked_queryid_fallback_agrees_with_wildcard shows the wildcard match equals that bundle (2 of 2), and masked-key-resolution.csv lists each key")
add("g4-07", "4", "g4_answers.py", 377, 'd = abs(_secs(ca[:23]) - _secs(st[:23]))', "start time of an E request against the createdAt of an unattributed bundle (fallback of g4-06)",
    [EX + "02-per-question.tsv"], [W2EB],
    ("tsv_col", ["start_utc"]), ("json_fields", ["createdAt"]))
add("g4-08", "4", "g4_answers.py", 394, 'qs = by_created.get(r["auditCreatedAt"], [])', "createdAt (experiment D job row against the audit bundles)",
    [DX + "04-jobs-per-request.tsv"], [W2EB],
    ("tsv_col", ["auditCreatedAt"]), ("json_fields", ["createdAt"]))
add("g4-09", "4", "g4_answers.py", 399, 'q = r.get("queryId")', "queryId (experiment F job rows and bundle window against the audit bundles)",
    [FX + "11-job-rows.json", FX + "11-bundles-window.json"], [W2EB],
    QID, QID)
add("g4-10", "4", "g4_answers.py", 409, 'put(p["queryId"], "smoke (window 2)"', "queryId (smoke and block C results against the audit bundles); smoke record time against createdAt",
    [W2X + "smoke-after-start-extra/", E15 + "p15-w2-records/experiments/demo-c/14-result.json", E15 + "p15-w2-records/experiments/smoke-p15-w2/smoke-record.json"], [W2EB],
    ("json_fields", ["queryId", "createdUtc"]), ("json_fields", ["queryId", "query_id", "createdAt"]))
add("g4-11", "4", "g4_answers.py", 555, 'same = sorted(jobs) == sorted(mjobs)', "queryId (query-session scan against the masked copy of the rows)",
    [W1X + "raw-querysession-scan.json"], [W1X + "masked-rows.json"],
    QID, QID)
add("g4-12", "4", "g4_answers.py", 565, 'j = aws_by_q.get(it["queryId"])', "queryId (rating item against the audit bundle)",
    [W1X + "raw-querysession-scan.json", E15 + "p15-w2-records/experiments/demo-c/14-result.json", W2X + "smoke-after-start-extra/"], [W2EB],
    QID, QID)
add("g4-13", "4", "g4_answers.py", 825, 'mine = collections.Counter(v for k, v in e_status.items()', "(mode, group) cell name (02-per-mode-group.json against the E answers)",
    [EX + "02-per-mode-group.json"], [EX + "02-per-question.tsv"],
    ("regex", r'"((?:fused|graph|vector)/[A-Z])"'), ("tsv_col", ["mode", "group"]))
add("g4-14", "4", "g4_answers.py", 846, 's0, s1 = e_status.get((mode, g, qi, 0))', "(mode, group, question index, repeat) of the per-question table against the linked E answers",
    [EX + "02-per-question.tsv"], [EX + "04-spend-E-per-request.tsv"],
    ("tsv_col", ["mode", "group", "qidx", "repeat"]), ("tsv_col", ["mode", "group", "qidx", "repeat"]))
add("g4-15", "4", "g4_answers.py", 930, 'got = read_ratings(ratings_text, expected)', "item_id (the human's ratings file against the rating sheet)",
    ["docs/agent-runs/phase-16/human-ratings.csv"], [],
    ("csv_col", ["item_id"]), ("constants", []))
add("g4-16", "4", "g4_answers.py", 942, 'by_row = {r[0]: r for r in jr}', "item_id (the H-11 rating groups against the rated items)",
    ["docs/agent-runs/phase-16/human-ratings.csv"], [],
    ("csv_col", ["item_id"]), ("constants", ["R01", "R02", "R03", "R04", "R05", "R06", "R07", "R08", "R09", "R10", "R11", "R12"]))

# ---- group 5 ----
add("g5-01", "5", "g5_performance.py", 141, 'csv15 = {int(r["concurrency"]): r for r in rd_csv', "concurrency level (raw request files against the Phase 15 derived tables)",
    [W2X + "exp-d-query-load/"], [P15 + "derived/d-per-level.csv", DX + "02-per-level-stats.json"],
    ("paths",), ("csv_col", ["concurrency"]))
add("g5-02", "5", "g5_performance.py", 218, 'gw_app = gw.get("429|190")', "status and response length of the gateway log (429|190, 429|31)",
    [W2X + "exp-d-query-load/"], [DX + "03-gateway-attribution.json"],
    ("tsv_col", ["http_status"]), ("json_keys",))
add("g5-03", "5", "g5_performance.py", 273, 'an = [k for k in alarms if "AlarmHigh" in k][0]', "alarm name and scaling-activity text (experiment C records against the alarm history)",
    [CX + "02-polls.jsonl", W2X + "exp-c-embedding-backlog/run-20261127T193336Z-60cd923344d3/metrics/events.jsonl"], [CX + "05-alarm-history.json"],
    ("json_fields", ["event", "description"]), ("json_keys",))
add("g5-04", "5", "g5_performance.py", 360, 'd15 = {r["interval"]: float(r["seconds"])', "interval label (recomputed durations against the Phase 15 derived table)",
    [CX + "05-alarm-history.json"], [P15 + "derived/c-scale-durations.csv"],
    ("json_keys",), ("csv_col", ["interval"]))
add("g5-05", "5", "g5_performance.py", 480, 'if "de366061ad9a" in x["stream"]', "task id (log stream name of the api log against the replacement task)",
    [FX + "04-api-log.json"], [FX + "02-ecs-describe-tasks.json"],
    ("json_fields", ["stream"]), ("regex", r"task/[^/\"\\]+/([^\"\\]+)"))
add("g5-06", "5", "g5_performance.py", 514, 'inflight = [j for j in a2 if ts(j["createdAt"]) < stopping', "attempt and source of a job row; job creation time against the task stop time",
    [FX + "11-job-rows.json"], [FX + "02-ecs-describe-tasks.json"],
    ("json_fields", ["attempt", "source"]), ("json_fields", ["stopCode", "stoppingAt"]))
add("g5-07", "5", "g5_performance.py", 551, 'f15 = {r["label"]: r for r in rd_csv(P15 + "derived/f-outage-and-jobs.csv")}["F2"]', "run label F2 (derived table against the F-api records)",
    [P15 + "derived/f-outage-and-jobs.csv"], [W2X + "exp-f-api-task-stop/"],
    ("csv_col", ["label"]), ("paths",))
add("g5-08", "5", "g5_performance.py", 552, 'l_out = find_line(SUMMARY15, "Outage: first gateway 500 to first 200")', "phrase (the Phase 15 summary line that states the outage figures)",
    [FX + "03-apigw-access-log.json", FX + "02-ecs-describe-tasks.json"], [P15 + "summary.md"],
    ("constants", ["Outage: first gateway 500 to first 200"]), ("lines_matching", ["Outage: first gateway 500 to first 200"]))
add("g5-09", "5", "g5_performance.py", 612, 'p15 = {r["label"]: r for r in rd_csv(P15 + "derived/emr-run-summary.csv")}', "run label A, B2, B4 (raw EMR records against the derived run summary)",
    [E15 + "p15-w1/experiments/exp-a-baseline/", W2X + "exp-b-scale-2core/", W2X + "exp-b-scale-4core/"], [P15 + "derived/emr-run-summary.csv"],
    ("paths",), ("csv_col", ["label"]))
add("g5-10", "5", "g5_performance.py", 615, 's15[r["label"]][r["step"]] = float(r["seconds"])', "(run label, EMR step name) of emr-steps.json against the derived steps table",
    [E15 + "p15-w1/experiments/exp-a-baseline/", W2X + "exp-b-scale-2core/", W2X + "exp-b-scale-4core/"], [P15 + "derived/emr-steps.csv"],
    ("json_fields", ["Name"]), ("csv_col", ["step"]))
add("g5-11", "5", "g5_performance.py", 656, 'n = find_line(COSTLOG, cl[name])', "phrase (the cost-log line of a run, found by its wording)",
    [W2X + "exp-c-embedding-backlog/", W2X + "exp-d-query-load/", W2X + "exp-e-retrieval-modes-2rep/", W2X + "exp-f-api-task-stop/"], ["docs/agent-runs/phase-15/cost-log.md"],
    ("constants", ["A's cluster about 1.1 h x 3 x $0.24", "B-2core cluster about 15:05Z to 16:15Z", "B-4core cluster about 16:15Z to 17:28Z", "C about 1 h of runtime 0.43"]),
    ("lines_matching", ["A's cluster about 1.1 h x 3 x $0.24", "B-2core cluster about 15:05Z to 16:15Z", "B-4core cluster about 16:15Z to 17:28Z", "C about 1 h of runtime 0.43"]))

# ---- group 6 (Markdown run records; keys are phase numbers, agent names, file names and decision lines) ----
AGENT_RX = r"[a-z]+(?:-[a-z]+)*-(?:engineer|reviewer|responder|updater)"
A_LIST = ["@g6.list::.md"]
add("g6-01", "6", "g6_factory.py", 107, 'return (L.agent_from_owner(d["lines"]) or L.agent_from_filename', "agent name (OWNER line or file name of a report)",
    A_LIST, A_LIST, ("regex", r"(?m)^OWNER:\s*(\S+)"), ("regex", AGENT_RX))
add("g6-02", "6", "g6_factory.py", 143, 'cat = L.owner_category(oval, agent)', "agent name (BLOCKED-ON OWNER value against the reporting agent)",
    A_LIST, A_LIST, ("regex", r"(?m)^BLOCKED-ON OWNER:\s*(.+)$"), ("regex", AGENT_RX))
add("g6-03", "6", "g6_factory.py", 310, '(pair_rep if L.is_repair_name(d["base"]) else pair_init)[(d["phase"], a)].append(d)', "(phase, agent) of an initial report against the repair report of the same agent",
    A_LIST, A_LIST, ("regex", AGENT_RX), ("regex", AGENT_RX))
add("g6-04", "6", "g6_factory.py", 318, 'review_hits[(d["phase"], a)] += 1', "(phase, agent) named in a finding row of a REQUEST_CHANGES review against the units",
    A_LIST, A_LIST, ("regex", AGENT_RX), ("regex", AGENT_RX))
add("g6-05", "6", "g6_factory.py", 263, 'gate = next((d for d in docs if d["phase"] == p and d["top"] and d["kind"] == "human-gate"), None)', "phase number (folder name) of the human gate, reports and counts",
    A_LIST, A_LIST, ("paths",), ("paths",))
add("g6-06", "6", "g6_factory.py", 272, 'nums = L.repair_numbers_in_names', "phase (decision line of the gate against repair-NN in file names)",
    A_LIST, A_LIST, ("regex", r"repair-\d+"), ("paths",))
add("g6-07", "6", "g6_factory.py", 297, 'bad_keys = sorted(k for k in human5 if k not in human_slots)', "(count_id, phase, agent) of the human's counts file against the script's own slots",
    ["docs/agent-runs/phase-16/human-factory-counts.csv"], [],
    ("csv_col", ["count_id", "phase", "agent"]), ("constants", ["5/5/ALL", "5/14/ALL", "5/15/ALL"]))
add("g6-08", "6", "g6_lib.py", 9, 'PHASE_PATH = re.compile', "phase number in the path (a file belongs to the phase of its folder)",
    A_LIST, [], ("paths",), ("constants", []))

# ---- group 7 ----
add("g7-01", "7", "g7_reproducibility.py", 133, 'by_nn_a = {n[:2]: n for n in names_a}', "two-digit file number prefix (2-core extra files against 4-core extra files)",
    [W2X + "exp-b-scale-2core-extra/"], [W2X + "exp-b-scale-4core-extra/"], ("paths",), ("paths",))
add("g7-02", "7", "g7_reproducibility.py", 144, 'rel_a = {p[len(ra) + 1:]: p for p in PATHS if p.startswith(ra + "/")}', "path relative to the run folder (2-core run against 4-core run)",
    [W2X + "exp-b-scale-2core/"], [W2X + "exp-b-scale-4core/"], ("paths",), ("paths",))
add("g7-03", "7", "g7_compare.py", 89, 'keys = sorted(set(a) | set(b))', "JSON path of a leaf (2-core file against its 4-core file)",
    [W2X + "exp-b-scale-2core-extra/", W2X + "exp-b-scale-2core/"], [W2X + "exp-b-scale-4core-extra/", W2X + "exp-b-scale-4core/"],
    ("json_keys",), ("json_keys",))
add("g7-04", "7", "g7_reproducibility.py", 103, 'pr = plans.get(name)', "planName (deploy record against the plan record of the same name)",
    ["docs/agent-runs/phase-14/evidence/phase-14-close/records/deploy-record.json", E15 + "p15-w1/records/deploy-record.json", E15 + "p15-w2/records/deploy-record.json",
     E15 + "p15-w1-records/experiments/", E15 + "p15-w2-records/experiments/"],
    ["docs/agent-runs/phase-14/evidence/phase-14-close/plans/", E15 + "p15-w1/plans/", E15 + "p15-w2/plans/"],
    ("json_fields", ["planName"]), ("regex", r"(?m)^name=(.+)$"))
add("g7-05", "7", "g7_reproducibility.py", 228, 'support = [p for p in PATHS if os.path.basename(p).startswith("deploy-record")', "file name (deploy-record*.json among the inputs)",
    [E15 + "p15-w1-records/experiments/", E15 + "p15-w2-records/experiments/"], [E15 + "p15-w1/records/", E15 + "p15-w2/records/"], ("paths",), ("paths",))
add("g7-06", "7", "g7_reproducibility.py", 212, 'row08 = next((r for r in file_rows if r[0] == "extra/08"), None)', "pair id extra/08 (comparison row against the cited Phase 15 check)",
    [W2X + "exp-b-scale-4core-extra/08-export-report.json"], [W2X + "exp-b-scale-4core-extra/15-determinism-b4-vs-b2.txt"],
    ("constants", ["extra/08"]), ("lines_matching", ["Export report:"]))
add("g7-07", "7", "g7_reproducibility.py", 194, 'm = re.match(r"Export report:', "line prefix (the Phase 15 determinism file against the figures it is compared with)",
    [W2X + "exp-b-scale-4core-extra/15-determinism-b4-vs-b2.txt"], [W2X + "exp-b-scale-4core-extra/08-export-report.json"],
    ("lines_matching", ["Export report:", "Differing leaves", "OVERALL"]), ("constants", ["leaves", "differing leaves"]))


LIST_FILES = {}


def select(paths, prefixes):
    """Files selected by exact path, by path prefix, or by '@gN.list' (the files of that group list), each with an
    optional '::SUFFIX' that keeps only the files ending in the suffix."""
    out = []
    for pre in prefixes:
        pre, _, suffix = pre.partition("::")
        if pre.startswith("@"):
            pool = LIST_FILES[EVAL_REL + "/inputs/" + pre[1:]]
            out.extend(p for p in pool if p.endswith(suffix))
            continue
        for p in paths:
            if (p == pre or p.startswith(pre)) and p.endswith(suffix):
                out.append(p)
    return sorted(set(out))


def _keys_of(files, how, text_of):
    keys = []
    for rel in files:
        keys.extend(extract(how, text_of(rel), rel))
    return keys


def _wild(masked):
    """Regex for a masked key: the account token read as 12 unknown characters. None for other tokens."""
    if "<registry>" in masked or "<bucket:" in masked:
        return None
    return re.compile(".{12}".join(re.escape(p) for p in masked.split("<account-id>")), re.S)


def resolution(masked_keys, other_keys):
    """(identical on the other side, exactly one wildcard match, no match or several) for a list of masked key values."""
    other = set(other_keys)
    ident = one = none = 0
    for k in masked_keys:
        if k in other:
            ident += 1
            continue
        rx = _wild(k)
        hits = [o for o in other if rx.fullmatch(o)] if rx is not None else []
        if len(hits) == 1:
            one += 1
        else:
            none += 1
    return ident, one, none


def masked_key_details(j, side, other, files, text_of):
    """One row per masked key value of one side: file, location, value, number of wildcard matches on the other side, the match."""
    other_keys = set(_keys_of(files[other], j["how_" + other], text_of))
    out = []
    for rel in files[side]:
        text = text_of(rel)
        if not has_token(text):
            continue
        cursor = {}
        for k in extract(j["how_" + side], text, rel):
            if not has_token(k):
                continue
            pos = text.find(k, cursor.get(k, 0))
            cursor[k] = pos + 1
            loc = "line %d col %d" % (text.count("\n", 0, pos) + 1, pos - (text.rfind("\n", 0, pos) + 1) + 1)
            rx = _wild(k)
            hits = sorted(o for o in other_keys if rx.fullmatch(o)) if rx is not None else []
            out.append([j["id"], rel, loc, k, len(hits), hits[0] if len(hits) == 1 else ""])
    return out


def join_rows(all_paths, token_files, text_of, details):
    rows = []
    for j in JOINS:
        res = {}
        files = {s: select(all_paths, j[s]) for s in ("left", "right")}
        for side in ("left", "right"):
            how = j["how_" + side]
            tf = [f for f in files[side] if f in token_files]
            ks = _keys_of(tf, how, text_of)
            masked = [k for k in ks if has_token(k)]
            res[side] = {"n_files": len(files[side]), "n_tok": len(tf), "examined": len(ks), "masked": masked}
        exposed = res["left"]["n_tok"] > 0 or res["right"]["n_tok"] > 0
        n_masked = len(res["left"]["masked"]) + len(res["right"]["masked"])
        ident = one = none = 0
        for side, other in (("left", "right"), ("right", "left")):
            if res[side]["masked"]:
                other_keys = _keys_of(files[other], j["how_" + other], text_of)
                a, b, c = resolution(res[side]["masked"], other_keys)
                ident += a
                one += b
                none += c
        if not exposed:
            outcome = "not exposed"
        elif n_masked == 0:
            outcome = "exposed, no masked key"
        elif j["handling"]:
            outcome = "affected, handled (%s)" % j["handling"]
        else:
            outcome = "affected, unhandled"
        if outcome.startswith("affected"):
            for side, other in (("left", "right"), ("right", "left")):
                if res[side]["masked"]:
                    details.extend(masked_key_details(j, side, other, files, text_of))
        rows.append([j["group"], j["script"], j["line"], j["keys"], "; ".join(j["left"]) or "(constants in the code)", "; ".join(j["right"]) or "(constants in the code)",
                     "yes" if exposed else "no",
                     "%d of %d" % (res["left"]["n_tok"], res["left"]["n_files"]), "%d of %d" % (res["right"]["n_tok"], res["right"]["n_files"]),
                     len(res["left"]["masked"]), len(res["right"]["masked"]), res["left"]["examined"], res["right"]["examined"],
                     outcome, ident if n_masked else "", one if n_masked else "", none if n_masked else "", j["id"], j["where"], METHOD])
    return rows


JOIN_HEADER = ["group", "script", "line", "key_fields", "left_input", "right_input", "any_input_has_mask_token",
               "left_files_with_token", "right_files_with_token", "left_masked_key_values", "right_masked_key_values",
               "left_key_values_examined_in_files_with_token", "right_key_values_examined_in_files_with_token", "outcome",
               "masked_keys_identical_on_other_side", "masked_keys_with_one_wildcard_match_on_other_side",
               "masked_keys_without_a_single_match_on_other_side", "join_id", "code_text", "inventory_method"]


def run(out_dir):
    """Write masked-values.csv, masked-values-hex.csv and masked-joins.csv; return the figures for summary.json."""
    per, union = verified_inputs()
    LIST_FILES.update(per)
    cache = {}

    def text_of(rel):
        if rel not in cache:
            with open(os.path.join(ROOT, rel), "rb") as f:
                cache[rel] = f.read().decode("utf-8", "replace")
            if len(cache) > 30:
                cache.pop(next(iter(cache)))
        return cache[rel]

    counts = {}
    hex_rows = []
    total = 0
    token_files = set()
    for rel in union:
        with open(os.path.join(ROOT, rel), "rb") as f:
            data = f.read()
        hits = [(m.start(), m.end(), m.group(0)) for m in TOKEN_RE.finditer(data)]
        if not hits:
            continue
        token_files.add(rel)
        for (s, e, tok) in hits:
            total += 1
            ctx = classify(data, s, e, tok)
            fam = family(tok)
            counts[(rel, fam, ctx)] = counts.get((rel, fam, ctx), 0) + 1
            if ctx == "hex-adjacent":
                line_no = data.count(b"\n", 0, s) + 1
                col = s - (data.rfind(b"\n", 0, s) + 1) + 1
                hex_rows.append([rel, line_no, col, field_of(data, s, e), stored_value(data, s, e)])
    write_csv(os.path.join(out_dir, "masked-values.csv"), ["file", "token", "context", "count"],
              [[k[0], k[1], k[2], v] for k, v in sorted(counts.items())])
    hex_rows.sort(key=lambda r: (r[0], r[1], r[2]))
    write_csv(os.path.join(out_dir, "masked-values-hex.csv"), ["file", "location", "field_name", "masked_value_as_stored"],
              [[r[0], "line %d col %d" % (r[1], r[2]), r[3], r[4]] for r in hex_rows])
    by_ctx = {}
    by_tok = {}
    for (rel, fam, ctx), v in counts.items():
        by_ctx[ctx] = by_ctx.get(ctx, 0) + v
        by_tok[fam] = by_tok.get(fam, 0) + v
    details = []
    rows = join_rows(union, token_files, text_of, details)
    rows.sort(key=lambda r: (r[0], r[1], int(r[2]), r[17]))
    write_csv(os.path.join(out_dir, "masked-joins.csv"), JOIN_HEADER, rows)
    details.sort(key=lambda r: (r[0], r[1], r[2], r[3]))
    write_csv(os.path.join(out_dir, "masked-key-resolution.csv"),
              ["join_id", "file", "location", "masked_value_as_stored", "full_values_matching_on_other_side", "matched_full_value"], details)
    n_unique = sum(1 for d in details if d[4] == 1)
    affected = [r for r in rows if r[13].startswith("affected")]
    return {"files_scanned": len(union), "lists_verified": len(per), "files_with_token": len(token_files), "occurrences": total,
            "by_context": dict(sorted(by_ctx.items())), "by_token": dict(sorted(by_tok.items())),
            "hex_adjacent": len(hex_rows), "hex_files": sorted({r[0] for r in hex_rows}),
            "keys_resolved_uniquely": n_unique, "keys_resolved_total": len(details),
            "joins": len(rows), "joins_exposed": sum(1 for r in rows if r[6] == "yes"),
            "joins_affected": len(affected), "affected": [[r[17], r[0], r[1], r[2], r[9] + r[10], r[13]] for r in affected],
            "only_w1a_affected": bool(affected) and all(r[17] == "g3-02" for r in affected),
            "outcomes": dict(sorted(_count(r[13].split(" (")[0] for r in rows).items()))}


def _count(it):
    d = {}
    for x in it:
        d[x] = d.get(x, 0) + 1
    return d
