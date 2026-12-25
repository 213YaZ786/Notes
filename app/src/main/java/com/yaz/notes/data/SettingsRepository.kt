package com.yaz.notes.data

import com.yaz.notes.data.db.NotesDatabase
import com.yaz.notes.data.db.SettingEntity
import com.yaz.notes.model.AppSettings
import com.yaz.notes.model.DockItem
import com.yaz.notes.model.LockMethod
import com.yaz.notes.model.NoteTimestamp
import com.yaz.notes.model.NotesSort
import com.yaz.notes.model.SettingsCodec
import com.yaz.notes.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class SettingsRepository(database: NotesDatabase) {

    private val dao = database.settings()

    val settings: Flow<AppSettings> = dao.observeAll().map { rows -> decode(rows) }

    suspend fun current(): AppSettings = decode(dao.all())

    suspend fun setLockEnabled(enabled: Boolean) = put(SettingsCodec.encodeLockEnabled(enabled))

    suspend fun setLockMethod(method: LockMethod) = put(SettingsCodec.encodeLockMethod(method))

    suspend fun setLockTimeout(seconds: Int) = put(SettingsCodec.encodeLockTimeout(seconds))

    suspend fun setNoteTimestamp(format: NoteTimestamp) =
        put(SettingsCodec.encodeNoteTimestamp(format))

    suspend fun setGlass(on: Boolean) = put(SettingsCodec.encodeGlass(on))

    // Appearance's theme, pure black and text size, as Frontr's SettingsViewModel sets them, written as a row here:
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/settings/SettingsViewModel.kt#setTheme
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/settings/SettingsViewModel.kt#setPureBlack
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/settings/SettingsViewModel.kt#setTextScale
    suspend fun setTheme(mode: ThemeMode) = put(SettingsCodec.encodeThemeMode(mode))

    suspend fun setPureBlack(enabled: Boolean) = put(SettingsCodec.encodePureBlack(enabled))

    suspend fun setTextScale(scale: Float) = put(SettingsCodec.encodeTextScale(scale))

    // Left-handed, a switch of Appearance written as setPureBlack's:
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/settings/SettingsViewModel.kt#setPureBlack
    suspend fun setLeftHanded(enabled: Boolean) = put(SettingsCodec.encodeLeftHanded(enabled))

    // Ticked lines last, a switch written as setPureBlack's:
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/settings/SettingsViewModel.kt#setPureBlack
    suspend fun setAutoSortByChecked(enabled: Boolean) = put(SettingsCodec.encodeAutoSortByChecked(enabled))

    // NotallyX's put, its two rows.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/viewmodel/preference/NotesSorting.kt#put
    suspend fun setNotesSort(value: NotesSort) = SettingsCodec.encodeNotesSort(value).forEach { put(it) }

    // NotallyX's save of its autoRemoveDeletedNotesAfterDays preference, a row here.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/viewmodel/preference/Preference.kt#save
    // not ported: sharedPreferences, edit, cachedValue, isCached, getData (platform: rows in the database)
    suspend fun save(autoRemoveDeletedNotesAfterDays: Int) {
        val value = autoRemoveDeletedNotesAfterDays.toString()
        put(SettingsCodec.AUTO_REMOVE_DELETED_NOTES to value)
    }

    suspend fun setDockOrder(order: List<DockItem>) = put(SettingsCodec.encodeDockOrder(order))

    /**
     * The departure time survives the process being killed, which is the
     * whole point: swiping the app out of the recents list kills it, and
     * without this the timeout was never honoured once.
     */
    suspend fun lockLeftAt(): Long? = SettingsCodec.decodeLockLeftAt(
        dao.all().firstOrNull { it.name == SettingsCodec.LOCK_LEFT_AT }?.value,
    )

    suspend fun setLockLeftAt(value: Long?) = put(SettingsCodec.encodeLockLeftAt(value))

    private suspend fun put(pair: Pair<String, String>) =
        dao.put(SettingEntity(name = pair.first, value = pair.second))

    private fun decode(rows: List<SettingEntity>): AppSettings =
        SettingsCodec.decode(rows.associate { it.name to it.value })
}
