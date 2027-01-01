package org.hyperstarit.keepitapp.data

/**
 * What dragging a checklist row does, worked out apart from the screen: where among the rows it can
 * see the dragged one would land, at which level, and what that makes of the list.
 *
 * A row is dragged among the rows of its own half (the unticked ones, or the ticked ones), while the
 * list also holds the other half in between. So a place is a *slot* among the rows on show, and
 * [withRowDropped] finds the spot in the stored order that shows as that slot without handing a row
 * of the other half to another parent.
 */
data class ChecklistDrop(val slot: Int, val indent: Int)

/** One row of the list a drop makes: where it was ([from]) and its level now. */
data class PlacedRow(val from: Int, val indent: Int)

/** The rows that move when [index] is dragged: itself and, under a parent, the sub-items on show. */
fun List<ChecklistItemDto>.draggedWith(index: Int): List<Int> =
    listOf(index) + childIndicesOf(index).filter { child -> this[child].isChecked == this[index].isChecked }

/** The rows [index] is dragged among: its own half of the list, without those that move with it. */
fun List<ChecklistItemDto>.draggedAmong(index: Int): List<Int> {
    val moving = draggedWith(index).toSet()
    return indices.filter { at -> at !in moving && this[at].isChecked == this[index].isChecked }
}

/**
 * What gives way as one while [index] is dragged [among] these rows: for each of them, the same number
 * as the others of its group. A row without sub-items goes between any two. One with sub-items goes past
 * whole groups: there is one level only, so among the sub-items of another its own would be lost to it.
 */
fun List<ChecklistItemDto>.givingWay(index: Int, among: List<Int>): List<Int> =
    if (childIndicesOf(index).isEmpty()) among else among.map { headOf(it) }

/**
 * The slot under a dragged block that now reaches from [top] to [bottom]. [middles] are the middles
 * of the other rows **where they rest**, not where they have moved to (rows [givingWay] as one have one
 * middle), and [origin] is the slot the
 * drag started from. A row gives way once the block's leading edge is past its middle, and comes
 * back at the same point, so a finger held still never makes two rows flicker.
 */
fun dragSlot(origin: Int, top: Float, bottom: Float, middles: List<Float>): Int {
    var slot = origin
    while (slot < middles.size && bottom > middles[slot]) slot++
    if (slot > origin) return slot
    while (slot > 0 && top < middles[slot - 1]) slot--
    return slot
}

/**
 * How fast the list scrolls while a row is held at [at], between the [top] and [bottom] of what is
 * on show: 0 away from the edges, and from there up to 1 (down) or -1 (up) at the edge and past it.
 * [edge] is how far from an edge it starts.
 */
fun edgeScroll(at: Float, top: Float, bottom: Float, edge: Float): Float = when {
    // Too little on show to tell one edge from the other.
    bottom - top < 2 * edge -> 0f
    at < top + edge -> -((top + edge - at) / edge).coerceAtMost(1f)
    at > bottom - edge -> ((at - bottom + edge) / edge).coerceAtMost(1f)
    else -> 0f
}

/** The top-level row [index] belongs to: itself, or the parent above it. */
private fun List<ChecklistItemDto>.headOf(index: Int): Int =
    if (this[index].indentLevel() == 0) index else parentIndexOf(index).coerceAtLeast(0)

/** Whether a row landing in [slot] lands among the sub-items of a group, above one of them. */
private fun List<ChecklistItemDto>.landsInGroup(index: Int, among: List<Int>, slot: Int): Boolean {
    val after = among.getOrNull(slot) ?: return false
    if (this[after].indentLevel() == 0) return false
    // Dragged up past a sub-item, the row is under that sub-item's heading even when no row of the
    // group is above it: the ticked half shows a partly ticked group that way.
    if (slot < among.count { it < index }) return true
    val before = among.getOrNull(slot - 1) ?: return false
    return headOf(before) == headOf(after)
}

