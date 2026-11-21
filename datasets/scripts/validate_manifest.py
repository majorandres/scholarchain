#!/usr/bin/env python3
"""Offline validation of datasets/dataset-manifest.yaml (decision D6). Makes no network request.

Checks: every required field for every dataset; fact fields carry a status and a citation when CITED;
hard caps (records and bytes) are present and positive; the schema note exists; every committed sample
is listed, exists, matches its sha256 and record count, and carries a license; synthetic samples are
labelled in the manifest and in the file; identifiers link across the four sources.

Phase 4 additions: the DBLP checksum entries (sha256, md5, bytes of the pinned dump and DTD); every DBLP sample
is a complete document (declaration, DOCTYPE, </dblp>); a real DBLP sample lists record_keys and record_types
that match the file and holds at most 60 records; --verify-raw recomputes the sha256 of the raw files.

Usage: python3 -B datasets/scripts/validate_manifest.py [--root DATASETS_DIR] [--manifest FILE] [--verify-raw]
Exit code 0 when valid, 1 when any check fails.
"""
import argparse
import hashlib
import json
import re
import sys
from pathlib import Path

import yaml

DATASETS = ["dblp", "openalex", "crossref", "orcid"]
REQUIRED = ["source", "license", "snapshot", "format", "size_estimate", "s3_prefixes", "checksums", "subset_rule",
            "schema", "linkage_keys", "update_method", "limitations", "privacy_notes", "validation_commands",
            "caps"]
FACT_FIELDS = ["source", "license", "snapshot", "format", "size_estimate", "checksums", "update_method"]
STATUSES = {"CITED", "UNVERIFIED", "PROJECT-CHOSEN", "MEASURED"}
DBLP_TYPES = "article|inproceedings|proceedings|book|incollection|phdthesis|mastersthesis|www|person|data"

# A record start tag whose key attribute may be in any position (for example mdate before key).
_ATTR = r"""\s+[A-Za-z_:][\w:.-]*\s*=\s*(?:"[^"]*"|'[^']*')"""
DBLP_RECORD_RE = r"""<(?:%s)(?:%s)*?\s+key\s*=\s*(?:"[^"]*"|'[^']*')""" % (DBLP_TYPES, _ATTR)

errors = []


def err(msg):
    errors.append(msg)


def nonempty(v):
    return v not in (None, "", [], {})


def check_dataset(name, d):
    for f in REQUIRED:
        if f not in d or not nonempty(d[f]):
            err("%s: missing or empty field '%s'" % (name, f))
    for f in FACT_FIELDS:
        v = d.get(f)
        if not isinstance(v, dict):
            if f in d:
                err("%s.%s must be a mapping with value, status and cite" % (name, f))
            continue
        if not nonempty(v.get("value")):
            err("%s.%s: missing value" % (name, f))
        st = v.get("status")
        if st not in STATUSES:
            err("%s.%s: status must be one of %s, got %r" % (name, f, sorted(STATUSES), st))
        if st == "CITED" and not nonempty(v.get("cite")):
            err("%s.%s: CITED needs a cite list" % (name, f))
        if st == "MEASURED" and not nonempty(v.get("measured_by")):
            err("%s.%s: MEASURED needs measured_by" % (name, f))
    caps = d.get("caps")
    if isinstance(caps, dict):
        for k in ("max_records", "max_bytes"):
            if not (isinstance(caps.get(k), int) and not isinstance(caps.get(k), bool) and caps[k] > 0):
                err("%s.caps.%s must be a positive integer (missing cap)" % (name, k))
        if not nonempty(caps.get("basis")):
            err("%s.caps.basis missing" % name)
    elif "caps" in d:
        err("%s.caps must be a mapping" % name)
    for f in ("s3_prefixes", "validation_commands", "limitations", "privacy_notes"):
        if f in d and not isinstance(d[f], list):
            err("%s.%s must be a list" % (name, f))


TIER_MAIN_LABELS = {"openalex": "openalex-api.tier-main.v1", "crossref": "crossref-api.tier-main.v1",
                    "orcid": "orcid-public-api-v3.0.tier-main.v1"}


