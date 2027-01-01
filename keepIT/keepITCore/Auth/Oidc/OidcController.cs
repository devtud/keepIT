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
    [HttpGet("login")]
    [AllowAnonymous]
    [EnableRateLimiting(RateLimitPolicies.Auth)]
    public async Task<IActionResult> Login()
    {
        if (!options.Enabled) return NotFound();
        try
        {
            await HttpContext.ChallengeAsync(OidcAuthentication.Scheme);
            return new EmptyResult();
        }
        catch (Exception ex) when (!Response.HasStarted && ex is InvalidOperationException or HttpRequestException or IOException)
        {
            // The first sign-in reads the provider's discovery document, and this is it failing.
            logger.LogError(ex, "Single sign-on can't start: the provider at {Authority} didn't answer.", options.Authority);
            return Redirect(OidcAuthentication.ErrorUrl(PublicBaseUrl.Read(configuration)!, OidcErrors.Unavailable));
        }
    }
}
