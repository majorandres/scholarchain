"""Shared output helpers for the W1-A group scripts (groups 1 to 3). Standard library only.

Everything here is deterministic: sorted keys, fixed float rounding, LF line endings, no timestamps,
no absolute paths. Prefix g1_ because this file belongs to the W1-A run.
"""
import csv
import io
import json
import os

DEFAULT_OUT_ROOT_REL = "experiments/results/phase-16"
ROUND = 6


def r6(x):
    """Round a float to 6 places for storage; None stays None."""
    if x is None:
        return None
    return round(float(x), ROUND)


def f6(x):
    """Fixed-format float for CSV; None becomes an empty string."""
    if x is None:
        return ""
    return "%.6f" % float(x)


def resolve_out_root(arg, repo_root):
    if arg:
        return os.path.abspath(arg)
    return os.path.join(repo_root, DEFAULT_OUT_ROOT_REL)


def group_dir(out_root, folder):
    d = os.path.join(out_root, folder)
    os.makedirs(d, exist_ok=True)
    return d


def write_bytes(path, data):
    with open(path, "wb") as f:
        f.write(data)


def write_json(path, obj):
    text = json.dumps(obj, indent=2, sort_keys=True, ensure_ascii=True) + "\n"
    write_bytes(path, text.encode("utf-8"))


def write_csv(path, header, rows):
    buf = io.StringIO()
    w = csv.writer(buf, lineterminator="\n")
    w.writerow(header)
    for r in rows:
        w.writerow(r)
    write_bytes(path, buf.getvalue().encode("utf-8"))


def measure(mid, value, unit, n, method, label, scope, sources, note, interval=None, status=None):
    m = {
        "id": mid,
        "value": value,
        "unit": unit,
        "n": n,
        "interval": interval,
        "method": method,
        "label": label,
        "scope": scope,
        "sources": sources,
        "note": note,
    }
    if status is not None:
        m["status"] = status
    return m


def not_measured(mid, scope, reason, sources, label="aws", method="not measured"):
    return measure(mid, None, None, 0, method, label, scope, sources, reason, None, "not measured")


def setup_matplotlib():
    import matplotlib

    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    return plt


def save_png(plt, fig, path):
    fig.savefig(path, dpi=110, metadata={"Software": None})
    plt.close(fig)
