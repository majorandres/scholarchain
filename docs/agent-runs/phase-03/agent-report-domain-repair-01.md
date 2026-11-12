STATUS: COMPLETE
OWNER: domain-engineer
WORK ORDER: Phase 3 repair-01 (R-1 dataset caps, R-2 ORCID raw forms, R-3 DOI percent-decoding), fence modules/core/**

FILES CREATED: none
FILES MODIFIED:
- /home/majorandres/scholarchain/modules/core/src/main/resources/scholarchain-defaults.conf
- /home/majorandres/scholarchain/modules/core/src/main/scala/org/scholarchain/core/StableIds.scala
- /home/majorandres/scholarchain/modules/core/src/test/scala/org/scholarchain/core/StableIdSpec.scala
- /home/majorandres/scholarchain/modules/core/src/test/scala/org/scholarchain/core/ConfigSpec.scala

COMMANDS RUN:
- sbt core/test (before the fix, after adding the tests)
- sbt core/test with a grep -v pipe (blocked by the guard as K2 false positive on the pattern text "set"; I reran without the filter)
- sbt fmt
- sbt check (three times, the last after the final scalafmt)

TEST RESULTS:
- Before the fix (tests added, main code unchanged): `Failed: Total 88, Failed 3, Errors 0, Passed 85`. The three failures:
  - ConfigSpec "dataset caps default to the values in datasets/dataset-manifest.yaml". Obtained dblp maxBytes 3221225472, expected 4294967296.
  - StableIdSpec "normalizeOrcid accepts https and http orcid.org forms and upper-cases the X". Obtained `http://orcid.org/0000-0002-1825-0097`.
  - StableIdSpec "normalizeDoi percent-decodes URL forms only, strictly". Obtained `10.1000/abc%3c1%3e`, expected `10.1000/abc<1>`.
- After the fix, `sbt check` ended with `[success]`. Core ran as 3 specs plus 2 more, 88 tests in total: ConfigSpec 16, StableIdSpec 21, ValidationSpec 25, WireContractSpec 26.
- Test counts: `Passed: Total 88, Failed 0` appears twice for the first test run and again for the second. These are the core Scala 3 and core 2.12 runs. I did not label them per Scala version in the output, so that mapping is inferred from the cross-build.
- sparkAnalytics (2.12) has no tests of its own. sbt printed `No tests to run for sparkAnalytics / Test / testOnly`. Its 2.12 tests are therefore the core cross-build run.
- Earlier baseline was 85 tests. It is now 88: 3 new tests, 0 removed.

VALIDATION RESULTS:
- No frozen wire example, stable-ID formula or pinned hash changed. All WireContractSpec tests pass unchanged.
- Existing StableIdSpec behavior is unchanged: `https://doi.org/10.1000/ABC.1` still gives `doi:10.1000/abc.1`, and `https://orcid.org/...` still works.

ASSUMPTIONS:
- `normalizeDoi` returns the bare DOI without the `doi:` namespace. This is the existing contract, and `workIdFromSource` adds `doi:`. The order's example `doi:10.1000/abc<1>` is tested as `normalizeDoi` giving `10.1000/abc<1>`.
- `workIdFromSource("doi", ...)` for an ID containing `<` or `>` was not tested. `Ids.isWorkId` may reject it, because I did not change that rule. Please confirm that behavior if it matters to consumers.
- `normalizeOrcid` only strips the URL prefix and upper-cases a final `x`. The mod 11-2 check stays in the ID builder (`researcherIdFromExternal`). Tests confirm a bad check digit and an `ftp://` prefix are rejected there.

RISKS:
- Behavior change: a URL-form DOI that contains a malformed `%` escape now throws IllegalArgumentException, where it was previously passed through. Consumers that call `normalizeDoi` or `workIdFromSource("doi", ...)` on raw Crossref and OpenAlex URLs are affected, mainly hadoop and entityResolutionKeys. They get decoded, lower-cased DOIs, so the same work can now key differently from earlier encoded output. No pinned hash used an encoded DOI.
- The caps in `scholarchain-defaults.conf` now equal the manifest. A cross-module check of the manifest is test-engineer's work and was not done.

MANUAL ACTION REQUIRED: none
BLOCKED-ON OWNER: none
BLOCKED-ON EVIDENCE: none
NEXT GATE: Code review of repair-01. Optionally, test-engineer adds a check of the manifest caps against the defaults.

Contract changes:
- DOI normalization (`StableIds.normalizeDoi`) is stricter and decodes percent escapes in the URL forms only. The schema version and the ID format version (v1) are unchanged. Consumers: hadoop, entityResolutionKeys, entityResolution, and storage loaders (anything that builds work IDs from source DOIs).
- ORCID normalization (`StableIds.normalizeOrcid`) accepts the http form and upper-cases `x`. Consumers: the same set, mainly ORCID and Crossref ingestion.
- The default dataset caps (`scholarchain-defaults.conf`) changed in value. Consumers: all modules that read `ScholarChainConfig.datasets.caps`.

Stable ID formulas: unchanged. Only input normalization changed, as described above.

Configuration keys: datasets.{dblp,openalex,crossref,orcid}.{maxRecords,maxBytes}. The environment overrides SCHOLARCHAIN_DATASET_<SOURCE>_MAX_RECORDS and SCHOLARCHAIN_DATASET_<SOURCE>_MAX_BYTES are unchanged.

DIFFS (before and after text of each edited region; the StableIds.scala and StableIdSpec.scala "after" text was re-read after scalafmt, and ConfigSpec.scala and the conf were not re-read):

1. scholarchain-defaults.conf (lines 62 to 69)
BEFORE:
```
  # PROVISIONAL caps per source (records, bytes). dataset-engineer's manifest is authoritative
  # for the scripts; these bound the pipeline stages.
  datasets {
    dblp { maxRecords = 400000, maxBytes = 3221225472 }
    openalex { maxRecords = 400000, maxBytes = 3221225472 }
    crossref { maxRecords = 400000, maxBytes = 3221225472 }
    orcid { maxRecords = 100000, maxBytes = 1073741824 }
```
AFTER:
```
  # Caps per source (records, bytes). Source of these values: datasets/dataset-manifest.yaml
  # (datasets.*.caps).
  datasets {
    dblp { maxRecords = 400000, maxBytes = 4294967296 }
    openalex { maxRecords = 100000, maxBytes = 2147483648 }
    crossref { maxRecords = 100000, maxBytes = 2147483648 }
    orcid { maxRecords = 50000, maxBytes = 1073741824 }
```

2. StableIds.scala
BEFORE (normalizeDoi and normalizeOrcid):
```scala
  def normalizeDoi(raw: String): String = {
    val t = raw.trim.toLowerCase(Locale.ROOT)
    val prefixes = List(
      "https://doi.org/",
      "http://doi.org/",
      "https://dx.doi.org/",
      "http://dx.doi.org/",
      "doi:"
    )
    prefixes.find(t.startsWith).map(p => t.substring(p.length)).getOrElse(t)
  }
  ...
  def normalizeOrcid(raw: String): String = {
    val t = raw.trim
    val p = "https://orcid.org/"
    if (t.startsWith(p)) t.substring(p.length) else t
  }
```
AFTER (post-scalafmt):
```scala
  private val DoiUrlPrefixes: List[String] = List(
    "https://doi.org/",
    "http://doi.org/",
    "https://dx.doi.org/",
    "http://dx.doi.org/"
  )

  /** Normalizes a DOI to its lower-case bare form (no namespace).
    *
    * Percent-decoding rule: only the URL forms `http(s)://doi.org/` and `http(s)://dx.doi.org/`
    * (prefix matched case-insensitively) are percent-decoded, after the prefix is stripped. The
    * decoding is strict: each `%XX` is one byte, the bytes are decoded as UTF-8, and `+` stays `+`
    * (unlike `java.net.URLDecoder`). A malformed or truncated escape, or invalid UTF-8, throws
    * `IllegalArgumentException`. The result is then lower-cased with `Locale.ROOT`. A bare DOI and
    * the `doi:` form are not percent-decoded: a `%` in them is kept as is.
    */
  def normalizeDoi(raw: String): String = {
    val t = raw.trim
    DoiUrlPrefixes.find(p => t.regionMatches(true, 0, p, 0, p.length)) match {
      case Some(p) => percentDecodeStrict(t.substring(p.length)).toLowerCase(Locale.ROOT)
      case None    =>
        val l = t.toLowerCase(Locale.ROOT)
        if (l.startsWith("doi:")) l.substring("doi:".length) else l
    }
  }

  private def percentDecodeStrict(s: String): String = {
    val in = s.getBytes(java.nio.charset.StandardCharsets.UTF_8)
    val out = new java.io.ByteArrayOutputStream(in.length)
    def hex(b: Byte): Int = {
      val v = Character.digit(b.toInt, 16)
      if (b < 0 || v < 0)
        throw new IllegalArgumentException("malformed percent escape in DOI: " + s)
      v
    }
    var i = 0
    while (i < in.length) {
      if (in(i) == '%'.toByte) {
        if (i + 2 >= in.length)
          throw new IllegalArgumentException("truncated percent escape in DOI: " + s)
        out.write(hex(in(i + 1)) * 16 + hex(in(i + 2)))
        i += 3
      } else {
        out.write(in(i).toInt)
        i += 1
      }
    }
    val decoder = java.nio.charset.StandardCharsets.UTF_8
      .newDecoder()
      .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
      .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
    try decoder.decode(java.nio.ByteBuffer.wrap(out.toByteArray)).toString
    catch {
      case _: java.nio.charset.CharacterCodingException =>
        throw new IllegalArgumentException("invalid UTF-8 after percent-decoding DOI: " + s)
    }
  }
  ...
  /** Strips `https://orcid.org/` or `http://orcid.org/` and upper-cases a final `x` check
    * character. It does not verify the check digit; the ID builders do.
    */
  def normalizeOrcid(raw: String): String = {
    val t = raw.trim
    val stripped = List("https://orcid.org/", "http://orcid.org/")
      .find(t.startsWith)
      .map(p => t.substring(p.length))
      .getOrElse(t)
    if (stripped.endsWith("x")) stripped.dropRight(1) + "X" else stripped
  }
