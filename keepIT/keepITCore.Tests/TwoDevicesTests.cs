using System.Net.Http.Json;
using keepITCore.Notes;
using keepITCore.Notes.Dtos;
using keepITCore.Tests.TestHost;

namespace keepITCore.Tests;

/// <summary>
/// Two people on one checklist and one text, editing at random through the real API, over a connection
/// that loses requests and answers and goes away for a while. Each device does what the Android app
/// does: it lays its unsent edit over what it last fetched, folds later edits into one that hasn't gone
/// out, never touches one that has, and sends that again, as it was, until an answer comes.
/// <para>
/// Whatever happened on the way, once both are back online they show the same, and it is what they did:
/// no row or line that nobody removed is missing, none is there twice, nothing half typed is left over,
/// and nothing that was removed is back. Every row and line belongs to the person who made it where the
/// outcome would otherwise be a matter of taste; anyone may tick, move and delete.
/// </para>
/// </summary>
public sealed class TwoDevicesTests
{
    [Theory]
    [InlineData(1, 40)]
    [InlineData(2, 40)]
    public async Task Nothing_is_lost_doubled_or_brought_back(int seed, int rounds)
    {
        await using var api = new KeepItApiFactory();
        api.Settings["App:RateLimit:PerUserPerMinute"] = "1000000";
        var account = await api.CreateSignedInClientAsync();

        for (var round = 0; round < rounds; round++)
        {
            var random = new Random(seed * 1000 + round);
            var log = new List<string>();
            try
            {
                var list = new Shared();
                string listId = await CreateAsync(account, "Checklist"), textId = await CreateAsync(account, "Text");
                var devices = new[] { "a", "b" }.Select(name => new Device(name, account, listId, textId, random, list, log)).ToArray();
                foreach (var d in devices) await d.FetchAsync();

                for (var step = 0; step < 60; step++)
                {
                    var device = devices[random.Next(2)];
                    if (random.Next(3) > 0) device.Edit();
                    else await device.SyncAsync(unreliable: true);
                }
                foreach (var d in devices) await d.SyncAsync(unreliable: false);
                foreach (var d in devices) await d.FetchAsync();

                Assert.Equal(devices[0].Rows.Select(Show), devices[1].Rows.Select(Show));
                Assert.Equal(devices[0].Text, devices[1].Text);
                Assert.Equal(list.Rows.Order(), devices[0].Rows.Select(r => r.Text).Order());
                Assert.Equal(list.Lines.Order(), devices[0].Text.Split('\n', StringSplitOptions.RemoveEmptyEntries).Order());
            }
            catch (Exception ex)
            {
                throw new Xunit.Sdk.XunitException($"seed {seed}, round {round}: {ex.Message}\n{string.Join('\n', log)}");
            }
        }
    }

    private static string Show(ChecklistItemDto r) => $"{r.Text}{(r.IsChecked ? " [x]" : "")}";

    private static async Task<string> CreateAsync(HttpClient client, string type)
    {
        var response = await client.PostAsJsonAsync("/api/notes", new { type, title = "t" });
        return (await response.Content.ReadFromJsonAsync<NoteDto>(Json))!.Id.ToString();
    }

    private static readonly System.Text.Json.JsonSerializerOptions Json = new(System.Text.Json.JsonSerializerDefaults.Web)
    {
        Converters = { new System.Text.Json.Serialization.JsonStringEnumConverter() },
    };

    /// <summary>What the two did, as it should end up: the texts of every row and line still wanted.</summary>
    private sealed class Shared
    {
        public HashSet<string> Rows { get; } = [];
        public HashSet<string> Lines { get; } = [];
    }

