#!/usr/bin/env python3
"""Offline slice-level enrichment coverage (decision D2, phase 15). Standard library only. Read-only over existing files.

Label: "enrichment coverage of the run's slice (Phase 5 fetch; the AWS run is dblp-only)".

It joins three DBLP tier files (tier-tiny, tier-small, and tier-main as the reference) with the Phase 5 tier-main
enrichment that already sits on disk: the three index.jsonl files and the OpenAlex works.jsonl.gz (for authorship ORCID
iDs). It makes no network call and fetches nothing. It writes only the two files named by --out-json and --out-md.

Refuses (exit 2, nothing written) when any input file is missing or its sha256 differs from the value pinned below. The
pinned values are the ones recorded in datasets/dataset-manifest.yaml (enrichment files, tier-main) and measured by
sha256sum on 2026-11-26 UTC (tier-small, tier-tiny; recorded in the manifest tier entries). test_enrichment_coverage.py
checks that every pinned value appears in the manifest text.

Definitions (all counts are of the slice's own works, article and inproceedings records of the tier file):
  * work with a DOI: at least one <ee> https://doi.org/... link that normalizes (fetch_samples.norm_doi rule: strip the
    prefix, strict percent-decode, lower-case). Distinct DOIs are counted once however many works carry them.
  * OpenAlex status of a DOI: the LATEST line of openalex index.jsonl for that DOI (a later line wins, as in
    fetch_enrichment.read_index): ok, miss, failed, or not-in-index (never looked up).
  * Work-level OpenAlex match: a work counts as matched when at least one of its DOIs has status ok. The match rate is
    works matched / works with a DOI, and also works matched / all works. A DOI count is never divided by a work count.
    This is the INDEX-STATUS rate. The JOINABLE rate counts a work only when one of its ok DOIs also has a stored record
    in works.jsonl.gz under that same DOI (J02 joins on the record's own DOI); it is the rate a run can use.
  * Crossref is SAMPLED. The Phase 5 lookup list is the OpenAlex misses plus the first 3,000 tier-main DOIs by
    sha256(DOI, UTF-8) bytes, capped at 3,000 (decision P5-1). We report slice DOIs in that lookup list (index.jsonl
    keys), how many of them are in the recomputed hash sample, and ok and miss inside the list. This is never Crossref
    coverage.
  * Author mention: one <author> element of a slice work. A mention carries an ORCID iD when (a) its <author> element
    has an orcid="..." attribute, or (b) its decoded name equals an <author> name of a person homepage in the slice
    tier file that has an orcid.org <url> link (decision P4-4 name equality). OpenAlex authorships of slice works that
    were fetched are counted on their own (authorships, authorships with an author.orcid); OpenAlex authorships are not
    matched to DBLP mentions by name.
  * Fetched ORCID record: the iD's latest orcid index.jsonl line is ok. Limited by the Phase 5 cap (about 2,000 iDs per
    run, 2,449 keys in the index), so it is a cap artifact, not Registry coverage.

Usage: python3 -I datasets/scripts/enrichment_coverage.py [--out-json FILE] [--out-md FILE]
"""
import argparse
import bz2
import gzip
import hashlib
import html
import json
import re
import sys
import urllib.parse
from pathlib import Path

sys.dont_write_bytecode = True
SCRIPTS = Path(__file__).resolve().parent
sys.path.insert(0, str(SCRIPTS))
import dblp_stream  # noqa: E402

REPO = SCRIPTS.parent.parent
RAW = REPO / "datasets" / "raw"
SUBSETS = RAW / "dblp" / "2026-11-01" / "subsets"
OA_DIR = RAW / "openalex" / "openalex-api.tier-main.v1"
CR_DIR = RAW / "crossref" / "crossref-api.tier-main.v1"
OR_DIR = RAW / "orcid" / "orcid-public-api-v3.0.tier-main.v1"
RULE = REPO / "datasets" / "subsets" / "rule.yaml"
DEFAULT_JSON = REPO / "datasets" / "coverage" / "enrichment-coverage.json"
DEFAULT_MD = REPO / "datasets" / "coverage" / "enrichment-coverage.md"

