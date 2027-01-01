package org.hyperstarit.keepitapp.ui.notes

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.hyperstarit.keepitapp.data.ChecklistDisplayRow
import org.hyperstarit.keepitapp.data.ChecklistDrop
import org.hyperstarit.keepitapp.data.ChecklistItemDto
import org.hyperstarit.keepitapp.data.NoteLimits
import org.hyperstarit.keepitapp.data.PlacedRow
import org.hyperstarit.keepitapp.data.childIndicesOf
import org.hyperstarit.keepitapp.data.dragSlot
import org.hyperstarit.keepitapp.data.draggedAmong
import org.hyperstarit.keepitapp.data.draggedWith
import org.hyperstarit.keepitapp.data.dropAt
import org.hyperstarit.keepitapp.data.edgeScroll
import org.hyperstarit.keepitapp.data.givingWay
import org.hyperstarit.keepitapp.data.insertionIndexAfter
import org.hyperstarit.keepitapp.data.isEnterTyped
import org.hyperstarit.keepitapp.data.newChecklistRowId
import org.hyperstarit.keepitapp.data.newItemIndentAfter
import org.hyperstarit.keepitapp.data.sections
import org.hyperstarit.keepitapp.data.splitPastedRow
import org.hyperstarit.keepitapp.data.suggestFromChecked
import org.hyperstarit.keepitapp.data.withCheckedAt
import org.hyperstarit.keepitapp.data.withRowDropped
import org.hyperstarit.keepitapp.dev.Perf
import org.hyperstarit.keepitapp.ui.markdown.BODY_LINE_HEIGHT
import org.hyperstarit.keepitapp.ui.theme.KeepItColors
import org.hyperstarit.keepitapp.ui.theme.noteSp

/** How far a sub-item stands in from its parent. */
private val CHECKLIST_INDENT = 24.dp

/** How far to the side a row is dragged before it nests or un-nests. */
private val CHECKLIST_NEST_THRESHOLD = 28.dp

/** A one-line row, and the controls in it. It grows with the text size and with each line of text. */
private val ROW_HEIGHT = 40.dp

/** The drag handle's width; rows without one (a viewer's) start with the checkbox. */
private val HANDLE_WIDTH = 32.dp

/** Between the checkbox's 40 dp and the text, which leaves 16 dp from the box itself. */
private val TEXT_INSET = 5.dp

/**
 * How far above the baseline text looks to have its middle, as a part of its size: between the
 * middle of a capital (0.36) and that of a small letter (0.26).
 */
private const val LOOKS_CENTRED_AT = 0.31f

/**
 * A checklist row being edited. `id` is kept so the server reconciles instead of recreating;
 * `localId` is a stable client key (for focus targeting) since new rows have no server id yet.
 *
 * The text is held with its caret ([value]), not as a bare String, so that a row made by a paste
 * can say where the caret goes: behind what was pasted, [caret], rather than at the row's start.
 *
 * [addedHere] marks a row this editor made (Add item, Enter, a paste): only such a row is offered
 * a ticked one while it is typed (see [suggestFromChecked]), never one being edited. Taking the
 * offer makes the row that ticked row, [id] included, so it is no longer new — the rows the web
 * picks out by their missing id.
 */
internal class EditableItem(
    id: String?,
    text: String,
    isChecked: Boolean,
    indent: Int = 0,
    caret: Int = text.length,
    addedHere: Boolean = false,
) {
    var id = id
    var addedHere = addedHere
    val localId = nextLocalId++
    val focusRequester = FocusRequester()
    var isFocused = false
    var value by mutableStateOf(TextFieldValue(text, TextRange(caret)))
    val text: String get() = value.text
    var isChecked by mutableStateOf(isChecked)
    var indent by mutableStateOf(indent)

    companion object {
        private var nextLocalId = 0L
    }
}

/** How near the top or bottom a row is held for the note to scroll, and how fast it then goes. */
private val SCROLL_EDGE = 64.dp
private val SCROLL_PER_SECOND = 700.dp

/**
 * A row being dragged, by its handle or held by its text, or swiped sideways ([isSwipe]); [id] and
 * the keys below are [EditableItem.localId]s.
 */
internal class RowDrag(val id: Long, val grabbedAt: Float, val isSwipe: Boolean) {
    /** How far the finger has gone down (or up) and to the side. */
    var down by mutableFloatStateOf(0f)
    var across = 0f

    /** The rows that follow the finger: the dragged one and its sub-items. */
    var block by mutableStateOf(setOf(id))

    /** How far each of the other rows stands aside to make room. */
    var shifts by mutableStateOf(emptyMap<Long, Float>())

    /** The rows that took part so far, those back in their place included: the only ones to redraw. */
    var involved by mutableStateOf(setOf(id))

