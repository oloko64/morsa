package io.github.oloko64.morsa.compress

import java.security.SecureRandom

internal enum class Characters { LETTERS, NUMBERS, SYMBOLS }

internal object PasswordGenerator {
    /** With the initial characters this matches the strength of an AES-256 key. For zip, more than 64 would be weaker. */
    const val LENGTH = 44

    val initial = setOf(Characters.LETTERS, Characters.NUMBERS)

    private val random = SecureRandom()

    /** Leaves out what looks alike, and symbols that chat apps remove as formatting. */
    fun alphabet(from: Set<Characters>) = buildString {
        if (Characters.LETTERS in from) append("ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz")
        if (Characters.NUMBERS in from) append(if (Characters.LETTERS in from) "23456789" else "0123456789")
        if (Characters.SYMBOLS in from) append("!#$%&+-=?@")
    }

    fun create(from: Set<Characters>): String {
        val alphabet = alphabet(from)
        return String(CharArray(LENGTH) { alphabet[random.nextInt(alphabet.length)] })
    }
}
