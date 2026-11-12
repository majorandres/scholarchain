# DBLP venue proposal (phase 4, D-venues; decision P3-8)

Status: PROPOSAL. The human picks an option, the venue list in `rule.yaml` changes from
`PLACEHOLDER-NOT-APPROVED` to `APPROVED`, and only then are the tiers cut (`make_dblp_subsets.py --write`).
Nothing here is approved.

All numbers are MEASURED by one streaming pass over the pinned dump (`dblp-2026-11-01.xml.gz`, sha256
`0376ad019b216553faff0a14e1757b2d4c7a3b84c1beacf0511ef83695211b18`) with
`python3 -B datasets/scripts/count_dblp_venues.py` (wall clock 236.2 s, 13,073,341 records read), then
`python3 -B datasets/scripts/analyze_venue_options.py --options datasets/subsets/venue-options.yaml` on the derived
tables (no second dump read). The option definitions are in `datasets/subsets/venue-options.yaml`.

## What is counted

- A work is a record of type `article` or `inproceedings` whose key starts with `conf/<x>/` or `journals/<x>/` (the
  venue key is `conf/<x>` or `journals/<x>`) and that has a `<year>`.
- `works`: those records in the window. Proceedings, books and other types are counted in the full table but not here.
- `distinct_authors`: distinct author name strings, as written in the dump (entities not resolved). dblp's four-digit
  suffix (`Wei Wang 0001`) already separates many namesakes, so this is close to the number of distinct dblp persons,
  but it is not entity resolution.
- `pairs(n<=cap)`: the sum of n(n-1)/2 over teams of 2 to 50 authors (the placeholder team cap of `rule.yaml`). This is
  the number of pair candidates J08 would emit before duplicates are consolidated.
- `distinct_pairs`: distinct unordered pairs of author name strings over the same teams. This is the edge count of
  the coauthorship graph before entity resolution, a lower bound on the pair candidates and the figure to compare with
  the "below 1M edges" scale.
- `works>cap`, `pairs>cap`: teams above the cap (kept as publication teams, their pair expansion goes to the oversize
  output, H5) and the pairs they would add. Not included in the two pair columns.
- Windows are nested and all end in 2024. The experiment windows of P3-8 are 2015-2019 and 2020-2024: 2015-2019 is
  the difference between the `y2015-2024` and `y2020-2024` rows for works; for pairs it is not a difference.

## Findings that apply to every option

1. Year windows alone cannot give the 1 : 4 : 16 ratio of about 25k, about 100k and at least 400k works. Yearly volume
   is roughly flat, so works grow about linearly with the number of years (the 10-year window is about 3 to 4 times
   the 2-year window, not 16 times). The three sizes need the tiers to differ in venues as well, or the human accepts the
   nearest measured windows below.
2. No topical option reaches 400k works. Only the volume-ranked Option C (and CoRR alone) does. In every option the
   graph has about 6 to 7 distinct coauthor pairs per work (measured, 2015-2024), so 400k works means about 2.5 to 3
   million edges, not below 1M. The scale
   guideline in the work order ("a graph below 1M edges is acceptable if counts are reported") and the 400k-work target
   are therefore in tension for every option.
3. DBLP moved the SIGMOD conference papers to `journals/pacmmod` in 2023 (`conf/sigmod`: 228 works in 2019, 68 in
   2023). Option A includes both keys. Other series may have similar moves; the per-venue-year table in the raw folder
   shows them.
4. Teams are heavy-tailed: the largest team is 450 authors in Options B and D and 279 in C (measured, any team size).
   The cap matters for B and D (81 and 83 teams above 50 in 2015-2024).
5. `journals/corr` (CoRR, arXiv computer science) holds 625,889 works in 2015-2024, 15% of all article and inproceedings
   works of those years (4,145,078). It is excluded from C and kept out of A and B. It is listed only as a reference.

## Options

### Option A: data management, data mining, information retrieval and the Web

43 venue keys (SIGMOD and PACMMOD, PVLDB, ICDE, EDBT, ICDT, CIDR, DASFAA, SSDBM, DEXA, ER, KDD, ICDM, SDM, PKDD,
PAKDD, CIKM, WWW, WSDM, SIGIR, ECIR, RecSys, ICWSM, ASONAM, ISWC, ESWC, SIGSPATIAL, and the journals VLDB J., TKDE,
KAIS, Inf. Syst., DKE, TODS, TOIS, DMKD, IP&M, TWEB, J. Web Semant., World Wide Web, JIIS, SIGMOD Record, TKDD, Data Eng.
Bull.). Full list in `venue-options.yaml`. Closest to the project's subject (scholarly graphs and data).

