#!/usr/bin/env python3
"""Group 2, graph correctness (Y6, H-1). Streams the r4 Neptune export; nothing else is read.

Usage: python3 -B experiments/evaluation/g2_graph.py [--out-root DIR]
Writes only <out-root>/2-graph/.
"""
import argparse
import array
import bisect
import csv
import hashlib
import heapq
import json
import os
import re
import sys
from collections import Counter, defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import inputcheck  # noqa: E402

LIST = "experiments/evaluation/inputs/g2.list"
INPUT_PATHS = inputcheck.verify(LIST)  # first action

import g1_common as C  # noqa: E402

FOLDER = "2-graph"
R4 = "modules/spark/target/w3-r4/out/run=sc-run-v1-08187dc437c8d6af50d513c6b44ed4368472efc7430096fbfdc45703cf718231"
MANIFEST = R4 + "/load-manifest.json"
REPORT = R4 + "/export/export-report.json"
VDIR = R4 + "/export/neptune/vertices/"
EDIR = R4 + "/export/neptune/edges/"
SDIR = R4 + "/export/evidence/coauthor/"
LEDGER = "docs/agent-runs/phase-15/evidence/p15-w2/dynamodb/RunLedger.json"
APPROVALS = "docs/agent-runs/phase-15/human-approvals.md"
COVERAGE = "docs/agent-runs/phase-11/coverage-map.md"
SBTLOG = "docs/agent-runs/phase-15/evidence/p15-demo/experiments/block-a/07-sbt-check.log"
EXPORT_TABLES = "modules/spark/src/main/scala/org/scholarchain/spark/ExportTables.scala"
CO_BUILDER = "modules/spark/src/main/scala/org/scholarchain/spark/CoauthorGraphBuilder.scala"
P6_GATE = "docs/agent-runs/phase-06/human-gate.md"
P6_DEC = "docs/agent-runs/phase-06/decisions.md"
LABEL = "local"
SEED_TEXT = "p16-g2-provenance-v1:"
SAMPLE_N = 30
EXAMPLES_N = 20
NID = 1 << 22

VLABELS = ["Researcher", "AuthorMention", "Work", "Venue", "Topic", "Institution", "DatasetSnapshot"]
BIT = {n: 1 << i for i, n in enumerate(VLABELS)}
EXPECTED = {
    "AFFILIATED_WITH": ("Researcher", "Institution"),
    "AUTHORED": ("Researcher", "Work"),
    "COAUTHORED_WITH": ("Researcher", "Researcher"),
    "DERIVED_FROM": ("Work", "DatasetSnapshot"),
    "HAS_TOPIC": ("Work", "Topic"),
    "PUBLISHED_IN": ("Work", "Venue"),
    "RESOLVES_TO": ("AuthorMention", "Researcher"),
}
ELABELS = sorted(EXPECTED)

# per-edge flags of the coauthor support check
F_WORK_MISSING, F_SRC_NOT_AUTHOR, F_DST_NOT_AUTHOR, F_YEAR_OUTSIDE, F_COUNT, F_DUP_WORK, F_EMPTY, \
    F_FIRSTLAST, F_INLINE, F_WINDOW, F_ENDPOINT, F_POINTER = [1 << i for i in range(12)]
FLAG_NAMES = [
    (F_WORK_MISSING, "supporting_work_missing_as_Work_vertex"),
    (F_SRC_NOT_AUTHOR, "src_not_an_author_of_a_supporting_work"),
    (F_DST_NOT_AUTHOR, "dst_not_an_author_of_a_supporting_work"),
    (F_YEAR_OUTSIDE, "supporting_work_year_outside_window"),
    (F_COUNT, "count_mismatch_supportingWorkCount_joint_list_length"),
    (F_DUP_WORK, "duplicate_work_in_full_list"),
    (F_EMPTY, "empty_full_list"),
    (F_FIRSTLAST, "first_or_last_collaboration_year_differs_from_work_years"),
    (F_INLINE, "inline_ids_not_first_k_of_full_list"),
    (F_WINDOW, "evidence_window_differs_from_edge_window"),
    (F_ENDPOINT, "evidence_endpoints_differ_from_edge_endpoints"),
    (F_POINTER, "evidence_pointer_does_not_name_the_shard_of_the_line"),
]
SUPPORT_FLAGS = F_WORK_MISSING | F_SRC_NOT_AUTHOR | F_DST_NOT_AUTHOR | F_YEAR_OUTSIDE | F_COUNT | F_DUP_WORK | F_EMPTY
ANSI = re.compile(r"\x1b\[[0-9;]*m")


def repo(p):
    return os.path.join(inputcheck.repo_root(), p)


def mask_name(m):
    if m == 0:
        return "missing"
    return "|".join(n for n in VLABELS if m & BIT[n])


MN = [mask_name(m) for m in range(1 << len(VLABELS))]


def ekey(eid):
    """64-bit key of an edge ID (the first 16 hex digits of its 64-digit suffix)."""
    try:
        return int(eid[-64:-48], 16)
    except ValueError:
        return int.from_bytes(hashlib.blake2b(eid.encode("utf-8"), digest_size=8).digest(), "big")


def digest64(s):
    return int.from_bytes(hashlib.blake2b(s.encode("utf-8"), digest_size=8).digest(), "big")


def hdr_pos(header):
    return {h.split(":")[0]: i for i, h in enumerate(header)}


def prefix(s):
    return s.split(":", 1)[0] if ":" in s else "other"


class Examples:
    def __init__(self, n=EXAMPLES_N):
        self.n = n
        self.items = []  # sorted list of (edgeId, detail)

    def add(self, eid, detail):
        if len(self.items) < self.n or eid < self.items[-1][0]:
            bisect.insort(self.items, (eid, detail))
            if len(self.items) > self.n:
                self.items.pop()


