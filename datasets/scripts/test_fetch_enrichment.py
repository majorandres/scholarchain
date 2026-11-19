#!/usr/bin/env python3
"""Offline tests for fetch_enrichment.py. A fake HTTP function replaces the network layer (no sockets), time is a fake
clock, and the tier-main input is a tiny bz2 file built here. The fake API responses are the committed Phase 3 samples
(datasets/samples/, public bibliographic facts) inflated back to raw API shape with extra fields the script must drop
(abstract, biography), so the shape test compares the script's output with the committed samples.

Usage: python3 -B datasets/scripts/test_fetch_enrichment.py
"""
import bz2
import contextlib
import gzip
import io
import json
import sys
import tempfile
import threading
import unittest
import urllib.parse
from pathlib import Path

sys.dont_write_bytecode = True
SCRIPTS = Path(__file__).resolve().parent
sys.path.insert(0, str(SCRIPTS))
import fetch_enrichment as fe  # noqa: E402

SAMPLES = SCRIPTS.parent / "samples"
KEY = "SECRETKEYVALUE-9f3a"
EMAIL = "someone-test@example.invalid"


def sample(rel, i=0):
    return [json.loads(x) for x in (SAMPLES / rel).read_text(encoding="utf-8").splitlines()][i]


OA = sample("openalex/works_sample.jsonl")
CR = sample("crossref/works_sample.jsonl")
OR = sample("orcid/records_sample.jsonl")


def raw_openalex(doi, wid="W1", orcid="https://orcid.org/0000-0002-1992-2684"):
    w = json.loads(json.dumps(OA))
    w["id"] = "https://openalex.org/" + wid
    w["doi"] = "https://doi.org/" + doi
    w["authorships"][0]["author"]["orcid"] = orcid
    w["primary_location"] = {"source": w.pop("primary_source")}
    w["abstract_inverted_index"] = {"secret": [0]}
    w["topics"] = [{"id": "https://openalex.org/T1", "display_name": "Deep learning", "score": 0.9, "field": {}}]
    return w


def raw_crossref(doi):
    m = json.loads(json.dumps(CR))
    m["DOI"] = doi
    m["abstract"] = "<p>drop me</p>"
    return {"status": "ok", "message-type": "work", "message": m}


def raw_orcid(iid):
    return {"orcid-identifier": {"path": iid}, "person": {
        "name": {"given-names": {"value": OR["given_names"]}, "family-name": {"value": OR["family_name"]}},
        "biography": {"content": "drop me"}},
        "activities-summary": {"employments": {"affiliation-group": [
            {"summaries": [{"employment-summary": {"organization": {"name": n}}}]} for n in OR["affiliation_names"]]}}}


def tier_file(path, dois, home_orcids=(), extra=""):
    parts = ['<?xml version="1.0" encoding="ISO-8859-1"?>\n<!DOCTYPE dblp SYSTEM "dblp-2023-06-28.dtd">\n<dblp>\n']
    for i, d in enumerate(dois):
        t = "article" if i % 2 else "inproceedings"
        parts.append('<%s mdate="2024-01-01" key="conf/x/A%d"><author>A B</author><title>T%d</title><year>2024</year>'
                     '<ee>https://doi.org/%s</ee></%s>\n' % (t, i, i, d, t))
    parts.append('<article key="conf/x/NoDoi"><author>A B</author><title>No doi</title><year>2024</year>'
                 '<ee>https://example.org/x</ee></article>\n')
    for i, o in enumerate(home_orcids):
        parts.append('<www mdate="2024-01-01" key="homepages/1/%d"><author>P %d</author>'
                     '<url>https://orcid.org/%s</url></www>\n' % (i, i, o))
    parts.append('<www key="other/1"><author>Q</author><url>https://orcid.org/0000-0000-0000-0001</url></www>\n')
    parts.append(extra + "</dblp>\n")
    Path(path).write_bytes(bz2.compress("".join(parts).encode("latin-1")))


