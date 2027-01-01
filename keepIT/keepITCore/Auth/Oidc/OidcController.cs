using keepITCore.Infrastructure;
using keepITCore.Infrastructure.Security;
using Microsoft.AspNetCore.Authentication;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;
using Microsoft.AspNetCore.RateLimiting;

namespace keepITCore.Auth.Oidc;

/// <summary>
/// Where a single sign-on starts. A page the browser goes to, not a call a client makes, so it is
/// left out of the API contract. The way back is <see cref="OidcAuthentication.CallbackPath"/>.
/// </summary>
[ApiController]
[Route("api/auth/oidc")]
[ApiExplorerSettings(IgnoreApi = true)]
public class OidcController(OidcOptions options, IConfiguration configuration, ILogger<OidcController> logger) : ControllerBase
{
    /// <summary>Sends the browser to the provider; 404 when single sign-on isn't set up.</summary>
    /// <param name="challenge">
    /// Set by the Android app, which opens this page in the browser: the SHA-256 hash, in unpadded
    /// base64url, of a secret it keeps (PKCE's S256). The sign-in then ends at
    /// <see cref="OidcAuthentication.AppLink"/> with a code for <c>POST /api/auth/sso-exchange</c>.
    /// </param>
    /// <param name="app">"dev" from a test build of the app, which has a link of its own to come back by
    /// (<see cref="OidcAuthentication.DevAppLink"/>). One of two fixed links, never an address.</param>
    [HttpGet("login")]
    [AllowAnonymous]
    [EnableRateLimiting(RateLimitPolicies.Auth)]
    public async Task<IActionResult> Login([FromQuery] string? challenge = null, [FromQuery] string? app = null)
    {
        if (!options.Enabled) return NotFound();

        var properties = new AuthenticationProperties();
        if (challenge is not null)
        {
            if (!AppSignInCodes.IsChallenge(challenge))
                return BadRequest(new { error = "The challenge must be a SHA-256 hash in unpadded base64url." });
            properties.Items[OidcAuthentication.AppChallengeKey] = challenge;
            if (app == "dev") properties.Items[OidcAuthentication.DevAppKey] = "1";
        }

        try
        {
            await HttpContext.ChallengeAsync(OidcAuthentication.Scheme, properties);
            return new EmptyResult();
        }
        catch (Exception ex) when (!Response.HasStarted && ex is InvalidOperationException or HttpRequestException or IOException)
        {
            // The first sign-in reads the provider's discovery document, and this is it failing.
            logger.LogError(ex, "Single sign-on can't start: the provider at {Authority} didn't answer.", options.Authority);
            return Redirect(OidcAuthentication.ErrorUrl(
                PublicBaseUrl.Read(configuration)!, OidcErrors.Unavailable, properties));
        }
    }
}
