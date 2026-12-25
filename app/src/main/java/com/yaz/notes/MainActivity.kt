package com.yaz.notes

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DrawerDefaults
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import com.yaz.notes.ui.glass.LocalGlass
import com.yaz.notes.ui.component.LocalLeftHanded
import com.yaz.notes.ui.glass.glassGround
import com.yaz.notes.ui.glass.glassZone
import com.yaz.notes.ui.glass.rememberGlassLook
import android.content.Intent
import com.yaz.notes.core.SharedNote
import com.yaz.notes.core.generateBaseNote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import com.yaz.notes.model.ThemeMode
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LoadingIndicator
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import android.view.View
import android.view.ViewTreeObserver.OnPreDrawListener
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yaz.notes.diagnostics.Diagnostics
import com.yaz.notes.diagnostics.DiagnosticsScreen
import com.yaz.notes.model.AppSettings
import com.yaz.notes.model.Folder
import com.yaz.notes.model.NoteType
import androidx.compose.runtime.retain.RetainedValuesStoreRegistry
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.retain.retainRetainedValuesStoreRegistry
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.LocalContext
import com.yaz.notes.ui.KeptPage
import com.yaz.notes.ui.userWrite
import com.yaz.notes.ui.LockScreen
import com.yaz.notes.ui.SettingsScreen
import com.yaz.notes.ui.notes.NoteEditorScreen
import com.yaz.notes.ui.notes.NoteMoves
import com.yaz.notes.ui.notes.NotesListScreen
import com.yaz.notes.ui.theme.NotesTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    /** Set once the settings are read, or could not be: the splash screen has nothing left to wait for. */
    private var loaded = false

    /**
     * The system's splash screen stays until [keepOnScreenCondition] is false: no frame is drawn before. Asked before
     * each frame, the listener takes itself off the first time it lets one through. For minSdk 31, the platform's own
     * splash, as androidx core-splashscreen writes it (Android's splash screen guide, "keep it on-screen longer"):
     * https://raw.githubusercontent.com/androidx/androidx/androidx-main/core/core-splashscreen/src/main/java/androidx/core/splashscreen/SplashScreen.kt#setKeepOnScreenCondition
     * not ported: splashScreenWaitPredicate (platform: the condition is read straight from the parameter)
     * not ported: mSplashScreenViewProvider, dispatchOnExitAnimation (platform: the system dismisses its own splash)
     */
    private fun setKeepOnScreenCondition(keepOnScreenCondition: () -> Boolean) {
        val contentView = findViewById<View>(android.R.id.content)
        val observer = contentView.viewTreeObserver
        observer.addOnPreDrawListener(
            object : OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (keepOnScreenCondition()) {
                        return false
                    }
                    contentView.viewTreeObserver.removeOnPreDrawListener(this)
                    return true
                }
            },
        )
    }

    /** The share or shortcut not yet opened: it waits while the app is opening or locked. */
    private var waiting by mutableStateOf<Intent?>(null)

    /**
     * What a new note is asked with, NotallyX's actions taken in EditActivity and its own for the icon's shortcuts.
     * Never one brought back from Recents.
     * https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditActivity.kt#L219-L224
     * (GPL-3.0, Philipp Kesseler and NotallyX's authors)
     * not ported: ACTION_VIEW (platform: no file viewed here)
     */
    private fun receive(intent: Intent) {
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        when (intent.action) {
            Intent.ACTION_SEND,
            Intent.ACTION_SEND_MULTIPLE,
            ACTION_NEW_NOTE,
            ACTION_NEW_LIST -> waiting = intent
        }
    }

    // A sender may ask for the activity already there: its share is taken as a first one.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditActivity.kt#onNewIntent
    // not ported: getLongExtra, EXTRA_SELECTED_BASE_NOTE (platform: no note opened from outside)
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receive(intent)
    }

    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditActivity.kt#onSaveInstanceState
    // not ported: saveNote, isModified, putLong (in app/src/main/java/com/yaz/notes/ui/notes/NoteEditorScreen.kt#NoteEditorScreen)
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(WAITING, waiting != null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Hides notes from screenshots, screen recording and the recents
        // preview. Always on for now. Roadmap task 19 turns it into a
        // setting that stays on by default.
        // The debug build only lets screens be captured, so they can be checked on the
        // emulator (screencap and screen tests); the release always hides them.
        val debuggable = applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (!debuggable) window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE,
        )
        // Kept on the splash screen while the settings are read, as Now in Android keeps it while its UI state loads:
        // https://raw.githubusercontent.com/android/nowinandroid/main/app/src/main/kotlin/com/google/samples/apps/nowinandroid/MainActivity.kt#onCreate
        // not ported: installSplashScreen (platform: minSdk 31 shows the splash)
        // not ported: themeSettings, uiState, enableEdgeToEdge, setContent (in app/src/main/java/com/yaz/notes/MainActivity.kt#onCreate)
        // not ported: forYouDeepLinkMatcher, rememberNiaAppState, analyticsHelper (platform: no links, network, analytics)
        setKeepOnScreenCondition { !loaded }
        // The theme is set inside NotesApp, once the stored settings are read.
        // A share or a shortcut: read once, and again after a turn or a kill only while it still waits.
        if (savedInstanceState == null || savedInstanceState.getBoolean(WAITING)) receive(intent)
        setContent {
            NotesApp(onLoaded = { loaded = true }, waiting = { waiting }, used = { waiting = null })
        }
        if (savedInstanceState == null) {
            val sinceStart = SystemClock.uptimeMillis() - Process.getStartUptimeMillis()
            Diagnostics.log.info("start", "process to activity $sinceStart ms")
        }
    }

    override fun onStart() {
        super.onStart()
        AppGraph.lock.onForeground()
    }

    override fun onStop() {
        super.onStop()
        // Before anything else: whatever is being typed reaches the disk.
        AppGraph.flushPendingWrite()
        val leftAt = AppGraph.lock.onBackground()
        if (leftAt != null) {
            // appScope, because the activity may be gone before this lands.
            AppGraph.appScope.launch {
                try {
                    AppGraph.settings.setLockLeftAt(leftAt)
                } catch (e: Exception) {
                    Diagnostics.log.error("lock", "writing the departure time", e)
                }
            }
        }
    }
}

