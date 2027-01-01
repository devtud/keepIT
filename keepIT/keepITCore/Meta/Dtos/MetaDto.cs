namespace keepITCore.Meta.Dtos;

/// <summary>Public facts about this server instance (no auth required, nothing sensitive).</summary>
public class MetaDto
{
    /// <summary>
    /// The server's version, e.g. <c>0.2.0+ab12cd3</c> — the release tag plus the build's commit
    /// sha, or <c>0.0.0-dev+…</c> for a local development build.
    /// </summary>
    public string Version { get; set; } = "";

    /// <summary>Whether an email and password can sign in here (<c>Auth:PasswordLogin</c>).</summary>
    public bool PasswordLogin { get; set; }

    /// <summary>Whether the sign-up form works (<c>App:AllowRegistration</c>, and passwords are on).</summary>
    public bool Registration { get; set; }

    /// <summary>
    /// The single sign-on provider's name for the sign-in button, or null without one. The button
    /// opens <c>/api/auth/oidc/login</c> in the browser.
    /// </summary>
    public string? SsoName { get; set; }
}
