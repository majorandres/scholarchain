"""Freeze the Phase 16 raw outputs (decision Y9).

Usage:
  python3 -B experiments/evaluation/freeze.py [--root DIR]

Writes DIR/SHA256SUMS (default DIR = experiments/results/phase-16): one line per file under DIR,
except SHA256SUMS itself, in `sha256sum` text format ("<hash>  <relative path>"), sorted by path.
`cd DIR && sha256sum -c SHA256SUMS` then verifies the freeze.

It refuses to overwrite an existing SHA256SUMS (exit 2). After the freeze a fix writes a -v2 folder.
Do not run it on the real folder before the human ratings are in. --root exists so that it can be
tested on a copy.
"""
import argparse
import hashlib
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(os.path.dirname(HERE))
DEFAULT = os.path.join(ROOT, "experiments", "results", "phase-16")
NAME = "SHA256SUMS"


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        while True:
            b = f.read(1 << 20)
            if not b:
                break
            h.update(b)
    return h.hexdigest()


def main(argv):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--root", default=DEFAULT)
    a = ap.parse_args(argv)
    root = os.path.abspath(a.root)
    if not os.path.isdir(root):
        sys.stderr.write("freeze: not a directory: %s\n" % root)
        return 2
    final = os.path.join(root, NAME)
    if os.path.lexists(final):
        sys.stderr.write("freeze: %s already exists; refusing to overwrite. After a freeze a fix writes a -v2 folder.\n" % final)
        return 2
    rels = []
    for dp, dn, fns in os.walk(root):
        dn.sort()
        for fn in fns:
            p = os.path.join(dp, fn)
            rel = os.path.relpath(p, root).replace(os.sep, "/")
            if rel == NAME or not os.path.isfile(p):
                continue
            if "\n" in rel or "\\" in rel:
                sys.stderr.write("freeze: unsupported character in path: %r\n" % rel)
                return 2
            rels.append(rel)
    rels.sort()
    text = "".join("%s  %s\n" % (sha256_file(os.path.join(root, r)), r) for r in rels)
    tmp = "%s.tmp.%d" % (final, os.getpid())
    with open(tmp, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)
    try:
        os.link(tmp, final)  # fails when SHA256SUMS appeared meanwhile: never overwrites
    except FileExistsError:
        os.unlink(tmp)
        sys.stderr.write("freeze: %s appeared meanwhile; refusing to overwrite\n" % final)
        return 2
    os.unlink(tmp)
    print("freeze: %d files -> %s" % (len(rels), final))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
