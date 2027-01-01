using keepITCore.Infrastructure;

namespace keepITCore.Auth.Oidc;

/// <summary>
/// Single sign-on through an OpenID Connect provider (Authelia, Authentik, Keycloak, …), from the
/// <c>Auth:Oidc</c> section. Off until <see cref="Authority"/> is set.
/// </summary>
public class OidcOptions
{
    public const string SectionName = "Auth:Oidc";

    /// <summary><c>Auth:PasswordLogin</c>: false leaves single sign-on as the only way in.</summary>
    public const string PasswordLoginKey = "Auth:PasswordLogin";

    /// <summary>The provider's issuer address, e.g. <c>https://auth.example.com</c>.</summary>
    public string Authority { get; set; } = "";

    public string ClientId { get; set; } = "";

    public string ClientSecret { get; set; } = "";

    /// <summary>What the sign-in button calls the provider: "Sign in with {Name}".</summary>
    public string Name { get; set; } = "SSO";

    /// <summary>
    /// Whether someone the provider lets in, and keepIT hasn't seen before, gets an account. Apart
    /// from <c>App:AllowRegistration</c>, which is about the sign-up form: closing that and leaving
    /// this on is the usual setup, with the provider deciding who may use keepIT.
    /// </summary>
    public bool AllowSignUp { get; set; } = true;

    public bool Enabled => Authority.Length > 0;

    /// <summary>
    /// Reads the settings and refuses a half-done configuration at startup, like a bad
    /// <c>Jwt:Key</c>: found later it would be a sign-in page nobody can get past.
    /// </summary>
    public static OidcOptions Read(IConfiguration configuration)
    {
        var options = configuration.GetSection(SectionName).Get<OidcOptions>() ?? new OidcOptions();

        if (!options.Enabled)
        {
            if (options.ClientId.Length > 0 || options.ClientSecret.Length > 0)
                throw new InvalidOperationException("Auth:Oidc:ClientId or ClientSecret is set without Auth:Oidc:Authority.");
            if (!PasswordLoginAllowed(configuration))
                throw new InvalidOperationException(
                    $"{PasswordLoginKey} is false and Auth:Oidc is not configured, so nobody could sign in.");
            return options;
        }

        if (options.ClientId.Length == 0 || options.ClientSecret.Length == 0)
            throw new InvalidOperationException("Auth:Oidc:Authority is set, but not Auth:Oidc:ClientId and ClientSecret.");
        if (!Uri.TryCreate(options.Authority, UriKind.Absolute, out var authority) || authority.Scheme != Uri.UriSchemeHttps)
            throw new InvalidOperationException($"Auth:Oidc:Authority must be an https address, but got \"{options.Authority}\".");
        if (PublicBaseUrl.Read(configuration) is null)
            throw new InvalidOperationException(
                $"Auth:Oidc needs {PublicBaseUrl.ConfigKey}: the provider sends the browser back to an address under it.");
        return options;
    }

    public static bool PasswordLoginAllowed(IConfiguration configuration) =>
        configuration.GetValue<bool?>(PasswordLoginKey) ?? true;
}