SCRIPT_VERSION = "enrichment-coverage-v1"
LABEL = "enrichment coverage of the run's slice (Phase 5 fetch; the AWS run is dblp-only)"
CROSSREF_SAMPLE_N = 3000
SLICES = ("tier-tiny", "tier-small", "tier-main")  # reference last

# Pinned inputs: path relative to the repository -> sha256. Sources in the module docstring.
PINNED = {
    "datasets/raw/openalex/openalex-api.tier-main.v1/works.jsonl.gz":
        "7a12e2be2e4001b655a5ca577bc15566fba2147d8c6500abea7a894ff6869875",
    "datasets/raw/openalex/openalex-api.tier-main.v1/index.jsonl":
        "19089e1faccc18fe53af1167a0d10319acdc5af771e391821b4b6fc75dbafc2f",
    "datasets/raw/crossref/crossref-api.tier-main.v1/index.jsonl":
        "fc7dbcb5cd6f996c649c90821ab587540fb93581486e5a3fa58eb550f1010291",
    "datasets/raw/orcid/orcid-public-api-v3.0.tier-main.v1/index.jsonl":
        "652c1e90f01cc790b448dc402ce3847b1fafc8e42ee57931e7058900d930b7db",
    "datasets/raw/dblp/2026-11-01/subsets/tier-main/dblp-tier-main.xml.bz2":
        "778929998703d95f52df20b63075fe9e432130ad27d48b55be2f9e8a8ff862ad",
    "datasets/raw/dblp/2026-11-01/subsets/tier-small/dblp-tier-small.xml.bz2":
        "4f923f3adc2bb2802136316667ebc443584afde921985b800cc0b139ede5f128",
    "datasets/raw/dblp/2026-11-01/subsets/tier-tiny/dblp-tier-tiny.xml.bz2": "a37c46b7416cf047568051b4ebbe3dfbb14d95e8284cf0090f1c2a217fdc8739",
}

_EE_RE = re.compile(rb"<ee(?:\s[^>]*)?>\s*(https?://(?:dx\.)?doi\.org/[^<]*?)\s*</ee>", re.I)
_AUTHOR_RE = re.compile(rb"<author((?:\s[^>]*)?)>([^<]*)</author>")
_ORCID_ATTR_RE = re.compile(rb'\sorcid="([^"]*)"')
_HOME_ORCID_RE = re.compile(
    rb"<url(?:\s[^>]*)?>\s*(https?://(?:www\.)?orcid\.org/[0-9]{4}-[0-9]{4}-[0-9]{4}-[0-9]{3}[0-9Xx])\s*</url>", re.I)
ASCII_WS = " \t\n\r\f\v"
WORK_TYPES = ("article", "inproceedings")


# ------------------------------------------------------------------------------------------ normalization

def norm_doi(raw):
    """Same rule as fetch_samples.norm_doi (the test compares both)."""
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


def norm_orcid(raw):
    """Same rule as fetch_samples.norm_orcid (the test compares both)."""
    s = raw.strip(ASCII_WS)
    s = re.sub(r"^https?://(www\.)?orcid\.org/", "", s, flags=re.I | re.A)
    if s.endswith("x"):
        s = s[:-1] + "X"
    return s if re.fullmatch(r"[0-9]{4}-[0-9]{4}-[0-9]{4}-[0-9]{3}[0-9X]", s) else None


def _unesc(b):
    return html.unescape(b.decode("latin-1"))


# ------------------------------------------------------------------------------------------ readers

def sha256_of(path, chunk=1 << 22):
    h = hashlib.sha256()
    n = 0
    with open(path, "rb") as f:
        while True:
            b = f.read(chunk)
            if not b:
                break
            h.update(b)
            n += len(b)
    return h.hexdigest(), n