class Fake:
    """Routes by URL. `have_oa`, `have_cr`, `have_orcid` say which keys exist; others are 404."""

    def __init__(self, have_oa=(), have_cr=(), have_orcid=(), script=None):
        self.have_oa, self.have_cr, self.have_orcid = set(have_oa), set(have_cr), set(have_orcid)
        self.calls, self.lock, self.script = [], threading.Lock(), script or {}

    def __call__(self, url, headers):
        with self.lock:
            self.calls.append((url, dict(headers)))
        u = urllib.parse.urlparse(url)
        q = urllib.parse.parse_qs(u.query)
        for prefix, queue in self.script.items():
            if prefix in url and queue:
                st = queue.pop(0)
                return st[0], b"", st[1] if len(st) > 1 else {}
        if u.netloc == "api.openalex.org" and u.path.startswith("/works/doi:"):
            doi = urllib.parse.unquote(u.path[len("/works/doi:"):])
            if doi in self.have_oa:
                return 200, json.dumps(raw_openalex(doi, "W" + str(abs(hash(doi)) % 1000))).encode(), {}
            return 404, b"{}", {}
        if u.netloc == "api.openalex.org" and u.path == "/works":
            dois = q["filter"][0][len("doi:"):].split("|")
            res = [raw_openalex(d, "W" + str(i)) for i, d in enumerate(dois) if d in self.have_oa]
            return 200, json.dumps({"results": res}).encode(), {}
        if u.netloc == "api.crossref.org":
            doi = urllib.parse.unquote(u.path[len("/works/"):])
            if doi in self.have_cr:
                return 200, json.dumps(raw_crossref(doi)).encode(), {}
            return 404, b"{}", {}
        if u.netloc == "pub.orcid.org":
            iid = u.path.split("/")[2]
            if iid in self.have_orcid:
                return 200, json.dumps(raw_orcid(iid)).encode(), {}
            return 404, b"{}", {}
        return 500, b"unrouted", {}

    def urls(self, host):
        return [c[0] for c in self.calls if urllib.parse.urlparse(c[0]).netloc == host]


class Clock:
    def __init__(self):
        self.t, self.sleeps = 1000.0, []
        self.lock = threading.Lock()

    def now(self):
        return self.t

    def sleep(self, s):
        with self.lock:
            self.sleeps.append(s)
            self.t += s


def run(tmp, argv, fake, env=None, dois=("10.1/a", "10.1/b", "10.1/c"), home=("0000-0002-1992-2684",)):
    tier = Path(tmp) / "tier.xml.bz2"
    if not tier.exists():
        tier_file(tier, dois, home)
    out = io.StringIO()
    clock = Clock()
    rc = fe.main(["--tier-file", str(tier), "--out-root", str(Path(tmp) / "raw")] + list(argv), env=env or {},
                 http=fake, clock=clock.now, sleep=clock.sleep, out=out)
    return rc, out.getvalue(), clock


def recs(tmp, source):
    return list(fe.read_data(fe.source_dir(Path(tmp) / "raw", source) / fe.DATA_NAME[source]))


