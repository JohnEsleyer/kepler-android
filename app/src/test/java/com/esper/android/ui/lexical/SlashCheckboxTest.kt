package com.esper.android.ui.lexical

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SlashCheckboxTest {

    private fun field(text: String) = TextFieldValue(text, TextRange(text.length))

    @Test
    fun `slash checkbox expands to an unchecked task item`() {
        val result = expandSlashCheckbox(field("/checkbox"))!!
        assertEquals("- [ ] ", result.text)
        assertEquals(result.text.length, result.selection.start)
    }

    @Test
    fun `slash checkbox keeps the provided title`() {
        val result = expandSlashCheckbox(field("/checkbox buy milk"))!!
        assertEquals("- [ ] buy milk", result.text)
    }

    @Test
    fun `slash checkbox respects the current line and indentation`() {
        val input = TextFieldValue("intro\n/checkbox task", TextRange("intro\n/checkbox task".length))
        val result = expandSlashCheckbox(input, indentPrefix = "  ")!!
        assertEquals("intro\n  - [ ] task", result.text)
    }

    @Test
    fun `other slash commands are untouched`() {
        assertNull(expandSlashCheckbox(field("/code")))
        assertNull(expandSlashCheckbox(field("plain text")))
    }
}
