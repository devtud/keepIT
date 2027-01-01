package org.hyperstarit.keepitapp.ui.markdown

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/**
 * Nesting list items and taking them out again: the web's `moveListItems` (`markdownEdit.ts`), rule
 * for rule, and held to the same cases in `markdownEdit.json`. The web also holds the rule to what
 * its renderer makes of random lists (`markdownIndent.test.ts`).
 */

/** A list item as [moveListItems] finds it: where it is, and what it belongs to. */
private class ListLine(
    val line: Int,
    /** Which run of list lines it is in; a paragraph, a heading or a code block ends one. */
    val block: Int,
    /** Columns before the marker, and before the text: what is indented as far as that belongs to it. */
    val indent: Int,
    val content: Int,
    val level: Int,
    /** Indices of the item it is nested under and of the one before it there, or -1. */
    val parent: Int,
    val previous: Int,
    /** The marker ("-", "3."), as its number and delimiter when it has one. */
    val marker: String,
    val number: Long?,
    val delimiter: String,
    /** Characters up to the text, the task box included. */
    val prefix: Int,
)

private class ListLines(val items: List<ListLine>, val owners: List<Int>)

private fun leadingSpace(line: String): String = line.takeWhile { it.isWhitespace() }

/** How many columns of white space that is; a tab goes to the next multiple of four. */
private fun columns(space: String): Int = space.fold(0) { n, c -> n + if (c == '\t') 4 - n % 4 else 1 }

/** Where an item's text starts, in columns, when its marker stands at [indent]. */
private fun contentColumn(indent: Int, marker: String, spacing: String): Int =
    // Five spaces or more after a marker are one, and then the start of an indented code block.
    indent + marker.length + if (spacing.length > 4) 1 else spacing.length

/**
 * Every list item in the text, nested as the renderers read it: an item belongs to the one above it
 * when it starts at or after that one's text. [ListLines.owners] gives for each other line the item
 * whose text goes on there, or -1.
 */
private fun listLines(lines: List<String>): ListLines {
    val items = mutableListOf<ListLine>()
    val owners = mutableListOf<Int>()
    var block = 0
    val open = mutableListOf<Int>()
    var fence: String? = null
    var afterBlank = false

    lines.forEachIndexed { at, line ->
        val inFence = fence != null
        fence = nextFence(fence, line)
        val isCode = inFence || fence != null
        val indent = columns(leadingSpace(line))
        val match = if (isCode) null else LIST_ITEM.find(line)
        var owner = -1

        if (match != null) {
            var previous = -1
            while (open.isNotEmpty() && indent < items[open.last()].content) previous = open.removeAt(open.lastIndex)
            val bullet = match.groups[2]?.value
            val number = match.groups[3]?.value
            val delimiter = bullet ?: match.groupValues[4]
            val marker = bullet ?: (number + delimiter)
            items += ListLine(
                line = at,
                block = block,
                indent = indent,
                content = contentColumn(indent, marker, match.groupValues[5]),
                level = open.size,
                parent = open.lastOrNull() ?: -1,
                previous = previous,
                marker = marker,
                number = number?.toLong(),
                delimiter = delimiter,
                prefix = match.value.length,
            )
            open += items.lastIndex
        } else if (line.isNotBlank()) {
            if (indent == 0 && (open.isEmpty() || afterBlank || isCode || HEADING_PREFIX.containsMatchIn(line))) {
                block++
                open.clear()
            } else {
                owner = open.lastOrNull { indent >= items[it].content } ?: -1
            }
        }
        owners += owner
        afterBlank = line.isBlank()
    }
    return ListLines(items, owners)
}

/** An item as written out again, for the ones after it to go by. */
private class Placed(val indent: Int, val content: Int, val number: Long?, val delimiter: String)

/**
 * Nests the selected list items one level deeper ([by] 1), or takes them out one level (-1). What is
 * nested under an item goes with it. An item can only go under one before it, so the first of a list
 * can't be nested, and one that isn't nested can't be taken out: that changes nothing.
 *
 * The indent is as wide as the marker above it, which Markdown asks for ("  - " under "- ", "   - "
 * under "1. "), and numbers are put in order where items left or joined. Lines that are right as
 * they stand are left alone.
 */