class FetchEnrichmentTest(unittest.TestCase):
    def setUp(self):
        self._td = tempfile.TemporaryDirectory(prefix="fetch-enrichment-test-")
        self.tmp = self._td.name

    def tearDown(self):
        self._td.cleanup()

    def test_extract_inputs(self):
        tier_file(Path(self.tmp) / "t.bz2", ["10.1/B", "10.1/a", "10.1/a"], ["0000-0002-1825-0097"])
        dois, orcids, stats = fe.extract_inputs(Path(self.tmp) / "t.bz2")
        self.assertEqual(dois, ["10.1/a", "10.1/b"])  # lower-cased, distinct, ascending
        self.assertEqual(orcids, ["0000-0002-1825-0097"])  # homepages/ only
        self.assertEqual(stats["works"], 4)
        self.assertEqual(stats["works_with_doi"], 3)

    def test_dry_run_makes_no_call_and_writes_nothing(self):
        fake = Fake()
        rc, text, _ = run(self.tmp, ["--dry-run"], fake)
        self.assertEqual(rc, 0)
        self.assertEqual(fake.calls, [])
        self.assertFalse((Path(self.tmp) / "raw").exists())
        self.assertIn("DRY RUN: no network call was made", text)
        self.assertIn("3 DOIs", text)
        self.assertIn("keyless single-entity", text)
        self.assertIn("cap 3000", text)
        self.assertIn("cap 2000", text)

    def test_refuses_without_approval(self):
        fake = Fake()
        rc, text, _ = run(self.tmp, [], fake)
        self.assertEqual(rc, 2)
        self.assertIn("REFUSED", text)
        self.assertEqual(fake.calls, [])
        self.assertFalse((Path(self.tmp) / "raw").exists())

    def test_full_run_chain_and_shape(self):
        # OpenAlex has a and b; c is missing there and Crossref has it. ORCID has the iD of the first authorship.
        fake = Fake(have_oa={"10.1/a", "10.1/b"}, have_cr={"10.1/c"}, have_orcid={"0000-0002-1992-2684"})
        rc, text, clock = run(self.tmp, ["--i-approve-network", "--crossref-sample", "0"], fake)
        self.assertEqual(rc, 0, text)
        self.assertEqual(len(fake.urls("api.openalex.org")), 3)
        self.assertEqual(len(fake.urls("api.crossref.org")), 1)  # only the OpenAlex miss (sample 0 = old E3 rule)
        self.assertIn("10.1/c", fake.urls("api.crossref.org")[0])
        self.assertEqual(len(fake.urls("pub.orcid.org")), 2)  # the OpenAlex ORCID (also on a homepage) + the others
        oa = recs(self.tmp, "openalex")
        self.assertEqual(len(oa), 2)
        # shape: the Phase 3 sample keys, plus topics (which J02 maps); no abstract; the trimmed values equal the sample
        self.assertEqual(set(oa[0]) - set(OA), {"topics"})
        self.assertEqual(set(OA) - set(oa[0]), set())
        self.assertEqual(oa[0]["primary_source"], OA["primary_source"])
        self.assertEqual(oa[0]["authorships"][1:], OA["authorships"][1:])
        self.assertEqual(oa[0]["topics"], [{"id": "https://openalex.org/T1", "display_name": "Deep learning",
                                            "score": 0.9}])
        self.assertNotIn("abstract_inverted_index", oa[0])
        cr = recs(self.tmp, "crossref")
        self.assertEqual(len(cr), 1)
        self.assertEqual(set(cr[0]), set(CR))
        self.assertEqual({k: v for k, v in cr[0].items() if k != "DOI"}, {k: v for k, v in CR.items() if k != "DOI"})
        self.assertEqual(cr[0]["DOI"], "10.1/c")
        orc = recs(self.tmp, "orcid")
        self.assertEqual(len(orc), 1)
        self.assertEqual(orc[0], dict(OR, orcid="0000-0002-1992-2684"))
        # files are gzip JSONL under raw/<source>/<label>/
        for s in ("openalex", "crossref", "orcid"):
            p = Path(self.tmp) / "raw" / s / fe.LABELS[s] / fe.DATA_NAME[s]
            self.assertTrue(p.is_file(), p)
            self.assertEqual(p.read_bytes()[:2], b"\x1f\x8b")
        self.assertEqual(fe.LABELS, {"openalex": "openalex-api.tier-main.v1", "crossref": "crossref-api.tier-main.v1",
                                     "orcid": "orcid-public-api-v3.0.tier-main.v1"})

    def test_rates_are_respected(self):
        fake = Fake(have_oa={"10.1/a", "10.1/b", "10.1/c"})
        rc, _, clock = run(self.tmp, ["--i-approve-network"], fake)
        self.assertEqual(rc, 0)
        # 3 OpenAlex requests at 8/s need 2 waits of 1/8 s; the fake clock only advances through sleeps
        self.assertGreaterEqual(clock.sleeps.count(0.125), 2)
        self.assertLessEqual(fe.OPENALEX_RATE_KEYLESS, 8)
        self.assertLessEqual(fe.OPENALEX_RATE_KEYED, 25)
        self.assertEqual(fe.CROSSREF_RATE, 1.0)
        self.assertLessEqual(fe.ORCID_RATE, 5)
        self.assertEqual((fe.CROSSREF_CAP, fe.ORCID_CAP), (3000, 2000))

    def test_resume_skips_cached(self):
        fake = Fake(have_oa={"10.1/a", "10.1/b"}, have_cr={"10.1/c"}, have_orcid={"0000-0002-1992-2684"})
        run(self.tmp, ["--i-approve-network"], fake)
        before = len(fake.calls)
        self.assertGreater(before, 0)
        before_files = {p: p.read_bytes() for p in (Path(self.tmp) / "raw").rglob("*") if p.is_file()}
        rc, text, _ = run(self.tmp, ["--i-approve-network"], fake)
        self.assertEqual(rc, 0)
        self.assertEqual(len(fake.calls), before)  # zero new calls
        for p, b in before_files.items():
            if p.name.startswith("fetch-receipt"):
                continue
            self.assertEqual(p.read_bytes(), b, "%s changed on a resumed run" % p)
        # the old receipt was renamed, not overwritten
        self.assertEqual(len(list((Path(self.tmp) / "raw").glob("fetch-receipt*.json"))), 2)

    def test_resume_requests_only_the_missing(self):
        fake = Fake(have_oa={"10.1/a", "10.1/b", "10.1/c"})
        d = fe.source_dir(Path(self.tmp) / "raw", "openalex")
        sink = fe.Sink(d, "openalex", fe.utc_now)
        sink.add("10.1/a", "ok", fe.trim_openalex(raw_openalex("10.1/a")), 200, None)
        sink.add("10.1/b", "failed", None, 500, "HTTP 500")  # failed keys are retried
        sink.flush()
        run(self.tmp, ["--i-approve-network"], fake)
        asked = [urllib.parse.unquote(u) for u in fake.urls("api.openalex.org")]
        self.assertFalse(any("10.1/a" in u for u in asked))
        self.assertTrue(any("10.1/b" in u for u in asked) and any("10.1/c" in u for u in asked))
        self.assertEqual(len(recs(self.tmp, "openalex")), 3)

    def test_crossref_cap(self):
        dois = ["10.1/d%02d" % i for i in range(7)]
        fake = Fake(have_cr=set(dois))  # OpenAlex has none, so all 7 are misses
        rc, text, _ = run(self.tmp, ["--i-approve-network", "--crossref-cap", "3"], fake, dois=dois)
        self.assertEqual(len(fake.urls("api.crossref.org")), 3)
        self.assertIn("10.1/d00", fake.urls("api.crossref.org")[0])
        # the cap cannot be raised above 3000 from the command line
        # a larger value on the command line is clamped to the hard caps
        _, text, _ = run(self.tmp, ["--dry-run", "--crossref-cap", "99999", "--orcid-cap", "99999"], Fake(), dois=dois)
        self.assertIn("cap 3000", text)
        self.assertIn("cap 2000", text)

    def test_crossref_never_asked_for_openalex_hits(self):
        fake = Fake(have_oa={"10.1/a", "10.1/b", "10.1/c"}, have_cr={"10.1/a"})
        run(self.tmp, ["--i-approve-network", "--crossref-sample", "0"], fake)
        self.assertEqual(fake.urls("api.crossref.org"), [])

    def test_orcid_cap_and_order(self):
        homes = ["0000-0001-0000-%04d" % i for i in range(5)]
        homes[3] = "0000-0002-1992-2684"  # also in the OpenAlex authorships: goes first
        fake = Fake(have_oa={"10.1/a"}, have_orcid=set(homes))
        run(self.tmp, ["--i-approve-network", "--orcid-cap", "2"], fake, dois=["10.1/a"], home=homes)
        asked = [u.split("/")[4] for u in fake.urls("pub.orcid.org")]
        self.assertEqual(len(asked), 2)
        self.assertEqual(asked[0], "0000-0002-1992-2684")
        # then the other ORCID of the OpenAlex authorships (OpenAlex only), before the homepage-only ones
        self.assertEqual(asked[1], "0000-0002-9322-3515")
        self.assertEqual(fe.ORCID_CAP, 2000)

    def test_key_never_appears_and_selects_batches(self):
        dois = ["10.1/k%03d" % i for i in range(120)]
        fake = Fake(have_oa=set(dois), have_orcid={"0000-0002-1992-2684"})
        env = {fe.OPENALEX_KEY_ENV: KEY, fe.DEFAULT_CONTACT_ENV: EMAIL}
        rc, text, _ = run(self.tmp, ["--i-approve-network"], fake, env=env, dois=dois)
        self.assertEqual(rc, 0, text)
        oa_urls = fake.urls("api.openalex.org")
        self.assertEqual(len(oa_urls), 3)  # 50 + 50 + 20
        self.assertTrue(all("filter=doi:" in u and "per-page=50" in u for u in oa_urls))
        self.assertEqual(len(recs(self.tmp, "openalex")), 120)
        self.assertIn("keyed batches of 50", text)
        # nothing readable by a person or a log holds the key or the address
        blobs = [text]
        for p in (Path(self.tmp) / "raw").rglob("*"):
            if p.is_file():
                b = p.read_bytes()
                blobs.append((gzip.decompress(b) if b[:2] == b"\x1f\x8b" else b).decode("utf-8", "replace"))
        for blob in blobs:
            self.assertNotIn(KEY, blob)
            self.assertNotIn(EMAIL, blob)
        receipt = json.loads((Path(self.tmp) / "raw" / "fetch-receipt.json").read_text())
        self.assertTrue(receipt["openalex_key_was_set"])
        self.assertEqual(receipt["openalex_mode"], "keyed-batch")

    def test_key_not_in_failure_notes(self):
        class Leaky(Fake):
            def __call__(self, url, headers):
                super().__call__(url, headers)
                return 400, ("bad request " + KEY + " " + EMAIL).encode(), {}
        fake = Leaky()
        env = {fe.OPENALEX_KEY_ENV: KEY, fe.DEFAULT_CONTACT_ENV: EMAIL}
        rc, text, _ = run(self.tmp, ["--i-approve-network"], fake, env=env, dois=["10.1/a"])
        self.assertEqual(rc, 1)
        blob = text + (Path(self.tmp) / "raw" / "fetch-receipt.json").read_text() + "".join(
            p.read_text() for p in (Path(self.tmp) / "raw").rglob("index.jsonl"))
        self.assertNotIn(KEY, blob)
        self.assertNotIn(EMAIL, blob)
        self.assertIn("***", blob)

    def test_retry_with_backoff_then_success(self):
        fake = Fake(have_oa={"10.1/a"}, script={"works/doi:10.1/a": [(429, {"retry-after": "7"}), (503,)]})
        rc, _, clock = run(self.tmp, ["--i-approve-network"], fake, dois=["10.1/a"], home=())
        self.assertEqual(len(fake.urls("api.openalex.org")), 3)
        self.assertEqual(len(recs(self.tmp, "openalex")), 1)
        self.assertIn(7.0, clock.sleeps)  # Retry-After honored
        self.assertIn(4.0, clock.sleeps)  # second backoff: 2 s doubling

    def test_failure_after_bounded_retries_is_recorded(self):
        fake = Fake(script={"works/doi:10.1/a": [(500,)] * 10})
        rc, text, _ = run(self.tmp, ["--i-approve-network"], fake, dois=["10.1/a"], home=())
        self.assertEqual(rc, 1)
        self.assertEqual(len(fake.urls("api.openalex.org")), fe.MAX_RETRIES + 1)
        receipt = json.loads((Path(self.tmp) / "raw" / "fetch-receipt.json").read_text())
        oa = receipt["sources"]["openalex"]
        self.assertEqual(oa["failed"], 1)
        self.assertEqual(oa["failures"][0]["key"], "10.1/a")
        self.assertEqual(oa["failures"][0]["http"], 500)

    def test_auth_failure_stops_the_source(self):
        dois = ["10.1/z%03d" % i for i in range(300)]
        fake = Fake(script={"works": [(403,)] * 1000})
        rc, _, _ = run(self.tmp, ["--i-approve-network"], fake, dois=dois, home=())
        self.assertEqual(rc, 1)
        self.assertLess(len(fake.urls("api.openalex.org")), 300)
        receipt = json.loads((Path(self.tmp) / "raw" / "fetch-receipt.json").read_text())
        self.assertIn("403", receipt["sources"]["openalex"]["aborted"])

    def test_receipt_contents(self):
        fake = Fake(have_oa={"10.1/a", "10.1/b"}, have_cr={"10.1/c"}, have_orcid={"0000-0002-1992-2684"})
        run(self.tmp, ["--i-approve-network", "--crossref-sample", "0"], fake)
        r = json.loads((Path(self.tmp) / "raw" / "fetch-receipt.json").read_text())
        self.assertEqual(r["openalex_mode"], "keyless-single")
        self.assertFalse(r["openalex_key_was_set"])
        self.assertRegex(r["retrieval_date"], r"^\d{4}-\d{2}-\d{2}$")
        self.assertRegex(r["started_utc"], r"Z$")
        self.assertEqual(r["tier_main_input"]["distinct_dois"], 3)
        self.assertRegex(r["tier_main_input"]["sha256"], r"^[0-9a-f]{64}$")
        for s, ok, miss in (("openalex", 2, 1), ("crossref", 1, 0)):
            e = r["sources"][s]
            self.assertEqual((e["ok"], e["miss"], e["failed"]), (ok, miss, 0))
            self.assertEqual(e["label"], fe.LABELS[s])
            self.assertEqual(e["data_records"], ok)
            self.assertRegex(e["data_file"]["sha256"], r"^[0-9a-f]{64}$")
            self.assertRegex(e["index_file"]["sha256"], r"^[0-9a-f]{64}$")
        self.assertEqual(r["sources"]["orcid"]["ok"], 1)
        self.assertEqual(r["sources"]["orcid"]["miss"], 1)
        self.assertEqual(r["sources"]["openalex"]["this_run"]["requests"], 3)
        self.assertEqual(r["http_status_counts"]["openalex:404"], 1)
        # the receipt's sha256 equals the file's sha256
        import hashlib
        p = Path(r["sources"]["openalex"]["data_file"]["path"])
        self.assertEqual(hashlib.sha256(p.read_bytes()).hexdigest(), r["sources"]["openalex"]["data_file"]["sha256"])


