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

        // Calculus, products and relations
        "iint" to "\u222C", "iiint" to "\u222D", "oint" to "\u222E", "oiint" to "\u222F",
        "coprod" to "\u2210", "bigcup" to "\u22C3", "bigcap" to "\u22C2",
        "bigoplus" to "\u2A01", "bigotimes" to "\u2A02",
        "bigvee" to "\u22C1", "bigwedge" to "\u22C0",
        "ll" to "\u226A", "gg" to "\u226B", "doteq" to "\u2250",
        "simeq" to "\u2243", "asymp" to "\u224D",
        "vdash" to "\u22A2", "vDash" to "\u22A8", "models" to "\u22A8",
        "subsetneq" to "\u228A", "supsetneq" to "\u228B", "setminus" to "\u2216",
        "sqsubset" to "\u228F", "sqsubseteq" to "\u2291", "sqsupseteq" to "\u2292",
        "top" to "\u22A4", "bot" to "\u22A5",
        "langle" to "\u27E8", "rangle" to "\u27E9",
        "lfloor" to "\u230A", "rfloor" to "\u230B",
        "lceil" to "\u2308", "rceil" to "\u2309",
        "lVert" to "\u2016", "rVert" to "\u2016", "Vert" to "\u2016",
        "lvert" to "|", "rvert" to "|", "mid" to "\u2223", "nmid" to "\u2224",
        "vdots" to "\u22EE", "ddots" to "\u22F1",
        "square" to "\u25A1", "blacksquare" to "\u25A0", "lozenge" to "\u25CA",
        "dagger" to "\u2020", "dag" to "\u2020", "ddagger" to "\u2021",
        "ominus" to "\u2296", "oslash" to "\u2298", "odot" to "\u2299",
        "hookrightarrow" to "\u21AA", "hookleftarrow" to "\u21A9",
        "rightleftharpoons" to "\u21CC", "rightsquigarrow" to "\u21DD",
        "longmapsto" to "\u27FC",
        "wp" to "\u2118", "mho" to "\u2127", "angstrom" to "\u00C5",
        // Kepler number-set & calculus shorthands
        "R" to "\u211D", "N" to "\u2115", "Z" to "\u2124",
        "Q" to "\u211A", "C" to "\u2102",
        "dd" to "d", "grad" to "\u2207", "curl" to "\u2207\u00D7",
        "divg" to "\u2207\u00B7", "T" to "\u1D40",
        "varkappa" to "\u03F0", "varrho" to "\u03F1",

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
        "text", "textrm", "textsf", "texttt", "mathrm", "mathbf", "mathit", "operatorname"
    )

    private val combiningAccents = mapOf(
        "vec" to "\u20D7", "hat" to "\u0302", "widehat" to "\u0302",
        "bar" to "\u0304", "overline" to "\u0304", "underline" to "\u0332",
        "dot" to "\u0307", "ddot" to "\u0308",
        "tilde" to "\u0303", "widetilde" to "\u0303",
        "check" to "\u030C", "breve" to "\u0306",
        "acute" to "\u0301", "grave" to "\u0300"
    )

    private val blackboardLetters = mapOf(
        'A' to "\uD835\uDD38", 'B' to "\uD835\uDD39", 'C' to "\u2102",
        'D' to "\uD835\uDD3B", 'E' to "\uD835\uDD3C", 'F' to "\uD835\uDD3D",
        'G' to "\uD835\uDD3E", 'H' to "\u210D", 'I' to "\uD835\uDD40",
        'J' to "\uD835\uDD41", 'K' to "\uD835\uDD42", 'L' to "\uD835\uDD43",
        'M' to "\uD835\uDD44", 'N' to "\u2115", 'O' to "\uD835\uDD46",
        'P' to "\u2119", 'Q' to "\u211A", 'R' to "\u211D",
        'S' to "\uD835\uDD4A", 'T' to "\uD835\uDD4B", 'U' to "\uD835\uDD4C",
        'V' to "\uD835\uDD4D", 'W' to "\uD835\uDD4E", 'X' to "\uD835\uDD4F",
        'Y' to "\uD835\uDD50", 'Z' to "\u2124", '1' to "\uD835\uDFD9"
    )

    private val calligraphicLetters = mapOf(
        'A' to "\uD835\uDC9C", 'B' to "\u212C", 'C' to "\uD835\uDC9E",
        'D' to "\uD835\uDC9F", 'E' to "\u2130", 'F' to "\u2131",
        'G' to "\uD835\uDCA2", 'H' to "\u210B", 'I' to "\u2110",
        'J' to "\uD835\uDCA5", 'K' to "\uD835\uDCA6", 'L' to "\u2112",
        'M' to "\u2133", 'N' to "\uD835\uDCA9", 'O' to "\uD835\uDCAA",
        'P' to "\uD835\uDCAB", 'Q' to "\uD835\uDCAC", 'R' to "\u211B",
        'S' to "\uD835\uDCAE", 'T' to "\uD835\uDCAF", 'U' to "\uD835\uDCB0",
        'V' to "\uD835\uDCB1", 'W' to "\uD835\uDCB2", 'X' to "\uD835\uDCB3",
        'Y' to "\uD835\uDCB4", 'Z' to "\uD835\uDCB5"
    )

    private val superscripts = mapOf(
        '0' to '\u2070', '1' to '\u00B9', '2' to '\u00B2', '3' to '\u00B3',
        '4' to '\u2074', '5' to '\u2075', '6' to '\u2076', '7' to '\u2077',
        '8' to '\u2078', '9' to '\u2079', '+' to '\u207A', '-' to '\u207B',
        '=' to '\u207C', '(' to '\u207D', ')' to '\u207E',
        'a' to '\u1D43', 'b' to '\u1D47', 'c' to '\u1D9C', 'd' to '\u1D48',
        'e' to '\u1D49', 'f' to '\u1DA0', 'g' to '\u1D4D', 'h' to '\u02B0',
        'i' to '\u2071', 'j' to '\u02B2', 'k' to '\u1D4F', 'l' to '\u02E1',
        'm' to '\u1D50', 'n' to '\u207F', 'o' to '\u1D52', 'p' to '\u1D56',
        'r' to '\u02B3', 's' to '\u02E2', 't' to '\u1D57', 'u' to '\u1D58',
        'v' to '\u1D5B', 'w' to '\u02B7', 'x' to '\u02E3', 'y' to '\u02B8',
        'z' to '\u1DBB', 'T' to '\u1D40'
    )

    private val subscripts = mapOf(
        '0' to '\u2080', '1' to '\u2081', '2' to '\u2082', '3' to '\u2083',
        '4' to '\u2084', '5' to '\u2085', '6' to '\u2086', '7' to '\u2087',
        '8' to '\u2088', '9' to '\u2089', '+' to '\u208A', '-' to '\u208B',
        '=' to '\u208C', '(' to '\u208D', ')' to '\u208E',
        'a' to '\u2090', 'e' to '\u2091', 'h' to '\u2095', 'i' to '\u1D62',
        'j' to '\u2C7C', 'k' to '\u2096', 'l' to '\u2097', 'm' to '\u2098',
        'n' to '\u2099', 'o' to '\u2092', 'p' to '\u209A', 'r' to '\u1D63',
        's' to '\u209B', 't' to '\u209C', 'u' to '\u1D64', 'v' to '\u1D65',
        'x' to '\u2093'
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
                    '!' -> Unit // negative thin space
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
                name == "binom" -> {
                    val (nRaw, afterN) = readBraceGroup(latex, end)
                    val (kRaw, afterK) = if (nRaw != null) readBraceGroup(latex, afterN) else (null to end)
                    if (nRaw != null && kRaw != null) {
                        out.append("C(").append(toInlineText(nRaw.trim())).append(", ")
                            .append(toInlineText(kRaw.trim())).append(')')
                        index = afterK
                    } else {
                        out.append("\\binom")
                        index = end
                    }
                }
                name == "ket" -> {
                    val (argRaw, afterArg) = readBraceGroup(latex, end)
                    if (argRaw != null) {
                        out.append('|').append(toInlineText(argRaw.trim())).append('\u27E9')
                        index = afterArg
                    } else {
                        out.append("\\ket")
                        index = end
                    }
                }
                name == "bra" -> {
                    val (argRaw, afterArg) = readBraceGroup(latex, end)
                    if (argRaw != null) {
                        out.append('\u27E8').append(toInlineText(argRaw.trim())).append('|')
                        index = afterArg
                    } else {
                        out.append("\\bra")
                        index = end
                    }
                }
                name == "braket" -> {
                    val (aRaw, afterA) = readBraceGroup(latex, end)
                    val (bRaw, afterB) = if (aRaw != null) readBraceGroup(latex, afterA) else (null to end)
                    if (aRaw != null && bRaw != null) {
                        out.append('\u27E8').append(toInlineText(aRaw.trim())).append('|')
                            .append(toInlineText(bRaw.trim())).append('\u27E9')
                        index = afterB
                    } else {
                        out.append("\\braket")
                        index = end
                    }
                }
                name == "expval" -> {
                    val (argRaw, afterArg) = readBraceGroup(latex, end)
                    if (argRaw != null) {
                        out.append('\u27E8').append(toInlineText(argRaw.trim())).append('\u27E9')
                        index = afterArg
                    } else {
                        out.append("\\expval")
                        index = end
                    }
                }
                name == "abs" -> {
                    val (argRaw, afterArg) = readBraceGroup(latex, end)
                    if (argRaw != null) {
                        out.append('|').append(toInlineText(argRaw.trim())).append('|')
                        index = afterArg
                    } else {
                        out.append("\\abs")
                        index = end
                    }
                }
                name == "norm" -> {
                    val (argRaw, afterArg) = readBraceGroup(latex, end)
                    if (argRaw != null) {
                        out.append('\u2016').append(toInlineText(argRaw.trim())).append('\u2016')
                        index = afterArg
                    } else {
                        out.append("\\norm")
                        index = end
                    }
                }
                name == "inner" -> {
                    val (aRaw, afterA) = readBraceGroup(latex, end)
                    val (bRaw, afterB) = if (aRaw != null) readBraceGroup(latex, afterA) else (null to end)
                    if (aRaw != null && bRaw != null) {
                        out.append('\u27E8').append(toInlineText(aRaw.trim())).append(", ")
                            .append(toInlineText(bRaw.trim())).append('\u27E9')
                        index = afterB
                    } else {
                        out.append("\\inner")
                        index = end
                    }
                }
                name == "floor" -> {
                    val (argRaw, afterArg) = readBraceGroup(latex, end)
                    if (argRaw != null) {
                        out.append('\u230A').append(toInlineText(argRaw.trim())).append('\u230B')
                        index = afterArg
                    } else {
                        out.append("\\floor")
                        index = end
                    }
                }
                name == "ceil" -> {
                    val (argRaw, afterArg) = readBraceGroup(latex, end)
                    if (argRaw != null) {
                        out.append('\u2308').append(toInlineText(argRaw.trim())).append('\u2309')
                        index = afterArg
                    } else {
                        out.append("\\ceil")
                        index = end
                    }
                }
                name == "dv" || name == "pdv" -> {
                    val diffSym = if (name == "pdv") "\u2202" else "d"
                    val (numRaw, afterNum) = readBraceGroup(latex, end)
                    val (denRaw, afterDen) = if (numRaw != null) readBraceGroup(latex, afterNum) else (null to end)
                    if (numRaw != null && denRaw != null) {
                        val f = toInlineText(numRaw.trim())
                        val x = toInlineText(denRaw.trim())
                        out.append("$diffSym$f / $diffSym$x")
                        index = afterDen
                    } else {
                        out.append('\\').append(name)
                        index = end
                    }
                }
                name == "mathcal" -> {
                    val (argRaw, afterArg) = readBraceGroup(latex, end)
                    if (argRaw != null) {
                        argRaw.trim().forEach { ch -> out.append(calligraphicLetters[ch] ?: ch) }
                        index = afterArg
                    } else {
                        out.append("\\mathcal")
                        index = end
                    }
                }
                name == "begin" -> {
                    val (envRaw, afterEnv) = readBraceGroup(latex, end)
                    val endTag = if (envRaw != null) "\\end{${envRaw.trim()}}" else null
                    val closeIdx = if (endTag != null) latex.indexOf(endTag, afterEnv) else -1
                    if (envRaw != null && closeIdx != -1) {
                        val env = envRaw.trim()
                        val body = latex.substring(afterEnv, closeIdx).trim()
                        val rows = body.split("\\\\").map { row ->
                            row.split('&').joinToString(", ") { cell -> toInlineText(cell.trim()) }
                        }.joinToString("; ")
                        when {
                            env == "cases" -> out.append("{ ").append(rows).append(" }")
                            env == "vmatrix" || env == "Vmatrix" -> out.append("|").append(rows).append("|")
                            else -> out.append("[").append(rows).append("]")
                        }
                        index = closeIdx + endTag!!.length
                    } else {
                        out.append("\\begin")
                        index = end
                    }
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
