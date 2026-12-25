package com.yaz.notes.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import com.yaz.notes.AppGraph
import com.yaz.notes.BuildConfigInfo
import com.yaz.notes.R
import com.yaz.notes.model.SettingsCodec
import com.yaz.notes.data.SettingsRepository
import com.yaz.notes.model.AppSettings
import com.yaz.notes.model.LockMethod
import com.yaz.notes.model.LockPolicy
import com.yaz.notes.model.NoteTimestamp
import com.yaz.notes.model.NotesSort
import com.yaz.notes.model.NotesSortBy
import com.yaz.notes.model.SortDirection
import com.yaz.notes.model.ThemeMode
import com.yaz.notes.ui.theme.TEXT_SCALES
import com.yaz.notes.ui.theme.textScaleLabel
import kotlinx.coroutines.CoroutineScope
import com.yaz.notes.navigation.LocalReadableInset
import com.yaz.notes.navigation.WidthClass
import com.yaz.notes.security.AppLock
import com.yaz.notes.ui.component.ChoiceDialog
import com.yaz.notes.ui.component.FloatingFrame
import com.yaz.notes.ui.component.FloatingTop
import com.yaz.notes.ui.component.SettingsActionTile
import com.yaz.notes.ui.component.SettingsFoldedSections
import com.yaz.notes.ui.component.SettingsHeaderSpacer
import com.yaz.notes.ui.component.SettingsListDetail
import com.yaz.notes.ui.component.SettingsSection
import com.yaz.notes.ui.component.SettingsSectionTitle
import com.yaz.notes.ui.component.SettingsSwitchTile
import com.yaz.notes.ui.component.SettingsTile
import com.yaz.notes.ui.component.SettingsTileGrid
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.provider.Settings
import androidx.lifecycle.compose.LifecycleResumeEffect

private enum class OpenDialog { NONE, TIMESTAMP, LOCK_METHOD, TIMEOUT, THEME, TEXT_SIZE, SORT, TRASH_DELAY }

// Appearance's switches, as Frontr's appearanceTiles: Pure black, not drawn while Light is chosen (the kit leaves a
// tile out of the grid while its enabled is false), then Glass effects. The choices are written through the
// repository, as the other tiles of this screen write theirs.
// https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/settings/SettingsScreen.kt#appearanceTiles
// not ported: the "counts", "compact" and "square" tiles (Frontr's posts and avatars, Notes has neither)
@Composable
private fun appearanceTiles(settings: AppSettings, repository: SettingsRepository, scope: CoroutineScope, context: Context) = listOf(
    SettingsSwitchTile(
        id = "black", name = "Pure black", title = "Pure black", icon = SettingsIcons.Night,
        summary = "Deeper blacks in dark mode. Easier on the battery with OLED screens.",
        checked = settings.pureBlack, enabled = settings.themeMode != ThemeMode.LIGHT,
        onChange = { on -> scope.userWrite(context) { repository.setPureBlack(on) } }
    ),
    SettingsSwitchTile(
        id = "glass", name = stringResource(R.string.settings_glass), title = stringResource(R.string.settings_glass),
        icon = SettingsIcons.AutoAwesome, summary = stringResource(R.string.settings_glass_summary),
        checked = settings.glass, onChange = { on -> scope.userWrite(context) { repository.setGlass(on) } }
    ),
    // Left-handed, off by default: the buttons move, never a gesture nor a text.
    SettingsSwitchTile(
        id = "leftHanded", name = stringResource(R.string.settings_left_handed), title = stringResource(R.string.settings_left_handed),
        icon = ImageVector.vectorResource(R.drawable.ic_swipe_left), summary = stringResource(R.string.settings_left_handed_summary),
        checked = settings.leftHanded, onChange = { on -> scope.userWrite(context) { repository.setLeftHanded(on) } }
    )
)