private sealed interface SettingsState {
    data object Loading : SettingsState

    data object Failed : SettingsState

    data class Ready(val settings: AppSettings) : SettingsState
}

// Renamed from AmehrugApp, same code; naming as in https://github.com/213YaZ786/SMS (MainActivity.kt).
@Composable
private fun NotesApp(onLoaded: () -> Unit, waiting: () -> Intent?, used: () -> Unit) {
    // Each Try again is a new attempt: the key starts the reading over.
    var attempt by rememberSaveable { androidx.compose.runtime.mutableIntStateOf(0) }
    // Retained, so a screen made again starts from the settings already read and never shows the opening page again.
    // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/runtime/runtime-retain/src/commonMain/kotlin/androidx/compose/runtime/retain/Retain.kt#retain
    val read = retain { mutableStateOf<SettingsState>(SettingsState.Loading) }
    val state by read
    // Opening the database happens here, off the main thread.
    LaunchedEffect(attempt) {
        if (read.value !is SettingsState.Ready) read.value = SettingsState.Loading
        try {
            // Read once, then wiped: a window granted by a departure time
            // is spent the moment it is used, so a process killed while in
            // front cannot leave an old one lying around to be reused.
            val restored = AppGraph.settings.lockLeftAt()
            AppGraph.lock.restore(restored)
            if (restored != null) AppGraph.settings.setLockLeftAt(null)
            AppGraph.settings.settings.collect { settings ->
                AppGraph.lock.onSettings(settings)
                read.value = SettingsState.Ready(settings)
            }
        } catch (cancel: CancellationException) {
            // Leaving the screen cancels the coroutine, and
            // CancellationException is an Exception. Caught below it would
            // be reported as a failure and would break the cancellation.
            throw cancel
        } catch (e: Exception) {
            Diagnostics.log.error("settings", "reading settings", e)
            read.value = SettingsState.Failed
        }
    }
    // Ready or Failed releases the splash screen, at once on a screen made again, the state being retained.
    if (state != SettingsState.Loading) SideEffect(onLoaded)
    val locked by AppGraph.lock.locked.collectAsState()
    // What the pages saved and retained, held above the lock: unlocked, the user is back in the note, its text, undo
    // and cursor with it. While locked nothing of the notes is composed.
    val places = rememberSaveableStateHolder()
    val values = retainRetainedValuesStoreRegistry()

    // Until the settings are read, their defaults: the system's night, the normal size, glass on.
    val settings = (state as? SettingsState.Ready)?.settings ?: AppSettings()
    NotesSurface(settings) {
    when (val current = state) {
        SettingsState.Loading -> MessageScreen(stringResource(R.string.opening))
        // Nothing else is shown when the settings cannot be read: the lock
        // state is unknown, so the notes stay hidden.
        SettingsState.Failed -> FailedScreen(onRetry = { attempt++ })
        is SettingsState.Ready ->
            if (locked) {
                LockScreen(
                    method = current.settings.lockMethod,
                    onUnlocked = { AppGraph.lock.unlock() },
                )
            } else {
                KeptPage(places, values, ROOT) { NotesRoot(current.settings, values, waiting(), used) }
            }
    }
    }
}

