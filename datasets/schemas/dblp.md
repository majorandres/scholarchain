# DBLP schema notes

## Schema version

- Upstream version: DTD `dblp-2023-06-28.dtd`, MD5 `96e4283e71886dec2173718957293648`. Source:
  `datasets/dataset-manifest.yaml` (`datasets.dblp`, checksums block: the `dblp-2023-06-28.dtd` entry and its `md5`,
  with `md5_source` stating the value is cited through the human's check, decision P3-19, and not recomputed by
  dataset-engineer). The same manifest records that the dump's DOCTYPE names this DTD.
- Notes version: `dblp-schema-notes@1`. Rule: any change to the fields the pipeline reads bumps this version.

Dataset `dblp`, snapshot `dblp.xml.2026-11-01`. Manifest entry: `datasets.dblp`.

Status (phase 4, wave 0): these notes are read from the pinned DTD `dblp-2023-06-28.dtd` (obtained, sha256 in the
manifest), from 25 real records in `samples/dblp/dblp_real_sample.xml`, and from counts measured over the whole pinned
dump (13,073,341 records, `count_dblp_venues.py`). The synthetic sample (`samples/dblp/dblp_synthetic_sample.xml`)
stays for edge cases the real dump does not contain.

## Structure

- File: `dblp-2026-11-01.xml.gz`. XML declaration `<?xml version="1.0" encoding="ISO-8859-1"?>`, then
  `<!DOCTYPE dblp SYSTEM "dblp-2023-06-28.dtd">`, then `<dblp>`. Characters outside Latin-1 are DTD entities. The pinned
  dump holds no byte above 0x7F (MEASURED); everything non-ASCII is an entity (`&uuml;`) or a numeric reference.
- The DTD's root allows ten record elements: `article`, `inproceedings`, `proceedings`, `book`, `incollection`,
  `phdthesis`, `mastersthesis`, `www`, `person`, `data`. Counts in the pinned dump: article 4,500,269; www 4,230,393;
  inproceedings 3,994,940; phdthesis 158,401; incollection 71,247; proceedings 65,785; data 30,631; book 21,648;
  mastersthesis 27; person 0.
