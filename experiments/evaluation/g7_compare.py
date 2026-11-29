"""Group 7 helper: leaf-by-leaf comparison of two run outputs with run ID, timing, timestamp, path
and cluster-ID fields set aside. Standard library only; pure functions over text."""
import collections
import json
import re

RUNID_RE = re.compile(r"sc-run[:-]v1[:-][0-9a-f]{40,64}")
CLUSTER_RE = re.compile(r"\b(?:j-[A-Z0-9]{10,}|ig-[A-Z0-9]{10,}|s-[A-Z0-9]{10,})\b")
ISO_RE = re.compile(r"\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}:\d{2}(?:\.\d+)?(?:Z|[+-]\d{2}:?\d{2})?")
COMPACT_TS_RE = re.compile(r"\b\d{8}T\d{6}Z\b")
HTTP_DATE_RE = re.compile(r"\b[A-Z][a-z]{2}, \d{2} [A-Z][a-z]{2} \d{4} \d{2}:\d{2}:\d{2} GMT\b")

RULES = collections.OrderedDict([
    ("run-id", "key named runId, or a string that is a run ID (sc-run:v1:HEX or sc-run-v1-HEX): replaced by <RUNID>"),
    ("timing", "any path segment timingsMillis, or a field name ending in Millis, Seconds, Duration or Elapsed"),
    ("timestamp", "a field name ending in Utc, Date, DateTime, Timestamp, Timestamps, Time or Timeline, "
                  "or a string that is an ISO or compact timestamp or an HTTP date: replaced by <TS>"),
    ("path", "a string starting with / or s3:// or file:, or holding arn:aws, or a field named path, uri or location"),
    ("cluster-id", "an EMR cluster, instance-group or step ID (j-..., ig-..., s-...): replaced by <CLUSTERID>"),
])

_TIMING_NAME = re.compile(r"(?i)(millis|seconds|duration|elapsed)$")
_TS_NAME = re.compile(r"(?i)(utc|date|datetime|timestamp|timestamps|time|timeline)$")
_PATH_NAME = re.compile(r"(?i)^(path|uri|location)$")


def collapse(path):
    """Collapse array indices so a field is named once."""
    return re.sub(r"\[[0-9]+\]", "[*]", path)


def leaves(o, p=""):
    if isinstance(o, dict):
        for k in sorted(o):
            for x in leaves(o[k], p + "/" + str(k)):
                yield x
    elif isinstance(o, list):
        for i, v in enumerate(o):
            for x in leaves(v, p + "[%d]" % i):
                yield x
    else:
        yield p, o


def last_segment(path):
    seg = path.rsplit("/", 1)[-1]
    return re.sub(r"\[[0-9]+\]", "", seg)


def set_aside_rule(path, value):
    """Name of the set-aside rule that applies to the whole leaf, or ''."""
    seg = last_segment(path)
    if seg == "runId":
        return "run-id"
    if "/timingsMillis/" in path + "/" or _TIMING_NAME.search(seg):
        return "timing"
    if _TS_NAME.search(seg):
        return "timestamp"
    if _PATH_NAME.match(seg):
        return "path"
    if isinstance(value, str):
        if RUNID_RE.fullmatch(value):
            return "run-id"
        if ISO_RE.fullmatch(value) or COMPACT_TS_RE.fullmatch(value) or HTTP_DATE_RE.fullmatch(value):
            return "timestamp"
        if value.startswith(("/", "s3://", "file:")) or "arn:aws" in value:
            return "path"
    return ""


def normalize(value):
    """Replace run IDs, cluster IDs and timestamps inside a value; returns (text, set of rule names used)."""
    s = value if isinstance(value, str) else json.dumps(value, sort_keys=True, separators=(",", ":"))
    used = set()
    for name, rx, ph in (("run-id", RUNID_RE, "<RUNID>"), ("cluster-id", CLUSTER_RE, "<CLUSTERID>"),
                         ("timestamp", ISO_RE, "<TS>"), ("timestamp", COMPACT_TS_RE, "<TS>"),
                         ("timestamp", HTTP_DATE_RE, "<TS>")):
        s, n = rx.subn(ph, s)
        if n:
            used.add(name)
    return s, used


def compare_leaves(a, b):
    """a, b: dict path -> value. Returns (stats, differing rows, set-aside rows).

    stats keys: total, equal_raw, equal_normalized, set_aside, differ, only_in_one, raw_unequal.
    differing rows: (path, a_text, b_text, kind). set-aside rows: (collapsed path, rule)."""
    keys = sorted(set(a) | set(b))
    st = collections.Counter()
    diffs = []
    aside = collections.Counter()
    for k in keys:
        st["total"] += 1
        if k not in a or k not in b:
            st["only_in_one"] += 1
            st["raw_unequal"] += 1
            diffs.append((k, str(a.get(k, "<missing>")), str(b.get(k, "<missing>")), "only-in-one"))
            continue
        va, vb = a[k], b[k]
        if va == vb:
            st["equal_raw"] += 1
            continue
        st["raw_unequal"] += 1
        rule = set_aside_rule(k, va) or set_aside_rule(k, vb)
        if rule:
            st["set_aside"] += 1
            aside[(collapse(k), rule)] += 1
            continue
        na, _ = normalize(va)
        nb, _ = normalize(vb)
        if na == nb:
            st["equal_normalized"] += 1
            continue
        st["differ"] += 1
        diffs.append((k, str(va), str(vb), "differs"))
    return st, diffs, aside


def json_leaves(text, is_jsonl):
    if is_jsonl:
        rows = [json.loads(l) for l in text.split("\n") if l.strip()]
        return dict(leaves(rows))
    return dict(leaves(json.loads(text)))


def text_leaves(text, name):
    """Leaves of a text file. 06 (S3 prefix sizes) and 09 (line counts) get key/value forms;
    every other text file is compared line by line (key = line number)."""
    lines = text.split("\n")
    if lines and lines[-1] == "":
        lines = lines[:-1]
    if name.startswith("06-"):
        out = {}
        prefix = None
        for l in lines:
            m = re.match(r"^\s*Total Objects:\s*(\d+)", l)
            n = re.match(r"^\s*Total Size:\s*(\d+)", l)
            if m and prefix is not None:
                out[prefix + "/objects"] = int(m.group(1))
            elif n and prefix is not None:
                out[prefix + "/bytes"] = int(n.group(1))
            elif l.strip():
                prefix = RUNID_RE.sub("<RUNID>", l.strip())
        return out
    if name.startswith("09-"):
        out = {}
        for l in lines:
            parts = l.split()
            if len(parts) == 2 and parts[1].isdigit():
                out["/" + parts[0]] = int(parts[1])
            elif l.strip():
                out["/line[%d]" % (len(out) + 1)] = l
        return out
    return {"/line[%05d]" % (i + 1): l for i, l in enumerate(lines)}
