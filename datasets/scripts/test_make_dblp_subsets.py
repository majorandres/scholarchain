#!/usr/bin/env python3
"""Tests for make_dblp_subsets.py and the record scanner in dblp_stream.py, on the committed REAL sample
(datasets/samples/dblp/dblp_real_sample.xml). Never cuts the real tiers.

Fixture output goes to a temporary folder under datasets/raw/dblp/fixture-test/ (gitignored) that the test removes.
The expected counts are computed here with an independent regex pass over the sample text, not with dblp_stream.

If the pinned dump is present, three more cases check that the pinned-dump guards refuse (they read the dump only
to hash it, about a few seconds, and stop before any stream pass):
  * --fixture-sha256 together with the pinned dump is refused;
  * --write with a not-approved venue list (a test rule, since rule.yaml is APPROVED) is refused and creates no output;
  * a wrong sha256 for any other file is refused.

Usage: python3 -B datasets/scripts/test_make_dblp_subsets.py
"""
import bz2
import hashlib
import io
import json
import re
import subprocess
import sys
import tempfile
from pathlib import Path

sys.dont_write_bytecode = True
import yaml  # noqa: E402

SCRIPTS = Path(__file__).resolve().parent
REPO = SCRIPTS.parent.parent
SCRIPT = SCRIPTS / "make_dblp_subsets.py"
SAMPLE = REPO / "datasets" / "samples" / "dblp" / "dblp_real_sample.xml"
DUMP = REPO / "datasets" / "raw" / "dblp" / "2026-11-01" / "dblp-2026-11-01.xml.gz"
FIXTURE_ROOT = REPO / "datasets" / "raw" / "dblp" / "fixture-test"
sys.path.insert(0, str(SCRIPTS))
import dblp_stream  # noqa: E402
import make_dblp_subsets  # noqa: E402

RULE = {
    "rule_version": "test-rule", "snapshot": "dblp.xml.2026-11-01", "record_types": ["article", "inproceedings"],
    "venues": {"status": "PLACEHOLDER-NOT-APPROVED", "keys": ["conf/dac", "conf/rlc", "conf/www", "journals/cai"]},
    "team_cap": {"value": 8, "status": "TEST"},
    "tiers": [{"name": "t-a", "year_from": 2024, "year_to": 2025}, {"name": "t-b", "year_from": 2020, "year_to": 2026},
              {"name": "t-c", "year_from": 1960, "year_to": 2026}],
}


def run(*args):
    p = subprocess.run([sys.executable, "-B", str(SCRIPT)] + [str(a) for a in args], capture_output=True, text=True)
    return p.returncode, p.stdout + p.stderr


def independent_expectation(text, rule):
    """Per tier: records (as text) selected by a regex pass that shares no code with dblp_stream."""
    full = [m.group(0) for m in re.finditer(r"<(article|inproceedings|proceedings|book|incollection|phdthesis|"
                                            r"mastersthesis|www|data)\b.*?</\1>", text, flags=re.S)]
    out = {t["name"]: [] for t in rule["tiers"]}
    for r in full:
        typ = re.match(r"<(\w+)", r).group(1)
        key = re.search(r'key="([^"]*)"', r).group(1)
        y = re.search(r"<year>(\d+)</year>", r)
        venue = "/".join(key.split("/")[:2]) if key.split("/")[0] in ("conf", "journals") and key.count("/") >= 2 else None
        if typ not in rule["record_types"] or venue not in rule["venues"]["keys"] or not y:
            continue
        for t in rule["tiers"]:
            if t["year_from"] <= int(y.group(1)) <= t["year_to"]:
                out[t["name"]].append(r)
    return out


