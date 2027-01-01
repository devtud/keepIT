namespace keepITCore.Data;

/// <summary>
/// An edit that has been written to a note, remembered by the id its client gave it
/// (<c>UpdateNoteDto.EditId</c>), so that the same edit sent twice is written once.
/// </summary>
public class AppliedEdit
{
    public Guid NoteId { get; set; }

    public Note Note { get; set; } = null!;

    /// <summary>The client's id for the edit: unique within its note.</summary>
    public Guid EditId { get; set; }

    public DateTime AppliedAtUtc { get; set; }
}
