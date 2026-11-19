#!/usr/bin/env python3
"""Tests for validate_manifest.py and the ORCID rule of fetch_samples.py (decisions D6, P3-3, P3-4).

Manifest cases work on scratch copies in a temporary directory; committed files are never changed.
  * a CONTROL case (an unmodified copy, round-tripped through yaml.safe_dump) must pass with rc 0;
  * every broken copy must fail with rc 1 AND print the expected error text, so a case cannot pass for an
    unrelated reason;
  * the DBLP record regex is tested with key= in first and later attribute positions (mdate first);
  * the ORCID normalization is tested with the five agreed inputs (identical to core's Scala tests).
Exit code 0 when all pass.

Usage: python3 -B datasets/scripts/test_validate_manifest.py
"""
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path

sys.dont_write_bytecode = True
import yaml  # noqa: E402

DATASETS = Path(__file__).resolve().parent.parent
SCRIPTS = DATASETS / "scripts"
VALIDATOR = SCRIPTS / "validate_manifest.py"
sys.path.insert(0, str(SCRIPTS))
import fetch_samples  # noqa: E402
import validate_manifest  # noqa: E402


def run(root):
    p = subprocess.run([sys.executable, "-I", "-B", str(VALIDATOR), "--root", str(root)], capture_output=True, text=True)
    return p.returncode, p.stdout.strip()


def scratch(tmp, name):
    root = Path(tmp) / name
    root.mkdir()
    shutil.copytree(DATASETS / "samples", root / "samples")
    shutil.copytree(DATASETS / "schemas", root / "schemas")
    m = yaml.safe_load((DATASETS / "dataset-manifest.yaml").read_text(encoding="utf-8"))
    return root, m


def save(root, m):
    (root / "dataset-manifest.yaml").write_text(yaml.safe_dump(m, sort_keys=False), encoding="utf-8")


ORCID_CASES = [
    ("0000-0002-1825-0097", "0000-0002-1825-0097"),
    ("HTTPS://ORCID.ORG/0000-0002-1825-0097", "0000-0002-1825-0097"),
    ("http://www.orcid.org/0000-0002-1694-233x", "0000-0002-1694-233X"),
    ("  https://orcid.org/0000-0002-1825-0097 ", "0000-0002-1825-0097"),
    ("https://orcid.org/0000-0002-1825-009", None),
]


