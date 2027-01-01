package org.hyperstarit.keepitapp.data

import java.util.UUID

/**
 * Merges one edit of a checklist into the rows a note holds now, row by row — the app's copy of the
 * server's `Notes/ChecklistMerge.cs` and the web's `checklistMerge.ts`, all three held to the cases
 * in `web/src/features/notes/checklistMerge.json` (`ChecklistMergeTest`).
 *
 * A shared checklist is edited by several people at once: two of them in a shop, both ticking, one
 * adding the thing they forgot. Every save sends the whole list, and replacing the note's list with
 * it undid whatever anyone else had changed meanwhile. So an edit also carries the rows it started
 * from ([UpdateNoteDto.checklistBase]), and only the difference is applied: what it ticked, renamed,
 * indented, added, deleted or moved. A row both changed keeps each one's change to a different
 * property and the later one's to the same property. Only the rows it moved are moved, so two people
 * who each drag another row both get what they did. A row deleted on one side is gone, unless the
 * other side changed its text: then it stays, or comes back.
 *
 * The app runs it twice over:
 * - on the cache, for an edit still in the outbox ([org.hyperstarit.keepitapp.data.offline.applyOp]),
 *   so it shows as the server will apply it rather than hiding what a sync just brought in;
 * - in the open editor, to bring in what a sync brought while it is open, with the editor's own
 *   unsaved rows as the edit (`EditorScreen`).
 *
 * Rows are matched by id, which is why a new row is given one here ([newChecklistRowId]) rather
 * than left for the server to assign: a row without an id can't be told apart from a second copy.
 */
fun mergeChecklist(
    base: List<ChecklistItemDto>,
    incoming: List<ChecklistItemDto>,
    current: List<ChecklistItemDto>,
): List<ChecklistItemDto> {
    // A row the edit started from without an id can't be matched, and merging would keep the note's
    // copy of each row as well as the edit's: a list twice over. The edit replaces the list instead.
    if (base.any { it.id == null }) return incoming.mapIndexed { index, row -> row.copy(order = index) }

    val baseById = base.byId()
    val incomingById = incoming.byId()
    val currentIds = current.mapNotNullTo(HashSet()) { it.id }

    // What survives of the rows the note has now, with this edit's changes laid over them.
    val merged = current.mapNotNull { row ->
        val id = row.id ?: return@mapNotNull null
        val before = baseById[id]
        val after = incomingById[id]
        when {
            // This edit deleted it, unless somebody has given it another text meanwhile.
            before != null && after == null -> row.takeIf { reworded(before, row) }
            before != null -> row.changedBy(before, after!!)
            after != null -> after.copy(id = id) // this edit's own new row, sent again
            else -> row // someone else's new row
        }
    }

    // This edit's new rows: no id, or one neither its base nor the note knows. A row it started from
    // that is gone from the note was deleted by someone else, and is only added again when the edit
    // gave it another text.
    fun isAddition(row: ChecklistItemDto): Boolean {
        val id = row.id ?: return true
        return id !in currentIds && baseById[id].let { before -> before == null || reworded(before, row) }
    }

    val moved = movedRows(base, incoming, currentIds)
    val mergedById = merged.associateBy { it.id!! }
    val seen = HashSet<String>()
    val edit = incoming.filter { it.id == null || seen.add(it.id) }

    // The note's order without the rows the edit moved; those and its new ones then go in, each after
    // the row it follows in the edit.
    return insertAfterNeighbours(
        sequence = merged.filter { it.id !in moved },
        edit = edit,
        isPlaced = { isAddition(it) || it.id in moved },
        rowFor = { row -> row.id?.let(mergedById::get) ?: row },
    ).mapIndexed { index, row -> row.copy(order = index) }
}

/**
 * The fewest rows that, moved, turn the base's order into the edit's: those outside the longest run of
 * rows still in order. Of several equally long runs, the one the server and the web pick too: each row
 * continues the earliest of the longest runs it can, and the earliest of the longest wins.
 */
private fun movedRows(
    base: List<ChecklistItemDto>,
    incoming: List<ChecklistItemDto>,
    currentIds: Set<String>,
): Set<String> {
    val place = HashMap<String, Int>()
    for (row in base) row.id?.let { id -> if (id !in place) place[id] = place.size }
    val kept = incoming.mapNotNull { row -> row.id?.takeIf { it in place && it in currentIds } }.distinct()

    val length = IntArray(kept.size)
    val previous = IntArray(kept.size)
    var last = -1
    for (i in kept.indices) {
        length[i] = 1
        previous[i] = -1
        for (j in 0 until i) {
            if (place.getValue(kept[j]) < place.getValue(kept[i]) && length[j] >= length[i]) {
                length[i] = length[j] + 1
                previous[i] = j
            }
        }
        if (last < 0 || length[i] > length[last]) last = i
    }

    val moved = kept.toMutableSet()
    while (last >= 0) {
        moved.remove(kept[last])
        last = previous[last]
    }
    return moved
}

/** Whether [after] says something else than [before]; an emptied row says nothing. */
private fun reworded(before: ChecklistItemDto, after: ChecklistItemDto): Boolean =
    after.text != before.text && after.text.isNotBlank()

/** A fresh id for a row made on this device; see [mergeChecklist] for why rows get one here. */
fun newChecklistRowId(): String = UUID.randomUUID().toString()

/**
 * [sequence] with the rows of [edit] that [isPlaced] picks inserted, each straight after the row it
 * follows in [edit] (at the start when nothing it follows is there). A top-level row goes below
 * sub-items there that the edit doesn't know: between a parent and its sub-item it would take the
 * sub-item over.
 */
private fun insertAfterNeighbours(
    sequence: List<ChecklistItemDto>,
    edit: List<ChecklistItemDto>,
    isPlaced: (ChecklistItemDto) -> Boolean,
    rowFor: (ChecklistItemDto) -> ChecklistItemDto,
): List<ChecklistItemDto> {
    val result = sequence.toMutableList()
    val known = edit.mapNotNullTo(HashSet()) { it.id }
    var cursor = 0
    for (row in edit) {
        if (isPlaced(row)) {
            val placed = rowFor(row)
            while (placed.indent == 0 && cursor < result.size && result[cursor].indent > 0 && result[cursor].id !in known) {
                cursor++
            }
            result.add(cursor++, placed)
            continue
        }
        val at = if (row.id == null) -1 else result.indexOfFirst { it.id == row.id }
        if (at >= 0) cursor = at + 1
    }
    return result
}

/** This row with whatever the edit changed from [before] to [after]. */
private fun ChecklistItemDto.changedBy(before: ChecklistItemDto, after: ChecklistItemDto) = copy(
    text = if (after.text != before.text) after.text else text,
    isChecked = if (after.isChecked != before.isChecked) after.isChecked else isChecked,
    indent = if (after.indent != before.indent) after.indent else indent,
)

/** The rows that have an id, by id; a repeated id counts once, as its first row. */
private fun List<ChecklistItemDto>.byId(): Map<String, ChecklistItemDto> {
    val byId = LinkedHashMap<String, ChecklistItemDto>()
    for (row in this) row.id?.let { byId.putIfAbsent(it, row) }
    return byId
}
