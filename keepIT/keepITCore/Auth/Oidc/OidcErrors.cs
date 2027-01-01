namespace keepITCore.Auth.Oidc;

/// <summary>
/// Why a single sign-on didn't work, as <c>/login?sso=code</c>. The web's sign-in page has the
/// sentence for each (<c>web/src/auth/ssoError.ts</c>), so a code is part of the contract with it.
/// </summary>
public static class OidcErrors
{
    /// <summary>Anything without a better answer; the log says what it was.</summary>
    public const string Failed = "failed";

    /// <summary>The user cancelled at the provider, or it refused them.</summary>
    public const string Denied = "denied";

    /// <summary>The provider can't be reached.</summary>
    public const string Unavailable = "unavailable";

    /// <summary>The provider sent no email, or an unverified one.</summary>
    public const string NoEmail = "no_email";

    /// <summary>An account with that email exists, made with a password.</summary>
    public const string EmailTaken = "email_taken";

    /// <summary>No account yet, and <see cref="OidcOptions.AllowSignUp"/> is off.</summary>
    public const string SignUpClosed = "signup_closed";
}
