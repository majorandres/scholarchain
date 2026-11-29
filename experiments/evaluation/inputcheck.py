"""Shared input-hash checks for the Phase 16 evaluation scripts (standard library only).

Interface: repo_root(), sha256_file(path), expand(list_path), verify(group_list_relpath).
Scripts that import this module must have experiments/evaluation on sys.path. Run them as
`python3 -B experiments/evaluation/<script>.py` (the script directory is then on sys.path
automatically). `python3 -I` is NOT used, because it drops the script directory.

Test-only override: environment variable SC_INPUTS_SHA256 names an alternative INPUTS.sha256
file (absolute path, or repo-relative). The real file is never edited by tests.
"""
import fnmatch
import hashlib
import os
import sys

_CHUNK = 1024 * 1024
INPUTS_REL = "experiments/results/phase-16/INPUTS.sha256"
OVERRIDE_ENV = "SC_INPUTS_SHA256"


def repo_root():
    here = os.path.dirname(os.path.abspath(__file__))
    return os.path.dirname(os.path.dirname(here))


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        while True:
            b = f.read(_CHUNK)
            if not b:
                break
            h.update(b)
    return h.hexdigest()


def _inside(rel, what):
    """Validate a repo-relative path; return its absolute path."""
    if not rel or os.path.isabs(rel):
        raise ValueError("%s: absolute or empty path not allowed: %r" % (what, rel))
    if ".." in rel.replace("\\", "/").split("/"):
        raise ValueError("%s: '..' not allowed: %r" % (what, rel))
    root = os.path.realpath(repo_root())
    full = os.path.realpath(os.path.join(root, rel))
    if full != root and not full.startswith(root + os.sep):
        raise ValueError("%s: path resolves outside the repository: %r" % (what, rel))
    return full


def expand(list_path):
    """Read one list file; return sorted, unique, repo-relative file paths."""
    root = repo_root()
    lp = list_path if os.path.isabs(list_path) else os.path.join(root, list_path)
    out = set()
    with open(lp, encoding="utf-8") as f:
        for n, raw in enumerate(f, 1):
            line = raw.strip()
            if not line or line.startswith("#"):
                continue
            where = "%s:%d" % (list_path, n)
            parts = line.split()
            kind = parts[0]
            if kind == "file" and len(parts) == 2:
                full = _inside(parts[1], where)
                if not os.path.isfile(full):
                    raise ValueError("%s: missing file: %s" % (where, parts[1]))
                out.add(os.path.normpath(parts[1]).replace(os.sep, "/"))
            elif kind == "tree" and len(parts) == 3:
                full = _inside(parts[1], where)
                if not os.path.isdir(full):
                    raise ValueError("%s: missing directory: %s" % (where, parts[1]))
                pat = parts[2]
                base = parts[1].replace("\\", "/").rstrip("/")
                for dp, _dn, fns in os.walk(os.path.join(root, base)):
                    for fn in fns:
                        if fn.endswith(".crc") or not fnmatch.fnmatchcase(fn, pat):
                            continue
                        p = os.path.join(dp, fn)
                        if not os.path.isfile(p):
                            continue
                        out.add(os.path.relpath(p, root).replace(os.sep, "/"))
            else:
                raise ValueError("%s: bad entry (want 'file <path>' or 'tree <dir> <pattern>'): %r" % (where, line))
    return sorted(out)


def read_sums(path):
    """Parse a sha256sum-format file into {relpath: hex}."""
    d = {}
    with open(path, encoding="utf-8") as f:
        for raw in f:
            line = raw.rstrip("\n")
            if not line.strip():
                continue
            h, _, p = line.partition("  ")
            if len(h) != 64 or not p:
                raise ValueError("bad sha256sum line in %s: %r" % (path, line))
            d[p] = h
    return d


def inputs_sums_path():
    o = os.environ.get(OVERRIDE_ENV)
    if o:
        return o if os.path.isabs(o) else os.path.join(repo_root(), o)
    return os.path.join(repo_root(), INPUTS_REL)


def verify(group_list_relpath):
    """Every expanded path must be in INPUTS.sha256 with a matching hash; else exit 2."""
    root = repo_root()
    problems = []
    try:
        paths = expand(group_list_relpath)
    except (ValueError, OSError) as e:
        sys.stderr.write("inputcheck: %s\n" % e)
        sys.exit(2)
    sp = inputs_sums_path()
    try:
        sums = read_sums(sp)
    except (OSError, ValueError) as e:
        sys.stderr.write("inputcheck: cannot read %s: %s\n" % (sp, e))
        sys.exit(2)
    for p in paths:
        want = sums.get(p)
        if want is None:
            problems.append("not listed in INPUTS.sha256: %s" % p)
            continue
        try:
            got = sha256_file(os.path.join(root, p))
        except OSError as e:
            problems.append("unreadable: %s (%s)" % (p, e))
            continue
        if got != want:
            problems.append("hash differs: %s (listed %s, actual %s)" % (p, want, got))
    if problems:
        for m in problems:
            sys.stderr.write("inputcheck: %s\n" % m)
        sys.exit(2)
    return paths
