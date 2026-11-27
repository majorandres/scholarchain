#!/usr/bin/env python3
"""generate_e_questions.py: write (or check) the question file of experiment E, load-tests/questions-e.txt.

Local only: no AWS call, no network. It reads one semantic-units file that a human or an agent copied
read-only from the graph bucket, and it writes (or compares) one file under load-tests/.

The file holds two groups that the report keeps apart and never pools:
  G (question_index 0 to 7)  graph questions, fixed in this script (GRAPH_QUESTIONS).
  T (question_index 8 to 15) topic questions, generated from the units file by the rule below.
question_index is the zero-based position among the non-blank, non-comment lines, which is the column the
load client records (load-tests/load-client.sh).

The T rule (deterministic; no randomness, no clock):
  1. Input: export/semantic-units/researcher-profile.jsonl of the run named by --run-id. Its sha256 must equal
     --sha256, or the script stops.
  2. Candidates: units with documentType researcher-profile, window "all", fields.resolved true, whose
     fields.displayName is plain ASCII letters (first and last name, with spaces, dots, apostrophes or hyphens,
     and NO digits: a DBLP disambiguation suffix such as "0005" is excluded), that occurs on exactly one unit
     of the file (case-insensitive), and that is not a name used by a G question.
  3. Order: byte order of the vector key "<documentType>:<entityId>:<window>" (the order the export writes).
  4. Pick: stride = floor(candidates / 8), offset = stride // 2; the picks are the candidates at 0-based
     positions offset + k * stride, k = 0 to 7.
  5. Text: k even  "What does <displayName> work on?"
           k odd   "What is the research of <displayName> about?"
     Name phrases only. Researcher-profile units hold no paper titles, and the question never names a number,
     a coauthor or a relation, because vector-only retrieval can only make descriptive claims.

Usage:
  python3 -B -I experiments/scripts/generate_e_questions.py --units FILE --run-id sc-run:v1:HEX --sha256 HEX \
      --run-commit SHA --out load-tests/questions-e.txt        (refuses to overwrite an existing file)
  python3 -B -I experiments/scripts/generate_e_questions.py ... --check
      (regenerates in memory and compares with --out; exit 0 equal, 1 different)
  python3 -B -I experiments/scripts/generate_e_questions.py --self-test
Exit codes: 0 done; 1 check differs or an input is wrong; 2 refused; 3 bad usage.
"""

import argparse
import hashlib
import json
import os
import re
import sys

GRAPH_QUESTIONS = [
    "Who are Radu Timofte's direct coauthors?",
    "Who are Radu Timofte's strongest coauthors?",
    "Who are Masaki Adachi's direct coauthors?",
    "Who are Masaki Adachi's strongest coauthors?",
    "Which researchers collaborated most often with Radu Timofte in 2024?",
    "Who had the most distinct coauthors in 2024?",
    "Which researchers act as bridges between collaboration communities in 2024?",
    "What collaboration communities are around Radu Timofte in 2024?",
]
GRAPH_NAMES = ("radu timofte", "masaki adachi")
TOPIC_COUNT = 8
TEMPLATES = ("What does {n} work on?", "What is the research of {n} about?")
NAME_RE = re.compile(r"^[A-Za-z][A-Za-z.'-]*( [A-Za-z][A-Za-z.'-]*)+$")
RUN_ID_RE = re.compile(r"^sc-run:v1:[0-9a-f]{64}$")


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def pick_topic_targets(lines):
    """lines: iterable of JSON text lines. Returns a list of (key, displayName) of length TOPIC_COUNT."""
    units = []
    for line in lines:
        if not line.strip():
            continue
        u = json.loads(line)
        if u.get("documentType") != "researcher-profile" or u.get("window") != "all":
            continue
        fields = u.get("fields") or {}
        name = fields.get("displayName")
        if not isinstance(name, str):
            continue
        key = "%s:%s:%s" % (u["documentType"], u["entityId"], u["window"])
        units.append((key, name, fields.get("resolved") is True))
    counts = {}
    for _, name, _ in units:
        counts[name.casefold()] = counts.get(name.casefold(), 0) + 1
    cands = [
        (k, n)
        for (k, n, resolved) in units
        if resolved and NAME_RE.match(n) and counts[n.casefold()] == 1 and n.casefold() not in GRAPH_NAMES
    ]
    cands.sort(key=lambda kn: kn[0].encode("utf-8"))
    if len(cands) < TOPIC_COUNT * 2:
        raise ValueError("too few candidates: %d" % len(cands))
    stride = len(cands) // TOPIC_COUNT
    offset = stride // 2
    return [cands[offset + k * stride] for k in range(TOPIC_COUNT)], len(cands), len(units), stride, offset


