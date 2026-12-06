package com.esper.android.ui.lexical

object LatexSymbols {

    private val symbols = mapOf(
        // Arrows
        "rightarrow" to "\u2192", "to" to "\u2192", "longrightarrow" to "\u27F6",
        "leftarrow" to "\u2190", "gets" to "\u2190", "longleftarrow" to "\u27F5",
        "leftrightarrow" to "\u2194", "Rightarrow" to "\u21D2", "implies" to "\u21D2",
        "Longrightarrow" to "\u27F9", "Leftarrow" to "\u21D0", "impliedby" to "\u21D0",
        "Longleftarrow" to "\u27F8", "Leftrightarrow" to "\u21D4", "iff" to "\u21D4",
        "Longleftrightarrow" to "\u27FA", "mapsto" to "\u21A6",
        "uparrow" to "\u2191", "downarrow" to "\u2193", "updownarrow" to "\u2195",
        "Uparrow" to "\u21D1", "Downarrow" to "\u21D3",
        "nearrow" to "\u2197", "searrow" to "\u2198", "swarrow" to "\u2199", "nwarrow" to "\u2196",

        // Operators and relations
        "times" to "\u00D7", "div" to "\u00F7", "cdot" to "\u00B7",
        "pm" to "\u00B1", "mp" to "\u2213",
        "leq" to "\u2264", "le" to "\u2264", "geq" to "\u2265", "ge" to "\u2265",
        "neq" to "\u2260", "ne" to "\u2260", "approx" to "\u2248", "equiv" to "\u2261",
        "cong" to "\u2245", "sim" to "\u223C", "propto" to "\u221D",
        "infty" to "\u221E", "sum" to "\u2211", "prod" to "\u220F", "int" to "\u222B",
        "partial" to "\u2202", "nabla" to "\u2207",
        "forall" to "\u2200", "exists" to "\u2203", "nexists" to "\u2204",
        "in" to "\u2208", "notin" to "\u2209", "ni" to "\u220B",
        "subset" to "\u2282", "supset" to "\u2283", "subseteq" to "\u2286", "supseteq" to "\u2287",
        "cup" to "\u222A", "cap" to "\u2229", "land" to "\u2227", "lor" to "\u2228",
        "neg" to "\u00AC", "lnot" to "\u00AC",
        "emptyset" to "\u2205", "varnothing" to "\u2205",
        "therefore" to "\u2234", "because" to "\u2235",
        "ldots" to "\u2026", "dots" to "\u2026", "cdots" to "\u22EF",
        "circ" to "\u2218", "degree" to "\u00B0", "prime" to "\u2032",
        "ast" to "\u2217", "star" to "\u22C6", "bullet" to "\u2022",
        "oplus" to "\u2295", "otimes" to "\u2297",
        "perp" to "\u22A5", "parallel" to "\u2225", "angle" to "\u2220", "triangle" to "\u25B3",
        "ell" to "\u2113", "hbar" to "\u210F", "Re" to "\u211C", "Im" to "\u2111", "aleph" to "\u2135",

        // Greek
        "alpha" to "\u03B1", "beta" to "\u03B2", "gamma" to "\u03B3", "delta" to "\u03B4",
        "epsilon" to "\u03B5", "varepsilon" to "\u03F5", "zeta" to "\u03B6", "eta" to "\u03B7",
        "theta" to "\u03B8", "vartheta" to "\u03D1", "iota" to "\u03B9", "kappa" to "\u03BA",
        "lambda" to "\u03BB", "mu" to "\u03BC", "nu" to "\u03BD", "xi" to "\u03BE",
        "pi" to "\u03C0", "varpi" to "\u03D6", "rho" to "\u03C1", "sigma" to "\u03C3",
        "varsigma" to "\u03C2", "tau" to "\u03C4", "upsilon" to "\u03C5", "phi" to "\u03C6",
        "varphi" to "\u03D5", "chi" to "\u03C7", "psi" to "\u03C8", "omega" to "\u03C9",
        "Gamma" to "\u0393", "Delta" to "\u0394", "Theta" to "\u0398", "Lambda" to "\u039B",
        "Xi" to "\u039E", "Pi" to "\u03A0", "Sigma" to "\u03A3", "Upsilon" to "\u03A5",
        "Phi" to "\u03A6", "Psi" to "\u03A8", "Omega" to "\u03A9"
    )

    private val plainFunctions = setOf(
        "sin", "cos", "tan", "cot", "sec", "csc",
        "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh",
        "log", "ln", "lg", "exp", "lim", "limsup", "liminf",
        "max", "min", "sup", "inf", "arg", "deg", "det", "dim", "gcd", "lcm", "Pr",
        "mod", "bmod", "pmod"
    )