def read_index(path):
    """key -> latest entry (a later line wins)."""
    latest = {}
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line:
                continue
            try:
                e = json.loads(line)
            except ValueError:
                continue
            if "key" in e:
                latest[e["key"]] = e
    return latest


def read_openalex(path):
    """normalized DOI -> (authorship count, tuple of normalized author ORCID iDs in authorship order).
    Duplicate lines for one DOI (the 200 byte-identical duplicates of P5-2) keep the first."""
    out = {}
    with gzip.open(path, "rt", encoding="utf-8") as f:
        for line in f:
            if not line.strip():
                continue
            w = json.loads(line)
            if not w.get("doi"):
                continue
            try:
                d = norm_doi(w["doi"])
            except ValueError:
                continue
            if d in out:
                continue
            auths = w.get("authorships") or []
            ids = []
            for a in auths:
                o = norm_orcid(((a.get("author") or {}).get("orcid")) or "")
                if o:
                    ids.append(o)
            out[d] = (len(auths), tuple(ids))
    return out


def scan_slice(fobj):
    """Parse one DBLP tier stream. Returns the facts the coverage needs."""
    works = []        # per work: (list of DOIs, [(decoded name, orcid attr or None)])
    homepage_ids = {}  # decoded name -> set of iDs, from homepages with an orcid.org url
    homepages = 0
    bad_links = 0
    for rec in dblp_stream.records(fobj):
        if rec[0] == "header":
            continue
        typ, key, body = rec
        if typ in WORK_TYPES:
            dois = []
            for m in _EE_RE.finditer(body):
                try:
                    dois.append(norm_doi(_unesc(m.group(1))))
                except ValueError:
                    bad_links += 1
            authors = []
            for m in _AUTHOR_RE.finditer(body):
                attr = _ORCID_ATTR_RE.search(m.group(1))
                oid = norm_orcid(_unesc(attr.group(1))) if attr else None
                authors.append((dblp_stream.decode_name(m.group(2)), oid))
            works.append((dois, authors))
        elif dblp_stream.is_homepage(typ, key):
            homepages += 1
            ids = {norm_orcid(_unesc(m.group(1))) for m in _HOME_ORCID_RE.finditer(body)}
            ids.discard(None)
            if ids:
                for m in _AUTHOR_RE.finditer(body):
                    homepage_ids.setdefault(dblp_stream.decode_name(m.group(2)), set()).update(ids)
    return {"works": works, "homepage_ids": homepage_ids, "homepages": homepages, "bad_doi_links": bad_links}


def crossref_hash_sample(dois, n):
    """First n DOIs by sha256(DOI, UTF-8) raw-byte order (decision P5-1; fetch_enrichment.sha256_sample)."""
    return set(sorted(dois, key=lambda d: hashlib.sha256(d.encode("utf-8")).digest())[:max(n, 0)])


# ------------------------------------------------------------------------------------------ computation

def _rate(a, b):
    return None if not b else round(a / b, 6)


