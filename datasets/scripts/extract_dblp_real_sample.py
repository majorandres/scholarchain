#!/usr/bin/env python3
"""Reproducible extraction of datasets/samples/dblp/dblp_real_sample.xml from the pinned DBLP dump (D-real).

Streams the pinned .xml.gz once (no decompression to disk), refuses unless its sha256 matches, and copies
the first small record that satisfies each criterion byte-for-byte, under the dump's own XML declaration and
DOCTYPE. Stops as soon as every required criterion is met or --max-scan records have been read. At most
--max-records (default 60) records are written. Selection is deterministic (first match in file order).

Default is a dry run that prints the selection and writes nothing. --write writes the sample to --out
(default datasets/samples/dblp/dblp_real_sample.xml) and refuses to overwrite an existing file.

Usage: python3 -B datasets/scripts/extract_dblp_real_sample.py [--input FILE] [--write] [--out FILE]
"""
import argparse
import hashlib
import re
import sys
from pathlib import Path

sys.dont_write_bytecode = True
import dblp_stream as ds  # noqa: E402

REPO = Path(__file__).resolve().parent.parent.parent
MAX_BYTES = 3500  # a candidate record larger than this is skipped, to keep the sample small

_ENT = re.compile(rb"&(?!amp;|lt;|gt;|quot;|apos;|#)[A-Za-z][A-Za-z0-9]*;")
_DISAMB = re.compile(rb"<author[^>]*> ?[^<]* 00[0-9][0-9]</author>")
_ORCID_ATTR = re.compile(rb"<(?:author|editor)\s[^>]*orcid=")
_MULTILINE_TITLE = re.compile(rb"<title>[^<]*\n[^<]*</title>")
_TITLE_MARKUP = re.compile(rb"<title>[^<]*<(?:i|sub|sup|b)>")


def n_auth(rec):
    return len(ds.authors_of(rec))


def has(tag):
    return lambda t, r: (b"<" + tag + b">") in r or (b"<" + tag + b" ") in r


