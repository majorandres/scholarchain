#!/usr/bin/env python3
"""Tests for enrichment_coverage.py on small in-memory and temporary fixtures. Reads no real raw data.

Usage: python3 -I -B datasets/scripts/test_enrichment_coverage.py
"""
import gzip
import hashlib
import io
import json
import re
import sys
import tempfile
from pathlib import Path

sys.dont_write_bytecode = True
SCRIPTS = Path(__file__).resolve().parent
REPO = SCRIPTS.parent.parent
sys.path.insert(0, str(SCRIPTS))
import enrichment_coverage as ec  # noqa: E402

HDR = b'<?xml version="1.0" encoding="ISO-8859-1"?>\n<!DOCTYPE dblp SYSTEM "dblp-2023-06-28.dtd">\n<dblp>\n'


def work(key, authors, ees):
    a = "".join('<author%s>%s</author>\n' % ((' orcid="%s"' % o) if o else "", n) for n, o in authors)
    e = "".join("<ee>%s</ee>\n" % x for x in ees)
    return ('<inproceedings mdate="2024-01-01" key="%s">\n%s<title>T.</title>\n<year>2024</year>\n%s</inproceedings>'
            % (key, a, e)).encode("latin-1")


def home(key, names, orcid):
    u = "<url>https://orcid.org/%s</url>\n" % orcid if orcid else ""
    return ('<www mdate="2024-01-01" key="%s">\n%s%s</www>' % (
        key, "".join("<author>%s</author>\n" % n for n in names), u)).encode("latin-1")


