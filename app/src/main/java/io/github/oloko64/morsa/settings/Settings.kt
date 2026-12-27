package io.github.oloko64.morsa.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.net.toUri
import androidx.datastore.core.DataMigration
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.oloko64.morsa.compress.ArchiveFormat
import io.github.oloko64.morsa.compress.OptionsCodec
import io.github.oloko64.morsa.compress.Preset
import io.github.oloko64.morsa.compress.Profile
import io.github.oloko64.morsa.compress.stream
import io.github.oloko64.morsa.engine.CreateOptions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal enum class Theme { SYSTEM, LIGHT, DARK }

internal enum class Colors {
    WALLPAPER, MORSA, BLUE, GREEN, TEAL, PINK, PURPLE, BLUE_YELLOW;

    companion object {
        /** Only Android 12 and later take colors from the wallpaper. */
        fun offered(sdk: Int = Build.VERSION.SDK_INT) = if (sdk >= Build.VERSION_CODES.S) entries else entries - WALLPAPER

        /** A backup can come from a phone that offers more. */
        fun of(name: String?, sdk: Int = Build.VERSION.SDK_INT): Colors {
            val offered = offered(sdk)
            return offered.find { it.name == name } ?: if (WALLPAPER in offered) WALLPAPER else BLUE_YELLOW
        }
    }
}

internal enum class Picker { SYSTEM, OTHER_APP, ASK }

internal data class Settings(
    val theme: Theme = Theme.SYSTEM,
    val colors: Colors = Colors.of(null),
    val picker: Picker = Picker.SYSTEM,
    /** Null means Download/Morsa. */
    val folder: Uri? = null,
    val verify: Boolean = true,
    /** Has every profile. Those that were never used have an empty preset. */
    val lastUsed: Map<Profile, Preset> = Profile.entries.associateWith { Preset() },
)

private val OLD_FORMAT = stringPreferencesKey("format")
private fun oldKey(format: ArchiveFormat) = stringPreferencesKey("options_${format.name}")
private fun formatKey(profile: Profile) = stringPreferencesKey("format_${profile.name}")
private fun optionsKey(profile: Profile, format: ArchiveFormat) = stringPreferencesKey("options_${profile.name}_${format.name}")

/** Earlier versions had one set of defaults, which the user saved by hand. It becomes the start of both profiles. */
internal object ProfilesMigration : DataMigration<Preferences> {
    private val oldKeys = ArchiveFormat.entries.map(::oldKey) + OLD_FORMAT

    override suspend fun shouldMigrate(currentData: Preferences) = oldKeys.any { it in currentData }

    override suspend fun migrate(currentData: Preferences): Preferences = currentData.toMutablePreferences().apply {
        for (profile in Profile.entries) {
            this[OLD_FORMAT]?.let { this[formatKey(profile)] = it }
            for (format in ArchiveFormat.entries.filter { profile == Profile.SINGLE_FILE || !it.isSingleFile }) {
                val options = this[oldKey(format)] ?: continue
                // One thread was the initial value of these formats, not a choice.
                this[optionsKey(profile, format)] =
                    if (format.initial.stream == null) options else options.split(';').filter { it != "threads=1" }.joinToString(";")
            }
        }
        oldKeys.forEach { remove(it) }
    }.toPreferences()

    override suspend fun cleanUp() = Unit
}

private val Context.store by preferencesDataStore(
    "settings", ReplaceFileCorruptionHandler { emptyPreferences() }, { listOf(ProfilesMigration) },
)

internal class SettingsRepository(private val context: Context) {
    val settings: Flow<Settings> = context.store.data.map { read(it) }

    private fun read(stored: Preferences) = Settings(
        theme = Theme.entries.find { it.name == stored[THEME] } ?: Theme.SYSTEM,
        colors = Colors.of(stored[COLORS]),
        picker = Picker.entries.find { it.name == stored[PICKER] } ?: Picker.SYSTEM,
        folder = stored[FOLDER]?.toUri()?.takeIf(::isWritable),
        verify = stored[VERIFY] ?: true,
        lastUsed = Profile.entries.associateWith { profile ->
            Preset(
                ArchiveFormat.entries.find { it.name == stored[formatKey(profile)] } ?: ArchiveFormat.SEVEN_ZIP,
                buildMap {
                    ArchiveFormat.entries.forEach { format ->
                        stored[optionsKey(profile, format)]?.let { put(format, OptionsCodec.decode(format, it)) }
                    }
                },
            )
        },
    )

    // Access ends when the user revokes it, deletes the folder, or restores a backup on another phone.
    private fun isWritable(folder: Uri) =
        context.contentResolver.persistedUriPermissions.any { it.uri == folder && it.isWritePermission }

    suspend fun setTheme(theme: Theme) = edit { it[THEME] = theme.name }

    suspend fun setColors(colors: Colors) = edit { it[COLORS] = colors.name }

    suspend fun setPicker(picker: Picker) = edit { it[PICKER] = picker.name }

    suspend fun setVerify(verify: Boolean) = edit { it[VERIFY] = verify }

    suspend fun setFolder(folder: Uri?) {
        val resolver = context.contentResolver
        if (folder != null) resolver.takePersistableUriPermission(folder, FOLDER_FLAGS)
        edit { if (folder == null) it.remove(FOLDER) else it[FOLDER] = folder.toString() }
        resolver.persistedUriPermissions.filter { it.uri != folder }.forEach {
            resolver.releasePersistableUriPermission(it.uri, FOLDER_FLAGS)
        }
    }

    suspend fun remember(profile: Profile, format: ArchiveFormat, options: CreateOptions) = edit {
        it[formatKey(profile)] = format.name
        it[optionsKey(profile, format)] = OptionsCodec.encode(options)
    }

    suspend fun forget(profile: Profile) = edit { stored ->
        stored.remove(formatKey(profile))
        ArchiveFormat.entries.forEach { stored.remove(optionsKey(profile, it)) }
    }

    private suspend fun edit(change: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.store.edit { change(it) }
    }

    private companion object {
        const val FOLDER_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val THEME = stringPreferencesKey("theme")
        val COLORS = stringPreferencesKey("colors")
        val PICKER = stringPreferencesKey("picker")
        val FOLDER = stringPreferencesKey("folder")
        val VERIFY = booleanPreferencesKey("verify")
    }
}