/**
 * The settings, as tiles: SMS's Settings as it is, on Modules' SettingsTiles. A large centred title folds
 * into the small one as the page scrolls; on a phone the sections are folded one under another and one opens
 * at a time; from a Medium window the sections form a list on the left and the chosen one's page is on the
 * right. A tap or a long press on a tile toggles or opens its choice, never a pane of text (the kit's
 * SettingsTiles); a tile whose parent setting is off is not drawn. The window's width is read with
 * BoxWithConstraints and WidthClass.of, as SMS does.
 *
 * Ported from SMS's SettingsScreen (our own app, same layout and flow: sectionId / openId saved across a
 * turn of the screen, `when (dialog)` for the choices):
 * https://github.com/213YaZ786/SMS/blob/main/app/src/main/java/com/yaz/sms/feature/settings/SettingsScreen.kt
 * and Modules' SettingsTiles (ui/component/SettingsTiles.kt), whose model is AOSP SystemUI's QSTileViewImpl:
 * https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/packages/SystemUI/src/com/android/systemui/qs/tileimpl/QSTileViewImpl.kt
 */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    onDiagnostics: () -> Unit,
    // Where the settings are written: the app's encrypted database; a screenshot test hands in one in memory.
    repository: com.yaz.notes.data.SettingsRepository = AppGraph.settings,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var canLock by remember { mutableStateOf(AppLock.available(context)) }
    var canUseBiometrics by remember { mutableStateOf(AppLock.biometricsAvailable(context)) }
    // Asked again on the way back, from Android's page to set a screen lock among others.
    LifecycleResumeEffect(Unit) {
        canLock = AppLock.available(context)
        canUseBiometrics = AppLock.biometricsAvailable(context)
        onPauseOrDispose {}
    }

    var dialog by rememberSaveable { mutableStateOf(OpenDialog.NONE) }
    var sectionId by rememberSaveable { mutableStateOf("appearance") }
    // On a phone every section starts folded; the one open stays open across a turn of the screen.
    var openId by rememberSaveable { mutableStateOf("") }
    // The page's scroll, held here so a drag on the header drives it: the folded list on a phone, the chosen
    // section's page on a wide window (it starts at the top again for each section).
    val compactScroll = rememberScrollState()
    val detailScroll = rememberSaveable(sectionId, saver = ScrollState.Saver) { ScrollState(0) }

    val appearance = SettingsSection("appearance", stringResource(R.string.settings_appearance), ImageVector.vectorResource(R.drawable.ic_palette))
    val notes = SettingsSection("notes", stringResource(R.string.settings_notes), ImageVector.vectorResource(R.drawable.ic_note))
    val security = SettingsSection("security", stringResource(R.string.settings_security), SettingsIcons.Lock)
    val backup = SettingsSection("backup", stringResource(R.string.settings_backup), ImageVector.vectorResource(R.drawable.ic_export))
    val troubleshooting = SettingsSection("troubleshooting", stringResource(R.string.settings_troubleshooting), ImageVector.vectorResource(R.drawable.ic_bug))
    val sections = listOf(appearance, notes, security, backup, troubleshooting)
    val section = sections.first { it.id == sectionId }
    val openSection = sections.firstOrNull { it.id == openId }

    // The backup actions and their password dialogs (BackupSection.kt).
    val backupTiles = rememberBackupTiles()

    val dateText = timestampLabel(settings.noteTimestamp)
    val methodLabel = lockMethodLabel(settings.lockMethod)
    val timeoutValue = timeoutLabel(settings.lockTimeoutSeconds)
    val hijriNote = stringResource(R.string.settings_timestamp_hijri_summary)
    val noBiometrics = stringResource(R.string.settings_lock_method_none)

    // Every tile of a section, the switches first, then what opens a choice, a page or the log.
    val tiles: Map<SettingsSection, List<SettingsTile>> = mapOf(
        // The switches, then what opens a choice: Theme and Text size as Frontr's Appearance actions
        // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/settings/SettingsScreen.kt#L446-L458
        appearance to appearanceTiles(settings, repository, scope, context) + listOf(
            SettingsActionTile(
                id = "theme", name = "Theme", title = "Theme", icon = SettingsIcons.Brightness,
                value = themeLabel(settings.themeMode), summary = themeLabel(settings.themeMode),
                onClick = { dialog = OpenDialog.THEME }
            ),
            SettingsActionTile(
                id = "textSize", name = "Text size", title = "Text size", icon = SettingsIcons.FormatSize,
                value = textScaleLabel(settings.textScale),
                summary = textScaleLabel(settings.textScale) + ", on top of Android's font size",
                onClick = { dialog = OpenDialog.TEXT_SIZE }
            )
        ),
        // What is about the notes themselves: their order, their date, the trash.
        notes to listOf(
            // NotallyX's notesSorting preference, chosen in a list of its sorts and directions.
            // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/viewmodel/preference/NotesSorting.kt#NotesSortBy
            // not ported: NotesSortBy (in app/src/main/java/com/yaz/notes/model/NotesSorting.kt#NotesSortBy)
            SettingsActionTile(
                id = "sort", name = stringResource(R.string.notes_sorted_by), title = stringResource(R.string.notes_sorted_by),
                icon = ImageVector.vectorResource(R.drawable.ic_sort_by_alpha),
                value = settings.notesSort.getText(), summary = settings.notesSort.getText(),
                onClick = { dialog = OpenDialog.SORT }
            ),
            SettingsActionTile(
                id = "timestamp", name = stringResource(R.string.settings_timestamp_name), title = stringResource(R.string.settings_timestamp),
                icon = SettingsIcons.Schedule, value = dateText,
                summary = if (settings.noteTimestamp == NoteTimestamp.HIJRI) dateText + "\n" + hijriNote else dateText,
                onClick = { dialog = OpenDialog.TIMESTAMP }
            ),
            // NotallyX's autoRemoveDeletedNotesAfterDays, chosen in a list.
            // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/viewmodel/preference/NotallyXPreferences.kt#autoRemoveDeletedNotesAfterDays
            SettingsActionTile(
                id = "trashDelay", name = stringResource(R.string.action_empty_trash),
                title = stringResource(R.string.action_empty_trash),
                icon = ImageVector.vectorResource(R.drawable.ic_delete),
                value = labelFormatter(settings.autoRemoveDeletedNotesAfterDays),
                summary = labelFormatter(settings.autoRemoveDeletedNotesAfterDays),
                onClick = { dialog = OpenDialog.TRASH_DELAY }
            ),
            // NotallyX's listItemSorting, on or off.
            SettingsSwitchTile(
                id = "tickedLast", name = stringResource(R.string.settings_ticked_last), title = stringResource(R.string.settings_ticked_last),
                icon = ImageVector.vectorResource(R.drawable.ic_checklist), summary = stringResource(R.string.settings_ticked_last_summary),
                checked = settings.autoSortByChecked,
                onChange = { on -> scope.userWrite(context) { repository.setAutoSortByChecked(on) } }
            )
        ),
        security to listOfNotNull(
            if (canLock) SettingsSwitchTile(
                id = "lock", name = stringResource(R.string.settings_lock_name), title = stringResource(R.string.settings_lock),
                icon = SettingsIcons.Lock,
                summary = stringResource(R.string.settings_lock_summary),
                checked = settings.lockEnabled,
                onChange = { enabled -> scope.userWrite(context) { repository.setLockEnabled(enabled) } }
            ) else SettingsActionTile(
                // The kit leaves a disabled switch out: without a screen lock the tile opens Android's page to set one.
                id = "lock", name = stringResource(R.string.settings_lock_name), title = stringResource(R.string.settings_lock),
                icon = SettingsIcons.Lock,
                value = stringResource(R.string.settings_lock_unavailable),
                summary = stringResource(R.string.settings_lock_unavailable),
                onClick = { setScreenLock(context) }
            ),
            // What depends on the lock hides with it, as SMS's Relays hide with the encrypted chat off.
            if (settings.lockEnabled) SettingsActionTile(
                id = "method", name = stringResource(R.string.settings_lock_method), title = stringResource(R.string.settings_lock_method),
                icon = SettingsIcons.Fingerprint, value = methodLabel,
                summary = if (canUseBiometrics) methodLabel else methodLabel + "\n" + noBiometrics,
                onClick = { dialog = OpenDialog.LOCK_METHOD }
            ) else null,
            if (settings.lockEnabled) SettingsActionTile(
                id = "timeout", name = stringResource(R.string.settings_timeout_name), title = stringResource(R.string.settings_timeout),
                icon = SettingsIcons.Timer, value = timeoutValue, summary = timeoutValue,
                onClick = { dialog = OpenDialog.TIMEOUT }
            ) else null,
            if (settings.lockEnabled) SettingsActionTile(
                id = "lockNow", name = stringResource(R.string.settings_lock_now), title = stringResource(R.string.settings_lock_now),
                icon = SettingsIcons.Smartphone, value = stringResource(R.string.settings_lock_now_value),
                summary = stringResource(R.string.settings_lock_now_summary),
                onClick = { AppGraph.lock.lockNow() }
            ) else null
        ),
        backup to backupTiles,
        troubleshooting to listOf(
            // For reporting a problem, not for everyday use: the diagnostics screen.
            SettingsActionTile(
                id = "diagnostics", name = stringResource(R.string.diagnostics_title), title = stringResource(R.string.diagnostics_title),
                icon = ImageVector.vectorResource(R.drawable.ic_bug), value = stringResource(R.string.settings_diagnostics_value),
                summary = stringResource(R.string.settings_diagnostics_summary),
                onClick = onDiagnostics
            ),
            // The version opens nothing, so it is no tile: the kit's SettingsTileGrid draws it after the tiles as
            // plain centred text (SettingsTileText, a tile with no onClick), as Frontr's About ends.
            SettingsActionTile(
                id = "version", name = stringResource(R.string.app_name),
                title = stringResource(R.string.app_name) + " " + BuildConfigInfo.VERSION,
                icon = SettingsIcons.Info, value = BuildConfigInfo.VERSION, summary = ""
            )
        )
    )

    // One section's page: its name, then its tiles.
    val page: @Composable (SettingsSection) -> Unit = { which ->
        SettingsSectionTitle(which.title)
        val list = tiles[which].orEmpty()
        if (list.isNotEmpty()) SettingsTileGrid(list)
    }

    // The window decides: a list and a page side by side from Medium up, as a phone held upright
    // keeps one page. The panes take the whole width, so the readable inset is dropped.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = WidthClass.of(maxWidth) != WidthClass.COMPACT
        CompositionLocalProvider(LocalReadableInset provides if (wide) 0.dp else LocalReadableInset.current) {
            // The title never moves (no scroll behaviour), the sections fade under it (softEdge); no back arrow, the
            // system back leaves (NotesRoot's BackHandler); no large title (Frontr's point 50).
            // Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/settings/SettingsScreen.kt#SettingsScreen
            // not ported: the rest of Frontr's SettingsScreen (its feeds, accounts, refresh, updates and notification
            // tiles, the dock's padding), keepPlaceTile, sectionTiles, updatesLabel, autoDownloadLabel,
            // keepLabel, RefreshDialog, startTabLabel, intervalLabel, redditLinksEnabled,
            // openNotificationSettings, openLinkSettings (Reddit's settings, which Notes has none of).
            // appearanceTiles and themeLabel are ported above and below.
            FloatingFrame(
                bottom = 0.dp,
                scroll = if (wide) detailScroll else compactScroll,
                softEdge = true,
                // "Settings" small and centred on the top line: the sections start 16 dp under it.
                top = { FloatingTop(stringResource(R.string.settings_title)) }
            ) { padding ->
                if (wide) {
                    SettingsListDetail(
                        // SettingsListDetail adds its own 24 dp: 8 dp less in the header gives the 16.
                        padding = PaddingValues(top = (padding.calculateTopPadding() - 8.dp).coerceAtLeast(0.dp)),
                        sections = sections,
                        section = section,
                        onSection = { sectionId = it.id },
                        detailScroll = detailScroll,
                        detail = { page(section) }
                    )
                } else {
                    // Scrolls at full width, rows pushed in by the readable inset, so the
                    // margins of a tablet scroll like the rest.
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(compactScroll)
                            .padding(horizontal = LocalReadableInset.current)
                    ) {
                        SettingsHeaderSpacer(padding)
                        Spacer(Modifier.height(16.dp))
                        SettingsFoldedSections(sections, open = openSection, onOpen = { openId = it?.id.orEmpty() }) { which ->
                            val list = tiles[which].orEmpty()
                            if (list.isNotEmpty()) SettingsTileGrid(list)
                        }
                        Spacer(Modifier.height(24.dp))
                        Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
                    }
                }
            }
        }
    }

    when (dialog) {
        OpenDialog.TIMESTAMP -> ChoiceDialog(
            title = stringResource(R.string.settings_timestamp),
            options = NoteTimestamp.entries.map { it to timestampLabel(it) },
            selected = settings.noteTimestamp,
            onPick = { format -> scope.userWrite(context) { repository.setNoteTimestamp(format) } },
            onDismiss = { dialog = OpenDialog.NONE }
        )
        OpenDialog.LOCK_METHOD -> ChoiceDialog(
            title = stringResource(R.string.settings_lock_method),
            // The biometric choice is only offered when a fingerprint or a face is enrolled. The code always
            // works, since the lock itself is only offered when the phone has a screen lock.
            options = LockMethod.entries
                .filter { it == LockMethod.CODE || canUseBiometrics }
                .map { it to lockMethodLabel(it) },
            selected = settings.lockMethod,
            text = if (canUseBiometrics) null else noBiometrics,
            onPick = { method -> scope.userWrite(context) { repository.setLockMethod(method) } },
            onDismiss = { dialog = OpenDialog.NONE }
        )
        OpenDialog.TIMEOUT -> ChoiceDialog(
            title = stringResource(R.string.settings_timeout),
            options = LockPolicy.TIMEOUTS.map { it to timeoutLabel(it) },
            selected = settings.lockTimeoutSeconds,
            onPick = { seconds -> scope.userWrite(context) { repository.setLockTimeout(seconds) } },
            onDismiss = { dialog = OpenDialog.NONE }
        )
        // Frontr's two Appearance choices, on the kit's ChoiceDialog as there:
        // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/settings/SettingsScreen.kt#L667-L680
        OpenDialog.THEME -> ChoiceDialog(
            title = "Theme",
            options = ThemeMode.entries.map { it to themeLabel(it) },
            selected = settings.themeMode,
            onPick = { mode -> scope.userWrite(context) { repository.setTheme(mode) } },
            onDismiss = { dialog = OpenDialog.NONE }
        )
        OpenDialog.TEXT_SIZE -> ChoiceDialog(
            title = "Text size",
            options = TEXT_SCALES.map { it to textScaleLabel(it) },
            selected = settings.textScale,
            onPick = { scale -> scope.userWrite(context) { repository.setTextScale(scale) } },
            onDismiss = { dialog = OpenDialog.NONE }
        )
        // NotallyX's notesSorting choices: a sort with its direction, a colour has one.
        // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/viewmodel/preference/NotesSorting.kt#NotesSort
        // not ported: fromValue (in app/src/main/java/com/yaz/notes/model/NotesSorting.kt#fromValue), NotesSortBy (in app/src/main/java/com/yaz/notes/model/NotesSorting.kt#NotesSortBy)
        OpenDialog.SORT -> ChoiceDialog(
            title = stringResource(R.string.notes_sorted_by),
            options = listOf(
                NotesSort(NotesSortBy.MODIFIED_DATE, SortDirection.DESC),
                NotesSort(NotesSortBy.MODIFIED_DATE, SortDirection.ASC),
                NotesSort(NotesSortBy.CREATION_DATE, SortDirection.DESC),
                NotesSort(NotesSortBy.CREATION_DATE, SortDirection.ASC),
                NotesSort(NotesSortBy.TITLE, SortDirection.ASC),
                NotesSort(NotesSortBy.TITLE, SortDirection.DESC),
                NotesSort(NotesSortBy.COLOR, SortDirection.ASC),
            ).map { it to it.getText() },
            selected = settings.notesSort,
            onPick = { value -> scope.userWrite(context) { repository.setNotesSort(value) } },
            onDismiss = { dialog = OpenDialog.NONE }
        )
        // NotallyX's autoRemoveDeletedNotesAfterDays, on the kit's ChoiceDialog as Frontr's two choices above:
        // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/settings/SettingsScreen.kt#L667-L680
        OpenDialog.TRASH_DELAY -> ChoiceDialog(
            title = stringResource(R.string.action_empty_trash),
            options = SettingsCodec.TRASH_DELAYS.map { it to labelFormatter(it) },
            selected = settings.autoRemoveDeletedNotesAfterDays,
            onPick = { days -> scope.userWrite(context) { repository.save(days) } },
            onDismiss = { dialog = OpenDialog.NONE }
        )
        OpenDialog.NONE -> Unit
    }
}