    private sealed class Device(
        string name, HttpClient server, string listId, string textId, Random random, Shared wanted, List<string> log)
    {
        private sealed record Op(Guid Id, bool Sent, List<ChecklistItemDto>? RowsBase, List<ChecklistItemDto>? Rows, string? TextBase, string? Text);

        private readonly List<Op> _queue = [];
        private int _made;

        public List<ChecklistItemDto> Rows { get; private set; } = [];
        public string Text { get; private set; } = "";

        private static List<ChecklistItemDto> Copy(IEnumerable<ChecklistItemDto> rows) => rows
            .Select((r, i) => new ChecklistItemDto { Id = r.Id, Text = r.Text, IsChecked = r.IsChecked, Indent = 0, Order = i }).ToList();

        public void Edit()
        {
            if (random.Next(2) == 0) EditList(); else EditText();
        }

        private void EditList()
        {
            var before = Copy(Rows);
            var rows = Copy(Rows);
            var at = rows.Count == 0 ? -1 : random.Next(rows.Count);
            string what;
            switch (rows.Count == 0 ? 0 : random.Next(6))
            {
                case 0 or 1:
                    var text = $"{name}{++_made}";
                    rows.Insert(random.Next(rows.Count + 1), new ChecklistItemDto { Id = Guid.NewGuid(), Text = text });
                    wanted.Rows.Add(text);
                    what = $"adds {text}";
                    break;
                case 2:
                    rows[at].IsChecked = !rows[at].IsChecked;
                    what = $"ticks {rows[at].Text}";
                    break;
                case 3:
                    var row = rows[at];
                    rows.RemoveAt(at);
                    rows.Insert(random.Next(rows.Count + 1), row);
                    what = $"moves {row.Text}";
                    break;
                case 4 when rows[at].Text.StartsWith(name):
                    // Only its own, and never one the other deletes, so there is one right answer.
                    what = $"renames {rows[at].Text}";
                    wanted.Rows.Remove(rows[at].Text);
                    rows[at].Text += "'";
                    wanted.Rows.Add(rows[at].Text);
                    break;
                case 5 when rows[at].Text.StartsWith(name):
                    what = $"deletes {rows[at].Text}";
                    wanted.Rows.Remove(rows[at].Text);
                    rows.RemoveAt(at);
                    break;
                default:
                    return;
            }
            log.Add($"{name} {what}");
            Rows = rows;
            Enqueue(new Op(Guid.NewGuid(), false, before, Copy(rows), null, null));
        }

        private void EditText()
        {
            var before = Text;
            var lines = Text.Split('\n', StringSplitOptions.RemoveEmptyEntries).ToList();
            var own = lines.Where(l => l.StartsWith(name)).ToList();
            string what;
            if (own.Count == 0 || random.Next(3) == 0)
            {
                var line = $"{name}{++_made}";
                lines.Insert(random.Next(lines.Count + 1), line);
                wanted.Lines.Add(line);
                what = $"writes {line}";
            }
            else
            {
                var old = own[random.Next(own.Count)];
                wanted.Lines.Remove(old);
                if (random.Next(3) == 0)
                {
                    lines.Remove(old);
                    what = $"takes out {old}";
                }
                else
                {
                    // A word corrected rather than continued, so neither spelling holds the other.
                    var corrected = $"{old.Split('~')[0]}~{++_made}";
                    lines[lines.IndexOf(old)] = corrected;
                    wanted.Lines.Add(corrected);
                    what = $"corrects {old} to {corrected}";
                }
            }
            log.Add($"{name} {what}");
            Text = string.Join('\n', lines);
            Enqueue(new Op(Guid.NewGuid(), false, null, null, before, Text));
        }

        /// <summary>As the app's outbox: into the edit still waiting, which keeps what it started from.</summary>
        private void Enqueue(Op op)
        {
            var at = _queue.FindIndex(o => !o.Sent && o.Rows is null == op.Rows is null);
            if (at < 0) _queue.Add(op);
            else _queue[at] = op with { RowsBase = _queue[at].RowsBase, TextBase = _queue[at].TextBase };
        }

        public async Task SyncAsync(bool unreliable)
        {
            while (_queue.Count > 0)
            {
                var op = _queue[0] = _queue[0] with { Sent = true };
                var luck = unreliable ? random.Next(6) : 5;
                if (luck == 0) { log.Add($"{name}: a request is lost"); return; }
                var response = await server.PutAsJsonAsync($"/api/notes/{(op.Rows is null ? textId : listId)}", new
                {
                    type = op.Rows is null ? "Text" : "Checklist",
                    fields = new[] { op.Rows is null ? "Body" : "ChecklistItems" },
                    editId = op.Id,
                    checklistBase = op.RowsBase,
                    checklistItems = op.Rows,
                    bodyBase = op.TextBase,
                    body = op.Text,
                });
                Assert.True(response.IsSuccessStatusCode, await response.Content.ReadAsStringAsync());
                if (luck == 1) { log.Add($"{name}: an answer is lost"); return; }
                log.Add($"{name}: an edit arrives");
                _queue.RemoveAt(0);
                // Typing goes on while the request is under way.
                if (unreliable && random.Next(3) == 0) Edit();
            }
            await FetchAsync();
        }

        public async Task FetchAsync()
        {
            Assert.Empty(_queue);
            Rows = Copy((await server.GetFromJsonAsync<NoteDto>($"/api/notes/{listId}", Json))!.ChecklistItems.OrderBy(i => i.Order));
            Text = (await server.GetFromJsonAsync<NoteDto>($"/api/notes/{textId}", Json))!.Body ?? "";
            log.Add($"{name} has {string.Join(' ', Rows.Select(r => r.Text))} | {Text.Replace('\n', ' ')}");
        }
    }
}
