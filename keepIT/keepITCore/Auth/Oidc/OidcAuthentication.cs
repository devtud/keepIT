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

    /// <summary>The link that takes a sign-in back into the Android app, with a <c>code</c> or an <c>error</c>.</summary>
    public const string AppLink = "keepit://sso";

    /// <summary>
    /// The same for a test build of the app. It is installed beside the released one, and with one
    /// link between them the phone could open either.
    /// </summary>
    public const string DevAppLink = "keepit-dev://sso";

    /// <summary>
    /// Where the app's challenge travels while the user is at the provider: in the protocol's own
    /// state, encrypted. Present means the sign-in was started by the app.
    /// </summary>
    public const string AppChallengeKey = "app_challenge";

    /// <summary>Travels the same way, and says that a test build started the sign-in.</summary>
    public const string DevAppKey = "app_dev";

    public static IServiceCollection AddOidcSignIn(this IServiceCollection services, IConfiguration configuration)
    {
        var settings = OidcOptions.Read(configuration);
        services.AddSingleton(settings);
        if (!settings.Enabled) return services;

        var baseUrl = PublicBaseUrl.Read(configuration)!;
        services.AddScoped<OidcAccountService>();
        services.AddSingleton(TimeProvider.System);
        services.AddSingleton<AppSignInCodes>();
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
                    context.Response.Redirect(ErrorUrl(baseUrl, OidcErrors.Denied, context.Properties));
                    context.HandleResponse();
                    return Task.CompletedTask;
                },
                OnRemoteFailure = context =>
                {
                    Log(context.HttpContext).LogWarning(context.Failure, "Single sign-on failed at the callback.");
                    context.Response.Redirect(ErrorUrl(baseUrl, OidcErrors.Failed, context.Properties));
                    context.HandleResponse();
                    return Task.CompletedTask;
                },
                OnTicketReceived = async context =>
                {
                    var services = context.HttpContext.RequestServices;
                    var (user, error) = await services.GetRequiredService<OidcAccountService>()
                        .FindOrCreateAsync(context.Principal!);

                    string next;
                    if (user is null)
                    {
                        next = ErrorUrl(baseUrl, error!, context.Properties);
                    }
                    else if (AppChallenge(context.Properties) is { } challenge)
                    {
                        // The browser only carries the code: it is not signed in itself.
                        next = $"{AppLinkFor(context.Properties)}?code={services.GetRequiredService<AppSignInCodes>().Issue(user.Id, challenge)}";
                    }
                    else
                    {
                        await services.GetRequiredService<SessionService>().StartAsync(context.HttpContext, user);
                        next = baseUrl + "/";
                    }

                    context.Response.Redirect(next);
                    context.HandleResponse(); // there is no cookie scheme to sign in to
                },
            };
        });
        return services;
    }

    /// <summary>Where a failed sign-in ends: in the app if that is where it began, else on the web's sign-in page.</summary>
    public static string ErrorUrl(string baseUrl, string code, AuthenticationProperties? properties) =>
        AppChallenge(properties) is null ? $"{baseUrl}/login?sso={code}" : $"{AppLinkFor(properties)}?error={code}";

    private static string AppLinkFor(AuthenticationProperties? properties) =>
        properties?.Items.ContainsKey(DevAppKey) == true ? DevAppLink : AppLink;

    private static string? AppChallenge(AuthenticationProperties? properties) =>
        properties is not null && properties.Items.TryGetValue(AppChallengeKey, out var challenge) ? challenge : null;

    private static ILogger Log(HttpContext http) =>
        http.RequestServices.GetRequiredService<ILoggerFactory>().CreateLogger(typeof(OidcAuthentication));
}
