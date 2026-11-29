"""Regenerate every group's outputs into a scratch folder and compare their checksums.

Usage:
  python3 -B experiments/evaluation/regenerate.py LABEL [--only g6,g7] [--against tree|sha256sums]

* Runs each entry script experiments/evaluation/g<N>_*.py (N = 1..7, found by name, in order) with
  --out-root /tmp/claude-1001/p16-regen/LABEL/ . LABEL is required. A non-empty target is refused.
* Compares the sha256 of every file the scripts produced with the same relative path in
    --against tree        the files under experiments/results/phase-16/ (default), or
    --against sha256sums  the entries of experiments/results/phase-16/SHA256SUMS (after the freeze).
  INPUTS.sha256, ENVIRONMENT.txt and SHA256SUMS at the results root are excluded.
* Prints a deterministic report to stdout. Writes nothing under experiments/results/phase-16/.
* Exit 0 when every file is equal and every requested script ran; 1 otherwise; 2 on a usage error.

An entry script is a file g<N>_<name>.py that takes --out-root (its source mentions "--out-root"
and has a __main__ guard); helper modules such as g6_lib.py are not entry scripts.
"""
import argparse
import hashlib
import os
import re
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
RESULTS = os.path.join(ROOT, "experiments", "results", "phase-16")
SCRATCH = "/tmp/claude-1001/p16-regen"
FOLDERS = {1: "1-entity-resolution", 2: "2-graph", 3: "3-retrieval", 4: "4-answers",
           5: "5-performance", 6: "6-factory", 7: "7-reproducibility"}
EXCLUDED_ROOT = ("INPUTS.sha256", "ENVIRONMENT.txt", "SHA256SUMS")


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        while True:
            b = f.read(1 << 20)
            if not b:
                break
            h.update(b)
    return h.hexdigest()


def walk_files(base):
    """{relative posix path: absolute path} of every regular file under base."""
    out = {}
    for dp, dn, fns in os.walk(base):
        dn.sort()
        for fn in sorted(fns):
            p = os.path.join(dp, fn)
            if os.path.isfile(p):
                out[os.path.relpath(p, base).replace(os.sep, "/")] = p
    return out


def entry_scripts():
    found = {}
    for fn in sorted(os.listdir(HERE)):
        m = re.match(r"^g([1-7])_[A-Za-z0-9_]+\.py$", fn)
        if not m:
            continue
        with open(os.path.join(HERE, fn), encoding="utf-8") as f:
            src = f.read()
        if "--out-root" in src and "__main__" in src:
            found.setdefault(int(m.group(1)), []).append(fn)
    return found


def read_sums(path):
    d = {}
    with open(path, encoding="utf-8") as f:
        for raw in f:
            line = raw.rstrip("\n")
            if not line.strip():
                continue
            h, _, p = line.partition("  ")
            d[p] = h
    return d


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("label")
    ap.add_argument("--only", default="")
    ap.add_argument("--against", choices=("tree", "sha256sums"), default="tree")
    ap.add_argument("--results-dir", default=RESULTS, help="test-only: baseline folder instead of experiments/results/phase-16")
    a = ap.parse_args(argv)
    results = os.path.abspath(a.results_dir)
    if not re.fullmatch(r"[A-Za-z0-9._-]+", a.label):
        sys.stderr.write("regenerate: LABEL may hold only letters, digits, dot, dash and underscore\n")
        return 2
    if a.only:
        try:
            want = sorted({int(x.strip().lstrip("gG")) for x in a.only.split(",") if x.strip()})
        except ValueError:
            sys.stderr.write("regenerate: --only expects a list such as g6,g7\n")
            return 2
        if not want or any(n not in FOLDERS for n in want):
            sys.stderr.write("regenerate: --only groups must be g1..g7\n")
            return 2
    else:
        want = sorted(FOLDERS)
    target = os.path.join(SCRATCH, a.label)
    if os.path.isdir(target) and os.listdir(target):
        sys.stderr.write("regenerate: target is not empty, refusing: %s\n" % target)
        return 2
    os.makedirs(target, exist_ok=True)

    scripts = entry_scripts()
    lines = ["regenerate: label=%s against=%s groups=%s" % (a.label, a.against, ",".join("g%d" % n for n in want))]
    failed = False
    ran = []
    for n in want:
        cands = scripts.get(n, [])
        if len(cands) != 1:
            lines.append("g%d: SCRIPT PROBLEM (%d entry scripts found: %s)" % (n, len(cands), ",".join(cands) or "none"))
            failed = True
            continue
        cmd = [sys.executable, "-B", os.path.join(HERE, cands[0]), "--out-root", target]
        r = subprocess.run(cmd, cwd=ROOT, capture_output=True, text=True)
        if r.returncode != 0:
            tail = [l for l in r.stderr.strip().split("\n") if l][-5:]
            lines.append("g%d: %s FAILED rc=%d" % (n, cands[0], r.returncode))
            lines.extend("    stderr: " + l for l in tail)
            failed = True
        else:
            lines.append("g%d: %s rc=0" % (n, cands[0]))
            ran.append(n)

    produced = {}
    for n in want:
        base = os.path.join(target, FOLDERS[n])
        if os.path.isdir(base):
            for rel, p in walk_files(base).items():
                produced[FOLDERS[n] + "/" + rel] = sha256_file(p)

    if a.against == "tree":
        base_files = walk_files(results) if os.path.isdir(results) else {}
        baseline = {rel: sha256_file(p) for rel, p in base_files.items()}
    else:
        sums_path = os.path.join(results, "SHA256SUMS")
        if not os.path.isfile(sums_path):
            sys.stderr.write("regenerate: %s does not exist (the freeze has not run)\n" % sums_path)
            return 2
        baseline = read_sums(sums_path)
    for ex in EXCLUDED_ROOT:
        baseline.pop(ex, None)
    if a.only:
        keep = tuple(FOLDERS[n] + "/" for n in want)
        baseline = {k: v for k, v in baseline.items() if k.startswith(keep)}

    equal = sorted(k for k in produced if k in baseline and produced[k] == baseline[k])
    differ = sorted(k for k in produced if k in baseline and produced[k] != baseline[k])
    only_regen = sorted(k for k in produced if k not in baseline)
    only_base = sorted(k for k in baseline if k not in produced)
    lines.append("files regenerated: %d" % len(produced))
    lines.append("files in baseline (%s): %d" % (a.against, len(baseline)))
    lines.append("equal: %d" % len(equal))
    lines.append("differing: %d" % len(differ))
    lines.extend("  DIFF  %s  baseline=%s  regenerated=%s" % (k, baseline[k], produced[k]) for k in differ)
    lines.append("missing in baseline (regenerated only): %d" % len(only_regen))
    lines.extend("  NEW   " + k for k in only_regen)
    lines.append("missing in regenerated (baseline only): %d" % len(only_base))
    lines.extend("  GONE  " + k for k in only_base)
    ok = not failed and not differ and not only_regen and not only_base
    lines.append("RESULT: " + ("ALL EQUAL" if ok else "NOT EQUAL"))
    sys.stdout.write("\n".join(lines) + "\n")
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
