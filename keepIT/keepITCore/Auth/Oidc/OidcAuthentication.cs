using keepITCore.Infrastructure;
using Microsoft.AspNetCore.Authentication;
using Microsoft.AspNetCore.Authentication.OpenIdConnect;
using Microsoft.IdentityModel.Protocols.OpenIdConnect;

namespace keepITCore.Auth.Oidc;

/// <summary>
/// Registers single sign-on: ASP.NET Core's OpenID Connect handler (authorization code + PKCE, with
/// state, nonce and ID token checks), which also answers <see cref="CallbackPath"/>. It ends in the
/// session a password sign-in gives: the refresh cookie is set and the browser sent to the app,
/// which trades it for an access token as on any page load. The provider's own tokens are dropped.
/// </summary>
public static class OidcAuthentication
{
    public const string Scheme = "oidc";

    /// <summary>The redirect URI to register with the provider, under <c>App:PublicBaseUrl</c>.</summary>
    public const string CallbackPath = "/api/auth/oidc/callback";

    public static IServiceCollection AddOidcSignIn(this IServiceCollection services, IConfiguration configuration)
    {
        var settings = OidcOptions.Read(configuration);
        services.AddSingleton(settings);
        if (!settings.Enabled) return services;

        var baseUrl = PublicBaseUrl.Read(configuration)!;
        services.AddScoped<OidcAccountService>();
        services.AddAuthentication().AddOpenIdConnect(Scheme, options =>
        {
            options.Authority = settings.Authority;
            options.ClientId = settings.ClientId;
            options.ClientSecret = settings.ClientSecret;
            options.CallbackPath = CallbackPath;
            // keepIT doesn't take part in the provider's sign-out.
            options.SignedOutCallbackPath = default;
            options.RemoteSignOutPath = default;

            options.ResponseType = OpenIdConnectResponseType.Code;
            // Back by a plain link, not a cross-site form post: the flow's cookies can then be Lax.
            options.ResponseMode = OpenIdConnectResponseMode.Query;
            options.CorrelationCookie.SameSite = SameSiteMode.Lax;
            options.NonceCookie.SameSite = SameSiteMode.Lax;
            options.DisableTelemetry = true;

            options.Scope.Clear();
            options.Scope.Add("openid");
            options.Scope.Add("profile");
            options.Scope.Add("email");
            // Some providers (Authelia since 4.39) leave the email out of the ID token.
            options.GetClaimsFromUserInfoEndpoint = true;
            options.MapInboundClaims = false;
            options.ClaimActions.Remove("iss"); // dropped by default, and half of what names an account
            options.ClaimActions.MapUniqueJsonKey("email_verified", "email_verified");

            options.Events = new OpenIdConnectEvents
            {
                OnRedirectToIdentityProvider = context =>
                {
                    // The configured address, never the request's Host.
                    context.ProtocolMessage.RedirectUri = baseUrl + CallbackPath;
                    return Task.CompletedTask;
                },
                OnAccessDenied = context =>
                {
                    context.Response.Redirect(ErrorUrl(baseUrl, OidcErrors.Denied));
                    context.HandleResponse();
                    return Task.CompletedTask;
                },
                OnRemoteFailure = context =>
                {
                    Log(context.HttpContext).LogWarning(context.Failure, "Single sign-on failed at the callback.");
                    context.Response.Redirect(ErrorUrl(baseUrl, OidcErrors.Failed));
                    context.HandleResponse();
                    return Task.CompletedTask;
                },
                OnTicketReceived = async context =>
                {
                    var services = context.HttpContext.RequestServices;
                    var (user, error) = await services.GetRequiredService<OidcAccountService>()
                        .FindOrCreateAsync(context.Principal!);
                    if (user is not null)
                        await services.GetRequiredService<SessionService>().StartAsync(context.HttpContext, user);

                    context.Response.Redirect(user is null ? ErrorUrl(baseUrl, error!) : baseUrl + "/");
                    context.HandleResponse(); // there is no cookie scheme to sign in to
                },
            };
        });
        return services;
    }

    public static string ErrorUrl(string baseUrl, string code) => $"{baseUrl}/login?sso={code}";

    private static ILogger Log(HttpContext http) =>
        http.RequestServices.GetRequiredService<ILoggerFactory>().CreateLogger(typeof(OidcAuthentication));
}