def check_tier_main(ds):
    """Phase 5 (E4): each enrichment dataset has a tier_main_snapshot block with the fixed label. The retrieval date,
    counts and sha256 are the string PENDING until the human's fetch has written the receipt, then must be valid."""
    for name, label in TIER_MAIN_LABELS.items():
        b = (ds.get(name) or {}).get("tier_main_snapshot")
        if not isinstance(b, dict):
            err("%s.tier_main_snapshot must be a mapping" % name)
            continue
        if b.get("label") != label:
            err("%s.tier_main_snapshot.label must be %r, got %r" % (name, label, b.get("label")))
        if b.get("status") != "PROJECT-CHOSEN":
            err("%s.tier_main_snapshot.status must be PROJECT-CHOSEN" % name)
        for f in ("script", "data_file", "request_mode", "source_facts"):
            if not nonempty(b.get(f)):
                err("%s.tier_main_snapshot.%s is missing" % (name, f))
        checks = {"retrieval_date": lambda v: isinstance(v, str) and re.fullmatch(r"\d{4}-\d{2}-\d{2}", v),
                  "record_count": lambda v: isinstance(v, int) and not isinstance(v, bool) and v >= 0,
                  "miss_count": lambda v: isinstance(v, int) and not isinstance(v, bool) and v >= 0,
                  "sha256": lambda v: isinstance(v, str) and re.fullmatch(r"[0-9a-f]{64}", v)}
        for f, ok in checks.items():
            v = b.get(f)
            if v != "PENDING" and not ok(v):
                err("%s.tier_main_snapshot.%s must be PENDING or a valid value, got %r" % (name, f, v))


def count_records(path, text):
    if path.suffix == ".jsonl":
        n = 0
        for i, line in enumerate(text.splitlines(), 1):
            try:
                json.loads(line)
                n += 1
            except ValueError:
                err("%s line %d is not valid JSON" % (path.name, i))
        return n
    return len(re.findall(DBLP_RECORD_RE, text))


def dblp_record_list(text):
    """[(type, key)] in file order, using the same start-tag regex as count_records."""
    out = []
    for m in re.finditer(DBLP_RECORD_RE, text):
        t = re.match(r"<([A-Za-z]+)", m.group(0)).group(1)
        out.append((t, re.search(r"""key\s*=\s*["']([^"']*)["']""", m.group(0)).group(1)))
    return out


def check_dblp_sample(rel, s, text):
    """A DBLP sample must be a valid DBLP document shell; a real one must list its record keys and types."""
    if not text.startswith("<?xml"):
        err("sample %s: does not start with an XML declaration" % rel)
    if "<!DOCTYPE dblp SYSTEM" not in text:
        err("sample %s: has no DOCTYPE dblp SYSTEM line" % rel)
    if not text.rstrip().endswith("</dblp>"):
        err("sample %s: does not end with </dblp>" % rel)
    recs = dblp_record_list(text)
    if s.get("synthetic") is False:
        keys = s.get("record_keys")
        types = s.get("record_types")
        if not keys or not types:
            err("sample %s: a real DBLP sample needs record_keys and record_types" % rel)
            return
        if len(recs) > 60:
            err("sample %s: %d records, the limit is 60" % (rel, len(recs)))
        if [k for _, k in recs] != list(keys):
            err("sample %s: record_keys do not match the keys in the file, in order" % rel)
        if sorted({t for t, _ in recs}) != sorted(types):
            err("sample %s: record_types %s do not match the types in the file %s" % (
                rel, sorted(types), sorted({t for t, _ in recs})))


def check_dblp_checksums(ds):
    """datasets.dblp.checksums must give sha256, bytes and md5 for the pinned dump and DTD (phase 4 P3-20)."""
    v = (ds.get("dblp", {}).get("checksums") or {}).get("value")
    if not isinstance(v, dict):
        err("dblp.checksums.value must be a mapping")
        return
    for name in ("dblp-2026-11-01.xml.gz", "dblp-2023-06-28.dtd"):
        e = v.get(name)
        if not isinstance(e, dict):
            err("dblp.checksums.value lacks an entry for %s" % name)
            continue
        if not re.fullmatch(r"[0-9a-f]{64}", str(e.get("sha256", ""))):
            err("dblp.checksums.%s.sha256 is not 64 lower-case hex digits" % name)
        if not re.fullmatch(r"[0-9a-f]{32}", str(e.get("md5", ""))):
            err("dblp.checksums.%s.md5 is not 32 lower-case hex digits" % name)
        if not (isinstance(e.get("bytes"), int) and e["bytes"] > 0):
            err("dblp.checksums.%s.bytes must be a positive integer" % name)


