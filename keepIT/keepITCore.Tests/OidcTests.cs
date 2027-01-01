using System.Net;
using System.Net.Http.Json;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Web;
using keepITCore.Auth.Oidc;
using keepITCore.Tests.TestHost;
using Microsoft.AspNetCore.Mvc.Testing;
using Microsoft.IdentityModel.Tokens;

namespace keepITCore.Tests;

/// <summary>Single sign-on, from the button to a session, against a provider that signs real tokens.</summary>
public sealed class OidcTests
{
    private const string Password = "Test-password-1";

    /// <summary>A browser: keeps cookies, and shows each redirect instead of following it.</summary>
    private static HttpClient Browser(KeepItApiFactory api) => api.CreateClient(new WebApplicationFactoryClientOptions
    {
        BaseAddress = new Uri("https://notes.test"),
        AllowAutoRedirect = false,
    });

    private const string Verifier = "a-secret-only-the-app-has-0123456789-abcdefg";

    private static readonly string Challenge = Base64UrlEncoder.Encode(SHA256.HashData(Encoding.ASCII.GetBytes(Verifier)));

    /// <summary>Goes to the provider and back, and returns where the browser ends up.</summary>
    private static async Task<string> SignInAsync(HttpClient browser, FakeOidcProvider provider, string? challenge = null, string? app = null)
    {
        var start = await browser.GetAsync("/api/auth/oidc/login"
            + (challenge is null ? "" : $"?challenge={challenge}") + (app is null ? "" : $"&app={app}"));
        Assert.Equal(HttpStatusCode.Redirect, start.StatusCode);
        var query = HttpUtility.ParseQueryString(start.Headers.Location!.Query);
        provider.Nonce = query["nonce"];

        var back = await browser.GetAsync($"/api/auth/oidc/callback?code=abc&state={Uri.EscapeDataString(query["state"]!)}");
        Assert.Equal(HttpStatusCode.Redirect, back.StatusCode);
        return back.Headers.Location!.OriginalString;
    }

    /// <summary>The user of the browser's session, as the web app restores it on a page load.</summary>
    private static async Task<JsonElement> UserAsync(HttpClient browser)
    {
        var refresh = await browser.PostAsync("/api/auth/refresh", null);
        refresh.EnsureSuccessStatusCode();
        return (await refresh.Content.ReadFromJsonAsync<JsonElement>()).GetProperty("user");
    }

    [Fact]
    public async Task The_browser_goes_to_the_provider_with_pkce_and_the_public_address()
    {
        using var provider = new FakeOidcProvider();
        await using var api = provider.Host();

        var start = await Browser(api).GetAsync("/api/auth/oidc/login");

        Assert.StartsWith(FakeOidcProvider.Issuer + "/authorize?", start.Headers.Location!.OriginalString);
        var query = HttpUtility.ParseQueryString(start.Headers.Location.Query);
        Assert.Equal("https://notes.test/api/auth/oidc/callback", query["redirect_uri"]);
        Assert.Equal("S256", query["code_challenge_method"]);
        Assert.Equal("code", query["response_type"]);
        Assert.Equal("openid profile email", query["scope"]);
    }

    [Fact]
    public async Task A_first_sign_in_makes_the_account_and_the_next_finds_it_by_subject()
    {
        using var provider = new FakeOidcProvider();
        // Closed to the sign-up form, which is not what lets someone in here.
        await using var api = provider.Host(("App:AllowRegistration", "false"));
        var browser = Browser(api);

        Assert.Equal("https://notes.test/", await SignInAsync(browser, provider));
        var user = await UserAsync(browser);
        Assert.Equal("ada@example.com", user.GetProperty("email").GetString());
        Assert.Equal("Ada", user.GetProperty("displayName").GetString());
        Assert.False(user.GetProperty("hasPassword").GetBoolean());
        Assert.Equal("https://notes.test/api/auth/oidc/callback", provider.TokenRequest["redirect_uri"]);
        Assert.NotEmpty(provider.TokenRequest["code_verifier"]);

        // Another device, after the email changed at the provider: still the same account.
        provider.Email = "ada@new.example.com";
        var other = Browser(api);
        Assert.Equal("https://notes.test/", await SignInAsync(other, provider));
        Assert.Equal(user.GetProperty("id").GetString(), (await UserAsync(other)).GetProperty("id").GetString());
    }

