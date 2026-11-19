#!/usr/bin/env python3
"""Bounded tier-main enrichment fetcher (Phase 5, decisions E3 and E4). Standard library plus the helpers of
fetch_samples.py (PyYAML is imported there).

The human runs this script; an agent only dry-runs it. Two commands, in a plain shell, from the repository root:

    python3 -B datasets/scripts/fetch_enrichment.py --dry-run
    python3 -B datasets/scripts/fetch_enrichment.py --i-approve-network

Inputs (local only, streamed, nothing is decompressed to disk):
  * the tier-main bz2 file datasets/raw/dblp/2026-11-01/subsets/tier-main/dblp-tier-main.xml.bz2
  * DOIs: the `<ee>` https://doi.org/... links of its article and inproceedings records, lower-cased through the
    manifest's doi rule (fetch_samples.norm_doi), distinct, ascending.
  * ORCIDs: the orcid.org `<url>` links of its homepages/ www records, and the authorships of the OpenAlex
    records fetched here.

Sources, labels and limits (decision E4 labels; E3 limits):
  1. OpenAlex  openalex-api.tier-main.v1
       keyless:  GET https://api.openalex.org/works/doi:<doi>?select=...   at most 8 requests/second
       keyed:    when OPENALEX_API_KEY is set in the environment, batched
                 GET /works?filter=doi:a|b|...&per-page=50&select=...    50 DOIs a call, at most 25 calls/second
       The key is only checked for set or not set, then sent as the `api_key` query parameter. It is never printed,
       logged, written to a file, or shown in an error text (every text passes through redact()).
  2. Crossref  crossref-api.tier-main.v1   1 request/second, at most 3,000 DOIs in the selection (decision P5-1,
       which amends E3). The selection is the OpenAlex misses plus a fixed sample:
         * misses: DOIs whose latest OpenAlex index entry is `miss`, ascending.
         * sample: the first N (--crossref-sample N, default 3000, N >= 0) tier-main DOIs in sha256 byte order. The
           hashed string is the normalized DOI exactly as this script holds it (the manifest's doi rule: lower-cased,
           https://doi.org/ prefix removed; e.g. "10.1145/3539597.3572333"), encoded as UTF-8. Digests are compared as
           raw 32-byte values, ascending. The sample depends only on the tier-main DOI set (after --max-dois) and N,
           never on any OpenAlex result.
         * order of the combined list: misses first (ascending), then the sample (sha256 order) without the DOIs
           already listed as misses. The cap of 3,000 then keeps the FIRST 3,000 entries of that list, cached or not.
           A cached key inside the kept list is never requested again; a key cached from some other selection but
           outside the kept list neither counts against the cap nor is requested. So the cap is never raised, and the
           truncation (misses win over the sample tail) is deterministic. Plan and receipt show the counts: misses,
           sample, overlap, union, kept after the cap.
         * --crossref-sample 0 reproduces the old E3 rule (OpenAlex misses only).
       Trimmed to the fields J02 maps (DOI, type, title, container-title, publisher, ISSN, issued, the two counts,
       author given/family/sequence/ORCID/affiliation names); no abstract (P3-3).
  3. ORCID     orcid-public-api-v3.0.tier-main.v1   anonymous public API v3.0, at most 5 requests/second, at most
       2,000 iDs, trimmed to iD, names and affiliation names (P3-9).

Run rules:
  * --dry-run prints the request counts and a time estimate and makes no network call.
  * Without --i-approve-network (and without --dry-run) it refuses to start and makes no network call.
  * Resumable: every source has an append-only index (index.jsonl) beside its data. A key whose latest index entry
    is `ok` or `miss` is never requested again; a `failed` key is retried on the next run.
  * Data goes to <out-root>/<source>/<label>/ as gzip JSONL (works.jsonl.gz, records.jsonl.gz for ORCID), one
    trimmed record per line in the same shape as datasets/samples/ (the trim functions of fetch_samples.py), so J02
    reads both unchanged. OpenAlex lines also carry `topics` (id, display_name, score), which J02 maps. Every flush
    appends one more gzip member to the file; a reader (gzip, Hadoop) reads the concatenation. Nothing is rewritten
    or deleted.
  * fetch-receipt.json (in <out-root>) lists counts, failures, dates and sha256 values. A receipt from an earlier
    run is renamed to fetch-receipt.<UTC timestamp>.json, never overwritten.
  * Retries: 429, 5xx and network errors are retried up to 4 times with exponential backoff (2 s doubling, at most
    60 s; Retry-After is honored up to 120 s). A source stops after 20 failed requests in a row, or at once on
    HTTP 401/403.

Environment variable names (values are never printed or written):
  OPENALEX_API_KEY            optional secret; selects keyed batch mode
  SCHOLARCHAIN_CONTACT_EMAIL  optional; sent as `mailto` to OpenAlex and Crossref and in the User-Agent. Or give the
                              NAME of another variable with --contact-env NAME. No address is hard-coded.
"""
import argparse
import concurrent.futures
import gzip
import hashlib
import html
import json
import math
import os
import re
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

