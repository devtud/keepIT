using System.ComponentModel.DataAnnotations;
using keepITCore.Lists.Dtos;
using keepITCore.Notes.Dtos;

namespace keepITCore.Sync.Dtos;

/// <summary>What a device has, or wants to know about: exactly one of the two is given.</summary>
public class SyncRequestDto
{
    /// <summary>
    /// Every note the device holds exactly as the server last sent it, with the tag it came with. The
    /// answer is every note that is new or reads differently now, and the ids of those that are gone.
    /// A note the device has changed itself is left out, so that it is sent again.
    /// </summary>
    public Dictionary<Guid, string>? Have { get; set; }

    /// <summary>Just these notes, as <c>NotesChanged</c> names them: each is sent, or named as gone.</summary>
    [MaxLength(1000)]
    public List<Guid>? Only { get; set; }
}

/// <summary>What changed.</summary>
public class SyncDto
{
    public List<SyncedNoteDto> Notes { get; set; } = new();

    /// <summary>Notes asked about that the caller no longer has: deleted, or no longer shared with them.</summary>
    public List<Guid> Gone { get; set; } = new();

    /// <summary>All of the caller's lists: few and small, and their counts change with any note.</summary>
    public List<ListDto> Lists { get; set; } = new();

    /// <summary>The caller's <c>noteOrder</c> setting.</summary>
    public string NoteOrder { get; set; } = "";
}

/// <summary>A note and the tag to keep with it.</summary>
public class SyncedNoteDto
{
    /// <summary>
    /// Stands for the note exactly as it is here: the same tag means nothing in <see cref="Note"/>
    /// changed. To be kept and sent back as it is; what it is made of is the server's business.
    /// </summary>
    public string Tag { get; set; } = "";

    public NoteDto Note { get; set; } = null!;
}
