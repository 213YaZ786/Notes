package com.yaz.notes.model

import com.yaz.notes.ui.theme.TEXT_SCALES

/**
 * What sits in the dock at the bottom of the notes wall, in order. The
 * stored form is the enum name, so a value written by an older or a newer
 * version is simply dropped rather than breaking the dock.
 */
enum class DockItem { HOME, SEARCH, LAYOUT, LIST, NOTE, SETTINGS }

/**
 * How the system is asked to confirm it is you. BIOMETRIC offers the
 * fingerprint or the face and still accepts the screen code, CODE asks for
 * the screen code alone. Both are the system prompt: Notes never sees and
 * never stores a code.
 */
enum class LockMethod { BIOMETRIC, CODE }

/**
 * Light, dark, or the system's own, as Frontr's ThemeMode:
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/data/settings/SettingsStore.kt#ThemeMode
 * Stored by its name in a settings row (SettingsCodec), so Frontr's @Serializable is not needed.
 */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Everything the user can change. Stored inside the encrypted database. */
data class AppSettings(
    val lockEnabled: Boolean = false,
    val lockMethod: LockMethod = LockMethod.BIOMETRIC,
    val lockTimeoutSeconds: Int = 60,
    val noteTimestamp: NoteTimestamp = NoteTimestamp.DATE_TIME,
    val dockOrder: List<DockItem> = DockItem.entries.toList(),
    /** Zones and floating controls in liquid glass, over a soft light in the wallpaper's colours. */
    val glass: Boolean = true,
    // Frontr's Settings fields themeMode, pureBlack and textScale, with their defaults:
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/data/settings/SettingsStore.kt#Settings
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    /** True black instead of dark grey in dark mode. */
    val pureBlack: Boolean = false,
    /** Multiplier on every text style, one of the steps in ui.theme.TEXT_SCALES. */
    val textScale: Float = 1f,
    /** The buttons of the docks and the top row laid from the other end, never a gesture nor a text. */
    val leftHanded: Boolean = false,
    /** The order of the wall's notes, the pinned ones first in every order. */
    val notesSort: NotesSort = NotesSort(),
    // NotallyX's preference, here 30 days as before it was chosen, 0 never:
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/viewmodel/preference/NotallyXPreferences.kt#autoRemoveDeletedNotesAfterDays
    /** The days the trash keeps a note, one of SettingsCodec.TRASH_DELAYS, 0 for ever. */
    val autoRemoveDeletedNotesAfterDays: Int = NoteRules.TRASH_DAYS,
    // NotallyX's preference, here on by default:
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/viewmodel/preference/NotallyXPreferences.kt#listItemSorting
    /** A list's ticked lines shown at its bottom, their place kept. */
    val autoSortByChecked: Boolean = true,
)

/**
 * Settings live as name and value rows, so adding one never needs a
 * migration. Reading is forgiving: an unknown or damaged value falls back to
 * the default instead of stopping the app. Pure Kotlin.
 */
object SettingsCodec {
    const val LOCK_ENABLED = "lock.enabled"
    const val LOCK_METHOD = "lock.method"
    const val LOCK_TIMEOUT = "lock.timeoutSeconds"
    const val DOCK_ORDER = "dock.order"
    const val NOTE_TIMESTAMP = "notes.timestamp"
    const val GLASS = "look.glass"
    const val THEME_MODE = "look.theme"
    const val PURE_BLACK = "look.pureBlack"
    const val TEXT_SCALE = "look.textScale"
    const val LEFT_HANDED = "look.leftHanded"
    const val NOTES_SORTING = "notes.sorting"
    const val NOTES_SORTING_DIRECTION = "notes.sortingDirection"
    const val AUTO_REMOVE_DELETED_NOTES = "notes.autoRemoveDeletedNotesAfterDays"
    const val AUTO_SORT_BY_CHECKED = "notes.autoSortByChecked"

    /** The delays offered, 0 for never. */
    val TRASH_DELAYS = listOf(7, NoteRules.TRASH_DAYS, 90, 0)

    /**
     * When the app was last put away, on the clock that counts since the
     * phone booted. It is not part of [AppSettings]: nothing on screen shows
     * it, and putting it there would make every trip to the background look
     * like a settings change to everything watching them.
     */
    const val LOCK_LEFT_AT = "lock.leftAt"

    fun decode(rows: Map<String, String>): AppSettings {
        val defaults = AppSettings()
        val enabled = when (rows[LOCK_ENABLED]) {
            "true" -> true
            "false" -> false
            else -> defaults.lockEnabled
        }
        val timeout = rows[LOCK_TIMEOUT]?.toIntOrNull()
            ?.takeIf { it in LockPolicy.TIMEOUTS }
            ?: defaults.lockTimeoutSeconds
        return AppSettings(
            lockEnabled = enabled,
            lockMethod = decodeLockMethod(rows[LOCK_METHOD]),
            lockTimeoutSeconds = timeout,
            noteTimestamp = decodeNoteTimestamp(rows[NOTE_TIMESTAMP]),
            dockOrder = decodeDockOrder(rows[DOCK_ORDER]),
            glass = rows[GLASS] != "false",
            themeMode = decodeThemeMode(rows[THEME_MODE]),
            pureBlack = rows[PURE_BLACK] == "true",
            textScale = decodeTextScale(rows[TEXT_SCALE]),
            leftHanded = rows[LEFT_HANDED] == "true",
            notesSort = decodeNotesSort(rows[NOTES_SORTING], rows[NOTES_SORTING_DIRECTION]),
            // An unknown or damaged value is 30 days, never shorter.
            autoRemoveDeletedNotesAfterDays = rows[AUTO_REMOVE_DELETED_NOTES]?.toIntOrNull()
                ?.takeIf { it in TRASH_DELAYS }
                ?: defaults.autoRemoveDeletedNotesAfterDays,
            autoSortByChecked = rows[AUTO_SORT_BY_CHECKED] != "false",
        )
    }

