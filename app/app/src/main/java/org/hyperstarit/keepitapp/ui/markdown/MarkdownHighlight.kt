package org.hyperstarit.keepitapp.ui.markdown

import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import org.commonmark.ext.gfm.strikethrough.Strikethrough
import org.commonmark.ext.gfm.tables.TableBlock
import org.commonmark.ext.task.list.items.TaskListItemMarker
import org.commonmark.node.BlockQuote
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.Heading
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.ThematicBreak
import org.hyperstarit.keepitapp.dev.Perf
import org.hyperstarit.keepitapp.ui.theme.KeepItPalette

/**
 * Live styling for the note editor. The field still holds — and shows — the raw Markdown exactly
 * as typed, but styled in place: bold reads bold, headings are larger, code is monospaced, links
 * are coloured, highlights sit on their fill, and the syntax itself (`**`, `#`, `- `, `](url)`,
 * `<mark …>`) is dimmed so the words stand out.
 *
 * Only styles are added, never characters, so [OffsetMapping.Identity] holds: the cursor, the
 * selection, the keyboard's composition and the formatting toolbar all work on the source text,
 * exactly as without it. A preview that rewrote the text would have to map every offset back.
 *
 * Space is a style here too: a nested item's leading spaces are drawn wider, so that it stands in
 * clearly, and the line breaks between paragraphs are drawn lower, so that there is a gap below each
 * ([paragraphGaps]; the field needs [BodyLineHeightStyle] for it).
 */
class MarkdownVisualTransformation(
    private val palette: KeepItPalette,
    private val metrics: LineMetrics = LineMetrics.Roboto,
) : VisualTransformation {
    /** The last text styled, and how: the field asks again each time only the cursor has moved. */
    private var last: Pair<String, TransformedText>? = null
    private val styler = PieceStyler(palette, metrics)

    override fun filter(text: AnnotatedString): TransformedText {
        last?.let { (source, styled) -> if (source == text.text) return styled }
        return Perf.time("Editor: style the Markdown") {
            val cuts = cutsOf(text.text)
            TransformedText(inPieces(styler.style(text.text, cuts), cuts), OffsetMapping.Identity)
        }.also { last = text.text to it }
    }

    // Equal per theme and font: the field re-filters when one of them changes, and only then.
    override fun equals(other: Any?): Boolean =
        other is MarkdownVisualTransformation && other.palette == palette && other.metrics == metrics
    override fun hashCode(): Int = 31 * palette.hashCode() + metrics.hashCode()
}

/**
 * [source] with styles laid over its own characters, in [palette]'s colours. The text itself is
 * returned unchanged.
 */
