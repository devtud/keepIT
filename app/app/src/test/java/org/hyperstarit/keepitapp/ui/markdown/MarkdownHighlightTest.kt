package org.hyperstarit.keepitapp.ui.markdown

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import org.hyperstarit.keepitapp.ui.theme.KeepItPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The editor's live styling. Its one hard rule is that the text comes back unchanged — the field
 * maps offsets one to one, so a single character added or lost would put the cursor in the wrong
 * place — and within that, the syntax is dimmed and the content styled.
 */
class MarkdownHighlightTest {

    private fun AnnotatedString.styled(predicate: (SpanStyle) -> Boolean): List<String> =
        spanStyles.filter { predicate(it.item) }.map { text.substring(it.start, it.end) }

    private val dim = KeepItPalette.Dim

    private fun markdownHighlight(source: String) = markdownHighlight(source, dim)

    private fun AnnotatedString.dimmed() = styled { it.color == dim.textFaint }

    @Test
    fun `the text is never changed, whatever it holds`() {
        val samples = listOf(
            "", "plain", "**bold** and *it* and ~~gone~~ and `code`", "# Title\ntext", "Title\n===",
            "- a\n  - b\n1. c\n- [x] d", "> quote\n> more", "```kotlin\nval x = 1\n```", "    indented",
            "[label](https://x.y) https://bare.example", "| a | b |\n|---|---|\n| 1 | 2 |", "\\*esc\\* &amp; <b>",
            "**unclosed", "- ", "***", "\t- tab\r\nwindows", "emoji 🎉 **bö**",
        )
        for (s in samples) assertEquals(s, markdownHighlight(s).text)
    }

    @Test
    fun `emphasis is styled with its markers dimmed`() {
        val out = markdownHighlight("**bold** text")
        assertEquals(listOf("**bold**"), out.styled { it.fontWeight == FontWeight.Bold })
        assertEquals(listOf("**", "**"), out.dimmed())
    }

    @Test
    fun `a heading is larger, its hashes dimmed`() {
        val out = markdownHighlight("# Title")
        assertEquals(listOf("# Title"), out.styled { it.fontWeight == FontWeight.SemiBold })
        assertEquals(listOf("# "), out.dimmed())
    }

    @Test
    fun `list markers are dimmed`() {
        assertEquals(listOf("- ", "1. "), markdownHighlight("- a\n\n1. b").dimmed())
    }

    @Test
    fun `a link's label is coloured and its syntax dimmed`() {
        val out = markdownHighlight("[label](https://x.y)")
        assertEquals(listOf("label"), out.styled { it.color == dim.accentInk })
        assertEquals(listOf("[", "](https://x.y)"), out.dimmed())
    }

    @Test
    fun `a bare URL is coloured whole`() {
        assertEquals(listOf("https://x.y"), markdownHighlight("go https://x.y").styled { it.color == dim.accentInk })
    }

    @Test
    fun `a code block is monospaced, its fences dimmed`() {
        val out = markdownHighlight("```\ncode\n```")
        assertTrue(out.styled { it.fontFamily == FontFamily.Monospace }.contains("```\ncode\n```"))
        assertEquals(listOf("```", "```"), out.dimmed())
    }

    /** The lines with a gap below them: what stands before each line break that is drawn lower. */
    private fun AnnotatedString.gapsBelow() = spanStyles
        .filter { it.item.baselineShift != null }
        .onEach { assertEquals("\n", text.substring(it.start, it.end)) }
        .map { text.substring(0, it.start).substringAfterLast('\n') }

    @Test
    fun `each line of text has a gap below it, an empty one is a gap`() {
        assertEquals(listOf("a", "b"), markdownHighlight("a\nb\n\nc").gapsBelow())
        // Already there when the next line is still empty.
        assertEquals(listOf("a"), markdownHighlight("a\n").gapsBelow())
        assertEquals(listOf("# T", "- a", "- b"), markdownHighlight("# T\n- a\n- b\nc").gapsBelow())
    }

    @Test
    fun `a line with a gap keeps its distance from the line above, whatever the font`() {
        for (font in listOf(LineMetrics.Roboto, LineMetrics(1.07f, 0.29f), LineMetrics(1.2f, 0.4f))) {
            val style = gapBelow(0.5f, font)
            val size = style.fontSize.value
            val shift = style.baselineShift!!.multiplier
            // As high as any other line reaches, and the gap lower than the text does.
            assertEquals(font.ascent + font.spare, size * font.ascent, 0.001f)
            assertEquals(font.descent + 0.5f, size * font.descent - shift * size * font.ascent, 0.001f)
        }
    }

    /** The pieces of a text as they are laid out, each by itself. */
    private fun AnnotatedString.pieces() = paragraphStyles.map { text.substring(it.start, it.end) }

    @Test
    fun `a long text is cut at empty lines, and keeps its length and its lines`() {
        val source = List(60) { "# Part $it\n- item ${"word ".repeat(12)}\n\n\ntext $it" }.joinToString("\n\n")
        val styled = markdownHighlight(source, dim)
        val cut = inPieces(styled)
        val pieces = cut.pieces()

        assertTrue("${pieces.size} pieces", pieces.size in 3..source.length / 1000)
        assertEquals(source.length, cut.length)
        assertEquals(styled.spanStyles, cut.spanStyles)
        assertEquals(cut.text, pieces.joinToString(""))
        // Only a line break is ever replaced, the second of two, and the first stays with its line.
        val replaced = source.indices.filter { source[it] != cut.text[it] }
        assertEquals(pieces.size - 1, replaced.size)
        replaced.forEach { at ->
            assertEquals("\n\n", source.substring(at - 1, at + 1))
            assertEquals(PIECE_START, cut.text[at])
            assertTrue(cut.isOnEmptyLineAbove(at))
            assertTrue(!cut.isOnEmptyLineAbove(at + 1))
        }
        // A piece has one line more than it has line breaks, the empty one at its end included.
        assertEquals(source.count { it == '\n' } + 1, pieces.sumOf { piece -> piece.count { it == '\n' } + 1 })
    }

