"""Wilson score interval and a percentile bootstrap for F1 (standard library only)."""
import math
import random

Z95 = 1.959963984540054  # two-sided 95 %, full precision
CELLS = [
    ("match", "ACCEPTED"),
    ("match", "REJECTED"),
    ("match", "CONFLICT"),
    ("match", "UNRESOLVED"),
    ("non-match", "ACCEPTED"),
    ("non-match", "REJECTED"),
    ("non-match", "CONFLICT"),
    ("non-match", "UNRESOLVED"),
]


def wilson(successes, n, z=Z95):
    """Wilson score interval; (None, None) when n == 0."""
    if n == 0:
        return (None, None)
    p = successes / n
    z2 = z * z
    denom = 1.0 + z2 / n
    centre = (p + z2 / (2.0 * n)) / denom
    half = z * math.sqrt(p * (1.0 - p) / n + z2 / (4.0 * n * n)) / denom
    return (max(0.0, centre - half), min(1.0, centre + half))


def quantile(sorted_vals, q):
    """Linear-interpolation quantile (the numpy default), on an ascending list."""
    m = len(sorted_vals)
    if m == 0:
        return None
    pos = q * (m - 1)
    lo = int(math.floor(pos))
    hi = int(math.ceil(pos))
    if lo == hi:
        return sorted_vals[lo]
    return sorted_vals[lo] + (sorted_vals[hi] - sorted_vals[lo]) * (pos - lo)


def f1_from_counts(tp, fp, pos):
    """Phase 5 convention: harmonic mean of precision and recall (among candidate pairs);
    undefined (None) when precision or recall is undefined; 0 when both are defined and tp is 0."""
    if tp + fp == 0 or pos == 0:
        return None
    p = tp / (tp + fp)
    r = tp / pos
    if p + r == 0:
        return 0.0
    return 2.0 * p * r / (p + r)


def bootstrap_f1(cell_counts, seed_text, resamples=10000):
    """Percentile bootstrap of F1. cell_counts: 8 counts in CELLS order. The multiset of n labelled pairs
    that the confusion matrix defines is resampled with replacement (n draws per resample).
    Returns a dict. 'primary' drops replicates whose F1 is undefined (Phase 5 convention);
    'zeroFilled' scores a replicate with matches but no accepted pair as 0."""
    n = sum(cell_counts)
    out = {
        "resamples": resamples,
        "seed": seed_text,
        "n": n,
        "primary": None,
        "zeroFilled": None,
        "definedReplicates": 0,
        "undefinedReplicates": 0,
    }
    if n == 0:
        return out
    cum = []
    acc = 0
    for c in cell_counts:
        acc += c
        cum.append(acc)
    rng = random.Random(seed_text)
    idx = list(range(8))
    prim = []
    zf = []
    undefined = 0
    for _ in range(resamples):
        draws = rng.choices(idx, cum_weights=cum, k=n)
        c = [0] * 8
        for d in draws:
            c[d] += 1
        tp = c[0]
        fp = c[4]
        pos = c[0] + c[1] + c[2] + c[3]
        f = f1_from_counts(tp, fp, pos)
        if f is None:
            undefined += 1
            if pos > 0:
                zf.append(0.0)
        else:
            prim.append(f)
            zf.append(f)
    out["definedReplicates"] = len(prim)
    out["undefinedReplicates"] = undefined
    if prim:
        prim.sort()
        out["primary"] = (quantile(prim, 0.025), quantile(prim, 0.975))
    if zf:
        zf.sort()
        out["zeroFilled"] = (quantile(zf, 0.025), quantile(zf, 0.975), len(zf))
    return out
