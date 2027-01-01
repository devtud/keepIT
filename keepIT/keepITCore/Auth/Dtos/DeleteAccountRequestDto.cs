using System.ComponentModel.DataAnnotations;

namespace keepITCore.Auth.Dtos;

/// <summary>
/// Payload to delete the signed-in user's account. The caller is taken from the access token; the
/// password is asked for again so a device left signed in, or a stolen access token, can't erase an
/// account on its own. An account without a password (<see cref="UserDto.HasPassword"/>), made by
/// single sign-on, sends its email address instead: it has no secret of its own to ask for, but it is
/// still not deleted by a slip.
/// </summary>
public class DeleteAccountRequestDto
{
    /// <summary>The account's current password. Needed when it has one.</summary>
    [MaxLength(128)]
    public string? Password { get; set; }

    /// <summary>The account's email address, typed to confirm. Needed when it has no password, and
    /// not read otherwise.</summary>
    [MaxLength(256)]
    public string? ConfirmEmail { get; set; }
}