sys.dont_write_bytecode = True
sys.path.insert(0, str(Path(__file__).resolve().parent))
import dblp_stream  # noqa: E402
import fetch_samples as fs  # noqa: E402

DATASETS = Path(__file__).resolve().parent.parent
DEFAULT_OUT = DATASETS / "raw"
DEFAULT_TIER = DATASETS / "raw" / "dblp" / "2026-11-01" / "subsets" / "tier-main" / "dblp-tier-main.xml.bz2"
SCRIPT_VERSION = "fetch-enrichment-v2"
RECEIPT_VERSION = 2

LABELS = {"openalex": "openalex-api.tier-main.v1", "crossref": "crossref-api.tier-main.v1",
          "orcid": "orcid-public-api-v3.0.tier-main.v1"}
DATA_NAME = {"openalex": "works.jsonl.gz", "crossref": "works.jsonl.gz", "orcid": "records.jsonl.gz"}

OPENALEX_KEY_ENV = "OPENALEX_API_KEY"
DEFAULT_CONTACT_ENV = "SCHOLARCHAIN_CONTACT_EMAIL"
OPENALEX_KEY_PARAM = "api_key"  # UNVERIFIED parameter name for the keyed mode; see the report

# Rates are requests (calls) per second. Hard ceilings: a command-line option may lower them, never raise them.
OPENALEX_RATE_KEYLESS = 8.0
OPENALEX_RATE_KEYED = 25.0
CROSSREF_RATE = 1.0
ORCID_RATE = 5.0
OPENALEX_BATCH = 50
CROSSREF_CAP = 3000
CROSSREF_SAMPLE_DEFAULT = 3000
ORCID_CAP = 2000
WORKERS = {"openalex": 4, "crossref": 1, "orcid": 2}
MAX_RETRIES = 4
BACKOFF_BASE_S = 2.0
BACKOFF_MAX_S = 60.0
RETRY_AFTER_MAX_S = 120.0
ABORT_AFTER_FAILED_IN_A_ROW = 20
MAX_RESPONSE_BYTES = 8 * 1024 * 1024
CHUNK_UNITS = 200
FLUSH_EVERY = 100

# The fields J02 (OpenAlexNormalizer) reads, plus primary_location, from which primary_source is built.
OPENALEX_SELECT = ("id,doi,title,publication_year,type,cited_by_count,referenced_works_count,primary_location,"
                   "authorships,topics")

_EE_RE = re.compile(rb"<ee(?:\s[^>]*)?>\s*(https?://(?:dx\.)?doi\.org/[^<]*?)\s*</ee>", re.I)
_HOME_ORCID_RE = re.compile(
    rb"<url(?:\s[^>]*)?>\s*(https?://(?:www\.)?orcid\.org/[0-9]{4}-[0-9]{4}-[0-9]{4}-[0-9]{3}[0-9Xx])\s*</url>", re.I)
WORK_TYPES = ("article", "inproceedings")


def utc_now():
    return datetime.now(timezone.utc)


def iso(dt):
    return dt.strftime("%Y-%m-%dT%H:%M:%SZ")


# ------------------------------------------------------------------------------------------ inputs

def extract_inputs(path):
    """Stream the tier-main bz2. Returns (dois ascending, homepage orcids ascending, stats)."""
    dois, orcids = set(), set()
    stats = {"works": 0, "works_with_doi": 0, "bad_doi_links": 0, "homepages": 0, "homepages_with_orcid": 0}
    sha, size = dblp_stream.sha256_file(path)
    stats["tier_file_sha256"], stats["tier_file_bytes"] = sha, size
    with dblp_stream.open_binary(path) as f:
        for rec in dblp_stream.records(f):
            if rec[0] == "header":
                continue
            typ, key, body = rec
            if typ in WORK_TYPES:
                stats["works"] += 1
                found = False
                for m in _EE_RE.finditer(body):
                    link = fs_unescape(m.group(1))
                    try:
                        dois.add(fs.norm_doi(link))
                        found = True
                    except ValueError:
                        stats["bad_doi_links"] += 1
                stats["works_with_doi"] += 1 if found else 0
            elif typ == "www" and key and key.startswith("homepages/"):
                stats["homepages"] += 1
                got = False
                for m in _HOME_ORCID_RE.finditer(body):
                    o = fs.norm_orcid(fs_unescape(m.group(1)))
                    if o:
                        orcids.add(o)
                        got = True
                stats["homepages_with_orcid"] += 1 if got else 0
    dois.discard("")
    return sorted(dois), sorted(orcids), stats