// NotallyX's NotesSort.getText.
// https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/viewmodel/preference/NotesSorting.kt#NotesSort
// not ported: fromValue (in app/src/main/java/com/yaz/notes/model/NotesSorting.kt#fromValue), NotesSortBy (in app/src/main/java/com/yaz/notes/model/NotesSorting.kt#NotesSortBy)
@Composable
private fun NotesSort.getText(): String {
    val ascending = sortDirection == SortDirection.ASC
    val textResId = when (sortedBy) {
        NotesSortBy.TITLE -> if (ascending) R.string.title_ascending else R.string.title_descending
        NotesSortBy.CREATION_DATE -> if (ascending) R.string.creation_date_ascending else R.string.creation_date_descending
        NotesSortBy.MODIFIED_DATE -> if (ascending) R.string.modified_date_ascending else R.string.modified_date_descending
        NotesSortBy.COLOR -> R.string.color
    }
    return stringResource(textResId)
}

// NotallyX's labelFormatter of its AutoEmptyBin setting.
// https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/main/fragment/settings/SettingsFragment.kt#L446-L449
@Composable
private fun labelFormatter(v: Int): String =
    if (v == 0) stringResource(R.string.off)
    else pluralStringResource(R.plurals.days, v, v)

// Android's recipe when no credential is enrolled (BIOMETRIC_ERROR_NONE_ENROLLED): its own page to create one, asked
// for what the app's lock accepts (BiometricGate). The security settings where a phone has no such page.
// https://developer.android.com/identity/sign-in/biometric-auth
private fun setScreenLock(context: Context) {
    val enrollIntent = Intent(Settings.ACTION_BIOMETRIC_ENROLL).apply {
        putExtra(
            Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED,
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL,
        )
    }
    try {
        context.startActivity(enrollIntent)
    } catch (e: ActivityNotFoundException) {
        context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
    }
}