fun markdownHighlight(
    source: String,
    palette: KeepItPalette,
    metrics: LineMetrics = LineMetrics.Roboto,
): AnnotatedString {
    val syntax = SpanStyle(color = palette.textFaint)
    val linkText = SpanStyle(color = palette.accentInk)
    val done = SpanStyle(color = palette.textFaint, textDecoration = TextDecoration.LineThrough)
    val code = codeStyle(palette)
    val spans = mutableListOf<AnnotatedString.Range<SpanStyle>>()
    // Blocks whose lines belong close together: code, tables, quotes.
    val solid = mutableListOf<IntRange>()
    fun add(style: SpanStyle, start: Int?, end: Int?) {
        if (start == null || end == null) return
        val s = start.coerceIn(0, source.length)
        val e = end.coerceIn(0, source.length)
        if (s < e) spans += AnnotatedString.Range(style, s, e)
    }

    fun visit(node: Node) {
        val s = node.start()
        val e = node.end()
        if (s != null && e != null) {
            if (node is FencedCodeBlock || node is IndentedCodeBlock || node is TableBlock || node is BlockQuote) {
                solid += s until e
            }
            when (node) {
                is Heading -> {
                    add(headingStyle(node.level), s, e)
                    // "# " before the text; for a setext heading, the underline after it.
                    add(syntax, s, node.firstChild?.start() ?: e)
                    add(syntax, node.lastChild?.end(), e)
                }
                is StrongEmphasis -> delimited(s, e, 2, SpanStyle(fontWeight = FontWeight.Bold), syntax, ::add)
                is Emphasis -> delimited(s, e, 1, SpanStyle(fontStyle = FontStyle.Italic), syntax, ::add)
                is Strikethrough -> delimited(
                    s, e, node.openingDelimiter?.length ?: 2,
                    SpanStyle(textDecoration = TextDecoration.LineThrough), syntax, ::add,
                )
                is Code -> {
                    val ticks = source.run(s, '`')
                    delimited(s, e, ticks, code, syntax, ::add)
                }
                is Link, is Image -> {
                    val first = node.firstChild?.start()
                    val last = node.lastChild?.end()
                    if (first != null && last != null && (first > s || last < e)) {
                        add(syntax, s, first)
                        add(linkText, first, last)
                        add(syntax, last, e)
                    } else {
                        // A bare URL is its own label.
                        add(linkText, s, e)
                    }
                }
                is ListItem -> {
                    val lineStart = source.lastIndexOf('\n', s - 1) + 1
                    var spaces = 0
                    while (source.getOrNull(lineStart + spaces) == ' ') spaces++
                    val level = generateSequence(node.parent) { it.parent }.count { it is ListItem }
                    // Not for an item on its parent's own line ("- - a"): the space there isn't its.
                    if (level > 0 && spaces > 0 && source.substring(lineStart, s).isBlank()) {
                        add(SpanStyle(letterSpacing = indentSpacing(level, spaces)), lineStart, lineStart + spaces)
                    }
                    // The marker: everything from the item's start up to its content.
                    add(syntax, s, node.firstChild?.start())
                    if (taskMarkerOf(node)?.isChecked == true) add(done, node.firstChild?.end(), e)
                }
                is TaskListItemMarker -> add(syntax, s, e)
                is BlockQuote -> {
                    add(SpanStyle(color = palette.textMuted), s, e)
                    // Every line of a quote carries its own ">".
                    for (span in node.sourceSpans) {
                        val at = source.indexOf('>', span.inputIndex)
                        if (at != -1 && at < span.inputIndex + span.length) add(syntax, at, at + 1)
                    }
                }
                is FencedCodeBlock -> {
                    add(code, s, e)
                    node.sourceSpans.firstOrNull()?.let { add(syntax, it.inputIndex, it.inputIndex + it.length) }
                    if (node.closingFenceLength != null && node.sourceSpans.size > 1) {
                        node.sourceSpans.last().let { add(syntax, it.inputIndex, it.inputIndex + it.length) }
                    }
                }
                is IndentedCodeBlock -> add(code, s, e)
                is ThematicBreak -> add(syntax, s, e)
            }
        }
        // Highlights among this node's inlines: the fill over all of it, its tags dimmed.
        fun mark(pieces: List<HighlightMarks.Piece>) {
            for (piece in pieces) {
                if (piece !is HighlightMarks.Piece.Highlight) continue
                add(SpanStyle(background = palette.highlight(piece.color), color = palette.text), piece.open.start(), piece.close.end())
                mark(piece.inside)
                add(syntax, piece.open.start(), piece.open.end())
                add(syntax, piece.close.start(), piece.close.end())
            }
        }
        if (node.firstChild != null) mark(HighlightMarks.pair(node.children().toList()))
        // Nothing inside code is Markdown, so its children (there are none) and its text stay as is.
        for (child in node.children()) visit(child)
    }

    visit(markdownParser.parse(source))
    paragraphGaps(source, solid) { at, gap -> add(gapBelow(gap, metrics), at, at + 1) }
    return AnnotatedString(source, spans)
}

/** How long a piece of a long text is at least, in characters; a text shorter than two isn't cut. */
private const val PIECE = 1000

/** Stands in for the line break a piece would start with. It has no width, and no line ends at it. */
internal const val PIECE_START = '\uFEFF'

/**
 * A long text cut at empty lines into pieces that are laid out by themselves.
 *
 * Android looks through all styles of a text for every line of it, both to lay it out and to draw it,
 * so the work grows with the square of the length: a key press in a note of 22 000 characters took
 * some 85 ms. In pieces, each line has only the styles of its own.
 *
 * In "a⏎⏎b" the first piece is "a⏎", and the empty line after that break is the one between the two.
 * The second break would make one more at the start of the next piece, so [PIECE_START] takes its
 * place. The text keeps its length, and every position in it stays what it was. One of them shows in
 * another place, though: the one on that empty line counts as the next piece's first. `BodyField`
 * draws the cursor where it belongs ([isOnEmptyLineAbove]).
 */
internal fun inPieces(styled: AnnotatedString, cuts: Cuts = cutsOf(styled.text)): AnnotatedString {
    val text = styled.text
    val starts = cuts.starts
    if (starts.size == 1) return styled

    val chars = text.toCharArray()
    val pieces = starts.mapIndexed { i, start ->
        if (start > 0) chars[start] = PIECE_START
        AnnotatedString.Range(ParagraphStyle(), start, starts.getOrElse(i + 1) { text.length })
    }
    return AnnotatedString(String(chars), styled.spanStyles, pieces)
}

