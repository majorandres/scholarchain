package org.scholarchain.rag

class ChunkerSpec extends munit.FunSuite {

  private def claim(i: Int): String = f"Claim $i%02d is stated here."

  private val key = "paper-abstract:dblp:conf/fx/X:all"

  test("the token estimate is one token per four characters, rounded up") {
    assertEquals(Chunker.estimateTokens(""), 0)
    assertEquals(Chunker.estimateTokens("abcd"), 1)
    assertEquals(Chunker.estimateTokens("abcde"), 2)
  }

  test("a short text is one chunk, and an empty text has none") {
    assertEquals(
      Chunker.chunk(key, "One sentence. Two sentences.", 512, 64),
      List(Chunk(key + "#1", 1, "One sentence. Two sentences."))
    )
    assertEquals(Chunker.chunk(key, "   \n  ", 512, 64), Nil)
  }

  test("sentences split after . ! ? and at line breaks") {
    assertEquals(
      Chunker.sentences("Hello there. Is it? Yes! Version 3.5 is fine.\nNew line here"),
      List("Hello there.", "Is it?", "Yes!", "Version 3.5 is fine.", "New line here")
    )
  }

  test("chunks end on sentence boundaries, stay within the limit and overlap by whole sentences") {
    // 24 characters a sentence. 20 tokens = 80 characters: 3 sentences fit. 7 tokens = 28
    // characters of overlap: one sentence fits, two do not.
    val text = (1 to 9).map(claim).mkString(" ")
    val cs = Chunker.chunk(key, text, 20, 7)
    assertEquals(
      cs.map(_.text),
      List(
        List(1, 2, 3).map(claim).mkString(" "),
        List(3, 4, 5).map(claim).mkString(" "),
        List(5, 6, 7).map(claim).mkString(" "),
        List(7, 8, 9).map(claim).mkString(" ")
      )
    )
    cs.foreach { c =>
      assert(Chunker.estimateTokens(c.text) <= 20, c.text)
      assert(c.text.endsWith("."))
    }
  }

  test("chunk IDs are <key>#<n> counting from 1, and the index agrees") {
    val cs = Chunker.chunk(key, (1 to 9).map(claim).mkString(" "), 20, 7)
    assertEquals(cs.map(_.id), List(key + "#1", key + "#2", key + "#3", key + "#4"))
    assertEquals(cs.map(_.index), List(1, 2, 3, 4))
  }

  test("no overlap when the overlap is 0: every sentence once") {
    val cs = Chunker.chunk(key, (1 to 9).map(claim).mkString(" "), 20, 0)
    assertEquals(cs.map(_.text).mkString(" "), (1 to 9).map(claim).mkString(" "))
    assertEquals(cs.size, 3)
  }

  test("every sentence is in some chunk, in order, for any limit") {
    val text = (1 to 40)
      .map(i => claim(i) + (if (i % 7 == 0) s" Extra words follow claim $i." else ""))
      .mkString(" ")
    for (max <- List(10, 12, 20, 33, 64); ov <- List(0, 1, 3, max - 1) if ov < max) {
      val cs = Chunker.chunk(key, text, max, ov)
      cs.foreach(c => assert(c.text.length <= max * 4, s"max=$max ov=$ov: ${c.text.length}"))
      val covered = cs.flatMap(c => Chunker.sentences(c.text)).distinct
      assertEquals(covered, Chunker.sentences(text), s"max=$max ov=$ov")
      assertEquals(cs.map(_.index), (1 to cs.size).toList)
    }
  }

  test("the overlap is shortened when it and the next sentence would pass the limit") {
    // 20 characters of room (5 tokens), overlap 3 tokens = 12 characters. The first chunk holds
    // s1 and s2. The overlap of the second chunk would be s2 (4 characters), but s2 and the
    // 16-character s3 are 21 characters, so the overlap is dropped.
    val s1 = "A b."
    val s2 = "C d."
    val s3 = "E" * 15 + "."
    val cs = Chunker.chunk(key, List(s1, s2, s3).mkString(" "), 5, 3)
    assertEquals(cs.map(_.text), List(s1 + " " + s2, s3))
  }

  test(
    "a sentence longer than a chunk is split at words, and a word longer than a chunk at the size"
  ) {
    val words = (1 to 60).map(i => f"w$i%03d").toList
    val long = words.mkString(" ") + "."
    val cs = Chunker.chunk(key, long, 20, 0)
    cs.foreach(c => assert(c.text.length <= 80, c.text.length.toString))
    assertEquals(cs.flatMap(_.text.split(" ").toList).map(_.stripSuffix(".")), words)
    val huge = "x" * 200
    assertEquals(Chunker.chunk(key, huge, 20, 0).map(_.text.length), List(80, 80, 40))
  }

  test("the same text twice gives the same chunks") {
    val text = (1 to 30).map(claim).mkString(" ")
    assertEquals(Chunker.chunk(key, text, 20, 7), Chunker.chunk(key, text, 20, 7))
  }

  test(
    "the configured limits (512 and 64 tokens) cut a long text into chunks of at most 2,048 characters"
  ) {
    val e = RagTestConfig.cfg.embedding
    val text = (1 to 400).map(claim).mkString(" ")
    val cs = Chunker.chunk(key, text, e.maxChunkTokens, e.chunkOverlapTokens)
    assert(cs.size > 1)
    cs.foreach(c => assert(Chunker.estimateTokens(c.text) <= e.maxChunkTokens))
    assertEquals(cs.head.id, key + "#1")
  }

  test("bad limits are refused") {
    intercept[IllegalArgumentException](Chunker.chunk(key, "a.", 0, 0))
    intercept[IllegalArgumentException](Chunker.chunk(key, "a.", 10, 10))
    intercept[IllegalArgumentException](Chunker.chunk(key, "a.", 10, -1))
  }
}