    private val ignoredModifiers = setOf(
        "left", "right", "bigl", "bigr", "Bigl", "Bigr", "big", "Big", "displaystyle", "textstyle"
    )

    private val spaceCommands = setOf("quad", "qquad", "enspace", "thinspace")

    private val textCommands = setOf(
        "text", "textrm", "textsf", "texttt", "mathrm", "mathbf", "mathit", "mathcal", "operatorname"
    )

    private val combiningAccents = mapOf(
        "vec" to "\u20D7",
        "hat" to "\u0302",
        "widehat" to "\u0302",
        "bar" to "\u0304",
        "overline" to "\u0304",
        "dot" to "\u0307",
        "tilde" to "\u0303"
    )

    private val blackboardLetters = mapOf(
        'R' to "\u211D", 'N' to "\u2115", 'Z' to "\u2124",
        'Q' to "\u211A", 'C' to "\u2102", 'P' to "\u2119"
    )

    private val superscripts = mapOf(
        '0' to '\u2070', '1' to '\u00B9', '2' to '\u00B2', '3' to '\u00B3',
        '4' to '\u2074', '5' to '\u2075', '6' to '\u2076', '7' to '\u2077',
        '8' to '\u2078', '9' to '\u2079', '+' to '\u207A', '-' to '\u207B',
        '=' to '\u207C', '(' to '\u207D', ')' to '\u207E', 'n' to '\u207F',
        'i' to '\u2071'
    )

    private val subscripts = mapOf(
        '0' to '\u2080', '1' to '\u2081', '2' to '\u2082', '3' to '\u2083',
        '4' to '\u2084', '5' to '\u2085', '6' to '\u2086', '7' to '\u2087',
        '8' to '\u2088', '9' to '\u2089', '+' to '\u208A', '-' to '\u208B',
        '=' to '\u208C', '(' to '\u208D', ')' to '\u208E',
        'a' to '\u2090', 'e' to '\u2091', 'o' to '\u2092', 'x' to '\u2093',
        'h' to '\u2095', 'k' to '\u2096', 'l' to '\u2097', 'm' to '\u2098',
        'n' to '\u2099', 'p' to '\u209A', 's' to '\u209B', 't' to '\u209C'
    )

    private val vulgarFractions = mapOf(
        ("1" to "2") to "\u00BD", ("1" to "3") to "\u2153", ("2" to "3") to "\u2154",
        ("1" to "4") to "\u00BC", ("3" to "4") to "\u00BE", ("1" to "5") to "\u2155",
        ("2" to "5") to "\u2156", ("3" to "5") to "\u2157", ("4" to "5") to "\u2158",
        ("1" to "6") to "\u2159", ("5" to "6") to "\u215A", ("1" to "8") to "\u215B",
        ("3" to "8") to "\u215C", ("5" to "8") to "\u215D", ("7" to "8") to "\u215E"
    )