    /** The dragged row's own step to the side, as it nests or un-nests. */
    val nudge = Animatable(0f)
    var nudgeTo = 0f
}

/** Rows just let go, gliding from under the finger to their place in the list. */
internal class RowSettling(val id: Long, val block: Set<Long>, val isSwipe: Boolean, x: Float, y: Float) {
    val x = Animatable(x)
    val y = Animatable(y)
}

/**
 * The checklist half of the note editor: its rows, in the stored ("home") order, and everything that
 * changes them. Every index here is a place in [items], whichever half of the list shows the row.
 *
 * A drag leaves [items] alone until the row is let go, so nothing halfway is ever saved or merged;
 * until then the rows are only drawn elsewhere ([RowDrag]). [dropAt] says where the row would
 * land and [withRowDropped] what the list then is, so what was shown is what comes of it.
 */
internal class ChecklistState(
    private val scope: CoroutineScope,
    private val scroll: ScrollState,
    density: Density,
) {
    private val indentPx = with(density) { CHECKLIST_INDENT.toPx() }
    private val nestThresholdPx = with(density) { CHECKLIST_NEST_THRESHOLD.toPx() }
    private val scrollEdgePx = with(density) { SCROLL_EDGE.toPx() }
    private val scrollPerSecondPx = with(density) { SCROLL_PER_SECOND.toPx() }

    /** What is on show of the note, in the window: between the top bar and the tools or keyboard. */
    var viewport = Rect.Zero

    val items = mutableStateListOf<EditableItem>()

    /** Whether rows may be nested: an older server would flatten them on the next save. */
    var canNest = false

    /** The row whose text field should grab focus next (a just-added one). */
    var focusTarget by mutableStateOf<Long?>(null)

    /**
     * The new row being typed into: the one row a ticked one is offered for. Typing sets it, not
     * focus, so the offer comes and goes with the typing; leaving the row, or anything that moves
     * rows about, clears it.
     */
    var typing by mutableStateOf<Long?>(null)

    /**
     * The ticked rows fold away under a header that counts them ([TickedHeader]), so the list shows
     * what is still to do. Folded each time a note opens.
     */
    var tickedOpen by mutableStateOf(false)

    var drag by mutableStateOf<RowDrag?>(null)
        private set
    var settling by mutableStateOf<RowSettling?>(null)
        private set

    /**
     * The places of all rows on show, in order, for the arrow keys. Not handed to each row: a list
     * made anew with every key press would have every row composed again with it.
     */
    var onShow: List<Int> = emptyList()

    /** Where each row on show rests in its column, top and bottom, wherever a drag draws it. */
    private val spans = HashMap<Long, ClosedFloatingPointRange<Float>>()
    private val places = HashMap<Long, LayoutCoordinates>()

    val isFull: Boolean get() = items.size >= NoteLimits.CHECKLIST_ITEMS

    /** The rows as DTOs, so the shared rules can be applied to them. */
    fun asDtos(): List<ChecklistItemDto> = items.mapIndexed { index, item ->
        ChecklistItemDto(
            id = item.id,
            text = item.text,
            isChecked = item.isChecked,
            indent = item.indent,
            order = index,
        )
    }

    /** The single-level pass the server runs, after a removal that may have orphaned a row. */
    private fun normalizeIndents() {
        var seenTopLevel = false
        items.forEach { item ->
            val level = if (item.indent > 0 && seenTopLevel) 1 else 0
            if (level == 0) seenTopLevel = true
            item.indent = level
        }
    }

    /** Adds a new top-level row at the end, where "Add item" and an empty checklist start. */
    fun add() {
        if (isFull) return
        val newItem = EditableItem(newChecklistRowId(), "", false, indent = 0, addedHere = true)
        items.add(newItem)
        focusTarget = newItem.localId
        typing = null
    }

    /** Inserts after the row's whole group, at the depth Enter continues, and focuses it. */
    fun insertAfter(item: EditableItem) {
        val index = items.indexOf(item)
        if (isFull || index < 0) return
        val dtos = asDtos()
        val at = dtos.insertionIndexAfter(index).coerceIn(0, items.size)
        val newItem = EditableItem(newChecklistRowId(), "", false, indent = dtos.newItemIndentAfter(index), addedHere = true)
        items.add(at, newItem)
        focusTarget = newItem.localId
        typing = null
    }

    /** Removes a row; a parent's direct children are promoted rather than silently lost. */
    fun remove(item: EditableItem) {
        val index = items.indexOf(item)
        if (index < 0) return
        val children = asDtos().childIndicesOf(index).toSet()
        items.forEachIndexed { at, item -> if (at in children) item.indent = 0 }
        items.removeAt(index)
        normalizeIndents()
        typing = null
    }

    /** Applies the parent/child checked rule to the rows. */
    fun toggle(item: EditableItem, checked: Boolean) {
        val index = items.indexOf(item)
        if (index < 0) return
        Perf.action("Checklist, ticking", forMs = 500)
        val next = asDtos().withCheckedAt(index, checked)
        next.forEachIndexed { at, dto -> items[at].isChecked = dto.isChecked }
        typing = null
    }

    /** Indents/outdents one row, flattening a parent's group when it moves under a sub-item. */
    fun indent(item: EditableItem, level: Int): Boolean {
        val index = items.indexOf(item)
        if (index < 0) return false
        // Outdenting is always safe; indenting waits for a server that keeps it (see canNest).
        if (level > 0 && !canNest) return false
        // As a swipe does it, so that it goes under the row that shows above it.
        val dtos = asDtos()
        val slot = dtos.draggedAmong(index).count { it < index }
        val drop = dtos.dropAt(index, slot, push = if (level > 0) 1 else -1, canNest)
        if (drop.indent == item.indent) return false
        place(dtos.withRowDropped(index, drop))
        typing = null
        return true
    }

    /** Puts the rows in the order, and at the levels, of a drop. */
    private fun place(placed: List<PlacedRow>) {
        val rows = items.toList()
        placed.forEach { rows[it.from].indent = it.indent }
        val next = placed.map { rows[it.from] }
        if (next != rows) {
            items.clear()
            items.addAll(next)
        }
    }

    /**
     * The new row [typed] takes the ticked row [offered]: it becomes that row, unticked, in the new
     * row's place (where the user is typing), and the ticked one is gone. The id comes along, so the
     * server sees the item come back rather than a new one; the field stays the same, so the caret
     * and the keyboard stay where they are.
     */
    fun takeOffer(typed: EditableItem, offered: EditableItem) {
        typed.id = offered.id
        typed.value = TextFieldValue(offered.text, TextRange(offered.text.length))
        typed.addedHere = false
        // Its sub-items stay, and not as those of whichever row is above them then.
        asDtos().childIndicesOf(items.indexOf(offered)).forEach { items[it].indent = 0 }
        items.remove(offered)
        typing = null
    }

    /**
     * What the keyboard, or a paste, made of a row. A line break never stays in a row:
     * one typed is Enter, which starts the next row, and text that brings its own becomes rows.
     */
    fun edit(item: EditableItem, next: TextFieldValue) {
        Perf.action("Checklist, typing")
        when {
            isEnterTyped(item.text, next.text, next.selection.max) -> insertAfter(item)
            next.text.any { it == '\n' || it == '\r' } -> pasteRows(item, next)
            else -> {
                // A moved caret is no typing: only a changed text offers.
                if (next.text != item.text) typing = item.localId
                item.value = next.capped(NoteLimits.CHECKLIST_ITEM_TEXT)
            }
        }
    }

    /** Each line becomes a row (see [splitPastedRow]) and the caret ends up behind the paste. */
    private fun pasteRows(item: EditableItem, pasted: TextFieldValue) {
        val index = items.indexOf(item)
        if (index < 0) return
        val end = pasted.selection.max.coerceIn(0, pasted.text.length)
        val split = splitPastedRow(
            head = pasted.text.substring(0, end),
            tail = pasted.text.substring(end),
            room = (NoteLimits.CHECKLIST_ITEMS - items.size).coerceAtLeast(0),
        )
        val dtos = asDtos()
        val at = dtos.insertionIndexAfter(index).coerceIn(0, items.size)
        val indent = dtos.newItemIndentAfter(index)
        val added = split.rows.drop(1).map { EditableItem(newChecklistRowId(), it, false, indent = indent, caret = 0, addedHere = true) }
        val last = added.lastOrNull() ?: items[index]
        items[index].value = TextFieldValue(split.rows.first(), TextRange(split.rows.first().length))
        last.value = TextFieldValue(last.text, TextRange(split.caret))
        items.addAll(at, added)
        if (added.isNotEmpty()) focusTarget = last.localId
        typing = null
    }

    // ---- dragging ----

    /** Where the dragged rows would land now: their own extent, and the [top] of their new place. */
    private class Landing(
        val index: Int,
        val drop: ChecklistDrop,
        val block: Set<Long>,
        val shifts: Map<Long, Float>,
        val from: Float,
        val top: Float,
    )

    fun rowPlaced(item: EditableItem, place: LayoutCoordinates) {
        val top = place.positionInParent().y
        spans[item.localId] = top..(top + place.size.height)
        places[item.localId] = place
    }

    /** The row left the screen. One being dragged (someone else deleted it) is let go of. */
    fun rowGone(item: EditableItem) {
        spans.remove(item.localId)
        places.remove(item.localId)
        if (drag?.id == item.localId) {
            drag = null
            Perf.during("Checklist, dragging", false)
        }
    }

    /**
     * Takes hold of a row, [grabbedAt] below its top. A swipe ([isSwipe]) only nests it or takes it
     * out, so it is not lifted off the list and doesn't scroll it.
     */
    fun startDrag(item: EditableItem, grabbedAt: Float, isSwipe: Boolean = false) {
        typing = null
        settling = null
        val dragged = RowDrag(item.localId, grabbedAt, isSwipe)
        drag = dragged
        Perf.during("Checklist, dragging", true)
        dragBy(Offset.Zero)
        if (!isSwipe) scope.launch { scrollAtEdges(dragged) }
    }

    /** Scrolls the note for as long as the row is held near the top or the bottom of it. */
    private suspend fun scrollAtEdges(dragged: RowDrag) {
        var last = withFrameNanos { it }
        while (drag === dragged) {
            val now = withFrameNanos { it }
            val seconds = (now - last) / 1_000_000_000f
            last = now
            val place = places[dragged.id]?.takeIf { it.isAttached } ?: continue
            val finger = place.positionInRoot().y + dragged.down + dragged.grabbedAt
            val speed = edgeScroll(finger, viewport.top, viewport.bottom, scrollEdgePx)
            if (speed == 0f) continue
            val scrolled = scroll.scrollBy(speed * scrollPerSecondPx * seconds)
            // The finger didn't move but the rows did, so the one it holds goes on by as much.
            if (drag === dragged && scrolled != 0f) dragBy(Offset(0f, scrolled))
        }
    }

    fun dragBy(amount: Offset) {
        val dragged = drag ?: return
        dragged.down += amount.y
        dragged.across += amount.x
        val landing = landingOf(dragged) ?: return

        dragged.block = landing.block
        dragged.shifts = landing.shifts
        if (!dragged.involved.containsAll(landing.shifts.keys) || !dragged.involved.containsAll(landing.block)) {
            dragged.involved = dragged.involved + landing.shifts.keys + landing.block
        }
        val nudge = (landing.drop.indent - items[landing.index].indent) * indentPx
        if (nudge != dragged.nudgeTo) {
            dragged.nudgeTo = nudge
            scope.launch { dragged.nudge.animateTo(nudge) }
        }
    }

    /** Worked out afresh each time: the list may change under the finger, from another device. */
    private fun landingOf(dragged: RowDrag): Landing? {
        val index = items.indexOfFirst { it.localId == dragged.id }
        if (index < 0) return null
        val dtos = asDtos()
        val block = dtos.draggedWith(index)
        val among = dtos.draggedAmong(index)
        val blockTop = spans[items[block.first()].localId]?.start ?: return null
        val blockBottom = spans[items[block.last()].localId]?.endInclusive ?: return null
        val rests = among.map { spans[items[it].localId] ?: return null }

        val origin = among.count { it < index }
        // A group gives way as one to a row that has sub-items of its own.
        val units = dtos.givingWay(index, among)
        val finger = dragSlot(
            origin = origin,
            top = blockTop + dragged.down,
            bottom = blockBottom + dragged.down,
            middles = units.map { unit ->
                val first = units.indexOf(unit)
                (rests[first].start + rests[units.lastIndexOf(unit)].endInclusive) / 2f
            },
        )
        val push = when {
            dragged.across >= nestThresholdPx -> 1
            dragged.across <= -nestThresholdPx -> -1
            else -> 0
        }
        val drop = dtos.dropAt(index, finger, push, canNest)
        val slot = drop.slot
        val height = blockBottom - blockTop
        val shifts = HashMap<Long, Float>()
        for (at in origin until slot) shifts[items[among[at]].localId] = -height
        for (at in slot until origin) shifts[items[among[at]].localId] = height

        return Landing(
            index = index,
            drop = drop,
            block = block.map { items[it].localId }.toSet(),
            shifts = shifts,
            from = blockTop,
            top = when {
                slot > origin -> rests[slot - 1].endInclusive - height
                slot < origin -> rests[slot].start
                else -> blockTop
            },
        )
    }

    /** Lets the row go where it was shown to land. */
    fun endDrag() {
        val dragged = drag ?: return
        val landing = landingOf(dragged)
        drag = null
        // For a moment more: the rows still glide to their places.
        Perf.action("Checklist, dragging", forMs = 400)
        if (landing == null) return

        val head = items[landing.index]
        val indentBefore = head.indent
        place(asDtos().withRowDropped(landing.index, landing.drop))
        settle(
            dragged,
            landing.block,
            x = dragged.nudge.value - (head.indent - indentBefore) * indentPx,
            y = landing.from + dragged.down - landing.top,
        )
    }

    /** Lets the row go back to where it was. */
    fun cancelDrag() {
        val dragged = drag ?: return
        drag = null
        Perf.action("Checklist, dragging", forMs = 400)
        settle(dragged, dragged.block, x = dragged.nudge.value, y = dragged.down)
    }

    private fun settle(dragged: RowDrag, block: Set<Long>, x: Float, y: Float) {
        val rows = RowSettling(dragged.id, block, dragged.isSwipe, x, y)
        settling = rows
        scope.launch {
            coroutineScope {
                launch { rows.x.animateTo(0f) }
                launch { rows.y.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
            }
            if (settling === rows) settling = null
        }
    }
}

/**
 * The rows, "Add item", then the folded ticked rows. "Add item" sits between the two halves, as on
 * the web: a new row lands at the end of the unticked ones, so the button goes right under them, not
 * below every ticked item. [liftedColor] is what a dragged row is drawn on: the note's own colour,
 * so that it covers the rows it passes over.
 */
@Composable
internal fun ChecklistEditor(state: ChecklistState, canEdit: Boolean, liftedColor: Color) {
    val items = state.items
    // The sections come from the same rule the web uses: a partial group repeats its unchecked
    // parent as a greyed heading above the checked children.
    val sections = Perf.time("Checklist: sort the rows") { state.asDtos().sections() }
    val tickedCount = sections.completed.count { it is ChecklistDisplayRow.Item }
    // The ticked row offered for the new one being typed, if any (see [suggestFromChecked]).
    val typingIndex = items.indexOfFirst { it.localId == state.typing }
    val offered = typingIndex.takeIf { it >= 0 && items[it].addedHere }
        ?.let { typed ->
            suggestFromChecked(
                items.map { ChecklistItemDto(text = it.text, isChecked = it.isChecked, indent = it.indent) },
                typed,
            )
        }
        ?.let { items[it] }
    state.onShow = sections.active.map { it.index } +
        if (state.tickedOpen) sections.completed.mapNotNull { (it as? ChecklistDisplayRow.Item)?.index } else emptyList()

    // One real row, used by both halves so their controls and key handling stay identical.
    val row: @Composable (EditableItem) -> Unit = { item ->
        ChecklistRow(
            state = state,
            item = item,
            offered = offered.takeIf { item.localId == state.typing },
            canEdit = canEdit,
            liftedColor = liftedColor,
        )
    }

    Column {
        // Keyed by the row's stable local id, so a row that moves carries its composable state — and
        // its focus — along with it. Here, around the call, where the rows are each other's siblings:
        // inside [row] each key is alone, and a row gone made every row below it anew.
        sections.active.forEach { shown ->
            val item = items[shown.index]
            key(item.localId) { row(item) }
        }
        key("add-item") {
            if (canEdit) AddItem(isFull = state.isFull, onAdd = { state.add() })
        }
        if (tickedCount > 0) {
            key("ticked-header") {
                TickedHeader(count = tickedCount, open = state.tickedOpen, showHandle = canEdit) {
                    state.tickedOpen = !state.tickedOpen
                }
            }
            AnimatedVisibility(
                visible = state.tickedOpen,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column {
                    sections.completed.forEach { shown ->
                        when (shown) {
                            is ChecklistDisplayRow.Heading -> key("heading", shown.parentIndex) {
                                ChecklistHeading(shown.text, showHandle = canEdit)
                            }
                            is ChecklistDisplayRow.Item -> {
                                val item = items[shown.index]
                                key(item.localId) { row(item) }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * One row: handle, checkbox, text, remove. It is composed only when something of its own changes, which
 * a long list depends on: mind what is read here. So it isn't told its place in the list either, which
 * changes with each row added above it.
 *
 * The text wraps onto as many lines as it needs, and the controls stay level with its first line.
 */
@Composable
private fun ChecklistRow(
    state: ChecklistState,
    item: EditableItem,
    offered: EditableItem?,
    canEdit: Boolean,
    liftedColor: Color,
) {
    Perf.count("Checklist row")
    // Focus a freshly added row once it's composed (Enter / Add item).
    LaunchedEffect(Unit) {
        if (item.localId == state.focusTarget) {
            runCatching { item.focusRequester.requestFocus() }
            state.focusTarget = null
        }
    }
    DisposableEffect(item) {
        onDispose { state.rowGone(item) }
    }

    // Under the finger, on the way to its new place, or standing aside for the row that is.
    val drag = remember(state, item) { derivedStateOf { state.drag?.takeIf { item.localId in it.involved } } }.value
    val held = drag?.takeIf { item.localId in it.block }
    val settling = remember(state, item) { derivedStateOf { state.settling?.takeIf { item.localId in it.block } } }.value
    val lifted = (held != null && !held.isSwipe) || (settling != null && !settling.isSwipe)
    // Starts at 0 with each drag and is gone with it, so that the moment a drag ends the rows are
    // drawn where the list now has them rather than gliding there a second time.
    val shift = remember(drag) { Animatable(0f) }
    if (drag != null) {
        val target by remember(drag) { derivedStateOf { drag.shifts[item.localId] ?: 0f } }
        LaunchedEffect(drag, target) {
            shift.animateTo(target, spring(stiffness = Spring.StiffnessMediumLow))
        }
    }

    val fontSize = noteSp(14)
    val metrics = rememberLineMetrics(fontSize)
    val textSize: Dp = with(LocalDensity.current) { fontSize.toDp() }
    val lineHeight = textSize * BODY_LINE_HEIGHT
    val rowHeight = maxOf(ROW_HEIGHT, lineHeight + 12.dp)
    val textPadding = (rowHeight - lineHeight) / 2
    // The middle of the line is that of the font's ascent and descent, which is higher than where the
    // letters look to have theirs: without this they sit low beside the checkbox.
    val raise = textSize * ((metrics.ascent - metrics.descent) / 2 - LOOKS_CENTRED_AT)

    Column(
        modifier = Modifier
            // Outside the layer, so that it tells where the row rests and not where it is drawn.
            .onGloballyPositioned { state.rowPlaced(item, it) }
            .zIndex(if (lifted) 1f else 0f)
            .graphicsLayer {
                translationY = when {
                    held != null -> held.down
                    settling != null -> settling.y.value
                    else -> shift.value
                }
                shadowElevation = if (lifted) 4.dp.toPx() else 0f
            }
            .then(if (lifted) Modifier.background(liftedColor) else Modifier),
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = if (item.indent > 0) CHECKLIST_INDENT else 0.dp)
                .then(
                    when (item.localId) {
                        held?.id -> Modifier.graphicsLayer { translationX = held?.nudge?.value ?: 0f }
                        settling?.id -> Modifier.graphicsLayer { translationX = settling?.x?.value ?: 0f }
                        else -> Modifier
                    },
                ),
        ) {
            // The controls are as high as a one-line row, which Material would make 48dp.
            CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides rowHeight) {
                if (canEdit) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(width = HANDLE_WIDTH, height = rowHeight)
                            .pointerInput(state, item) {
                                detectDragGestures(
                                    onDragStart = { state.startDrag(item, grabbedAt = it.y) },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        state.dragBy(amount)
                                    },
                                    onDragEnd = { state.endDrag() },
                                    onDragCancel = { state.cancelDrag() },
                                )
                            },
                    ) {
                        Icon(
                            Icons.Filled.DragHandle,
                            contentDescription = "Drag to reorder",
                            tint = KeepItColors.TextFaint,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Checkbox(
                    checked = item.isChecked,
                    onCheckedChange = { if (canEdit) state.toggle(item, it) },
                    enabled = canEdit,
                    // The box sits on the note's colour, where BorderStrong is at most 1.7:1:
                    // BorderControl is the outline that shows on all of them. A viewer's boxes are
                    // disabled and drawn the same, as the web draws them: Material's faded default
                    // is under 3:1 on most note colours.
                    colors = CheckboxDefaults.colors(
                        checkedColor = KeepItColors.Accent,
                        checkmarkColor = Color.Black,
                        uncheckedColor = KeepItColors.BorderControl,
                        disabledCheckedColor = KeepItColors.Accent,
                        disabledUncheckedColor = KeepItColors.BorderControl,
                    ),
                )
                ItemText(
                    state = state,
                    item = item,
                    canEdit = canEdit,
                    style = TextStyle(
                        fontSize = fontSize,
                        lineHeight = BODY_LINE_HEIGHT.em,
                        // The whole line height, also above the first line and below the last, so
                        // that one line of text is exactly level with the controls.
                        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
                        color = if (item.isChecked) KeepItColors.TextFaint else KeepItColors.Text,
                    ),
                    padding = PaddingValues(
                        start = TEXT_INSET,
                        end = TEXT_INSET,
                        top = (textPadding - raise).coerceAtLeast(0.dp),
                        bottom = (textPadding + raise).coerceAtLeast(0.dp),
                    ),
                    modifier = Modifier.weight(1f),
                )
                if (canEdit) {
                    IconButton(onClick = { state.remove(item) }, modifier = Modifier.size(rowHeight)) {
                        Icon(
                            Icons.Filled.Clear,
                            contentDescription = "Remove item",
                            tint = KeepItColors.TextFaint,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }
        if (offered != null) {
            TickedOffer(offered.text, onTake = { state.takeOffer(item, offered) })
        }
    }
}

/** A row's text field: as many lines as the text needs, yet Enter starts the next row. */
@Composable
private fun ItemText(
    state: ChecklistState,
    item: EditableItem,
    canEdit: Boolean,
    style: TextStyle,
    padding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    // Only read on a key press, so it needs no recomposition when it changes.
    val lines = remember { arrayOfNulls<TextLayoutResult>(1) }

    BasicTextField(
        value = item.value,
        onValueChange = { state.edit(item, it) },
        readOnly = !canEdit,
        textStyle = style,
        cursorBrush = SolidColor(KeepItColors.AccentInk),
        // The keyboard shows "next" rather than a line break.
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
        keyboardActions = KeyboardActions(onNext = { state.insertAfter(item) }),
        onTextLayout = { lines[0] = it },
        decorationBox = { field ->
            Box(modifier = Modifier.fillMaxWidth().padding(padding)) {
                if (item.text.isEmpty()) Text("List item", style = style.copy(color = KeepItColors.TextFaint))
                field()
            }
        },
        modifier = modifier
            .focusRequester(item.focusRequester)
            .onFocusChanged {
                item.isFocused = it.isFocused
                if (!it.isFocused && state.typing == item.localId) state.typing = null
            }
            .rowTouch(state, item, canEdit)
            .onPreviewKeyEvent { event ->
                if (!canEdit || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.Tab -> state.indent(item, if (event.nativeKeyEvent.isShiftPressed) 0 else 1)
                    Key.DirectionUp, Key.DirectionDown -> {
                        val up = event.key == Key.DirectionUp
                        if (lines[0].hasLineBeyond(item.value.selection.end, up)) {
                            // Within a wrapped text the field moves the caret itself.
                            false
                        } else {
                            val next = state.onShow.getOrNull(state.onShow.indexOf(state.items.indexOf(item)) + if (up) -1 else 1)
                            if (next != null) state.items[next].focusRequester.requestFocus()
                            // At the first/last row, keep the caret here rather than sending it to
                            // the start/end of this line.
                            true
                        }
                    }
                    else -> false
                }
            },
    )
}

/** What a finger put on a row's text turns out to do. */
private enum class RowTouch { TAP, SWIPE, HOLD, OTHER }

/**
 * The touches of a row's text. A tap starts editing it, with the caret behind the text, ready to
 * extend it, wherever the finger landed; holding it drags the row; a swipe to the side nests it or
 * takes it out. In the row being edited a tap aims the caret and holding selects text, as in any
 * text field, and only the swipe is the same.
 *
 * The field would take all of these for itself, so they are watched on their way down to it (the
 * Initial pass), and what isn't for it is consumed. It pays no attention to a finger whose first
 * touch was; the page does, and still scrolls by it.
 */
@Composable
private fun Modifier.rowTouch(state: ChecklistState, item: EditableItem, canEdit: Boolean): Modifier {
    val haptics = LocalHapticFeedback.current
    return pointerInput(state, item, canEdit) {
        if (!canEdit) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            // Taken by the page already: the touch that stops it scrolling.
            if (down.isConsumed) return@awaitEachGesture
            val editing = item.isFocused
            if (!editing) down.consume()

            val touch = awaitRowTouch(down)
            when {
                touch == RowTouch.SWIPE -> state.startDrag(item, grabbedAt = down.position.y, isSwipe = true)
                editing -> return@awaitEachGesture
                touch == RowTouch.HOLD -> {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    state.startDrag(item, grabbedAt = down.position.y)
                }
                touch == RowTouch.TAP -> {
                    item.value = item.value.copy(selection = TextRange(item.text.length))
                    item.focusRequester.requestFocus()
                    return@awaitEachGesture
                }
                else -> return@awaitEachGesture
            }

            var released = false
            try {
                while (!released) {
                    val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                    val moved = change.positionChange()
                    change.consume()
                    released = !change.pressed
                    if (!released) state.dragBy(if (touch == RowTouch.SWIPE) moved.copy(y = 0f) else moved)
                }
            } finally {
                if (released) state.endDrag() else state.cancelDrag()
            }
        }
    }
}

/** Waits until it is clear what the finger that came [down] does. */
private suspend fun AwaitPointerEventScope.awaitRowTouch(down: PointerInputChange): RowTouch {
    val slop = viewConfiguration.touchSlop
    // No answer in time is one too: the finger is still there and has hardly moved.
    return withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
        var moved = Offset.Zero
        var touch: RowTouch? = null
        while (touch == null) {
            val changes = awaitPointerEvent(PointerEventPass.Initial).changes
            val change = changes.firstOrNull { it.id == down.id }
            if (change == null || changes.size > 1 || change.isConsumed) {
                touch = RowTouch.OTHER
            } else if (!change.pressed) {
                touch = RowTouch.TAP
            } else {
                moved += change.positionChange()
                if (abs(moved.x) > slop && abs(moved.x) > abs(moved.y)) {
                    change.consume()
                    touch = RowTouch.SWIPE
                } else if (abs(moved.y) > slop) {
                    // Up or down is the page's, to scroll.
                    touch = RowTouch.OTHER
                }
            }
        }
        touch
    } ?: RowTouch.HOLD
}

/** Whether the text has a line above (or below) the one the caret is on. */
private fun TextLayoutResult?.hasLineBeyond(caret: Int, up: Boolean): Boolean {
    if (this == null) return false
    val line = getLineForOffset(caret.coerceIn(0, layoutInput.text.length))
    return if (up) line > 0 else line < lineCount - 1
}

/**
 * Adds a row. The width of the note, on a wash of its own, laid out like the rows it adds to: "+"
 * where their checkbox is, the words where their text starts. A small grey text button was easy to
 * miss between two rows, and grey is what the ticked rows' header below it is.
 */
@Composable
private fun AddItem(isFull: Boolean, onAdd: () -> Unit) {
    if (isFull) {
        Text(
            "A checklist holds up to 500 items.",
            color = KeepItColors.TextMuted,
            fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        return
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(KeepItColors.OverlayLift)
            .clickable(role = Role.Button, onClick = onAdd)
            .padding(start = HANDLE_WIDTH),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(ROW_HEIGHT)) {
            Icon(
                Icons.Filled.Add,
                contentDescription = null,
                tint = KeepItColors.Text,
                modifier = Modifier.size(24.dp),
            )
        }
        Text(
            "Add item",
            color = KeepItColors.Text,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = TEXT_INSET),
        )
    }
}

/**
 * The greyed, non-interactive copy of a partially completed parent shown in the ticked section
 * above its checked children. It is presentation only: no box to toggle, no field, not focusable.
 */
@Composable
private fun ChecklistHeading(text: String, showHandle: Boolean) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = ROW_HEIGHT)
            .padding(start = if (showHandle) HANDLE_WIDTH else 0.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(ROW_HEIGHT)) {
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(KeepItColors.BorderControl.copy(alpha = 0.45f)),
            )
        }
        Text(
            text = text,
            color = KeepItColors.TextFaint,
            fontSize = noteSp(14),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = TEXT_INSET),
        )
    }
}

/**
 * The header the ticked rows fold away under, as in Google Keep: a chevron and how many there are,
 * aligned like the rows (the chevron where their checkbox is). A tap opens or closes them; TalkBack
 * reads the count with "expanded" or "collapsed".
 */
@Composable
private fun TickedHeader(count: Int, open: Boolean, showHandle: Boolean, onToggle: () -> Unit) {
    val turn by animateFloatAsState(if (open) 0f else -90f, label = "ticked chevron")
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onToggle)
            .semantics { stateDescription = if (open) "Expanded" else "Collapsed" }
            .padding(start = if (showHandle) HANDLE_WIDTH else 0.dp),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(ROW_HEIGHT)) {
            Icon(
                Icons.Filled.ExpandMore,
                contentDescription = null,
                tint = KeepItColors.TextMuted,
                modifier = Modifier.size(24.dp).rotate(turn),
            )
        }
        Text(
            text = if (count == 1) "1 ticked item" else "$count ticked items",
            color = KeepItColors.TextMuted,
            fontSize = 14.sp,
            modifier = Modifier.padding(start = TEXT_INSET),
        )
    }
}

