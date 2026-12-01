import assert from 'node:assert/strict';
import { createHmac, randomInt, randomUUID } from 'node:crypto';
import { sql, quote } from './database.mjs';

export const emailOtp = '/api/v1/auth/register/email-otp';

function digest(...parts) {
  assert(process.env.SIH_E2E_RUN_FILE, 'Use the guarded live test runner');
  const key = Buffer.from(process.env.REGISTRATION_OTP_HMAC_KEY ?? '', 'base64');
  assert(key.length >= 32);
  const mac = createHmac('sha256', key);
  for (const part of parts) {
    const bytes = Buffer.from(part);
    const length = Buffer.alloc(4);
    length.writeUInt32BE(bytes.length);
    mac.update(length).update(bytes);
  }
  return "X'" + mac.digest('hex') + "'";
}

// Seed a persisted challenge for tests that start after the delivery boundary.
export function registrationChallenge(kind, email, username, { expired = false } = {}) {
  email = email.trim().toLowerCase();
  username = username.trim().toLowerCase();
  const id = randomUUID();
  const emailKey = digest('email', email);
  const code = String(randomInt(1_000_000)).padStart(6, '0');
  sql(`
    DELETE FROM registration_otp_challenges WHERE email_key=${emailKey};
    INSERT INTO registration_otp_challenges(email_key,challenge_id,request_key,code_hash,state,expires_at,resend_at)
    VALUES (${emailKey},${quote(id)},${digest('request', email, username, kind)},${digest('code', id, code)},
      'SENT',UTC_TIMESTAMP(6) + INTERVAL ${expired ? '-1' : '300'} SECOND,UTC_TIMESTAMP(6) + INTERVAL 60 SECOND);
  `);
  return { id, code, close: () => sql(`DELETE FROM registration_otp_challenges WHERE email_key=${emailKey};`) };
}

export function passwordResetChallenge(username, { expired = false } = {}) {
  const [accountId, email, passwordHash] = sql(`SELECT user_id,email,password_hash FROM users WHERE username=${quote(username)};`).split('\t');
  assert(/^\d+$/.test(accountId));
  const id = randomUUID();
  const emailKey = digest('password-reset-account', accountId);
  const code = String(randomInt(1_000_000)).padStart(6, '0');
  sql(`
    DELETE FROM registration_otp_challenges WHERE email_key=${emailKey};
    INSERT INTO registration_otp_challenges(email_key,challenge_id,request_key,code_hash,state,expires_at,resend_at,purpose,account_id)
    VALUES (${emailKey},${quote(id)},${digest('password-reset-request', accountId, email.toLowerCase(), passwordHash)},${digest('code', id, code)},
      'SENT',UTC_TIMESTAMP(6) + INTERVAL ${expired ? '-1' : '300'} SECOND,UTC_TIMESTAMP(6)+INTERVAL 60 SECOND,'PASSWORD_RESET',${accountId});
  `);
  return { id, code };
}

export async function verifiedRegistration(request, kind, email, username) {
  const fixture = registrationChallenge(kind, email, username);
  const response = await request.post(`${emailOtp}/verify`, { data: { challengeId: fixture.id, code: fixture.code } });
  assert.equal(response.status(), 200, 'The real verification endpoint accepted the challenge');
  return { token: (await response.json()).data.verificationToken, close: fixture.close };
}
