#!/usr/bin/env python3
"""Bounded sample fetcher and assembler for the ScholarChain datasets (Phase 3, decisions D1, D2, D8).

Default mode fetches only what datasets/samples needs, at most `sample_mode.max_requests_per_source_per_run`
requests per source per run and at least `sample_mode.min_seconds_between_requests_per_source` seconds between
requests to one source (both read from datasets/dataset-manifest.yaml). It never downloads a full corpus.

Local cache and privacy (exactly what is kept):
  * Raw responses are cached under datasets/raw/sample-cache/ (gitignored). The cache keeps the FULL
    responses as received, including OpenAlex abstract_inverted_index, Crossref abstract, and ORCID
    biographies, keywords and other personal fields. It is never committed and never uploaded.
  * A cached file is never overwritten or deleted by this script, so a second run makes zero requests and
    rewrites nothing. Only the human may delete the cache; a deleted entry is fetched again on the next run.
  * Committed samples (datasets/samples/) and anything bound for S3 are trimmed by the assemble stage:
    no abstracts, no biographies, no keywords, no contact fields. The ORCID sample keeps only the iD,
    names and affiliation (organization) names (decision P3-9).

Stages: dblp, crossref, openalex, orcid (network, cached), assemble (offline, writes datasets/samples/).

Environment variables (names only; values are never printed or logged):
  SCHOLARCHAIN_CONTACT_EMAIL        optional, adds the Crossref `mailto` parameter
  SCHOLARCHAIN_OPENALEX_API_KEY     optional, sent as a bearer header to OpenAlex (a secret)

Run with: python3 -B datasets/scripts/fetch_samples.py [--stage STAGE ...] [--retry-failed]
"""
import argparse
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from datetime import datetime, timezone
from pathlib import Path

import yaml

DATASETS = Path(__file__).resolve().parent.parent
MANIFEST = DATASETS / "dataset-manifest.yaml"
CACHE = DATASETS / "raw" / "sample-cache"
LOG = DATASETS / "raw" / "logs" / "requests.jsonl"
SAMPLES = DATASETS / "samples"
USER_AGENT = "ScholarChainSampleFetcher/0.1 (course project; bounded sample mode)"
MIN_INTERVAL_S = 1.0  # fallback; main() replaces it with the manifest's sample_mode.min_seconds_between_requests_per_source

# Real DBLP record keys to try. A key that does not exist is cached as a failure and not retried.
DBLP_KEYS = [
    "conf/kdd/ChenG16",
    "conf/kdd/GroverL16",
    "journals/cacm/KrizhevskySH17",
    "journals/cacm/DeanG08",
    "conf/nips/VaswaniSPUJGKP17",
    "journals/nature/LeCunBH15",
]
DBLP_HOSTS = ["dblp.org", "dblp.uni-trier.de"]
# Used only when no DBLP record could be fetched, so the other sources can still be sampled.
SEED_DOIS = ["10.1145/2939672.2939785", "10.1145/2939672.2939754", "10.1145/3065386", "10.1145/1327452.1327492", "10.1038/nature14539"]
ORCID_SAMPLE_MAX = 8

_counts = {}
_last = {}


def load_manifest():
    with open(MANIFEST, encoding="utf-8") as f:
        return yaml.safe_load(f)


def norm_doi(raw):
    """doi: namespace form, the rule core implements (manifest namespaces.doi_case_rule, status UNVERIFIED).
    URL forms (http(s)://[dx.]doi.org/, prefix case-insensitive): strip the prefix, strictly percent-decode
    (%XX as UTF-8; '+' unchanged; a malformed escape raises ValueError), then lower-case.
    Bare and `doi:` forms: strip `doi:` and lower-case, with no decoding."""
    s = raw.strip()
    m = re.match(r"^https?://(dx\.)?doi\.org/", s, flags=re.I)
    if m:
        s = s[m.end():]
        if re.search(r"%(?![0-9A-Fa-f]{2})", s):
            raise ValueError("malformed percent escape in DOI: %r" % raw)
        s = urllib.parse.unquote(s, errors="strict")
    else:
        s = re.sub(r"^doi:", "", s, flags=re.I)
    return s.lower()


ASCII_WS = " \t\n\r\f\v"


