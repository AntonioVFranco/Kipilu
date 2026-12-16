package dev.engnotes

import android.app.Application
import androidx.compose.ui.text.TextRange
import android.app.NotificationChannel
import android.app.NotificationManager
import android.view.View
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.edit
import android.os.Build
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver

class NotesApp : Application() {
    private val file by lazy { getSharedPreferences("private", MODE_PRIVATE) }
    private val store by lazy {
        Store(object : Preferences {
            override fun get(key: String) = file.getString(key, null)
            override fun put(values: Map<String, String>) {
                file.edit { values.forEach { (key, value) -> putString(key, value) } }
            }
        })
    }
    var note by mutableStateOf(Note())
        private set
    // Keep only the cursor/selection across windows. Composition belongs to each IME.
    internal var selection by mutableStateOf(TextRange.Zero)
    internal var showDock: ((Boolean) -> Unit)? = null
    var running by mutableStateOf(false)
    var problemId by mutableIntStateOf(0)
    val problem get() = if (problemId == 0) "" else language.resourcesFor(this).getString(problemId)

    private val languages by lazy { getSharedPreferences("language", MODE_PRIVATE) }
    var language by mutableStateOf(Language.EN)
        private set
    var refreshNotification: (() -> Unit)? = null

    // A single process-local slot, never put in saved instance state or preferences.
    private var deleted by mutableStateOf<String?>(null)
    val canUndo get() = deleted != null

    private fun replaceText(text: String) {
        selection = TextRange(text.length)
        note = note.copy(text = text)
        file.edit { putString("note", text) }
    }

    fun deleteAll() {
        if (note.text.isEmpty()) return
        deleted = note.text
        replaceText("")
    }

    fun undo() {
        val old = deleted ?: return
        deleted = null
        val newer = note.text
        val join = if (newer.isEmpty() || old.last() in "\r\n" || newer.first() in "\r\n") "" else "\n"
        replaceText(old + join + newer)
    }

    fun selectLanguage(choice: Language) {
        if (language == choice) return
        language = choice
        languages.edit { putString("tag", choice.tag) }
        val manager = getSystemService(NotificationManager::class.java)!!
        if (manager.getNotificationChannel("bubble") != null) updateChannel()
        refreshNotification?.invoke()
    }

    fun updateChannel() {
        val name = language.resourcesFor(this).getString(R.string.bubble)
        getSystemService(NotificationManager::class.java)!!.createNotificationChannel(
            NotificationChannel("bubble", name, NotificationManager.IMPORTANCE_LOW))
    }

    override fun onCreate() {
        super.onCreate()
        note = store.load()
        selection = TextRange(note.text.length)
        val tag = languages.getString("tag", null)
        language = Language.entries.find { it.tag == tag } ?: Language.EN
    }

    fun update(value: Note) {
        if (note != value) {
            if (note.text != value.text) selection = TextRange(value.text.length)
            note = value
            store.save(value)
        }
    }
}

@Composable
fun NotesApp.Appearance(content: @Composable () -> Unit) {
    val dark = when (note.mode) {
        Mode.SYSTEM -> isSystemInDarkTheme()
        Mode.LIGHT -> false
        Mode.DARK -> true
    }
    val scheme = if (note.accent == Accent.DEVICE && Build.VERSION.SDK_INT >= 31) {
        if (dark) dynamicDarkColorScheme(this) else dynamicLightColorScheme(this)
    } else {
        val (deep, pale) = when (note.accent) {
            Accent.GREEN -> Color(0xFF006450) to Color(0xFF7DE8C5)
            Accent.ROSE -> Color(0xFF942956) to Color(0xFFFFB1CA)
            else -> Color(0xFF49409A) to Color(0xFFC8BFFF)
        }
        if (dark) darkColorScheme(primary = pale, onPrimary = Color(0xFF191923),
            primaryContainer = deep, onPrimaryContainer = Color.White)
        else lightColorScheme(primary = deep, onPrimary = Color.White,
            primaryContainer = pale.copy(alpha = .45f).compositeOver(Color.White), onPrimaryContainer = Color(0xFF191923))
    }
    val labels = remember(language, LocalConfiguration.current) { language.resourcesFor(this) }
    val rtl = labels.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
    CompositionLocalProvider(
        LocalResources provides labels,
        LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    ) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