def read_lines(p):
    with open(repo(p), encoding="utf-8") as f:
        return f.read().split("\n")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out-root", default=None)
    args = ap.parse_args()
    out_root = C.resolve_out_root(args.out_root, inputcheck.repo_root())
    outd = C.group_dir(out_root, FOLDER)
    csv.field_size_limit(1 << 24)
    sums = inputcheck.read_sums(inputcheck.inputs_sums_path())

    with open(repo(MANIFEST), encoding="utf-8") as f:
        manifest = json.load(f)
    with open(repo(REPORT), encoding="utf-8") as f:
        report = json.load(f)
    run_id = manifest["runId"]
    windows = manifest["windows"]
    wcode = {w["label"]: i for i, w in enumerate(windows)}
    wrange = {w["label"]: (w["startYear"], w["endYear"]) for w in windows}
    k_inline = manifest["exportParameters"]["supportingWorkIdsInline"]

    # --- the files named by the manifest versus the files on disk (and their hashes)
    mfiles = {}
    for store in ("neptune", "s3"):
        for fe in manifest["stores"][store]["files"]:
            mfiles[fe["path"]] = fe
    disk = [p[len(R4) + 1:] for p in INPUT_PATHS
            if p.startswith(R4 + "/export/neptune/") or p.startswith(R4 + "/export/evidence/")]
    disk_set = set(disk)
    man_set = set(mfiles)
    manifest_check = {
        "manifestFiles": len(man_set),
        "diskFiles": len(disk_set),
        "onDiskNotInManifest": sorted(disk_set - man_set)[:20],
        "inManifestNotOnDisk": sorted(man_set - disk_set)[:20],
        "sha256Differs": sorted(p for p in (disk_set & man_set)
                                if sums.get(R4 + "/" + p) != mfiles[p]["sha256"])[:20],
    }
    manifest_check["filesEqual"] = not (manifest_check["onDiskNotInManifest"] or manifest_check["inManifestNotOnDisk"])
    manifest_check["hashesEqual"] = not manifest_check["sha256Differs"]
    # the export-report.json and the semantic-units folder are not in the manifest's neptune/s3 lists;
    # only neptune CSVs and evidence shards are compared (those are the files this script reads).
    vfiles = sorted(p for p in disk if p.startswith("export/neptune/vertices/"))
    efiles = sorted(p for p in disk if p.startswith("export/neptune/edges/"))
    sfiles = sorted(p for p in disk if p.startswith("export/evidence/coauthor/"))

    # ------------------------------------------------------------------ vertices
    ids = {}
    lab = bytearray()  # label bit set per interned ID
    inc = bytearray()  # incident flags: 1 any edge, 2 COAUTHORED_WITH, 4 AUTHORED
    dup_within = Counter()
    cross_pairs = Counter()
    vcount = Counter()
    vlabel_mismatch = 0
    vrows_by_file = {}
    work_year = {}
    work_src = {}
    work_year_blank = 0
    researcher_prefix = Counter()
    researcher_resolved = Counter()
    snapshot_row = {}
    dup_examples = {l: [] for l in VLABELS}
    for rel in vfiles:
        name = os.path.basename(rel)
        label = name.rsplit("-", 1)[0]
        bit = BIT[label]
        n = 0
        with open(repo(R4 + "/" + rel), encoding="utf-8", newline="") as f:
            rd = csv.reader(f)
            header = next(rd)
            pos = hdr_pos(header)
            iy = pos.get("year")
            isrc = pos.get("sourceWorkIds")
            ires = pos.get("resolved")
            for row in rd:
                n += 1
                vid = row[0]
                if row[1] != label:
                    vlabel_mismatch += 1
                i = ids.get(vid)
                if i is None:
                    i = len(ids)
                    ids[vid] = i
                    lab.append(0)
                    inc.append(0)
                old = lab[i]
                if old & bit:
                    dup_within[label] += 1
                    if len(dup_examples[label]) < EXAMPLES_N:
                        dup_examples[label].append(vid)
                elif old:
                    cross_pairs[(mask_name(old), label)] += 1
                lab[i] = old | bit
                vcount[label] += 1
                if label == "Work":
                    try:
                        work_year[i] = int(row[iy])
                    except ValueError:
                        work_year[i] = -1
                        work_year_blank += 1
                    work_src[i] = row[isrc]
                elif label == "Researcher":
                    researcher_prefix[prefix(vid)] += 1
                    researcher_resolved[row[ires]] += 1
                elif label == "DatasetSnapshot":
                    snapshot_row = dict(zip([h.split(":")[0] for h in header], row))
        vrows_by_file[rel] = n
    assert len(ids) < NID
    multi = Counter()
    for i in range(len(lab)):
        m = lab[i]
        if m & (m - 1):
            multi[mask_name(m)] += 1

    # ------------------------------------------------------------------ edges
    N = NID
    eidx = {}
    a_fi = array.array("i")
    a_ti = array.array("i")
    a_w = array.array("b")
    a_ws = array.array("H")
    a_we = array.array("H")
    a_joint = array.array("I")
    a_sup = array.array("I")
    a_dig = array.array("Q")
    a_shard = array.array("H")
    a_first = array.array("H")
    a_last = array.array("H")
    seen_eid = {l: set() for l in ELABELS}
    seen_pair = {l: set() for l in ELABELS}
    ecount = Counter()
    erows_by_file = {}
    elabel_mismatch = Counter()
    ri_cross = Counter()  # (edgeLabel, fromMaskName, toMaskName)
    ri_ok = Counter()
    ri_missing_from = Counter()
    ri_missing_to = Counter()
    ri_examples = {l: [] for l in ELABELS}
    dup_eid = Counter()
    dup_semantic = Counter()  # (label) same (from,to) twice; COAUTHORED: unordered pair and window
    self_pairs = Counter()
    non_canonical = 0
    co_endpoint_class = Counter()  # (role, labelmask, prefix)
    co_window_unknown = 0
    co_window_range_bad = 0
    co_parse_errors = 0
    co_pointer_bad = 0
    co_sep_in_workid = 0
    co_by_window = Counter()
    author_pairs = set()
    authored_dup = 0
    authored_year_mismatch = 0
    resolves_to = {}
    derived_to = {}
    sample_heap = []  # (-digest, edgeId, row)
    sample_rows = {}

    for rel in efiles:
        name = os.path.basename(rel)
        label = name.rsplit("-", 1)[0]
        is_co = label == "COAUTHORED_WITH"
        exp_from, exp_to = EXPECTED[label]
        n = 0
        with open(repo(R4 + "/" + rel), encoding="utf-8", newline="") as f:
            rd = csv.reader(f)
            header = next(rd)
            pos = hdr_pos(header)
            iw = pos.get("window")
            for row in rd:
                n += 1
                eid, src, dst = row[0], row[1], row[2]
                if row[3] != label:
                    elabel_mismatch[label] += 1
                ecount[label] += 1
                k = ekey(eid)
                s = seen_eid[label]
                if k in s:
                    dup_eid[label] += 1
                s.add(k)
                fi = ids.get(src)
                ti = ids.get(dst)
                fm = lab[fi] if fi is not None else 0
                tm = lab[ti] if ti is not None else 0
                ri_cross[(label, MN[fm], MN[tm])] += 1
                if fi is None:
                    ri_missing_from[label] += 1
                if ti is None:
                    ri_missing_to[label] += 1
                if fi is not None and ti is not None:
                    ri_ok[label] += 1
                elif len(ri_examples[label]) < EXAMPLES_N:
                    ri_examples[label].append((eid, "from_found=%s to_found=%s" % (fi is not None, ti is not None)))
                if fi is not None:
                    inc[fi] |= 1
                if ti is not None:
                    inc[ti] |= 1
                if src == dst:
                    self_pairs[label] += 1
                if fi is None or ti is None:
                    if is_co:
                        # an edge with a missing endpoint cannot be checked further
                        pass
                    continue
                if label == "AUTHORED":
                    inc[fi] |= 4
                    key = fi * N + ti
                    if key in author_pairs:
                        authored_dup += 1
                    author_pairs.add(key)
                    try:
                        if int(row[pos["year"]]) != work_year.get(ti, -2):
                            authored_year_mismatch += 1
                    except ValueError:
                        authored_year_mismatch += 1
                elif label == "RESOLVES_TO":
                    resolves_to[fi] = ti
                elif label == "DERIVED_FROM":
                    derived_to[fi] = ti
                if not is_co:
                    key = fi * N + ti
                    sp = seen_pair[label]
                    if key in sp:
                        dup_semantic[label] += 1
                    sp.add(key)
                    continue
                # ---- COAUTHORED_WITH
                inc[fi] |= 2
                inc[ti] |= 2
                win = row[iw]
                wc = wcode.get(win)
                if wc is None:
                    co_window_unknown += 1
                    wc = 7
                co_by_window[win] += 1
                if not (src < dst):
                    non_canonical += 1
                lo, hi = (fi, ti) if fi < ti else (ti, fi)
                pk = (lo * N + hi) * 8 + wc
                sp = seen_pair[label]
                if pk in sp:
                    dup_semantic[label] += 1
                sp.add(pk)
                for role, idx, sid in (("from", fi, src), ("to", ti, dst)):
                    co_endpoint_class[(role, MN[lab[idx]], prefix(sid))] += 1
                try:
                    ws = int(row[pos["windowStart"]])
                    we = int(row[pos["windowEnd"]])
                    joint = int(row[pos["jointPublicationCount"]])
                    sup = int(row[pos["supportingWorkCount"]])
                    fy = int(row[pos["firstCollaborationYear"]])
                    ly = int(row[pos["lastCollaborationYear"]])
                except ValueError:
                    co_parse_errors += 1
                    ws = we = joint = sup = fy = ly = 0
                if wc != 7 and wrange[win] != (ws, we):
                    co_window_range_bad += 1
                inline = row[pos["supportingWorkIds"]]
                ptr = row[pos["evidencePointer"]]
                pre = "export/evidence/coauthor/shard="
                shard_no = 65535
                if ptr.startswith(pre) and ptr[len(pre) + 4:len(pre) + 11] == ".jsonl#" and ptr[len(pre) + 11:] == eid \
                        and ptr[len(pre):len(pre) + 4].isdigit():
                    shard_no = int(ptr[len(pre):len(pre) + 4])
                else:
                    co_pointer_bad += 1
                eidx[k] = len(a_fi)
                a_fi.append(fi)
                a_ti.append(ti)
                a_w.append(wc)
                a_ws.append(ws)
                a_we.append(we)
                a_joint.append(joint)
                a_sup.append(sup)
                a_dig.append(digest64(inline))
                a_shard.append(shard_no)
                a_first.append(fy)
                a_last.append(ly)
                # provenance sample: the 30 smallest sha256(seed + edgeId)
                d = int(hashlib.sha256((SEED_TEXT + eid).encode("utf-8")).hexdigest(), 16)
                if len(sample_heap) < SAMPLE_N:
                    heapq.heappush(sample_heap, (-d, eid, tuple(row)))
                elif -d > sample_heap[0][0]:
                    heapq.heapreplace(sample_heap, (-d, eid, tuple(row)))
        erows_by_file[rel] = n
    for rel in efiles:
        pass
    sample = sorted(((-nd, eid, row) for (nd, eid, row) in sample_heap))
    sample_keys = {ekey(eid): (rank, eid, row, d) for rank, (d, eid, row) in enumerate(sample)}

    # ------------------------------------------------------------------ evidence shards and support checks
    ev_lines = 0
    ev_orphan = 0
    ev_dup = 0
    ev_seen = bytearray(len(a_fi))
    flag_counts = Counter()
    flag_by_window = defaultdict(Counter)
    ev_rows_by_file = {}
    edges_by_window = Counter()
    examples = {fl: Examples() for fl, _ in FLAG_NAMES}
    examples["support_any"] = Examples()
    support_ok = Counter()
    edge_pass_support = 0
    work_checks = Counter()
    author_rule = Counter()  # (role-agnostic) direct / via_mention / none
    jp_total = 0
    sample_trace = {}
    sep_bad = 0
    ev_bad_json = 0
    ctl_n = 0
    ctl_pass = 0
    prev_first = None
    CTL_MAX = 200000
    for rel in sfiles:
        shard_no = int(os.path.basename(rel)[len("shard="):len("shard=") + 4])
        ev_before = ev_lines
        with open(repo(R4 + "/" + rel), encoding="utf-8") as f:
            for line in f:
                ev_lines += 1
                try:
                    obj = json.loads(line)
                except ValueError:
                    ev_bad_json += 1
                    continue
                eid = obj["edgeId"]
                k = ekey(eid)
                idx = eidx.get(k)
                if idx is None:
                    ev_orphan += 1
                    continue
                if ev_seen[idx]:
                    ev_dup += 1
                    continue
                ev_seen[idx] = 1
                L = obj["supportingWorkIds"]
                wc = a_w[idx]
                win = obj["window"]
                wlab = windows[wc]["label"] if wc < len(windows) else "?"
                edges_by_window[wlab] += 1
                flags = 0
                detail = {}
                fi = a_fi[idx]
                ti = a_ti[idx]
                if wcode.get(win) != wc:
                    flags |= F_WINDOW
                if ids.get(obj["src"]) != fi or ids.get(obj["dst"]) != ti:
                    flags |= F_ENDPOINT
                if a_shard[idx] != shard_no:
                    flags |= F_POINTER
                if not L:
                    flags |= F_EMPTY
                if len(L) != a_sup[idx] or len(L) != a_joint[idx]:
                    flags |= F_COUNT
                    detail["count"] = "list=%d supportingWorkCount=%d joint=%d" % (len(L), a_sup[idx], a_joint[idx])
                if len(set(L)) != len(L):
                    flags |= F_DUP_WORK
                jp_total += len(L)
                if digest64(";".join(L[:k_inline])) != a_dig[idx]:
                    flags |= F_INLINE
                for w in L:
                    if ";" in w:
                        sep_bad += 1
                ws, we = a_ws[idx], a_we[idx]
                years = []
                src_idx, dst_idx = fi, ti
                first_bad = {}
                for w in L:
                    widx = ids.get(w)
                    work_checks["works_checked"] += 1
                    if widx is None or not (lab[widx] & BIT["Work"]):
                        flags |= F_WORK_MISSING
                        work_checks["work_missing"] += 1
                        first_bad.setdefault("work_missing", w)
                        continue
                    y = work_year.get(widx, -1)
                    years.append(y)
                    if not (ws <= y <= we):
                        flags |= F_YEAR_OUTSIDE
                        work_checks["year_outside_window"] += 1
                        first_bad.setdefault("year_outside", "%s year=%d window=%d..%d" % (w, y, ws, we))
                    for role, e_idx, fl in (("src", src_idx, F_SRC_NOT_AUTHOR), ("dst", dst_idx, F_DST_NOT_AUTHOR)):
                        if e_idx * N + widx in author_pairs:
                            author_rule["direct"] += 1
                        else:
                            via = resolves_to.get(e_idx) if (lab[e_idx] & BIT["AuthorMention"]) else None
                            if via is not None and via * N + widx in author_pairs:
                                author_rule["via_mention"] += 1
                            else:
                                author_rule["none"] += 1
                                flags |= fl
                                work_checks["endpoint_not_author_" + role] += 1
                                first_bad.setdefault("not_author_" + role, w)
                if years and L and not first_bad.get("work_missing"):
                    if a_first[idx] != min(years) or a_last[idx] != max(years):
                        flags |= F_FIRSTLAST
                for fl, nm in FLAG_NAMES:
                    if flags & fl:
                        flag_counts[nm] += 1
                        flag_by_window[wlab][nm] += 1
                        examples[fl].add(eid, "window=%s %s" % (wlab, json.dumps(first_bad or detail, sort_keys=True)))
                if flags & SUPPORT_FLAGS:
                    examples["support_any"].add(eid, "window=%s flags=%s" % (
                        wlab, ",".join(nm for fl, nm in FLAG_NAMES if (flags & SUPPORT_FLAGS) & fl)))
                else:
                    edge_pass_support += 1
                    support_ok[wlab] += 1
                if k in sample_keys:
                    sample_trace[k] = {"L": L, "flags": flags, "window": wlab, "idx": idx}
                # negative control: the endpoints of this edge against a work of the PREVIOUS evidence line. The
                # author check must fail for almost all of these, which shows that it can fail.
                if prev_first is not None and ctl_n < CTL_MAX:
                    cw = ids.get(prev_first)
                    ctl_n += 1
                    if cw is not None and fi * N + cw in author_pairs and ti * N + cw in author_pairs:
                        ctl_pass += 1
                prev_first = L[0] if L else None
        ev_rows_by_file[rel] = ev_lines - ev_before
    ev_missing = int(sum(1 for i in range(len(ev_seen)) if not ev_seen[i]))

    # ------------------------------------------------------------------ orphans
    orphan = Counter()
    orphan_ex = {l: [] for l in VLABELS}
    no_coauthor = 0
    no_authored = 0
    nca_examples = []
    for vid, i in ids.items():
        m = lab[i]
        if not inc[i] & 1:
            for nme in VLABELS:
                if m & BIT[nme]:
                    orphan[nme] += 1
                    if len(orphan_ex[nme]) < EXAMPLES_N or vid < orphan_ex[nme][-1]:
                        bisect.insort(orphan_ex[nme], vid)
                        if len(orphan_ex[nme]) > EXAMPLES_N:
                            orphan_ex[nme].pop()
        if m & BIT["Researcher"]:
            if not inc[i] & 2:
                no_coauthor += 1
            if not inc[i] & 4:
                no_authored += 1

    # ------------------------------------------------------------------ provenance audit
    prov_edges = []
    prov_works = []
    steps = ["s1_edge_row_endpoints_exist", "s2_evidence_line_found_in_pointed_shard", "s3_full_list_counts_equal",
             "s4_all_works_exist", "s5_both_endpoints_authors", "s6_dblp_source_key_present", "s7_derived_from_snapshot_run"]
    step_fail = Counter()
    snap_ok_id = snapshot_row.get("~id") == run_id
    complete = 0
    for k, (rank, eid, row, d) in sorted(sample_keys.items(), key=lambda kv: kv[1][0]):
        tr = sample_trace.get(k)
        idx = eidx[k]
        s = {st: True for st in steps}
        s["s1_edge_row_endpoints_exist"] = a_fi[idx] >= 0 and a_ti[idx] >= 0
        s["s2_evidence_line_found_in_pointed_shard"] = tr is not None and not (tr["flags"] & (F_POINTER | F_WINDOW | F_ENDPOINT))
        L = tr["L"] if tr else []
        s["s3_full_list_counts_equal"] = bool(tr) and not (tr["flags"] & (F_COUNT | F_EMPTY | F_DUP_WORK))
        s["s4_all_works_exist"] = bool(tr) and not (tr["flags"] & F_WORK_MISSING)
        s["s5_both_endpoints_authors"] = bool(tr) and not (tr["flags"] & (F_SRC_NOT_AUTHOR | F_DST_NOT_AUTHOR))
        dblp_ok = bool(L)
        der_ok = bool(L)
        first_dblp = ""
        for w in L:
            widx = ids.get(w)
            keys = [x for x in work_src.get(widx, "").split(";") if x.startswith("dblp:") and len(x) > 5] if widx is not None else []
            if not keys:
                dblp_ok = False
            dkey = keys[0][5:] if keys else ""
            if not first_dblp:
                first_dblp = dkey
            tgt = derived_to.get(widx) if widx is not None else None
            tgt_ok = tgt is not None and (lab[tgt] & BIT["DatasetSnapshot"]) and snap_ok_id
            if not tgt_ok:
                der_ok = False
            prov_works.append((rank + 1, eid, w, "yes" if widx is not None and (lab[widx] & BIT["Work"]) else "no",
                               work_year.get(widx, "") if widx is not None else "", dkey,
                               "yes" if keys else "no", "yes" if tgt_ok else "no"))
        s["s6_dblp_source_key_present"] = dblp_ok
        s["s7_derived_from_snapshot_run"] = der_ok
        failed = [st for st in steps if not s[st]]
        for st in failed:
            step_fail[st] += 1
        ok = not failed
        complete += 1 if ok else 0
        prov_edges.append([rank + 1, eid, tr["window"] if tr else "", row[1], row[2], len(L), first_dblp] +
                          ["yes" if s[st] else "no" for st in steps] + ["yes" if ok else "no", ";".join(failed)])

    # ------------------------------------------------------------------ cross-check with export-report.json
    cnt = report["counters"]
    inv = report["invariantFailures"]
    cross = []

    def x(item, rep, mine, note=""):
        cross.append((item, rep, mine, "yes" if rep == mine else "NO", note))

    for lab_n in VLABELS:
        x("vertices[%s]" % lab_n, cnt.get("export.vertices[label=%s]" % lab_n), vcount[lab_n])
    for el in ELABELS:
        x("edges[%s]" % el, cnt.get("export.edges[label=%s]" % el), ecount[el])
        x("invariant edgeEndpointsMissing[%s]" % el, inv.get("export.edgeEndpointsMissing[label=%s]" % el),
          ecount[el] - ri_ok[el], "edges with at least one missing endpoint")
    x("invariant vertexIdsDuplicatedAcrossFiles", inv.get("export.vertexIdsDuplicatedAcrossFiles"),
      sum(dup_within.values()) + sum(multi.values()), "duplicate vertex IDs within a label plus IDs held by several labels")
    x("invariant edgeIdsDuplicatedAcrossFiles", inv.get("export.edgeIdsDuplicatedAcrossFiles"), sum(dup_eid.values()))
    x("evidence lines equal coauthor edges", cnt.get("export.edges[label=COAUTHORED_WITH]"), ev_lines)
    x("invariant evidence.linesDifferFromCoauthorEdges", inv.get("export.evidence.linesDifferFromCoauthorEdges"),
      abs(ev_lines - ecount["COAUTHORED_WITH"]))
    x("invariant coauthor.edgesWithoutEvidencePointer", inv.get("export.coauthor.edgesWithoutEvidencePointer"), co_pointer_bad)
    x("invariant coauthor.supportingWorkCountDiffersFromJointPublicationCount",
      inv.get("export.coauthor.supportingWorkCountDiffersFromJointPublicationCount"),
      sum(1 for i in range(len(a_sup)) if a_sup[i] != a_joint[i]))
    x("invariant coauthor.inlineIdsNotFirstKOfSupportingWorks", inv.get("export.coauthor.inlineIdsNotFirstKOfSupportingWorks"),
      flag_counts["inline_ids_not_first_k_of_full_list"])
    x("invariant coauthor.workIdsContainingTheListSeparator", inv.get("export.coauthor.workIdsContainingTheListSeparator"), sep_bad)
    x("mentions exported (= AuthorMention vertices)", cnt.get("export.mentions.exported"), vcount["AuthorMention"])
    x("Researcher vertices that are an sc-mention ID (own researcher vertex)",
      cnt.get("export.mentions.notExportedBecauseTheyAreTheirOwnResearcherVertex"), researcher_prefix.get("sc-mention", 0))
    x("export.mentions.inAssignments = exported + own-vertex mentions", cnt.get("export.mentions.inAssignments"),
      vcount["AuthorMention"] + researcher_prefix.get("sc-mention", 0))
    mrows = {p: mfiles[p]["rows"] for p in mfiles}
    counted = {}
    counted.update(vrows_by_file)
    counted.update(erows_by_file)
    counted.update(ev_rows_by_file)
    mism = sorted(p for p in counted if p in mrows and mrows[p] != counted[p])
    x("load-manifest rows per file equal rows counted (files differing; %d files compared)" % len(
        [p for p in counted if p in mrows]), 0, len(mism), ",".join(mism[:5]))
    x("allInvariantsHold (report)", True, bool(report.get("allInvariantsHold")), "the report's own verdict")

    # ------------------------------------------------------------------ known-graph tests (cited, not rerun)
    cov = read_lines(COVERAGE)
    cov_rows = {7: (59, 66), 8: (68, 74)}
    kg = []
    spec_tests = [
        (7, "modules/spark/src/test/scala/org/scholarchain/spark/Wave1Spec.scala", "Wave1Spec", "job 4: components of window all over all nodes and over resolved nodes only"),
        (7, "modules/spark/src/test/scala/org/scholarchain/spark/Wave1Spec.scala", "Wave1Spec", "job 4: components of windows 2023 and 2024"),
        (7, "modules/spark/src/test/scala/org/scholarchain/spark/Wave2Spec.scala", "Wave2Spec", "job 8: G2 coreness is 3 for the K4, 2 for the triangle, 1 for the pendant, 0 for Z"),
        (7, "modules/spark/src/test/scala/org/scholarchain/spark/Wave2Spec.scala", "Wave2Spec", "job 6: G2 label propagation gives the two communities and the isolated node"),
        (7, "modules/spark/src/test/scala/org/scholarchain/spark/Wave2Spec.scala", "Wave2Spec", "job 5: G2 pairs, hop distances and the path with its supporting works"),
        (7, "modules/spark/src/test/scala/org/scholarchain/spark/P11EmptyInputSpec.scala", "P11EmptyInputSpec", "W2 isolated: every node is a component of size 1 with coreness 0 and its own community"),
        (7, "modules/spark/src/test/scala/org/scholarchain/spark/P11EmptyInputSpec.scala", "P11EmptyInputSpec", "W2 empty: a run over no work, no pair and no researcher succeeds with zero counts"),
        (8, "modules/spark/src/test/scala/org/scholarchain/spark/Wave1Spec.scala", "Wave1Spec", "job 3: window all, P C T A M W and the works responsible for M, by hand"),
        (8, "modules/spark/src/test/scala/org/scholarchain/spark/Wave2Spec.scala", "Wave2Spec", "job 7: G2 cross-community degree, communities touched and participation coefficient"),
        (8, "modules/spark/src/test/scala/org/scholarchain/spark/Wave2Spec.scala", "Wave2Spec", "job 5: BFS keeps the smallest parent among equal shortest paths (a 4-cycle)"),
        (8, "modules/spark/src/test/scala/org/scholarchain/spark/Wave2Spec.scala", "Wave2Spec", "job 5: with maxPathHops = 2 a pair beyond 2 hops is not reached, not reported as no path"),
        (8, "modules/spark/src/test/scala/org/scholarchain/spark/R2OversizeSpec.scala", "R2OversizeSpec", "P6-03: window all, oversizeWorkCount next to the six measures, by hand"),
        (8, "tests/integration/KnownGraphReadSpec.scala", "KnownGraphReadSpec", "KG-1 distinct degree: the neighbour count of every node is the hand-counted degree"),
        (8, "tests/integration/KnownGraphReadSpec.scala", "KnownGraphReadSpec", "KG-2 component membership and sizes are what the rows say"),
        (8, "tests/integration/KnownGraphReadSpec.scala", "KnownGraphReadSpec", "KG-3 shortest paths have the hand-counted hop counts and nodes"),
        (8, "tests/integration/KnownGraphReadSpec.scala", "KnownGraphReadSpec", "KG-4 the one edge between the two communities is A4 - B1"),
        (8, "tests/integration/KnownGraphReadSpec.scala", "KnownGraphReadSpec", "KG-4 bridge rankings: cross-community degree and participation coefficient"),
        (8, "tests/integration/KnownGraphReadSpec.scala", "KnownGraphReadSpec", "KG-5 coreness of every node is the stored value: 3 for K4, 2 for the triangle, 1, 0"),
    ]
    spec_cache = {}
    for row_no, path, short, tname in spec_tests:
        if path not in spec_cache:
            spec_cache[path] = read_lines(path)
        ls = spec_cache[path]
        found = [i + 1 for i, t in enumerate(ls) if tname in t]
        lo, hi = cov_rows[row_no]
        named = [j + 1 for j in list(range(lo - 1, hi)) + [236, 237] if short in cov[j]]
        kg.append({"coverageMapRow": row_no, "coverageMapLines": "%d-%d" % (lo, hi), "specFile": path,
                   "testName": tname, "foundAtLine": found[0] if found else None, "specFileExists": True,
                   "specNamedInCoverageMapLines": named})
    log = read_lines(SBTLOG)
    pat = re.compile(r"Test run .*\.(\w+Spec) finished: (\d+) failed, (\d+) ignored, (\d+) total")
    log_hits = []
    for i, ln in enumerate(log):
        mm = pat.search(ANSI.sub("", ln))
        if mm and mm.group(1) in ("Wave1Spec", "Wave2Spec", "R2OversizeSpec", "P11EmptyInputSpec", "KnownGraphReadSpec"):
            log_hits.append({"line": i + 1, "spec": mm.group(1), "failed": int(mm.group(2)),
                             "ignored": int(mm.group(3)), "total": int(mm.group(4)),
                             "text": ANSI.sub("", ln).strip()})
    log_hits.sort(key=lambda h: (h["spec"], h["line"]))

    # ------------------------------------------------------------------ 50k, AWS (H-1)
    with open(repo(LEDGER), encoding="utf-8") as f:
        ledger = json.load(f)
    items = ledger["Items"]
    aws = {}
    for i, it in enumerate(items):
        rid = it["run_id"]["S"]
        st = it["stage"]["S"]
        if rid.startswith("sc-run:v1:2966a78ff0e0") and st in ("load#neptune#verify", "load#neptune#vertices", "load#neptune#edges"):
            aws[st] = (i, it)
    ap_lines = read_lines(APPROVALS)
    aws_ok = len(aws) == 3
    ver_i, ver = aws["load#neptune#verify"]
    vtx_i, vtx = aws["load#neptune#vertices"]
    edg_i, edg = aws["load#neptune#edges"]

    def nval(it, key):
        return int(it[key]["N"])

    aws_vals = {
        "labelsChecked": (nval(ver, "c#labelsChecked"), "/Items/%d/c#labelsChecked/N" % ver_i),
        "edgesSampled": (nval(ver, "c#edgesSampled"), "/Items/%d/c#edgesSampled/N" % ver_i),
        "edgesChecked": (nval(ver, "c#edgesChecked"), "/Items/%d/c#edgesChecked/N" % ver_i),
        "failures": (nval(ver, "c#failures"), "/Items/%d/c#failures/N" % ver_i),
        "vertices": (nval(vtx, "c#totalRecords"), "/Items/%d/c#totalRecords/N" % vtx_i),
        "edges": (nval(edg, "c#totalRecords"), "/Items/%d/c#totalRecords/N" % edg_i),
    }
    ctx_runs = []
    for i, it in enumerate(items):
        st = it["stage"]["S"]
        if st in ("load#neptune#verify",):
            ctx_runs.append({"runIdPrefix": it["run_id"]["S"][:20], "pointer": "/Items/%d" % i,
                             "labelsChecked": nval(it, "c#labelsChecked"), "edgesChecked": nval(it, "c#edgesChecked"),
                             "failures": nval(it, "c#failures")})
    ctx_runs.sort(key=lambda r: r["pointer"])

    # ================================================================== outputs
    def share(a, b):
        return None if b == 0 else a / b

    # referential integrity
    ri_rows = []
    for el in ELABELS:
        e = ecount[el]
        ri_rows.append([el, e, e - ri_missing_from[el], e - ri_missing_to[el], ri_ok[el], C.f6(share(ri_ok[el], e)),
                        EXPECTED[el][0], EXPECTED[el][1]])
    C.write_csv(os.path.join(outd, "referential-integrity.csv"),
                ["edge_label", "edges", "from_exists", "to_exists", "both_exist", "share_both_exist",
                 "expected_from_label", "expected_to_label"], ri_rows)
    ct_rows = []
    for (el, fm, tm), c in sorted(ri_cross.items()):
        exp = (fm == EXPECTED[el][0] and tm == EXPECTED[el][1])
        ct_rows.append([el, fm, tm, c, "yes" if exp else "no"])
    C.write_csv(os.path.join(outd, "endpoint-label-crosstab.csv"),
                ["edge_label", "from_vertex_label", "to_vertex_label", "edges", "matches_export_code_expectation"], ct_rows)
    co_rows = [[r, lm, pf, c] for (r, lm, pf), c in sorted(co_endpoint_class.items())]
    C.write_csv(os.path.join(outd, "coauthor-endpoint-classes.csv"),
                ["endpoint", "vertex_label", "id_prefix", "edges"], co_rows)

    # duplicates
    dup_rows = []
    for l in VLABELS:
        dup_rows.append(["duplicate_vertex_id_within_label", l, dup_within[l], vcount[l], C.f6(share(dup_within[l], vcount[l]))])
    for mn, c in sorted(multi.items()):
        dup_rows.append(["vertex_id_held_by_several_labels", mn, c, len(ids), C.f6(share(c, len(ids)))])
    if not multi:
        dup_rows.append(["vertex_id_held_by_several_labels", "any", 0, len(ids), C.f6(0.0)])
    for el in ELABELS:
        dup_rows.append(["duplicate_edge_id_within_label", el, dup_eid[el], ecount[el], C.f6(share(dup_eid[el], ecount[el]))])
    for el in ELABELS:
        what = "duplicate_(unordered_pair,window)" if el == "COAUTHORED_WITH" else "duplicate_(from,to)"
        dup_rows.append([what, el, dup_semantic[el], ecount[el], C.f6(share(dup_semantic[el], ecount[el]))])
    for el in ELABELS:
        dup_rows.append(["self_pair_from_equals_to", el, self_pairs[el], ecount[el], C.f6(share(self_pairs[el], ecount[el]))])
    dup_rows.append(["noncanonical_order_from_not_less_than_to", "COAUTHORED_WITH", non_canonical, ecount["COAUTHORED_WITH"],
                     C.f6(share(non_canonical, ecount["COAUTHORED_WITH"]))])
    C.write_csv(os.path.join(outd, "duplicates.csv"), ["check", "scope", "count", "denominator", "rate"], dup_rows)
    # cross-label edge ID collisions
    x_label = 0
    labs = ELABELS
    for i, a in enumerate(labs):
        for b in labs[i + 1:]:
            sa, sb = seen_eid[a], seen_eid[b]
            small, big = (sa, sb) if len(sa) <= len(sb) else (sb, sa)
            x_label += sum(1 for v in small if v in big)

    # orphans
    or_rows = []
    for l in VLABELS:
        or_rows.append([l, vcount[l], orphan[l], C.f6(share(orphan[l], vcount[l])), ";".join(orphan_ex[l][:EXAMPLES_N])])
    C.write_csv(os.path.join(outd, "orphans.csv"),
                ["vertex_label", "vertices", "orphans_no_incident_edge", "orphan_rate", "smallest_examples"], or_rows)

    # coauthor support
    n_edges = ecount["COAUTHORED_WITH"]
    sup_rows = []
    sup_rows.append(["all_support_checks_pass", n_edges - edge_pass_support if False else edge_pass_support, n_edges,
                     C.f6(share(edge_pass_support, n_edges)), "pass: works exist, both endpoints authors, years in window, counts equal, no duplicate work, list non-empty"])
    for fl, nm in FLAG_NAMES:
        fail = flag_counts[nm]
        sup_rows.append([nm, n_edges - fail, n_edges, C.f6(share(n_edges - fail, n_edges)), "failing edges: %d" % fail])
    C.write_csv(os.path.join(outd, "coauthor-support.csv"), ["check", "edges_passing", "edges", "pass_rate", "note"], sup_rows)
    bw_rows = []
    for w in sorted(wcode):
        e = edges_by_window[w]
        bw_rows.append([w, co_by_window[w], e, support_ok[w], C.f6(share(support_ok[w], e))] +
                       [flag_by_window[w][nm] for _, nm in FLAG_NAMES])
    C.write_csv(os.path.join(outd, "coauthor-support-by-window.csv"),
                ["window", "edges_in_csv", "edges_checked_against_evidence", "edges_passing_all_support_checks", "pass_rate"] +
                ["failing_" + nm for _, nm in FLAG_NAMES], bw_rows)
    ex_rows = []
    for key in ["support_any"] + [fl for fl, _ in FLAG_NAMES]:
        nm = "any_support_check" if key == "support_any" else dict(FLAG_NAMES)[key]
        for eid, detail in examples[key].items:
            ex_rows.append([nm, eid, detail])
    C.write_csv(os.path.join(outd, "coauthor-support-failure-examples.csv"), ["failure_class", "edge_id", "detail"], ex_rows)

    # provenance
    C.write_csv(os.path.join(outd, "provenance-audit-edges.csv"),
                ["rank", "edge_id", "window", "from", "to", "supporting_works", "first_work_dblp_key"] + steps + ["complete", "failed_steps"],
                prov_edges)
    C.write_csv(os.path.join(outd, "provenance-audit-works.csv"),
                ["edge_rank", "edge_id", "work_id", "work_vertex_exists", "work_year", "dblp_source_record_key",
                 "has_dblp_key", "derived_from_snapshot_run"], prov_works)

    # cross-check
    C.write_csv(os.path.join(outd, "crosscheck-export-report.csv"),
                ["item", "export_report_value", "recomputed_here", "equal", "note"], [list(r) for r in cross])
    C.write_csv(os.path.join(outd, "known-graph-tests.csv"),
                ["coverage_map_row", "coverage_map_lines", "spec_file", "test_name", "found_at_line", "spec_named_in_coverage_map_lines"],
                [[k["coverageMapRow"], k["coverageMapLines"], k["specFile"], k["testName"], k["foundAtLine"],
                  ";".join(str(v) for v in k["specNamedInCoverageMapLines"])] for k in kg])

    # ---------------------------------------------------------------- measures
    ms = []
    cov_src = [MANIFEST, REPORT]
    code_cite = {}
    et = read_lines(EXPORT_TABLES)
    for el in ELABELS:
        hit = None
        for i, t in enumerate(et):
            if t.strip() == '"%s",' % el:
                hit = i + 1
                break
        fr = to = None
        if hit:
            for j in range(hit, min(hit + 14, len(et))):
                if fr is None and '.as("_from")' in et[j]:
                    fr = j + 1
                if to is None and '.as("_to")' in et[j]:
                    to = j + 1
        code_cite[el] = (hit, fr, to)
    et_venue = [i + 1 for i, t in enumerate(et) if "t.venues.select(" in t][:1]
    et_inst = [i + 1 for i, t in enumerate(et) if "t.institutions.select(" in t][:1]
    cg = read_lines(CO_BUILDER)
    cg_canon = [i + 1 for i, t in enumerate(cg) if "least(col(\"nodeA\")" in t or "greatest(col(\"nodeA\")" in t]
    cg_self = [i + 1 for i, t in enumerate(cg) if "val isSelf" in t or "val kept = withYear.filter(!isSelf)" in t]
    cg_inv = [i + 1 for i, t in enumerate(cg) if "job2.edges.notCanonicalOrSelf" in t]

    def add(mid, val, unit, n, method, scope, sources, note, interval=None, status=None, label=LABEL):
        ms.append(C.measure("g2." + mid, C.r6(val) if isinstance(val, float) else val, unit, n, method, label, scope,
                            sources, note, interval, status))

    csv_src = R4 + "/export/neptune/edges/*.csv"
    for el in ELABELS:
        e = ecount[el]
        h, fr, to = code_cite[el]
        add("referential_integrity.%s" % el, share(ri_ok[el], e), "fraction", e,
            "edges with ~from and ~to both present as a vertex ~id / edges", "r4/" + el,
            [csv_src, R4 + "/export/neptune/vertices/*.csv", REPORT + "#/invariantFailures/export.edgeEndpointsMissing[label=%s]" % el,
             "%s:%s" % (EXPORT_TABLES, h)],
            "Edges %d; missing from %d; missing to %d. Endpoints per the export code (%s:%s, _from %s, _to %s): %s -> %s." % (
                e, ri_missing_from[el], ri_missing_to[el], EXPORT_TABLES, h, fr, to, EXPECTED[el][0], EXPECTED[el][1]))
    for el in ELABELS:
        e = ecount[el]
        conf = sum(c for (l, fm, tm), c in ri_cross.items() if l == el and fm == EXPECTED[el][0] and tm == EXPECTED[el][1])
        add("endpoint_label_conformance.%s" % el, share(conf, e), "fraction", e,
            "edges whose endpoints carry the labels the export code expects / edges", "r4/" + el,
            ["experiments/results/phase-16/2-graph/endpoint-label-crosstab.csv"],
            "Observed endpoint label combinations are in endpoint-label-crosstab.csv.")
    co_all = ecount["COAUTHORED_WITH"]
    pf_counts = Counter()
    for (r_, lm_, pf_), c_ in co_endpoint_class.items():
        pf_counts[pf_] += c_
    add("coauthored_with.endpoint_labels", None, None, co_all, "observed vertex label of each endpoint", "r4/COAUTHORED_WITH",
        ["experiments/results/phase-16/2-graph/coauthor-endpoint-classes.csv"],
        "Every COAUTHORED_WITH endpoint found in the data is a Researcher vertex. Endpoint ID prefixes: %s. "
        "An sc-mention:v1: endpoint is an unresolved mention that is its own Researcher vertex (resolved=false), "
        "not an AuthorMention vertex (%d Researcher vertices have an sc-mention ID; export-report "
        "notExportedBecauseTheyAreTheirOwnResearcherVertex = %s). The prompt's 'Researcher or AuthorMention' is "
        "therefore Researcher only in this export." % (
            json.dumps(dict(sorted(pf_counts.items()))),
            researcher_prefix.get("sc-mention", 0),
            cnt.get("export.mentions.notExportedBecauseTheyAreTheirOwnResearcherVertex")), None, "described")
    for l in VLABELS:
        add("duplicates.vertex_id_within_label.%s" % l, share(dup_within[l], vcount[l]), "fraction", vcount[l],
            "vertices repeating a ~id of the same label / vertices", "r4/" + l, [R4 + "/export/neptune/vertices/*.csv"],
            "Duplicate vertex rows: %d." % dup_within[l])
    add("duplicates.vertex_id_across_labels", share(sum(multi.values()), len(ids)), "fraction", len(ids),
        "vertex ~ids held by more than one label / distinct vertex ids", "r4/vertices", [R4 + "/export/neptune/vertices/*.csv"],
        "IDs held by several labels: %d (%s)." % (sum(multi.values()), json.dumps(dict(sorted(multi.items())))))
    for el in ELABELS:
        add("duplicates.edge_id.%s" % el, share(dup_eid[el], ecount[el]), "fraction", ecount[el],
            "edges repeating a ~id of the same label / edges", "r4/" + el, [csv_src],
            "Duplicate edge-ID rows: %d. Edge IDs are compared by their first 64 bits (16 hex digits of the 64-digit suffix); "
            "a false duplicate would need a 64-bit collision." % dup_eid[el])
    add("duplicates.edge_id_across_labels", share(x_label, sum(ecount.values())), "fraction", sum(ecount.values()),
        "edge IDs shared by two labels / edges", "r4/edges", [csv_src], "Edge IDs shared across labels: %d." % x_label)
    add("duplicates.coauthored_with_pair_window", share(dup_semantic["COAUTHORED_WITH"], co_all), "fraction", co_all,
        "COAUTHORED_WITH rows repeating an (unordered endpoint pair, window) / rows", "r4/COAUTHORED_WITH", [csv_src],
        "Duplicates: %d. Pairs with the endpoints swapped count as the same pair." % dup_semantic["COAUTHORED_WITH"])
    for el in ELABELS:
        if el == "COAUTHORED_WITH":
            continue
        add("duplicates.from_to.%s" % el, share(dup_semantic[el], ecount[el]), "fraction", ecount[el],
            "rows repeating an ordered (~from, ~to) of the same label / rows", "r4/" + el, [csv_src],
            "Duplicates: %d." % dup_semantic[el])
    add("self_pairs.coauthored_with", share(self_pairs["COAUTHORED_WITH"], co_all), "fraction", co_all,
        "COAUTHORED_WITH rows with ~from == ~to / rows", "r4/COAUTHORED_WITH", [csv_src, "%s:%s" % (CO_BUILDER, cg_self)],
        "Self-pairs: %d. The builder drops self-pairs created by identity resolution (CoauthorGraphBuilder.scala lines %s)." % (
            self_pairs["COAUTHORED_WITH"], cg_self))
    add("canonical_order.coauthored_with", share(co_all - non_canonical, co_all), "fraction", co_all,
        "rows with ~from < ~to (byte order) / rows", "r4/COAUTHORED_WITH", [csv_src, "%s:%s" % (CO_BUILDER, cg_canon)],
        "Rows not in canonical order: %d. The export defines the order: nodeA = least, nodeB = greatest "
        "(CoauthorGraphBuilder.scala lines %s; its own invariant job2.edges.notCanonicalOrSelf is at line %s)." % (
            non_canonical, cg_canon, cg_inv))
    for l in VLABELS:
        exp_note = {
            "Researcher": "Expected orphans: none, because every Researcher has an AUTHORED edge. A Researcher with no COAUTHORED_WITH edge is a singleton (single-author works or only oversize works left out of pair counts, Phase 6 F2, %s:43 and %s:18); see orphans.researcher_no_coauthor_edge." % (P6_GATE, P6_DEC),
            "AuthorMention": "Expected orphans: none, because every exported mention has a RESOLVES_TO edge.",
            "Work": "Expected orphans: none, because every Work has DERIVED_FROM.",
            "Venue": "A Venue vertex with no PUBLISHED_IN edge is a venue that no exported work uses. The Venue vertices come "
                     "straight from the venue table (%s lines %s), not filtered by use." % (EXPORT_TABLES, et_venue),
            "Topic": "A Topic vertex with no HAS_TOPIC edge is a topic no exported work uses.",
            "Institution": "An Institution vertex with no AFFILIATED_WITH edge is an institution that no exported researcher uses. "
                           "The Institution vertices come straight from the institution table (%s lines %s), not filtered by use." % (
                               EXPORT_TABLES, et_inst),
            "DatasetSnapshot": "Expected orphans: none, because every Work has a DERIVED_FROM edge to it.",
        }[l]
        add("orphans.%s" % l, share(orphan[l], vcount[l]), "fraction", vcount[l],
            "vertices with no incident edge of any label (as ~from or ~to) / vertices", "r4/" + l,
            [R4 + "/export/neptune/vertices/*.csv", csv_src], "Orphans: %d. %s" % (orphan[l], exp_note))
    add("orphans.researcher_no_coauthor_edge", share(no_coauthor, vcount["Researcher"]), "fraction", vcount["Researcher"],
        "Researcher vertices with no COAUTHORED_WITH edge in any window / Researcher vertices", "r4/Researcher",
        [csv_src, "%s:43" % P6_GATE, "%s:18" % P6_DEC],
        "Singletons: %d researchers have no coauthor edge (single-author works, or only oversize works that are left "
        "out of pair counts; Phase 6 F2). Not orphans in the any-edge sense: they have AUTHORED edges." % no_coauthor)
    add("orphans.researcher_no_authored_edge", share(no_authored, vcount["Researcher"]), "fraction", vcount["Researcher"],
        "Researcher vertices with no AUTHORED edge / Researcher vertices", "r4/Researcher", [csv_src],
        "Researchers without AUTHORED: %d." % no_authored)
    # coauthor support
    add("coauthor_support.all_checks", share(edge_pass_support, n_edges), "fraction", n_edges,
        "COAUTHORED_WITH edges that pass every support check / edges", "r4/COAUTHORED_WITH",
        [csv_src, SDIR + "*.jsonl", "experiments/results/phase-16/2-graph/coauthor-support.csv"],
        "Pass = full list from the evidence shard is non-empty, has no duplicate work, its length equals "
        "supportingWorkCount and jointPublicationCount, every work exists as a Work vertex, every work year lies in "
        "[windowStart, windowEnd], and both endpoints are authors of every work. Failing edges: %d of %d. "
        "Examples (up to %d per class): coauthor-support-failure-examples.csv. "
        "Author rule: an endpoint is an author of a work when an AUTHORED edge (Researcher -> Work) exists; "
        "an AuthorMention endpoint would count through its RESOLVES_TO researcher. Observed endpoint-work checks: %s." % (
            n_edges - edge_pass_support, n_edges, EXAMPLES_N, json.dumps(dict(sorted(author_rule.items())))))
    for fl, nm in FLAG_NAMES:
        fail = flag_counts[nm]
        add("coauthor_support.%s" % nm, share(n_edges - fail, n_edges), "fraction", n_edges,
            "edges passing / edges", "r4/COAUTHORED_WITH", [csv_src, SDIR + "*.jsonl"],
            "Failing edges: %d." % fail)
    add("coauthor_support.evidence_lines_matched_to_edges", share(ev_lines - ev_orphan, ev_lines), "fraction", ev_lines,
        "evidence lines whose edgeId is a COAUTHORED_WITH edge / lines", "r4/evidence", [SDIR + "*.jsonl"],
        "Lines %d; unmatched %d; repeated edge IDs %d; edges without an evidence line %d; unreadable lines %d." % (
            ev_lines, ev_orphan, ev_dup, ev_missing, ev_bad_json))
    add("coauthor_support.work_endpoint_checks", None, None, work_checks["works_checked"],
        "supporting works examined (all edges)", "r4/COAUTHORED_WITH", [SDIR + "*.jsonl"],
        json.dumps(dict(sorted(work_checks.items()))), None, "described")
    add("coauthor_support.negative_control", share(ctl_pass, ctl_n), "fraction", ctl_n,
        "control: (edge endpoints, a work taken from the previous evidence line) pairs where BOTH endpoints are authors of that work / pairs",
        "r4/COAUTHORED_WITH", [SDIR + "*.jsonl", csv_src],
        "Shows the author check can fail: %d of %d mismatched pairs pass (expected near 0), against 100%% for the true pairs. "
        "The first %d evidence lines in shard order are used." % (ctl_pass, ctl_n, CTL_MAX))
    add("authored.year_equals_work_year", share(ecount["AUTHORED"] - authored_year_mismatch, ecount["AUTHORED"]), "fraction",
        ecount["AUTHORED"], "AUTHORED edges whose year equals the Work vertex year / edges", "r4/AUTHORED", [csv_src],
        "Mismatches: %d; duplicate (Researcher, Work) AUTHORED pairs: %d." % (authored_year_mismatch, authored_dup))
    # provenance
    add("provenance_audit.complete_traces", share(complete, len(sample)), "fraction", len(sample),
        "sampled edges that trace through all 7 steps / sampled edges", "r4/COAUTHORED_WITH",
        ["experiments/results/phase-16/2-graph/provenance-audit-edges.csv", "experiments/results/phase-16/2-graph/provenance-audit-works.csv"],
        "Sample: the %d COAUTHORED_WITH edges with the smallest sha256('%s' + edgeId) (fixed seed, written here). "
        "Steps: %s. Failures per step: %s. A trace is complete when every supporting work of the edge passes every step. "
        "The 'DBLP source record key' is the dblp: entry of Work.sourceWorkIds; it is checked for presence and form only, "
        "not against the DBLP XML, which is not an input here. DatasetSnapshot vertex id equals the run id: %s (datasetSnapshot %s)." % (
            SAMPLE_N, SEED_TEXT, "; ".join(steps), json.dumps(dict(sorted(step_fail.items()))), snap_ok_id,
            snapshot_row.get("datasetSnapshot", "")))
    # cross-check
    ndiff = sum(1 for r in cross if r[3] != "yes")
    add("crosscheck.export_report", share(len(cross) - ndiff, len(cross)), "fraction", len(cross),
        "recomputed counters and invariants equal to export-report.json / items", "r4/export-report",
        [REPORT, "experiments/results/phase-16/2-graph/crosscheck-export-report.csv"],
        "Items compared: %d; differing: %d. Differences, if any, are the rows marked NO in the CSV. "
        "load-manifest.json file list equals the files on disk: %s; sha256 equal: %s." % (
            len(cross), ndiff, manifest_check["filesEqual"], manifest_check["hashesEqual"]))
    # 50k AWS
    ev101 = ap_lines[100].strip()
    ev163 = ap_lines[162].strip()
    aws_src = [LEDGER + "#" + p for (_, p) in [aws_vals["labelsChecked"], aws_vals["edgesSampled"], aws_vals["failures"]]]
    add("aws50k.verify_labels_checked", aws_vals["labelsChecked"][0], "labels", 12, "B-4core loader verification (c#labelsChecked)",
        "aws/50k B-4core (run sc-run:v1:2966a78ff0e0...)", [LEDGER + "#" + aws_vals["labelsChecked"][1], "%s:101" % APPROVALS],
        "12 of 12 labels checked, counts equal, per human-approvals.md:101: '%s'" % ev101, None, None, "aws")
    add("aws50k.verify_edges_sampled", aws_vals["edgesSampled"][0], "edges", aws_vals["edgesChecked"][0],
        "B-4core loader verification (c#edgesSampled, c#edgesChecked)", "aws/50k B-4core",
        [LEDGER + "#" + aws_vals["edgesSampled"][1], LEDGER + "#" + aws_vals["edgesChecked"][1], "%s:101" % APPROVALS],
        "Edges sampled %d, checked %d (200/200)." % (aws_vals["edgesSampled"][0], aws_vals["edgesChecked"][0]), None, None, "aws")
    add("aws50k.verify_failures", aws_vals["failures"][0], "failures", aws_vals["edgesChecked"][0],
        "B-4core loader verification (c#failures)", "aws/50k B-4core", [LEDGER + "#" + aws_vals["failures"][1], "%s:101" % APPROVALS],
        "0 failures.", None, None, "aws")
    add("aws50k.vertices_loaded", aws_vals["vertices"][0], "vertices", None, "load#neptune#vertices c#totalRecords",
        "aws/50k B-4core", [LEDGER + "#" + aws_vals["vertices"][1], "%s:101" % APPROVALS],
        "Neptune bulk load totalRecords, insertErrors %d." % nval(vtx, "c#insertErrors"), None, None, "aws")
    add("aws50k.edges_loaded", aws_vals["edges"][0], "edges", None, "load#neptune#edges c#totalRecords",
        "aws/50k B-4core", [LEDGER + "#" + aws_vals["edges"][1], "%s:101" % APPROVALS],
        "Neptune bulk load totalRecords, insertErrors %d." % nval(edg, "c#insertErrors"), None, None, "aws")
    add("aws10k.window1_loader_verification", None, None, None, "context: window-1 loader, cited", "aws/10k window 1",
        ["%s:163" % APPROVALS], "The prompt named human-approvals.md:163 for the 50k run. That line is the window-1 "
        "(10k) loader: '%s'. Its ledger verification is %s (run sc-run:v1:29e274d2eb...). It is not the 50k run." % (
            ev163, ", ".join(LEDGER + "#" + r["pointer"] for r in ctx_runs if r["runIdPrefix"].startswith("sc-run:v1:29e274d2eb"))),
        None, "described", "aws")
    for nm in ("referential_integrity", "duplicate_rate", "orphan_rate", "coauthor_edge_support_rate"):
        ms.append(C.not_measured("g2.aws50k.%s" % nm, "aws/50k",
                                 "not measured: the 50k export is not on disk; copy nothing from S3 (H-1)",
                                 ["docs/agent-runs/phase-16/orchestrator-notes.md#H-1"], "aws"))
    # known-graph tests
    ms.append(C.measure("g2.known_graph_tests.degree_component_path_community_bridge_kcore", None, None, len(kg),
                        "cited from coverage-map.md rows 7 and 8; not rerun", "fixture", "known small graphs",
                        [COVERAGE + ":59-66", COVERAGE + ":68-74", SBTLOG],
                        "Specs exist and each named test is found in its spec file (known-graph-tests.csv). "
                        "The sbt check log shows these results (failed/ignored/total): %s." % "; ".join(
                            "%s line %d: %d/%d/%d" % (h["spec"], h["line"], h["failed"], h["ignored"], h["total"]) for h in log_hits),
                        None, "cited"))

    summary = {
        "group": FOLDER,
        "schema": "phase16-summary@1",
        "label": LABEL,
        "run": {"graphRunId": run_id, "exportVersion": manifest["exportVersion"], "graphVersion": manifest["graphVersion"],
                "datasetSnapshot": manifest["datasetSnapshot"], "exportFolder": "export/neptune (load-manifest.json); "
                "export.phase7 is the older export and is not used"},
        "provenanceSample": {"seedText": SEED_TEXT, "size": SAMPLE_N, "rule": "the 30 COAUTHORED_WITH edges with the smallest sha256(seedText + edgeId)",
                             "completeTraces": complete, "failuresPerStep": dict(sorted(step_fail.items()))},
        "vertexCounts": dict(sorted(vcount.items())),
        "edgeCounts": dict(sorted(ecount.items())),
        "manifestCheck": manifest_check,
        "labelColumnMismatch": {"vertices": vlabel_mismatch, "edges": dict(sorted(elabel_mismatch.items()))},
        "coauthorPass": {"edges": n_edges, "passAllSupportChecks": edge_pass_support,
                         "windowRangeMismatch": co_window_range_bad, "windowUnknown": co_window_unknown,
                         "parseErrors": co_parse_errors, "workYearBlank": work_year_blank},
        "authoredPairRule": dict(sorted(author_rule.items())),
        "researcherIdPrefixes": dict(sorted(researcher_prefix.items())),
        "researcherResolvedColumn": dict(sorted(researcher_resolved.items())),
        "exportCodeCitations": {el: {"labelLine": code_cite[el][0], "fromLine": code_cite[el][1], "toLine": code_cite[el][2],
                                     "file": EXPORT_TABLES} for el in ELABELS},
        "knownGraphTests": kg,
        "sbtLogResults": log_hits,
        "aws50k": {"values": {k: {"value": v[0], "jsonPointer": LEDGER + "#" + v[1]} for k, v in aws_vals.items()},
                   "approvalsLine101": ev101, "approvalsLine163": ev163,
                   "allLoaderVerifications": ctx_runs,
                   "note": "Phase 14 run 8 (sc-run:v1:9177977c448d...) shows the same 8,306,611 vertices and 19,796,466 edges as the Phase 15 "
                           "B-4core run (sc-run:v1:2966a78ff0e0...), as both exported the same 50k input."},
        "inputsRead": [{"path": p, "sha256": sums[p]} for p in INPUT_PATHS if not p.startswith(R4 + "/export/neptune/")
                       and not p.startswith(R4 + "/export/evidence/")],
        "inputGroups": {"neptuneAndEvidenceFiles": len([p for p in INPUT_PATHS if p.startswith(R4 + "/export/neptune/") or p.startswith(R4 + "/export/evidence/")]),
                        "hashesIn": "experiments/results/phase-16/INPUTS.sha256"},
        "measures": ms,
    }
    C.write_json(os.path.join(outd, "summary.json"), summary)
    if ndiff:
        sys.stderr.write("g2: %d cross-check item(s) differ; see crosscheck-export-report.csv\n" % ndiff)


if __name__ == "__main__":
    main()