| window | works | distinct authors | pair candidates (n<=50) | distinct pairs (edges) | teams >50 |
|---|---:|---:|---:|---:|---:|
| 2024 | 9,061 | 26,785 | 113,242 | 96,907 | 0 |
| 2023-2024 | 18,167 | 43,709 | 222,176 | 174,733 | 1 |
| 2022-2024 | 25,785 | 54,908 | 304,626 | 229,210 | 2 |
| 2021-2024 | 32,797 | 64,174 | 375,767 | 275,518 | 2 |
| 2020-2024 | 39,650 | 72,776 | 440,562 | 317,745 | 2 |
| 2015-2024 | 69,697 | 102,447 | 660,077 | 454,358 | 2 |
| 2010-2024 | 95,279 | 121,399 | 804,124 | 540,766 | 2 |

Nearest to the targets: about 25k = 2022-2024 (25,785). About 100k and at least 400k are not reachable (largest
measured: 95,279 works for 2010-2024). The whole option stays below 1M edges (540,766 at most). Smallest option,
lowest scalability stress.

### Option B: artificial intelligence, machine learning, computer vision and language technology

42 venue keys (NeurIPS, ICML, ICLR, AAAI, IJCAI, AISTATS, UAI, COLT, ECAI, AAMAS, CVPR, ICCV, ECCV, WACV, BMVC, ACL,
EMNLP, NAACL, EACL, COLING, LREC, CoNLL, SemEval, Interspeech, ICASSP, IJCNN, ICPR, ACM MM, MICCAI, and the journals
JMLR, AIJ, JAIR, TPAMI, IJCV, TNNLS, Neural Networks, Mach. Learn., Pattern Recognit., TIP, TMLR, JAAMAS, TASLP). Full
list in `venue-options.yaml`. Many large teams (up to 450 authors).

| window | works | distinct authors | pair candidates (n<=50) | distinct pairs (edges) | teams >50 |
|---|---:|---:|---:|---:|---:|
| 2024 | 47,284 | 110,740 | 638,473 | 515,464 | 22 |
| 2023-2024 | 83,767 | 149,906 | 1,065,129 | 786,582 | 39 |
| 2022-2024 | 114,855 | 177,171 | 1,402,159 | 988,165 | 56 |
| 2021-2024 | 140,955 | 195,628 | 1,671,006 | 1,145,460 | 56 |
| 2020-2024 | 168,124 | 215,831 | 1,924,900 | 1,296,300 | 67 |
| 2015-2024 | 244,976 | 263,013 | 2,464,097 | 1,602,896 | 81 |
| 2010-2024 | 299,434 | 295,564 | 2,741,142 | 1,763,869 | 82 |

Nearest to the targets: about 25k is not reachable by windows (2024 alone is 47,284). About 100k = 2022-2024
(114,855, 988,165 edges). At least 400k is not reachable (largest 299,434). Edges pass 1M from 2021-2024 on.

### Option C: broad computer science, the 60 largest venue keys by volume (without CoRR)

A rule, not a topic: the 60 venue keys with the most article and inproceedings works in 2015-2024, CoRR excluded
(generated by `analyze_venue_options.py` from the measured table; the list is printed in its output and, if chosen,
must be copied into `rule.yaml`). It is dominated by large open-access and IEEE journals (IEEE Access 89k, Sensors 64k,
Remote Sensing 36k works in 2010-2024) and large conferences (IGARSS, NeurIPS, CVPR, ICASSP, HCI International, EMBC).
Topically mixed (signal processing, remote sensing, biomedical engineering, AI), so author communities overlap little.

| window | works | distinct authors | pair candidates (n<=50) | distinct pairs (edges) | teams >50 |
|---|---:|---:|---:|---:|---:|
| 2024 | 119,714 | 304,439 | 1,353,439 | 1,159,540 | 23 |
| 2023-2024 | 225,563 | 465,621 | 2,447,294 | 1,968,750 | 42 |
| 2022-2024 | 329,508 | 592,966 | 3,490,988 | 2,696,258 | 60 |
| 2021-2024 | 424,060 | 698,419 | 4,402,945 | 3,324,059 | 65 |
| 2020-2024 | 517,454 | 786,746 | 5,250,995 | 3,890,060 | 80 |
| 2015-2024 | 805,215 | 1,008,293 | 7,476,394 | 5,307,499 | 99 |
| 2010-2024 | 981,358 | 1,134,091 | 8,557,035 | 5,996,083 | 100 |