def verify_raw(ds, root):
    """Optional (--verify-raw): recompute the sha256 of the gitignored raw files and compare with the manifest."""
    v = (ds.get("dblp", {}).get("checksums") or {}).get("value") or {}
    raw = root / "raw" / "dblp" / "2026-11-01"
    for name in ("dblp-2023-06-28.dtd", "dblp-2026-11-01.xml.gz"):
        e = v.get(name)
        p = raw / name
        if not isinstance(e, dict):
            continue
        if not p.is_file():
            err("--verify-raw: %s is not present" % p)
            continue
        h = hashlib.sha256()
        n = 0
        with open(p, "rb") as f:
            for chunk in iter(lambda: f.read(1 << 22), b""):
                h.update(chunk)
                n += len(chunk)
        if h.hexdigest() != e.get("sha256") or n != e.get("bytes"):
            err("--verify-raw: %s is %s, %d bytes; manifest says %s, %s bytes" % (
                name, h.hexdigest(), n, e.get("sha256"), e.get("bytes")))
        else:
            print("verified raw file %s: sha256 %s, %d bytes" % (name, h.hexdigest(), n))


def dois_in(text, kind):
    if kind == "xml":
        return {m.lower() for m in re.findall(r"<ee>https?://(?:dx\.)?doi\.org/([^<\s]+)</ee>", text)}
    out = set()
    for line in text.splitlines():
        r = json.loads(line)
        v = r.get("DOI") or r.get("doi")
        if v:
            out.add(re.sub(r"^https?://doi\.org/", "", v).lower())
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=str(Path(__file__).resolve().parent.parent))
    ap.add_argument("--manifest")
    ap.add_argument("--verify-raw", action="store_true",
                    help="also recompute sha256 of the gitignored raw DBLP dump and DTD (streams about 1.1 GB)")
    a = ap.parse_args()
    root = Path(a.root)
    mpath = Path(a.manifest) if a.manifest else root / "dataset-manifest.yaml"
    try:
        m = yaml.safe_load(mpath.read_text(encoding="utf-8"))
    except (OSError, yaml.YAMLError) as e:
        print("FAIL: cannot read manifest: %s" % e)
        return 1
    if not isinstance(m, dict):
        print("FAIL: manifest is not a mapping")
        return 1
    mtext = mpath.read_text(encoding="utf-8")
    old_var = "SCHOLARCHAIN_" + "RAW" + "_BUCKET"  # split so that a repository grep for the old name finds nothing
    data_var = "SCHOLARCHAIN_" + "DATA" + "_BUCKET"  # retired by decision L4 (phase 07); split like old_var
    for retired in (old_var, data_var):
        if retired in mtext:
            err("manifest mentions the retired bucket variable %s; use core's SCHOLARCHAIN_BUCKET_RAW (repair R-4, decision L4)" % retired)
    if "SCHOLARCHAIN_BUCKET_RAW" not in mtext:
        err("manifest does not name SCHOLARCHAIN_BUCKET_RAW (core's raw bucket variable)")
    for k in ("manifest_version", "sample_mode", "datasets", "samples", "namespaces"):
        if not nonempty(m.get(k)):
            err("manifest: missing top-level '%s'" % k)
    sm = m.get("sample_mode") or {}
    for k in ("max_requests_per_source_per_run", "max_response_bytes"):
        if not (isinstance(sm.get(k), int) and sm[k] > 0):
            err("sample_mode.%s must be a positive integer" % k)
    if isinstance(sm.get("max_requests_per_source_per_run"), int) and sm["max_requests_per_source_per_run"] > 50:
        err("sample_mode.max_requests_per_source_per_run exceeds the D8 limit of 50")
    pace = sm.get("min_seconds_between_requests_per_source")
    if not (isinstance(pace, (int, float)) and not isinstance(pace, bool) and pace > 0):
        err("sample_mode.min_seconds_between_requests_per_source must be a positive number (fetch_samples.py reads it)")
    ds = m.get("datasets") or {}
    for name in DATASETS:
        if name not in ds:
            err("datasets: missing dataset '%s'" % name)
        else:
            check_dataset(name, ds[name])
            sch = ds[name].get("schema")
            if isinstance(sch, dict):
                p = sch.get("note")
                if not p or not (root / p).is_file():
                    err("%s.schema.note %r does not exist under %s" % (name, p, root))
    check_dblp_checksums(ds)
    check_tier_main(ds)
    if a.verify_raw:
        verify_raw(ds, root)
    listed = set()
    texts = {}
    for s in m.get("samples") or []:
        rel = s.get("path", "")
        listed.add(rel)
        p = root / rel
        for k in ("path", "source_dataset", "sha256", "license", "synthetic", "record_count", "format"):
            if k not in s or s[k] in (None, ""):
                err("sample %s: missing '%s'" % (rel, k))
        if s.get("source_dataset") not in DATASETS:
            err("sample %s: unknown source_dataset" % rel)
        if not p.is_file():
            err("sample %s: file does not exist" % rel)
            continue
        raw = p.read_bytes()
        got = hashlib.sha256(raw).hexdigest()
        if got != s.get("sha256"):
            err("sample %s: sha256 mismatch (manifest %s, file %s)" % (rel, s.get("sha256"), got))
        text = raw.decode("utf-8", "replace")
        texts[rel] = (s.get("source_dataset"), s.get("format"), text)
        n = count_records(p, text)
        if n != s.get("record_count"):
            err("sample %s: record_count %s != counted %s" % (rel, s.get("record_count"), n))
        if s.get("synthetic") is True and "SYNTHETIC" not in text:
            err("sample %s: marked synthetic in the manifest but the file does not say SYNTHETIC" % rel)
        if s.get("synthetic") is False and "SYNTHETIC" in text:
            err("sample %s: file says SYNTHETIC but the manifest marks it real" % rel)
        if not isinstance(s.get("synthetic"), bool):
            err("sample %s: 'synthetic' must be true or false" % rel)
        if s.get("source_dataset") == "dblp":
            check_dblp_sample(rel, s, text)
    on_disk = {str(p.relative_to(root)) for p in (root / "samples").rglob("*") if p.is_file()}
    for extra in sorted(on_disk - listed):
        err("sample file %s is not listed in the manifest" % extra)
    for ds_name in DATASETS:
        if not any(v[0] == ds_name for v in texts.values()):
            err("no sample file for dataset '%s'" % ds_name)
    # identifier linkage across the sources
    by = {n: set() for n in DATASETS}
    orcids = {"orcid": set(), "other": set()}
    for rel, (src, fmt, text) in texts.items():
        try:
            if src in ("dblp", "openalex", "crossref"):
                by[src] |= dois_in(text, "xml" if fmt == "xml" else "jsonl")
            if src == "orcid":
                orcids["orcid"] |= set(re.findall(r'"orcid": "([0-9X-]{19})"', text))
            else:
                orcids["other"] |= set(re.findall(r"(\d{4}-\d{4}-\d{4}-\d{3}[\dX])", text))
        except ValueError as e:
            err("%s: cannot extract identifiers: %s" % (rel, e))
    if not (by["dblp"] & by["openalex"] & by["crossref"]):
        err("no DOI is shared by the dblp, openalex and crossref samples")
    if not (orcids["orcid"] & orcids["other"]):
        err("no ORCID iD in the orcid sample appears in another sample")
    if errors:
        print("FAIL: %d problem(s)" % len(errors))
        for e in errors:
            print("  - " + e)
        return 1
    print("OK: manifest valid. datasets=%d samples=%d shared_dois=%d shared_orcids=%d" % (
        len(ds), len(listed), len(by["dblp"] & by["openalex"] & by["crossref"]), len(orcids["orcid"] & orcids["other"])))
    return 0


if __name__ == "__main__":
    sys.exit(main())
