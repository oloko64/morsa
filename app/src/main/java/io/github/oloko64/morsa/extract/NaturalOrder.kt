package io.github.oloko64.morsa.extract

import java.text.Normalizer

/** Orders names as people expect: "file 2" before "file 10", ignoring case and accents. */
internal object NaturalOrder {
    private val accents = Regex("\\p{Mn}+")

    fun <T> sorted(items: List<T>, name: (T) -> String): List<T> {
        if (items.size < 2) return items
        val keyed = items.map { Keyed(it, name(it), withoutAccents(name(it))) }
        return keyed.sortedWith { a, b -> compare(a.key, b.key).takeIf { it != 0 } ?: a.name.compareTo(b.name) }.map { it.item }
    }

    private class Keyed<T>(val item: T, val name: String, val key: String)

    private fun withoutAccents(name: String) =
        if (name.all { it.code < 0x80 }) name else Normalizer.normalize(name, Normalizer.Form.NFD).replace(accents, "")

    private fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            if (a[i] in '0'..'9' && b[j] in '0'..'9') {
                val startA = skip(a, i) { it == '0' }
                val startB = skip(b, j) { it == '0' }
                i = skip(a, startA) { it in '0'..'9' }
                j = skip(b, startB) { it in '0'..'9' }
                if (i - startA != j - startB) return (i - startA).compareTo(j - startB)
                for (k in 0 until i - startA) if (a[startA + k] != b[startB + k]) return a[startA + k].compareTo(b[startB + k])
            } else {
                val order = a[i++].lowercaseChar().compareTo(b[j++].lowercaseChar())
                if (order != 0) return order
            }
        }
        return (a.length - i).compareTo(b.length - j)
    }

    private inline fun skip(text: String, from: Int, matches: (Char) -> Boolean): Int {
        var i = from
        while (i < text.length && matches(text[i])) i++
        return i
    }
}