def norm_orcid(raw):
    """The single ORCID rule (decisions P3-4, P3-16), the same as core's Scala version. In this order:
    trim ASCII whitespace only; strip an ASCII-case-insensitive http:// or https:// prefix, an optional
    www., then orcid.org/ (re.ASCII, so no Unicode case folding, like Scala's (?i)); upper-case a final x;
    require dddd-dddd-dddd-dddX with ASCII digits. Returns the bare iD, or None for REJECT."""
    s = raw.strip(ASCII_WS)
    s = re.sub(r"^https?://(www\.)?orcid\.org/", "", s, flags=re.I | re.A)
    if s.endswith("x"):
        s = s[:-1] + "X"
    return s if re.fullmatch(r"[0-9]{4}-[0-9]{4}-[0-9]{4}-[0-9]{3}[0-9X]", s) else None


def safe(name):
    return re.sub(r"[^A-Za-z0-9._-]", "_", name.replace("/", "%2F"))


def log_request(entry):
    LOG.parent.mkdir(parents=True, exist_ok=True)
    with open(LOG, "a", encoding="utf-8") as f:
        f.write(json.dumps(entry, sort_keys=True) + "\n")


def get(source, url, headers, cap, max_bytes, log_url=None):
    """One rate-limited, capped GET. Returns (status, body). Raises RuntimeError when the cap is reached."""
    if _counts.get(source, 0) >= cap:
        raise RuntimeError("request cap reached for " + source)
    wait = MIN_INTERVAL_S - (time.monotonic() - _last.get(source, -1e9))
    if wait > 0:
        time.sleep(wait)
    _counts[source] = _counts.get(source, 0) + 1
    _last[source] = time.monotonic()
    req = urllib.request.Request(url, headers=dict(headers, **{"User-Agent": USER_AGENT}))
    rl = {}
    try:
        with urllib.request.urlopen(req, timeout=30) as r:
            status, body, hdrs = r.status, r.read(max_bytes + 1), r.headers
    except urllib.error.HTTPError as e:
        status, body, hdrs = e.code, e.read(4096), e.headers
    except Exception as e:  # network error: status 0
        status, body, hdrs = 0, repr(e).encode()[:500], {}
    for h in ("x-rate-limit-limit", "x-rate-limit-interval", "x-concurrency-limit", "x-ratelimit-limit",
              "x-ratelimit-remaining"):
        if hdrs and hdrs.get(h):
            rl[h] = hdrs.get(h)
    if status == 200 and len(body) > max_bytes:
        status, body = -1, b"response larger than max_response_bytes"
    log_request({"ts": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"), "source": source,
                 "url": log_url or url, "status": status, "bytes": len(body), "rate_headers": rl})
    return status, body


def cached(source, name, ext, fetch, retry_failed):
    """Return the cached body, or fetch and cache it. Failures are cached as .err so they are not re-requested."""
    d = CACHE / source
    ok, err = d / (safe(name) + ext), d / (safe(name) + ".err")
    if ok.exists():
        return ok.read_bytes()
    if err.exists() and not retry_failed:
        return None
    status, body = fetch()
    d.mkdir(parents=True, exist_ok=True)
    if status == 200:
        ok.write_bytes(body)
        return body
    err.write_text(json.dumps({"status": status, "note": body[:200].decode("utf-8", "replace")}), encoding="utf-8")
    if status == 429:
        raise RuntimeError(source + " returned 429; stopping this source")
    return None


def dblp_dois():
    out = []
    for p in sorted((CACHE / "dblp").glob("*.xml")):
        for ee in ET.parse(p).getroot().iter("ee"):
            if ee.text and re.match(r"https?://(dx\.)?doi\.org/", ee.text.strip(), re.I):
                out.append(norm_doi(ee.text))
    return list(dict.fromkeys(out))


def stage_dblp(cfg, retry):
    cap, mb = cfg["max_requests_per_source_per_run"], cfg["max_response_bytes"]
    blocked = CACHE / "dblp" / "_BLOCKED.err"
    if blocked.exists() and not retry:
        print("dblp: stage skipped, a block was recorded earlier (%s); use --retry-failed to try again" % blocked.name)
        return
    for key in DBLP_KEYS:
        d = CACHE / "dblp"
        if (d / (safe(key) + ".xml")).exists() or ((d / (safe(key) + ".err")).exists() and not retry):
            continue
        got = None
        for host in DBLP_HOSTS:
            url = "https://%s/rec/%s.xml" % (host, key)
            status, body = get("dblp", url, {"Accept": "application/xml"}, cap, mb)
            if status == 200 and body.lstrip().startswith((b"<?xml", b"<dblp")):
                got = body
                break
            print("dblp: %s -> HTTP %s (not a DBLP XML record)" % (url, status))
        d.mkdir(parents=True, exist_ok=True)
        if got:
            (d / (safe(key) + ".xml")).write_bytes(got)
        else:
            (d / (safe(key) + ".err")).write_text(json.dumps({"status": "no host served XML"}), encoding="utf-8")
            blocked.write_text(json.dumps({"status": "HTTP 202 challenge or no XML", "first_key": key}), encoding="utf-8")
            print("dblp: no host served %s; stopping the dblp stage (not retrying a blocked source)" % key)
            return


