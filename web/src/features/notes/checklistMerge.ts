import type { ChecklistItemDto } from '../../api/types';

/**
 * Merges one edit of a checklist into the rows a note holds now, row by row: the web's copy of the
 * server's `Notes/ChecklistMerge.cs` (and the Android app's `ChecklistMerge.kt`), all three held to
 * the cases in `checklistMerge.json`.
 *
 * A shared checklist is edited by several people at once — two of them in a shop, both ticking, one
 * adding the thing they forgot. Every save sends the whole list, and replacing the note's list with
 * it undid whatever anyone else changed meanwhile. So a save also sends the rows it started from
 * (`UpdateNoteDto.checklistBase`), and only the difference is applied: what it ticked, renamed,
 * indented, added, deleted or moved. A row both changed keeps each one's change to a different
 * property and the later one's to the same property. Only the rows it moved are moved, so two people
 * who each drag another row both get what they did. A row deleted on one side is gone, unless the
 * other side changed its text: then it stays, or comes back. A base with a row that has no id (a note shown before its first refetch)
 * can't be matched, so that edit replaces the list, as every edit used to.
 *
 * The web runs it on the cache, so a save shows at once as the server will apply it.
 */
export function mergeChecklist(
  base: readonly ChecklistItemDto[],
  incoming: readonly ChecklistItemDto[],
  current: readonly ChecklistItemDto[],
): ChecklistItemDto[] {
  const numbered = (rows: ChecklistItemDto[]) => rows.map((row, order) => ({ ...row, order }));
  if (base.some((r) => r.id == null)) return numbered([...incoming]);

  const baseById = byId(base);
  const incomingById = byId(incoming);
  const currentIds = new Set(current.flatMap((r) => (r.id == null ? [] : [r.id])));

  // What survives of the rows the note has now, with this edit's changes laid over them.
  const merged: ChecklistItemDto[] = [];
  for (const row of current) {
    if (row.id == null) continue;
    const before = baseById.get(row.id);
    const after = incomingById.get(row.id);
    // This edit deleted it, unless somebody has given it another text meanwhile.
    if (before && !after && !reworded(before, row)) continue;
    if (before && after) merged.push(changedBy(row, before, after));
    else if (after) merged.push({ ...after, id: row.id }); // this edit's own new row, sent again
    else merged.push(row); // someone else's new row, or their new text
  }

  // This edit's new rows: no id, or one neither its base nor the note knows. A row it started from
  // that is gone from the note was deleted by someone else, and is only added again when the edit
  // gave it another text.
  const isAddition = (row: ChecklistItemDto) => {
    if (row.id == null) return true;
    const before = baseById.get(row.id);
    return !currentIds.has(row.id) && (!before || reworded(before, row));
  };

  const moved = movedRows(base, incoming, currentIds);
  const mergedById = new Map(merged.map((r) => [r.id!, r]));
  const seen = new Set<string>();
  const edit = incoming.filter((r) => r.id == null || (!seen.has(r.id) && !!seen.add(r.id)));

  // The note's order without the rows the edit moved; those and its new ones then go in, each after
  // the row it follows in the edit.
  return numbered(
    insertAfterNeighbours(
      merged.filter((r) => !moved.has(r.id!)),
      edit,
      (r) => isAddition(r) || moved.has(r.id!),
      (r) => (r.id == null ? undefined : mergedById.get(r.id)) ?? r,
    ),
  );
}

/**
 * The fewest rows that, moved, turn the base's order into the edit's: those outside the longest run of
 * rows still in order. Of several equally long runs, the one the server and the app pick too: each row
 * continues the earliest of the longest runs it can, and the earliest of the longest wins.
 */
function movedRows(
  base: readonly ChecklistItemDto[],
  incoming: readonly ChecklistItemDto[],
  currentIds: ReadonlySet<string>,
): Set<string> {
  const place = new Map<string, number>();
  for (const row of base) if (row.id != null && !place.has(row.id)) place.set(row.id, place.size);
  const kept = [
    ...new Set(incoming.flatMap((r) => (r.id != null && place.has(r.id) && currentIds.has(r.id) ? [r.id] : []))),
  ];

  const length: number[] = [];
  const previous: number[] = [];
  let last = -1;
  kept.forEach((id, i) => {
    length[i] = 1;
    previous[i] = -1;
    for (let j = 0; j < i; j++) {
      if (place.get(kept[j])! < place.get(id)! && length[j] >= length[i]) {
        length[i] = length[j] + 1;
        previous[i] = j;
      }
    }
    if (last < 0 || length[i] > length[last]) last = i;
  });

  const moved = new Set(kept);
  for (; last >= 0; last = previous[last]) moved.delete(kept[last]);
  return moved;
}

/** Whether `after` says something else than `before`; an emptied row says nothing. */
function reworded(before: ChecklistItemDto, after: ChecklistItemDto): boolean {
  return after.text !== before.text && after.text.trim() !== '';
}

/**
 * `sequence` with the rows of `edit` that `isPlaced` picks inserted, each straight after the row it
 * follows in `edit` (at the start when nothing it follows is there). A top-level row goes below
 * sub-items there that the edit doesn't know: between a parent and its sub-item it would take the
 * sub-item over.
 */
function insertAfterNeighbours(
  sequence: readonly ChecklistItemDto[],
  edit: readonly ChecklistItemDto[],
  isPlaced: (row: ChecklistItemDto) => boolean,
  rowFor: (row: ChecklistItemDto) => ChecklistItemDto,
): ChecklistItemDto[] {
  const result = [...sequence];
  const known = new Set(edit.map((r) => r.id));
  let cursor = 0;
  for (const row of edit) {
    if (isPlaced(row)) {
      const placed = rowFor(row);
      while (!placed.indent && cursor < result.length && result[cursor].indent && !known.has(result[cursor].id)) cursor++;
      result.splice(cursor++, 0, placed);
      continue;
    }
    const at = row.id == null ? -1 : result.findIndex((r) => r.id === row.id);
    if (at >= 0) cursor = at + 1;
  }
  return result;
}

/** `now` with whatever the edit changed from `before` to `after`. */
function changedBy(now: ChecklistItemDto, before: ChecklistItemDto, after: ChecklistItemDto): ChecklistItemDto {
  return {
    ...now,
    text: after.text !== before.text ? after.text : now.text,
    isChecked: after.isChecked !== before.isChecked ? after.isChecked : now.isChecked,
    // An edit that doesn't say (null) leaves the indent alone.
    indent: after.indent != null && after.indent !== (before.indent ?? now.indent) ? after.indent : now.indent,
  };
}

/** The rows that have an id, by id; a repeated id counts once, as its first row. */
function byId(rows: readonly ChecklistItemDto[]): Map<string, ChecklistItemDto> {
  const map = new Map<string, ChecklistItemDto>();
  for (const row of rows) if (row.id != null && !map.has(row.id)) map.set(row.id, row);
  return map;
}