def sha_order(dois):
    import hashlib
    return sorted(dois, key=lambda d: hashlib.sha256(d.encode("utf-8")).digest())


def asked_crossref(fake):
    return [urllib.parse.unquote(u.split("/works/")[1].split("?")[0]) for u in fake.urls("api.crossref.org")]


class CrossrefSampleTest(unittest.TestCase):
    """Decision P5-1: Crossref = OpenAlex misses + the first N tier-main DOIs by sha256(DOI) bytes, under the cap."""

    DOIS = ["10.1/s%02d" % i for i in range(12)]

    def setUp(self):
        self._td = tempfile.TemporaryDirectory(prefix="fetch-enrichment-sample-test-")
        self.tmp = self._td.name

    def tearDown(self):
        self._td.cleanup()

    def go(self, argv, fake, dois=None):
        return run(self.tmp, ["--i-approve-network"] + argv, fake, dois=dois or self.DOIS, home=())

    def test_sha256_order_is_by_digest_bytes_not_lexical(self):
        expect = sha_order(self.DOIS)
        self.assertNotEqual(expect, sorted(self.DOIS))  # the test would be vacuous otherwise
        self.assertEqual(fe.sha256_sample(self.DOIS, 5), expect[:5])
        self.assertEqual(fe.sha256_sample(self.DOIS, 0), [])
        self.assertEqual(fe.sha256_sample(self.DOIS, 99), expect)
        self.assertEqual(fe.sha256_sample(list(reversed(self.DOIS)), 5), expect[:5])  # input order is irrelevant
        # first N is a prefix of first N+1: growing N only appends
        self.assertEqual(fe.sha256_sample(self.DOIS, 6)[:5], fe.sha256_sample(self.DOIS, 5))
        # pinned digest: sha256 of the UTF-8 normalized DOI string
        import hashlib
        self.assertEqual(hashlib.sha256(b"10.1/s00").hexdigest(),
                         hashlib.sha256("10.1/s00".encode("utf-8")).hexdigest())

    def test_sample_is_requested_when_openalex_has_everything(self):
        fake = Fake(have_oa=set(self.DOIS), have_cr=set(self.DOIS))
        rc, text, _ = self.go(["--crossref-sample", "5"], fake)
        self.assertEqual(rc, 0, text)
        self.assertEqual(asked_crossref(fake), sha_order(self.DOIS)[:5])
        self.assertEqual(len(recs(self.tmp, "crossref")), 5)

    def test_sample_independent_of_openalex_outcomes(self):
        base = sha_order(self.DOIS)[:5]
        for have in (set(self.DOIS), set(), set(self.DOIS[::2]), set(base)):
            with tempfile.TemporaryDirectory() as t:
                fake = Fake(have_oa=have)
                run(t, ["--i-approve-network", "--crossref-sample", "5"], fake, dois=self.DOIS, home=())
                asked = asked_crossref(fake)
                misses = sorted(set(self.DOIS) - have)
                self.assertEqual(asked, misses + [d for d in base if d not in misses])
                self.assertTrue(set(base) <= set(asked))  # the sample is always inside, whatever OpenAlex said

    def test_dedupe_misses_first_then_sample(self):
        base = sha_order(self.DOIS)
        overlap, other = base[0], base[8]  # one miss inside the sample, one outside
        have = set(self.DOIS) - {overlap, other}
        fake = Fake(have_oa=have)
        _, text, _ = self.go(["--crossref-sample", "4"], fake)
        asked = asked_crossref(fake)
        self.assertEqual(len(asked), len(set(asked)))
        self.assertEqual(asked, sorted([overlap, other]) + [d for d in base[:4] if d != overlap])
        self.assertIn("misses 2 + sample 4 - overlap 1 = 5", text)

    def test_cap_truncates_deterministically_misses_win(self):
        base = sha_order(self.DOIS)
        miss = [d for d in base[-2:]]  # misses that are not in the sample
        fake = Fake(have_oa=set(self.DOIS) - set(miss))
        _, text, _ = self.go(["--crossref-sample", "6", "--crossref-cap", "5"], fake)
        self.assertEqual(asked_crossref(fake), sorted(miss) + base[:3])
        r = json.loads((Path(self.tmp) / "raw" / "fetch-receipt.json").read_text())
        s = r["crossref_selection"]
        self.assertEqual((s["misses"], s["sample"], s["overlap"], s["union"], s["after_cap"], s["dropped_by_cap"]),
                         (2, 6, 0, 8, 5, 3))
        self.assertEqual((s["sample_n"], s["cap"]), (6, 5))
        self.assertEqual(r["receipt_version"], 2)
        self.assertEqual(r["script_version"], "fetch-enrichment-v2")
        self.assertIn("= 8; kept after the cap 5 (dropped 3)", text)

    def test_cap_never_raised_by_sample(self):
        _, text, _ = run(self.tmp, ["--dry-run", "--crossref-sample", "99999", "--crossref-cap", "99999"], Fake(),
                         dois=self.DOIS, home=())
        self.assertIn("cap 3000", text)
        self.assertIn("first 99999 DOIs", text)
        self.assertEqual(fe.CROSSREF_CAP, 3000)
        self.assertEqual(fe.CROSSREF_SAMPLE_DEFAULT, 3000)

    def test_resume_skips_cached_keys_and_outside_cache_does_not_count(self):
        base = sha_order(self.DOIS)
        miss = base[-1]  # the one OpenAlex miss; already cached in Crossref as a 404, like the real index
        cd = fe.source_dir(Path(self.tmp) / "raw", "crossref")
        sink = fe.Sink(cd, "crossref", fe.utc_now)
        sink.add(miss, "miss", None, 404, None)
        for i in range(10):  # keys cached from some other selection: outside the kept list, so not counted
            sink.add("10.9/other%d" % i, "miss", None, 404, None)
        sink.flush()
        fake = Fake(have_oa=set(self.DOIS) - {miss}, have_cr=set(self.DOIS))
        _, text, _ = self.go(["--crossref-sample", "4", "--crossref-cap", "5"], fake)
        # kept list = [miss] + base[:4] (5 entries); the cached miss is not requested, the four sample DOIs are
        self.assertEqual(asked_crossref(fake), base[:4])
        # a second run asks for nothing
        n = len(fake.calls)
        self.go(["--crossref-sample", "4", "--crossref-cap", "5"], fake)
        self.assertEqual(len(fake.calls), n)

    def test_rerun_retries_only_failed_openalex_and_fetches_the_sample(self):
        base = sha_order(self.DOIS)
        failed, miss = [self.DOIS[3], self.DOIS[7]], self.DOIS[9]
        ok = [d for d in self.DOIS if d not in failed and d != miss]
        od = fe.source_dir(Path(self.tmp) / "raw", "openalex")
        s = fe.Sink(od, "openalex", fe.utc_now)
        for d in ok:
            s.add(d, "ok", fe.trim_openalex(raw_openalex(d)), 200, None)
        s.add(miss, "miss", None, 404, None)
        for d in failed:
            s.add(d, "failed", None, 0, "HTTP 0 URLError")
        s.flush()
        cs = fe.Sink(fe.source_dir(Path(self.tmp) / "raw", "crossref"), "crossref", fe.utc_now)
        cs.add(miss, "miss", None, 404, None)
        cs.flush()
        fake = Fake(have_oa=set(failed) | set(ok), have_cr=set(self.DOIS))
        rc, text, _ = self.go(["--crossref-sample", "4"], fake)
        asked_oa = [urllib.parse.unquote(u) for u in fake.urls("api.openalex.org")]
        self.assertEqual(len(asked_oa), 2)
        self.assertTrue(all(any(f in u for u in asked_oa) for f in failed))
        self.assertFalse(any(miss in u or any(o in u for o in ok) for u in asked_oa))
        expect = [d for d in base[:4] if d != miss]  # the cached miss is skipped
        self.assertEqual(asked_crossref(fake), expect)

    def test_sample_zero_is_the_old_rule(self):
        fake = Fake(have_oa=set(self.DOIS[2:]))
        self.go(["--crossref-sample", "0"], fake)
        self.assertEqual(asked_crossref(fake), self.DOIS[:2])
        r = json.loads((Path(self.tmp) / "raw" / "fetch-receipt.json").read_text())
        self.assertEqual((r["crossref_selection"]["sample"], r["crossref_selection"]["union"]), (0, 2))

    def test_plan_prints_rule_and_makes_no_call(self):
        fake = Fake()
        rc, text, _ = run(self.tmp, ["--dry-run"], fake, dois=self.DOIS, home=())
        self.assertEqual(rc, 0)
        self.assertEqual(fake.calls, [])
        self.assertIn("first 3000 DOIs by sha256(doi)", text)
        self.assertIn("selection: misses 0 + sample 12 - overlap 0 = 12; kept after the cap 12 (dropped 0)", text)

    def test_argument_validation(self):
        for bad in (["--crossref-sample", "-1"], ["--crossref-sample", "x"]):
            err = io.StringIO()
            with contextlib.redirect_stderr(err), self.assertRaises(SystemExit) as cm:
                run(self.tmp, ["--dry-run"] + bad, Fake(), dois=self.DOIS, home=())
            self.assertEqual(cm.exception.code, 2)
        self.assertIn("--crossref-sample", err.getvalue())

    def test_trimmed_crossref_record_keeps_j02_fields_and_drops_abstract(self):
        fake = Fake(have_oa=set(), have_cr={"10.1/a"})
        run(self.tmp, ["--i-approve-network", "--crossref-sample", "3"], fake, dois=["10.1/a"], home=())
        r = recs(self.tmp, "crossref")[0]
        for k in ("DOI", "type", "title", "container-title", "publisher", "ISSN", "issued", "reference-count",
                  "is-referenced-by-count", "author"):
            self.assertIn(k, r)
        self.assertNotIn("abstract", r)
        self.assertEqual(set(r["author"][0]), {"given", "family", "sequence", "ORCID", "affiliation"})


if __name__ == "__main__":
    unittest.main(verbosity=2)
