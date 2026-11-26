#!/usr/bin/env python3
"""D-split: cut nested DBLP subset tiers from the pinned dump, before Hadoop (decision H3).

Streams the pinned dblp-2026-11-01.xml.gz twice (no decompression to disk) and applies the rule in
datasets/subsets/rule.yaml: record types, venue key prefixes and nested year ranges. Each tier is written as a
valid DBLP XML document (the dump's own XML declaration, DOCTYPE and <dblp> root, then the selected records
copied byte-for-byte, then </dblp>) to
  <out-root>/<tier>/dblp-<tier>.xml.bz2        (default out-root: datasets/raw/dblp/2026-11-01/subsets)
bzip2 is splittable in Hadoop.

Pass 1 selects the works (record type, venue key, year range) and collects each tier's decoded author names.
Pass 2 selects the person homepages (decision P4-4): a www record whose key starts with homepages/ goes into a tier
when at least one of its <author> names equals, exactly (decoded, with dblp's four-digit suffix), an author name of
a selected work of that tier. Tiers nest by year, so the homepage sets nest too. Other www records stay out.
Per tier it prints: works, distinct author names, the sum of n(n-1)/2 over teams of 2..team_cap authors (plus the
works above the cap and the pairs they would add, which are NOT in the sum), works without an author, homepage
records, homepage records with an ORCID, and tier author names that no homepage record names. Records of the
selected venues and types that have no <year> belong to no tier and are counted (decision P4-13, item 10).

Sampled tier (rule dblp-subset-v3, decision D1 of phase 15). A tier with a `sample` block (`of` = an earlier year
tier, `n`, `order`) has no year range. Its works are the n works of the parent tier with the lowest sha256 of the
DBLP record key (UTF-8 bytes of the key, hex digest compared ascending; ties broken by key, then by dump order),
written in dump order. Its homepages are chosen by the same P4-4 rule against the sampled works' author names, so
they are a subset of the parent's homepages. n larger than the parent's work count is refused. The sampled tier is
derived only from the parent's selection, so it is a subset of the parent by construction.

Safety:
  * The input sha256 and size must equal the pinned values in dblp_stream.py, or the script refuses.
  * Default is a dry run (counts only, both passes). --write cuts the tiers, and refuses on the pinned dump while
    venues.status in rule.yaml is not APPROVED (P3-8: the human approves the venue list first).
  * Existing output files are never overwritten (the script refuses); output goes to <file>.partial first and is
    renamed only after both passes succeed.
  * --only TIER cuts just that tier (its parent tiers are computed but not written) and writes its counts to
    <out-root>/counts-<tier>.json, so the existing tier files and counts.json are never touched. It refuses when the
    tier's output or its .partial file already exists.
  * Test fixture exception. A file that is not the pinned dump is accepted only with --fixture-sha256 HEX, and only
    when ALL hold: the file is at most 1 MiB, it lies under datasets/samples/, its sha256 equals HEX, and
    --out-root lies under datasets/raw/ but not under datasets/raw/dblp/2026-11-01/subsets. The pinned dump
    (1,116,142,729 bytes, outside datasets/samples/) can never satisfy those conditions, and passing
    --fixture-sha256 together with the pinned dump is an error rather than a silent no-op. Fixture runs skip the venue
    approval gate, because the fixture is not the real dump.

Usage: python3 -B datasets/scripts/make_dblp_subsets.py [--input FILE] [--rule FILE] [--write] [--out-root DIR]
                                                         [--fixture-sha256 HEX] [--only TIER]
"""
import argparse
import bz2
import hashlib
import json
import os
import sys
import time
from pathlib import Path

sys.dont_write_bytecode = True
import yaml  # noqa: E402

import dblp_stream as ds  # noqa: E402

REPO = Path(__file__).resolve().parent.parent.parent
FIXTURE_MAX_BYTES = 1 << 20
REAL_SUBSETS = REPO / "datasets" / "raw" / "dblp" / "2026-11-01" / "subsets"
SAMPLE_ORDER = "sha256-of-key-ascending"


def key_hash(key):
    """sha256 hex digest of the DBLP record key as UTF-8 (the sort key of a sampled tier)."""
    return hashlib.sha256(key.encode("utf-8")).hexdigest()


