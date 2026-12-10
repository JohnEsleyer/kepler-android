package com.esper.android.ui.lexical

/**
 * The Kepler formatting specification copied to the clipboard from the
 * chapters drawer. Feed it to an LLM so its output renders cleanly in Kepler.
 */
val KEPLER_LLM_TXT: String = """
# Kepler — LLM Formatting Specification (llm.txt)

You are writing content for **Kepler**, an offline-first, folder-backed interactive knowledge & science notebook app (Desktop + Android). Follow these formatting rules strictly so notes, math, code, tables, subpages, and companion visuals render cleanly.

## 1. Document & Block Structure
- **Chapter Title**: Always begin a chapter with a single H1 heading (`# Title`). Kepler derives the chapter title from the first non-empty line.
- **Blank Line Separators**: Separate every block (headings, paragraphs, lists, code blocks, math blocks, tables, blockquotes, horizontal rules `---`) with **one blank line** (`\n\n`).
- **Paragraphs**: Keep related sentences on one paragraph block; use two trailing spaces (`  \n`) for an explicit hard line break.
- **Headings**: `#` through `######`.
- **Quotes**: Prefix quote lines with `> `.
- **Horizontal Rule**: `---` on its own line.

## 2. Inline Formatting
- **Bold**: `**text**`
- **Italic**: `*text*`
- **Strikethrough**: `~~text~~`
- **Highlight**: `==text==`
- **Inline Code**: `code`
- **Links**: `[label](https://example.com)` (also supports `mailto:`, `tel:`)
- **Timestamps**: `[MM:SS]` or `[H:MM:SS]` (clickable seek tags)
- **Emoji Shortcodes**: `:rocket:`, `:sparkles:`, `:bulb:`, `:white_check_mark:`, `:warning:`

## 3. Lists & Tasks
- Unordered list: `- item` (indent sub-items by 2 or 4 spaces: `  - sub-item`)
- Ordered list: `1. item`, `2. item`
- Task list: `- [ ] todo` and `- [x] done`

## 4. Code Blocks
Always fence code with an explicit language tag (`cpp`, `c`, `python`, `rust`, `javascript`, `typescript`, `kotlin`, `java`, `go`, `php`, `csharp`, `bash`, `sql`, `json`, `html`, `css`, `markdown`):
```python
def orbital_period(a, mu):
    return 2 * math.pi * math.sqrt(a**3 / mu)
```

## 5. Tables (GFM)
Use standard pipe tables with alignment colons and **no blank lines inside the table**:
| Quantity | Symbol | Unit |
| :--- | :---: | ---: |
| Velocity | §v§ | §\text{m/s}§ |

## 6. Math & KaTeX Lexical Notations
- **Inline Math**: Always wrap inline formulas in single dollar signs `§ ... §` (or `\(...\)`), e.g. `§E = mc^2§`, `§\vec{F} = m\vec{a}§`. Never leave bare LaTeX commands outside math delimiters.
- **Display / Block Math**: Use `§§` on its own lines (or `\[ ... \]` or ```` ```math ```` / ```` ```latex ```` fences) with a blank line before and after:
§§
\int_{0}^{\infty} e^{-x^2}\,\dd x = \frac{\sqrt{\pi}}{2}
§§
- **Multi-line Environments**: `\begin{aligned} ... \end{aligned}`, `\begin{pmatrix} ... \end{pmatrix}`, `\begin{bmatrix} ... \end{bmatrix}`, `\begin{cases} ... \end{cases}` are supported natively.
- **Kepler Math Shorthand Macros** (supported in both display KaTeX & inline rendering):
  - Number Sets: `\R`, `\N`, `\Z`, `\Q`, `\C`, `\F`, `\H`
  - Calculus & Vectors: `\dd`, `\dv{y}{x}`, `\pdv{f}{x}`, `\grad`, `\curl`, `\divg`, `\vec{v}`, `\hat{u}`, `\dot{x}`, `\ddot{x}`
  - Quantum / Dirac: `\bra{\psi}`, `\ket{\psi}`, `\braket{\phi}{\psi}`, `\expval{A}`
  - Norms & Brackets: `\abs{x}`, `\norm{v}`, `\inner{u}{v}`, `\floor{x}`, `\ceil{x}`
  - Linear Algebra: `\T` (transpose), `\dag` (Hermitian conjugate)

## 7. Subpages & Companion Visuals
- **Subpage Block**: Put `[Subpage Title](kepler-page://<id>)` on its own line to create a clickable Notion-style child page card (`subpages/<id>.md`).
- **Companion Visuals (`visuals/01_name.html`)**: Self-contained single-file HTML5/Canvas/SVG/JS simulations matched to chapter number (`01_` -> Chapter 1). Use dark backgrounds (`#020617` / `#030712`) and indigo accents (`#818cf8` / `#6366f1`).
- **Active Recall (`questions.json`)**: Array of `{"id": "q-1", "title": "...", "answer": "...", "position": 0}` where `answer` uses Kepler Markdown + KaTeX.

## 8. Output Rule for AI Responses
Return clean, directly pasteable Kepler Markdown (do **not** wrap the entire response in an outer ```` ```markdown ```` code block).
""".trimIndent().replace('§', '$')