def compute_slice(sl, oa_idx, cr_idx, orcid_idx, oa_works, hash_sample):
    works = sl["works"]
    n_works = len(works)
    with_doi = [w for w in works if w[0]]
    all_dois = sorted({d for w in with_doi for d in w[0]})

    def status(idx, k):
        e = idx.get(k)
        return e.get("status") if e else None

    oa = {"ok": 0, "miss": 0, "failed": 0, "other": 0, "not_in_index": 0}
    for d in all_dois:
        s = status(oa_idx, d)
        oa["not_in_index" if s is None else (s if s in oa else "other")] += 1
    looked_up = len(all_dois) - oa["not_in_index"]
    works_matched = sum(1 for w in with_doi if any(status(oa_idx, d) == "ok" for d in w[0]))
    works_joinable = sum(1 for w in with_doi if any(status(oa_idx, d) == "ok" and d in oa_works for d in w[0]))
    dois_joinable = sum(1 for d in all_dois if status(oa_idx, d) == "ok" and d in oa_works)
    oa_ok_without_record = sum(1 for d in all_dois if status(oa_idx, d) == "ok" and d not in oa_works)

    cr_in = [d for d in all_dois if d in cr_idx]
    cr = {"slice_dois": len(all_dois), "in_lookup_list": len(cr_in),
          "of_which_in_hash_sample": sum(1 for d in cr_in if d in hash_sample),
          "slice_dois_in_hash_sample": sum(1 for d in all_dois if d in hash_sample),
          "ok": sum(1 for d in cr_in if status(cr_idx, d) == "ok"),
          "miss": sum(1 for d in cr_in if status(cr_idx, d) == "miss"),
          "failed": sum(1 for d in cr_in if status(cr_idx, d) == "failed")}

    mentions = attr_only = home_only = both = 0
    attr_ids, home_ids = set(), set()
    for _dois, authors in works:
        for name, oid in authors:
            mentions += 1
            hid = sl["homepage_ids"].get(name)
            if oid:
                attr_ids.add(oid)
            if hid:
                home_ids |= hid
            if oid and hid:
                both += 1
            elif oid:
                attr_only += 1
            elif hid:
                home_only += 1
    dblp_ids = attr_ids | home_ids
    slice_doi_set = set(all_dois)
    oa_auth = oa_auth_orcid = oa_records = 0
    oa_ids = set()
    for d in sorted(slice_doi_set):
        if d in oa_works:
            n, ids = oa_works[d]
            oa_records += 1
            oa_auth += n
            oa_auth_orcid += len(ids)
            oa_ids.update(ids)
    union = dblp_ids | oa_ids
    fetched = sum(1 for i in union if status(orcid_idx, i) == "ok")
    orc_miss = sum(1 for i in union if status(orcid_idx, i) == "miss")
    return {
        "works": n_works,
        "works_with_doi": len(with_doi),
        "share_of_works_with_doi": _rate(len(with_doi), n_works),
        "bad_doi_links": sl["bad_doi_links"],
        "openalex": {
            "distinct_dois": len(all_dois), "dois_looked_up": looked_up, "dois_ok": oa["ok"], "dois_miss": oa["miss"],
            "dois_failed": oa["failed"], "dois_other_status": oa["other"], "dois_not_in_index": oa["not_in_index"],
            "dois_ok_rate_of_distinct_dois": _rate(oa["ok"], len(all_dois)),
            "works_matched": works_matched,
            "match_rate_works_matched_over_works_with_doi": _rate(works_matched, len(with_doi)),
            "match_rate_works_matched_over_all_works": _rate(works_matched, n_works),
            "ok_dois_without_record_in_works_file": oa_ok_without_record,
            "dois_ok_joinable": dois_joinable,
            "works_joinable": works_joinable,
            "joinable_rate_works_joinable_over_works_with_doi": _rate(works_joinable, len(with_doi)),
            "joinable_rate_works_joinable_over_all_works": _rate(works_joinable, n_works),
        },
        "crossref_SAMPLED": cr,
        "orcid": {
            "author_mentions": mentions,
            "mentions_with_orcid_attribute_only": attr_only,
            "mentions_with_homepage_orcid_only": home_only,
            "mentions_with_both": both,
            "mentions_with_orcid_dblp": attr_only + home_only + both,
            "share_of_mentions_with_orcid_dblp": _rate(attr_only + home_only + both, mentions),
            "distinct_ids_dblp_attribute": len(attr_ids),
            "distinct_ids_dblp_homepage": len(home_ids),
            "distinct_ids_dblp": len(dblp_ids),
            "openalex_records_for_slice_dois": oa_records,
            "openalex_authorships": oa_auth,
            "openalex_authorships_with_orcid": oa_auth_orcid,
            "share_of_openalex_authorships_with_orcid": _rate(oa_auth_orcid, oa_auth),
            "distinct_ids_openalex": len(oa_ids),
            "distinct_ids_union": len(union),
            "union_ids_with_fetched_record_ok_LIMITED_BY_CAP": fetched,
            "union_ids_orcid_miss": orc_miss,
            "union_ids_not_in_orcid_index": len(union) - fetched - orc_miss - sum(
                1 for i in union if status(orcid_idx, i) not in (None, "ok", "miss")),
            "fetched_share_of_union_ids_LIMITED_BY_CAP": _rate(fetched, len(union)),
        },
    }


