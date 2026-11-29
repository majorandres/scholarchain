"""Phase 16 input-hash tool: build | check | environment.

Run as `python3 -B experiments/evaluation/inputs.py <command>` from anywhere. `python3 -I` is NOT
used; the script directory is also inserted into sys.path explicitly so that it works either way.
"""
import glob
import os
import platform
import shutil
import subprocess
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import inputcheck as ic  # noqa: E402

ROOT = ic.repo_root()
EVAL = os.path.join(ROOT, "experiments", "evaluation")
PINNED = os.path.join(EVAL, "inputs", "pinned.sha256")
OUT_DIR = os.path.join(ROOT, "experiments", "results", "phase-16")
INPUTS = os.path.join(OUT_DIR, "INPUTS.sha256")
ENV_TXT = os.path.join(OUT_DIR, "ENVIRONMENT.txt")


def _atomic_write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    tmp = "%s.tmp.%d" % (path, os.getpid())
    with open(tmp, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)
    os.replace(tmp, path)


def cmd_build():
    pinned = ic.read_sums(PINNED)
    lists = sorted(glob.glob(os.path.join(EVAL, "inputs", "g*.list")))
    if not lists:
        sys.stderr.write("inputs build: no g*.list files\n")
        return 2
    sums = {}
    counts = []
    bad = []
    for lp in lists:
        rel = os.path.relpath(lp, ROOT).replace(os.sep, "/")
        try:
            paths = ic.expand(rel)
        except (ValueError, OSError) as e:
            sys.stderr.write("inputs build: %s\n" % e)
            return 2
        counts.append((rel, len(paths)))
        for p in paths:
            if p not in sums:
                sums[p] = ic.sha256_file(os.path.join(ROOT, p))
    for p, want in sorted(pinned.items()):
        try:
            got = sums[p] if p in sums else ic.sha256_file(os.path.join(ROOT, p))
        except OSError as e:
            bad.append("pinned file unreadable: %s (%s)" % (p, e))
            continue
        if got != want:
            bad.append("pinned hash differs: %s (pinned %s, actual %s)" % (p, want, got))
    if bad:
        for m in bad:
            sys.stderr.write("inputs build: %s\n" % m)
        return 2
    text = "".join("%s  %s\n" % (sums[p], p) for p in sorted(sums))
    _atomic_write(INPUTS, text)
    for rel, n in counts:
        print("%6d  %s" % (n, rel))
    print("%6d  total unique files -> %s" % (len(sums), os.path.relpath(INPUTS, ROOT)))
    return 0


def cmd_check():
    sums = ic.read_sums(INPUTS)
    diffs = 0
    for p in sorted(sums):
        try:
            got = ic.sha256_file(os.path.join(ROOT, p))
        except OSError as e:
            print("MISSING  %s (%s)" % (p, e))
            diffs += 1
            continue
        if got != sums[p]:
            print("DIFFERS  %s (listed %s, actual %s)" % (p, sums[p], got))
            diffs += 1
    print("%d entries, %d differences" % (len(sums), diffs))
    return 0 if diffs == 0 else 1


def cmd_environment():
    lines = ["python: " + sys.version.replace("\n", " "), "platform: " + platform.platform()]
    import matplotlib
    import numpy
    lines.append("matplotlib: " + matplotlib.__version__)
    lines.append("numpy: " + numpy.__version__)
    if shutil.which("jq"):
        r = subprocess.run(["jq", "--version"], capture_output=True, text=True)
        lines.append("jq: " + (r.stdout.strip() or r.stderr.strip()))
    _atomic_write(ENV_TXT, "\n".join(lines) + "\n")
    print("wrote " + os.path.relpath(ENV_TXT, ROOT))
    return 0


def main(argv):
    cmds = {"build": cmd_build, "check": cmd_check, "environment": cmd_environment}
    if len(argv) != 2 or argv[1] not in cmds:
        sys.stderr.write("usage: inputs.py build|check|environment\n")
        return 2
    return cmds[argv[1]]()


if __name__ == "__main__":
    sys.exit(main(sys.argv))