/**
 * Where a row dragged to [slot] and pushed sideways lands. [push] is 1 for a push to the right, -1
 * for one to the left and 0 for neither.
 *
 * To the right it becomes a sub-item of the row above, to the left it stops being one, and a push
 * that can do neither does nothing. Without a push it keeps its level, except that a row let go
 * between the sub-items of a group joins the group rather than taking the rest of it over, and the
 * first row is never a sub-item. A row with sub-items of its own is never made one: they would no longer
 * be its. [canNest] is false when the server wouldn't keep a new indent.
 */
fun List<ChecklistItemDto>.dropAt(index: Int, slot: Int, push: Int, canNest: Boolean): ChecklistDrop {
    val among = draggedAmong(index)
    val origin = among.count { it < index }
    val isSub = this[index].indentLevel() == 1
    val hasRowAbove = slot > 0

    val indent = when {
        childIndicesOf(index).isNotEmpty() -> 0
        isSub && push < 0 -> 0
        landsInGroup(index, among, slot) -> 1
        isSub -> if (hasRowAbove || slot == origin) 1 else 0
        push > 0 && canNest && hasRowAbove -> 1
        else -> 0
    }
    // A ticked row taken out of a group that isn't done goes below all of it: in the middle, what
    // follows would become its, the unticked rows that aren't on show here among them.
    val after = among.getOrNull(slot)
    if (indent == 0 && this[index].isChecked && hasRowAbove && after != null && this[after].indentLevel() == 1) {
        val head = headOf(after)
        if (headOf(among[slot - 1]) == head && !this[head].isChecked) {
            return ChecklistDrop(slot + among.drop(slot).takeWhile { headOf(it) == head }.size, indent)
        }
    }
    return ChecklistDrop(slot, indent)
}

/**
 * The list after the row at [index] is let go at [drop]. A parent takes its whole group along, also
 * the sub-items in the other half. A drop where the row already is changes nothing.
 */
fun List<ChecklistItemDto>.withRowDropped(index: Int, drop: ChecklistDrop): List<PlacedRow> {
    val rows = mapIndexed { at, item -> PlacedRow(at, item.indentLevel()) }
    val among = draggedAmong(index)
    if (drop.slot == among.count { it < index } && drop.indent == this[index].indentLevel()) return rows

    val before = among.getOrNull(drop.slot - 1)
    val after = among.getOrNull(drop.slot)
    val inGroup = landsInGroup(index, among, drop.slot)
    val target = when {
        // Above the sub-item it landed on. Taken out of the group there, it heads what follows.
        after != null && inGroup && (drop.indent == 1 || (before != null && headOf(before) == headOf(after))) -> after
        // Right under the row above, before any ticked row that stands between them unseen.
        before != null && drop.indent == 1 -> before + 1
        // Clear of the whole group above, so that none of its sub-items changes parent.
        before != null -> insertionIndexAfter(headOf(before))
        after != null -> headOf(after)
        // Alone on show: out of its group, it goes below the rows of it that aren't.
        else -> insertionIndexAfter(headOf(index))
    }

    val moving = index until insertionIndexAfter(index)
    val block = moving.map { at -> if (at == index) PlacedRow(at, drop.indent) else rows[at] }
    val rest = rows.filter { it.from !in moving }
    val at = rest.count { it.from < target }
    val next = rest.take(at) + block + rest.drop(at)

    // The single-level pass every change of the list ends with (see [normalizedIndents]).
    var seenTopLevel = false
    return next.map { row ->
        val level = if (seenTopLevel) row.indent else 0
        if (level == 0) seenTopLevel = true
        row.copy(indent = level)
    }
}

/**
 * Whether going from [before] to [after] was Enter typed in a checklist row: one line break, just
 * before the [caret], and nothing else. A row's text wraps, so its field takes line breaks; Enter
 * starts the next row all the same, and any other text with a break in it is a paste
 * ([splitPastedRow]).
 */
fun isEnterTyped(before: String, after: String, caret: Int): Boolean =
    after.length == before.length + 1 &&
        caret in 1..after.length &&
        after[caret - 1] == '\n' &&
        after.removeRange(caret - 1, caret) == before
