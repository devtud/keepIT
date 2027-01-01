using System.Net;
using System.Net.Http.Headers;
using System.Net.Http.Json;
using System.Text.Json;
using keepITCore.SignalR;
using keepITCore.Tests.TestHost;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.DependencyInjection.Extensions;

namespace keepITCore.Tests;

/// <summary>
/// <c>POST /api/sync</c>: a device gets what changed and nothing else, whether it asks for the notes an
/// announcement named or compares all it has.
/// </summary>
public sealed class SyncTests
{
    private readonly CapturingRealtimeNotifier _announced = new();

    private KeepItApiFactory Host() => new()
    {
        ServiceOverrides = services => services.Replace(ServiceDescriptor.Singleton<IRealtimeNotifier>(_announced)),
    };

    /// <summary>A device: the notes as the server last sent them, by id, with their tags.</summary>
    private sealed class Device(HttpClient client)
    {
        public Dictionary<string, (string Tag, string Note)> Notes { get; } = [];
        public string Lists { get; private set; } = "";
        public JsonElement Last { get; private set; }

        public Task CompareAsync() => AskAsync(new { have = Notes.ToDictionary(n => n.Key, n => n.Value.Tag) });

        public Task FetchAsync(IEnumerable<Guid> only) => AskAsync(new { only });

        private async Task AskAsync(object question)
        {
            var response = await client.PostAsJsonAsync("/api/sync", question);
            Assert.True(response.IsSuccessStatusCode, await response.Content.ReadAsStringAsync());
            Last = await response.Content.ReadFromJsonAsync<JsonElement>();
            foreach (var n in Last.GetProperty("notes").EnumerateArray())
                Notes[n.GetProperty("note").GetProperty("id").GetString()!] = (n.GetProperty("tag").GetString()!, n.GetProperty("note").GetRawText());
            foreach (var id in Last.GetProperty("gone").EnumerateArray()) Notes.Remove(id.GetString()!);
            Lists = Last.GetProperty("lists").GetRawText();
        }

        /// <summary>How many notes the last answer held, and how many it said are gone.</summary>
        public (int Notes, int Gone) Got => (Last.GetProperty("notes").GetArrayLength(), Last.GetProperty("gone").GetArrayLength());
    }

    private static async Task<JsonElement> Json(HttpResponseMessage response)
    {
        Assert.True(response.IsSuccessStatusCode, $"{response.StatusCode}: {await response.Content.ReadAsStringAsync()}");
        return response.StatusCode == HttpStatusCode.NoContent ? default : await response.Content.ReadFromJsonAsync<JsonElement>();
    }

    private static async Task<string> CreateAsync(HttpClient client, string title) =>
        (await Json(await client.PostAsJsonAsync("/api/notes", new { type = "Text", title, body = "text" }))).GetProperty("id").GetString()!;

    [Fact]
    public async Task A_device_gets_everything_once_and_then_only_what_changed()
    {
        await using var api = Host();
        var client = await api.CreateSignedInClientAsync();
        string a = await CreateAsync(client, "a"), b = await CreateAsync(client, "b"), c = await CreateAsync(client, "c");
        await Json(await client.PatchAsJsonAsync($"/api/notes/{b}/state", new { isArchived = true }));
        await Json(await client.PatchAsJsonAsync($"/api/notes/{c}/state", new { isTrashed = true }));
        var device = new Device(client);

        await device.CompareAsync();
        Assert.Equal((3, 0), device.Got); // archive and trash included
        await device.CompareAsync();
        Assert.Equal((0, 0), device.Got);

        await Json(await client.PatchAsJsonAsync($"/api/notes/{a}/state", new { isPinned = true }));
        await Json(await client.DeleteAsync($"/api/notes/{c}"));
        await device.CompareAsync();
        Assert.Equal((1, 1), device.Got);
        Assert.Equal(new[] { a, b }.Order(), device.Notes.Keys.Order());
    }

    [Fact]
    public async Task Asking_for_some_notes_answers_for_just_those()
    {
        await using var api = Host();
        var client = await api.CreateSignedInClientAsync();
        var stranger = await api.CreateSignedInClientAsync();
        var mine = Guid.Parse(await CreateAsync(client, "mine"));
        await CreateAsync(client, "other");
        var theirs = Guid.Parse(await CreateAsync(stranger, "theirs"));
        var device = new Device(client);

        await device.FetchAsync([mine, theirs, mine]);

        Assert.Equal((1, 1), device.Got);
        Assert.Equal(theirs.ToString(), device.Last.GetProperty("gone")[0].GetString());
    }

    [Fact]
    public async Task It_answers_one_question_at_a_time_and_only_to_someone_signed_in()
    {
        await using var api = Host();
        var client = await api.CreateSignedInClientAsync();

        Assert.Equal(HttpStatusCode.BadRequest, (await client.PostAsJsonAsync("/api/sync", new { })).StatusCode);
        Assert.Equal(HttpStatusCode.BadRequest,
            (await client.PostAsJsonAsync("/api/sync", new { have = new { }, only = Array.Empty<Guid>() })).StatusCode);
        Assert.Equal(HttpStatusCode.Unauthorized, (await api.CreateClient().PostAsJsonAsync("/api/sync", new { have = new { } })).StatusCode);
    }