# (name, required, predicate(type, record_bytes)). Required criteria decide early exit.
CRITERIA = (
    [("type:" + t, t != "person", (lambda tt: lambda t, r: t == tt)(t)) for t in ds.RECORD_TYPES]
    + [
        ("www with an orcid.org url", True, lambda t, r: t == "www" and b"<url>https://orcid.org/" in r),
        ("www with disambiguated name (0001)", True, lambda t, r: t == "www" and bool(_DISAMB.search(r))),
        ("www with >=3 name elements", True, lambda t, r: t == "www" and n_auth(r) >= 3),
        ("article/inproceedings author with orcid attribute", True,
         lambda t, r: t in ("article", "inproceedings") and bool(_ORCID_ATTR.search(r))),
        ("inproceedings with disambiguated author (0001)", True,
         lambda t, r: t == "inproceedings" and bool(_DISAMB.search(r))),
        ("article with disambiguated author (0001)", True, lambda t, r: t == "article" and bool(_DISAMB.search(r))),
        ("entity in a title", True, lambda t, r: t in ("article", "inproceedings") and bool(
            _ENT.search(re.search(rb"<title>[^<]*", r).group(0))) if re.search(rb"<title>[^<]*", r) else False),
        ("entity in an author name", True, lambda t, r: t in ("article", "inproceedings") and any(
            _ENT.search(a) for a in ds.authors_of(r))),
        ("multiline title", False, lambda t, r: bool(_MULTILINE_TITLE.search(r))),
        ("inline markup in a title", True, lambda t, r: bool(_TITLE_MARKUP.search(r))),
        ("article without pages and ee", True,
         lambda t, r: t == "article" and not has(b"pages")(t, r) and not has(b"ee")(t, r) and n_auth(r) >= 1),
        ("inproceedings without pages", True,
         lambda t, r: t == "inproceedings" and not has(b"pages")(t, r) and n_auth(r) >= 1),
        ("record without year", False, lambda t, r: t in ("article", "inproceedings") and not has(b"year")(t, r)),
        ("article with a DOI ee link", True,
         lambda t, r: t == "article" and b"<ee>https://doi.org/" in r and n_auth(r) >= 2),
        ("inproceedings with a DOI ee link", True,
         lambda t, r: t == "inproceedings" and b"<ee>https://doi.org/" in r and n_auth(r) >= 2),
        ("inproceedings with several ee links", True,
         lambda t, r: t == "inproceedings" and r.count(b"<ee") >= 2 and n_auth(r) >= 2),
        ("inproceedings with 1 author", True, lambda t, r: t == "inproceedings" and n_auth(r) == 1),
        ("inproceedings with 2 authors", True, lambda t, r: t == "inproceedings" and n_auth(r) == 2),
        ("inproceedings with 3 authors", True, lambda t, r: t == "inproceedings" and n_auth(r) == 3),
        ("article with 7 or more authors", True, lambda t, r: t == "article" and n_auth(r) >= 7),
        ("inproceedings with 10 or more authors", True, lambda t, r: t == "inproceedings" and n_auth(r) >= 10),
        ("non-ASCII Latin-1 byte in a record", False, lambda t, r: t in ("article", "inproceedings") and bool(
            re.search(rb"[\x80-\xff]", r))),
    ]
)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--input", default=str(ds.default_dump_path(REPO)))
    ap.add_argument("--write", action="store_true", help="write the sample (default: dry run)")
    ap.add_argument("--out", default=str(REPO / "datasets" / "samples" / "dblp" / "dblp_real_sample.xml"))
    ap.add_argument("--replace", action="store_true", help="overwrite an existing sample file under datasets/samples/ (a derived file, not a raw snapshot)")
    ap.add_argument("--max-records", type=int, default=60)
    ap.add_argument("--max-scan", type=int, default=4000000, help="stop after reading this many records")
    a = ap.parse_args()

    ds.require_pinned_input(a.input)
    print("input sha256 verified: %s" % ds.PINNED_XML_GZ_SHA256)
    out = Path(a.out)
    samples_dir = (REPO / "datasets" / "samples").resolve()
    if a.write and out.exists() and not (a.replace and samples_dir in out.resolve().parents):
        raise SystemExit("REFUSED: %s exists; --replace overwrites only a file under datasets/samples/" % out)

    selected = []  # (key, type, bytes, [criteria])
    chosen = {}  # criterion -> key
    pending = {name: (req, pred) for name, req, pred in CRITERIA}
    header = None
    scanned = 0
    seen_types = {}
    with ds.open_binary(a.input) as f:
        for item in ds.records(f):
            if item[0] == "header":
                header = item[1]
                continue
            t, key, rec = item
            scanned += 1
            seen_types[t] = seen_types.get(t, 0) + 1
            if len(rec) <= MAX_BYTES and len(selected) < a.max_records:
                hit = [n for n, (_, p) in pending.items() if p(t, rec)]
                if hit:
                    selected.append((key, t, rec, hit))
                    for n in hit:
                        chosen[n] = key
                        del pending[n]
            required_left = [n for n, (req, _) in pending.items() if req]
            if not required_left or scanned >= a.max_scan or len(selected) >= a.max_records:
                break
    print("scanned %d records; types seen in the scanned part: %s" % (scanned, dict(sorted(seen_types.items()))))
    print("selected %d records" % len(selected))
    for key, t, rec, hit in selected:
        print("  %-14s %-40s %5d bytes  %s" % (t, key, len(rec), "; ".join(hit)))
    unmet = [n for n in pending]
    print("criteria not met (within the scanned part): %s" % (unmet or "none"))
    body = header + b"".join(r + b"\n" for _, _, r, _ in selected) + b"</dblp>\n"
    print("sample would be %d bytes, sha256 %s" % (len(body), hashlib.sha256(body).hexdigest()))
    if a.write:
        out.parent.mkdir(parents=True, exist_ok=True)
        with open(out, "wb" if a.replace else "xb") as w:
            w.write(body)
        print("wrote %s" % out)
    else:
        print("dry run: nothing written (use --write)")
    return 0


if __name__ == "__main__":
    sys.exit(main())
