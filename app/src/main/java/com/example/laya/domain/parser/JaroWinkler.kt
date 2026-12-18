package com.example.laya.domain.parser

internal fun jaroWinkler(left: String, right: String): Double {
    val range = (maxOf(left.length, right.length) / 2 - 1).coerceAtLeast(0)
    val matchedLeft = BooleanArray(left.length)
    val matchedRight = BooleanArray(right.length)
    for (i in left.indices) {
        val j = ((i - range).coerceAtLeast(0)..minOf(i + range, right.lastIndex))
            .firstOrNull { !matchedRight[it] && left[i] == right[it] } ?: continue
        matchedLeft[i] = true
        matchedRight[j] = true
    }
    val a = left.filterIndexed { index, _ -> matchedLeft[index] }
    val b = right.filterIndexed { index, _ -> matchedRight[index] }
    if (a.isEmpty()) return 0.0
    val matches = a.length.toDouble()
    val transpositions = a.zip(b).count { (x, y) -> x != y } / 2.0
    val jaro = (matches / left.length + matches / right.length + (matches - transpositions) / matches) / 3
    val prefix = left.zip(right).take(4).takeWhile { (x, y) -> x == y }.size
    return if (jaro > .7) jaro + prefix * .1 * (1 - jaro) else jaro
}
