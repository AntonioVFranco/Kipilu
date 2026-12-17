package dev.engnotes

enum class Mode(val label: Int) { SYSTEM(R.string.system), LIGHT(R.string.light), DARK(R.string.dark) }
enum class Accent(val label: Int) { INK(R.string.ink), GREEN(R.string.green), ROSE(R.string.rose), DEVICE(R.string.device) }

data class Note(val text: String = "", val mode: Mode = Mode.SYSTEM, val accent: Accent = Accent.INK) {
    fun append(raw: String?): Note? {
        val term = raw?.contentLines().orEmpty()
        if (term.isEmpty()) return null
        val previous = text.contentLines()
        return copy(text = if (previous.isEmpty()) term else "$previous\n$term")
    }

    val cursorAfterPaste get() = text.length
    fun copyAll() = text.contentLines()
}

// Used only by explicit Paste and Copy all. Keep indentation, trailing spaces on
// nonblank lines and every interior line, including intentionally blank ones.
private fun String.contentLines(): String {
    val lines = replace("\r\n", "\n").replace('\r', '\n')
    val first = lines.indexOfFirst { !it.isWhitespace() }
    if (first < 0) return ""
    val last = lines.indexOfLast { !it.isWhitespace() }
    val start = lines.lastIndexOf('\n', first) + 1
    val end = lines.indexOf('\n', last).let { if (it < 0) lines.length else it }
    return lines.substring(start, end)
}

interface Preferences {
    fun get(key: String): String?
    fun put(values: Map<String, String>)
}

class Store(private val prefs: Preferences, private val textKey: String = "note") {
    fun load() = Note(
        prefs.get(textKey).orEmpty(),
        Mode.entries.find { it.name == prefs.get("mode") } ?: Mode.SYSTEM,
        Accent.entries.find { it.name == prefs.get("accent") } ?: Accent.INK
    )

    fun save(note: Note) = prefs.put(mapOf(
        textKey to note.text, "mode" to note.mode.name, "accent" to note.accent.name
    ))
}