// https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/settings/SettingsScreen.kt#themeLabel
private fun themeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.SYSTEM -> "Same as the system"
    ThemeMode.LIGHT -> "Light"
    ThemeMode.DARK -> "Dark"
}

@Composable
private fun lockMethodLabel(method: LockMethod): String = when (method) {
    LockMethod.BIOMETRIC -> stringResource(R.string.settings_lock_method_biometric)
    LockMethod.CODE -> stringResource(R.string.settings_lock_method_code)
}

@Composable
private fun timestampLabel(format: NoteTimestamp): String = when (format) {
    NoteTimestamp.OFF -> stringResource(R.string.settings_timestamp_off)
    NoteTimestamp.DATE_TIME -> stringResource(R.string.settings_timestamp_date_time)
    NoteTimestamp.NUMERIC -> stringResource(R.string.settings_timestamp_numeric)
    NoteTimestamp.RELATIVE -> stringResource(R.string.settings_timestamp_relative)
    NoteTimestamp.HIJRI -> stringResource(R.string.settings_timestamp_hijri)
}

@Composable
private fun timeoutLabel(seconds: Int): String = when {
    seconds == 0 -> stringResource(R.string.timeout_immediately)
    seconds < 60 -> pluralStringResource(R.plurals.timeout_seconds, seconds, seconds)
    else -> pluralStringResource(R.plurals.timeout_minutes, seconds / 60, seconds / 60)
}