def fs_unescape(b):
    return html.unescape(b.decode("latin-1"))


# ------------------------------------------------------------------------------------------ files

def source_dir(out_root, source):
    return Path(out_root) / source / LABELS[source]


def read_index(path):
    """key -> latest entry (a later line wins)."""
    latest = {}
    if Path(path).is_file():
        with open(path, encoding="utf-8") as f:
            for line in f:
                line = line.strip()
                if not line:
                    continue
                try:
                    e = json.loads(line)
                except ValueError:
                    continue  # a torn last line from an interrupted run
                if "key" in e:
                    latest[e["key"]] = e
    return latest


def read_data(path):
    """Yield the records of a (multi-member) gzip JSONL file; nothing when absent."""
    p = Path(path)
    if not p.is_file():
        return
    with gzip.open(p, "rt", encoding="utf-8") as f:
        for line in f:
            if line.strip():
                yield json.loads(line)


class Sink:
    """Append-only writer for one source. The data member is written before its index lines."""

    def __init__(self, directory, source, now):
        self.dir = Path(directory)
        self.data = self.dir / DATA_NAME[source]
        self.index = self.dir / "index.jsonl"
        self.now = now
        self.lines, self.entries = [], []

    def add(self, key, status, record, http, note):
        if record is not None:
            self.lines.append(json.dumps(record, sort_keys=True, ensure_ascii=False) + "\n")
        e = {"key": key, "status": status, "http": http, "ts": iso(self.now())}
        if note:
            e["note"] = note
        self.entries.append(e)
        if len(self.entries) >= FLUSH_EVERY:
            self.flush()

    def flush(self):
        if not self.entries:
            return
        self.dir.mkdir(parents=True, exist_ok=True)
        if self.lines:
            with open(self.data, "ab") as f:
                f.write(gzip.compress("".join(self.lines).encode("utf-8"), mtime=0))
                f.flush()
                os.fsync(f.fileno())
        with open(self.index, "a", encoding="utf-8") as f:
            f.write("".join(json.dumps(e, sort_keys=True) + "\n" for e in self.entries))
            f.flush()
        self.lines, self.entries = [], []


# ------------------------------------------------------------------------------------------ http layer

