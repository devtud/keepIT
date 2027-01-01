using keepITCore.Notes.Dtos;

namespace keepITCore.Notes;

/// <summary>
/// Merges one edit of a checklist into what the note holds now, row by row.
/// <para>
/// A checklist is shared, and the people on it edit it at once: two of them in a shop, both ticking,
/// one adding the thing they forgot. Each editor sends its whole list, and replacing the note's list
/// with it undid every change made meanwhile by anyone else — a tick unticked, a new row deleted, a
/// deleted row back. So an edit also says which rows it started from (<see cref="UpdateNoteDto.ChecklistBase"/>),
/// and only the difference between the two is applied: what it ticked, renamed, indented, added,
/// deleted or moved. A row changed by both keeps each one's change to a different property, and the
/// later one's to the same property. Only the rows the edit moved are moved (<see cref="MovedRows"/>),
/// so two people who each drag another row both get what they did.
/// </para>
/// <para>
/// Rows are matched by id, so a new row should arrive with an id of its own (the apps make one up):
/// then sending the same edit twice, as an outbox does after a lost response, adds it once.
/// A row deleted on one side and only ticked, indented or moved on the other is gone. One whose
/// <em>text</em> the other side changed stays, or comes back: somebody wrote that, and a row too many
/// is easily deleted again. A base with a row that has no id can't be matched, so that edit replaces
/// the list as before.
/// </para>
/// <para>
/// The cases are in <c>web/src/features/notes/checklistMerge.json</c>, which the web's and the
/// Android app's copies of this merge are tested against too.
/// </para>
/// Pure, so the rules are testable without a database; the Android app runs the same rules on its
/// cache (<c>ChecklistMerge.kt</c>) so an edit still waiting to sync shows as the server will apply it.
/// </summary>
public static class ChecklistMerge
{
    /// <summary>
    /// The checklist that results from applying the change <paramref name="baseRows"/> →
    /// <paramref name="incoming"/> to <paramref name="current"/>, in order. Rows of
    /// <paramref name="current"/> keep their id; new rows carry the id they were sent with, or none.
    /// </summary>
    /// <param name="baseRows">The rows the edit started from.</param>
    /// <param name="incoming">The rows the edit ends with.</param>
    /// <param name="current">The rows the note holds now (every one has an id).</param>
    public static List<ChecklistItemDto> Merge(
        IReadOnlyList<ChecklistItemDto> baseRows,
        IReadOnlyList<ChecklistItemDto> incoming,
        IReadOnlyList<ChecklistItemDto> current)
    {
        // A row the edit started from without an id (a note shown before its first refetch) can't
        // be matched, and merging would keep the note's copy of each row as well as the edit's: a
        // list twice over. The edit replaces the list instead, as every edit used to.
        if (baseRows.Any(r => r.Id is null)) return incoming.Select(r => Copy(r, r.Id)).ToList();

        var baseById = ById(baseRows);
        var incomingById = ById(incoming);
        var currentIds = current.Where(c => c.Id is not null).Select(c => c.Id!.Value).ToHashSet();

        // What survives of the rows the note has now, with this edit's changes laid over them.
        var merged = new List<ChecklistItemDto>();
        foreach (var row in current)
        {
            if (row.Id is not { } id) continue;
            var inBase = baseById.TryGetValue(id, out var before);
            var inEdit = incomingById.TryGetValue(id, out var after);
            // This edit deleted it, unless somebody has given it another text meanwhile.
            if (inBase && !inEdit && !Reworded(before!, row)) continue;
            if (inBase && inEdit) merged.Add(Changed(row, before!, after!));
            else if (inEdit) merged.Add(Copy(after!, id)); // this edit's own new row, sent again
            else merged.Add(Copy(row, id)); // someone else's new row, or their new text
        }

        // This edit's new rows: no id, or one neither its base nor the note knows. A row it started
        // from that is gone from the note was deleted by someone else, and is only added again when
        // the edit gave it another text.
        bool IsAddition(ChecklistItemDto row) =>
            row.Id is not { } id
            || (!currentIds.Contains(id) && (!baseById.TryGetValue(id, out var before) || Reworded(before, row)));

        var moved = MovedRows(baseRows, incoming, currentIds);
        var mergedById = merged.ToDictionary(r => r.Id!.Value);
        var seen = new HashSet<Guid>();
        var edit = incoming.Where(r => r.Id is not { } id || seen.Add(id)).ToList();

        // The note's order without the rows the edit moved; those and its new ones then go in, each
        // after the row it follows in the edit.
        return InsertAfterNeighbours(
            merged.Where(r => !moved.Contains(r.Id!.Value)),
            edit,
            r => IsAddition(r) || moved.Contains(r.Id!.Value),
            r => r.Id is { } id && mergedById.TryGetValue(id, out var m) ? m : Copy(r, r.Id));
    }