/**
 * The tiles' icons that Notes has no drawable for: Google's Material Icons, filled style, 24 dp grid,
 * Apache License 2.0 (https://github.com/google/material-design-icons), the paths as our SMS app keeps them
 * (app/src/main/java/com/yaz/sms/ui/icon/AppIcons.kt, https://github.com/213YaZ786/SMS) and Contacts for the
 * fingerprint (app/src/main/java/com/yaz/contacts/ui/icon/AppIcons.kt, https://github.com/213YaZ786/Contacts).
 * Built from a path string with PathParser, as AppIcons.build does.
 */
private object SettingsIcons {
    val Lock: ImageVector by lazy {
        build("Lock", "M18 8h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6v2H6c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V10c0-1.1-.9-2-2-2zm-6 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2zm3.1-9H8.9V6c0-1.71 1.39-3.1 3.1-3.1 1.71 0 3.1 1.39 3.1 3.1v2z")
    }

    val Schedule: ImageVector by lazy {
        build(
            "Schedule",
            "M11.99 2C6.47 2 2 6.48 2 12s4.47 10 9.99 10C17.52 22 22 17.52 22 12S17.52 2 11.99 2zM12 20c-4.42 0-8-3.58-8-8" +
                "s3.58-8 8-8 8 3.58 8 8-3.58 8-8 8zM12.5 7H11v6l5.25 3.15.75-1.23-4.5-2.67z"
        )
    }