/** Where a long text can be cut: where its pieces start, and whether each can be styled by itself. */
internal class Cuts(val starts: List<Int>, val independent: Boolean)

/**
 * Finds the pieces of a long text, each at least [least] characters: one starts after an empty line, at a
 * line that isn't indented, outside a code block. Markdown goes on over such a place only in a text with
 * one of these, which is then styled whole:
 *
 * - a link defined apart from where it is used;
 * - HTML, in which a code block's fence is no fence, and some of which goes on over empty lines. A
 *   highlight's `<mark>` isn't meant;
 * - a fence that isn't at the start of its line: one left open in a list ends with the list.
 *
 * Done at each key press, so in one pass over the characters: regular expressions took longer here than
 * reading the Markdown did.
 */
internal fun cutsOf(text: String, least: Int = PIECE): Cuts {
    val starts = mutableListOf(0)
    if (text.length < 2 * least) return Cuts(starts, independent = true)
    var independent = true
    var fence: String? = null
    var line = 0
    while (true) {
        val end = text.indexOf('\n', line).let { if (it == -1) text.length else it }
        val afterEmpty = line >= 2 && text[line - 2] == '\n'
        if (afterEmpty && fence == null && line < text.length && !text[line].isWhitespace()) {
            val start = line - 1
            if (start - starts.last() >= least && text.length - start >= least) starts += start
        }

        // Past the indent, and the markers of quotes and lists.
        var content = line
        while (content < end && text[content] in " \t>*+-.)0123456789") content++
        if (text.startsWith("```", content) || text.startsWith("~~~", content)) {
            if (content > line) independent = false else fence = nextFence(fence, text.substring(line, end))
        }
        if (independent && (definesLink(text, content, end) || hasHtml(text, line, content, end))) independent = false

        if (end == text.length) return Cuts(starts, independent)
        line = end + 1
    }
}

/** Whether "[name]:" is at [at]. */
private fun definesLink(text: String, at: Int, end: Int): Boolean {
    if (at >= end || text[at] != '[') return false
    val close = text.indexOf(']', at + 1)
    return close > at + 1 && text.getOrNull(close + 1) == ':'
}

private val HTML_OVER_EMPTY_LINES = listOf("!", "?", "pre", "script", "style", "textarea")

private fun hasHtml(text: String, line: Int, content: Int, end: Int): Boolean {
    var at = text.indexOf('<', line)
    while (at != -1 && at < end) {
        if (HTML_OVER_EMPTY_LINES.any { text.startsWith(it, at + 1, ignoreCase = true) }) return true
        // At the start of a line any tag begins a block of HTML.
        if (at == content) {
            val name = if (text.getOrNull(at + 1) == '/') at + 2 else at + 1
            val isMark = text.startsWith("mark", name, ignoreCase = true) &&
                text.getOrNull(name + 4)?.let { it.isLetterOrDigit() || it == '_' } != true
            val isTag = name == at + 2 || text.getOrNull(name)?.let { it in 'a'..'z' || it in 'A'..'Z' } == true
            if (isTag && !isMark) return true
        }
        at = text.indexOf('<', at + 1)
    }
    return false
}

/**
 * [markdownHighlight] for a text being typed: a long one is styled piece by piece, and the pieces that
 * are as they were the last time keep their styles. What comes out is the same.
 */
internal class PieceStyler(
    private val palette: KeepItPalette,
    private val metrics: LineMetrics = LineMetrics.Roboto,
) {
    private var known = emptyMap<String, List<AnnotatedString.Range<SpanStyle>>>()

    fun style(source: String, cuts: Cuts): AnnotatedString {
        val starts = cuts.starts
        if (starts.size == 1 || !cuts.independent) return markdownHighlight(source, palette, metrics)

        val now = HashMap<String, List<AnnotatedString.Range<SpanStyle>>>()
        val spans = ArrayList<AnnotatedString.Range<SpanStyle>>()
        starts.forEachIndexed { i, start ->
            val piece = source.substring(start, starts.getOrElse(i + 1) { source.length })
            val styles = known[piece] ?: now[piece] ?: markdownHighlight(piece, palette, metrics).spanStyles
            now[piece] = styles
            styles.forEach { spans += AnnotatedString.Range(it.item, it.start + start, it.end + start) }
        }
        known = now
        return AnnotatedString(source, spans)
    }
}

