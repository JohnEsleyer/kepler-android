package com.esper.android.ui.lexical

import androidx.compose.ui.text.TextRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Detecting a Markdown paste inside the live field.
 *
 * The field has to tell three cases apart without seeing the clipboard:
 * ordinary typing (keep the caret), Enter (split the block) and a paste of
 * Markdown (leave the field so the parser can render it).
 */
class MarkdownPasteTest {

    private fun paste(
        old: String,
        new: String,
        selection: TextRange = TextRange(old.length),
        keepsNewlines: Boolean = false
    ) = pastedMarkdownIn(old, new, selection, keepsNewlines)

    @Test
    fun `typing a single character is not a paste`() {
        assertNull(paste("hello", "hello!"))
    }

    @Test
    fun `typing a plain word is not a paste`() {
        assertNull(paste("", "hello"))
    }

    @Test
    fun `pasting plain prose on one line is not a paste`() {
        assertNull(paste("", "Just a sentence."))
    }

    @Test
    fun `pasting a heading leaves the field`() {
        assertEquals("# Title", paste("", "# Title"))
    }

    @Test
    fun `pasting inline markdown leaves the field`() {
        assertEquals("a **bold** word", paste("", "a **bold** word"))
    }

    @Test
    fun `pasting several lines leaves the field`() {
        val pasted = "line one\nline two"
        assertEquals(pasted, paste("", pasted))
    }

    @Test
    fun `pasting over a selection returns only the inserted text`() {
        assertEquals(
            "## Heading",
            paste("Keep THIS.", "Keep ## Heading.", TextRange(5, 9))
        )
    }

    @Test
    fun `pasting a whole chatgpt answer leaves the field`() {
        val answer = "## Title\n\n- a\n- b\n\n```kotlin\nval x = 1\n```"
        assertEquals(answer, paste("", answer))
    }

    @Test
    fun `enter inside a paragraph is not a paste`() {
        assertNull(paste("hello", "hello\n"))
        assertNull(paste("hello", "hel\nlo", TextRange(3)))
    }

    @Test
    fun `code and math blocks keep their newlines`() {
        assertNull(paste("val x = 1", "val x = 1\nval y = 2", keepsNewlines = true))
        assertNull(paste("x^2", "x^2\n+ y", keepsNewlines = true))
    }

    @Test
    fun `pasting go and electronics markdown does not crash parser or inline`() {
        val text = """
An ampere (amp, I) is the flow rate of electric charge—specifically, 1 amp equals 1 coulomb of charge passing a point every second (about 6.24 \times 10^{18} electrons/sec). If you already think in Go, the cleanest mental model is channel throughput: how many charge units cross a wire per second, not how much energy each one carries.
Mapping Electronics to Go
| Concept | Electronics | Go Mental Model |
|---|---|---|
| Voltage (V) | Potential difference (volts) | Driving pressure / incentive to push values into a pipeline |
| Amperes (I) | Current (coulombs/sec) | Throughput (messages or charge units/sec past a tap) |
| Resistance (R) | Opposition to flow (ohms) | Backpressure, narrow buffer, or a rate.Limiter |
| Series path | Single loop | Chained stages—same throughput (I) everywhere |
| Parallel branches | Split wires | Fan-out / worker pool—currents sum (I_{\text{total}} = \sum I_k) |
Modeling Ohm's Law and Topologies in Go
Ohm's Law says I = V / R. Double the voltage (with fixed resistance) and current doubles; double the resistance and current halves.
package main

import "fmt"

type Circuit struct {
	Volts float64
	Ohms  float64
}

func (c Circuit) CurrentAmps() float64 {
	if c.Ohms <= 0 {
		return 0
	}
	return c.Volts / c.Ohms
}

func seriesCurrent(volts float64, resistors ...float64) float64 {
	var totalR float64
	for _, r := range resistors {
		totalR += r
	}
	return volts / totalR
}

func parallelCurrent(volts float64, resistors ...float64) (total float64, branches []float64) {
	for _, r := range resistors {
		i := volts / r
		branches = append(branches, i)
		total += i
	}
	return total, branches
}

func main() {
	ledBranch := Circuit{Volts: 5.0, Ohms: 250.0}
	fmt.Printf("Single branch: %.3f A (%.1f mA)\n", ledBranch.CurrentAmps(), ledBranch.CurrentAmps()*1000)

	// Series: identical current flows through every element
	fmt.Printf("Series (100Ω + 150Ω): %.3f A\n", seriesCurrent(5.0, 100.0, 150.0))

	// Parallel: currents add up, like fanning out across workers
	total, branches := parallelCurrent(5.0, 100.0, 250.0)
	fmt.Printf("Parallel total: %.3f A, branches: %v\n", total, branches)
}

Where the Go Analogy Breaks Down
 * Closed loop, not close(ch): Real current needs a return path (ground/reference) so charge isn't permanently stranded at one end.
 * Shared medium, not copied structs: Electrons don't get cloned per hop; a push at the source propagates an electromagnetic wave near light speed even though individual electrons drift slowly.
 * Thermal limits are non-linear: A Go channel happily drops or blocks without catching fire; real resistors convert P = I^2 R into heat, and exceeding a component's amp rating destroys it.
        """.trimIndent()

        val blocks = LexicalParser.parseToLexicalAst(text)
        assertTrue(blocks.isNotEmpty())
        val keys = blocks.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
    }
}
