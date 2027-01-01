using System.Net;
using System.Net.Http.Json;
using System.Security.Claims;
using System.Security.Cryptography;
using System.Web;
using keepITCore.Auth.Oidc;
using Microsoft.AspNetCore.Authentication.OpenIdConnect;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.IdentityModel.JsonWebTokens;
using Microsoft.IdentityModel.Tokens;

namespace keepITCore.Tests.TestHost;

/// <summary>
/// An OpenID Connect provider for the API's own requests to one (discovery, keys, token, userinfo).
/// It signs real tokens, so the checks that make a sign-in trustworthy run as they do for real. Like
/// Authelia, it gives the email only at the userinfo endpoint.
/// </summary>
public sealed class FakeOidcProvider : HttpMessageHandler
{
    public const string Issuer = "https://sso.test";

    private readonly RsaSecurityKey _key = new(RSA.Create(2048)) { KeyId = "test" };

    /// <summary>Who signs in next.</summary>
    public string Subject { get; set; } = "subject-1";
    public string? Email { get; set; } = "ada@example.com";
    public bool? EmailVerified { get; set; } = true;
    public string? Name { get; set; } = "Ada";

    /// <summary>The nonce put in the ID token; a browser carries it here from the sign-in address.</summary>
    public string? Nonce { get; set; }

    public bool Down { get; set; }

    /// <summary>The form of the last token request.</summary>
    public Dictionary<string, string> TokenRequest { get; private set; } = new();

    /// <summary>A host that signs in with this provider.</summary>
    public KeepItApiFactory Host(params (string Key, string Value)[] settings)
    {
        var api = new KeepItApiFactory
        {
            ServiceOverrides = services => services.Configure<OpenIdConnectOptions>(
                OidcAuthentication.Scheme, o => o.BackchannelHttpHandler = this),
        };
        api.Settings["App:PublicBaseUrl"] = "https://notes.test";
        api.Settings["Auth:Oidc:Authority"] = Issuer;
        api.Settings["Auth:Oidc:ClientId"] = "keepit";
        api.Settings["Auth:Oidc:ClientSecret"] = "secret";
        api.Settings["Auth:Oidc:Name"] = "Test SSO";
        foreach (var (key, value) in settings) api.Settings[key] = value;
        return api;
    }

    protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken ct)
    {
        if (Down) throw new HttpRequestException("The provider is down.");
        switch (request.RequestUri!.AbsolutePath)
        {
            case "/.well-known/openid-configuration":
                return Json(new
                {
                    issuer = Issuer,
                    authorization_endpoint = Issuer + "/authorize",
                    token_endpoint = Issuer + "/token",
                    userinfo_endpoint = Issuer + "/userinfo",
                    jwks_uri = Issuer + "/jwks",
                });
            case "/jwks":
                var rsa = _key.Rsa.ExportParameters(false);
                return Json(new
                {
                    keys = new[]
                    {
                        new { kty = "RSA", use = "sig", kid = _key.KeyId, alg = "RS256",
                              n = Base64UrlEncoder.Encode(rsa.Modulus), e = Base64UrlEncoder.Encode(rsa.Exponent) },
                    },
                });
            case "/token":
                var form = HttpUtility.ParseQueryString(await request.Content!.ReadAsStringAsync(ct));
                TokenRequest = form.AllKeys.ToDictionary(k => k!, k => form[k]!);
                var idToken = new JsonWebTokenHandler().CreateToken(new SecurityTokenDescriptor
                {
                    Issuer = Issuer,
                    Audience = "keepit",
                    Expires = DateTime.UtcNow.AddMinutes(5),
                    Subject = new ClaimsIdentity([new Claim("sub", Subject), new Claim("nonce", Nonce ?? "")]),
                    SigningCredentials = new SigningCredentials(_key, SecurityAlgorithms.RsaSha256),
                });
                return Json(new { access_token = "access", token_type = "Bearer", expires_in = 300, id_token = idToken });
            case "/userinfo":
                var info = new Dictionary<string, object> { ["sub"] = Subject };
                if (Email is not null) info["email"] = Email;
                if (EmailVerified is not null) info["email_verified"] = EmailVerified;
                if (Name is not null) info["name"] = Name;
                return Json(info);
            default:
                return new HttpResponseMessage(HttpStatusCode.NotFound);
        }
    }

    private static HttpResponseMessage Json(object body) =>
        new(HttpStatusCode.OK) { Content = JsonContent.Create(body) };
}
