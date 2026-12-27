package io.github.oloko64.morsa.extract

internal object Names {
    private const val MAX_BYTES = 240
    private val forbidden = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
    private val archiveSuffix = Regex(
        "\\.(tar\\.[a-z0-9]{1,4}|tgz|tbz2?|txz|tzst|7z|zip|rar|tar|gz|bz2|xz|zst|lz4|iso|cab|lha|lzh|cpio|xar|ar|deb|rpm)$",
        RegexOption.IGNORE_CASE,
    )

    /** Returns a name that is valid on Android shared storage and on FAT memory cards. */
    fun sanitize(name: String): String {
        val clean = name.replace(forbidden, "_").trimEnd(' ', '.')
        return shorten(clean.ifEmpty { "_" })
    }

    fun withoutArchiveSuffix(name: String): String = name.replace(archiveSuffix, "").ifEmpty { name }

    /** Returns [name], or the first "name (n)" that is not [taken]. */
    fun unique(name: String, taken: (String) -> Boolean): String {
        if (!taken(name)) return name
        val dot = name.lastIndexOf('.').takeIf { it > 0 } ?: name.length
        val stem = name.take(dot)
        val extension = name.drop(dot)
        return generateSequence(1) { it + 1 }.map { "$stem ($it)$extension" }.first { !taken(it) }
    }

    private fun shorten(name: String): String {
        if (name.encodeToByteArray().size <= MAX_BYTES) return name
        val extension = name.substringAfterLast('.', "").takeIf { it.length in 1..10 }?.let { ".$it" }.orEmpty()
        var stem = name.removeSuffix(extension)
        while ((stem + extension).encodeToByteArray().size > MAX_BYTES) {
            stem = stem.dropLast(if (stem.last().isLowSurrogate()) 2 else 1)
        }
        return stem + extension
    }
}