    val Timer: ImageVector by lazy {
        build(
            "Timer",
            "M19.03,7.39l1.42-1.42c-0.43-0.51-0.9-0.99-1.41-1.41l-1.42,1.42C16.07,4.74,14.12,4,12,4c-4." +
                "97,0-9,4.03-9,9 c0,4.97,4.02,9,9,9s9-4.03,9-9C21,10.88,20.26,8.93,19.03,7.39z M13,14h-2V8h" +
                "2V14zM9 1h6v2H9z"
        )
    }

    val AutoAwesome: ImageVector by lazy {
        build("AutoAwesome", "M19 9l1.25-2.75L23 5l-2.75-1.25L19 1l-1.25 2.75L15 5l2.75 1.25L19 9zm-7.5.5L9 4 6.5 9.5 1 12l5.5 2.5L9 20l2.5-5.5L17 12l-5.5-2.5zM19 15l-1.25 2.75L15 19l2.75 1.25L19 23l1.25-2.75L23 19l-2.75-1.25L19 15z")
    }

    val Info: ImageVector by lazy {
        build(
            "Info",
            "M11,7h2v2h-2zM11,11h2v6h-2zM12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10" +
                "S17.52,2 12,2zM12,20c-4.41,0 -8,-3.59 -8,-8s3.59,-8 8,-8 8,3.59 8,8 -3.59,8 -8,8z"
        )
    }

