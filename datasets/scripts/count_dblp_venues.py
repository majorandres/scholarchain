#!/usr/bin/env python3
"""D-venues: ONE streaming pass over the pinned DBLP dump that measures what the venue proposal needs.

Reads datasets/raw/dblp/2026-11-01/dblp-2026-11-01.xml.gz once (refuses unless its sha256 matches; nothing is
decompressed to disk, nothing is modified). For records of every type it counts works per venue key prefix
(conf/<x> or journals/<x>), year and record type, for years YEAR_FROM..YEAR_TO (default 2010..2024). For
article and inproceedings works in that range it also writes one line per work (venue, year, type, team size,
author ids), so that distinct author names and coauthor pairs can be computed for any venue set later by
analyze_venue_options.py without reading the dump again. It also counts a few whole-dump format facts.

Outputs (all under the gitignored datasets/raw/dblp/2026-11-01/venue-counts-v2/; the earlier venue-counts/ folder
came from a line-based scanner that lost records and is superseded; existing files are never
overwritten, the run refuses if the directory already holds output):
  venue_year_type_counts.tsv   venue, year, type, works
  works.tsv.gz                 venue, year, type, team size, comma-separated author ids
  authors.tsv                  author id, raw author name (ISO-8859-1 decoded, DTD entities not resolved)
  venue_labels.tsv             venue, first journal/booktitle text seen (entities not resolved)
  dump_facts.json              whole-dump record counts per type and format facts
  run_summary.json             wall-clock seconds, records read, input sha256

Usage: python3 -B datasets/scripts/count_dblp_venues.py [--input FILE] [--out-dir DIR]
"""
import argparse
import gzip
import json
import re
import sys
import time
from collections import Counter
from pathlib import Path

sys.dont_write_bytecode = True
import dblp_stream as ds  # noqa: E402

REPO = Path(__file__).resolve().parent.parent.parent
WORK_TYPES = ("article", "inproceedings")
_LABEL = re.compile(rb"<(?:journal|booktitle)>([^<]*)</")
_MULTILINE_TITLE = re.compile(rb"<title>[^<]*\n")
_ORCID = re.compile(rb"<(?:author|editor)\s[^>]*orcid=")
_NONASCII = re.compile(rb"[\x80-\xff]")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--input", default=str(ds.default_dump_path(REPO)))
    ap.add_argument("--out-dir", default=str(REPO / "datasets" / "raw" / "dblp" / "2026-11-01" / "venue-counts-v2"))
    ap.add_argument("--year-from", type=int, default=2010)
    ap.add_argument("--year-to", type=int, default=2024)
    a = ap.parse_args()

    t0 = time.time()
    out = Path(a.out_dir)
    if out.exists() and any(out.iterdir()):
        raise SystemExit("REFUSED: %s already holds output; this script never overwrites" % out)
    ds.require_pinned_input(a.input)
    print("input sha256 verified: %s (%.1fs)" % (ds.PINNED_XML_GZ_SHA256, time.time() - t0), flush=True)
    out.mkdir(parents=True, exist_ok=True)

    type_totals = Counter()
    facts = Counter()
    counts = Counter()  # (venue, year, type) -> works
    labels = {}
    name_ids = {}
    n_read = 0
    wf = gzip.open(out / "works.tsv.gz", "xb", compresslevel=6)
    with ds.open_binary(a.input) as f:
        for item in ds.records(f):
            if item[0] == "header":
                continue
            t, key, rec = item
            n_read += 1
            type_totals[t] += 1
            if n_read % 1000000 == 0:
                print("  %d records, %.0fs" % (n_read, time.time() - t0), flush=True)
            if _MULTILINE_TITLE.search(rec):
                facts["records_with_multiline_title"] += 1
                facts["multiline_title_" + t] += 1
            if _ORCID.search(rec):
                facts["records_with_orcid_attribute"] += 1
                facts["orcid_attribute_" + t] += 1
            if t == "www" and b"<url>https://orcid.org/" in rec:
                facts["www_with_orcid_url"] += 1
            if _NONASCII.search(rec):
                facts["records_with_non_ascii_byte"] += 1
            venue = ds.venue_of_key(key)
            year = ds.year_of(rec)
            if year is None:
                facts["records_without_year_" + t] += 1
            if venue is None or year is None or year < a.year_from or year > a.year_to:
                continue
            counts[(venue, year, t)] += 1
            if venue not in labels:
                m = _LABEL.search(rec)
                if m:
                    labels[venue] = m.group(1).decode("latin-1")
            if t in WORK_TYPES:
                ids = []
                for nm in ds.authors_of(rec):
                    i = name_ids.get(nm)
                    if i is None:
                        i = len(name_ids)
                        name_ids[nm] = i
                    ids.append(i)
                wf.write(("%s\t%d\t%s\t%d\t%s\n" % (venue, year, t, len(ids), ",".join(map(str, ids)))).encode("ascii"))
    wf.close()

    with open(out / "venue_year_type_counts.tsv", "xt", encoding="ascii") as w:
        w.write("venue\tyear\ttype\tworks\n")
        for (v, y, t), n in sorted(counts.items()):
            w.write("%s\t%d\t%s\t%d\n" % (v, y, t, n))
    with open(out / "authors.tsv", "xt", encoding="utf-8") as w:
        for nm, i in name_ids.items():  # insertion order == id order
            w.write("%d\t%s\n" % (i, nm.decode("latin-1")))
    with open(out / "venue_labels.tsv", "xt", encoding="utf-8") as w:
        for v in sorted(labels):
            w.write("%s\t%s\n" % (v, labels[v]))
    elapsed = time.time() - t0
    with open(out / "dump_facts.json", "xt", encoding="utf-8") as w:
        json.dump({"records_read": n_read, "records_per_type": dict(sorted(type_totals.items())),
                   "facts": dict(sorted(facts.items()))}, w, indent=2, sort_keys=True)
    with open(out / "run_summary.json", "xt", encoding="utf-8") as w:
        json.dump({"input_sha256": ds.PINNED_XML_GZ_SHA256, "records_read": n_read, "wall_clock_seconds": round(elapsed, 1),
                   "year_from": a.year_from, "year_to": a.year_to, "distinct_author_names_in_range": len(name_ids),
                   "venue_year_type_cells": len(counts)}, w, indent=2)
    print("records read: %d; per type: %s" % (n_read, dict(sorted(type_totals.items()))))
    print("format facts: %s" % dict(sorted(facts.items())))
    print("venue-year-type cells: %d; distinct author names (article+inproceedings %d-%d): %d" % (
        len(counts), a.year_from, a.year_to, len(name_ids)))
    print("wall clock: %.1f s" % elapsed)
    return 0


if __name__ == "__main__":
    sys.exit(main())