    @Test
    fun `styled piece by piece, a text looks as it does styled whole`() {
        val blocks = listOf(
            "# Title", "plain words", "two\nlines of **bold\nover both**", "- a\n- b\n  - c", "- [x] done\n- [ ] not",
            "1. one\n2. two", "- item\n\n  more of it", "- item\n\n- next", "> quote\n> more", "```\ncode\n\nmore *code*\n```",
            "~~~\n# not a title\n~~~", "    indented\n\n    code", "| a | b |\n|---|---|\n| 1 | 2 |", "Title\n===",
            "[label](https://x.y) and `code`", "<mark data-color=\"green\">lit</mark> https://bare.example", "***", "<div>\nhtml\n</div>",
            "```\nnever closed", "[x]: https://x.y", "see [x]", "<!-- a\n\ncomment -->", "- ```\n  open", "> ```\n> x\n> ```",
            "1. a\n   ~~~\n   b\n\n   ~~~", "````\n```\n````", "``` not `code`", "-", "> [x]: quoted", "</mark> end", "<marker>", "a <b>x</b>", "1 < 2", "<3 you", "*<span>*",
        )
        val random = kotlin.random.Random(3)
        // One styler throughout, as in the editor: each text finds the styles of the one before.
        val styler = PieceStyler(dim)
        var cut = 0
        repeat(6000) {
            val source = List(random.nextInt(2, 9)) { blocks.random(random) }
                .joinToString("") { it + if (random.nextInt(4) == 0) "\n" else "\n".repeat(random.nextInt(2, 4)) }
            val cuts = cutsOf(source, least = 12)
            if (cuts.starts.size > 1 && cuts.independent) cut++
            val whole = markdownHighlight(source, dim)
            val pieced = styler.style(source, cuts)
            assertEquals(source, pieced.text)
            assertEquals(source, whole.spanStyles.map { it.toString() }.sorted(), pieced.spanStyles.map { it.toString() }.sorted())
        }
        assertTrue("$cut texts were cut", cut > 500)
    }

    @Test
    fun `a short text, or one without empty lines, stays whole`() {
        for (source in listOf("", "a\n\nb", "word\n".repeat(1000), "x".repeat(1500) + "\n\nend")) {
            val styled = markdownHighlight(source, dim)
            assertTrue(inPieces(styled) === styled)
        }
    }

    @Test
    fun `a heading stands further from the text above it than from its own`() {
        fun gap(source: String) = markdownHighlight(source).spanStyles.mapNotNull { it.item.baselineShift }.single().multiplier
        // Further down is further below zero.
        assertTrue(gap("a\n# T") < gap("a\nb"))
        assertTrue(gap("a\nb") < gap("# T\na"))
    }

    @Test
    fun `the lines of code, tables and quotes stay together`() {
        assertEquals(listOf("```"), markdownHighlight("```\na\nb\n```\nc").gapsBelow())
        assertEquals(emptyList<String>(), markdownHighlight("| a | b |\n|---|---|\n| 1 | 2 |").gapsBelow())
        assertEquals(emptyList<String>(), markdownHighlight("> a\n> b").gapsBelow())
    }

    @Test
    fun `a nested item stands in by its level, however many spaces that took`() {
        fun indents(source: String) = markdownHighlight(source).spanStyles
            .filter { it.item.letterSpacing.isEm && it.item.letterSpacing.value > 0f }
            .map { (it.end - it.start) * (it.item.letterSpacing.value + 0.25f) }

        assertEquals(1, indents("- a\n  - b").size)
        assertEquals(1.5f, indents("- a\n  - b").single(), 0.01f)
        assertEquals(1.5f, indents("1. a\n   1. b").single(), 0.01f)
        assertEquals(listOf(1.5f, 3f), indents("- a\n  - b\n    - c").map { Math.round(it * 100) / 100f })
        assertEquals(emptyList<Float>(), indents("- a\n- b"))
    }

    @Test
    fun `the styling is drawn in the theme it was made for`() {
        // The field re-filters when the theme changes; a transformation that ignored its palette
        // would keep Dim's pale syntax and bright links on a white page.
        val light = KeepItPalette.Light
        val out = markdownHighlight("**b** [label](https://x.y) `c`", light)
        assertEquals(listOf("**", "**", "[", "](https://x.y)", "`", "`"), out.styled { it.color == light.textFaint })
        assertEquals(listOf("label"), out.styled { it.color == light.accentInk })
        assertEquals(listOf("`c`"), out.styled { it.background == light.overlayHover })
    }

    @Test
    fun `transformations are equal per theme, so the field re-filters only when it changes`() {
        assertEquals(MarkdownVisualTransformation(dim), MarkdownVisualTransformation(dim))
        assertTrue(MarkdownVisualTransformation(dim) != MarkdownVisualTransformation(KeepItPalette.Light))
    }
}