/** Whether [offset], in a text cut by [inPieces], is on the empty line above where it would show. */
internal fun AnnotatedString.isOnEmptyLineAbove(offset: Int): Boolean =
    offset > 0 && paragraphStyles.any { it.start == offset }

/** What a level of nesting measures, and a space by itself, in the text's own size. */
private const val INDENT_EM = 1.5f
private const val SPACE_EM = 0.25f

/** How far apart to draw the [spaces] before a nested item, for it to stand in by its [level]. */
private fun indentSpacing(level: Int, spaces: Int): TextUnit =
    (INDENT_EM * level / spaces - SPACE_EM).coerceAtLeast(0f).em

/** What a text's font takes above and below the baseline, as parts of the text's size. */
data class LineMetrics(val ascent: Float, val descent: Float) {
    /** The room a line of [BODY_LINE_HEIGHT] has to spare. */
    val spare: Float get() = (BODY_LINE_HEIGHT - ascent - descent).coerceAtLeast(0f)

    companion object {
        /** Android's own font. A phone may have another, so the editor measures (`rememberLineMetrics`). */
        val Roboto = LineMetrics(ascent = 0.928f, descent = 0.244f)
    }
}

/** From one baseline to the next within a paragraph or a checklist item: 20 sp for text of 14. */
internal const val BODY_LINE_HEIGHT = 20f / 14f

/**
 * The line height the body needs for the gaps to show as such. Each line gets its own height, so
 * that one with a gap below it can be taller than the rest, and what a line has to spare goes above
 * the text: its bottom is where the text's is, which is where the field hangs the selection handles.
 */
internal val BodyLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Bottom,
    trim = LineHeightStyle.Trim.None,
    mode = LineHeightStyle.Mode.PerLine,
)

/**
 * The style of a line break that leaves [gap] below its line, in parts of the text's size. A line is
 * as tall as what stands in it, the line break included, and the break itself shows nothing: this
 * one is large enough to reach as high as the line height does, so that the line keeps its distance
 * from the one above, and stands low enough to reach [gap] below the text. A shift counts in
 * ascents, downwards below zero.
 */
internal fun gapBelow(gap: Float, metrics: LineMetrics): SpanStyle {
    val size = (metrics.ascent + metrics.spare) / metrics.ascent
    val lower = metrics.descent + gap - size * metrics.descent
    return SpanStyle(fontSize = size.em, baselineShift = BaselineShift(-lower / (size * metrics.ascent)))
}

private const val GAP_IN_LIST = 0.3f
private const val GAP_OF_PARAGRAPH = 0.5f
private const val GAP_ABOVE_HEADING = 0.85f

/**
 * The line breaks that get a gap below their line: every one that ends a line of text, since each
 * line typed is a paragraph to whoever typed it. None after an empty line, which is a gap already,
 * and none within the [solid] blocks. Items of a list and a heading's text stand closer. The gap is
 * there before the next line has any text, so that typing its first letter doesn't make it jump.
 */
private inline fun paragraphGaps(source: String, solid: List<IntRange>, add: (Int, Float) -> Unit) {
    var start = 0
    while (true) {
        val at = source.indexOf('\n', start)
        if (at == -1) return
        val above = source.substring(start, at)
        val below = source.substring(at + 1, source.indexOf('\n', at + 1).let { if (it == -1) source.length else it })
        start = at + 1
        if (above.isBlank() || solid.any { at in it }) continue
        val gap = when {
            HEADING_PREFIX.containsMatchIn(below) -> GAP_ABOVE_HEADING
            HEADING_PREFIX.containsMatchIn(above) || LIST_ITEM.containsMatchIn(above) -> GAP_IN_LIST
            else -> GAP_OF_PARAGRAPH
        }
        add(at, gap)
    }
}

/** Styles a delimited inline: the whole of it, then its [width]-character markers in [marker]. */
private inline fun delimited(
    s: Int,
    e: Int,
    width: Int,
    style: SpanStyle,
    marker: SpanStyle,
    add: (SpanStyle, Int?, Int?) -> Unit,
) {
    add(style, s, e)
    if (e - s > 2 * width) {
        add(marker, s, s + width)
        add(marker, e - width, e)
    }
}

/** How many [c] start at [index] — the width of a code span's backtick fence. */
private fun String.run(index: Int, c: Char): Int {
    var n = 0
    while (index + n < length && this[index + n] == c) n++
    return n.coerceAtLeast(1)
}

private fun Node.start(): Int? = sourceSpans.firstOrNull()?.inputIndex

private fun Node.end(): Int? = sourceSpans.lastOrNull()?.let { it.inputIndex + it.length }