/**
 * The frame every screen of Notes draws in: the theme chosen in Settings (Theme, Pure black, Text size), glass over
 * Material You, and the page's ground with its ambient light under everything. The theme is resolved and handed to
 * NotesTheme as Frontr's MainActivity resolves its ThemeMode and passes the stored settings to FrontrTheme:
 * https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/MainActivity.kt#MainActivity
 * Its own function, so the tests draw the app's frame from stored settings (SettingsBothWaysTest) and every picture
 * through it (ScreenshotBase), [dynamicColor] off there for a fixed palette, as NotesTheme takes it.
 * not ported: onCreate (Notes' own above keeps its window flags), onNewIntent, receive (Frontr's Reddit links,
 * Notes opens none), koinInject (NotesApp reads the settings from the database), DisplayPrefs (posts only)
 */
@Composable
internal fun NotesSurface(settings: AppSettings, dynamicColor: Boolean = true, content: @Composable () -> Unit) {
    val dark = when (settings.themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    // Status and navigation bar icons follow the app's theme, not only
    // the system's, so a forced light theme keeps dark icons.
    val activity = LocalActivity.current as? ComponentActivity
    DisposableEffect(dark) {
        activity?.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark },
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT) { dark }
        )
        onDispose { }
    }

    NotesTheme(
        darkTheme = dark,
        dynamicColor = dynamicColor,
        pureBlack = settings.pureBlack,
        textScale = settings.textScale
    ) {
        // Glass over Material You: the look for this theme, or none when the
        // user turned it off, and the page's ground with its ambient light under
        // every screen.
        // Quiet glass, as SMS's AppSurface (213YaZ786/SMS, ui/theme/AppSurface.kt).
        val look = rememberGlassLook(MaterialTheme.colorScheme, settings.glass, quiet = true)
        // Text and icons with no colour of their own take the page's text colour, as Material's Surface provides its
        // content colour to what it holds (LocalContentColor provides contentColor); without it Compose draws them in
        // Material's default black, unreadable by night (Settings > Troubleshooting's version line).
        // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/Surface.kt#Surface
        // Left-handed: the side the buttons of the docks and the top row are laid from, read where they are laid out,
        // their dialogs and menus too, as FlorisBoard's ImeUi reads its one-handed side. The layout direction stays
        // the system's.
        // https://raw.githubusercontent.com/florisboard/florisboard/v0.5.2/app/src/main/kotlin/dev/patrickgold/florisboard/FlorisImeService.kt#ImeUi
        // not ported: ImeUi's keyboard, IME window, OneHandedPanel and its scale factor (platform: an app, no keyboard)
        CompositionLocalProvider(
            LocalGlass provides look,
            LocalContentColor provides MaterialTheme.colorScheme.onBackground,
            LocalLeftHanded provides settings.leftHanded,
        ) {
            Box(Modifier.fillMaxSize().glassGround(look, MaterialTheme.colorScheme.background)) {
                content()
            }
        }
    }
}