# ------------------------------------------------------------------------------------------ provenance text

def read_rule_facts(path):
    """Tiny read of rule.yaml without a YAML library: version, venue key count, tier lines."""
    text = Path(path).read_text(encoding="utf-8")
    ver = re.search(r"^rule_version:\s*(\S+)", text, flags=re.M)
    venues = re.findall(r"^\s+- ((?:conf|journals)/[a-z0-9]+)\s*$", text, flags=re.M)
    tiers = re.findall(r"^\s+- \{name: (tier-[a-z]+), year_from: (\d+), year_to: (\d+)\}", text, flags=re.M)
    samp = re.search(r"name: (tier-[a-z]+)\s*\n\s*sample: \{of: (tier-[a-z]+), n: (\d+), order: ([a-z0-9-]+)\}", text)
    cap = re.search(r"^team_cap:\s*\n\s+value:\s*(\d+)", text, flags=re.M)
    return {"rule_version": ver.group(1) if ver else None, "venue_keys": len(venues),
            "team_cap": int(cap.group(1)) if cap else None,
            "year_tiers": {n: "%s-%s" % (a, b) if a != b else a for n, a, b in tiers},
            "sampled_tier": {"name": samp.group(1), "of": samp.group(2), "n": int(samp.group(3)),
                             "order": samp.group(4)} if samp else None}


def how_chosen(rule_facts):
    s = rule_facts["sampled_tier"]
    return {
        "snapshot": "dblp.xml.2026-11-01",
        "rule_file": "datasets/subsets/rule.yaml",
        "rule_version": rule_facts["rule_version"],
        "record_types": ["article", "inproceedings"],
        "venues": "%s venue keys (Option D, data and AI, decision P4-5): the DBLP key prefixes conf/<x> and journals/<x> "
                  "listed in rule.yaml" % rule_facts["venue_keys"],
        "year_tiers": rule_facts["year_tiers"],
        "tier_tiny_sampling": ("tier-tiny = the %d works of %s with the lowest sha256 of the DBLP record key (UTF-8, hex "
                               "digest ascending; ties by key), written in dump order; its homepages follow the P4-4 "
                               "name rule against the sampled works" % (s["n"], s["of"])) if s else None,
        "team_cap": rule_facts["team_cap"],
        "doi_normalisation": "DOI of an <ee> https://doi.org/... link: strip the prefix, strict percent-decode, "
                             "lower-case (fetch_samples.norm_doi; manifest namespaces.doi_case_rule)",
        "enrichment_fetch": "Phase 5, tier-main only: OpenAlex by DOI (all tier-main DOIs), Crossref for the OpenAlex "
                            "misses plus the first 3,000 tier-main DOIs by sha256(DOI) (decision P5-1), ORCID capped at "
                            "about 2,000 iDs per run (2,449 keys in the index). The AWS runs are dblp-only.",
    }


# ------------------------------------------------------------------------------------------ rendering

def _pct(x):
    return "n/a" if x is None else "%.2f%%" % (100.0 * x)


