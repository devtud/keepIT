namespace keepITCore.Auth.Dtos;

/// <summary>The authenticated user as exposed to the client. Never includes secrets.</summary>
public class UserDto
{
    public Guid Id { get; set; }
    public string Email { get; set; } = null!;
    public string? DisplayName { get; set; }

    /// <summary>
    /// Whether the account has a password. One made by single sign-on has none, so the clients leave
    /// out what asks for it (changing it, two-factor authentication, deleting the account).
    /// </summary>
    public bool HasPassword { get; set; }
}
