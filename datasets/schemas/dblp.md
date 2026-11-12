# DBLP schema notes

Dataset `dblp`, snapshot `dblp.xml.2026-11-01`. Manifest entry: `datasets.dblp`.

Status: these notes describe the DBLP XML shape as used by the committed SYNTHETIC sample
(`samples/dblp/dblp_synthetic_sample.xml`) and by general knowledge of `dblp.dtd`. The pinned
`dblp.dtd` for the November 2026 release was NOT obtained in this phase, so element lists are
UNVERIFIED against it. Phase 4 (hadoop-engineer) must re-check them against the real DTD.

## Structure

- Root `<dblp>`, with an XML declaration (the dump is declared ISO-8859-1) and `<!DOCTYPE dblp SYSTEM "dblp.dtd">`.
- Record elements: `article`, `inproceedings`, `proceedings`, `book`, `incollection`, `phdthesis`,
  `mastersthesis`, `www` (homepage/person record). Newer dumps may add `data` (UNVERIFIED).
- Attributes: `key` (record key, the DBLP identifier), `mdate` (last modified).
- Common children: `author`, `editor`, `title`, `year`, `journal`, `booktitle`, `volume`, `number`,
  `pages`, `publisher`, `isbn`, `series`, `school`, `ee` (electronic edition, often `https://doi.org/<doi>`),
  `url`, `crossref` (key of the parent proceedings).
- `author` may carry an `orcid` attribute (UNVERIFIED for the real dump; present in the synthetic sample).

## Parser edge cases (all present in the synthetic sample)

| Case | Where in the sample |
|---|---|
| DOCTYPE with external DTD | file header |
| Character entities `&eacute; &uuml; &iuml; &mdash; &amp;` | `GarciaB20` |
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
| `<ee>https://doi.org/10.1145/ABC</ee>` | `doi:10.1145/abc` |
| `<author orcid="0000-0002-1825-0097">` | `orcid:0000-0002-1825-0097` |

The author name string (with its homonym suffix) is not an identifier.

## Provenance fields to carry

`source_dataset=dblp`, `snapshot=dblp.xml.2026-11-01`, source record ID = `key`, plus the run ID and schema
version assigned downstream.