def render_md(result):
    L = []
    names = list(result["slices"])
    c = result["slices"]
    L.append("# Enrichment coverage of the run's slice")
    L.append("")
    L.append("Label: **%s**." % LABEL)
    L.append("")
    L.append("Script: `datasets/scripts/%s.py` (%s). Offline and read-only: no network call, no new fetch. "
             "tier-main is the reference. Estimates: none; every number below was computed from the files listed at the end."
             % ("enrichment_coverage", result["script_version"]))
    L.append("")

    def row(label, f):
        return "| %s | %s |" % (label, " | ".join(f(c[n]) for n in names))
    head = "| Measure | %s |" % " | ".join(names)
    sep = "|---|%s|" % "|".join("---:" for _ in names)

    def table(rows):
        L.append(head)
        L.append(sep)
        L.extend(rows)
        L.append("")

    L.append("## Slice")
    L.append("")
    table([row("Works in the slice", lambda s: "{:,}".format(s["works"])),
           row("Works with a DOI (denominator for the match rate)", lambda s: "{:,}".format(s["works_with_doi"])),
           row("Share of works with a DOI", lambda s: _pct(s["share_of_works_with_doi"])),
           row("Distinct DOIs", lambda s: "{:,}".format(s["openalex"]["distinct_dois"]))])
    L.append("## OpenAlex (looked up by DOI; every tier-main DOI was looked up)")
    L.append("")
    table([row("DOIs looked up", lambda s: "{:,}".format(s["openalex"]["dois_looked_up"])),
           row("DOIs ok", lambda s: "{:,}".format(s["openalex"]["dois_ok"])),
           row("DOIs miss (HTTP 404)", lambda s: "{:,}".format(s["openalex"]["dois_miss"])),
           row("DOIs failed", lambda s: "{:,}".format(s["openalex"]["dois_failed"])),
           row("DOIs not in the index", lambda s: "{:,}".format(s["openalex"]["dois_not_in_index"])),
           row("Index status: works with at least one ok DOI", lambda s: "{:,}".format(s["openalex"]["works_matched"])),
           row("Index status: ok / works with a DOI",
               lambda s: _pct(s["openalex"]["match_rate_works_matched_over_works_with_doi"])),
           row("Index status: ok / all works",
               lambda s: _pct(s["openalex"]["match_rate_works_matched_over_all_works"])),
           row("DOIs ok whose stored record has that same DOI", lambda s: "{:,}".format(s["openalex"]["dois_ok_joinable"])),
           row("**Joinable**: works with an ok DOI whose stored record has that same DOI",
               lambda s: "{:,}".format(s["openalex"]["works_joinable"])),
           row("**Joinable rate** = joinable works / works with a DOI",
               lambda s: _pct(s["openalex"]["joinable_rate_works_joinable_over_works_with_doi"])),
           row("**Joinable rate** = joinable works / all works",
               lambda s: _pct(s["openalex"]["joinable_rate_works_joinable_over_all_works"]))])
    L.append("The index-status rows say what the OpenAlex lookup answered (HTTP 200). The joinable rows say how many works "
             "can actually be joined to a stored OpenAlex record: J02 joins on the record's own DOI, and %s ok DOIs have a "
             "stored record under a different DOI (the cause was not investigated), so they cannot be joined. "
             "Quote the joinable rate for what a run could use. Rates are work-level, so numerator and denominator are both "
             "counts of works. A DOI count is never divided by a work count (a DOI can be shared by several works). Works "
             "without a DOI were never looked up, so they are not misses."
             % ", ".join("%s %d" % (n, c[n]["openalex"]["ok_dois_without_record_in_works_file"]) for n in names))
    L.append("")
    L.append("## Crossref: SAMPLED, not Crossref coverage")
    L.append("")
    L.append("The Phase 5 Crossref list is the OpenAlex misses plus a 3,000-DOI hash sample of the tier-main DOIs "
             "(decision P5-1). The figures below say how much of this slice fell into that list. They are a property of "
             "the sampling design, not of Crossref.")
    L.append("")
    table([row("Slice DOIs in the 3,000-DOI hash sample (recomputed)",
               lambda s: "{:,}".format(s["crossref_SAMPLED"]["slice_dois_in_hash_sample"])),
           row("Slice DOIs in the Crossref lookup list", lambda s: "{:,}".format(s["crossref_SAMPLED"]["in_lookup_list"])),
           row("... of which in the hash sample",
               lambda s: "{:,}".format(s["crossref_SAMPLED"]["of_which_in_hash_sample"])),
           row("ok within the list", lambda s: "{:,}".format(s["crossref_SAMPLED"]["ok"])),
           row("miss within the list", lambda s: "{:,}".format(s["crossref_SAMPLED"]["miss"])),
           row("failed within the list", lambda s: "{:,}".format(s["crossref_SAMPLED"]["failed"]))])
    L.append("The list keeps the OpenAlex misses first and then the hash sample, capped at 3,000, so a few hash-sample DOIs "
             "fall off the cap and a few misses are outside the hash sample. That is why the first two rows can differ.")
    L.append("")
    L.append("## ORCID")
    L.append("")
    L.append("Mentions are `<author>` elements of the slice's works. A mention carries an iD from the DBLP `orcid` "
             "attribute or from the person homepage of the slice (name equality). OpenAlex authorships are counted "
             "separately and are not matched to mentions.")
    L.append("")
    table([row("Author mentions", lambda s: "{:,}".format(s["orcid"]["author_mentions"])),
           row("Mentions carrying an ORCID iD (DBLP attribute or homepage)",
               lambda s: "{:,}".format(s["orcid"]["mentions_with_orcid_dblp"])),
           row("... share of mentions", lambda s: _pct(s["orcid"]["share_of_mentions_with_orcid_dblp"])),
           row("... attribute only / homepage only / both",
               lambda s: "{:,} / {:,} / {:,}".format(s["orcid"]["mentions_with_orcid_attribute_only"],
                                                      s["orcid"]["mentions_with_homepage_orcid_only"],
                                                      s["orcid"]["mentions_with_both"])),
           row("Distinct iDs from DBLP", lambda s: "{:,}".format(s["orcid"]["distinct_ids_dblp"])),
           row("OpenAlex authorships of the slice's fetched works",
               lambda s: "{:,}".format(s["orcid"]["openalex_authorships"])),
           row("... with an ORCID iD", lambda s: "{:,}".format(s["orcid"]["openalex_authorships_with_orcid"])),
           row("Distinct iDs from OpenAlex", lambda s: "{:,}".format(s["orcid"]["distinct_ids_openalex"])),
           row("Distinct iDs, DBLP and OpenAlex together", lambda s: "{:,}".format(s["orcid"]["distinct_ids_union"])),
           row("... with a fetched ORCID record (LIMITED by the Phase 5 cap of about 2,000 iDs)",
               lambda s: "{:,}".format(s["orcid"]["union_ids_with_fetched_record_ok_LIMITED_BY_CAP"])),
           row("... fetched share (a cap artifact, not Registry coverage)",
               lambda s: _pct(s["orcid"]["fetched_share_of_union_ids_LIMITED_BY_CAP"]))])
    L.append("OpenAlex records are joined to a slice by the record's own DOI. OpenAlex DOIs that are ok in the index but "
             "whose stored record carries a different DOI cannot be joined, so their authorships are not counted: %s."
             % ", ".join("%s %d" % (n, c[n]["openalex"]["ok_dois_without_record_in_works_file"]) for n in names))
    L.append("")
    L.append("## How the subset was chosen")
    L.append("")
    h = result["how_the_subset_was_chosen"]
    L.append("- Snapshot: %s; rule `%s` (%s)." % (h["snapshot"], h["rule_version"], h["rule_file"]))
    L.append("- Record types: %s. Venues: %s." % (", ".join(h["record_types"]), h["venues"]))
    L.append("- Year tiers: %s." % ", ".join("%s = %s" % (k, v) for k, v in h["year_tiers"].items()))
    if h["tier_tiny_sampling"]:
        L.append("- %s." % h["tier_tiny_sampling"])
    L.append("- DOI normalisation: %s." % h["doi_normalisation"])
    L.append("- Enrichment: %s" % h["enrichment_fetch"])
    L.append("")
    L.append("## Inputs (sha256 verified against the pinned values before reading)")
    L.append("")
    L.append("| File | sha256 | bytes |")
    L.append("|---|---|---:|")
    for p, v in sorted(result["inputs"].items()):
        L.append("| `%s` | `%s` | %s |" % (p, v["sha256"], "{:,}".format(v["bytes"])))
    L.append("")
    return "\n".join(L)


