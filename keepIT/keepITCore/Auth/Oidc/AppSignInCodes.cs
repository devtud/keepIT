using System.Collections.Concurrent;
using System.Security.Cryptography;
using System.Text;
using Microsoft.AspNetCore.WebUtilities;

namespace keepITCore.Auth.Oidc;

/// <summary>
/// The one-time codes that carry a single sign-on from the browser to the Android app. The sign-in
/// ends in the browser, and the only way from there into an app is a link, which any app on the phone
/// can claim. So the link holds no session, only a code that is good for a minute, for one try, and
/// only together with the secret (PKCE's code verifier) whose hash the app sent when it started.
/// <para>
/// Kept in memory: there is one API process, and a restart within that minute costs one more tap.
/// </para>
/// </summary>
public class AppSignInCodes(TimeProvider time)
{
    public static readonly TimeSpan Lifetime = TimeSpan.FromMinutes(1);

    private sealed record Entry(Guid UserId, string Challenge, DateTimeOffset Expires);

    private readonly ConcurrentDictionary<string, Entry> _codes = new();

    /// <summary>Whether this is what S256 makes of a verifier: a SHA-256 hash in unpadded base64url.</summary>
    public static bool IsChallenge(string? value) =>
        value is { Length: 43 } && value.All(c => char.IsAsciiLetterOrDigit(c) || c is '-' or '_');

    /// <summary>A code for the user, for whoever holds the verifier behind <paramref name="challenge"/>.</summary>
    public string Issue(Guid userId, string challenge)
    {
        var now = time.GetUtcNow();
        foreach (var (old, entry) in _codes)
            if (entry.Expires <= now) _codes.TryRemove(old, out _);

        var code = WebEncoders.Base64UrlEncode(RandomNumberGenerator.GetBytes(32));
        _codes[code] = new Entry(userId, challenge, now + Lifetime);
        return code;
    }

    /// <summary>The user the code is for, or null. Spends the code either way: a wrong verifier gets no second try.</summary>
    public Guid? Redeem(string code, string verifier)
    {
        if (!_codes.TryRemove(code, out var entry) || entry.Expires <= time.GetUtcNow()) return null;

        var challenge = WebEncoders.Base64UrlEncode(SHA256.HashData(Encoding.ASCII.GetBytes(verifier)));
        return CryptographicOperations.FixedTimeEquals(
            Encoding.ASCII.GetBytes(challenge), Encoding.ASCII.GetBytes(entry.Challenge)) ? entry.UserId : null;
    }
}