def main():
    failures = 0

    def check(label, ok, detail=""):
        nonlocal failures
        print("%s: %s %s" % ("ok  " if ok else "FAIL", label, detail))
        failures += not ok

    rc, out = run(DATASETS)
    check("real manifest", rc == 0, "rc=%d  %s" % (rc, out))

    with tempfile.TemporaryDirectory() as tmp:
        root, m = scratch(tmp, "control")
        save(root, m)
        rc, out = run(root)
        check("control: unmodified round-trip copy passes", rc == 0 and out.startswith("OK:"), "rc=%d %s" % (rc, out[:80]))

        cases = []  # (label, root, expected error text)
        root, m = scratch(tmp, "missing_field")
        del m["datasets"]["crossref"]["privacy_notes"]
        save(root, m)
        cases.append(("missing field (crossref.privacy_notes)", root, "crossref: missing or empty field 'privacy_notes'"))
        root, m = scratch(tmp, "checksum")
        save(root, m)
        with open(root / "samples" / "orcid" / "records_sample.jsonl", "a", encoding="utf-8") as f:
            f.write("{}\n")
        cases.append(("sample checksum mismatch (orcid sample edited)", root,
                      "sample samples/orcid/records_sample.jsonl: sha256 mismatch"))
        root, m = scratch(tmp, "cap")
        del m["datasets"]["openalex"]["caps"]["max_bytes"]
        save(root, m)
        cases.append(("missing cap (openalex.caps.max_bytes)", root,
                      "openalex.caps.max_bytes must be a positive integer (missing cap)"))
        root, m = scratch(tmp, "unlisted")
        save(root, m)
        (root / "samples" / "dblp" / "extra.xml").write_text("<dblp/>", encoding="utf-8")
        cases.append(("unlisted sample file", root, "sample file samples/dblp/extra.xml is not listed in the manifest"))
        root, m = scratch(tmp, "cited")
        m["datasets"]["dblp"]["license"]["cite"] = []
        save(root, m)
        cases.append(("CITED fact without citation (dblp.license)", root, "dblp.license: CITED needs a cite list"))
        root, m = scratch(tmp, "rawbucket")
        old_var = "SCHOLARCHAIN_" + "RAW" + "_BUCKET"
        m["datasets"]["dblp"]["s3_prefixes"][0] = "s3://${%s}/raw/dblp/x/" % old_var
        save(root, m)
        cases.append(("retired bucket variable in s3_prefixes (R-4)", root, "retired bucket variable"))
        root, m = scratch(tmp, "pacing")
        del m["sample_mode"]["min_seconds_between_requests_per_source"]
        save(root, m)
        cases.append(("missing pacing value (sample_mode.min_seconds_between_requests_per_source)", root,
                      "sample_mode.min_seconds_between_requests_per_source must be a positive number"))
        def real_dblp(m):
            return next(s for s in m["samples"] if s["source_dataset"] == "dblp" and s["synthetic"] is False)

        root, m = scratch(tmp, "keys")
        real_dblp(m)["record_keys"][0] = "reference/vision/WRONG"
        save(root, m)
        cases.append(("real DBLP sample: record_keys differ from the file", root,
                      "record_keys do not match the keys in the file, in order"))
        root, m = scratch(tmp, "types")
        real_dblp(m)["record_types"] = real_dblp(m)["record_types"][1:]
        save(root, m)
        cases.append(("real DBLP sample: record_types differ from the file", root, "record_types"))
        root, m = scratch(tmp, "nokeys")
        del real_dblp(m)["record_keys"]
        save(root, m)
        cases.append(("real DBLP sample: record_keys missing", root, "a real DBLP sample needs record_keys and record_types"))
        root, m = scratch(tmp, "dblpsha")
        m["datasets"]["dblp"]["checksums"]["value"]["dblp-2026-11-01.xml.gz"]["sha256"] = "UNVERIFIED"
        save(root, m)
        cases.append(("DBLP dump sha256 not a hex digest", root,
                      "dblp.checksums.dblp-2026-11-01.xml.gz.sha256 is not 64 lower-case hex digits"))
        root, m = scratch(tmp, "dtdmissing")
        del m["datasets"]["dblp"]["checksums"]["value"]["dblp-2023-06-28.dtd"]
        save(root, m)
        cases.append(("DBLP DTD checksum entry missing", root, "dblp.checksums.value lacks an entry for dblp-2023-06-28.dtd"))
        root, m = scratch(tmp, "truncated")
        save(root, m)
        p = root / "samples" / "dblp" / "dblp_real_sample.xml"
        p.write_bytes(p.read_bytes().replace(b"</dblp>\n", b""))
        cases.append(("real DBLP sample without the closing </dblp>", root, "does not end with </dblp>"))
        root, m = scratch(tmp, "tm_label")
        m["datasets"]["crossref"]["tier_main_snapshot"]["label"] = "crossref-api.tier-main.v2"
        save(root, m)
        cases.append(("tier-main label differs from the E4 label", root,
                      "crossref.tier_main_snapshot.label must be 'crossref-api.tier-main.v1'"))
        root, m = scratch(tmp, "tm_missing")
        del m["datasets"]["orcid"]["tier_main_snapshot"]
        save(root, m)
        cases.append(("tier_main_snapshot block missing", root, "orcid.tier_main_snapshot must be a mapping"))
        root, m = scratch(tmp, "tm_badsha")
        m["datasets"]["openalex"]["tier_main_snapshot"]["sha256"] = "abc"
        save(root, m)
        cases.append(("tier-main sha256 neither PENDING nor a digest", root,
                      "openalex.tier_main_snapshot.sha256 must be PENDING or a valid value"))
        root, m = scratch(tmp, "tm_filled")  # a filled-in block is accepted (checked below, not in `cases`)
        t = m["datasets"]["openalex"]["tier_main_snapshot"]
        t.update(retrieval_date="2026-11-13", record_count=70000, miss_count=5938, sha256="a" * 64)
        save(root, m)
        rc, out = run(root)
        check("tier-main block filled from a receipt passes", rc == 0 and out.startswith("OK:"), "rc=%d %s" % (rc, out[:80]))
        root, m = scratch(tmp, "tm_pending")
        save(root, m)
        rc, out = run(root)
        check("tier-main PENDING fields pass", rc == 0 and out.startswith("OK:"), "rc=%d %s" % (rc, out[:80]))
        for label, root, expected in cases:
            rc, out = run(root)
            check("broken: %s" % label, rc == 1 and expected in out,
                  "rc=%d expected-text-present=%s" % (rc, expected in out))

    # DBLP record regex: key= in any attribute position (finding 14).
    xml_cases = [
        ('<article key="a/b/C1" mdate="2020-01-01">', 1),
        ('<article mdate="2020-01-01" key="a/b/C2">', 1),
        ("<inproceedings mdate='2020-01-01' publtype='x' key='a/b/C3'>", 1),
        ('<www mdate="2020-01-01" key="homepages/x/Y">', 1),
        ('<data mdate="2026-10-30" key="data/13/WangB26a">', 1),
        ('<person key="homepages/x/Z" mdate="2020-01-01">', 1),
        ('<article mdate="2020-01-01">', 0),
        ('<article-x key="a">', 0),
        ('<article mdate="k key=1">', 0),
    ]
    for text, want in xml_cases:
        got = validate_manifest.count_records(Path("x.xml"), text)
        check("dblp record regex %s" % text, got == want, "got %d want %d" % (got, want))
    validate_manifest.errors.clear()

    # ORCID normalization: the five agreed inputs (decision P3-4).
    for raw, want in ORCID_CASES:
        got = fetch_samples.norm_orcid(raw)
        check("orcid %r" % raw, got == want, "got %r want %r" % (got, want))
    # Unicode whitespace is not trimmed and non-ASCII digits are rejected (ASCII-only rule).
    check("orcid unicode space is not trimmed", fetch_samples.norm_orcid(" 0000-0002-1825-0097") is None)
    check("orcid non-ASCII digits rejected", fetch_samples.norm_orcid("٠٠٠٠-0002-1825-0097") is None)
    # The prefix match is ASCII-only case-insensitive (decisions P3-15 N1, P3-16), like Scala's (?i).
    # Written as \u escapes: U+017F long s, U+0131 dotless i, U+0130 dotted capital I.
    for label, raw in [
        ("U+017F in http", "http\u017f://orcid.org/0000-0002-1825-0097"),
        ("U+0131 in orcid", "https://orc\u0131d.org/0000-0002-1825-0097"),
        ("U+0130 in orcid", "https://orc\u0130d.org/0000-0002-1825-0097"),
    ]:
        check("orcid prefix rejects %s" % label, fetch_samples.norm_orcid(raw) is None)

    print("RESULT:", "PASS" if failures == 0 else "FAIL (%d)" % failures)
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