def stage_crossref(cfg, retry):
    cap, mb = cfg["max_requests_per_source_per_run"], cfg["max_response_bytes"]
    mailto = os.environ.get("SCHOLARCHAIN_CONTACT_EMAIL")
    for doi in (dblp_dois() or SEED_DOIS)[:12]:
        base = "https://api.crossref.org/works/" + urllib.parse.quote(doi, safe="/")
        url = base + ("?" + urllib.parse.urlencode({"mailto": mailto}) if mailto else "")
        cached("crossref", doi, ".json", lambda: get("crossref", url, {"Accept": "application/json"}, cap, mb,
                                                     log_url=base), retry)


def stage_openalex(cfg, retry):
    cap, mb = cfg["max_requests_per_source_per_run"], cfg["max_response_bytes"]
    key = os.environ.get("SCHOLARCHAIN_OPENALEX_API_KEY")
    hdrs = {"Accept": "application/json"}
    if key:
        hdrs["Authorization"] = "Bearer " + key
    for doi in (dblp_dois() or SEED_DOIS)[:12]:
        url = "https://api.openalex.org/works/doi:" + urllib.parse.quote(doi, safe="/")
        cached("openalex", doi, ".json", lambda: get("openalex", url, hdrs, cap, mb), retry)


def orcids_found():
    found = []
    for p in sorted((CACHE / "openalex").glob("*.json")):
        for a in json.loads(p.read_text(encoding="utf-8")).get("authorships", []):
            o = norm_orcid((a.get("author") or {}).get("orcid") or "")
            if o:
                found.append(o)
    for p in sorted((CACHE / "crossref").glob("*.json")):
        for a in json.loads(p.read_text(encoding="utf-8")).get("message", {}).get("author", []):
            o = norm_orcid(a.get("ORCID") or "")
            if o:
                found.append(o)
    return list(dict.fromkeys(found))


def stage_orcid(cfg, retry):
    cap, mb = cfg["max_requests_per_source_per_run"], cfg["max_response_bytes"]
    for o in orcids_found()[:ORCID_SAMPLE_MAX]:
        url = "https://pub.orcid.org/v3.0/%s/record" % o
        cached("orcid", o, ".json", lambda: get("orcid", url, {"Accept": "application/json"}, cap, mb), retry)


# ---------------------------------------------------------------- assemble (offline)

def write_if_changed(path, text):
    path.parent.mkdir(parents=True, exist_ok=True)
    if path.exists() and path.read_text(encoding="utf-8") == text:
        return False
    path.write_text(text, encoding="utf-8")
    return True


def jl(records):
    return "".join(json.dumps(r, sort_keys=True, ensure_ascii=False) + "\n" for r in records)


def trim_openalex(w):
    loc = (w.get("primary_location") or {}).get("source") or {}
    return {
        "id": w.get("id"), "doi": w.get("doi"), "title": w.get("title"),
        "publication_year": w.get("publication_year"), "type": w.get("type"),
        "cited_by_count": w.get("cited_by_count"), "referenced_works_count": w.get("referenced_works_count"),
        "primary_source": {"id": loc.get("id"), "display_name": loc.get("display_name"), "issn_l": loc.get("issn_l")},
        "authorships": [{
            "author_position": a.get("author_position"),
            "author": {k: (a.get("author") or {}).get(k) for k in ("id", "display_name", "orcid")},
            "institutions": [{k: i.get(k) for k in ("id", "display_name", "ror", "country_code")}
                             for i in a.get("institutions", [])],
        } for a in w.get("authorships", [])],
    }


