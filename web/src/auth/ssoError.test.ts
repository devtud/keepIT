import { describe, expect, it } from 'vitest';
import { ssoErrorMessage } from './ssoError';

describe('ssoErrorMessage', () => {
  it('says nothing on a plain sign-in page', () => {
    expect(ssoErrorMessage('')).toBeNull();
  });

  it('explains a code the server sends', () => {
    expect(ssoErrorMessage('?sso=email_taken')).toMatch(/already a keepIT account/);
  });

  it('never shows what the address says for an unknown code', () => {
    expect(ssoErrorMessage('?sso=%3Cb%3Ecall+this+number')).toBe(ssoErrorMessage('?sso=failed'));
  });
});