    /** Converts inline LaTeX expressions into readable Unicode notation. */
    fun toInlineText(latex: String): String {
        if (latex.isEmpty()) return latex
        if ('\\' !in latex && '^' !in latex && '_' !in latex) return latex

        val out = StringBuilder(latex.length)
        var index = 0
        while (index < latex.length) {
            val char = latex[index]

            // Superscripts / subscripts: ^\circ, ^{...}, ^2, _{...}, _1
            if ((char == '^' || char == '_') && index + 1 < latex.length) {
                val isSuper = char == '^'
                val (rawArg, nextIdx) = readArgument(latex, index + 1)
                if (rawArg != null) {
                    val trimmedArg = rawArg.trim()
                    if (isSuper && (trimmedArg == "\\circ" || trimmedArg == "\\degree")) {
                        out.append('\u00B0') // °
                    } else {
                        val translated = toInlineText(trimmedArg)
                        val table = if (isSuper) superscripts else subscripts
                        if (translated.isNotEmpty() && translated.all { it in table }) {
                            translated.forEach { out.append(table.getValue(it)) }
                        } else if (translated.length == 1) {
                            out.append(char).append(translated)
                        } else {
                            out.append(char).append('(').append(translated).append(')')
                        }
                    }
                    index = nextIdx
                    continue
                }
            }

            if (char != '\\' || index + 1 >= latex.length) {
                out.append(char)
                index++
                continue
            }

            val next = latex[index + 1]
            if (!next.isLetter()) {
                when (next) {
                    ',', ';', ':', ' ' -> out.append(' ')
                    '\\' -> out.append('\n')
                    '%', '$', '&', '#', '_', '{', '}' -> out.append(next)
                    else -> out.append(next)
                }
                index += 2
                continue
            }

            var end = index + 1
            while (end < latex.length && latex[end].isLetter()) end++
            val name = latex.substring(index + 1, end)

            when {
                name in ignoredModifiers -> {
                    index = end
                    if (index < latex.length && latex[index] == ' ') index++
                }
                name in spaceCommands -> {
                    out.append("  ")
                    index = end
                }
                name == "frac" || name == "dfrac" || name == "tfrac" -> {
                    val (numRaw, afterNum) = readBraceGroup(latex, end)
                    if (numRaw != null) {
                        val (denRaw, afterDen) = readBraceGroup(latex, afterNum)
                        val num = toInlineText(numRaw.trim())
                        if (denRaw != null) {
                            val den = toInlineText(denRaw.trim())
                            val vulgar = vulgarFractions[num to den]
                            if (vulgar != null) {
                                out.append(vulgar)
                            } else {
                                out.append(wrapIfCompound(num)).append(" / ").append(wrapIfCompound(den))
                            }
                            index = afterDen
                        } else {
                            // Incomplete fraction like \frac{\text{Opposite}}
                            out.append(wrapIfCompound(num)).append(" / …")
                            index = afterNum
                        }
                    } else {
                        out.append("\\frac")
                        index = end
                    }
                }
                name == "sqrt" -> {
                    var cursor = skipSpaces(latex, end)
                    var rootPrefix = ""
                    if (cursor < latex.length && latex[cursor] == '[') {
                        val closeBracket = latex.indexOf(']', cursor + 1)
                        if (closeBracket != -1) {
                            val n = toInlineText(latex.substring(cursor + 1, closeBracket).trim())
                            rootPrefix = buildString {
                                n.forEach { append(superscripts[it] ?: it) }
                            }
                            cursor = closeBracket + 1
                        }
                    }
                    val (argRaw, afterArg) = readBraceGroup(latex, cursor)
                    if (argRaw != null) {
                        val inner = toInlineText(argRaw.trim())
                        out.append(rootPrefix).append('\u221A')
                        if (inner.length > 1) out.append('(').append(inner).append(')') else out.append(inner)
                        index = afterArg
                    } else {
                        out.append('\u221A')
                        index = end
                    }
                }
                name == "mathbb" -> {
                    val (argRaw, afterArg) = readBraceGroup(latex, end)
                    if (argRaw != null) {
                        argRaw.trim().forEach { ch -> out.append(blackboardLetters[ch] ?: ch) }
                        index = afterArg
                    } else {
                        out.append("\\mathbb")
                        index = end
                    }
                }
                name in combiningAccents -> {
                    val (argRaw, afterArg) = readBraceGroup(latex, end)
                    if (argRaw != null) {
                        out.append(toInlineText(argRaw.trim())).append(combiningAccents.getValue(name))
                        index = afterArg
                    } else {
                        index = end
                    }
                }
                name in textCommands -> {
                    val (argRaw, afterArg) = readBraceGroup(latex, end)
                    if (argRaw != null) {
                        out.append(argRaw)
                        index = afterArg
                    } else {
                        out.append('\\').append(name)
                        index = end
                    }
                }
                name in plainFunctions -> {
                    out.append(name)
                    index = end
                }
                else -> {
                    val symbol = symbols[name]
                    if (symbol != null) {
                        out.append(symbol)
                    } else {
                        out.append('\\').append(name)
                    }
                    index = end
                }
            }
        }
        return out.toString()
    }

    private fun wrapIfCompound(expr: String): String {
        val needsParens = expr.any { it == '+' || it == '-' || it == '=' }
        return if (needsParens && !(expr.startsWith('(') && expr.endsWith(')'))) "($expr)" else expr
    }

    private fun skipSpaces(text: String, from: Int): Int {
        var i = from
        while (i < text.length && text[i].isWhitespace()) i++
        return i
    }

    private fun readBraceGroup(text: String, from: Int): Pair<String?, Int> {
        val brace = skipSpaces(text, from)
        if (brace >= text.length || text[brace] != '{') return null to from
        val close = matchingBrace(text, brace) ?: return null to from
        return text.substring(brace + 1, close) to (close + 1)
    }

    /** Reads either `{group}`, `\command`, or a single character after `^`/`_`. */
    private fun readArgument(text: String, from: Int): Pair<String?, Int> {
        if (from >= text.length) return null to from
        if (text[from] == '{') return readBraceGroup(text, from)
        if (text[from] == '\\') {
            var end = from + 1
            while (end < text.length && text[end].isLetter()) end++
            if (end > from + 1) return text.substring(from, end) to end
        }
        return text.substring(from, from + 1) to (from + 1)
    }

    private fun matchingBrace(text: String, open: Int): Int? {
        var depth = 0
        for (i in open until text.length) {
            when (text[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return i
                }
            }
        }
        return null
    }
}