def trim_crossref(m):
    m = m.get("message", {})
    return {
        "DOI": m.get("DOI"), "type": m.get("type"), "title": m.get("title"),
        "container-title": m.get("container-title"), "publisher": m.get("publisher"), "ISSN": m.get("ISSN"),
        "issued": m.get("issued"), "reference-count": m.get("reference-count"),
        "is-referenced-by-count": m.get("is-referenced-by-count"),
        "author": [{k: a.get(k) for k in ("given", "family", "sequence", "ORCID")}
                   | {"affiliation": [x.get("name") for x in a.get("affiliation", [])]}
                   for a in m.get("author", [])],
    }


AFFILIATION_SECTIONS = ("employments", "educations")


def trim_orcid(r):
    """Decision P3-9: keep only the iD, the names and the affiliation (organization) names. Biographies,
    keywords, contact fields, other names, works and every other section are dropped."""
    ident = (r.get("orcid-identifier") or {}).get("path")
    nm = ((r.get("person") or {}).get("name") or {})
    given = (nm.get("given-names") or {}).get("value")
    family = (nm.get("family-name") or {}).get("value")
    orgs = []
    acts = r.get("activities-summary") or {}
    for sec in AFFILIATION_SECTIONS:
        for g in (acts.get(sec) or {}).get("affiliation-group", []):
            for summ in g.get("summaries", []):
                for body in summ.values():
                    name = ((body or {}).get("organization") or {}).get("name")
                    if name:
                        orgs.append(name)
    return {"orcid": ident, "given_names": given, "family_name": family, "affiliation_names": sorted(set(orgs))}


def stage_assemble():
    changed = []
    recs = []
    for p in sorted((CACHE / "openalex").glob("*.json")):
        recs.append(trim_openalex(json.loads(p.read_text(encoding="utf-8"))))
    if recs and write_if_changed(SAMPLES / "openalex" / "works_sample.jsonl", jl(recs)):
        changed.append("openalex")
    recs = [trim_crossref(json.loads(p.read_text(encoding="utf-8"))) for p in sorted((CACHE / "crossref").glob("*.json"))]
    if recs and write_if_changed(SAMPLES / "crossref" / "works_sample.jsonl", jl(recs)):
        changed.append("crossref")
    recs = [trim_orcid(json.loads(p.read_text(encoding="utf-8"))) for p in sorted((CACHE / "orcid").glob("*.json"))]
    if recs and write_if_changed(SAMPLES / "orcid" / "records_sample.jsonl", jl(recs)):
        changed.append("orcid")
    parts = []
    for p in sorted((CACHE / "dblp").glob("*.xml")):
        for child in ET.parse(p).getroot():
            parts.append(ET.tostring(child, encoding="unicode").strip())
    if parts:
        text = ('<?xml version="1.0" encoding="UTF-8"?>\n<!-- Real DBLP records fetched 2026-11-11 from the DBLP '
                'record API. CC0 1.0 (secondary ODC-BY). Not synthetic. -->\n<dblp>\n'
                + "\n".join(parts) + "\n</dblp>\n")
        if write_if_changed(SAMPLES / "dblp" / "dblp_real_sample.xml", text):
            changed.append("dblp")
    print("assemble: rewrote %s" % (", ".join(changed) if changed else "nothing"))


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--stage", action="append", choices=["dblp", "crossref", "openalex", "orcid", "assemble"],
                    help="repeatable; default is all stages in order")
    ap.add_argument("--retry-failed", action="store_true", help="re-request cached failures")
    ap.add_argument("--max-requests", type=int, help="lower the per-source cap for this run (never raises it)")
    a = ap.parse_args()
    global MIN_INTERVAL_S
    cfg = dict(load_manifest()["sample_mode"])
    MIN_INTERVAL_S = float(cfg["min_seconds_between_requests_per_source"])
    if a.max_requests is not None:
        cfg["max_requests_per_source_per_run"] = min(cfg["max_requests_per_source_per_run"], a.max_requests)
    stages = a.stage or ["dblp", "crossref", "openalex", "orcid", "assemble"]
    table = {"dblp": stage_dblp, "crossref": stage_crossref, "openalex": stage_openalex, "orcid": stage_orcid}
    for s in stages:
        try:
            if s == "assemble":
                stage_assemble()
            else:
                table[s](cfg, a.retry_failed)
        except RuntimeError as e:
            print("stage %s stopped: %s" % (s, e))
    print("requests this run: %s" % json.dumps(_counts, sort_keys=True))
    return 0


if __name__ == "__main__":
    sys.exit(main())
