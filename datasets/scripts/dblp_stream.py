"""Shared streaming helpers for the DBLP scripts (make_dblp_subsets.py, count_dblp_venues.py,
extract_dblp_real_sample.py). Standard library only. Never writes anything itself.

The pinned release is fixed here, from the human download recorded in decision P3-19 and checked against the
DROPS pages (see datasets/dataset-manifest.yaml, datasets.dblp.checksums).

Record scanning rule (checked against the DBLP layout, DTD dblp-2023-06-28.dtd): a top-level record starts at
`<TYPE` followed by whitespace or `>`, where TYPE is one of the DTD's record elements, and ends at the first
following `</TYPE>`. It is NOT line oriented: the pinned dump sometimes puts the next record's start tag on the
same line as the previous closing tag (for example `</incollection><incollection mdate=... key=...>`), found in
phase 4 wave 0. Nested elements never use a record type name as their own name and `<` in text is escaped, so
the scan cannot end a record early. A record is yielded as the exact bytes from its start tag to its closing tag
(inclusive); the separator between records is not part of the record. Nothing is decoded, so ISO-8859-1 bytes
and DTD entities pass through intact.
"""
import bz2
import gzip
import hashlib
import html
import re
from pathlib import Path

PINNED_SNAPSHOT = "dblp.xml.2026-11-01"
PINNED_XML_GZ_NAME = "dblp-2026-11-01.xml.gz"
PINNED_XML_GZ_SHA256 = "0376ad019b216553faff0a14e1757b2d4c7a3b84c1beacf0511ef83695211b18"
PINNED_XML_GZ_BYTES = 1116142729
PINNED_DTD_SHA256 = "03ec35cb34a4227572a0e89da407b06b6e44a6cc23e19cabc3b49b702a5f897d"
PINNED_DTD_BYTES = 13134

# The DTD's full list of top-level record elements.
RECORD_TYPES = ("article", "inproceedings", "proceedings", "book", "incollection", "phdthesis", "mastersthesis",
                "www", "person", "data")
_START = re.compile(rb"<(" + b"|".join(t.encode() for t in RECORD_TYPES) + rb")[\s>]")
_KEY = re.compile(rb'\skey="([^"]*)"')
_YEAR = re.compile(rb"<year>([0-9]+)</year>")
_AUTHOR = re.compile(rb"<author(?:\s[^>]*)?>([^<]*)</author>")
_ORCID = re.compile(rb"orcid\.org/|<author\s[^>]*orcid=\"")


def sha256_file(path, chunk=1 << 22):
    h = hashlib.sha256()
    size = 0
    with open(path, "rb") as f:
        while True:
            b = f.read(chunk)
            if not b:
                break
            h.update(b)
            size += len(b)
    return h.hexdigest(), size


def open_binary(path):
    """Open `path` for streaming reads: .gz and .bz2 are decompressed in memory, anything else is read as is."""
    p = str(path)
    if p.endswith(".gz"):
        return gzip.open(p, "rb")
    if p.endswith(".bz2"):
        return bz2.open(p, "rb")
    return open(p, "rb")


def records(fobj):
    """Yield ('header', bytes) once (everything up to and including the <dblp ...> root start line), then
    (type, key, record_bytes) for each top-level record, in file order. Raises ValueError on a truncated record
    or a missing root element."""
    header = []
    rest = b""
    for line in fobj:
        if line.startswith(b"<dblp"):
            end = line.find(b">") + 1
            header.append(line[:end])
            rest = line[end:]
            if not rest.strip():
                header[-1] += rest  # keep the dump's own line ending
                rest = b""
            break
        header.append(line)
    else:
        raise ValueError("no <dblp> root element found")
    hdr = b"".join(header)
    if not hdr.endswith(b"\n"):
        hdr += b"\n"
    yield ("header", hdr)

    def lines():
        if rest:
            yield rest
        for ln in fobj:
            yield ln

    cur = None  # (type bytes, close tag, pieces)
    for line in lines():
        while True:
            if cur is None:
                m = _START.search(line)
                if not m:
                    break  # </dblp>, blank lines, whitespace between records
                t = m.group(1)
                cur = (t, b"</" + t + b">", [])
                line = line[m.start():]
            i = line.find(cur[1])
            if i < 0:
                cur[2].append(line)
                break
            end = i + len(cur[1])
            cur[2].append(line[:end])
            yield _make(cur[0], cur[2])
            cur = None
            line = line[end:]  # the dump may put the next record's start tag right after a closing tag
    if cur is not None:
        raise ValueError("truncated record at end of input (type %s)" % cur[0].decode())


def _make(t, pieces):
    rec = b"".join(pieces)
    tag = rec[:rec.find(b">")]
    m = _KEY.search(tag)
    return (t.decode(), m.group(1).decode("latin-1") if m else None, rec)


def year_of(rec):
    m = _YEAR.search(rec)
    return int(m.group(1)) if m else None


def authors_of(rec):
    """Raw author name bytes in order (entities not resolved, orcid attributes ignored)."""
    return _AUTHOR.findall(rec)


def decode_name(raw):
    """Decoded author name (str): bytes read as ISO-8859-1, then character references and entities resolved.
    dblp gives each person one unique name string (with a four-digit suffix when names collide), so exact equality
    of decoded names is dblp's identity rule (decision P4-4). An entity that html does not know stays as written,
    identically on both sides of a comparison."""
    return html.unescape(raw.decode("latin-1"))


def has_orcid(rec):
    """True when a record names an ORCID: an orcid.org URL (homepage records) or an orcid attribute on <author>."""
    return _ORCID.search(rec) is not None


def is_homepage(typ, key):
    """A person homepage record: element www with a key under homepages/ (other www records are not persons)."""
    return typ == "www" and bool(key) and key.startswith("homepages/")


def venue_of_key(key):
    """`conf/<x>/...` -> `conf/<x>`, `journals/<x>/...` -> `journals/<x>`; anything else -> None."""
    if not key:
        return None
    parts = key.split("/")
    if len(parts) >= 3 and parts[0] in ("conf", "journals"):
        return parts[0] + "/" + parts[1]
    return None


def pairs(n):
    return n * (n - 1) // 2


def require_pinned_input(path):
    """Refuse (SystemExit) unless `path` is the pinned dump: sha256 and size must match the constants above.
    Streams the raw file once; the file is not decompressed here and never modified."""
    digest, size = sha256_file(path)
    if digest != PINNED_XML_GZ_SHA256 or size != PINNED_XML_GZ_BYTES:
        raise SystemExit("REFUSED: %s is not the pinned DBLP dump (sha256 %s, %d bytes; expected %s, %d bytes)" % (
            path, digest, size, PINNED_XML_GZ_SHA256, PINNED_XML_GZ_BYTES))
    return digest


def default_dump_path(repo_root):
    return Path(repo_root) / "datasets" / "raw" / "dblp" / "2026-11-01" / PINNED_XML_GZ_NAME
