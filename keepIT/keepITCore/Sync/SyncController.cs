using System.Security.Cryptography;
using System.Text.Json;
using keepITCore.Auth;
using keepITCore.Data;
using keepITCore.Lists;
using keepITCore.Notes;
using keepITCore.Notes.Dtos;
using keepITCore.Sync.Dtos;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using Microsoft.AspNetCore.WebUtilities;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Options;

namespace keepITCore.Sync;

/// <summary>
/// Brings a device up to date in one small request instead of five large ones. A change to one note is
/// announced by id (<c>NotesChanged</c>) and fetched by id. A device that may have missed announcements
/// says what it has, and gets what differs.
/// <para>
/// What differs is found by comparing what the notes say, not by keeping a log of changes. A log has to
/// be written at every place that changes anything a note shows (its text, the caller's pin, a
/// collaborator's picture, …), and a place that forgets leaves devices wrong for good, with nothing to
/// see on the server. A tag is a hash of the very answer, so it can't forget. It costs loading the
/// caller's notes on each such comparison, which is what every sync used to cost three times over.
/// </para>
/// </summary>
[ApiController]
[Route("api/sync")]
[Authorize]
public class SyncController(AppDbContext db, PublicLinkService links, IOptions<JsonOptions> json) : ControllerBase
{
    /// <summary>What changed since the device last asked. Reads only; a POST because the question can be long.</summary>
    /// <param name="request">What the device has, or the notes it wants.</param>
    /// <returns>200 with the changes, or 400 unless exactly one of the two questions is asked.</returns>
    [HttpPost]
    public async Task<ActionResult<SyncDto>> Sync(SyncRequestDto request)
    {
        var callerId = User.GetUserId();
        if (callerId is not { } caller) return Unauthorized();
        if (request.Have is null == request.Only is null)
        {
            ModelState.AddModelError(nameof(SyncRequestDto.Have), "Say either what you have, or only which notes you want.");
            return ValidationProblem(ModelState);
        }

        await using var snapshot = await db.BeginReadSnapshotAsync();
        // A view state is what puts a note among the caller's, their own or shared (see GetNotes).
        var wanted = db.NoteUserStates.AsNoTracking().Where(us => us.UserId == caller);
        if (request.Only is not null) wanted = wanted.Where(us => request.Only.Contains(us.NoteId));

        var states = await wanted.WithNotesAsSeenBy(caller).ToListAsync();
        var published = await links.PublishedNoteIdsAsync(caller, states.Select(us => us.NoteId).ToList());
        var notes = states
            .Select(us => NoteProjection.ToDto(us.Note, us, caller, isPublic: published.Contains(us.NoteId)))
            .Select(note => new SyncedNoteDto { Tag = TagOf(note), Note = note })
            .Where(n => request.Have is null || !request.Have.TryGetValue(n.Note.Id, out var tag) || tag != n.Tag)
            .ToList();

        var there = states.Select(us => us.NoteId).ToHashSet();
        return Ok(new SyncDto
        {
            Notes = notes,
            Gone = (request.Only ?? request.Have!.Keys.AsEnumerable()).Distinct().Where(id => !there.Contains(id)).ToList(),
            Lists = await ListsController.Project(db.Lists.Where(l => l.OwnerId == caller).OrderBy(l => l.Name), caller).ToListAsync(),
            NoteOrder = await db.UserSettings.AsNoTracking().Where(s => s.OwnerId == caller).Select(s => s.NoteOrder)
                .FirstOrDefaultAsync() ?? NoteOrders.Updated,
        });
    }

    /// <summary>
    /// A hash of the note as it goes out. A server that starts saying more about a note thereby changes
    /// every tag, and each device gets everything once, the new field included.
    /// </summary>
    private string TagOf(NoteDto note) => WebEncoders.Base64UrlEncode(
        SHA256.HashData(JsonSerializer.SerializeToUtf8Bytes(note, json.Value.JsonSerializerOptions)).AsSpan(0, 12));
}
