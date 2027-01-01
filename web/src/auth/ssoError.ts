/**
 * What went wrong with a single sign-on, from the `sso` code the server puts on the sign-in page's
 * address (the codes are `OidcErrors.cs`). Null without one.
 */
export function ssoErrorMessage(search: string): string | null {
  const code = new URLSearchParams(search).get('sso');
  if (code === null) return null;
  return MESSAGES[code] ?? MESSAGES.failed;
}

const MESSAGES: Record<string, string> = {
  failed: 'Signing in didn’t work. Please try again.',
  denied: 'The sign-in was cancelled, or your account isn’t allowed to use keepIT.',
  unavailable: 'The sign-in service can’t be reached right now. Please try again later.',
  no_email: 'Your sign-in service didn’t confirm an email address for you, and keepIT needs one.',
  email_taken: 'There is already a keepIT account with your email that signs in with a password.',
  signup_closed: 'You don’t have a keepIT account yet, and this server isn’t taking new ones.',
};
