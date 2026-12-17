package dev.engnotes

import android.Manifest
import android.content.*
import androidx.core.net.toUri
import androidx.core.content.edit
import android.os.*
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

class MainActivity : ComponentActivity() {
    internal companion object {
        const val OPEN_EDITOR = "dev.engnotes.OPEN_EDITOR"
    }

    private val app get() = application as NotesApp
    private var settings by mutableStateOf(false)
    private var fromPanel by mutableStateOf(false)
    private var overlayAllowed by mutableStateOf(false)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        fromPanel = intent.action == OPEN_EDITOR
        if (fromPanel) settings = false
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(OPEN_EDITOR, fromPanel)
    }

    override fun onResume() {
        super.onResume()
        overlayAllowed = Settings.canDrawOverlays(this)
        if (fromPanel && overlayAllowed) app.showDock?.invoke(false)
    }

    override fun onPause() {
        if (fromPanel) app.showDock?.invoke(true)
        super.onPause()
    }

    private fun returnToBubble() {
        if (isFinishing) return
        overlayAllowed = Settings.canDrawOverlays(this)
        if (app.running && overlayAllowed) app.showDock?.invoke(true)
        else if (!fromPanel) return
        // Finish only this activity. Android resumes the previous task without a new URL.
        finish()
    }

    private val notification = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        startBubble()
    }
    private val overlay = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (Settings.canDrawOverlays(this)) requestBubble()
        else app.problemId = R.string.denied
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fromPanel = savedInstanceState?.getBoolean(OPEN_EDITOR) ?: (intent.action == OPEN_EDITOR)
        enableEdgeToEdge()
        setContent {
            app.Appearance {
                val light = MaterialTheme.colorScheme.surface.red > 0.5f
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = light
                        isAppearanceLightNavigationBars = light
                    }
                }
                Surface(Modifier.fillMaxSize()) {
                    androidx.activity.compose.BackHandler(fromPanel && !settings) { returnToBubble() }
                    androidx.activity.compose.BackHandler(settings) { settings = false }
                    Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 20.dp)) {
                        val keyboard = WindowInsets.ime.getBottom(LocalDensity.current)
                        val typing = keyboard > 0
                        val available = LocalWindowInfo.current.containerSize.height - keyboard
                        if (!typing || settings || available >= with(LocalDensity.current) { 280.dp.roundToPx() }) {
                            Row(Modifier.fillMaxWidth().heightIn(min = 68.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (settings) {
                                    Tool(R.drawable.back, R.string.back) { settings = false }
                                    Text(stringResource(R.string.settings), style = MaterialTheme.typography.titleLarge)
                                } else {
                                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) { Brand() }
                                    if (app.running && overlayAllowed) {
                                        Tool(R.drawable.fullscreen_exit, R.string.return_bubble, ::returnToBubble)
                                    }
                                    HistoryTools(app)
                                    Tool(R.drawable.settings, R.string.settings) { settings = true }
                                }
                            }
                        }
                        if (settings) Options(app)
                        else {
                            val picker = remember(app.visit) { Picker() }
                            BookBar(app, picker)
                            Box(Modifier.weight(1f).padding(vertical = 8.dp)) { BookBody(app, picker) }
                            if (!typing) {
                                if (app.problemId != 0) Text(stringResource(app.problemId), style = MaterialTheme.typography.bodySmall)
                                Row(Modifier.fillMaxWidth().toggleable(app.running, role = Role.Switch) {
                                    if (app.running) stopService(Intent(this@MainActivity, Bubble::class.java))
                                    else requestBubble()
                                }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(stringResource(R.string.bubble), Modifier.weight(1f),
                                        style = MaterialTheme.typography.titleMedium)
                                    Switch(app.running, null)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun requestBubble() {
        app.problemId = 0
        if (!Settings.canDrawOverlays(this)) {
            try {
                overlay.launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:$packageName".toUri()))
            } catch (_: ActivityNotFoundException) {
                app.problemId = R.string.allow
            }
        } else if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != android.content.pm.PackageManager.PERMISSION_GRANTED && !getPreferences(MODE_PRIVATE).contains("asked")) {
            getPreferences(MODE_PRIVATE).edit { putBoolean("asked", true) }
            notification.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else startBubble()
    }

    private fun startBubble() {
        if (!Settings.canDrawOverlays(this)) return
        overlayAllowed = true
        try {
            startForegroundService(Intent(this, Bubble::class.java))
        } catch (_: RuntimeException) {
            app.problemId = R.string.failed
        }
    }
}

@Composable
internal fun Tool(icon: Int, label: Int, click: () -> Unit) {
    IconButton(click, Modifier.size(48.dp)) {
        Icon(painterResource(icon), stringResource(label))
    }
}

@Composable
internal fun Brand(compact: Boolean = false) {
    Icon(painterResource(R.drawable.kipilu_cloud), null, Modifier.size(if (compact) 26.dp else 32.dp),
        tint = MaterialTheme.colorScheme.primary)
    BoxWithConstraints(Modifier.padding(start = 8.dp)) {
        val title = stringResource(R.string.app_name)
        val typography = MaterialTheme.typography
        val style = (if (compact) typography.titleMedium else typography.titleLarge)
            .copy(fontWeight = FontWeight.SemiBold)
        if (rememberTextMeasurer().measure(title, style).size.width <= constraints.maxWidth) {
            Text(title, style = style)
        }
    }
}

@Composable
internal fun NotesPanel(
    app: NotesApp, stop: () -> Unit, collapse: () -> Unit,
    openEditor: () -> Unit, fallback: () -> Unit = openEditor
) {
    Surface(Modifier.fillMaxSize(), shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow) {
        BoxWithConstraints(Modifier.padding(top = 6.dp, bottom = 12.dp)) {
            val picker = remember(app.visit) { Picker() }
            val labelWidth = rememberTextMeasurer().measure(
                app.current.title(), MaterialTheme.typography.titleSmall, maxLines = 1
            ).size.width
            // Reserve the four tools, mascot, chevron and padding before placing a title inline.
            val inline = !app.canUndo && maxWidth >= 320.dp &&
                (maxHeight < 240.dp || with(LocalDensity.current) { labelWidth.toDp() <= maxWidth - 268.dp })
            Column {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        if (inline) {
                            Icon(painterResource(R.drawable.kipilu_cloud), null, Modifier.size(26.dp),
                                tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(4.dp))
                            BookButton(app, picker, Modifier.weight(1f))
                        } else Brand(true)
                    }
                    Tool(R.drawable.fullscreen, R.string.open_fullscreen, openEditor)
                    HistoryTools(app)
                    Tool(R.drawable.stop, R.string.stop, stop)
                    Tool(R.drawable.collapse, R.string.collapse, collapse)
                }
                if (!inline) Box(Modifier.padding(horizontal = 16.dp)) { BookBar(app, picker) }
                Spacer(Modifier.height(if (inline) 8.dp else 4.dp))
                Box(Modifier.weight(1f).padding(horizontal = 16.dp)) { BookBody(app, picker, fallback) }
            }
        }
    }
}

@Composable
private fun HistoryTools(app: NotesApp) {
    val visit = app.visit
    if (app.undoBook?.id == app.active) {
        Tool(R.drawable.undo, R.string.undo) {
            if (app.visit == visit && app.undoBook?.id == app.active) app.undo()
        }
    }
    val target = app.current.title()
    IconButton({ if (app.visit == visit) app.deleteAll() },
        Modifier.size(48.dp).semantics { stateDescription = target }) {
        Icon(painterResource(R.drawable.trash), stringResource(R.string.delete_all))
    }
}

@Composable
private fun LanguagePicker(app: NotesApp, dismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.language)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Language.entries.forEach { language ->
                    val selected = language == app.language
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag(language.tag)
                        .selectable(selected, role = Role.RadioButton) {
                            app.selectLanguage(language)
                            dismiss()
                        }, verticalAlignment = Alignment.CenterVertically) {
                        Text(language.autonym, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        if (selected) Icon(painterResource(R.drawable.check), null,
                            tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { Tool(R.drawable.back, R.string.settings, dismiss) }
    )
}

@Composable
private fun Options(app: NotesApp) {
    var choosing by remember { mutableStateOf(false) }
    if (choosing) LanguagePicker(app) { choosing = false }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).testTag("language")
            .clickable(role = Role.Button) { choosing = true },
            verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(R.drawable.globe), null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column {
                Text(stringResource(R.string.language), style = MaterialTheme.typography.titleMedium)
                Text(app.language.autonym, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Section(R.string.theme)
        Mode.entries.forEach { mode ->
            Choice(mode.label, app.note.mode == mode) { app.update(app.note.copy(mode = mode)) }
        }
        Section(R.string.accent)
        Accent.entries.filter { it != Accent.DEVICE || Build.VERSION.SDK_INT >= 31 }.forEach { accent ->
            Choice(accent.label, app.note.accent == accent) { app.update(app.note.copy(accent = accent)) }
        }
        Section(R.string.bubble)
        Text(stringResource(R.string.instructions), Modifier.padding(bottom = 16.dp),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Section(label: Int) {
    Text(stringResource(label), Modifier.padding(top = 18.dp, bottom = 8.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
}

@Composable
private fun Choice(label: Int, selected: Boolean, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(selected, role = Role.RadioButton, onClick = action),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, null)
        Spacer(Modifier.width(16.dp))
        Text(stringResource(label))
    }
}

@Composable
private fun ActionLabel(icon: Int, label: Int, showIcon: Boolean) {
    if (showIcon) {
        Icon(painterResource(icon), null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
    }
    Text(stringResource(label))
}

// Each input connection owns its composition and tracks the last text it saw.
// A different window's edit, a switch (even A -> B -> A), or disposal expires it.
internal class EditorInput(private val app: NotesApp) {
    private var revision = app.revision
    var field by mutableStateOf(TextFieldValue(app.note.text, app.selection))
        private set
    val current get() = revision == app.revision
    fun close() { revision = -1 }
    fun accept(value: TextFieldValue) {
        if (!current) return
        app.update(app.note.copy(text = value.text))
        app.selection = value.selection
        revision = app.revision
        field = value
    }
}

@Composable
fun Editor(app: NotesApp, fallback: (() -> Unit)? = null) {
    key(app.visit) { ActiveEditor(app, fallback) }
}

@Composable
private fun ActiveEditor(app: NotesApp, fallback: (() -> Unit)?) {
    val view = LocalView.current
    val clipboard = remember { view.context.getSystemService(ClipboardManager::class.java)!! }
    var binding by remember { mutableStateOf(EditorInput(app)) }
    if (!binding.current) binding = EditorInput(app)
    val input = binding
    DisposableEffect(input) { onDispose { input.close() } }
    var message by remember(input) { mutableIntStateOf(0) }
    var blocked by remember(input) { mutableStateOf(false) }
    fun paste() {
        if (!input.current) return
        val clip = try {
            if (view.hasWindowFocus()) clipboard.primaryClip else null
        } catch (_: RuntimeException) { null }
        blocked = clip == null
        val raw = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text?.toString() else null
        val next = app.note.append(raw)
        message = when {
            blocked -> R.string.blocked
            next == null -> R.string.empty
            else -> {
                input.accept(TextFieldValue(next.text, TextRange(next.cursorAfterPaste)))
                0
            }
        }
    }
    val notesLabel = stringResource(R.string.notes)
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val scale = LocalDensity.current.fontScale
        val measure = rememberTextMeasurer()
        val style = MaterialTheme.typography.labelLarge
        val pasteWidth = measure.measure(stringResource(R.string.paste), style).size.width
        val copyWidth = measure.measure(stringResource(R.string.copy_all), style).size.width
        val room = (maxWidth - 12.dp) / 2.12f
        val spare = with(LocalDensity.current) {
            minOf(room - pasteWidth.toDp(), room * 1.12f - copyWidth.toDp())
        }
        val stack = spare < 16.dp
        val icons = spare >= 42.dp && maxWidth >= 268.dp && scale <= 1.3f
        val gap = if (maxHeight < 190.dp) 8.dp else 16.dp
        val actionHeight = maxOf(48.dp, (24 * scale + 12).dp)
        val minHeight = 64.dp + gap + if (stack) actionHeight * 2 + 8.dp else actionHeight
        val extra = if (message == 0) 0.dp else if (blocked && fallback != null) 108.dp else 64.dp
        // Very short IME windows and large fonts can scroll without shrinking action targets.
        Column(Modifier.verticalScroll(rememberScrollState()).height(maxOf(maxHeight, minHeight + extra)),
            verticalArrangement = Arrangement.spacedBy(gap)) {
            TextField(input.field, {
                input.accept(it)
                message = 0
                blocked = false
            }, Modifier.fillMaxWidth().weight(1f).semantics { contentDescription = notesLabel },
                textStyle = MaterialTheme.typography.bodyLarge,
                shape = RoundedCornerShape(20.dp, 20.dp, 20.dp, 8.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = colors.surfaceContainerHighest,
                    unfocusedContainerColor = colors.surfaceContainer,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                placeholder = {
                    Text(stringResource(R.string.hint),
                        maxLines = if (this@BoxWithConstraints.maxHeight < 210.dp) 1 else if (stack) 2 else 3,
                        overflow = TextOverflow.Ellipsis)
                })
            val actions: @Composable (Modifier, Modifier) -> Unit = { primary, secondary ->
                Button({ paste() }, primary.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(6.dp)) {
                    ActionLabel(R.drawable.paste, R.string.paste, icons)
                }
                FilledTonalButton({
                    if (!input.current) return@FilledTonalButton
                    blocked = false
                    message = try {
                        clipboard.setPrimaryClip(ClipData.newPlainText(app.getString(R.string.app_name), app.note.copyAll()))
                        if (Build.VERSION.SDK_INT < 33) R.string.copied else 0
                    } catch (_: RuntimeException) { R.string.copy_error }
                }, secondary.heightIn(min = 48.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colors.primaryContainer, contentColor = colors.onPrimaryContainer),
                    contentPadding = PaddingValues(6.dp)) {
                    ActionLabel(R.drawable.copy, R.string.copy_all, icons)
                }
            }
            if (stack) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    actions(Modifier.fillMaxWidth(), Modifier.fillMaxWidth())
                }
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    actions(Modifier.weight(1f), Modifier.weight(1.12f))
                }
            }
            if (message != 0) {
                Column(Modifier.heightIn(max = extra).verticalScroll(rememberScrollState())) {
                    if (blocked && fallback != null) TextButton(fallback) { Text(stringResource(R.string.try_app)) }
                    Text(stringResource(message), Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