    // Theme, Text size and Pure black: Frontr's SettingsIcons paths (Material Icons brightness_6, format_size,
    // dark_mode), as they are there:
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/settings/SettingsIcons.kt#Brightness
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/settings/SettingsIcons.kt#FormatSize
    // https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/feature/settings/SettingsIcons.kt#Night
    val Brightness: ImageVector by lazy {
        build("Brightness", "M20 15.31L23.31 12 20 8.69V4h-4.69L12 .69 8.69 4H4v4.69L.69 12 4 15.31V20h4.69L12 23.31 15.31 20H20v-4.69zM12 18V6c3.31 0 6 2.69 6 6s-2.69 6-6 6z")
    }

    val FormatSize: ImageVector by lazy { build("FormatSize", "M9 4v3h5v12h3V7h5V4H9zm-6 8h3v7h3v-7h3V9H3v3z") }

    val Night: ImageVector by lazy {
        build(
            "Night",
            "M12,3c-4.97,0-9,4.03-9,9s4.03,9,9,9s9-4.03,9-9c0-0.46-0.04-0.92-0.1-1.36c-0.98,1.37-2.58,2.26-4.4,2.26 c-2.98,0-5.4-2.42-5.4-5.4c0-1.81,0.89-3.42,2.26-4.4C12.92,3.04,12.46,3,12,3L12,3z"
        )
    }