    [Fact]
    public async Task An_account_without_a_password_is_deleted_by_typing_its_email()
    {
        using var provider = new FakeOidcProvider();
        await using var api = provider.Host(("Auth:PasswordLogin", "false"));
        var session = await ExchangeAsync(Browser(api), await AppCodeAsync(api, provider), Verifier);
        var app = Browser(api);
        app.DefaultRequestHeaders.Authorization = new("Bearer",
            (await session.Content.ReadFromJsonAsync<JsonElement>()).GetProperty("accessToken").GetString());

        // Nothing, somebody else's address, and a password it doesn't have: none of them will do.
        foreach (var body in new object[] { new { }, new { confirmEmail = "bob@example.com" }, new { password = Password } })
        {
            var refused = await app.PostAsJsonAsync("/api/auth/delete-account", body);
            Assert.Equal(HttpStatusCode.BadRequest, refused.StatusCode);
            Assert.Contains("email address", await refused.Content.ReadAsStringAsync());
        }
        Assert.Equal(HttpStatusCode.OK, (await app.GetAsync("/api/auth/me")).StatusCode);

        var deleted = await app.PostAsJsonAsync("/api/auth/delete-account", new { confirmEmail = " ADA@example.com " });
        Assert.Equal(HttpStatusCode.NoContent, deleted.StatusCode);
        Assert.Equal(HttpStatusCode.Unauthorized, (await app.GetAsync("/api/auth/me")).StatusCode);

        // Signing in again starts afresh, with an empty account.
        var browser = Browser(api);
        Assert.Equal("https://notes.test/", await SignInAsync(browser, provider));
        Assert.Equal("ada@example.com", (await UserAsync(browser)).GetProperty("email").GetString());
    }

    /// <summary>A sign-in the app started, up to the code in the link that opens it again.</summary>
    private static async Task<string> AppCodeAsync(KeepItApiFactory api, FakeOidcProvider provider)
    {
        var link = new Uri(await SignInAsync(Browser(api), provider, Challenge));
        Assert.Equal("keepit://sso", link.GetLeftPart(UriPartial.Path).TrimEnd('/'));
        return HttpUtility.ParseQueryString(link.Query)["code"]!;
    }

    private static Task<HttpResponseMessage> ExchangeAsync(HttpClient app, string code, string verifier) =>
        app.PostAsJsonAsync("/api/auth/sso-exchange", new { code, verifier });

    [Fact]
    public async Task The_app_trades_its_code_for_a_session_once()
    {
        using var provider = new FakeOidcProvider();
        await using var api = provider.Host(("Auth:PasswordLogin", "false"));
        var code = await AppCodeAsync(api, provider);
        var app = Browser(api);

        var session = await ExchangeAsync(app, code, Verifier);

        session.EnsureSuccessStatusCode();
        var body = await session.Content.ReadFromJsonAsync<JsonElement>();
        Assert.NotEmpty(body.GetProperty("accessToken").GetString()!);
        Assert.Equal("ada@example.com", body.GetProperty("user").GetProperty("email").GetString());
        // The refresh cookie came with it, so the app stays signed in.
        Assert.Equal("ada@example.com", (await UserAsync(app)).GetProperty("email").GetString());

        Assert.Equal(HttpStatusCode.BadRequest, (await ExchangeAsync(Browser(api), code, Verifier)).StatusCode);
    }

    [Theory]
    [InlineData("dev", "keepit-dev://sso")]
    [InlineData(null, "keepit://sso")]
    // Only the two links there are: what is asked for is never used as an address.
    [InlineData("https://evil.example.com", "keepit://sso")]
    public async Task A_test_build_of_the_app_is_sent_back_by_its_own_link(string? app, string link)
    {
        using var provider = new FakeOidcProvider();
        await using var api = provider.Host();

        var back = await SignInAsync(Browser(api), provider, Challenge, app is null ? null : Uri.EscapeDataString(app));

        Assert.StartsWith(link + "?code=", back);
        var code = HttpUtility.ParseQueryString(new Uri(back).Query)["code"]!;
        (await ExchangeAsync(Browser(api), code, Verifier)).EnsureSuccessStatusCode();
    }

