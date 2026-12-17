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

internal data class Notebook(val id: Long, val name: String? = null)

class NotesApp : Application() {
    private val file by lazy { getSharedPreferences("private", MODE_PRIVATE) }
    // The original key *is* notebook 1. Opening an old install never copies, clears
    // or rewrites it. Further books exist iff their text key exists, even when empty.
    private fun textKey(id: Long) = if (id == 1L) "note" else "note.$id"
    private val preferences = object : Preferences {
        override fun get(key: String) = file.getString(key, null)
        override fun put(values: Map<String, String>) {
            file.edit { values.forEach { (key, value) -> putString(key, value) } }
        }
    }
    private fun store(id: Long) = Store(preferences, textKey(id))
    internal var books by mutableStateOf(listOf(Notebook(1)))
        private set
    internal var active by mutableLongStateOf(1L)
        private set
    internal val current get() = books.first { it.id == active }
    internal val nextId get() = books.last().id + 1
    // A return to the same notebook is a new visit, even before recomposition.
    internal var visit by mutableLongStateOf(0L)
        private set
    internal var revision by mutableLongStateOf(0L)
        private set

    private fun activate(id: Long) {
        active = id
        visit++
        revision++
        note = store(id).load()
        selection = TextRange(note.text.length)
    }

    internal fun selectBook(id: Long) {
        if (id == active || books.none { it.id == id }) return
        file.edit { putLong("selected", id) }
        activate(id)
    }

    internal fun createBook(name: String = "") {
        val book = Notebook(nextId, name.ifBlank { null })
        // One atomic SharedPreferences edit, with Android's backup-file recovery.
        file.edit {
            putString(textKey(book.id), "")
            putString("name.${book.id}", book.name)
            putLong("selected", book.id)
        }
        books = books + book
        activate(book.id)
    }

    internal fun renameBook(id: Long, name: String) {
        if (name.isBlank() || books.none { it.id == id }) return
        file.edit { putString("name.$id", name) }
        books = books.map { if (it.id == id) it.copy(name = name) else it }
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

    // Shared between windows, intentionally limited to this process.
    private data class Clear(val id: Long, val text: String)
    private val history = mutableStateListOf<Clear>()
    val canUndo get() = history.isNotEmpty()
    internal val undoBook get() = history.lastOrNull()?.let { last -> books.first { it.id == last.id } }

    fun deleteAll() {
        if (note.text.isEmpty()) return
        // As in 1.0, only the last non-empty clear of a given note is undoable.
        history.removeAll { it.id == active }
        if (history.size == 10) history.removeAt(0)
        history.add(Clear(active, note.text))
        update(note.copy(text = ""))
    }

    fun undo() {
        if (!canUndo) return
        val (id, old) = history.removeAt(history.lastIndex)
        val newer = file.getString(textKey(id), "").orEmpty()
        val join = if (newer.isEmpty() || old.last() in "\r\n" || newer.first() in "\r\n") "" else "\n"
        val restored = old + join + newer
        if (id == active) update(note.copy(text = restored))
        else file.edit { putString(textKey(id), restored) }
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
        val ids = file.all.keys.mapNotNull { key ->
            if (key.startsWith("note.")) key.substringAfter('.').toLongOrNull()
                ?.takeIf { it > 1 && textKey(it) == key } else null
        }
        books = (listOf(1L) + ids.sorted()).map { Notebook(it, file.getString("name.$it", null)) }
        val selected = file.getLong("selected", 1L)
        activate(if (books.any { it.id == selected }) selected else 1L)
        val tag = languages.getString("tag", null)
        language = Language.entries.find { it.tag == tag } ?: Language.EN
    }

    fun update(value: Note) {
        if (note != value) {
            if (note.text != value.text) {
                revision++
                selection = TextRange(value.text.length)
            }
            note = value
            store(active).save(value)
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