    val Smartphone: ImageVector by lazy {
        build("Smartphone", "M17 1.01 7 1c-1.1 0-2 .9-2 2v18c0 1.1.9 2 2 2h10c1.1 0 2-.9 2-2V3c0-1.1-.9-1.99-2-1.99zM17 19H7V5h10v14z")
    }

    val Fingerprint: ImageVector by lazy {
        build(
            "Fingerprint",
            "M17.81 4.47c-.08 0-.16-.02-.23-.06C15.66 3.42 14 3 12.01 3c-1.98 0-3.86.47-5.57 1.41-.24.13-.54.04-.68-.2-.13-.24-.04-.55.2-.68C7.82 2.52 9.86 2 12.01 2c2.13 0 3.99.47 6.03 1.52.25.13.34.43.21.67-.09.18-.26.28-.44.28zM3.5 9.72c-.1 0-.2-.03-.29-.09-.23-.16-.28-.47-.12-.7.99-1.4 2.25-2.5 3.75-3.27C9.98 4.04 14 4.03 17.15 5.65c1.5.77 2.76 1.86 3.75 3.25.16.22.11.54-.12.7-.23.16-.54.11-.7-.12-.9-1.26-2.04-2.25-3.39-2.94-2.87-1.47-6.54-1.47-9.4.01-1.36.7-2.5 1.7-3.4 2.96-.08.14-.23.21-.39.21zm6.25 12.07c-.13 0-.26-.05-.35-.15-.87-.87-1.34-1.43-2.01-2.64-.69-1.23-1.05-2.73-1.05-4.34 0-2.97 2.54-5.39 5.66-5.39s5.66 2.42 5.66 5.39c0 .28-.22.5-.5.5s-.5-.22-.5-.5c0-2.42-2.09-4.39-4.66-4.39-2.57 0-4.66 1.97-4.66 4.39 0 1.44.32 2.77.93 3.85.64 1.15 1.08 1.64 1.85 2.42.19.2.19.51 0 .71-.11.1-.24.15-.37.15zm7.17-1.85c-1.19 0-2.24-.3-3.1-.89-1.49-1.01-2.38-2.65-2.38-4.39 0-.28.22-.5.5-.5s.5.22.5.5c0 1.41.72 2.74 1.94 3.56.71.48 1.54.71 2.54.71.24 0 .64-.03 1.04-.1.27-.05.53.13.58.41.05.27-.13.53-.41.58-.57.11-1.07.12-1.21.12zM14.91 22c-.04 0-.09-.01-.13-.02-1.59-.44-2.63-1.03-3.72-2.1-1.4-1.39-2.17-3.24-2.17-5.22 0-1.62 1.38-2.94 3.08-2.94 1.7 0 3.08 1.32 3.08 2.94 0 1.07.93 1.94 2.08 1.94s2.08-.87 2.08-1.94c0-3.77-3.25-6.83-7.25-6.83-2.84 0-5.44 1.58-6.61 4.03-.39.81-.59 1.76-.59 2.8 0 .78.07 2.01.67 3.61.1.26-.03.55-.29.64-.26.1-.55-.04-.64-.29-.49-1.31-.73-2.61-.73-3.96 0-1.2.23-2.29.68-3.24 1.33-2.79 4.28-4.6 7.51-4.6 4.55 0 8.25 3.51 8.25 7.83 0 1.62-1.38 2.94-3.08 2.94s-3.08-1.32-3.08-2.94c0-1.07-.93-1.94-2.08-1.94s-2.08.87-2.08 1.94c0 1.71.66 3.31 1.87 4.51.95.94 1.86 1.46 3.27 1.85.27.07.42.35.35.61-.05.23-.26.38-.47.38z"
        )
    }

    // SMS's AppIcons.build (https://github.com/213YaZ786/SMS, app/src/main/java/com/yaz/sms/ui/icon/AppIcons.kt).
    private fun build(name: String, pathData: String): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            addPath(
                pathData = PathParser().parsePathString(pathData).toNodes(),
                fill = SolidColor(Color.Black)
            )
        }.build()
}
