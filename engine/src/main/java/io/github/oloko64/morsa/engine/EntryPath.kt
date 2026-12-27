package io.github.oloko64.morsa.engine

internal object EntryPath {
    /** Returns a clean relative path, an empty string for the archive root, or null when unsafe. */
    fun sanitize(path: String): String? {
        if (path.startsWith('/') || path.contains('\u0000')) return null
        val parts = path.split('/').filter { it.isNotEmpty() && it != "." }
        return if (".." in parts) null else parts.joinToString("/")
    }
}