# ------------------------------------------------------------------------------------------ main

def verify_inputs(repo, pinned):
    """Returns {relative path: {sha256, bytes}} or raises SystemExit(2) naming every problem."""
    out, problems = {}, []
    for rel, want in sorted(pinned.items()):
        p = Path(repo) / rel
        if not p.is_file():
            problems.append("missing: %s" % rel)
            continue
        got, n = sha256_of(p)
        if got != want:
            problems.append("sha256 differs: %s (got %s, pinned %s)" % (rel, got, want))
        out[rel] = {"sha256": got, "bytes": n}
    if problems:
        sys.stderr.write("REFUSED: input check failed; nothing written\n" + "\n".join("  " + x for x in problems) + "\n")
        raise SystemExit(2)
    return out


def build(repo, inputs):
    repo = Path(repo)
    oa_idx = read_index(repo / "datasets/raw/openalex/openalex-api.tier-main.v1/index.jsonl")
    cr_idx = read_index(repo / "datasets/raw/crossref/crossref-api.tier-main.v1/index.jsonl")
    or_idx = read_index(repo / "datasets/raw/orcid/orcid-public-api-v3.0.tier-main.v1/index.jsonl")
    oa_works = read_openalex(repo / "datasets/raw/openalex/openalex-api.tier-main.v1/works.jsonl.gz")
    scans = {}
    for name in SLICES:
        with bz2.open(repo / "datasets/raw/dblp/2026-11-01/subsets" / name / ("dblp-%s.xml.bz2" % name), "rb") as f:
            scans[name] = scan_slice(f)
    main_dois = {d for w in scans["tier-main"]["works"] for d in w[0]}
    sample = crossref_hash_sample(main_dois, CROSSREF_SAMPLE_N)
    slices = {n: compute_slice(scans[n], oa_idx, cr_idx, or_idx, oa_works, sample) for n in SLICES}
    return {
        "label": LABEL,
        "script_version": SCRIPT_VERSION,
        "slices": slices,
        "reference_slice": "tier-main",
        "phase5_index_totals": {
            "openalex_index_keys": len(oa_idx), "crossref_index_keys": len(cr_idx), "orcid_index_keys": len(or_idx),
            "openalex_works_records_distinct_dois": len(oa_works),
            "tier_main_distinct_dois_recomputed": len(main_dois),
            "crossref_hash_sample_size_recomputed": len(sample),
            "crossref_index_keys_in_recomputed_hash_sample": sum(1 for k in cr_idx if k in sample),
        },
        "how_the_subset_was_chosen": how_chosen(read_rule_facts(repo / "datasets/subsets/rule.yaml")),
        "inputs": inputs,
    }


def main(argv=None):
    ap = argparse.ArgumentParser()
    ap.add_argument("--out-json", default=str(DEFAULT_JSON))
    ap.add_argument("--out-md", default=str(DEFAULT_MD))
    a = ap.parse_args(argv)
    inputs = verify_inputs(REPO, PINNED)
    result = build(REPO, inputs)
    jp, mp = Path(a.out_json), Path(a.out_md)
    jp.parent.mkdir(parents=True, exist_ok=True)
    jp.write_text(json.dumps(result, indent=2, sort_keys=True) + "\n", encoding="utf-8")
    mp.write_text(render_md(result) + "\n", encoding="utf-8")
    print("wrote %s and %s" % (jp, mp))
    for n in SLICES:
        s = result["slices"][n]
        print("%-10s works %d, with DOI %d, OpenAlex works matched %d" % (
            n, s["works"], s["works_with_doi"], s["openalex"]["works_matched"]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
