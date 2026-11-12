#!/usr/bin/env python3
"""D-venues, step 2: compute the venue-proposal figures from the derived tables written by count_dblp_venues.py.
Reads only datasets/raw/dblp/2026-11-01/venue-counts-v2/ (never the dump), writes nothing.

  --top N [--from Y --to Y]     list the N venues with the most article+inproceedings works in the year range,
                                with their label, for choosing venue sets
  --options FILE                evaluate the venue options in FILE (datasets/subsets/venue-options.yaml) for the
                                nested year tiers given in FILE: works, distinct author names, coauthor pairs
                                (sum of n(n-1)/2 over teams of 2..team_cap) and the pairs of teams above the cap

Usage: python3 -B datasets/scripts/analyze_venue_options.py --top 60
       python3 -B datasets/scripts/analyze_venue_options.py --options datasets/subsets/venue-options.yaml
"""
import argparse
import csv
import gzip
import sys
from collections import Counter, defaultdict
from pathlib import Path

sys.dont_write_bytecode = True
import yaml  # noqa: E402

REPO = Path(__file__).resolve().parent.parent.parent
DEFAULT_DIR = REPO / "datasets" / "raw" / "dblp" / "2026-11-01" / "venue-counts-v2"


def load_labels(d):
    labels = {}
    with open(d / "venue_labels.tsv", encoding="utf-8") as f:
        for line in f:
            v, _, lab = line.rstrip("\n").partition("\t")
            labels[v] = lab
    return labels


def top(d, n, y0, y1):
    works = Counter()
    types = defaultdict(Counter)
    with open(d / "venue_year_type_counts.tsv", encoding="ascii") as f:
        r = csv.DictReader(f, delimiter="\t")
        for row in r:
            y = int(row["year"])
            if y0 <= y <= y1 and row["type"] in ("article", "inproceedings"):
                works[row["venue"]] += int(row["works"])
                types[row["venue"]][row["type"]] += int(row["works"])
    labels = load_labels(d)
    print("top %d venues by article+inproceedings works, %d-%d (total works over all venues: %d)" % (
        n, y0, y1, sum(works.values())))
    for v, c in works.most_common(n):
        print("%8d  %-28s %s" % (c, v, labels.get(v, "")))


def evaluate(d, spec):
    cap = spec["team_cap"]
    tiers = spec["tiers"]
    options = spec["options"]
    by_id = {o["id"]: o for o in options}
    for o in options:  # an option is an explicit key list, the top N venues by volume in a year range, or a union
        if "union" in o:
            o["venues"] = sorted({v for i in o["union"] for v in by_id[i]["venues"]})
        if "top_n" in o:
            tn = o["top_n"]
            works = Counter()
            with open(d / "venue_year_type_counts.tsv", encoding="ascii") as f:
                for row in csv.DictReader(f, delimiter="\t"):
                    if tn["from"] <= int(row["year"]) <= tn["to"] and row["type"] in ("article", "inproceedings"):
                        works[row["venue"]] += int(row["works"])
            for ex in tn.get("exclude", []):
                works.pop(ex, None)
            o["venues"] = [v for v, _ in works.most_common(tn["n"])]
    wanted = set()
    for o in options:
        wanted.update(o["venues"])
    # per option, per tier: stats. One pass over works.tsv.gz.
    stats = {(o["id"], t["name"]): {"works": 0, "authors": set(), "pairs": 0, "over": 0, "pairs_over": 0, "max": 0,
                                    "no_author": 0} for o in options for t in tiers}
    venue_sets = {o["id"]: set(o["venues"]) for o in options}
    pairmax = {o["id"]: {} for o in options}
    if len({t["year_to"] for t in tiers}) != 1 or any(t["year_from"] > tiers[0]["year_to"] for t in tiers):
        raise SystemExit("all tiers must end in the same year for the distinct-pair count")
    y_end = tiers[0]["year_to"]
    with gzip.open(d / "works.tsv.gz", "rt", encoding="ascii") as f:
        for line in f:
            venue, year, typ, n, ids = line.rstrip("\n").split("\t")
            if venue not in wanted:
                continue
            year = int(year)
            n = int(n)
            for o in options:
                if venue not in venue_sets[o["id"]]:
                    continue
                for t in tiers:
                    if t["year_from"] <= year <= t["year_to"]:
                        s = stats[(o["id"], t["name"])]
                        s["works"] += 1
                        if n:
                            s["authors"].update(ids.split(","))
                        s["max"] = max(s["max"], n)
                        if n == 0:
                            s["no_author"] += 1
                        elif n > cap:
                            s["over"] += 1
                            s["pairs_over"] += n * (n - 1) // 2
                        else:
                            s["pairs"] += n * (n - 1) // 2
                if 2 <= n <= cap:
                    # distinct unordered pairs of author-name ids; a repeated name in one team gives no self-pair.
                    # All tiers end in the same year, so a pair is in tier T exactly when its latest year >= T.year_from.
                    a = sorted({int(x) for x in ids.split(",")})
                    pm = pairmax[o["id"]]
                    for i in range(len(a)):
                        ai = a[i] * 4194304
                        for j in range(i + 1, len(a)):
                            k = ai + a[j]
                            if pm.get(k, 0) < year:
                                pm[k] = year
    labels = load_labels(d)
    # per-venue works for the largest tier, for the proposal table
    big = max(tiers, key=lambda t: t["year_to"] - t["year_from"])
    per_venue = Counter()
    with open(d / "venue_year_type_counts.tsv", encoding="ascii") as f:
        for row in csv.DictReader(f, delimiter="\t"):
            y = int(row["year"])
            if row["venue"] in wanted and big["year_from"] <= y <= big["year_to"] and row["type"] in ("article", "inproceedings"):
                per_venue[row["venue"]] += int(row["works"])
    print("team_cap=%d; tiers nested; works = article+inproceedings of the listed venues; authors = distinct raw name strings" % cap)
    for o in options:
        print()
        print("OPTION %s: %s" % (o["id"], o["title"]))
        for v in o["venues"]:
            print("   %-26s %7d works %d-%d  %s" % (v, per_venue[v], big["year_from"], big["year_to"], labels.get(v, "?")))
        print("   %-12s %-10s %9s %16s %14s %14s %10s %12s %9s" % (
            "tier", "years", "works", "distinct_authors", "pairs(n<=cap)", "distinct_pairs", "works>cap", "pairs>cap",
            "max_team"))
        pm_values = list(pairmax[o["id"]].values())
        for t in tiers:
            s = stats[(o["id"], t["name"])]
            distinct = sum(1 for y in pm_values if y >= t["year_from"])
            print("   %-12s %d-%d %9d %16d %14d %14d %10d %12d %9d" % (
                t["name"], t["year_from"], t["year_to"], s["works"], len(s["authors"]), s["pairs"], distinct, s["over"],
                s["pairs_over"], s["max"]))
        pairmax[o["id"]] = None  # free memory


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--dir", default=str(DEFAULT_DIR))
    ap.add_argument("--top", type=int)
    ap.add_argument("--from", dest="y0", type=int, default=2015)
    ap.add_argument("--to", dest="y1", type=int, default=2024)
    ap.add_argument("--options")
    a = ap.parse_args()
    d = Path(a.dir)
    if a.top:
        top(d, a.top, a.y0, a.y1)
    if a.options:
        evaluate(d, yaml.safe_load(Path(a.options).read_text(encoding="utf-8")))
    if not a.top and not a.options:
        ap.error("give --top N or --options FILE")
    return 0


if __name__ == "__main__":
    sys.exit(main())
