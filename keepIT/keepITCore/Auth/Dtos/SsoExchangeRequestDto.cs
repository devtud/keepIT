using System.ComponentModel.DataAnnotations;

namespace keepITCore.Auth.Dtos;

/// <summary>What the Android app trades for a session after a single sign-on in the browser.</summary>
public class SsoExchangeRequestDto
{
    /// <summary>The code from the <c>keepit://sso?code=…</c> link the sign-in ended with.</summary>
    [Required]
    [MaxLength(100)]
    public string Code { get; set; } = null!;

    /// <summary>The secret whose SHA-256 hash started the sign-in, as <c>challenge</c>.</summary>
    [Required]
    [StringLength(128, MinimumLength = 43)]
    public string Verifier { get; set; } = null!;
}
