package org.scholarchain.entityresolution.keys

/** Pure string and set similarity measures. Every measure is symmetric by construction. Results are
  * finite and in [0, 1].
  */
object Similarity {

  private def cps(s: String): Array[Int] = s.codePoints().toArray

  private def jaro(a: Array[Int], b: Array[Int]): Double =
    if (a.isEmpty && b.isEmpty) 1.0
    else if (a.isEmpty || b.isEmpty) 0.0
    else {
      val window = math.max(0, math.max(a.length, b.length) / 2 - 1)
      val aMatched = new Array[Boolean](a.length)
      val bMatched = new Array[Boolean](b.length)
      var matches = 0
      var i = 0
      while (i < a.length) {
        val lo = math.max(0, i - window)
        val hi = math.min(b.length - 1, i + window)
        var j = lo
        var found = false
        while (!found && j <= hi) {
          if (!bMatched(j) && a(i) == b(j)) {
            aMatched(i) = true
            bMatched(j) = true
            matches += 1
            found = true
          }
          j += 1
        }
        i += 1
      }
      if (matches == 0) 0.0
      else {
        var transpositions = 0
        var k = 0
        var j = 0
        while (k < a.length) {
          if (aMatched(k)) {
            while (!bMatched(j)) j += 1
            if (a(k) != b(j)) transpositions += 1
            j += 1
          }
          k += 1
        }
        val m = matches.toDouble
        (m / a.length + m / b.length + (m - transpositions / 2.0) / m) / 3.0
      }
    }

  /** Jaro-Winkler similarity over code points (prefix scale 0.1, prefix length at most 4, boost
    * only above 0.7). The arguments are put in `compareTo` order first, so the greedy matching
    * cannot make `f(a, b)` differ from `f(b, a)`.
    */
  def jaroWinkler(x: String, y: String): Double = {
    val (s, t) = if (x.compareTo(y) <= 0) (x, y) else (y, x)
    val a = cps(s)
    val b = cps(t)
    val j = jaro(a, b)
    if (j <= 0.7) j
    else {
      var p = 0
      while (p < 4 && p < a.length && p < b.length && a(p) == b(p)) p += 1
      j + p * 0.1 * (1.0 - j)
    }
  }

  /** Character trigram set of the string padded with two leading and one trailing space. */
  def trigrams(s: String): Set[String] =
    if (s.isEmpty) Set.empty
    else {
      val p = cps("  " + s + " ")
      (0 to p.length - 3).map(i => new String(p, i, 3)).toSet
    }

  /** Dice coefficient of two sets; None when either is empty. */
  def dice[A](a: Set[A], b: Set[A]): Option[Double] =
    if (a.isEmpty || b.isEmpty) None
    else Some(2.0 * a.intersect(b).size / (a.size + b.size))

  /** Jaccard index of two sets; None when either is empty. */
  def jaccard[A](a: Set[A], b: Set[A]): Option[Double] =
    if (a.isEmpty || b.isEmpty) None
    else {
      val inter = a.intersect(b).size
      Some(inter.toDouble / (a.size + b.size - inter))
    }
}