    [Fact]
    public async Task A_sign_in_for_the_app_leaves_the_browser_signed_out()
    {
        using var provider = new FakeOidcProvider();
        await using var api = provider.Host();
        var browser = Browser(api);

        await SignInAsync(browser, provider, Challenge);

        Assert.Equal(HttpStatusCode.Unauthorized, (await browser.PostAsync("/api/auth/refresh", null)).StatusCode);
    }

    [Fact]
    public async Task Another_app_that_caught_the_link_gets_nothing_and_spends_the_code()
    {
        using var provider = new FakeOidcProvider();
        await using var api = provider.Host();
        var code = await AppCodeAsync(api, provider);

        Assert.Equal(HttpStatusCode.BadRequest, (await ExchangeAsync(Browser(api), code, new string('x', 43))).StatusCode);
        Assert.Equal(HttpStatusCode.BadRequest, (await ExchangeAsync(Browser(api), code, Verifier)).StatusCode);
    }

    [Fact]
    public void A_code_lasts_a_minute()
    {
        var clock = new Clock();
        var codes = new AppSignInCodes(clock);
        var user = Guid.NewGuid();
        var early = codes.Issue(user, Challenge);
        var late = codes.Issue(user, Challenge);

        clock.Now += TimeSpan.FromSeconds(59);
        Assert.Equal(user, codes.Redeem(early, Verifier));
        clock.Now += TimeSpan.FromSeconds(1);
        Assert.Null(codes.Redeem(late, Verifier));
    }

    private sealed class Clock : TimeProvider
    {
        public DateTimeOffset Now { get; set; } = DateTimeOffset.UnixEpoch;
        public override DateTimeOffset GetUtcNow() => Now;
    }

    [Fact]
    public async Task What_goes_wrong_is_told_to_the_app_when_it_started_the_sign_in()
    {
        using var provider = new FakeOidcProvider { Email = null };
        await using var api = provider.Host();
        Assert.Equal("keepit://sso?error=no_email", await SignInAsync(Browser(api), provider, Challenge));

        // Refused by the provider itself, as Authelia does for someone its policy keeps out.
        var browser = Browser(api);
        var start = await browser.GetAsync($"/api/auth/oidc/login?challenge={Challenge}");
        var state = HttpUtility.ParseQueryString(start.Headers.Location!.Query)["state"]!;
        var back = await browser.GetAsync($"/api/auth/oidc/callback?error=access_denied&state={Uri.EscapeDataString(state)}");
        Assert.Equal("keepit://sso?error=denied", back.Headers.Location!.OriginalString);

        using var down = new FakeOidcProvider { Down = true };
        await using var other = down.Host();
        var unreachable = await Browser(other).GetAsync($"/api/auth/oidc/login?challenge={Challenge}");
        Assert.Equal("keepit://sso?error=unavailable", unreachable.Headers.Location!.OriginalString);
    }

    [Theory]
    [InlineData("short")]
    [InlineData("a+b/c=0123456789012345678901234567890123456")]
    public async Task A_challenge_that_is_no_hash_is_refused(string challenge)
    {
        using var provider = new FakeOidcProvider();
        await using var api = provider.Host();

        var start = await Browser(api).GetAsync($"/api/auth/oidc/login?challenge={Uri.EscapeDataString(challenge)}");

        Assert.Equal(HttpStatusCode.BadRequest, start.StatusCode);
    }

    [Fact]
    public async Task An_email_that_has_an_account_is_refused_not_taken_over()
    {
        using var provider = new FakeOidcProvider();
        await using var api = provider.Host();
        await api.CreateSignedInClientAsync("ada@example.com");
        var browser = Browser(api);

        Assert.Equal("https://notes.test/login?sso=email_taken", await SignInAsync(browser, provider));
        Assert.Equal(HttpStatusCode.Unauthorized, (await browser.PostAsync("/api/auth/refresh", null)).StatusCode);
    }

    [Theory]
    [InlineData(null, true)]
    [InlineData("ada@example.com", false)]
    public async Task Without_a_proven_email_there_is_no_account(string? email, bool verified)
    {
        using var provider = new FakeOidcProvider { Email = email, EmailVerified = verified };
        await using var api = provider.Host();

        Assert.Equal("https://notes.test/login?sso=no_email", await SignInAsync(Browser(api), provider));
    }

    [Fact]
    public async Task With_sign_up_closed_only_known_people_get_in()
    {
        using var provider = new FakeOidcProvider();
        await using var api = provider.Host(("Auth:Oidc:AllowSignUp", "false"));

        Assert.Equal("https://notes.test/login?sso=signup_closed", await SignInAsync(Browser(api), provider));
    }