    /**
     * NotallyX's two sorting rows read, each unknown value as the default.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/viewmodel/preference/NotesSorting.kt#getValue
     * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
     * not ported: put (in app/src/main/java/com/yaz/notes/data/SettingsRepository.kt#setNotesSort)
     * not ported: value (platform: the row's text is read directly)
     */
    fun decodeNotesSort(sortedByName: String?, sortDirectionName: String?): NotesSort {
        val defaultValue = NotesSort()
        val sortedBy = sortedByName?.let { NotesSortBy.fromValue(it) } ?: defaultValue.sortedBy
        val sortDirection =
            SortDirection.entries.firstOrNull { it.name == sortDirectionName } ?: defaultValue.sortDirection
        return NotesSort(sortedBy, sortDirection)
    }

    /**
     * The two rows written, as NotallyX's put.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/viewmodel/preference/NotesSorting.kt#put
     */
    fun encodeNotesSort(value: NotesSort): List<Pair<String, String>> = listOf(
        NOTES_SORTING to value.sortedBy.value,
        NOTES_SORTING_DIRECTION to value.sortDirection.name,
    )

    /**
     * Forgiving on purpose. A name nobody knows is dropped, a repeat is
     * ignored, and anything the stored order leaves out is appended in its
     * normal place. The dock always ends up complete and never empty, so a
     * damaged row cannot hide a button.
     */
    fun decodeDockOrder(raw: String?): List<DockItem> {
        val known = DockItem.entries.associateBy { it.name }
        val out = LinkedHashSet<DockItem>()
        for (name in raw.orEmpty().split(',')) {
            val item = known[name.trim()] ?: continue
            out.add(item)
        }
        out.addAll(DockItem.entries)
        return out.toList()
    }

    /** An unknown or damaged name falls back to the default method. */
    fun decodeLockMethod(raw: String?): LockMethod =
        LockMethod.entries.firstOrNull { it.name == raw?.trim() } ?: AppSettings().lockMethod

    fun encodeLockMethod(method: LockMethod): Pair<String, String> = LOCK_METHOD to method.name

    /** An unknown or damaged name falls back to the default format. */
    fun decodeNoteTimestamp(raw: String?): NoteTimestamp =
        NoteTimestamp.entries.firstOrNull { it.name == raw?.trim() } ?: AppSettings().noteTimestamp

    fun encodeNoteTimestamp(format: NoteTimestamp): Pair<String, String> = NOTE_TIMESTAMP to format.name

    fun encodeGlass(on: Boolean): Pair<String, String> = GLASS to on.toString()

    // The theme, pure black and text size rows, read and written as the rows above.

    /** An unknown or damaged name falls back to the default theme, the system's. */
    fun decodeThemeMode(raw: String?): ThemeMode =
        ThemeMode.entries.firstOrNull { it.name == raw?.trim() } ?: AppSettings().themeMode

    fun encodeThemeMode(mode: ThemeMode): Pair<String, String> = THEME_MODE to mode.name

    fun encodePureBlack(on: Boolean): Pair<String, String> = PURE_BLACK to on.toString()

    // As Frontr's setPureBlack writes its Appearance switch, a row here:
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/settings/SettingsViewModel.kt#setPureBlack
    fun encodeLeftHanded(on: Boolean): Pair<String, String> = LEFT_HANDED to on.toString()

    // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/settings/SettingsViewModel.kt#setPureBlack
    fun encodeAutoSortByChecked(on: Boolean): Pair<String, String> = AUTO_SORT_BY_CHECKED to on.toString()

    /** A step of TEXT_SCALES; anything else, damaged or from another version, reads as the default size. */
    fun decodeTextScale(raw: String?): Float =
        raw?.trim()?.toFloatOrNull()?.takeIf { it in TEXT_SCALES } ?: AppSettings().textScale

    fun encodeTextScale(scale: Float): Pair<String, String> =
        TEXT_SCALE to (if (scale in TEXT_SCALES) scale else AppSettings().textScale).toString()

    fun encodeLockEnabled(enabled: Boolean): Pair<String, String> = LOCK_ENABLED to enabled.toString()

    fun encodeLockTimeout(seconds: Int): Pair<String, String> =
        LOCK_TIMEOUT to (if (seconds in LockPolicy.TIMEOUTS) seconds else AppSettings().lockTimeoutSeconds).toString()

    /** Anything that is not a plain positive number reads as "never". */
    fun decodeLockLeftAt(raw: String?): Long? = raw?.trim()?.toLongOrNull()?.takeIf { it >= 0L }

    fun encodeLockLeftAt(value: Long?): Pair<String, String> =
        LOCK_LEFT_AT to (value?.toString() ?: "")

    fun encodeDockOrder(order: List<DockItem>): Pair<String, String> =
        DOCK_ORDER to decodeDockOrder(order.joinToString(",") { it.name }).joinToString(",") { it.name }
}
