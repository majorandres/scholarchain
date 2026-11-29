"""Shared helpers of the group 4 and group 5 scripts (standard library only).

Deterministic writers (sorted keys, fixed float formatting, LF line ends, no timestamps), the
measure record of summary.json, Wilson intervals, a seeded cluster bootstrap and a linear
interpolation percentile. Imported by g4_answers.py and g5_performance.py.
"""
import csv
import json
import math
import os
import random

FLOAT_DIGITS = 6


def clean(x):
    """Round floats recursively so that json output is stable."""
    if isinstance(x, float):
        if math.isnan(x) or math.isinf(x):
            return None
        return round(x, FLOAT_DIGITS)
    if isinstance(x, dict):
        return {str(k): clean(v) for k, v in x.items()}
    if isinstance(x, (list, tuple)):
        return [clean(v) for v in x]
    return x


def write_json(path, obj):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(clean(obj), f, indent=1, sort_keys=True, ensure_ascii=False)
        f.write("\n")


def fcell(v):
    if v is None:
        return ""
    if isinstance(v, bool):
        return "true" if v else "false"
    if isinstance(v, float):
        if math.isnan(v) or math.isinf(v):
            return ""
        return ("%." + str(FLOAT_DIGITS) + "f") % v
    return str(v)


def write_csv(path, header, rows):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", encoding="utf-8", newline="") as f:
        w = csv.writer(f, lineterminator="\n")
        w.writerow(header)
        for r in rows:
            w.writerow([fcell(c) for c in r])


def measure(mid, value, unit, n, method, label, scope, sources, note="", interval=None, status=None):
    m = {
        "id": mid,
        "value": value,
        "unit": unit,
        "n": n,
        "interval": interval,
        "method": method,
        "label": label,
        "scope": scope,
        "sources": list(sources),
        "note": note,
    }
    if status is not None:
        m["status"] = status
    return m


def not_measured(mid, unit, method, label, scope, reason, sources=()):
    return measure(mid, None, unit, 0, method, label, scope, sources, note=reason, status="not measured: " + reason)


def ratio(a, b):
    return None if not b else a / float(b)


def wilson(k, n, z=1.959964, unit="claims"):
    """Wilson score interval for a proportion; None when n is 0. `unit` names what is counted, in the method string."""
    if n <= 0:
        return None
    p = k / float(n)
    d = 1 + z * z / n
    c = (p + z * z / (2.0 * n)) / d
    h = z * math.sqrt(p * (1 - p) / n + z * z / (4.0 * n * n)) / d
    return {"low": max(0.0, c - h), "high": min(1.0, c + h), "level": 0.95, "method": "Wilson score, %s treated as independent" % unit}


def percentile(values, p):
    """Linear interpolation (numpy default, 'type 7'). p in 0..100."""
    v = sorted(values)
    if not v:
        return None
    if len(v) == 1:
        return float(v[0])
    k = (len(v) - 1) * p / 100.0
    lo = int(math.floor(k))
    hi = int(math.ceil(k))
    if lo == hi:
        return float(v[lo])
    return v[lo] + (v[hi] - v[lo]) * (k - lo)


def cluster_bootstrap_ratio(pairs, seed, resamples=2000):
    """pairs: list of (numerator, denominator) per cluster (here, per answer).

    Resamples clusters with replacement; the statistic is sum(num)/sum(den). Returns a 95 percent
    percentile interval, or None for fewer than 2 clusters or a zero denominator.
    """
    pairs = [p for p in pairs if p[1] > 0]
    if len(pairs) < 2:
        return None
    rng = random.Random(seed)
    n = len(pairs)
    vals = []
    for _ in range(resamples):
        a = b = 0
        for _i in range(n):
            x, y = pairs[rng.randrange(n)]
            a += x
            b += y
        vals.append(a / float(b))
    vals.sort()
    return {
        "low": vals[int(0.025 * (resamples - 1))],
        "high": vals[int(math.ceil(0.975 * (resamples - 1)))],
        "level": 0.95,
        "method": "cluster bootstrap over answers, %d resamples, seed %d, percentile interval" % (resamples, seed),
    }
