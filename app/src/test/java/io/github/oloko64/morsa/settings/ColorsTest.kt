package io.github.oloko64.morsa.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorsTest {
    @Test
    fun offersTheWallpaperOnlyWhereTheSystemSupportsIt() {
        assertTrue(Colors.WALLPAPER in Colors.offered(31))
        assertFalse(Colors.WALLPAPER in Colors.offered(30))
        assertEquals(Colors.entries.size - 1, Colors.offered(30).size)
    }

    @Test
    fun startsWithTheWallpaperOrWithBlueAndYellow() {
        assertEquals(Colors.WALLPAPER, Colors.of(null, 31))
        assertEquals(Colors.BLUE_YELLOW, Colors.of(null, 30))
        assertEquals(Colors.GREEN, Colors.of("GREEN", 30))
        assertEquals("From a newer phone", Colors.BLUE_YELLOW, Colors.of("WALLPAPER", 30))
        assertEquals("From a newer version", Colors.WALLPAPER, Colors.of("GOLD", 31))
    }
}
