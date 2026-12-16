package dev.engnotes

import org.junit.Assert.*
import org.junit.Test

class NoteTest {
    @Test fun repeatedPaste() {
        val first = Note().append("ação")!!
        assertEquals("ação\nação", first.append("ação")!!.text)
    }

    @Test fun unicodeCursor() {
        val result = Note("café").append("👩🏽‍💻 e\u0301 漢字")!!
        assertEquals("café\n👩🏽‍💻 e\u0301 漢字", result.text)
        assertEquals(result.text.lastIndex + 1, result.cursorAfterPaste)
        assertEquals('字', result.text[result.cursorAfterPaste - 1])
    }

    @Test fun mixedLineEndings() {
        assertEquals("a\nb\nc\nd\ne",
            Note("a\r\nb\r\n\n").append("\r\nc\rd\r\ne\n")!!.text)
    }

    @Test fun multilineKeepsSpaces() {
        assertEquals(" x \n\n y ", Note().append(" x \n\n y ")!!.text)
    }

    @Test fun rejectsEmpty() {
        val before = Note("não apagar")
        listOf(null, "", "  ", "\r\n\t").forEach { assertNull(before.append(it)) }
        assertEquals("não apagar", before.text)
    }

    @Test fun exactCopy() {
        val original = "\r\n  ação 🥥\n\n"
        assertEquals("  ação 🥥", Note(original).copyAll())
    }

    private val memory = object : Preferences {
        val data = mutableMapOf<String, String>()
        override fun get(key: String) = data[key]
        override fun put(values: Map<String, String>) { data.putAll(values) }
    }

    @Test fun freshStorePerExpansion() {
        listOf("um", "dois", "dois").forEach {
            val opened = Store(memory)
            opened.save(opened.load().append(it)!!)
        }
        assertEquals("um\ndois\ndois", Store(memory).load().copyAll())
    }

    @Test fun appearanceRoundTrip() {
        assertEquals(Note(), Store(memory).load())
        Mode.entries.forEach { mode ->
            Accent.entries.forEach { accent ->
                val expected = Note("persistir", mode, accent)
                Store(memory).save(expected)
                assertEquals(expected, Store(memory).load())
            }
        }
    }

    @Test fun firstAndNextCaptureOwnOnlyTheirJoin() {
        for (initial in listOf("", " \r\t\n ", "\u00a0\t", "\r\n\r\n")) {
            val first = Note(initial).append("\r\n \tenvironment \r\n \n")!!
            assertEquals(" \tenvironment ", first.text)
            assertEquals(" \tenvironment \nassess", first.append("\r \rassess")!!.text)
        }
    }

    @Test fun multilineBoundariesAndDuplicates() {
        val input = "\t\r\n\r  e\u0301 🪴  \r \t \r\n\r\nمرحبا \n\t \n"
        val clean = "  e\u0301 🪴  \n \t \n\nمرحبا "
        val note = Note("\r\n \r\n$input").append(input)!!
        assertEquals("$clean\n$clean", note.text)
        assertEquals(note.text, note.copyAll())
        assertEquals(note.text.length, note.cursorAfterPaste)
    }

    @Test fun blankClipDoesNotCleanExistingText() {
        val legacy = Note("\r\n  café\t \r\n \n")
        assertNull(legacy.append("\t\r\n "))
        assertEquals("  café\t ", legacy.copyAll())
        assertEquals("\r\n  café\t \r\n \n",legacy.text)
        assertEquals("",Note("\u00a0\r \t\n").copyAll())
    }
}