def load_rule(path):
    r = yaml.safe_load(Path(path).read_text(encoding="utf-8"))
    for k in ("rule_version", "snapshot", "record_types", "venues", "team_cap", "tiers"):
        if k not in r:
            raise SystemExit("REFUSED: rule %s misses '%s'" % (path, k))
    if r["snapshot"] != ds.PINNED_SNAPSHOT:
        raise SystemExit("REFUSED: rule snapshot %r is not %s" % (r["snapshot"], ds.PINNED_SNAPSHOT))
    bad = [t for t in r["record_types"] if t not in ds.RECORD_TYPES]
    if bad or not r["record_types"]:
        raise SystemExit("REFUSED: bad record_types %r" % (r["record_types"],))
    if not r["venues"].get("keys"):
        raise SystemExit("REFUSED: venues.keys is empty")
    cap = r["team_cap"]["value"]
    if not (isinstance(cap, int) and cap >= 2):
        raise SystemExit("REFUSED: team_cap.value must be an integer >= 2")
    tiers = r["tiers"]
    names = [t["name"] for t in tiers]
    if len(set(names)) != len(names):
        raise SystemExit("REFUSED: duplicate tier names")
    for t in tiers:
        if "sample" in t and not isinstance(t["sample"], dict):
            raise SystemExit("REFUSED: tier %s: sample must be a mapping with of, n and order (got %r)" % (
                t["name"], t["sample"]))
    year_tiers = [t for t in tiers if "sample" not in t]
    for t in year_tiers:
        if t["year_from"] > t["year_to"]:
            raise SystemExit("REFUSED: tier %s has year_from > year_to" % t["name"])
    for t in tiers:
        smp = t.get("sample")
        if smp is None:
            continue
        if "year_from" in t or "year_to" in t:
            raise SystemExit("REFUSED: sampled tier %s must not have a year range" % t["name"])
        if smp.get("order") != SAMPLE_ORDER:
            raise SystemExit("REFUSED: sampled tier %s: order must be %r" % (t["name"], SAMPLE_ORDER))
        n = smp.get("n")
        if not (isinstance(n, int) and not isinstance(n, bool) and n >= 1):
            raise SystemExit("REFUSED: sampled tier %s: n must be an integer >= 1" % t["name"])
        if smp.get("of") not in [x["name"] for x in year_tiers]:
            raise SystemExit("REFUSED: sampled tier %s: 'of' must name a year tier of the rule" % t["name"])
    for small, big in zip(year_tiers, year_tiers[1:]):  # nested: each next range contains the previous one
        if not (big["year_from"] <= small["year_from"] and big["year_to"] >= small["year_to"]):
            raise SystemExit("REFUSED: tier %s does not contain tier %s (tiers must be nested, smallest first)" % (
                big["name"], small["name"]))
    return r


def check_input(path, fixture_sha, out_root):
    """Returns 'pinned' or 'fixture'; raises SystemExit on any refusal."""
    digest, size = ds.sha256_file(path)
    if digest == ds.PINNED_XML_GZ_SHA256 and size == ds.PINNED_XML_GZ_BYTES:
        if fixture_sha:
            raise SystemExit("REFUSED: --fixture-sha256 given together with the pinned dump; it applies to fixtures only")
        return "pinned"
    if not fixture_sha:
        raise SystemExit("REFUSED: %s is not the pinned DBLP dump (sha256 %s, %d bytes; expected %s, %d bytes)" % (
            path, digest, size, ds.PINNED_XML_GZ_SHA256, ds.PINNED_XML_GZ_BYTES))
    real = Path(path).resolve()
    samples = (REPO / "datasets" / "samples").resolve()
    raw = (REPO / "datasets" / "raw").resolve()
    out = Path(out_root).resolve()
    why = []
    if size > FIXTURE_MAX_BYTES:
        why.append("file is larger than %d bytes" % FIXTURE_MAX_BYTES)
    if samples not in real.parents:
        why.append("file is not under datasets/samples/")
    if digest != fixture_sha:
        why.append("sha256 %s differs from --fixture-sha256" % digest)
    if raw not in out.parents:
        why.append("--out-root is not under datasets/raw/")
    if out == REAL_SUBSETS.resolve() or REAL_SUBSETS.resolve() in out.parents:
        why.append("--out-root is the real subsets folder")
    if why:
        raise SystemExit("REFUSED fixture override: " + "; ".join(why))
    return "fixture"


def _count_work(s, names, cap):
    n = len(names)
    s["works"] += 1
    s["authors"].update(names)
    s["max_team"] = max(s["max_team"], n)
    if n == 0:
        s["works_no_author"] += 1
    elif n > cap:
        s["works_over_cap"] += 1
        s["pairs_over_cap"] += ds.pairs(n)
    else:
        s["pairs"] += ds.pairs(n)


