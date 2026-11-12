STATUS: COMPLETE
OWNER: dataset-engineer
WORK ORDER: Phase 3 repair-03, dataset part: P3-15 N1 (re.ASCII plus rejection tests), N6 (stale "Abstracts are never stored."), and P3-16 step order consistency.

FILES CREATED: none
FILES MODIFIED (all under datasets/**):
- /home/majorandres/scholarchain/datasets/scripts/fetch_samples.py
- /home/majorandres/scholarchain/datasets/scripts/test_validate_manifest.py
- /home/majorandres/scholarchain/datasets/dataset-manifest.yaml
- /home/majorandres/scholarchain/datasets/schemas/orcid.md

COMMANDS RUN (all read-only except as noted; every Python run was `python3 -B`):
- grep/sed -n/ls reads of the work order, decisions, review report, and datasets.
- `python3 -B datasets/scripts/test_validate_manifest.py`, run twice: after adding the tests and before the fix, then after the fix.
- `python3 -B datasets/scripts/validate_manifest.py`
- `find . -name '*.pyc' -not -path './.git/*' -o -name __pycache__ -not -path './.git/*'` (empty output)
- `git status --short datasets`
- No network. No shell writes. Every change was made with Edit. The fail-before was shown by writing the tests first (an Edit), not by reverting the fix.

TEST RESULTS:
- Before the fix, with the new tests added: three FAIL lines, `RESULT: FAIL (3)`:
  - FAIL: orcid prefix rejects U+017F in http
  - FAIL: orcid prefix rejects U+0131 in orcid
  - FAIL: orcid prefix rejects U+0130 in orcid
- After the fix and all edits (observed after my last change): the three "orcid prefix rejects ..." lines are `ok`, and `RESULT: PASS`.

VALIDATION RESULTS: `OK: manifest valid. datasets=4 samples=4 shared_dois=5 shared_orcids=6`, rc=0, observed after my last change. The find for *.pyc and __pycache__ printed nothing.

ASSUMPTIONS:
- The three test strings are written in the test file as Python `\u` escapes, not raw characters:
  - "http\u017f://orcid.org/0000-0002-1825-0097" (U+017F, long s)
  - "https://orc\u0131d.org/0000-0002-1825-0097" (U+0131, dotless i)
  - "https://orc\u0130d.org/0000-0002-1825-0097" (U+0130, dotted capital I)
  These are the same three inputs as in P3-15, whose text uses raw characters.
- The manifest and schema notes describe the order as trim, strip prefix, upper-case a final x, require pattern. I took that as the P3-16 order, and reworded the three places that listed the steps in another order.

RISKS: `datasets/` is untracked in git, so `git diff` gives nothing for it. The diff below is reconstructed from my Edit calls, not from git. The orchestrator's pre-repair snapshot patch will be the authoritative diff.

MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Orchestrator combined validation (sbt check, manifest validation and test, pyc find, git status), then code-reviewer re-review.

Dataset table: unchanged by this repair. No snapshot, license, size or checksum was touched, so I report none. Committed sample files were not edited, and the manifest validator confirms the checksums still match.

Unresolved dataset questions: none new.

Unified diff of every changed file (reconstructed from the edits):

```diff
--- a/datasets/scripts/fetch_samples.py
+++ b/datasets/scripts/fetch_samples.py
@@ def norm_orcid(raw):
-    """The single ORCID rule (decision P3-4), the same as core's Scala version. Trim ASCII whitespace only,
-    strip a case-insensitive http:// or https:// prefix, optionally followed by www., then orcid.org/,
-    upper-case a final x, and require dddd-dddd-dddd-dddX with ASCII digits. Returns the bare iD, or None
-    for REJECT."""
+    """The single ORCID rule (decisions P3-4, P3-16), the same as core's Scala version. In this order:
+    trim ASCII whitespace only; strip an ASCII-case-insensitive http:// or https:// prefix, an optional
+    www., then orcid.org/ (re.ASCII, so no Unicode case folding, like Scala's (?i)); upper-case a final x;
+    require dddd-dddd-dddd-dddX with ASCII digits. Returns the bare iD, or None for REJECT."""
     s = raw.strip(ASCII_WS)
-    s = re.sub(r"^https?://(www\.)?orcid\.org/", "", s, flags=re.I)
+    s = re.sub(r"^https?://(www\.)?orcid\.org/", "", s, flags=re.I | re.A)

--- a/datasets/scripts/test_validate_manifest.py
+++ b/datasets/scripts/test_validate_manifest.py
@@ after the "orcid non-ASCII digits rejected" check
     check("orcid non-ASCII digits rejected", fetch_samples.norm_orcid("٠٠٠٠-0002-1825-0097") is None)
+    # The prefix match is ASCII-only case-insensitive (decisions P3-15 N1, P3-16), like Scala's (?i).
+    # Written as \u escapes: U+017F long s, U+0131 dotless i, U+0130 dotted capital I.
+    for label, raw in [
+        ("U+017F in http", "http\u017f://orcid.org/0000-0002-1825-0097"),
+        ("U+0131 in orcid", "https://orc\u0131d.org/0000-0002-1825-0097"),
+        ("U+0130 in orcid", "https://orc\u0130d.org/0000-0002-1825-0097"),
+    ]:
+        check("orcid prefix rejects %s" % label, fetch_samples.norm_orcid(raw) is None)

--- a/datasets/dataset-manifest.yaml
+++ b/datasets/dataset-manifest.yaml
@@ line 46 (orcid: linkage key description)
-... Accepted input forms follow the P3-4 rule: case-insensitive http(s):// prefix, optional www., orcid.org/, ASCII-whitespace trim, final x upper-cased, dddd-dddd-dddd-dddX required"
+... Accepted input forms follow the P3-4 rule in the P3-16 order: trim ASCII whitespace, strip an ASCII-case-insensitive http(s):// prefix then optional www. then orcid.org/, upper-case a final x, require dddd-dddd-dddd-dddX"
@@ line 229 (crossref subset_rule.rule)  [N6]
-... Misses (404) are recorded, not dropped. Abstracts are never stored."
+... Misses (404) are recorded, not dropped. The committed sample and anything bound for S3 hold no abstract; the gitignored local cache keeps the full responses (sample_mode.raw_cache_policy)."
@@ line 299 (orcid linkage normalization)
-Normalization rule (decision P3-4, the same in core's Scala): strip a case-insensitive http:// or https:// prefix, optionally followed by www., then orcid.org/; trim ASCII whitespace only; upper-case a final x; require dddd-dddd-dddd-dddX with ASCII digits, else reject."
+Normalization rule (decisions P3-4 and P3-16, the same in core's Scala), in this order: trim ASCII whitespace only; strip an ASCII-case-insensitive http:// or https:// prefix, an optional www., then orcid.org/; upper-case a final x; require dddd-dddd-dddd-dddX with ASCII digits, else reject."

--- a/datasets/schemas/orcid.md
+++ b/datasets/schemas/orcid.md
@@ Linkage keys
-... One rule (decision P3-4, the same in
-core): strip a case-insensitive `http://` or `https://` prefix, optionally followed by `www.`, then `orcid.org/`;
-trim ASCII whitespace only; upper-case a final `x`; require `dddd-dddd-dddd-dddX`, otherwise reject.
+... One rule (decisions P3-4 and P3-16, the same in
+core), in this order: trim ASCII whitespace only; strip an ASCII-case-insensitive `http://` or `https://` prefix,
+an optional `www.`, then `orcid.org/`; upper-case a final `x`; require `dddd-dddd-dddd-dddX`, otherwise reject.
```

Deviations: none. No shell writes, no network, no *.pyc or __pycache__ left behind.