    /// <summary>
    /// The fewest rows that, moved, turn the base's order into the edit's: those outside the longest run
    /// of rows still in order. Of several equally long runs, the one the web and the app pick too: each
    /// row continues the earliest of the longest runs it can, and the earliest of the longest wins.
    /// </summary>
    private static HashSet<Guid> MovedRows(
        IReadOnlyList<ChecklistItemDto> baseRows, IReadOnlyList<ChecklistItemDto> incoming, HashSet<Guid> currentIds)
    {
        var place = new Dictionary<Guid, int>();
        foreach (var row in baseRows) if (row.Id is { } id) place.TryAdd(id, place.Count);
        var kept = incoming.Where(r => r.Id is { } id && place.ContainsKey(id) && currentIds.Contains(id))
            .Select(r => r.Id!.Value).Distinct().ToList();

        var length = new int[kept.Count];
        var previous = new int[kept.Count];
        var last = -1;
        for (var i = 0; i < kept.Count; i++)
        {
            (length[i], previous[i]) = (1, -1);
            for (var j = 0; j < i; j++)
                if (place[kept[j]] < place[kept[i]] && length[j] >= length[i])
                    (length[i], previous[i]) = (length[j] + 1, j);
            if (last < 0 || length[i] > length[last]) last = i;
        }

        var moved = kept.ToHashSet();
        for (; last >= 0; last = previous[last]) moved.Remove(kept[last]);
        return moved;
    }

    /// <summary>Whether <paramref name="after"/> says something else than <paramref name="before"/>; an emptied row says nothing.</summary>
    private static bool Reworded(ChecklistItemDto before, ChecklistItemDto after) =>
        after.Text != before.Text && !string.IsNullOrWhiteSpace(after.Text);

    /// <summary>
    /// <paramref name="sequence"/> with the rows of <paramref name="edit"/> that
    /// <paramref name="isPlaced"/> picks inserted, each straight after the row it follows in
    /// <paramref name="edit"/> (at the start when nothing it follows is there). A top-level row goes
    /// below sub-items there that the edit doesn't know: between a parent and its sub-item it would
    /// take the sub-item over.
    /// </summary>
    private static List<ChecklistItemDto> InsertAfterNeighbours(
        IEnumerable<ChecklistItemDto> sequence,
        IReadOnlyList<ChecklistItemDto> edit,
        Func<ChecklistItemDto, bool> isPlaced,
        Func<ChecklistItemDto, ChecklistItemDto> rowFor)
    {
        var result = new List<ChecklistItemDto>(sequence);
        var known = edit.Where(r => r.Id is not null).Select(r => r.Id!.Value).ToHashSet();
        var cursor = 0;
        foreach (var row in edit)
        {
            if (isPlaced(row))
            {
                var placed = rowFor(row);
                while ((placed.Indent ?? 0) == 0 && cursor < result.Count
                       && result[cursor] is { Indent: > 0, Id: { } next } && !known.Contains(next))
                    cursor++;
                result.Insert(cursor++, placed);
                continue;
            }
            var at = row.Id is { } id ? result.FindIndex(r => r.Id == id) : -1;
            if (at >= 0) cursor = at + 1;
        }
        return result;
    }

    /// <summary><paramref name="now"/> with whatever the edit changed from <paramref name="before"/> to <paramref name="after"/>.</summary>
    private static ChecklistItemDto Changed(ChecklistItemDto now, ChecklistItemDto before, ChecklistItemDto after) => new()
    {
        Id = now.Id,
        Text = after.Text != before.Text ? after.Text : now.Text,
        IsChecked = after.IsChecked != before.IsChecked ? after.IsChecked : now.IsChecked,
        // An edit that doesn't say (null) leaves the indent alone.
        Indent = after.Indent is { } indent && indent != (before.Indent ?? now.Indent) ? indent : now.Indent,
    };

    private static ChecklistItemDto Copy(ChecklistItemDto row, Guid? id) => new()
    {
        Id = id,
        Text = row.Text,
        IsChecked = row.IsChecked,
        Indent = row.Indent,
    };

    /// <summary>The rows that have an id, by id; a repeated id counts once, as its first row.</summary>
    private static Dictionary<Guid, ChecklistItemDto> ById(IEnumerable<ChecklistItemDto> rows)
    {
        var byId = new Dictionary<Guid, ChecklistItemDto>();
        foreach (var row in rows)
            if (row.Id is { } id) byId.TryAdd(id, row);
        return byId;
    }
}
