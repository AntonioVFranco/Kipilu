package dev.engnotes

import android.app.Instrumentation
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30,35])
class StorageTest {
    // Byte-identical to the fixture exported by the 0.2 clipboardRoundTrip UI test.
    @Test fun readsOriginalPreferences() {
        // Separate empty Android context so the process has no cached SharedPreferences.
        val context = RuntimeEnvironment.getApplication().createDeviceProtectedStorageContext()
        val file = File(context.dataDir, "shared_prefs/private.xml")
        file.parentFile!!.mkdirs()
        val bytes = javaClass.getResourceAsStream("/v01-synthetic.xml")!!.use { it.readBytes() }
        file.writeBytes(bytes)
        val fresh = Instrumentation.newApplication(NotesApp::class.java, context) as NotesApp
        fresh.onCreate()
        val original = context.getSharedPreferences("private",0).getString("note",null)!!
        assertTrue(original.startsWith("begin  \n  café 🌿\n\nação\t "))
        assertEquals(Note(original, Mode.DARK, Accent.GREEN),fresh.note)
        assertArrayEquals(bytes,file.readBytes())
    }

    @Test fun freshApplicationKeepsLocaleAndEmptyNoteButNoHistory() {
        val context = RuntimeEnvironment.getApplication().createDeviceProtectedStorageContext()
        fun launch() = (Instrumentation.newApplication(NotesApp::class.java, context) as NotesApp)
            .apply { onCreate() }
        val original = launch()
        original.update(Note("α\nα\n", Mode.LIGHT, Accent.GREEN))
        for (language in Language.entries) {
            original.selectLanguage(language)
            val fresh = launch()
            assertEquals(language,fresh.language)
            assertEquals(original.note,fresh.note)
        }
        original.deleteAll()
        assertTrue(original.canUndo)
        val restarted = launch()
        assertFalse(restarted.canUndo)
        restarted.undo()
        assertEquals(Note("", Mode.LIGHT, Accent.GREEN),restarted.note)
        assertEquals(Language.KO,restarted.language)
        assertEquals(setOf("tag"),context.getSharedPreferences("language",0).all.keys)
    }

    @Test fun coldStartReadsCode6PreferencesWithoutRewriting() {
        val context = RuntimeEnvironment.getApplication().createDeviceProtectedStorageContext()
        val text = "  café 🌿\n\nواژه\t\ncafé 🌿\n"
        val notes = context.getSharedPreferences("private", 0)
        val language = context.getSharedPreferences("language", 0)
        assertTrue(notes.edit().clear().putString("note", text).putString("mode", "DARK")
            .putString("accent", "ROSE").commit())
        assertTrue(language.edit().clear().putString("tag", "fa").commit())
        val before = notes.all.toMap() to language.all.toMap()
        val fresh = Instrumentation.newApplication(NotesApp::class.java, context) as NotesApp
        fresh.onCreate()
        assertEquals(Note(text, Mode.DARK, Accent.ROSE), fresh.note)
        assertEquals(Language.FA, fresh.language)
        assertEquals(before, notes.all.toMap() to language.all.toMap())
    }

    @Test fun latestOnlyAndLosslessJoins() {
        val app = RuntimeEnvironment.getApplication() as NotesApp
        for ((old,newer,joined) in listOf(
            Triple("x  ","\tβ","x  \n\tβ"),
            Triple("a\n\n","\nb","a\n\n\nb"),
            Triple("\t ","","\t "),
            Triple("🌿\r\n"," \n","🌿\r\n \n")
        )) {
            app.update(Note("obsolete"))
            app.deleteAll()
            app.update(Note(old))
            repeat(10) { app.deleteAll() }
            app.update(Note(newer))
            repeat(10) { app.undo() }
            assertFalse(app.canUndo)
            assertEquals(joined,app.note.text)
            assertEquals(joined,app.getSharedPreferences("private",0).getString("note",null))
        }
    }
}