def render(run_id, sha, run_commit, picks, n_cands, n_units, stride, offset):
    out = []
    out.append("# Questions of experiment E (retrieval modes), one per line. Blank lines and lines starting with # are skipped.")
    out.append("# GENERATED by experiments/scripts/generate_e_questions.py; do not edit by hand (run it with --check).")
    out.append("# Two groups that the report keeps apart and never pools (question_index = zero-based line among questions):")
    out.append("#   G, question_index 0 to 7: graph questions (fixed list in the generator).")
    out.append("#   T, question_index 8 to 15: topic questions, descriptive only, generated below.")
    out.append("# Data window: the slice tier-small holds DBLP works of 2024 only, so every window in a G question is 2024 or absent.")
    out.append("# T source: researcher-profile.jsonl of Phase 14 run 8 (tier-small, dblp-only; its vectors carry this runId).")
    out.append("#   runId   %s" % run_id)
    out.append("#   commit  %s (run 8's pipeline commit; no change to unit selection or rendering since, see the manifest)" % run_commit)
    out.append("#   units file sha256  %s  (%d units; %d candidates)" % (sha, n_units, n_cands))
    out.append("# Rule: candidates = resolved window-all profiles whose displayName is plain ASCII with no digits, unique in the")
    out.append("#   file (case-insensitive) and not a G name; order = byte order of the vector key; stride %d, offset %d;" % (stride, offset))
    out.append("#   picks = candidates at 0-based positions offset + k * stride, k = 0 to 7; text alternates the two templates.")
    out.append("# T targets (vector keys; the human checks each in B's researcher-profile.jsonl and, after B's embed, in B's vector listing):")
    for k, (key, _) in enumerate(picks):
        out.append("#   T%d %s" % (k, key))
    out.append("# G questions follow (index 0 to 7), then T questions (index 8 to 15).")
    out.extend(GRAPH_QUESTIONS)
    for k, (_, name) in enumerate(picks):
        out.append(TEMPLATES[k % 2].format(n=name))
    return "\n".join(out) + "\n"


def self_test():
    rows = []
    for i in range(100):
        rows.append(json.dumps({"documentType": "researcher-profile", "entityId": "dblp:homepages/%03d/%d" % (i, i), "window": "all",
                                "fields": {"displayName": "Pers%s Nam%s" % (chr(97 + i % 26), chr(97 + (i // 26) % 26)), "resolved": True}}))
    rows.append(json.dumps({"documentType": "researcher-profile", "entityId": "dblp:homepages/zz/1", "window": "all",
                            "fields": {"displayName": "Radu Timofte", "resolved": True}}))
    rows.append(json.dumps({"documentType": "researcher-profile", "entityId": "dblp:homepages/zz/2", "window": "all",
                            "fields": {"displayName": "Weiming Liu 0005", "resolved": True}}))
    picks, n_c, n_u, stride, offset = pick_topic_targets(rows)
    assert len(picks) == 8 and n_c == 100 and n_u == 102 and stride == 12 and offset == 6, (len(picks), n_c, n_u, stride, offset)
    keys = [k for k, _ in picks]
    assert keys == sorted(keys), "picks must be in key order"
    assert all("Timofte" not in n and "0005" not in n for _, n in picks)
    text = render("sc-run:v1:" + "0" * 64, "0" * 64, "c" * 40, picks, n_c, n_u, stride, offset)
    qs = [ln for ln in text.splitlines() if ln and not ln.startswith("#")]
    assert len(qs) == 16 and qs[:8] == GRAPH_QUESTIONS and qs[8].startswith("What does ") and qs[9].startswith("What is the research of ")
    assert text == render("sc-run:v1:" + "0" * 64, "0" * 64, "c" * 40, picks, n_c, n_u, stride, offset), "must be deterministic"
    print("self-test PASS")


def main():
    ap = argparse.ArgumentParser(add_help=True)
    ap.add_argument("--units")
    ap.add_argument("--run-id")
    ap.add_argument("--sha256")
    ap.add_argument("--run-commit")
    ap.add_argument("--out")
    ap.add_argument("--check", action="store_true")
    ap.add_argument("--self-test", action="store_true")
    a = ap.parse_args()
    if a.self_test:
        self_test()
        return 0
    if not (a.units and a.run_id and a.sha256 and a.run_commit and a.out):
        print("RESULT: FAIL usage: --units, --run-id, --sha256, --run-commit and --out are required", file=sys.stderr)
        return 3
    if not RUN_ID_RE.match(a.run_id):
        print("RESULT: FAIL usage: --run-id must be the colon form sc-run:v1:<64 hex>", file=sys.stderr)
        return 3
    if not re.match(r"^[0-9a-f]{64}$", a.sha256) or not re.match(r"^[0-9a-f]{40}$", a.run_commit):
        print("RESULT: FAIL usage: --sha256 is 64 hex, --run-commit is 40 hex", file=sys.stderr)
        return 3
    if not a.out.startswith("load-tests/") or ".." in a.out:
        print("RESULT: REFUSED --out must be a path under load-tests/", file=sys.stderr)
        return 2
    actual = sha256_file(a.units)
    if actual != a.sha256:
        print("RESULT: FAIL the units file sha256 %s differs from --sha256" % actual, file=sys.stderr)
        return 1
    with open(a.units, encoding="utf-8") as f:
        picks, n_c, n_u, stride, offset = pick_topic_targets(f)
    text = render(a.run_id, a.sha256, a.run_commit, picks, n_c, n_u, stride, offset)
    if a.check:
        with open(a.out, encoding="utf-8") as f:
            same = f.read() == text
        print("RESULT: %s %s %s the regenerated text" % ("PASS" if same else "FAIL", a.out, "equals" if same else "differs from"))
        return 0 if same else 1
    if os.path.exists(a.out):
        print("RESULT: REFUSED %s exists: it is never overwritten (use --check)" % a.out, file=sys.stderr)
        return 2
    with open(a.out, "x", encoding="utf-8") as f:
        f.write(text)
    print("RESULT: PASS wrote %s (%d G + %d T questions)" % (a.out, len(GRAPH_QUESTIONS), TOPIC_COUNT))
    return 0


if __name__ == "__main__":
    sys.exit(main())