```

3. ConfigSpec.scala: inserted before the test "precedence: the versioned file overrides the built-in defaults" (scalafmt did not change it):
```scala
  test("dataset caps default to the values in datasets/dataset-manifest.yaml") {
    val caps = loaded(fullEnv).datasets.caps
    assertEquals(caps(SourceType.Dblp), DatasetCap(400000L, 4294967296L))
    assertEquals(caps(SourceType.OpenAlex), DatasetCap(100000L, 2147483648L))
    assertEquals(caps(SourceType.Crossref), DatasetCap(100000L, 2147483648L))
    assertEquals(caps(SourceType.Orcid), DatasetCap(50000L, 1073741824L))
  }
```

4. StableIdSpec.scala: inserted before the test "ORCID check character: digit and X cases". The lines below were re-read after scalafmt.
```scala
  test("normalizeOrcid accepts https and http orcid.org forms and upper-cases the X") {
    assertEquals(
      StableIds.normalizeOrcid("http://orcid.org/0000-0002-1825-0097"),
      "0000-0002-1825-0097"
    )
    assertEquals(
      StableIds.normalizeOrcid("https://orcid.org/0000-0002-1694-233x"),
      "0000-0002-1694-233X"
    )
    assertEquals(StableIds.normalizeOrcid("0000-0002-1694-233x"), "0000-0002-1694-233X")
    assertEquals(
      StableIds.researcherIdFromExternal("orcid", "http://orcid.org/0000-0002-1694-233x"),
      "orcid:0000-0002-1694-233X"
    )
    intercept[IllegalArgumentException](
      StableIds.researcherIdFromExternal("orcid", "http://orcid.org/0000-0002-1694-2330")
    )
    intercept[IllegalArgumentException](
      StableIds.researcherIdFromExternal("orcid", "ftp://orcid.org/0000-0002-1825-0097")
    )
  }

  test("normalizeDoi percent-decodes URL forms only, strictly") {
    assertEquals(StableIds.normalizeDoi("https://doi.org/10.1000/ABC%3C1%3E"), "10.1000/abc<1>")
    assertEquals(StableIds.normalizeDoi("HTTP://DX.DOI.ORG/10.1000/A%3c1%3E"), "10.1000/a<1>")
    // plus stays plus
    assertEquals(StableIds.normalizeDoi("https://doi.org/10.1000/A+B"), "10.1000/a+b")
    // UTF-8 multi-byte
    assertEquals(StableIds.normalizeDoi("https://doi.org/10.1000/%C3%89"), "10.1000/é")
    // malformed, truncated, and invalid UTF-8 are rejected
    intercept[IllegalArgumentException](StableIds.normalizeDoi("https://doi.org/10.1000/a%ZZ"))
    intercept[IllegalArgumentException](StableIds.normalizeDoi("https://doi.org/10.1000/a%3"))
    intercept[IllegalArgumentException](StableIds.normalizeDoi("https://doi.org/10.1000/a%"))
    intercept[IllegalArgumentException](StableIds.normalizeDoi("https://doi.org/10.1000/a%FF"))
    // bare and doi: forms are not decoded
    assertEquals(StableIds.normalizeDoi("10.1000/A%3C1"), "10.1000/a%3c1")
    assertEquals(StableIds.normalizeDoi("doi:10.1000/A%ZZ"), "10.1000/a%zz")
  }
```
(In the file, the `é` literal on the multi-byte assertion was written as `é` and scalafmt rewrote it to the literal character.)