def real_http(url, headers, timeout=60):
    """Returns (status, body, response headers lower-cased). Status 0 for a network error."""
    req = urllib.request.Request(url, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            body = r.read(MAX_RESPONSE_BYTES + 1)
            return r.status, body, {k.lower(): v for k, v in r.headers.items()}
    except urllib.error.HTTPError as e:
        return e.code, e.read(4096), {k.lower(): v for k, v in (e.headers or {}).items()}
    except Exception as e:  # network error, timeout
        return 0, type(e).__name__.encode(), {}


class Ctx:
    def __init__(self, http, clock, sleep, now, secrets, mailto):
        self.http, self.clock, self.sleep, self.now = http, clock, sleep, now
        self.secrets = [s for s in secrets if s]
        self.mailto = mailto
        self.lock = threading.Lock()
        self.requests = {}
        self.retries = {}
        self.statuses = {}

    def redact(self, text):
        for s in self.secrets:
            text = text.replace(s, "***")
        return text

    def count(self, source, status, retry):
        with self.lock:
            self.requests[source] = self.requests.get(source, 0) + 1
            if retry:
                self.retries[source] = self.retries.get(source, 0) + 1
            k = "%s:%s" % (source, status)
            self.statuses[k] = self.statuses.get(k, 0) + 1


class Limiter:
    """At most `rate` acquisitions per second, shared by the worker threads."""

    def __init__(self, ctx, rate):
        self.ctx, self.interval, self.next = ctx, 1.0 / rate, None
        self.lock = threading.Lock()

    def acquire(self):
        with self.lock:
            now = self.ctx.clock()
            t = now if self.next is None else max(now, self.next)
            self.next = t + self.interval
            wait = t - now
        if wait > 0:
            self.ctx.sleep(wait)


def user_agent(ctx):
    base = "ScholarChainEnrichmentFetcher/1.0 (course project; bounded tier-main fetch"
    return base + (("; mailto:" + ctx.mailto) if ctx.mailto else "") + ")"


def get(ctx, source, url, headers, limiter):
    """One logical GET with bounded retries. Returns (status, body, headers); status 0 is a network error."""
    h = dict(headers, **{"User-Agent": user_agent(ctx)})
    status, body, rh = 0, b"", {}
    for attempt in range(MAX_RETRIES + 1):
        limiter.acquire()
        status, body, rh = ctx.http(url, h)
        ctx.count(source, status, attempt > 0)
        if status == 200 and len(body) > MAX_RESPONSE_BYTES:
            return -1, b"response too large", rh
        if not (status == 0 or status == 429 or 500 <= status < 600):
            return status, body, rh
        if attempt == MAX_RETRIES:
            break
        wait = min(BACKOFF_BASE_S * (2 ** attempt), BACKOFF_MAX_S)
        ra = (rh or {}).get("retry-after", "")
        if ra.strip().isdigit():
            wait = min(float(ra), RETRY_AFTER_MAX_S)
        ctx.sleep(wait)
    return status, body, rh


# ------------------------------------------------------------------------------------------ record shaping

def trim_openalex(w):
    rec = fs.trim_openalex(w)
    rec["topics"] = [{"id": t.get("id"), "display_name": t.get("display_name"), "score": t.get("score")}
                     for t in (w.get("topics") or []) if isinstance(t, dict)]
    return rec


def parse_json(body):
    try:
        return json.loads(body.decode("utf-8"))
    except (ValueError, UnicodeDecodeError):
        return None


def result(key, status, record=None, http=None, note=None):
    return (key, status, record, http, note)


def failed_note(ctx, status, body):
    return ctx.redact("HTTP %s %s" % (status, body[:80].decode("utf-8", "replace").replace("\n", " ")))


# ------------------------------------------------------------------------------------------ source fetchers

def make_openalex(ctx, key):
    def params(extra):
        p = dict(extra)
        p["select"] = OPENALEX_SELECT
        if ctx.mailto:
            p["mailto"] = ctx.mailto
        if key:
            p[OPENALEX_KEY_PARAM] = key
        return urllib.parse.urlencode(p, safe=",|:")

    def single(keys, limiter):
        doi = keys[0]
        url = "https://api.openalex.org/works/doi:%s?%s" % (urllib.parse.quote(doi, safe="/"), params({}))
        status, body, _ = get(ctx, "openalex", url, {"Accept": "application/json"}, limiter)
        if status == 200:
            w = parse_json(body)
            if isinstance(w, dict) and w.get("id"):
                return [result(doi, "ok", trim_openalex(w), 200)]
            return [result(doi, "failed", None, 200, "unparseable response")]
        if status == 404:
            return [result(doi, "miss", None, 404)]
        return [result(doi, "failed", None, status, failed_note(ctx, status, body))]

    def batch(keys, limiter):
        filt = "doi:" + "|".join(keys)
        url = "https://api.openalex.org/works?%s" % params({"filter": filt, "per-page": str(OPENALEX_BATCH)})
        status, body, _ = get(ctx, "openalex", url, {"Accept": "application/json"}, limiter)
        doc = parse_json(body) if status == 200 else None
        if status != 200 or not isinstance(doc, dict) or not isinstance(doc.get("results"), list):
            note = failed_note(ctx, status, body) if status != 200 else "unparseable response"
            return [result(k, "failed", None, status, note) for k in keys]
        by = {}
        for w in doc["results"]:
            if isinstance(w, dict) and w.get("id") and w.get("doi"):
                try:
                    by[fs.norm_doi(w["doi"])] = w
                except ValueError:
                    pass
        return [result(k, "ok", trim_openalex(by[k]), 200) if k in by else result(k, "miss", None, 200)
                for k in keys]

    return single, batch


def make_crossref(ctx):
    def one(keys, limiter):
        doi = keys[0]
        url = "https://api.crossref.org/works/" + urllib.parse.quote(doi, safe="/")
        if ctx.mailto:
            url += "?" + urllib.parse.urlencode({"mailto": ctx.mailto})
        status, body, _ = get(ctx, "crossref", url, {"Accept": "application/json"}, limiter)
        if status == 200:
            m = parse_json(body)
            if isinstance(m, dict) and isinstance(m.get("message"), dict) and m["message"].get("DOI"):
                return [result(doi, "ok", fs.trim_crossref(m), 200)]
            return [result(doi, "failed", None, 200, "unparseable response")]
        if status == 404:
            return [result(doi, "miss", None, 404)]
        return [result(doi, "failed", None, status, failed_note(ctx, status, body))]
    return one


def make_orcid(ctx):
    def one(keys, limiter):
        iid = keys[0]
        url = "https://pub.orcid.org/v3.0/%s/record" % iid
        status, body, _ = get(ctx, "orcid", url, {"Accept": "application/json"}, limiter)
        if status == 200:
            r = parse_json(body)
            if isinstance(r, dict) and (r.get("orcid-identifier") or {}).get("path"):
                return [result(iid, "ok", fs.trim_orcid(r), 200)]
            return [result(iid, "failed", None, 200, "unparseable response")]
        if status in (404, 409, 410):  # not found, locked, deprecated
            return [result(iid, "miss", None, status)]
        return [result(iid, "failed", None, status, failed_note(ctx, status, body))]
    return one


# ------------------------------------------------------------------------------------------ driver

def pending_keys(keys, idx):
    return [k for k in keys if (idx.get(k) or {}).get("status") not in ("ok", "miss")]


def run_source(ctx, source, units, fetch_unit, sink, rate, workers):
    """Fetch every unit (a list of keys) with `workers` threads sharing one rate limiter."""
    summary = {"ok": 0, "miss": 0, "failed": 0, "aborted": None, "failures": []}
    limiter = Limiter(ctx, rate)
    in_a_row = 0
    try:
        with concurrent.futures.ThreadPoolExecutor(max_workers=workers) as ex:
            for i in range(0, len(units), CHUNK_UNITS):
                if summary["aborted"]:
                    break
                for res in ex.map(lambda u: fetch_unit(u, limiter), units[i:i + CHUNK_UNITS]):
                    for key, status, rec, http, note in res:
                        sink.add(key, status, rec, http, note)
                        summary[status] += 1
                        if status == "failed" and len(summary["failures"]) < 200:
                            summary["failures"].append({"key": key, "http": http, "note": note})
                    if all(r[1] == "failed" for r in res):
                        in_a_row += 1
                        if res[0][3] in (401, 403):
                            summary["aborted"] = "HTTP %s from %s; stopped" % (res[0][3], source)
                        elif in_a_row >= ABORT_AFTER_FAILED_IN_A_ROW:
                            summary["aborted"] = "%d failed requests in a row; stopped" % in_a_row
                    else:
                        in_a_row = 0
                    if summary["aborted"]:
                        break
                sink.flush()
    finally:
        sink.flush()
    return summary


def chunks(seq, n):
    return [seq[i:i + n] for i in range(0, len(seq), n)]


# ------------------------------------------------------------------------------------------ plan

def orcid_candidates(out_root, home_orcids):
    """ORCIDs to fetch, in priority order: in both the homepages and the fetched OpenAlex authorships, then OpenAlex
    only, then homepages only; each group ascending."""
    oa = set()
    for w in read_data(source_dir(out_root, "openalex") / DATA_NAME["openalex"]):
        for a in w.get("authorships") or []:
            o = fs.norm_orcid(((a.get("author") or {}).get("orcid")) or "")
            if o:
                oa.add(o)
    home = set(home_orcids)
    return sorted(oa & home) + sorted(oa - home) + sorted(home - oa), len(oa)


def crossref_candidates(out_root, all_dois):
    oa_idx = read_index(source_dir(out_root, "openalex") / "index.jsonl")
    misses = sorted(k for k, e in oa_idx.items() if e.get("status") == "miss")
    unknown = len(pending_keys(all_dois, oa_idx))
    return misses, unknown


def sha256_sample(dois, n):
    """The first n DOIs in ascending order of sha256(doi.encode("utf-8")) taken as raw bytes (decision P5-1)."""
    n = max(int(n), 0)
    if n == 0:
        return []
    return sorted(dois, key=lambda d: hashlib.sha256(d.encode("utf-8")).digest())[:n]


def crossref_selection(out_root, dois, sample_n, cap):
    """Misses first (ascending), then the sha256 sample minus the misses; the first `cap` entries are kept.
    Returns (kept list, counts). Independent of OpenAlex results except through the misses part."""
    misses, unknown = crossref_candidates(out_root, dois)
    sample = sha256_sample(dois, sample_n)
    ms = set(misses)
    union = misses + [d for d in sample if d not in ms]
    kept = union[:cap]
    counts = {"sample_n": sample_n, "sample_rule": "first N tier-main DOIs by sha256(normalized DOI, UTF-8) bytes",
              "misses": len(misses), "sample": len(sample), "overlap": len(sample) - (len(union) - len(misses)),
              "union": len(union), "cap": cap, "after_cap": len(kept), "dropped_by_cap": len(union) - len(kept),
              "openalex_unknown": unknown}
    return kept, counts


def make_plan(a, dois, home_orcids, keyed):
    out = a.out_root
    oa_idx = read_index(source_dir(out, "openalex") / "index.jsonl")
    cr_idx = read_index(source_dir(out, "crossref") / "index.jsonl")
    or_idx = read_index(source_dir(out, "orcid") / "index.jsonl")
    plan = {"keyed": keyed}
    oa_rate = min(a.openalex_rate or 1e9, OPENALEX_RATE_KEYED if keyed else OPENALEX_RATE_KEYLESS)
    todo = pending_keys(dois, oa_idx)
    batchable = [d for d in todo if not re.search(r"[,|]", d)] if keyed else []
    singles = [d for d in todo if d not in set(batchable)] if keyed else todo
    calls = math.ceil(len(batchable) / OPENALEX_BATCH) + len(singles)
    plan["openalex"] = {"dois": len(dois), "cached": len(dois) - len(todo), "to_request": len(todo),
                        "requests": calls, "rate": oa_rate, "seconds": calls / oa_rate}
    cap = min(a.crossref_cap, CROSSREF_CAP)
    cands, sel = crossref_selection(out, dois, a.crossref_sample, cap)
    unknown = sel["openalex_unknown"]
    cr_todo = pending_keys(cands, cr_idx)
    # DOIs OpenAlex has not answered yet may still turn out to be misses; each adds at most one entry to the list.
    upper = min(cap, sel["union"] + unknown) - (len(cands) - len(cr_todo))
    upper = max(upper, len(cr_todo))
    cr_rate = min(a.crossref_rate or 1e9, CROSSREF_RATE)
    plan["crossref"] = dict(sel, known_openalex_misses=sel["misses"],
                            cached=len(cands) - len(cr_todo), requests_now=len(cr_todo),
                            requests_upper_bound=upper, rate=cr_rate, seconds_upper_bound=upper / cr_rate)
    orc, oa_orcids = orcid_candidates(out, home_orcids)
    cap = min(a.orcid_cap, ORCID_CAP)
    cands = orc[:cap]
    or_todo = pending_keys(cands, or_idx)
    or_rate = min(a.orcid_rate or 1e9, ORCID_RATE)
    plan["orcid"] = {"cap": cap, "homepage_orcids": len(home_orcids), "openalex_orcids_cached": oa_orcids,
                     "candidates": len(orc), "cached": len(cands) - len(or_todo), "requests": len(or_todo),
                     "rate": or_rate, "seconds": len(or_todo) / or_rate}
    return plan


def fmt_s(sec):
    sec = int(round(sec))
    return "%dh %02dm %02ds" % (sec // 3600, (sec % 3600) // 60, sec % 60)


def print_plan(say, a, stats, plan):
    say("tier-main input: %s" % a.tier_file)
    say("  sha256 %s, %d bytes" % (stats["tier_file_sha256"], stats["tier_file_bytes"]))
    say("  works (article, inproceedings): %d; with a DOI link: %d; distinct DOIs: %d; unusable DOI links: %d" % (
        stats["works"], stats["works_with_doi"], plan["openalex"]["dois"], stats["bad_doi_links"]))
    say("  homepages: %d; with an ORCID link: %d; distinct homepage ORCIDs: %d" % (
        stats["homepages"], stats["homepages_with_orcid"], plan["orcid"]["homepage_orcids"]))
    say("output root: %s" % a.out_root)
    o, c, r = plan["openalex"], plan["crossref"], plan["orcid"]
    if plan["keyed"]:
        say("OpenAlex mode: keyed batches of %d DOIs (%s is set), at most %.0f calls/second" % (
            OPENALEX_BATCH, OPENALEX_KEY_ENV, o["rate"]))
    else:
        say("OpenAlex mode: keyless single-entity GET by DOI (%s is not set), at most %.0f requests/second" % (
            OPENALEX_KEY_ENV, o["rate"]))
    say("OpenAlex : %d DOIs, %d already cached, %d to request in %d requests, about %s" % (
        o["dois"], o["cached"], o["to_request"], o["requests"], fmt_s(o["seconds"])))
    say("Crossref : OpenAlex misses plus the first %d DOIs by sha256(doi), cap %d, %.0f request/second. Known "
        "OpenAlex misses: %d; DOIs still unanswered by OpenAlex: %d" % (
            c["sample_n"], c["cap"], c["rate"], c["known_openalex_misses"], c["openalex_unknown"]))
    say("            selection: misses %d + sample %d - overlap %d = %d; kept after the cap %d (dropped %d)" % (
        c["misses"], c["sample"], c["overlap"], c["union"], c["after_cap"], c["dropped_by_cap"]))
    say("            requests now: %d, upper bound after OpenAlex finishes: %d, about %s at most" % (
        c["requests_now"], c["requests_upper_bound"], fmt_s(c["seconds_upper_bound"])))
    say("ORCID    : cap %d iDs, %.0f requests/second; candidates now %d (homepages %d, from cached OpenAlex %d), "
        "%d cached, %d requests, about %s" % (
            r["cap"], r["rate"], r["candidates"], r["homepage_orcids"], r["openalex_orcids_cached"], r["cached"],
            r["requests"], fmt_s(r["seconds"])))
    total = o["seconds"] + c["seconds_upper_bound"] + r["seconds"]
    say("Estimated total at the stated rates (upper bound for Crossref; real latency adds some): %s" % fmt_s(total))


# ------------------------------------------------------------------------------------------ run

def file_facts(path):
    p = Path(path)
    if not p.is_file():
        return None
    sha, size = dblp_stream.sha256_file(p)
    return {"path": str(p), "bytes": size, "sha256": sha}


def count_records(path):
    return sum(1 for _ in read_data(path))


def write_receipt(a, ctx, stats, plan, summaries, started, finished):
    out = Path(a.out_root)
    out.mkdir(parents=True, exist_ok=True)
    path = out / "fetch-receipt.json"
    if path.exists():
        stamp = datetime.fromtimestamp(path.stat().st_mtime, timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        n, target = 0, out / ("fetch-receipt.%s.json" % stamp)
        while target.exists():
            n += 1
            target = out / ("fetch-receipt.%s.%d.json" % (stamp, n))
        os.rename(path, target)
    sources = {}
    for s in ("openalex", "crossref", "orcid"):
        d = source_dir(out, s)
        idx = read_index(d / "index.jsonl")
        by = {"ok": 0, "miss": 0, "failed": 0}
        for e in idx.values():
            by[e.get("status", "failed")] = by.get(e.get("status", "failed"), 0) + 1
        sm = summaries.get(s) or {}
        sources[s] = {
            "label": LABELS[s],
            "directory": str(d),
            "keys_in_index": len(idx),
            "ok": by["ok"], "miss": by["miss"], "failed": by["failed"],
            "this_run": {"ok": sm.get("ok", 0), "miss": sm.get("miss", 0), "failed": sm.get("failed", 0),
                         "requests": ctx.requests.get(s, 0), "retries": ctx.retries.get(s, 0)},
            "aborted": sm.get("aborted"),
            "failures": [dict(f, key=f["key"]) for f in sm.get("failures", [])],
            "data_records": count_records(d / DATA_NAME[s]),
            "data_file": file_facts(d / DATA_NAME[s]),
            "index_file": file_facts(d / "index.jsonl"),
        }
    receipt = {
        "receipt_version": RECEIPT_VERSION,
        "script": "datasets/scripts/fetch_enrichment.py", "script_version": SCRIPT_VERSION,
        "started_utc": iso(started), "finished_utc": iso(finished),
        "retrieval_date": started.strftime("%Y-%m-%d"),
        "openalex_mode": "keyed-batch" if plan["keyed"] else "keyless-single",
        "openalex_key_was_set": plan["keyed"],
        "contact_email_was_set": bool(ctx.mailto),
        "tier_main_input": {"path": str(a.tier_file), "sha256": stats["tier_file_sha256"],
                            "bytes": stats["tier_file_bytes"], "distinct_dois": plan["openalex"]["dois"],
                            "distinct_homepage_orcids": plan["orcid"]["homepage_orcids"]},
        "caps": {"crossref": min(a.crossref_cap, CROSSREF_CAP), "orcid": min(a.orcid_cap, ORCID_CAP)},
        "crossref_selection": {k: v for k, v in (plan["crossref"].get("final") or plan["crossref"]).items()
                               if k in ("sample_n", "sample_rule", "misses", "sample", "overlap", "union", "cap",
                                        "after_cap", "dropped_by_cap")},
        "http_status_counts": dict(sorted(ctx.statuses.items())),
        "sources": sources,
    }
    path.write_text(json.dumps(receipt, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    return path


def execute(a, say, ctx, stats, dois, home_orcids, key):
    started = ctx.now()
    plan = make_plan(a, dois, home_orcids, bool(key))
    summaries = {}
    out = a.out_root
    try:
        # 1. OpenAlex
        d = source_dir(out, "openalex")
        idx = read_index(d / "index.jsonl")
        todo = pending_keys(dois, idx)
        single, batch = make_openalex(ctx, key)
        rate = plan["openalex"]["rate"]
        sink = Sink(d, "openalex", ctx.now)
        if key:
            batchable = [x for x in todo if not re.search(r"[,|]", x)]
            odd = [x for x in todo if re.search(r"[,|]", x)]
            units = [("b", u) for u in chunks(batchable, OPENALEX_BATCH)] + [("s", [x]) for x in odd]
            fetch = lambda u, lim: (batch if u[0] == "b" else single)(u[1], lim)  # noqa: E731
        else:
            units = [("s", [x]) for x in todo]
            fetch = lambda u, lim: single(u[1], lim)  # noqa: E731
        say("OpenAlex: %d requests planned" % len(units))
        summaries["openalex"] = run_source(ctx, "openalex", units, fetch, sink, rate, WORKERS["openalex"])
        # 2. Crossref: only what OpenAlex lacks
        d = source_dir(out, "crossref")
        cands, final = crossref_selection(out, dois, a.crossref_sample, min(a.crossref_cap, CROSSREF_CAP))
        plan["crossref"]["final"] = final  # the selection after OpenAlex finished; the receipt records it
        todo = pending_keys(cands, read_index(d / "index.jsonl"))
        one = make_crossref(ctx)
        say("Crossref selection after OpenAlex: misses %d + sample %d - overlap %d = %d; kept after the cap %d "
            "(dropped %d)" % (final["misses"], final["sample"], final["overlap"], final["union"],
                              final["after_cap"], final["dropped_by_cap"]))
        say("Crossref: %d requests planned" % len(todo))
        summaries["crossref"] = run_source(ctx, "crossref", [[x] for x in todo], lambda u, lim: one(u, lim),
                                           Sink(d, "crossref", ctx.now), plan["crossref"]["rate"],
                                           WORKERS["crossref"])
        # 3. ORCID
        d = source_dir(out, "orcid")
        orc, _ = orcid_candidates(out, home_orcids)
        cands = orc[:min(a.orcid_cap, ORCID_CAP)]
        todo = pending_keys(cands, read_index(d / "index.jsonl"))
        one = make_orcid(ctx)
        say("ORCID: %d requests planned" % len(todo))
        summaries["orcid"] = run_source(ctx, "orcid", [[x] for x in todo], lambda u, lim: one(u, lim),
                                        Sink(d, "orcid", ctx.now), plan["orcid"]["rate"], WORKERS["orcid"])
    finally:
        rp = write_receipt(a, ctx, stats, plan, summaries, started, ctx.now())
        say("receipt: %s" % rp)
    for s, sm in summaries.items():
        say("%s: ok %d, miss %d, failed %d%s" % (s, sm["ok"], sm["miss"], sm["failed"],
                                                  ("; " + sm["aborted"]) if sm["aborted"] else ""))
    return 1 if any(sm["failed"] or sm["aborted"] for sm in summaries.values()) else 0


def main(argv=None, env=None, http=None, clock=None, sleep=None, now=None, out=None):
    env = os.environ if env is None else env
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--dry-run", action="store_true", help="print request counts and a time estimate; no network call")
    ap.add_argument("--i-approve-network", action="store_true",
                    help="required to make real requests (the human's approval of the bounded fetch)")
    ap.add_argument("--tier-file", type=Path, default=DEFAULT_TIER)
    ap.add_argument("--out-root", type=Path, default=DEFAULT_OUT)
    ap.add_argument("--max-dois", type=int, help="use only the first N DOIs (ascending); for a small smoke run")
    ap.add_argument("--crossref-sample", type=int, default=CROSSREF_SAMPLE_DEFAULT,
                    help="Crossref also fetches the first N tier-main DOIs in sha256(DOI) byte order (default "
                         "%(default)s, N >= 0; 0 = OpenAlex misses only); the cap still applies to the union")
    ap.add_argument("--crossref-cap", type=int, default=CROSSREF_CAP, help="lower the Crossref cap (never raises it)")
    ap.add_argument("--orcid-cap", type=int, default=ORCID_CAP, help="lower the ORCID cap (never raises it)")
    ap.add_argument("--openalex-rate", type=float, help="lower the OpenAlex rate (never raises it)")
    ap.add_argument("--crossref-rate", type=float, help="lower the Crossref rate (never raises it)")
    ap.add_argument("--orcid-rate", type=float, help="lower the ORCID rate (never raises it)")
    ap.add_argument("--contact-env", default=DEFAULT_CONTACT_ENV,
                    help="NAME of the environment variable holding a contact e-mail (default %(default)s)")
    a = ap.parse_args(argv)
    say = (lambda s: print(s, file=out or sys.stdout))
    for n in ("crossref_cap", "orcid_cap", "crossref_sample"):
        if getattr(a, n) < 0:
            ap.error("--%s must not be negative" % n.replace("_", "-"))
    for n in ("openalex_rate", "crossref_rate", "orcid_rate"):
        v = getattr(a, n)
        if v is not None and v <= 0:
            ap.error("--%s must be positive" % n.replace("_", "-"))

    if not a.dry_run and not a.i_approve_network:
        say("REFUSED: real requests need --i-approve-network. Nothing was requested. Run with --dry-run to see the "
            "plan. A real run takes hours; read the head of this file first.")
        return 2
    if not a.tier_file.is_file():
        say("ERROR: the tier-main file is not there: %s" % a.tier_file)
        return 1
    key = env.get(OPENALEX_KEY_ENV) or None  # only checked for set or not set
    mailto = env.get(a.contact_env) or None
    dois, home_orcids, stats = extract_inputs(a.tier_file)
    if a.max_dois is not None:
        dois = dois[:max(a.max_dois, 0)]
    if a.dry_run:
        plan = make_plan(a, dois, home_orcids, bool(key))
        print_plan(say, a, stats, plan)
        say("DRY RUN: no network call was made.")
        return 0
    ctx = Ctx(http or real_http, clock or time.monotonic, sleep or time.sleep, now or utc_now,
              [key, mailto], mailto)
    print_plan(say, a, stats, make_plan(a, dois, home_orcids, bool(key)))
    return execute(a, say, ctx, stats, dois, home_orcids, key)


if __name__ == "__main__":
    sys.exit(main())
