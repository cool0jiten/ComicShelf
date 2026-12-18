package com.comicshelf.data.parser


object NaturalOrderComparator : Comparator<String> {
    private val chunkRegex = Regex("(\\d+)|(\\D+)")

    override fun compare(a: String, b: String): Int {
        val aChunks = chunkRegex.findAll(a.lowercase()).map { it.value }.toList()
        val bChunks = chunkRegex.findAll(b.lowercase()).map { it.value }.toList()
        val size = minOf(aChunks.size, bChunks.size)

        for (i in 0 until size) {
            val s1 = aChunks[i]
            val s2 = bChunks[i]
            val n1 = s1.toBigIntegerOrNull()
            val n2 = s2.toBigIntegerOrNull()
            val diff = if (n1 != null && n2 != null) n1.compareTo(n2) else s1.compareTo(s2)
            if (diff != 0) return diff
        }
        return aChunks.size.compareTo(bChunks.size)
    }
}