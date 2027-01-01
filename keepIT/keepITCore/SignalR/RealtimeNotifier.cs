using Microsoft.AspNetCore.SignalR;

namespace keepITCore.SignalR
{
    /// <summary>The resource names carried by <see cref="IRealTimeHub.Changed"/>. Must match the
    /// strings the web client maps to its TanStack Query keys.</summary>
    public static class RealtimeResources
    {
        public const string Notes = "notes";
        public const string Lists = "lists";
        public const string Notification = "notification";
        public const string Settings = "settings";

        /// <summary>The signed-in user's own account (display name): clients refetch <c>/api/auth/me</c>.
        /// A client ignores any name it doesn't know, so a new one never breaks an older app.</summary>
        public const string Account = "account";
    }

    /// <summary>
    /// Pushes "your data changed" signals to a user's connected devices. Controllers depend on this
    /// thin abstraction instead of <see cref="IHubContext{THub, T}"/> directly, keeping SignalR types
    /// out of the controllers and the fan-out logic in one place.
    /// </summary>
    public interface IRealtimeNotifier
    {
        /// <summary>Notifies all of <paramref name="userId"/>'s devices that the given resources changed.</summary>
        /// <param name="userId">The owning user whose devices should refetch.</param>
        /// <param name="resources">The affected resource names (see <see cref="RealtimeResources"/>).</param>
        Task NotifyAsync(Guid userId, params string[] resources);

        /// <summary>
        /// Notifies all of <paramref name="userId"/>'s devices that these notes changed, or went. Use it
        /// wherever the notes are known: after <see cref="NotifyAsync"/> with
        /// <see cref="RealtimeResources.Notes"/> a device has to compare every note it has.
        /// </summary>
        /// <param name="userId">The user whose devices should refetch.</param>
        /// <param name="noteIds">The notes; they may be gone, or no longer the user's.</param>
        /// <param name="alsoChanged">Other resources that changed with them.</param>
        Task NotifyNotesAsync(Guid userId, IReadOnlyCollection<Guid> noteIds, params string[] alsoChanged);
    }

    /// <inheritdoc cref="IRealtimeNotifier"/>
    public sealed class RealtimeNotifier(IHubContext<RealTimeHub, IRealTimeHub> hub) : IRealtimeNotifier
    {
        // Clients.User routes by our SubUserIdProvider (the JWT "sub"). This reaches every device the
        // user has open, including the one that made the change: it covers the echo with the fetch that
        // follows its own write.
        public async Task NotifyAsync(Guid userId, params string[] resources)
        {
            var devices = hub.Clients.User(userId.ToString());
            if (resources.Contains(RealtimeResources.Notes)) await devices.NotesChanged([]);
            await devices.Changed(resources);
        }

        public async Task NotifyNotesAsync(Guid userId, IReadOnlyCollection<Guid> noteIds, params string[] alsoChanged)
        {
            var devices = hub.Clients.User(userId.ToString());
            await devices.NotesChanged(noteIds.ToList());
            await devices.Changed([RealtimeResources.Notes, .. alsoChanged]);
        }
    }
}