def main():
    failures = 0

    def check(label, ok, detail=""):
        nonlocal failures
        print("%s: %s %s" % ("ok  " if ok else "FAIL", label, detail))
        failures += not ok

    sample_bytes = SAMPLE.read_bytes()
    sample_sha = hashlib.sha256(sample_bytes).hexdigest()
    text = sample_bytes.decode("latin-1")

    # Scanner: the sample holds exactly the records the independent regex finds, and no record is lost.
    scanned = [r for r in dblp_stream.records(open(SAMPLE, "rb")) if r[0] != "header"]
    indep = re.findall(r"<(?:article|inproceedings|proceedings|book|incollection|phdthesis|mastersthesis|www|data)\b",
                       text)
    check("scanner finds every record of the sample", len(scanned) == len(indep), "%d vs %d" % (len(scanned), len(indep)))
    # Two records on one line must both be found (the pinned dump does this, see dblp_stream.py).
    glued = (b'<?xml version="1.0"?>\n<!DOCTYPE dblp SYSTEM "x.dtd">\n<dblp>\n'
             b'<www key="homepages/a/b">\n<author>A</author>\n</www><www key="homepages/a/c">\n<author>B</author>\n</www>\n'
             b'</dblp>\n')
    got = [r for r in dblp_stream.records(io.BytesIO(glued)) if r[0] != "header"]
    check("scanner: two records glued on one line", [g[1] for g in got] == ["homepages/a/b", "homepages/a/c"],
          str([g[1] for g in got]))
    check("scanner: record bytes exclude the separator", all(g[2].endswith(b"</www>") for g in got))

    # Homepage selection (P4-4), in memory: the real sample's two homepage records plus added works and one extra
    # www record. "Joaquim Macedo 0002" is the first name of the Macedo homepage; the added work uses the SECOND name
    # variant, written with a numeric reference where the homepage has the entity (&#231; versus &ccedil;).
    macedo = [r for r in dblp_stream.records(open(SAMPLE, "rb")) if r[0] == "www" and r[1] == "homepages/52/2402-2"]
    sun = [r for r in dblp_stream.records(open(SAMPLE, "rb")) if r[0] == "www" and r[1] == "homepages/52/2073"]
    check("sample holds the Macedo and Sun homepage records", len(macedo) == 1 and len(sun) == 1)
    hdr = [r for r in dblp_stream.records(open(SAMPLE, "rb")) if r[0] == "header"][0][1]
    work = (b'<inproceedings mdate="2024-01-01" key="conf/www/Macedo24">\n'
            b'<author>Someone Else</author>\n<author>Joaquim Miguel Gon&#231;alves Macedo</author>\n'
            b'<title>T.</title>\n<year>2024</year>\n</inproceedings>')
    old_work = work.replace(b"Macedo24", b"Old19").replace(b"2024", b"2019")
    notperson = (b'<www mdate="2024-01-01" key="conf/www/notaperson">\n'
                 b'<author>Joaquim Miguel Gon&ccedil;alves Macedo</author>\n<title>Not a homepage</title>\n</www>')
    data = hdr + b"\n".join([work, old_work, macedo[0][2], sun[0][2], notperson]) + b"\n</dblp>\n"
    hrule = dict(RULE)
    hrule["tiers"] = [{"name": "t-a", "year_from": 2024, "year_to": 2024},
                      {"name": "t-b", "year_from": 2019, "year_to": 2024}]
    outs = {}

    def mk(_header):
        outs.update({t["name"]: io.BytesIO() for t in hrule["tiers"]})
        for o in outs.values():
            o.write(_header)
        return outs

    hs, hno_year = make_dblp_subsets.cut(lambda: io.BytesIO(data), hrule, mk)
    check("homepage matches through the second name variant, in the tier of the work",
          hs["t-a"]["homepages"] == 1 and hs["t-b"]["homepages"] == 1, str((hs["t-a"]["homepages"], hs["t-b"]["homepages"])))
    check("homepage with no matching author is not selected", macedo[0][2] in outs["t-a"].getvalue()
          and sun[0][2] not in outs["t-a"].getvalue() and sun[0][2] not in outs["t-b"].getvalue())
    check("a www record outside homepages/ stays out even when a name matches", b"notaperson" not in outs["t-a"].getvalue())
    check("homepage record is a byte-for-byte copy", (macedo[0][2] + b"\n") in outs["t-a"].getvalue())
    check("homepage counters: orcid and names without homepage",
          hs["t-a"]["homepages_orcid"] == 1 and hs["t-a"]["names_without_homepage"] == 1
          and hs["t-b"]["names_without_homepage"] == 1, "%s %s" % (hs["t-a"]["names_without_homepage"],
                                                                   hs["t-b"]["names_without_homepage"]))
    # Nesting: a work only in the larger tier brings its author's homepage only to the larger tier.
    older = work.replace(b"Macedo24", b"Sun19").replace(b"2024", b"2019").replace(
        b"Joaquim Miguel Gon&#231;alves Macedo", b"Tan-Feng Sun")
    data2 = hdr + b"\n".join([older, work, macedo[0][2], sun[0][2]]) + b"\n</dblp>\n"
    hs2, _ = make_dblp_subsets.cut(lambda: io.BytesIO(data2), hrule, None)
    check("homepage sets nest: Sun only in the larger tier, Macedo in both",
          hs2["t-a"]["homepages"] == 1 and hs2["t-b"]["homepages"] == 2, str((hs2["t-a"]["homepages"], hs2["t-b"]["homepages"])))
    # Works of selected venues without a year are counted, not skipped uncounted (P4-13 item 10).
    noyear = work.replace(b"<year>2024</year>\n", b"").replace(b"Macedo24", b"NoYear")
    _, ny = make_dblp_subsets.cut(lambda: io.BytesIO(hdr + noyear + b"\n</dblp>\n"), hrule, None)
    check("a selected-venue record without <year> is counted", ny == 1, str(ny))
    check("hno_year is zero when every record has a year", hno_year == 0, str(hno_year))

    FIXTURE_ROOT.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=str(FIXTURE_ROOT)) as tmp:
        tmp = Path(tmp)
        rule_path = tmp / "rule.yaml"
        rule_path.write_text(yaml.safe_dump(RULE, sort_keys=False), encoding="utf-8")
        out_root = tmp / "subsets"

        rc, out = run("--input", SAMPLE, "--rule", rule_path, "--fixture-sha256", sample_sha, "--out-root", out_root)
        check("dry run on the real sample succeeds and writes nothing", rc == 0 and "dry run" in out and not out_root.exists(),
              "rc=%d" % rc)

        rc, out = run("--input", SAMPLE, "--rule", rule_path, "--fixture-sha256", sample_sha, "--out-root", out_root,
                      "--write")
        check("--write on the real sample (fixture) succeeds", rc == 0 and "wrote" in out, "rc=%d" % rc)
        print(out.rstrip())

        want = independent_expectation(text, RULE)
        header = sample_bytes[:sample_bytes.index(b"<dblp>") + len(b"<dblp>\n")]
        prev = None
        for t in RULE["tiers"]:
            name = t["name"]
            f = out_root / name / ("dblp-%s.xml.bz2" % name)
            check("%s: file exists" % name, f.is_file())
            if not f.is_file():
                continue
            data = bz2.decompress(f.read_bytes())
            check("%s: starts with the dump's declaration, DOCTYPE and root" % name, data.startswith(header))
            check("%s: ends with </dblp>" % name, data.endswith(b"</dblp>\n"))
            body = data[len(header):-len(b"</dblp>\n")].decode("latin-1")
            recs = [r[2].decode("latin-1") for r in dblp_stream.records(io.BytesIO(data)) if r[0] != "header"]
            check("%s: record count equals the independent expectation" % name, len(recs) == len(want[name]),
                  "%d vs %d" % (len(recs), len(want[name])))
            check("%s: records are byte-for-byte copies, in file order" % name, recs == want[name])
            check("%s: every record is a substring of the sample" % name, all(r in text for r in recs))
            check("%s: records separated by newlines only" % name, body == "".join(r + "\n" for r in recs))
            check("%s: has records" % name, len(recs) > 0)
            if prev is not None:
                check("%s contains %s" % (name, prev[0]), set(prev[1]) <= set(recs))
            prev = (name, recs)
            # well-formedness: undefined DTD entities replaced, then a real XML parser
            import xml.etree.ElementTree as ET
            fixed = re.sub(r"&(?!(?:amp|lt|gt|quot|apos|#))[A-Za-z0-9]+;", "X", data.decode("latin-1"))
            fixed = re.sub(r"<!DOCTYPE[^>]*>", "", fixed).replace('encoding="ISO-8859-1"', 'encoding="utf-8"')
            try:
                ET.fromstring(fixed.encode("utf-8"))
                check("%s: well-formed XML" % name, True)
            except ET.ParseError as e:
                check("%s: well-formed XML" % name, False, str(e))

        rc, out = run("--input", SAMPLE, "--rule", rule_path, "--fixture-sha256", sample_sha, "--out-root", out_root,
                      "--write")
        check("second --write refuses to overwrite", rc != 0 and "never overwrites" in out, "rc=%d" % rc)

        # Sampled tier through the CLI, with --only, after the year tiers were written above.
        k = max(1, len(want["t-a"]) // 2)
        check("fixture: t-a has at least 2 works for the sampling test", len(want["t-a"]) >= 2, str(len(want["t-a"])))
        srule = dict(RULE)
        srule["tiers"] = RULE["tiers"] + [{"name": "t-s", "sample": {"of": "t-a", "n": k,
                                                                    "order": make_dblp_subsets.SAMPLE_ORDER}}]
        srule_path = tmp / "srule.yaml"
        srule_path.write_text(yaml.safe_dump(srule, sort_keys=False), encoding="utf-8")
        before = {p.parent.name: p.read_bytes() for p in out_root.glob("t-[abc]/*.bz2")}
        before["counts.json"] = (out_root / "counts.json").read_bytes()
        args = ("--input", SAMPLE, "--rule", srule_path, "--fixture-sha256", sample_sha, "--out-root", out_root)
        rc, out = run(*args, "--only", "t-s", "--write")
        check("--only on a sampled tier writes it", rc == 0 and (out_root / "t-s" / "dblp-t-s.xml.bz2").is_file(),
              "rc=%d %s" % (rc, out.strip()[-120:]))
        after = {p.parent.name: p.read_bytes() for p in out_root.glob("t-[abc]/*.bz2")}
        after["counts.json"] = (out_root / "counts.json").read_bytes()
        check("--only leaves the existing tier files and counts.json untouched", before == after and len(before) == 4)
        sf = out_root / "t-s" / "dblp-t-s.xml.bz2"
        if sf.is_file():
            srecs = [r for r in dblp_stream.records(io.BytesIO(bz2.decompress(sf.read_bytes()))) if r[0] != "header"]
            swork = [r for r in srecs if r[0] != "www"]
            skeys = [r[1] for r in swork]
            parent = [r for r in dblp_stream.records(io.BytesIO(bz2.decompress(
                (out_root / "t-a" / "dblp-t-a.xml.bz2").read_bytes()))) if r[0] != "header"]
            pkeys = [r[1] for r in parent if r[0] != "www"]
            want_keys = sorted(pkeys, key=lambda x: (hashlib.sha256(x.encode("utf-8")).hexdigest(), x))[:k]
            check("sampled tier has exactly n works", len(skeys) == k, "%d vs %d" % (len(skeys), k))
            check("sampled tier = lowest sha256 of key (independent computation)", set(skeys) == set(want_keys))
            check("sampled works are in dump order", skeys == [x for x in pkeys if x in set(skeys)])
            check("sampled work keys are a subset of the parent's", set(skeys) <= set(pkeys))
            php = {r[1] for r in parent if r[0] == "www"}
            check("sampled homepages are a subset of the parent's", {r[1] for r in srecs if r[0] == "www"} <= php)
            cj = json.loads((out_root / "counts-t-s.json").read_text(encoding="utf-8"))
            check("counts-t-s.json records the sample and the works", cj["tiers"]["t-s"]["works"] == k
                  and cj["tiers"]["t-s"]["sample"]["of"] == "t-a" and list(cj["tiers"]) == ["t-s"])
            # Determinism: a second cut into another folder gives identical bytes.
            out2 = tmp / "subsets2"
            rc2, _ = run("--input", SAMPLE, "--rule", srule_path, "--fixture-sha256", sample_sha, "--out-root", out2,
                         "--only", "t-s", "--write")
            check("sampled tier is deterministic (same decompressed bytes)", rc2 == 0 and bz2.decompress(
                (out2 / "t-s" / "dblp-t-s.xml.bz2").read_bytes()) == bz2.decompress(sf.read_bytes()))
        rc, out = run(*args, "--only", "t-s", "--write")
        check("--only refuses when its output exists", rc != 0 and "never overwrites" in out, "rc=%d" % rc)
        rc, out = run(*args, "--only", "nope", "--write")
        check("--only with an unknown tier is refused", rc != 0 and "not a tier" in out, "rc=%d" % rc)
        big = dict(RULE)
        big["tiers"] = RULE["tiers"] + [{"name": "t-big", "sample": {"of": "t-a", "n": len(want["t-a"]) + 1,
                                                                    "order": make_dblp_subsets.SAMPLE_ORDER}}]
        (tmp / "big.yaml").write_text(yaml.safe_dump(big, sort_keys=False), encoding="utf-8")
        rc, out = run("--input", SAMPLE, "--rule", tmp / "big.yaml", "--fixture-sha256", sample_sha,
                      "--out-root", tmp / "subsets3", "--only", "t-big", "--write")
        check("n above the parent's work count is refused, nothing promoted", rc != 0 and "has only" in out
              and not (tmp / "subsets3" / "t-big" / "dblp-t-big.xml.bz2").exists(), "rc=%d" % rc)
        order = make_dblp_subsets.SAMPLE_ORDER
        for label, tdef, why in (
                ("a sampled tier with a year range", {"name": "t-x", "year_from": 2024, "year_to": 2024,
                                                      "sample": {"of": "t-a", "n": 1, "order": order}},
                 "must not have a year range"),
                ("a tier with sample: null", {"name": "t-x", "sample": None}, "sample must be a mapping"),
                ("a tier with sample as a list", {"name": "t-x", "sample": ["t-a", 1]}, "sample must be a mapping"),
                ("a sampled tier with a bad order", {"name": "t-x", "sample": {"of": "t-a", "n": 1, "order": "random"}},
                 "order must be"),
                ("a sampled tier with n = 0", {"name": "t-x", "sample": {"of": "t-a", "n": 0, "order": order}},
                 "n must be"),
                ("a sampled tier of an unknown parent", {"name": "t-x", "sample": {"of": "zz", "n": 1, "order": order}},
                 "'of' must name")):
            r2 = dict(RULE)
            r2["tiers"] = RULE["tiers"] + [tdef]
            (tmp / "r2.yaml").write_text(yaml.safe_dump(r2, sort_keys=False), encoding="utf-8")
            rc, out = run("--input", SAMPLE, "--rule", tmp / "r2.yaml", "--fixture-sha256", sample_sha,
                          "--out-root", out_root)
            check("%s is refused" % label, rc != 0 and why in out, "rc=%d" % rc)

        # In-memory sampling: 12 works in one year tier, n = 5, with an independent hash order.
        def mkwork(i, authors):
            return ('<inproceedings mdate="2024-01-01" key="conf/www/K%02d">\n%s<title>T.</title>\n<year>2024</year>\n'
                    '</inproceedings>' % (i, "".join("<author>A%d</author>\n" % a for a in authors))).encode()
        works = [mkwork(i, [i, (i + 1) % 12]) for i in range(12)]
        hp = [('<www mdate="2024-01-01" key="homepages/x/%d">\n<author>A%d</author>\n</www>' % (i, i)).encode()
              for i in range(12)]
        mem = hdr + b"\n".join(works + hp) + b"\n</dblp>\n"
        mrule = dict(RULE)
        mrule["tiers"] = [{"name": "t-a", "year_from": 2024, "year_to": 2024},
                          {"name": "t-s", "sample": {"of": "t-a", "n": 5, "order": order}}]
        mouts = {}

        def mk2(_h):
            mouts.update({"t-s": io.BytesIO()})
            mouts["t-s"].write(_h)
            return mouts
        ms, _ = make_dblp_subsets.cut(lambda: io.BytesIO(mem), mrule, mk2)
        low = sorted(("conf/www/K%02d" % i for i in range(12)),
                     key=lambda x: hashlib.sha256(x.encode("utf-8")).hexdigest())[:5]
        got = [r[1] for r in dblp_stream.records(io.BytesIO(mouts["t-s"].getvalue())) if r[0] == "inproceedings"]
        check("in-memory: exactly the 5 lowest-hash keys, in dump order", got == sorted(low), "%s vs %s" % (got, sorted(low)))
        check("in-memory: counts of the sample", ms["t-s"]["works"] == 5 and ms["t-a"]["works"] == 12)
        want_auth = {"A%d" % a for k2 in low for a in (int(k2[-2:]), (int(k2[-2:]) + 1) % 12)}
        check("in-memory: homepages = those naming a sampled author, a subset of the parent's",
              ms["t-s"]["homepages"] == len(want_auth) and ms["t-s"]["homepages"] <= ms["t-a"]["homepages"],
              "%d vs %d" % (ms["t-s"]["homepages"], len(want_auth)))
        mrule["tiers"][1]["sample"]["n"] = 13
        try:
            make_dblp_subsets.cut(lambda: io.BytesIO(mem), mrule, None)
            check("in-memory: n above the parent is refused", False)
        except SystemExit as e:
            check("in-memory: n above the parent is refused", "has only 12" in str(e), str(e))

        # Refusals.
        rc, out = run("--input", SAMPLE, "--rule", rule_path)
        check("sample without --fixture-sha256 is refused", rc != 0 and "not the pinned DBLP dump" in out, "rc=%d" % rc)
        rc, out = run("--input", SAMPLE, "--rule", rule_path, "--fixture-sha256", "0" * 64, "--out-root", out_root)
        check("wrong --fixture-sha256 is refused", rc != 0 and "differs from --fixture-sha256" in out, "rc=%d" % rc)
        with tempfile.TemporaryDirectory() as elsewhere:  # the system temp dir, outside the repository
            rc, out = run("--input", SAMPLE, "--rule", rule_path, "--fixture-sha256", sample_sha,
                          "--out-root", Path(elsewhere) / "x")
        check("--out-root outside datasets/raw/ is refused", rc != 0 and "not under datasets/raw/" in out, "rc=%d" % rc)
        real_subsets = REPO / "datasets" / "raw" / "dblp" / "2026-11-01" / "subsets"
        subsets_existed = real_subsets.exists()  # true after the tiers are cut (P4-15); the test must not change it
        rc, out = run("--input", SAMPLE, "--rule", rule_path, "--fixture-sha256", sample_sha, "--out-root", real_subsets)
        check("--out-root = the real subsets folder is refused", rc != 0 and "real subsets folder" in out, "rc=%d" % rc)
        copy = tmp / "copy.xml"
        copy.write_bytes(sample_bytes)
        rc, out = run("--input", copy, "--rule", rule_path, "--fixture-sha256", sample_sha, "--out-root", tmp / "raw-like")
        check("a copy outside datasets/samples/ is refused", rc != 0 and "not under datasets/samples/" in out, "rc=%d" % rc)
        check("no real subsets folder was created by the refused runs", real_subsets.exists() == subsets_existed)

        bad = dict(RULE)
        bad["tiers"] = [{"name": "a", "year_from": 2020, "year_to": 2024}, {"name": "b", "year_from": 2022, "year_to": 2024}]
        (tmp / "bad.yaml").write_text(yaml.safe_dump(bad, sort_keys=False), encoding="utf-8")
        rc, out = run("--input", SAMPLE, "--rule", tmp / "bad.yaml", "--fixture-sha256", sample_sha, "--out-root", out_root)
        check("non-nested tiers are refused", rc != 0 and "must be nested" in out, "rc=%d" % rc)

    if DUMP.is_file():
        rc, out = run("--input", DUMP, "--fixture-sha256", sample_sha)
        check("pinned dump with --fixture-sha256 is refused", rc != 0 and "fixtures only" in out, "rc=%d %s" % (rc, out.strip()[:90]))
        real_subsets = REPO / "datasets" / "raw" / "dblp" / "2026-11-01" / "subsets"
        # rule.yaml is APPROVED now, so the refusal is tested with a copy of the test rule (status not APPROVED).
        with tempfile.TemporaryDirectory(dir=str(FIXTURE_ROOT)) as tmp2:
            unapproved = Path(tmp2) / "rule.yaml"
            unapproved.write_text(yaml.safe_dump(dict(RULE, snapshot="dblp.xml.2026-11-01"), sort_keys=False),
                                  encoding="utf-8")
            existed = real_subsets.exists()
            rc, out = run("--input", DUMP, "--rule", unapproved, "--write")
            check("pinned dump --write with a not-approved venue list is refused", rc != 0 and "not APPROVED" in out
                  and real_subsets.exists() == existed, "rc=%d %s" % (rc, out.strip()[:90]))
    else:
        print("skip: pinned dump not present, pinned-dump guard cases not run")

    print("RESULT:", "PASS" if failures == 0 else "FAIL (%d)" % failures)
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