/**
 * The ticked row offered under the new one being typed (see [suggestFromChecked]); a tap takes it.
 * It never takes focus, so the row being typed keeps it and the keyboard stays up: with a mouse or
 * a hardware keyboard a press would otherwise move focus, which ends the offer before the click
 * lands. It is brought into
 * view as it appears: the row being typed is often the last one above the keyboard, and an offer
 * under the keyboard is none.
 */
@Composable
private fun TickedOffer(text: String, onTake: () -> Unit) {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { } // laid out first, or there is nothing to bring into view
        requester.bringIntoView()
    }
    TextButton(
        onClick = onTake,
        // In line with the row's text: past the handle and the checkbox, then the text's own inset.
        contentPadding = PaddingValues(horizontal = TEXT_INSET),
        modifier = Modifier
            .padding(start = HANDLE_WIDTH + ROW_HEIGHT)
            .focusProperties { canFocus = false }
            .bringIntoViewRequester(requester),
    ) {
        Icon(
            Icons.Filled.Replay,
            contentDescription = null,
            tint = KeepItColors.TextMuted,
            modifier = Modifier.size(16.dp),
        )
        Text(
            "  $text",
            color = KeepItColors.TextMuted,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Text(" · from ticked", color = KeepItColors.TextFaint, fontSize = 13.sp, maxLines = 1)
    }
}