private sealed interface Screen {
    data object Notes : Screen

    // [session]: one more at each open, so a new note after a new note is another page, blank.
    data class Editor(val noteId: Long, val type: NoteType, val session: Int) : Screen

    data object Settings : Screen

    data object Diagnostics : Screen
}

// Renamed from AmehrugRoot, same code; naming as in https://github.com/213YaZ786/SMS (MainActivity.kt).
@Composable
private fun NotesRoot(settings: AppSettings, values: RetainedValuesStoreRegistry, asked: Intent?, used: () -> Unit) {
    val pages = rememberSaveableStateHolder()
    val context = LocalContext.current
    val activity = LocalActivity.current
    var editorSession by rememberSaveable { mutableStateOf(0) }
    // The note on screen came from another app: leaving it goes back there.
    var shared by rememberSaveable { mutableStateOf(false) }
    var filling by retain { mutableStateOf<SharedNote?>(null) }
    // The last move, offered back on the wall wherever it was made, kept through a turn of the screen.
    val moves = retain { NoteMoves(AppGraph.appScope) }
    // Saved as plain strings and numbers, which survive a rotation without a
    // custom saver.
    var screenName by rememberSaveable { mutableStateOf(NOTES) }
    var editorId by rememberSaveable { mutableStateOf(0L) }
    var editorType by rememberSaveable { mutableStateOf(NoteType.NOTE.name) }
    var folderName by rememberSaveable { mutableStateOf(Folder.NOTES.name) }
    var labelFilter by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    // The search the open note was chosen from, NotallyX's EXTRA_INITIAL_SEARCH_QUERY.
    var editorSearch by rememberSaveable { mutableStateOf("") }
    var columns by rememberSaveable { mutableStateOf(2) }

    val folder = Folder.entries.firstOrNull { it.name == folderName } ?: Folder.NOTES
    val screen: Screen = when (screenName) {
        SETTINGS -> Screen.Settings
        DIAGNOSTICS -> Screen.Diagnostics
        EDITOR -> Screen.Editor(
            noteId = editorId,
            type = NoteType.entries.firstOrNull { it.name == editorType } ?: NoteType.NOTE,
            session = editorSession,
        )
        else -> Screen.Notes
    }

    val labels by produceState(initialValue = emptyList<String>()) {
        AppGraph.notes.observeLabels().collect { value = it }
    }

    // The editor handles its own back, because it has to write the note
    // first. The diagnostic log goes back to the settings it lives in,
    // everything else just goes home.
    BackHandler(enabled = screenName != NOTES && screenName != EDITOR) {
        screenName = if (screenName == DIAGNOSTICS) SETTINGS else NOTES
    }

    // One number the diagnostic log can be read for, when a bar looks like
    // it is sitting under the status bar. Zero here means the window is not
    // handing insets to Compose at all, which is a different bug from a
    // component that forgets to apply them.
    val density = LocalDensity.current
    val safeTop = WindowInsets.safeDrawing.getTop(density)
    LaunchedEffect(safeTop) {
        Diagnostics.log.info("insets", "safe drawing top $safeTop px")
    }

    // The editor on a new note of [type]: the dock's New note and New list, a share and the icon's shortcuts. The
    // wall's own onCreate, moved here as it is, with what a share sets reset.
    // https://raw.githubusercontent.com/213YaZ786/Notes/main/app/src/main/java/com/yaz/notes/MainActivity.kt#L350-L354
    val create: (NoteType) -> Unit = { type ->
        shared = false
        filling = null
        editorSearch = ""
        editorId = 0L
        editorType = type.name
        editorSession++
        screenName = EDITOR
    }

    // What was asked from outside opens the editor on a new note, once; the lock stands before this page.
    // https://raw.githubusercontent.com/PhilKes/NotallyX/v7.11.4/app/src/main/java/com/philkes/notallyx/presentation/activity/note/EditActivity.kt#L219-L224
    LaunchedEffect(asked) {
        val intent = asked ?: return@LaunchedEffect
        val note = when (intent.action) {
            Intent.ACTION_SEND,
            Intent.ACTION_SEND_MULTIPLE -> withContext(Dispatchers.IO) { intent.generateBaseNote(context.applicationContext) }
            else -> null
        }
        used()
        if (note?.isEmpty == true) {
            if (screenName == NOTES) activity?.finish()
            return@LaunchedEffect
        }
        // The note being written reaches the disk before another takes its place.
        AppGraph.flushPendingWrite()
        create(if (intent.action == ACTION_NEW_LIST) NoteType.LIST else NoteType.NOTE)
        shared = note != null
        filling = note
    }

    val body: @Composable () -> Unit = {
        // One spring for every screen change, so opening a note and coming
        // back feel like the same movement played forwards and backwards:
        // the scale and the size on Material 3 Expressive's default spatial
        // spring, the fade on its default effects spring (MotionScheme, read
        // from the theme). The page coming in grows from AnimatedContent's own
        // 0.92, the page leaving only fades, as AnimatedContent's default exit.
        // https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/animation/animation/src/commonMain/kotlin/androidx/compose/animation/AnimatedContent.kt#AnimatedContent
        val motion = MaterialTheme.motionScheme
        val spatial = motion.defaultSpatialSpec<Float>()
        val effects = motion.defaultEffectsSpec<Float>()
        AnimatedContent(
            targetState = screen,
            transitionSpec = {
                val enter = scaleIn(
                    animationSpec = spatial,
                    initialScale = 0.92f,
                ) + fadeIn(effects)
                val exit = fadeOut(effects)
                (enter togetherWith exit)
                    .using(SizeTransform { _, _ -> motion.defaultSpatialSpec() })
            },
            label = "screen",
        ) { current ->
            val key = when (current) {
                Screen.Notes -> NOTES
                is Screen.Editor -> "$EDITOR-${current.session}"
                Screen.Settings -> SETTINGS
                Screen.Diagnostics -> DIAGNOSTICS
            }
            // Kept while the page can still be returned to: the wall always, Settings under its log, a note while it
            // is the one open.
            val kept = {
                when (current) {
                    Screen.Notes -> true
                    is Screen.Editor -> screenName == EDITOR && editorSession == current.session
                    Screen.Settings -> screenName == SETTINGS || screenName == DIAGNOSTICS
                    Screen.Diagnostics -> screenName == DIAGNOSTICS
                }
            }
            KeptPage(pages, values, key, kept) { when (current) {
                Screen.Notes -> NotesListScreen(
                    moves = moves,
                    folder = folder,
                    label = labelFilter.ifEmpty { null },
                    query = query,
                    onQueryChange = { query = it },
                    columns = columns,
                    onColumnsChange = { columns = it },
                    labels = labels,
                    onFolder = { f -> folderName = f.name; labelFilter = ""; screenName = NOTES },
                    onLabel = { l -> labelFilter = l; folderName = Folder.NOTES.name; screenName = NOTES },
                    dockOrder = settings.dockOrder,
                    sort = settings.notesSort,
                    timestamp = settings.noteTimestamp,
                    onDockReorder = { order ->
                        AppGraph.appScope.userWrite(context) { AppGraph.settings.setDockOrder(order) }
                    },
                    onHome = {
                        folderName = Folder.NOTES.name
                        labelFilter = ""
                        query = ""
                        screenName = NOTES
                    },
                    onSettings = { screenName = SETTINGS },
                    autoRemoveDeletedNotesAfterDays = settings.autoRemoveDeletedNotesAfterDays,
                    onOpen = { id ->
                        shared = false
                        filling = null
                        editorSearch = query
                        editorId = id
                        editorType = NoteType.NOTE.name
                        editorSession++
                        screenName = EDITOR
                    },
                    onCreate = create,
                )
                is Screen.Editor -> NoteEditorScreen(
                    noteId = current.noteId,
                    newType = current.type,
                    timestamp = settings.noteTimestamp,
                    onClose = { if (shared) activity?.finish() else screenName = NOTES },
                    moves = moves,
                    initialSearch = editorSearch,
                    shared = filling,
                    checkedLast = settings.autoSortByChecked,
                )
                // No arrow on either page: the system back leaves them (the BackHandler above).
                Screen.Settings -> SettingsScreen(
                    settings = settings,
                    onDiagnostics = { screenName = DIAGNOSTICS },
                )
                Screen.Diagnostics -> DiagnosticsScreen()
            } }
        }
    }

    // No rail and no drawer, on a phone as on a tablet (the user, 2026-10-17): the
    // places of the notes sit as round panes beside the search pill, and Notes
    // and Settings in the dock, so the content takes the whole window.
    body()
}

