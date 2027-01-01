using System.Security.Claims;
using keepITCore.Data;
using keepITCore.Notes;
using Microsoft.AspNetCore.Identity;

namespace keepITCore.Auth.Oidc;

/// <summary>
/// Finds the keepIT account behind a provider's identity, or makes one. An account is tied to the
/// provider's issuer and subject (Identity's <c>AspNetUserLogins</c>), never to the email: that can
/// change, and be given to someone else.
/// </summary>
public class OidcAccountService(
    UserManager<ApplicationUser> users, AppDbContext db, OidcOptions options,
    IConfiguration configuration, ILogger<OidcAccountService> logger)
{
    /// <summary>The account, or the error code the sign-in page explains (see <see cref="OidcErrors"/>).</summary>
    public async Task<(ApplicationUser? User, string? Error)> FindOrCreateAsync(ClaimsPrincipal identity)
    {
        var issuer = identity.FindFirstValue("iss");
        var subject = identity.FindFirstValue("sub");
        if (string.IsNullOrEmpty(issuer) || string.IsNullOrEmpty(subject))
            return (null, OidcErrors.Failed);

        if (await users.FindByLoginAsync(issuer, subject) is { } known)
            return (known, null);

        if (!options.AllowSignUp)
            return (null, OidcErrors.SignUpClosed);

        // People share notes by email, so an account can't take an address the provider says is unproven.
        var email = identity.FindFirstValue("email")?.Trim();
        if (string.IsNullOrEmpty(email)
            || string.Equals(identity.FindFirstValue("email_verified"), "false", StringComparison.OrdinalIgnoreCase))
            return (null, OidcErrors.NoEmail);

        // Not linked on the strength of the email: keepIT never checks the address of someone who
        // signs up with a password, so a stranger could have taken this one in advance, and would
        // then share the account with its real owner.
        if (await users.FindByEmailAsync(email) is not null)
        {
            logger.LogWarning("Single sign-on was refused: an account with that email exists and isn't tied to the provider.");
            return (null, OidcErrors.EmailTaken);
        }

        var name = (identity.FindFirstValue("name") ?? identity.FindFirstValue("preferred_username"))?.Trim();
        var user = new ApplicationUser
        {
            UserName = email,
            Email = email,
            EmailConfirmed = true,
            DisplayName = string.IsNullOrEmpty(name) ? null : name[..Math.Min(name.Length, 100)],
        };

        // Both or neither: an account without its login could never be signed in to again.
        await using (var tx = await db.Database.BeginTransactionAsync())
        {
            var result = await users.CreateAsync(user);
            if (result.Succeeded)
                result = await users.AddLoginAsync(user, new UserLoginInfo(issuer, subject, options.Name));
            if (!result.Succeeded)
            {
                logger.LogError("Creating an account after single sign-on failed: {Errors}",
                    string.Join("; ", result.Errors.Select(e => e.Description)));
                return (null, OidcErrors.Failed);
            }
            await tx.CommitAsync();
        }

        await WelcomeNote.AddAsync(db, configuration, logger, user.Id);
        return (user, null);
    }
}