def main():
    failures = 0

    def check(label, ok, detail=""):
        nonlocal failures
        print("%s: %s %s" % ("ok  " if ok else "FAIL", label, detail))
        failures += not ok

    # Normalisation equals the Phase 3/5 rule.
    try:
        import fetch_samples as fs
        for raw in ("https://doi.org/10.1145/ABC.1", "http://dx.doi.org/10.1/a%2Fb", "doi:10.1/X", "10.1/Y",
                    "https://doi.org/10.1/a+b"):
            check("norm_doi equals fetch_samples for %r" % raw, ec.norm_doi(raw) == fs.norm_doi(raw))
        for raw in ("https://orcid.org/0000-0002-1825-009x", "0000-0002-1825-0097", " http://www.orcid.org/0000-0001-0000-0001 ",
                    "0000-0002-1825-009", "nope"):
            check("norm_orcid equals fetch_samples for %r" % raw, ec.norm_orcid(raw) == fs.norm_orcid(raw))
    except ImportError as e:  # PyYAML missing: the comparison cannot run
        check("fetch_samples importable for the rule comparison", False, str(e))

    # scan_slice.
    data = HDR + b"\n".join([
        work("conf/www/A1", [("Ann A", "0000-0001-0000-0001"), ("Bob B", None)], ["https://doi.org/10.1/AAA"]),
        work("conf/www/A2", [("Bob B", None), ("Cy C", None)], ["https://doi.org/10.1/bbb", "https://doi.org/10.1/aaa"]),
        work("conf/www/A3", [("Dee D", None)], []),
        work("conf/www/A4", [("Eve E", None)], ["https://doi.org/10.1/zzz%GG"]),
        home("homepages/b/1", ["Bob B"], "0000-0002-0000-0002"),
        home("homepages/c/1", ["Cy C"], None),
    ]) + b"\n</dblp>\n"
    sc = ec.scan_slice(io.BytesIO(data))
    check("scan: 4 works, 2 homepages, 1 bad DOI link", len(sc["works"]) == 4 and sc["homepages"] == 2
          and sc["bad_doi_links"] == 1, "%d %d %d" % (len(sc["works"]), sc["homepages"], sc["bad_doi_links"]))
    check("scan: DOIs normalized to lower case", sc["works"][0][0] == ["10.1/aaa"] and sc["works"][1][0] == ["10.1/bbb", "10.1/aaa"])
    check("scan: author orcid attribute read", sc["works"][0][1][0] == ("Ann A", "0000-0001-0000-0001"))
    check("scan: only homepages with an orcid url feed the name map", sc["homepage_ids"] == {"Bob B": {"0000-0002-0000-0002"}})

    # compute_slice, hand-computed. DOIs: aaa (ok), bbb (miss); A3 no DOI; A4 bad link so no DOI.
    oa_idx = {"10.1/aaa": {"status": "ok"}, "10.1/bbb": {"status": "miss"}, "10.1/ccc": {"status": "ok"}}
    cr_idx = {"10.1/aaa": {"status": "ok"}, "10.1/bbb": {"status": "miss"}}
    or_idx = {"0000-0001-0000-0001": {"status": "ok"}, "0000-0002-0000-0002": {"status": "miss"},
              "0000-0003-0000-0003": {"status": "ok"}}
    oa_works = {"10.1/aaa": (3, ("0000-0003-0000-0003", "0000-0001-0000-0001")), "10.1/ccc": (9, ("0000-0009-0000-0009",))}
    sample = {"10.1/aaa"}
    r = ec.compute_slice(sc, oa_idx, cr_idx, or_idx, oa_works, sample)
    o, c, q = r["openalex"], r["crossref_SAMPLED"], r["orcid"]
    check("works 4, with a DOI 2, share 50%", r["works"] == 4 and r["works_with_doi"] == 2
          and r["share_of_works_with_doi"] == 0.5)
    check("openalex: 2 distinct DOIs, 2 looked up, 1 ok, 1 miss, 0 failed, 0 absent",
          (o["distinct_dois"], o["dois_looked_up"], o["dois_ok"], o["dois_miss"], o["dois_failed"],
           o["dois_not_in_index"]) == (2, 2, 1, 1, 0, 0))
    check("openalex: work A1 and A2 both reach an ok DOI (aaa), so 2 works matched",
          o["works_matched"] == 2 and o["match_rate_works_matched_over_works_with_doi"] == 1.0
          and o["match_rate_works_matched_over_all_works"] == 0.5)
    check("crossref: both DOIs in the list, one of them in the sample, ok 1, miss 1",
          (c["in_lookup_list"], c["of_which_in_hash_sample"], c["ok"], c["miss"], c["slice_dois_in_hash_sample"]) == (2, 1, 1, 1, 1))
    check("orcid mentions: 6 mentions; attr only 1 (Ann); homepage only 2 (Bob twice); none else",
          q["author_mentions"] == 6 and q["mentions_with_orcid_attribute_only"] == 1
          and q["mentions_with_homepage_orcid_only"] == 2 and q["mentions_with_both"] == 0
          and q["mentions_with_orcid_dblp"] == 3)
    check("orcid ids: dblp 2, openalex (slice DOI aaa only) 2, union 3 (one shared), fetched ok 2 (0001, 0003), miss 1",
          (q["distinct_ids_dblp"], q["distinct_ids_openalex"], q["distinct_ids_union"],
           q["union_ids_with_fetched_record_ok_LIMITED_BY_CAP"], q["union_ids_orcid_miss"],
           q["union_ids_not_in_orcid_index"]) == (2, 2, 3, 2, 1, 0), str(q))
    check("openalex authorships counted only for the slice's DOIs (3, not 12), with orcid 2",
          q["openalex_authorships"] == 3 and q["openalex_authorships_with_orcid"] == 2)
    check("joinable: aaa has a record, so 2 works and 1 DOI are joinable (rate 1.0 of works with a DOI, 0.5 of all)",
          o["dois_ok_joinable"] == 1 and o["works_joinable"] == 2
          and o["joinable_rate_works_joinable_over_works_with_doi"] == 1.0
          and o["joinable_rate_works_joinable_over_all_works"] == 0.5)
    r_nj = ec.compute_slice(sc, oa_idx, cr_idx, or_idx, {"10.1/ccc": (9, ())}, sample)
    check("joinable: an ok DOI with no stored record under it drops out (index status still 2 works, joinable 0)",
          r_nj["openalex"]["works_matched"] == 2 and r_nj["openalex"]["works_joinable"] == 0
          and r_nj["openalex"]["ok_dois_without_record_in_works_file"] == 1
          and r_nj["openalex"]["joinable_rate_works_joinable_over_works_with_doi"] == 0.0)
    check("compute is deterministic", ec.compute_slice(sc, oa_idx, cr_idx, or_idx, oa_works, sample) == r)
    empty = ec.compute_slice({"works": [], "homepage_ids": {}, "homepages": 0, "bad_doi_links": 0},
                             {}, {}, {}, {}, set())
    check("an empty slice gives zero counts and null rates",
          empty["works"] == 0 and empty["openalex"]["match_rate_works_matched_over_all_works"] is None)

    # Index reader: a later line wins.
    with tempfile.TemporaryDirectory(dir=str(REPO / "datasets" / "raw" / "dblp" / "fixture-test")
                                     if (REPO / "datasets" / "raw" / "dblp" / "fixture-test").is_dir() else None) as tmp:
        tmp = Path(tmp)
        (tmp / "i.jsonl").write_text('{"key":"k","status":"failed"}\n\n{"key":"k","status":"ok"}\nTORN{\n'
                                     '{"key":"j","status":"miss"}\n', encoding="utf-8")
        ix = ec.read_index(tmp / "i.jsonl")
        check("index: the latest line wins, torn lines are skipped", ix["k"]["status"] == "ok" and ix["j"]["status"] == "miss")
        # OpenAlex reader: multi-member gzip, duplicate DOI, orcid normalised, doi missing skipped.
        lines = [{"doi": "https://doi.org/10.1/AAA", "authorships": [
                    {"author": {"orcid": "https://orcid.org/0000-0001-0000-0001"}}, {"author": {"orcid": None}}]},
                 {"doi": "https://doi.org/10.1/aaa", "authorships": []},
                 {"doi": None, "authorships": []}]
        with open(tmp / "w.gz", "wb") as raw:
            for ln in lines:
                raw.write(gzip.compress((json.dumps(ln) + "\n").encode()))
        w = ec.read_openalex(tmp / "w.gz")
        check("openalex reader: first duplicate kept, DOI lower-cased, ORCID bare", w == {"10.1/aaa": (2, ("0000-0001-0000-0001",))},
              str(w))

        # verify_inputs: missing and differing files are refused.
        (tmp / "a.txt").write_bytes(b"abc")
        good = hashlib.sha256(b"abc").hexdigest()
        res = ec.verify_inputs(tmp, {"a.txt": good})
        check("verify_inputs accepts a matching file", res["a.txt"] == {"sha256": good, "bytes": 3})
        for label, pin in (("a differing sha256", {"a.txt": "0" * 64}), ("a missing file", {"b.txt": good})):
            try:
                ec.verify_inputs(tmp, pin)
                check("verify_inputs refuses %s" % label, False)
            except SystemExit as e:
                check("verify_inputs refuses %s" % label, e.code == 2)

    # Hash sample.
    ds = ["10.1/%d" % i for i in range(20)]
    s3 = ec.crossref_hash_sample(ds, 3)
    want = sorted(ds, key=lambda d: hashlib.sha256(d.encode("utf-8")).digest())[:3]
    check("hash sample = first 3 by sha256 bytes", s3 == set(want) and len(s3) == 3)

    # Rendering and rule facts.
    rf = ec.read_rule_facts(REPO / "datasets" / "subsets" / "rule.yaml")
    check("rule facts: v3, 85 venues, tier-tiny sample of tier-small n 10000",
          rf["rule_version"] == "dblp-subset-v3" and rf["venue_keys"] == 85 and rf["sampled_tier"] == {
              "name": "tier-tiny", "of": "tier-small", "n": 10000, "order": "sha256-of-key-ascending"}, str(rf))
    check("rule facts: team_cap read from the rule (50)", rf["team_cap"] == 50 and ec.how_chosen(rf)["team_cap"] == 50)
    res = {"script_version": ec.SCRIPT_VERSION, "slices": {"tier-tiny": r}, "how_the_subset_was_chosen": ec.how_chosen(rf),
           "inputs": {"x": {"sha256": "0" * 64, "bytes": 1}}}
    md = ec.render_md(res)
    check("markdown carries the required label, the SAMPLED Crossref heading, the cap wording",
          ec.LABEL in md and "Crossref: SAMPLED, not Crossref coverage" in md and "LIMITED by the Phase 5 cap" in md
          and "Index status: ok / works with a DOI" in md and "Index status: ok / all works" in md
          and "**Joinable rate** = joinable works / works with a DOI" in md and "joinable works / all works" in md)

    # Pinned values appear in the manifest (so the script cannot drift from the recorded checksums).
    manifest = (REPO / "datasets" / "dataset-manifest.yaml").read_text(encoding="utf-8")
    for rel, sha in ec.PINNED.items():
        check("pinned sha256 of %s is recorded in the manifest" % rel.rsplit("/", 1)[-1],
              re.fullmatch("[0-9a-f]{64}", sha) is not None and sha in manifest)

    print("RESULT:", "PASS" if failures == 0 else "FAIL (%d)" % failures)
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