    /// <summary>
    /// Every way a note can change, followed by announcements alone. A change that isn't announced, or is
    /// announced for the wrong note, leaves a device showing something old until it happens to compare.
    /// </summary>
    [Fact]
    public async Task Following_the_announcements_misses_nothing()
    {
        await using var api = Host();
        string annEmail = $"ann-{Guid.NewGuid():N}@example.com", benEmail = $"ben-{Guid.NewGuid():N}@example.com";
        HttpClient ann = await api.CreateSignedInClientAsync(annEmail), ben = await api.CreateSignedInClientAsync(benEmail);
        async Task<Guid> IdOf(HttpClient client) => (await client.GetFromJsonAsync<JsonElement>("/api/auth/me")).GetProperty("id").GetGuid();
        var people = new[] { (Id: await IdOf(ann), Client: ann), (Id: await IdOf(ben), Client: ben) }
            .Select(p => (p.Id, p.Client, Device: new Device(p.Client))).ToArray();
        string note = await CreateAsync(ann, "shared"), other = await CreateAsync(ann, "other"), third = await CreateAsync(ann, "third");
        await CreateAsync(ben, "ben's own");
        foreach (var p in people) await p.Device.CompareAsync();
        _announced.Pushes.Clear();

        async Task After(string what, Func<Task> change)
        {
            await change();
            var pushes = _announced.Pushes.ToArray();
            _announced.Pushes.Clear();
            foreach (var (id, client, device) in people)
            {
                var mine = pushes.Where(p => p.UserId == id).ToArray();
                if (mine.Any(p => p.Resources.Contains(RealtimeResources.Notes) && p.NoteIds is null)) await device.CompareAsync();
                else if (mine.Any(p => p.Resources.Contains(RealtimeResources.Notes) || p.Resources.Contains(RealtimeResources.Lists)))
                    await device.FetchAsync(mine.SelectMany(p => p.NoteIds ?? []).Distinct());

                var fresh = new Device(client);
                await fresh.CompareAsync();
                Assert.True(fresh.Notes.OrderBy(n => n.Key).SequenceEqual(device.Notes.OrderBy(n => n.Key)), $"after {what}, notes differ");
                Assert.True(fresh.Lists == device.Lists, $"after {what}, lists differ");
            }
        }

        async Task<Guid> Invite() => (await ben.GetFromJsonAsync<JsonElement>("/api/notifications")).EnumerateArray()
            .First(n => n.TryGetProperty("sharedNoteId", out var id) && id.GetString() == note).GetProperty("id").GetGuid();
        async Task Share()
        {
            await Json(await ann.PostAsJsonAsync($"/api/notes/{note}/shares", new { email = benEmail, role = "Viewer" }));
            await Json(await ben.PostAsJsonAsync($"/api/notifications/{await Invite()}/respond", new { accept = true }));
        }

        await After("sharing", Share);
        await After("a role change", async () => await Json(await ann.PatchAsJsonAsync($"/api/notes/{note}/shares/{people[1].Id}", new { role = "Editor" })));
        await After("a collaborator's edit", async () => await Json(await ben.PutAsJsonAsync($"/api/notes/{note}", new { type = "Text", title = "new", fields = new[] { "Title" } })));
        await After("a pin", async () => await Json(await ann.PatchAsJsonAsync($"/api/notes/{note}/state", new { isPinned = true })));
        string list = "";
        await After("a new list", async () => list = (await Json(await ann.PostAsJsonAsync("/api/lists", new { name = "l" }))).GetProperty("id").GetString()!);
        await After("filing", async () => await Json(await ann.PutAsJsonAsync($"/api/notes/{note}/lists", new { listIds = new[] { list } })));
        await After("archiving a filed note", async () => await Json(await ann.PatchAsJsonAsync($"/api/notes/{note}/state", new { isArchived = true })));
        await After("deleting the list", async () => await Json(await ann.DeleteAsync($"/api/lists/{list}")));
        await After("a reminder", async () => await Json(await ben.PutAsJsonAsync($"/api/notes/{note}/reminder", new { remindAtUtc = DateTime.UtcNow.AddDays(1), recurrence = "None" })));
        await After("clearing it", async () => await Json(await ben.DeleteAsync($"/api/notes/{note}/reminder")));
        await After("custom order", async () =>
        {
            var settings = (await ann.GetFromJsonAsync<Dictionary<string, object>>("/api/settings"))!;
            settings["noteOrder"] = "custom";
            await Json(await ann.PutAsJsonAsync("/api/settings", settings));
        });
        await After("a move", async () => await Json(await ann.PutAsJsonAsync($"/api/notes/{other}/position", new { afterNoteId = third })));
        string media = "";
        await After("a photo", async () => media = (await Json(await ben.PostAsync($"/api/notes/{note}/media", Photo()))).GetProperty("id").GetString()!);
        await After("removing it", async () => await Json(await ann.DeleteAsync($"/api/notes/{note}/media/{media}")));
        await After("a new profile picture", async () => await Json(await ann.PostAsync("/api/settings/uploadProfileImage", Photo())));
        await After("publishing", async () => await Json(await ann.PutAsJsonAsync($"/api/notes/{note}/public-link", new { })));
        await After("unpublishing", async () => await Json(await ann.DeleteAsync($"/api/notes/{note}/public-link")));
        await After("leaving", async () => await Json(await ben.DeleteAsync($"/api/notes/{note}/shares/{people[1].Id}")));
        await After("sharing again", Share);
        await After("emptying the trash", async () =>
        {
            await Json(await ben.PatchAsJsonAsync($"/api/notes/{note}/state", new { isTrashed = true }));
            await Json(await ben.PostAsJsonAsync("/api/notes/trash/empty", new { noteIds = new[] { note } }));
        });
        await After("sharing once more", Share);
        await After("deleting", async () => await Json(await ann.DeleteAsync($"/api/notes/{note}")));
    }

    private static MultipartFormDataContent Photo()
    {
        var file = new ByteArrayContent(TestImages.Png(20, 10));
        file.Headers.ContentType = new MediaTypeHeaderValue("image/png");
        return new MultipartFormDataContent { { file, "file", "p.png" } };
    }
}
