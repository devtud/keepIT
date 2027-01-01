using keepITCore.Auth.Oidc;
using keepITCore.Infrastructure;
using keepITCore.Meta.Dtos;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Mvc;

namespace keepITCore.Meta;

/// <summary>
/// Public instance metadata. Anonymous by design: the version is not a secret on a self-hosted
/// notes app, and the sign-in screens (web and Android) want to show it before any session exists.
/// </summary>
[ApiController]
[Route("api/meta")]
public class MetaController(IConfiguration configuration, OidcOptions oidc) : ControllerBase
{
    /// <summary>Returns the server's version and the ways to sign in to it.</summary>
    /// <returns>200 with the instance metadata.</returns>
    [HttpGet]
    [AllowAnonymous]
    public ActionResult<MetaDto> Get()
    {
        var passwordLogin = OidcOptions.PasswordLoginAllowed(configuration);
        return Ok(new MetaDto
        {
            Version = AppVersion.Current,
            PasswordLogin = passwordLogin,
            Registration = passwordLogin && (configuration.GetValue<bool?>("App:AllowRegistration") ?? true),
            SsoName = oidc.Enabled ? oidc.Name : null,
        });
    }
}