    [Fact]
    public async Task A_callback_this_browser_did_not_start_signs_nobody_in()
    {
        using var provider = new FakeOidcProvider();
        await using var api = provider.Host();
        var start = await Browser(api).GetAsync("/api/auth/oidc/login");
        var state = HttpUtility.ParseQueryString(start.Headers.Location!.Query)["state"]!;
        var victim = Browser(api);

        var back = await victim.GetAsync($"/api/auth/oidc/callback?code=abc&state={Uri.EscapeDataString(state)}");

        Assert.Equal("https://notes.test/login?sso=failed", back.Headers.Location!.OriginalString);
        Assert.Equal(HttpStatusCode.Unauthorized, (await victim.PostAsync("/api/auth/refresh", null)).StatusCode);
    }

    [Fact]
    public async Task A_token_with_another_nonce_signs_nobody_in()
    {
        using var provider = new FakeOidcProvider();
        await using var api = provider.Host();
        var browser = Browser(api);
        var start = await browser.GetAsync("/api/auth/oidc/login");
        var state = HttpUtility.ParseQueryString(start.Headers.Location!.Query)["state"]!;
        provider.Nonce = "from-another-sign-in";

        var back = await browser.GetAsync($"/api/auth/oidc/callback?code=abc&state={Uri.EscapeDataString(state)}");

        Assert.Equal("https://notes.test/login?sso=failed", back.Headers.Location!.OriginalString);
    }

    [Fact]
    public async Task A_provider_that_is_down_is_said_so_on_the_sign_in_page()
    {
        using var provider = new FakeOidcProvider { Down = true };
        await using var api = provider.Host();

        var start = await Browser(api).GetAsync("/api/auth/oidc/login");

        Assert.Equal("https://notes.test/login?sso=unavailable", start.Headers.Location!.OriginalString);
    }

    [Fact]
    public async Task Sso_only_refuses_every_password_endpoint_and_says_so_in_meta()
    {
        using var provider = new FakeOidcProvider();
        await using var api = provider.Host(("Auth:PasswordLogin", "false"));
        var browser = Browser(api);
        const string email = "eve@example.com";

        foreach (var (path, body) in new (string, object)[]
        {
            ("register", new { email, password = Password }),
            ("login", new { email, password = Password }),
            ("forgot-password", new { email }),
            ("reset-password", new { email, token = "t", newPassword = Password }),
        })
            Assert.Equal(HttpStatusCode.Forbidden, (await browser.PostAsJsonAsync($"/api/auth/{path}", body)).StatusCode);

        var meta = await browser.GetFromJsonAsync<JsonElement>("/api/meta");
        Assert.False(meta.GetProperty("passwordLogin").GetBoolean());
        Assert.False(meta.GetProperty("registration").GetBoolean());
        Assert.Equal("Test SSO", meta.GetProperty("ssoName").GetString());
        Assert.Equal("https://notes.test/", await SignInAsync(browser, provider));
    }

    [Fact]
    public async Task Without_a_provider_nothing_changes()
    {
        await using var api = new KeepItApiFactory();
        var browser = Browser(api);

        Assert.Equal(HttpStatusCode.NotFound, (await browser.GetAsync("/api/auth/oidc/login")).StatusCode);
        Assert.Equal(HttpStatusCode.NotFound, (await ExchangeAsync(browser, "code", Verifier)).StatusCode);
        var meta = await browser.GetFromJsonAsync<JsonElement>("/api/meta");
        Assert.True(meta.GetProperty("passwordLogin").GetBoolean());
        Assert.True(meta.GetProperty("registration").GetBoolean());
        Assert.Equal(JsonValueKind.Null, meta.GetProperty("ssoName").ValueKind);
    }

    [Theory]
    [InlineData("Auth:PasswordLogin", "false")]           // nobody could sign in
    [InlineData("Auth:Oidc:ClientId", "keepit")]          // no provider
    [InlineData("Auth:Oidc:Authority", "https://sso.test")] // no client
    public void A_half_done_configuration_stops_the_start(string key, string value)
    {
        using var api = new KeepItApiFactory();
        api.Settings[key] = value;

        Assert.ThrowsAny<InvalidOperationException>(() => api.CreateClient());
    }
}