/** The icon's shortcuts (res/xml/shortcuts.xml). */
internal const val ACTION_NEW_NOTE = "com.yaz.notes.action.NEW_NOTE"
internal const val ACTION_NEW_LIST = "com.yaz.notes.action.NEW_LIST"

private const val WAITING = "asked.waiting"
private const val ROOT = "root"
private const val NOTES = "notes"
private const val EDITOR = "editor"
private const val SETTINGS = "settings"
private const val DIAGNOSTICS = "diagnostics"

// Internal, so the screenshot tests draw the opening and failed pages themselves.
// Material's LoadingIndicator alone, centred, named by [message] for TalkBack; seen after Try again, the first read
// being behind the splash screen.
// https://raw.githubusercontent.com/androidx/androidx/androidx-main/compose/material3/material3/src/commonMain/kotlin/androidx/compose/material3/LoadingIndicator.kt#LoadingIndicator
// not ported: LoadingIndicator (platform: Material's own, called as it is)
@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MessageScreen(message: String) {
    Scaffold(modifier = Modifier.fillMaxSize(), containerColor = Color.Transparent) { insets ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(insets),
            contentAlignment = Alignment.Center,
        ) {
            LoadingIndicator(modifier = Modifier.semantics { contentDescription = message })
        }
    }
}

/**
 * The failed page: what happened in one line, in the user's words, and Try again, the one thing that helps; never
 * the system's or an exception's text (that goes to the diagnostic log). Drawn as an empty state is, no zone around
 * the words, centred on the page, Try again under them the only thing tapped. Internal, so the screenshot tests
 * draw it and tap Try again.
 * Ported from https://github.com/213YaZ786/Frontr/blob/main/app/src/main/java/com/frontr/app/ui/component/ErrorPanel.kt#ErrorPanel
 * not ported: AppError and its present() (Notes has one failure here, its line is a string), ZoneSurface (a zone only
 * for what is tapped, the user 2026-12-02), the explanation line (one line only), ErrorAction.OPEN_LOG and NONE
 * (Try again is always the action).
 */
@Composable
internal fun FailedScreen(
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(R.string.open_failed),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        com.yaz.notes.ui.component.BoldButton(onClick = onRetry) { Text(stringResource(R.string.action_try_again)) }
    }
}