- Record layout: attributes `key` (record key, the DBLP identifier), `mdate` (last modified; in the real dump it comes
  BEFORE `key`), and optionally `publtype`, `cdate`. Children (the DTD's `field` list): `author`, `editor`, `title`,
  `booktitle`, `pages`, `year`, `address`, `journal`, `volume`, `number`, `month`, `url`, `ee`, `cdrom`, `cite`,
  `publisher`, `note`, `crossref`, `isbn`, `series`, `school`, `chapter`, `publnr`, `stream`, `rel`.
- `author` and `editor` may carry `orcid`, `aux`, `bibtex`, `label`, `type`. `orcid` is common in the real dump:
  4,051,478 of 13,073,341 records have at least one (article 2,390,253; inproceedings 1,605,628; data 23,039), but never
  on `www` records. A `www` homepage record lists the person's name variants as `author` elements and may give an
  `orcid.org` link as a `url` (254,738 of 4,230,393 `www` records).
- A `www` homepage record that carries a `publtype` attribute (`disambiguation`, `group`, `noshow`) is not a person
  (P4-24). `disambiguation` pages list colliding names, `group` pages describe a group. Real examples in the sample:
  `homepages/27/0` (disambiguation) and `homepages/439/8834` (group). A whole-dump scan on 2026-11-12 found 35,695
  disambiguation, 561 group and 104 noshow `www` records with a `homepages/` key.
- `data` records (software and datasets, Zenodo and similar) carry `stream` and `rel` children.

## Reader hazards found in the real dump

| Hazard | Evidence |
|---|---|
| NOT one record per line: a closing tag may be followed by the next record's start tag on the same line (`</incollection><incollection mdate=... key=...>`). A line-based reader silently loses records. | first venue-count pass (line based) lost records and was discarded; `dblp_stream.py` scans tags, not lines; `test_make_dblp_subsets.py` has a glued-records case |
| `mdate` before `key`; `key` is not the first attribute | every record of the real sample |
| DTD entities for every non-ASCII character (`&eacute;`, `&szlig;`, `&uuml;`, `&ccedil;`) and for `&quot;`, `&amp;` | real sample: `series/sci/GayB13`, `ms/Klaas2007`, `data/13/WangB26a` |
| Inline markup in a title (`<i>`, `<sub>`, `<sup>`) | `reference/crypt/Kaliski11w` |
| Missing optional fields: no author, year, pages or ee | `dblpnote/neverpublished`, `journals/cai/Nissan98`, `conf/dac/GordonO64` |
| Record type does not follow the key prefix: an `article` with key `conf/rlc/...` | `conf/rlc/0001S024` |
| Disambiguated names `Name 0001`: dblp person disambiguation, not an identifier; also inside `www` name variants | `conf/dac/JiangLZWGWYLWHL25`, `homepages/52/2402-2` |
| Several `ee` links, only one a DOI | `conf/dac/RoquetSRTSK24` |
| Records without a year: 4,230,376 of the 4,230,393 `www`, 2,905 `data`, 3 `article` (MEASURED) | `dump_facts.json` |
| Large teams: up to 450 authors in the venue sets measured | `datasets/subsets/venue-proposal.md` |

No title with a newline in its leading text, no `person` record and no non-ASCII byte exists in the pinned dump (MEASURED
over all records). The synthetic sample keeps a multiline title, numeric character references and entities that the pinned DTD declares (`&times;`, decision P4-14; `&mdash;` is not declared there), so
the parser tests can still cover them.

## Parser edge cases in the synthetic sample (hand written, not real)

| Case | Where in the sample |
|---|---|
| DOCTYPE with external DTD | file header |
| Character entities `&eacute; &uuml; &iuml; &times; &amp;` (all declared by the pinned DTD) | `GarciaB20` |
| Numeric references `&#xED;`, `&#x5F20;&#x4F1F;` (outside ISO-8859-1) | `GarciaB20` |
| Multiline title | `ChenG16` |
| Inline markup in a title (`<i>`) | `GroverL16` |
| Missing optional fields (no volume, pages, ee, year) | `DeanG08`, `Doe18` |
| Repeated author in one record | `LeCunBH15` (Yoshua Bengio twice) |
| Homonym suffix `Wei Wang 0001` | `GarciaB20` |
| Several `ee` elements, only one a DOI | `ChenG16` |
| Record types | inproceedings, article, proceedings, incollection, phdthesis, book, www |

Because the real file uses DTD entities, a plain XML parser without the DTD fails on `&uuml;`.

## Linkage keys

| Raw form | Normalized key |
|---|---|
| `key="conf/x/Y20"` | `dblp:conf/x/Y20` |
| `<www key="homepages/52/3176">` | `dblp:homepages/52/3176` (researcher ID, decision H10) |
| `<ee>https://doi.org/10.1145/ABC</ee>` | `doi:10.1145/abc` |
| `<author orcid="0000-0002-1825-0097">` or `<editor orcid=...>` | `orcid:0000-0002-1825-0097` |
| `<url>https://orcid.org/0000-0001-9057-8057</url>` in a `www` record | `orcid:0000-0001-9057-8057` (person-level link) |

The author name string (with its homonym suffix) is not an identifier.

## Venue key and subsets

Venue key = first two segments of the DBLP key when it starts with `conf/` or `journals/` (`conf/sigmod`,
`journals/pvldb`). Subset tiers are cut from the dump by `scripts/make_dblp_subsets.py` using `subsets/rule.yaml`;
candidate venue sets with measured sizes are in `subsets/venue-proposal.md`.

Sampled tier (rule `dblp-subset-v3`, decision D1 of phase 15). `tier-tiny` has no year range. It holds the 10,000 works of
`tier-small` whose DBLP record key has the lowest sha256 (the key as UTF-8 bytes, hex digest compared ascending, ties by
key), written in dump order, with the person homepages that match its authors by name (P4-4). Records are byte-for-byte
copies, so its work keys and homepage keys are subsets of tier-small's, and so of tier-main's and tier-large's. Hashing
the key spreads the sample across venues without a venue quota, and it depends only on the pinned dump and N.
Over-cap teams (more than `team_cap` 50 authors) are kept, not dropped: 3 works, largest team 114.

## Provenance fields to carry

`source_dataset=dblp`, `snapshot=dblp.xml.2026-11-01`, source record ID = `key`, plus the run ID and schema
version assigned downstream.
