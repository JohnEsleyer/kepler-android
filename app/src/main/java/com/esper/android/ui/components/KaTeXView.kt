package com.esper.android.ui.components

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.esper.android.ui.lexical.LatexSymbols
import org.json.JSONObject

/**
 * Kepler math shorthands shared by the Android KaTeX view and the desktop
 * editor. Keys are the macro names (with a leading backslash) and values are
 * the KaTeX expansions.
 */
const val KEPLER_KATEX_MACROS_JS = """
{
  "\\R": "\\mathbb{R}",
  "\\N": "\\mathbb{N}",
  "\\Z": "\\mathbb{Z}",
  "\\Q": "\\mathbb{Q}",
  "\\C": "\\mathbb{C}",
  "\\F": "\\mathbb{F}",
  "\\H": "\\mathbb{H}",
  "\\dd": "\\mathrm{d}",
  "\\dv": "\\frac{\\mathrm{d}#1}{\\mathrm{d}#2}",
  "\\pdv": "\\frac{\\partial #1}{\\partial #2}",
  "\\grad": "\\nabla",
  "\\curl": "\\nabla \\times",
  "\\divg": "\\nabla \\cdot",
  "\\ket": "\\left|#1\\right\\rangle",
  "\\bra": "\\left\\langle#1\\right|",
  "\\braket": "\\left\\langle#1\\middle|#2\\right\\rangle",
  "\\expval": "\\left\\langle#1\\right\\rangle",
  "\\abs": "\\left|#1\\right|",
  "\\norm": "\\left\\|#1\\right\\|",
  "\\inner": "\\left\\langle#1, #2\\right\\rangle",
  "\\floor": "\\left\\lfloor#1\\right\\rfloor",
  "\\ceil": "\\left\\lceil#1\\right\\rceil",
  "\\T": "^{\\mathsf{T}}",
  "\\dag": "^{\\dagger}"
}
"""

private val KATEX_ENV_MAP = listOf(
    "equation*" to "aligned",
    "equation" to "aligned",
    "align*" to "aligned",
    "align" to "aligned",
    "gather*" to "gathered",
    "gather" to "gathered",
    "multline*" to "gathered",
    "multline" to "gathered",
    "eqnarray*" to "aligned",
    "eqnarray" to "aligned",
    "flalign*" to "aligned",
    "flalign" to "aligned",
    "alignat*" to "aligned",
    "alignat" to "aligned",
    "split" to "aligned",
    "dmath" to "aligned",
    "displaylines" to "gathered"
)

/**
 * Normalizes LaTeX that LLMs tend to emit into something KaTeX accepts.
 * Mirrors the desktop `sanitizeForKaTeX`.
 */
internal fun sanitizeForKaTeX(input: String): String {
    if (input.isBlank()) return ""
    var s = input.trim()

    // Strip surrounding delimiters if the whole expression still carries them.
    s = when {
        s.length >= 4 && s.startsWith("$$") && s.endsWith("$$") -> s.substring(2, s.length - 2).trim()
        s.startsWith("\\[") && s.endsWith("\\]") -> s.substring(2, s.length - 2).trim()
        s.startsWith("\\(") && s.endsWith("\\)") -> s.substring(2, s.length - 2).trim()
        s.length >= 2 && s.startsWith("$") && s.endsWith("$") -> s.substring(1, s.length - 1).trim()
        else -> s
    }

    // Display metadata commands unsupported by KaTeX.
    s = s.replace(Regex("""\\label\{[^{}]*\}"""), "")
    s = s.replace(Regex("""\\tag\*?\{[^{}]*\}"""), "")

    for ((from, to) in KATEX_ENV_MAP) {
        val escaped = Regex.escape(from)
        s = s.replace(Regex("""\\begin\{$escaped\}""")) { "\\begin{$to}" }
        s = s.replace(Regex("""\\end\{$escaped\}""")) { "\\end{$to}" }
    }

    // Unwrap delimiter variants inside an already-extracted equation.
    s = s.replace(Regex("""\\\(([\s\S]*?)\\\)""")) { it.groupValues[1] }
    s = s.replace(Regex("""\\\[([\s\S]*?)\\\]""")) { it.groupValues[1] }
    return s.trim()
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun KaTeXMathView(
    latex: String,
    isDisplayMode: Boolean = true,
    modifier: Modifier = Modifier
) {
    val cleanedLatex = remember(latex) { sanitizeForKaTeX(latex) }
    val fallbackText = remember(cleanedLatex) { LatexSymbols.toInlineText(cleanedLatex) }
    val latexJson = remember(cleanedLatex) { JSONObject.quote(cleanedLatex) }
    val fallbackJson = remember(fallbackText) { JSONObject.quote(fallbackText) }
    var renderedHeightDp by remember(latex) { mutableStateOf(if (isDisplayMode) 64 else 34) }

    val html = remember(latexJson, fallbackJson, isDisplayMode) {
        """
        <!DOCTYPE html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width, initial-scale=1.0, user-scalable=no">
          <link rel="stylesheet" href="file:///android_asset/katex/katex.min.css">
          <script defer src="file:///android_asset/katex/katex.min.js"></script>
          <style>
            * { box-sizing: border-box; margin: 0; padding: 0; }
            html, body {
              background-color: transparent;
              color: #E0E7FF;
              font-size: 15px;
              display: flex;
              align-items: center;
              justify-content: ${if (isDisplayMode) "center" else "flex-start"};
              min-height: 100%;
              overflow-x: auto;
              overflow-y: hidden;
            }
            #math { padding: 4px 6px; }
            .katex { font-size: 1.15em; color: #C7D2FE; }
          </style>
        </head>
        <body>
          <div id="math"></div>
          <script>
            window.addEventListener('DOMContentLoaded', () => {
              const target = document.getElementById('math');
              try {
                katex.render($latexJson, target, {
                  displayMode: ${isDisplayMode},
                  throwOnError: false,
                  strict: false,
                  trust: true,
                  macros: $KEPLER_KATEX_MACROS_JS
                });
                requestAnimationFrame(() => {
                  target.dispatchEvent(new Event('kepler:math-rendered'));
                });
              } catch (e) {
                target.innerText = $fallbackJson;
              }
            });
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF060B1A))
            .padding(vertical = if (isDisplayMode) 8.dp else 2.dp, horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                    setBackgroundColor(0)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = true
                    webViewClient = object : WebViewClient() {
                        private fun measure(view: WebView) {
                            view.evaluateJavascript("document.getElementById('math').scrollHeight") { raw ->
                                val measuredDp = raw?.toFloatOrNull()?.toInt()
                                if (measuredDp != null && measuredDp > 0) {
                                    renderedHeightDp = maxOf(
                                        if (isDisplayMode) 58 else 34,
                                        measuredDp + 16
                                    )
                                }
                            }
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            val target = view ?: return
                            measure(target)
                            // KaTeX may finish typesetting just after the page
                            // reports as loaded; measure once more on the next frame.
                            target.postDelayed({ measure(target) }, 120)
                        }
                    }
                    tag = html
                    loadDataWithBaseURL("file:///android_asset/katex/", html, "text/html", "UTF-8", null)
                }
            },
            update = { wv ->
                if (wv.tag != html) {
                    wv.tag = html
                    wv.loadDataWithBaseURL("file:///android_asset/katex/", html, "text/html", "UTF-8", null)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(renderedHeightDp.dp)
        )
    }
}
