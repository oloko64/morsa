package io.github.oloko64.morsa.settings

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfilesMigrationTest {
    private fun text(key: String) = stringPreferencesKey(key)

    @Test
    fun oldDefaultsBecomeTheStartOfBothProfiles() = runBlocking {
        val old = preferencesOf(
            text("format") to "TAR_ZST", text("options_TAR_ZST") to "level=9;threads=1;long=false",
            text("options_SEVEN_ZIP") to "level=7;threads=1", text("options_XZ") to "level=8;threads=4", booleanPreferencesKey("verify") to false,
        )
        assertTrue(ProfilesMigration.shouldMigrate(old))
        val migrated = ProfilesMigration.migrate(old)
        assertEquals(
            preferencesOf(
                text("format_SINGLE_FILE") to "TAR_ZST", text("options_SINGLE_FILE_TAR_ZST") to "level=9;long=false",
                text("options_SINGLE_FILE_SEVEN_ZIP") to "level=7;threads=1", text("options_SINGLE_FILE_XZ") to "level=8;threads=4",
                text("format_GROUP") to "TAR_ZST", text("options_GROUP_TAR_ZST") to "level=9;long=false",
                text("options_GROUP_SEVEN_ZIP") to "level=7;threads=1", booleanPreferencesKey("verify") to false,
            ),
            migrated,
        )
        assertFalse(ProfilesMigration.shouldMigrate(migrated))
        assertFalse(ProfilesMigration.shouldMigrate(emptyPreferences()))
    }
}
