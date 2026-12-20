package com.esper.android.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KaTeXSanitizeTest {

    @Test
    fun `unsupported environments are mapped to KaTeX equivalents`() {
        assertEquals(
            "\\begin{aligned}\nx &= 1\n\\end{aligned}",
            sanitizeForKaTeX("\\begin{equation}\nx &= 1\n\\end{equation}")
        )
        assertEquals(
            "\\begin{aligned}\na &= b\n\\end{aligned}",
            sanitizeForKaTeX("\\begin{align*}\na &= b\n\\end{align*}")
        )
        assertEquals(
            "\\begin{gathered}\nx = y\n\\end{gathered}",
            sanitizeForKaTeX("\\begin{gather*}\nx = y\n\\end{gather*}")
        )
    }

    @Test
    fun `surrounding math delimiters are stripped`() {
        assertEquals("x^2", sanitizeForKaTeX("\$\$x^2\$\$"))
        assertEquals("x^2", sanitizeForKaTeX("\\[x^2\\]"))
        assertEquals("x^2", sanitizeForKaTeX("\\(x^2\\)"))
        assertEquals("x^2", sanitizeForKaTeX("\$x^2\$"))
    }

    @Test
    fun `labels and tags are removed`() {
        assertEquals("x = 1", sanitizeForKaTeX("x = 1 \\label{eq:one} \\tag{1}"))
    }

    @Test
    fun `nested delimiters inside an equation are unwrapped`() {
        assertEquals("a + b", sanitizeForKaTeX("\\[ a + b \\]").trim())
    }

    @Test
    fun `blank input stays blank`() {
        assertEquals("", sanitizeForKaTeX("   "))
    }
}
