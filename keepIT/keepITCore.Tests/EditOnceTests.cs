using System.Net.Http.Json;
using System.Text.Json;
using keepITCore.Data;
using keepITCore.Tests.TestHost;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.DependencyInjection;

namespace keepITCore.Tests;

/// <summary>An edit sent twice, its first answer lost, is written once (<c>UpdateNoteDto.EditId</c>).</summary>
public sealed class EditOnceTests
{
    [Fact]
    public async Task A_resent_edit_brings_nothing_back()
    {
        await using var api = new KeepItApiFactory();
        var client = await api.CreateSignedInClientAsync();
        var note = await Json(await client.PostAsJsonAsync("/api/notes",
            new { type = "Checklist", checklistItems = new[] { new { text = "milk" } } }));
        var id = note.GetProperty("id").GetGuid();
        var rows = note.GetProperty("checklistItems");
        var jam = new { id = Guid.NewGuid(), text = "jam" };
        var edit = new
        {
            type = "Checklist", fields = new[] { "ChecklistItems" }, editId = Guid.NewGuid(),
            checklistBase = rows, checklistItems = new object[] { rows[0], jam },
        };
        Task<HttpResponseMessage> Send(object body) => client.PutAsJsonAsync($"/api/notes/{id}", body);

        var withJam = (await Json(await Send(edit))).GetProperty("checklistItems");
        Assert.Equal(2, withJam.GetArrayLength());
        // Someone takes the jam off again; then the first save arrives once more.
        await Json(await Send(new { type = "Checklist", fields = new[] { "ChecklistItems" }, checklistBase = withJam, checklistItems = rows }));
        var after = await Json(await Send(edit));

        Assert.Equal("milk", Assert.Single(after.GetProperty("checklistItems").EnumerateArray()).GetProperty("text").GetString());
    }

    [Fact]
    public async Task An_edit_is_remembered_for_its_note_only_and_not_for_ever()
    {
        await using var api = new KeepItApiFactory();
        var client = await api.CreateSignedInClientAsync();
        var editId = Guid.NewGuid();
        async Task<Guid> Create() =>
            (await Json(await client.PostAsJsonAsync("/api/notes", new { type = "Text", body = "a" }))).GetProperty("id").GetGuid();
        async Task<string?> Save(Guid id, string body, Guid edit) => (await Json(await client.PutAsJsonAsync($"/api/notes/{id}",
            new { type = "Text", body, fields = new[] { "Body" }, editId = edit }))).GetProperty("body").GetString();
        Guid one = await Create(), other = await Create();

        Assert.Equal("b", await Save(one, "b", editId));
        Assert.Equal("b", await Save(other, "b", editId));

        using var scope = api.Services.CreateScope();
        var db = scope.ServiceProvider.GetRequiredService<AppDbContext>();
        await db.AppliedEdits.Where(e => e.NoteId == one)
            .ExecuteUpdateAsync(s => s.SetProperty(e => e.AppliedAtUtc, DateTime.UtcNow.AddDays(-61)));
        await Save(one, "c", Guid.NewGuid());
        Assert.Equal(1, await db.AppliedEdits.CountAsync(e => e.NoteId == one));

        (await client.DeleteAsync($"/api/notes/{one}")).EnsureSuccessStatusCode();
        Assert.False(await db.AppliedEdits.AnyAsync(e => e.NoteId == one));
    }

    private static async Task<JsonElement> Json(HttpResponseMessage response)
    {
        response.EnsureSuccessStatusCode();
        return await response.Content.ReadFromJsonAsync<JsonElement>();
    }
}
