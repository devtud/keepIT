using System.Collections.Concurrent;
using keepITCore.SignalR;

namespace keepITCore.Tests.TestHost;

/// <summary>
/// Stands in for the API's realtime notifier and keeps every push instead of sending it, so a test
/// can see which devices a change would reach and with which resource names.
/// </summary>
public sealed class CapturingRealtimeNotifier : IRealtimeNotifier
{
    /// <summary>
    /// One push: the user whose devices it reaches, what changed, and which notes when it says so.
    /// </summary>
    public sealed record Push(Guid UserId, string[] Resources, Guid[]? NoteIds = null);

    public ConcurrentQueue<Push> Pushes { get; } = new();

    public Task NotifyAsync(Guid userId, params string[] resources)
    {
        Pushes.Enqueue(new Push(userId, resources));
        return Task.CompletedTask;
    }

    public Task NotifyNotesAsync(Guid userId, IReadOnlyCollection<Guid> noteIds, params string[] alsoChanged)
    {
        Pushes.Enqueue(new Push(userId, [RealtimeResources.Notes, .. alsoChanged], noteIds.ToArray()));
        return Task.CompletedTask;
    }
}