internal fun moveListItems(text: String, start: Int, end: Int, by: Int): TextFieldValue {
    val unchanged = TextFieldValue(text, TextRange(start, end))
    val lines = text.split('\n')
    fun lineAt(pos: Int) = text.substring(0, pos).count { it == '\n' }
    fun columnAt(pos: Int) = pos - (text.substring(0, pos).lastIndexOf('\n') + 1)
    val first = lineAt(start)
    // A selection that only reaches the start of the next line ends on the one before.
    val last = if (end > start && columnAt(end) == 0) lineAt(end) - 1 else lineAt(end)

    val found = listLines(lines)
    val items = found.items
    fun isSelected(i: Int) = items[i].line in first..last
    val shifts = IntArray(items.size)
    // Whether the item is moved itself, rather than along with the one it is nested under.
    val moves = BooleanArray(items.size)
    items.forEachIndexed { i, item ->
        val along = if (item.parent == -1) 0 else shifts[item.parent]
        var can = along == 0 && isSelected(i)
        if (can && by < 0) can = item.level > 0
        if (can && by > 0) {
            var before = item.previous
            while (before != -1 && isSelected(before)) before = items[before].previous
            can = before != -1
        }
        shifts[i] = if (can) by else along
        moves[i] = can
    }
    val touched = items.filterIndexed { i, _ -> moves[i] }.map { it.block }.toSet()
    if (touched.isEmpty()) return unchanged

    // Written out again from the top, each item placed by the one above it and the one before it.
    val next = lines.toMutableList()
    val contents = IntArray(items.size) { items[it].content }
    // Per changed line, how long its indent and marker were and are.
    val prefixes = mutableMapOf<Int, Pair<Int, Int>>()
    val path = mutableListOf<Placed>()
    var block = -1
    items.forEachIndexed { i, item ->
        if (item.block !in touched) return@forEachIndexed
        if (item.block != block) path.clear()
        block = item.block

        val level = minOf(item.level + shifts[i], path.size)
        val before = path.getOrNull(level)
        while (path.size > level) path.removeAt(path.lastIndex)
        val base = path.lastOrNull()?.content ?: 0
        val stays = shifts[i] == 0 &&
            (level == 0 || (item.indent >= base && item.indent < base + 4)) &&
            (before == null || item.indent < before.content)
        val indent = if (stays) item.indent else before?.indent ?: base

        var number = item.number
        if (number != null) {
            val old = items.getOrNull(item.previous)
            val startedList = old == null || old.number == null || old.delimiter != item.delimiter
            val numberBefore = before?.number
            if (numberBefore != null && before?.delimiter == item.delimiter) {
                number = numberBefore + 1
            } else if (moves[i] || !startedList) {
                number = 1L
            }
        }
        val marker = if (number == null) item.marker else "$number${item.delimiter}"
        val line = lines[item.line]
        val space = leadingSpace(line)
        val afterMarker = line.substring(space.length + item.marker.length)
        val written = (if (indent == item.indent) space else " ".repeat(indent)) + marker + afterMarker
        next[item.line] = written
        prefixes[item.line] = item.prefix to item.prefix + written.length - line.length

        contents[i] = contentColumn(indent, marker, leadingSpace(afterMarker))
        path += Placed(indent, contents[i], number, item.delimiter)
    }
    // The rest of an item's text, below its first line, stays under it.
    found.owners.forEachIndexed { at, owner ->
        if (owner == -1 || contents[owner] == items[owner].content) return@forEachIndexed
        val space = leadingSpace(lines[at])
        val width = (columns(space) + contents[owner] - items[owner].content).coerceAtLeast(0)
        next[at] = " ".repeat(width) + lines[at].substring(space.length)
        prefixes[at] = space.length to width
    }

    /** Where a position went: the same character, or the start of the text if it was in the indent. */
    fun moved(pos: Int): Int {
        val at = lineAt(pos)
        val column = columnAt(pos)
        val (was, now) = prefixes[at] ?: (0 to 0)
        val to = when {
            column >= was -> column + now - was
            column == 0 -> 0
            else -> (column + now - was).coerceIn(0, now)
        }
        return next.take(at).sumOf { it.length + 1 } + to
    }
    return TextFieldValue(next.joinToString("\n"), TextRange(moved(start), moved(end)))
}