def cut(open_input, rule, make_writers=None):
    """Run the two passes. open_input() returns a fresh binary stream of the dump each call. make_writers(header)
    returns {tier name: object with write(bytes)} or is None for a dry run; the caller closes the writers.
    A tier without a writer in the returned dict is counted but not written (--only).
    Returns (stats per tier name, selected-venue records without a year)."""
    types = set(rule["record_types"])
    venues = set(rule["venues"]["keys"])
    cap = rule["team_cap"]["value"]
    tiers = rule["tiers"]
    year_tiers = [t for t in tiers if "sample" not in t]
    sampled = [t for t in tiers if "sample" in t]
    parent_works = {t["sample"]["of"]: [] for t in sampled}  # parent tier -> [(hash, key, rec, names)] in dump order
    stats = {t["name"]: {"works": 0, "authors": set(), "pairs": 0, "works_over_cap": 0, "pairs_over_cap": 0,
                         "works_no_author": 0, "max_team": 0, "homepages": 0, "homepages_orcid": 0,
                         "matched_names": set()} for t in tiers}
    no_year = 0
    writers = None
    # Pass 1: works.
    with open_input() as f:
        for item in ds.records(f):
            if item[0] == "header":
                if make_writers is not None:
                    writers = make_writers(item[1])
                continue
            t, key, rec = item
            if t not in types or ds.venue_of_key(key) not in venues:
                continue
            year = ds.year_of(rec)
            if year is None:
                no_year += 1  # selected venue and type, but it cannot be placed in a year tier (P4-13 item 10)
                continue
            names = [ds.decode_name(x) for x in ds.authors_of(rec)]
            for tier in year_tiers:
                if tier["year_from"] <= year <= tier["year_to"]:
                    _count_work(stats[tier["name"]], names, cap)
                    if writers is not None and tier["name"] in writers:
                        writers[tier["name"]].write(rec + b"\n")
                    if tier["name"] in parent_works:
                        parent_works[tier["name"]].append((key_hash(key), key, rec, names))
    # Sampled tiers: the n parent works with the lowest sha256(key), written in dump order.
    for tier in sampled:
        smp = tier["sample"]
        pool = parent_works[smp["of"]]
        if smp["n"] > len(pool):
            raise SystemExit("REFUSED: tier %s asks for n=%d works but its parent %s has only %d" % (
                tier["name"], smp["n"], smp["of"], len(pool)))
        chosen = sorted(range(len(pool)), key=lambda i: (pool[i][0], pool[i][1], i))[:smp["n"]]
        for i in sorted(chosen):
            _count_work(stats[tier["name"]], pool[i][3], cap)
            if writers is not None and tier["name"] in writers:
                writers[tier["name"]].write(pool[i][2] + b"\n")
    parent_works = None
    # Pass 2: person homepages whose author names are author names of a tier's works (P4-4).
    with open_input() as f:
        for item in ds.records(f):
            if item[0] == "header":
                continue
            t, key, rec = item
            if not ds.is_homepage(t, key):
                continue
            names = {ds.decode_name(x) for x in ds.authors_of(rec)}
            if not names:
                continue
            orcid = ds.has_orcid(rec)
            for tier in tiers:
                s = stats[tier["name"]]
                hit = names & s["authors"]
                if hit:
                    s["homepages"] += 1
                    s["homepages_orcid"] += 1 if orcid else 0
                    s["matched_names"] |= hit
                    if writers is not None and tier["name"] in writers:
                        writers[tier["name"]].write(rec + b"\n")
    for s in stats.values():
        s["names_without_homepage"] = len(s["authors"]) - len(s["matched_names"])
    return stats, no_year


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--input", default=str(ds.default_dump_path(REPO)))
    ap.add_argument("--rule", default=str(REPO / "datasets" / "subsets" / "rule.yaml"))
    ap.add_argument("--write", action="store_true", help="cut the tiers (default: dry run, counts only)")
    ap.add_argument("--out-root", default=str(REAL_SUBSETS))
    ap.add_argument("--fixture-sha256", default=None, help="test fixture only; see the module docstring")
    ap.add_argument("--only", default=None, metavar="TIER", help="write only this tier (counts go to counts-TIER.json)")
    a = ap.parse_args()

    started = time.time()
    rule = load_rule(a.rule)
    if a.only is not None and a.only not in [t["name"] for t in rule["tiers"]]:
        raise SystemExit("REFUSED: --only %r is not a tier of the rule" % a.only)
    mode = check_input(a.input, a.fixture_sha256, a.out_root)
    print("input accepted (%s): %s" % (mode, a.input))
    if a.write and mode == "pinned" and rule["venues"].get("status") != "APPROVED":
        raise SystemExit("REFUSED: venues.status in %s is %r, not APPROVED (P3-8); the real tiers are not cut until the "
                         "human approves a venue list" % (a.rule, rule["venues"].get("status")))
    out_root = Path(a.out_root)
    types = set(rule["record_types"])
    venues = set(rule["venues"]["keys"])
    cap = rule["team_cap"]["value"]
    tiers = rule["tiers"]
    counts_path = out_root / ("counts-%s.json" % a.only if a.only else "counts.json")
    paths = {}
    if a.write:
        if counts_path.exists():
            raise SystemExit("REFUSED: %s exists; this script never overwrites" % counts_path)
        for t in tiers:
            if a.only is not None and t["name"] != a.only:
                continue
            final = out_root / t["name"] / ("dblp-%s.xml.bz2" % t["name"])
            if final.exists() or Path(str(final) + ".partial").exists():
                raise SystemExit("REFUSED: %s exists; this script never overwrites" % final)
            paths[t["name"]] = final

    writers = {}

    def make_writers(header):
        for name, final in paths.items():
            final.parent.mkdir(parents=True, exist_ok=True)
            w = bz2.open(str(final) + ".partial", "xb", compresslevel=9)
            w.write(header)
            writers[name] = w
        return writers

    try:
        stats, no_year = cut(lambda: ds.open_binary(a.input), rule, make_writers if a.write else None)
        if a.write:
            for w in writers.values():
                w.write(b"</dblp>\n")
                w.close()
            writers.clear()
            for name, final in paths.items():
                os.rename(str(final) + ".partial", final)  # destination was checked absent above
    except BaseException:
        for w in writers.values():
            w.close()  # leaves *.partial for inspection; never promoted to a final name
        raise

    print("rule %s, team_cap %d, venues %d keys (%s), record types %s" % (
        rule["rule_version"], cap, len(venues), rule["venues"].get("status"), sorted(types)))
    print("%-11s %-9s %9s %16s %16s %10s %15s %9s %9s %10s %12s %13s %15s" % (
        "tier", "years", "works", "distinct_authors", "pairs(n<=cap)", "works>cap", "pairs_over_cap", "max_team",
        "no_author", "no_year*", "homepages", "hp_with_orcid", "names_no_hp"))
    summary = {}
    for tier in tiers:
        s = stats[tier["name"]]
        smp = tier.get("sample")
        years = "sample of %s" % smp["of"] if smp else "%d-%d" % (tier["year_from"], tier["year_to"])
        print("%-11s %s %9d %16d %16d %10d %15d %9d %9d %10d %12d %13d %15d" % (
            tier["name"], years, s["works"], len(s["authors"]), s["pairs"],
            s["works_over_cap"], s["pairs_over_cap"], s["max_team"], s["works_no_author"], no_year, s["homepages"],
            s["homepages_orcid"], s["names_without_homepage"]))
        row = {"works": s["works"],
               "distinct_author_names": len(s["authors"]), "pairs_up_to_cap": s["pairs"],
               "works_over_cap": s["works_over_cap"], "pairs_over_cap": s["pairs_over_cap"],
               "works_without_author": s["works_no_author"], "max_team": s["max_team"],
               "homepage_records": s["homepages"], "homepage_records_with_orcid": s["homepages_orcid"],
               "author_names_without_homepage": s["names_without_homepage"]}
        if smp:
            row["sample"] = {"of": smp["of"], "n": smp["n"], "order": smp["order"]}
        else:
            row["year_from"] = tier["year_from"]
            row["year_to"] = tier["year_to"]
        summary[tier["name"]] = row
    print("* no_year: records of the selected types and venues with no <year>; they are in no tier, so the value is "
          "the same on every row: %d" % no_year)
    if a.write:
        for name, final in paths.items():
            print("wrote %s (%d bytes)" % (final, final.stat().st_size))
        if a.only is not None:
            summary = {a.only: summary[a.only]}
        with open(counts_path, "xt", encoding="utf-8") as w:
            json.dump({"rule_version": rule["rule_version"], "team_cap": cap, "mode": mode,
                       "selected_venue_records_without_year": no_year, "tiers": summary}, w, indent=2, sort_keys=True)
        print("wrote %s" % counts_path)
    else:
        print("dry run: nothing written (use --write)")
    print("wall time: %.1f s" % (time.time() - started))
    return 0


if __name__ == "__main__":
    sys.exit(main())
