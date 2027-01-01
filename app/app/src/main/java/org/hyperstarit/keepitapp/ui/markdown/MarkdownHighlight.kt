package org.hyperstarit.keepitapp.ui.markdown

import androidx.compose.ui.text.AnnotatedString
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
class MarkdownVisualTransformation(private val palette: KeepItPalette) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText =
        TransformedText(markdownHighlight(text.text, palette), OffsetMapping.Identity)

    // Equal per theme: the field re-filters when the theme changes, and only then.
    override fun equals(other: Any?): Boolean =
        other is MarkdownVisualTransformation && other.palette == palette
    override fun hashCode(): Int = palette.hashCode()
}

/**
 * [source] with styles laid over its own characters, in [palette]'s colours. The text itself is
 * returned unchanged.
 */
fun markdownHighlight(source: String, palette: KeepItPalette): AnnotatedString {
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
    paragraphGaps(source, solid) { at, gap -> add(SpanStyle(baselineShift = gap), at, at + 1) }
    return AnnotatedString(source, spans)
}

/** What a level of nesting measures, and a space by itself, in the text's own size. */
private const val INDENT_EM = 1.5f
private const val SPACE_EM = 0.25f

/** How far apart to draw the [spaces] before a nested item, for it to stand in by its [level]. */
private fun indentSpacing(level: Int, spaces: Int): TextUnit =
    (INDENT_EM * level / spaces - SPACE_EM).coerceAtLeast(0f).em

/**
 * The line height the body needs for the gaps to show as such. Each line gets its own height, so
 * that one with a gap below it can be taller than the rest, and the room a line height gives goes
 * below the text: the gap follows on from it, and the lines of one paragraph stay evenly spaced.
 */
internal val BodyLineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Top,
    trim = LineHeightStyle.Trim.None,
    mode = LineHeightStyle.Mode.PerLine,
)

/**
 * How far a line break is drawn below its line to leave [em] of space there, [em] being a part of
 * the text's size. A line is as tall as what stands in it, the line break included, and the break
 * itself shows nothing. The first 0.33 em only reaches the end of the line height (1.5 em, of which
 * the font takes 1.17); a shift counts in ascents, of 0.93 em.
 */
private fun gapOf(em: Float) = BaselineShift(-(0.33f + em) / 0.93f)

private val GapInList = gapOf(0.3f)
private val GapOfParagraph = gapOf(0.55f)
private val GapAboveHeading = gapOf(0.9f)

/**
 * The line breaks that get a gap below their line: every one that ends a line of text, since each
 * line typed is a paragraph to whoever typed it. None after an empty line, which is a gap already,
 * and none within the [solid] blocks. Items of a list and a heading's text stand closer. The gap is
 * there before the next line has any text, so that typing its first letter doesn't make it jump.
 */
private inline fun paragraphGaps(source: String, solid: List<IntRange>, add: (Int, BaselineShift) -> Unit) {
    var start = 0
    while (true) {
        val at = source.indexOf('\n', start)
        if (at == -1) return
        val above = source.substring(start, at)
        val below = source.substring(at + 1, source.indexOf('\n', at + 1).let { if (it == -1) source.length else it })
        start = at + 1
        if (above.isBlank() || solid.any { at in it }) continue
        val gap = when {
            HEADING_PREFIX.containsMatchIn(below) -> GapAboveHeading
            HEADING_PREFIX.containsMatchIn(above) || LIST_ITEM.containsMatchIn(above) -> GapInList
            else -> GapOfParagraph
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
