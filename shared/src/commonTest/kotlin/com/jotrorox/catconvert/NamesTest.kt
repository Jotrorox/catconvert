package com.jotrorox.catconvert

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlin.test.Test
import kotlin.test.assertEquals

class NamesTest {
    /** The text with | for the cursor, or [ and ] around the selection. */
    private fun field(text: String): TextFieldValue {
        val start = text.indexOfFirst { it in "|[" }
        val end = if ('[' in text) text.indexOf(']') - 1 else start
        return TextFieldValue(text.filter { it !in "|[]" }, TextRange(start, end))
    }

    private fun assertField(expected: String, actual: TextFieldValue) =
        assertEquals(field(expected).run { text to selection }, actual.run { text to selection })

    @Test
    fun fillsInKnownPartsOnly() {
        val filled = fillIn("{Name}-{WIDTH}x{height} {foo} {name") { if (it == NamePart.NAME) "a\$1{date}" else "5" }
        assertEquals("a\$1{date}-5x5 {foo} {name", filled)
        assertEquals("cat", fillIn("cat") { error("No parts") })
    }

    @Test
    fun insertsPartsAtTheCursorButNotIntoOthers() {
        assertField("{date}|-{name}", field("|{name}").insert(NamePart.DATE))
        assertField("{name}-{date}|", field("{name}|").insert(NamePart.DATE))
        assertField("{name}-{name}|", field("{name}|").insert(NamePart.NAME))
        assertField("{name}-{date}|-1", field("{na|me}-1").insert(NamePart.DATE))
        assertField("{name}-{date}|-{width}", field("{name}|{width}").insert(NamePart.DATE))
        assertField("trip {date}|", field("trip |").insert(NamePart.DATE))
        assertField("a{number}|b", field("a[xyz]b").insert(NamePart.NUMBER))
        assertField("a{number}|b", field("a[{name}]b").insert(NamePart.NUMBER))
    }

    @Test
    fun deletesPartsAsAWhole() {
        assertField("cat-|", keepPartsWhole(field("cat-{name}|"), field("cat-{name|")))
        assertField("|-cat", keepPartsWhole(field("|{name}-cat"), field("|name}-cat")))
        assertField("{name}|", keepPartsWhole(field("{name}{name}|"), field("{name}{name|")))
        assertField("|{name}", keepPartsWhole(field("{name}|{name}"), field("{name|{name}")))
        assertField("ax|b", keepPartsWhole(field("a{na[me}]b"), field("a{nax|b")))
        assertField("|", keepPartsWhole(field("{na[me}-{da]te}"), field("{na|te}")))
    }

    @Test
    fun otherEditsStayAsTheyAre() {
        assertField("cat|{name}", keepPartsWhole(field("ca|{name}"), field("cat|{name}")))
        assertField("{name}-|", keepPartsWhole(field("{name}|"), field("{name}-|")))
        assertField("{name}|", keepPartsWhole(field("{name}-|"), field("{name}|")))
        assertField("{name}{|", keepPartsWhole(field("{name}|"), field("{name}{|")))
        assertField("|", keepPartsWhole(field("[{name}-{date}]"), field("|")))
        assertField("{na|me}", keepPartsWhole(field("{name}|"), field("{na|me}")))
    }
}
