package io.github.oloko64.morsa.compress

import io.github.oloko64.morsa.engine.Archives
import io.github.oloko64.morsa.engine.SevenZipOptions
import io.github.oloko64.morsa.engine.ZipOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.log2

class PasswordGeneratorTest {
    private val combinations = (1..7).map { bits -> Characters.entries.filter { bits and (1 shl it.ordinal) != 0 }.toSet() }

    private val draft = Draft(
        sources = emptyList(), format = ArchiveFormat.SEVEN_ZIP, options = emptyMap(), lastUsed = emptyMap(), customName = null,
        folder = null, folderLabel = "", splitBytes = null, verify = true, memoryBudget = 0,
    )

    @Test
    fun usesOnlyTheChosenCharacters() = combinations.forEach { chosen ->
        val alphabet = PasswordGenerator.alphabet(chosen)
        val used = (1..200).flatMap {
            PasswordGenerator.create(chosen).also { password -> assertEquals(PasswordGenerator.LENGTH, password.length) }.toList()
        }.toSet()
        assertEquals(alphabet.toSet(), used)
        assertEquals(alphabet.length, alphabet.toSet().size)
        assertEquals(Characters.LETTERS in chosen, alphabet.any(Char::isLetter))
        assertEquals(Characters.NUMBERS in chosen, alphabet.any(Char::isDigit))
        assertEquals(Characters.SYMBOLS in chosen, alphabet.any { !it.isLetterOrDigit() })
    }

    @Test
    fun startsAsStrongAsTheKeyAndWithoutCharactersThatLookAlike() {
        val alphabet = PasswordGenerator.alphabet(PasswordGenerator.initial)
        assertTrue(PasswordGenerator.LENGTH * log2(alphabet.length.toDouble()) >= 256)
        assertFalse(alphabet.any { it in "0O1lI" })
    }

    @Test
    fun worksWithEveryEncryptedFormat() = combinations.forEach { chosen ->
        val password = PasswordGenerator.create(chosen)
        assertTrue(Archives.isPasswordSupported(SevenZipOptions(), password))
        assertTrue(Archives.isPasswordSupported(ZipOptions(), password))
    }

    @Test
    fun neverRepeats() = assertEquals(1000, List(1000) { PasswordGenerator.create(PasswordGenerator.initial) }.toSet().size)

    @Test
    fun eachNewPasswordHasToBeCopiedAgain() {
        val first = draft.withGeneratedPassword()
        assertEquals(PasswordGenerator.initial, first.generatedFrom)
        assertEquals(first.password, first.repeatedPassword)
        assertEquals(first.password, first.passwordToCopy)
        val copied = first.copy(isPasswordCopied = true)
        assertNull(copied.passwordToCopy)
        val second = copied.withGeneratedPassword(setOf(Characters.NUMBERS))
        assertTrue(second.password.all(Char::isDigit))
        assertEquals(second.password, second.passwordToCopy)
    }

    @Test
    fun onlyCopiesAGeneratedPasswordThatTheArchiveUses() {
        assertNull(draft.copy(password = "typed", repeatedPassword = "typed").passwordToCopy)
        assertNull(draft.withGeneratedPassword().copy(format = ArchiveFormat.TAR_ZST).passwordToCopy)
        assertEquals(draft, draft.withGeneratedPassword().copy(isPasswordCopied = true).withoutPassword())
    }

    @Test
    fun aGeneratedPasswordIsNotPrinted() {
        val generated = draft.withGeneratedPassword()
        assertFalse(generated.password in "$generated")
    }
}
