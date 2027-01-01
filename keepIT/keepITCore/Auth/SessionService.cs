using keepITCore.Data;
using Microsoft.Extensions.Options;

namespace keepITCore.Auth;

/// <summary>
/// Starts a signed-in session: the persisted refresh token and the httpOnly cookie that carries it.
/// Shared by every way of signing in (password in <see cref="AuthController"/>, single sign-on in
/// <see cref="Oidc.OidcAuthentication"/>), so they all leave the client in the same state.
/// </summary>
public class SessionService(AppDbContext db, ITokenService tokens, IOptions<RefreshCookieOptions> options)
{
    private readonly RefreshCookieOptions _cookie = options.Value;

    /// <summary>Issues a new refresh token for the user and sets it as the response's refresh cookie.</summary>
    public async Task StartAsync(HttpContext http, ApplicationUser user)
    {
        var (raw, hash, expires) = tokens.CreateRefreshToken();
        db.RefreshTokens.Add(new RefreshToken
        {
            Id = Guid.NewGuid(),
            UserId = user.Id,
            TokenHash = hash,
            ExpiresAtUtc = expires,
        });
        await db.SaveChangesAsync();
        SetCookie(http, raw, expires);
    }

    /// <summary>Writes the refresh token to the httpOnly cookie.</summary>
    /// <param name="http">The request being answered.</param>
    /// <param name="rawToken">The opaque refresh token value to store in the cookie.</param>
    /// <param name="expiresAtUtc">The cookie's expiry, matching the refresh token's lifetime.</param>
    public void SetCookie(HttpContext http, string rawToken, DateTime expiresAtUtc)
    {
        var cookie = Cookie(http);
        cookie.Expires = expiresAtUtc;
        http.Response.Cookies.Append(_cookie.Name, rawToken, cookie);
    }

    /// <summary>Deletes the refresh cookie, using matching options so the browser actually removes it.</summary>
    public void ClearCookie(HttpContext http) => http.Response.Cookies.Delete(_cookie.Name, Cookie(http));

    /// <summary>
    /// The cookie's attributes. It is Secure always for a request that came over HTTPS (directly, or
    /// per the TLS proxy's <c>X-Forwarded-Proto</c>), and for plain http too when
    /// <see cref="RefreshCookieOptions.Secure"/> is set. An instance used over http on a LAN keeps
    /// working, and the same instance behind a TLS proxy protects its cookie without anyone
    /// remembering to change the setting; no browser needs a non-Secure cookie over HTTPS.
    /// </summary>
    private CookieOptions Cookie(HttpContext http) => new()
    {
        HttpOnly = true,
        Secure = _cookie.Secure || http.Request.IsHttps,
        SameSite = SameSiteMode.Strict,
        Path = _cookie.Path,
    };
}