Nearest to the targets: about 25k is not reachable (2024 alone is 119,714). About 100k = 2024 (119,714). At least
400k = 2021-2024 (424,060; 3.3M edges) or 2015-2024 (805,215; 5.3M edges). The only option that reaches 400k works;
it exceeds 1M edges in every window.

### Option D: data and AI together (the union of A and B)

Both communities' venues (85 keys). Two coherent areas that share many researchers (knowledge graphs, mining, retrieval
and learning).

| window | works | distinct authors | pair candidates (n<=50) | distinct pairs (edges) | teams >50 |
|---|---:|---:|---:|---:|---:|
| 2024 | 56,345 | 127,784 | 751,715 | 602,051 | 22 |
| 2023-2024 | 101,934 | 176,084 | 1,287,305 | 938,707 | 40 |
| 2022-2024 | 140,640 | 209,044 | 1,706,785 | 1,185,979 | 58 |
| 2021-2024 | 173,752 | 232,383 | 2,046,773 | 1,382,124 | 58 |
| 2020-2024 | 207,774 | 257,243 | 2,365,462 | 1,568,778 | 69 |
| 2015-2024 | 314,673 | 322,876 | 3,124,174 | 1,995,688 | 83 |
| 2010-2024 | 394,713 | 367,780 | 3,545,266 | 2,234,936 | 84 |

Nearest to the targets: about 25k is not reachable (2024 alone is 56,345). About 100k = 2023-2024 (101,934; 938,707
edges, below 1M). At least 400k: 2010-2024 reaches 394,713 (98.7%), but then the window extends before 2015 and the graph
has 2.2M edges.

### Reference only: CoRR

| window | works | distinct authors | pair candidates (n<=50) | distinct pairs (edges) | teams >50 |
|---|---:|---:|---:|---:|---:|
| 2024 | 125,639 | 258,830 | 1,607,906 | 1,266,213 | 68 |
| 2023-2024 | 225,280 | 358,554 | 2,723,828 | 1,981,007 | 105 |
| 2021-2024 | 384,788 | 481,724 | 4,221,134 | 2,886,898 | 158 |
| 2015-2024 | 625,889 | 618,276 | 5,917,037 | 3,885,310 | 187 |

CoRR is arXiv preprints, not a venue, and has no DBLP-curated journal or conference identity. It is a size reference, not a
proposal.

## Choosing, in practice

- If the graph must stay below 1M edges (the guideline), Option A at any window, B up to 2022-2024, or D up to
  2023-2024 qualify; none of them reaches 400k works.
- If 400k works is binding, only Option C (2021-2024 or longer) qualifies, with 3.3M or more edges.
- Mixed tiers (venue sets that grow with the tier, for example A for about 25k, D for about 100k, C for at least 400k) would
  reach all three sizes, but they break the P3-8 shape "same venue set, nested by year range". That is a human decision.

## Reproduce

```text
python3 -B datasets/scripts/count_dblp_venues.py            # one pass over the dump, about 4 minutes
python3 -B datasets/scripts/analyze_venue_options.py --top 70 --from 2015 --to 2024
python3 -B datasets/scripts/analyze_venue_options.py --options datasets/subsets/venue-options.yaml
```

Derived tables (gitignored) are in `datasets/raw/dblp/2026-11-01/venue-counts-v2/`: `venue_year_type_counts.tsv`
(works per venue key, year and record type, 2010-2024, all record types), `works.tsv.gz`, `authors.tsv`,
`venue_labels.tsv`, `dump_facts.json`, `run_summary.json`, `options_report.txt`. The first output folder
`venue-counts/` came from a scanner that lost records when two records share a line, and is superseded; it can be deleted
by the human.

## Caveats

- Counts are from the pinned November 2026 snapshot only and shift with every monthly release.
- A venue key can cover several differently named series (the label in the table is the first one seen; for example
  `journals/jmlr` shows `AISTATS` because JMLR W&CP volumes share the key).
- `distinct_authors` and `distinct_pairs` count raw name strings. Entity resolution (Phase 5) will merge or split some.
- The pair columns use the placeholder cap of 50; the real cap is a core configuration value (H5).
