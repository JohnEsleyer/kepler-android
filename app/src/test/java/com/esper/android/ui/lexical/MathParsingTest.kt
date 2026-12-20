package com.esper.android.ui.lexical

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MathParsingTest {

    @Test
    fun `single line display math is parsed as a math block`() {
        val block = LexicalParser.parseToLexicalAst("\$\$E = mc^2\$\$").single() as LexicalMathBlockNode
        assertEquals("E = mc^2", block.latex)
    }

    @Test
    fun `multi line display math keeps inner lines`() {
        val block = LexicalParser.parseToLexicalAst("\$\$\na = 1 \\\\\nb = 2\n\$\$").single() as LexicalMathBlockNode
        assertEquals("a = 1 \\\\\nb = 2", block.latex)
    }

    @Test
    fun `bare math environment is parsed as a math block`() {
        val block = LexicalParser.parseToLexicalAst(
            "\\begin{align*}\nx &= 1 \\\\\ny &= 2\n\\end{align*}"
        ).single() as LexicalMathBlockNode
        assertTrue(block.latex.startsWith("\\begin{align*}"))
        assertTrue(block.latex.endsWith("\\end{align*}"))
    }

    @Test
    fun `math fence languages become math blocks`() {
        val block = LexicalParser.parseToLexicalAst("```math\nE = mc^2\n```").single() as LexicalMathBlockNode
        assertEquals("E = mc^2", block.latex)
    }

    @Test
    fun `currency amounts are not mistaken for inline math`() {
        val nodes = LexicalInline.toNodes("It costs \$5 and \$10 today")
        assertTrue(nodes.none { it is LexicalInlineMathNode })
        val text = nodes.joinToString("") { it.plainText }
        assertEquals("It costs \$5 and \$10 today", text)
    }

    @Test
    fun `single line paren math is parsed`() {
        val math = LexicalInline.toNodes("Result: \\(x^2\\)").filterIsInstance<LexicalInlineMathNode>().single()
        assertEquals("x^2", math.latex)
    }
}
