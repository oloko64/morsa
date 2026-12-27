package io.github.oloko64.morsa.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.oloko64.morsa.compress.ArchiveFormat
import io.github.oloko64.morsa.compress.OptionsCodec
import io.github.oloko64.morsa.engine.CreateOptions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal enum class Picker { SYSTEM, OTHER_APP, ASK }

internal data class Settings(
    val picker: Picker = Picker.SYSTEM,
    val format: ArchiveFormat = ArchiveFormat.SEVEN_ZIP,
    /** Null means Download/Morsa. */
    val folder: Uri? = null,
    val verify: Boolean = true,
    /** Only the formats whose options were changed. */
    val options: Map<ArchiveFormat, CreateOptions> = emptyMap(),
) {
    fun optionsFor(format: ArchiveFormat) = options[format] ?: format.initial
}

private val Context.store by preferencesDataStore("settings", ReplaceFileCorruptionHandler { emptyPreferences() })

internal class SettingsRepository(private val context: Context) {
    val settings: Flow<Settings> = context.store.data.map { read(it) }

    private fun read(stored: Preferences) = Settings(
        picker = Picker.entries.find { it.name == stored[PICKER] } ?: Picker.SYSTEM,
        format = ArchiveFormat.entries.find { it.name == stored[FORMAT] } ?: ArchiveFormat.SEVEN_ZIP,
        folder = stored[FOLDER]?.toUri()?.takeIf(::isWritable),
        verify = stored[VERIFY] ?: true,
        options = buildMap {
            ArchiveFormat.entries.forEach { format -> stored[key(format)]?.let { put(format, OptionsCodec.decode(format, it)) } }
        },
    )

    // Access ends when the user revokes it, deletes the folder, or restores a backup on another phone.
    private fun isWritable(folder: Uri) =
        context.contentResolver.persistedUriPermissions.any { it.uri == folder && it.isWritePermission }

    suspend fun setPicker(picker: Picker) = edit { it[PICKER] = picker.name }

    suspend fun setFormat(format: ArchiveFormat) = edit { it[FORMAT] = format.name }

    suspend fun setVerify(verify: Boolean) = edit { it[VERIFY] = verify }

    suspend fun setFolder(folder: Uri?) {
        val resolver = context.contentResolver
        if (folder != null) resolver.takePersistableUriPermission(folder, FOLDER_FLAGS)
        edit { if (folder == null) it.remove(FOLDER) else it[FOLDER] = folder.toString() }
        resolver.persistedUriPermissions.filter { it.uri != folder }.forEach {
            resolver.releasePersistableUriPermission(it.uri, FOLDER_FLAGS)
        }
    }

    suspend fun saveOptions(format: ArchiveFormat, options: CreateOptions) =
        edit { it[key(format)] = OptionsCodec.encode(options) }

    suspend fun resetOptions(format: ArchiveFormat? = null) = edit { stored ->
        (if (format == null) ArchiveFormat.entries else listOf(format)).forEach { stored.remove(key(it)) }
    }

    private suspend fun edit(change: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.store.edit { change(it) }
    }

    private companion object {
        const val FOLDER_FLAGS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val PICKER = stringPreferencesKey("picker")
        val FORMAT = stringPreferencesKey("format")
        val FOLDER = stringPreferencesKey("folder")
        val VERIFY = booleanPreferencesKey("verify")

        fun key(format: ArchiveFormat) = stringPreferencesKey("options_${format.name}")
    }
}
