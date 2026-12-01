import { randomBytes } from 'node:crypto';
import { expect, test as liveTest } from './support/browser.mjs';
import { cleanFixtures, seedFixtures } from './support/fixtures.mjs';
import { quote, sql } from './support/database.mjs';
import { emailOtp, passwordResetChallenge, registrationChallenge } from './support/registration-otp.mjs';

const base = '/api/v1/auth/password-reset';
const test = liveTest.extend({
  resetRun: async ({}, use) => {
    const id = 'p314_' + randomBytes(5).toString('hex');
    try { await use(seedFixtures(id)); } finally { cleanFixtures(id); }
  },
});

async function data(response, status) {
  const result = await response.json();
  expect(response.status(), result.code ?? result.message).toBe(status);
  return result.data;
}

const signIn = (request, usernameOrEmail, password) => request.post('/api/v1/auth/login', { data: { usernameOrEmail, password } });
const verify = (request, challengeId, code, path = base) => request.post(`${path}/verify`, { data: { challengeId, code } });
const reset = (request, verificationToken, newPassword, confirmPassword = newPassword) =>
  request.post(`${base}/complete`, { data: { verificationToken, newPassword, confirmPassword } });

test('password recovery binds the reset, rejects misuse and revokes both existing tokens', async ({ request, resetRun: run }) => {
  const username = run.users.trainee;
  const newPassword = 'Changed!' + randomBytes(12).toString('hex');
  const original = await data(await signIn(request, username, run.password), 200);
  const challenged = passwordResetChallenge(username);
  expect((await verify(request, challenged.id, challenged.code, emailOtp)).status()).toBe(400);
  expect((await reset(request, 'unverified', newPassword)).status()).toBe(400);

  const [a, b] = await Promise.all([verify(request, challenged.id, challenged.code), verify(request, challenged.id, challenged.code)]);
  expect([a.status(), b.status()].sort()).toEqual([200, 400]);
  const { verificationToken } = await data(a.ok() ? a : b, 200);
  expect((await reset(request, verificationToken, newPassword, newPassword + '!')).status()).toBe(400);
  const previousEmail = sql(`SELECT email FROM users WHERE username=${quote(username)};`);
  sql(`UPDATE users SET email=${quote('changed-' + previousEmail)} WHERE username=${quote(username)};`);
  expect((await reset(request, verificationToken, newPassword)).status()).toBe(400);
  sql(`UPDATE users SET email=${quote(previousEmail)} WHERE username=${quote(username)};`);
  const result = await Promise.all([reset(request, verificationToken, newPassword), reset(request, verificationToken, newPassword)]);
  expect(result.map(item => item.status()).sort()).toEqual([204, 400]);
  expect((await request.post('/api/v1/auth/refresh', { data: { refreshToken: original.refreshToken } })).status()).toBe(401);
  expect((await request.get('/api/v1/auth/me', { headers: { Authorization: `Bearer ${original.accessToken}` } })).status()).toBe(401);
  expect((await signIn(request, username, run.password)).status()).toBe(401);
  const renewed = await data(await signIn(request, username, newPassword), 200);
  expect(renewed.authorities).toContain('ROLE_trainee');
  expect((await request.get('/api/v1/auth/me', { headers: { Authorization: `Bearer ${renewed.accessToken}` } })).status()).toBe(200);
  expect((await request.post('/api/v1/auth/refresh', { data: { refreshToken: renewed.refreshToken } })).status()).toBe(200);
});

test('unknown accounts get a neutral prompt and expired or exhausted reset codes cannot be used', async ({ page, request, resetRun: run }) => {
  await page.goto('/login');
  await page.getByRole('link', { name: 'Forgot password?' }).click();
  await page.getByLabel('Username or email').fill(`${run.id}_missing`);
  await page.getByRole('button', { name: 'Send email code' }).click();
  await expect(page.getByRole('status')).toContainText('If the account is eligible');
  await expect(page.getByLabel('Email verification code')).toBeVisible();
  await expect(page.getByRole('button', { name: /^Resend in/ })).toBeDisabled();
  const expired = passwordResetChallenge(run.users.trainee, { expired: true });
  expect((await verify(request, expired.id, expired.code)).status()).toBe(400);
  const current = passwordResetChallenge(run.users.trainee);
  expect((await verify(request, expired.id, expired.code)).status()).toBe(400);
  const wrong = current.code === '000000' ? '000001' : '000000';
  for (let n = 0; n < 5; n++) {
    const denied = await verify(request, current.id, wrong);
    expect(denied.status()).toBe(400);
    expect((await denied.json()).code).toBe('PASSWORD_RESET_INVALID_CODE');
  }
  expect((await verify(request, current.id, current.code)).status()).toBe(400);
  const register = registrationChallenge('TRAINEE', `${run.id}-learner@example.invalid`, run.users.trainee);
  try { expect((await verify(request, register.id, register.code)).status()).toBe(400); } finally { register.close(); }
});

test('recovery clears a timed login lock and keeps a pending application pending', async ({ request, resetRun: run }) => {
  const changed = 'Changed!' + randomBytes(12).toString('hex');
  for (const [role, status] of [['employer', 'LOCKED'], ['applicant', 'PENDING']]) {
    const username = run.users[role];
    sql(`UPDATE users SET user_status_id=(SELECT user_status_id FROM ref_user_status WHERE status_code=${quote(status)}),
      locked_until=${status === 'LOCKED' ? 'NOW()+INTERVAL 1 HOUR' : 'NULL'} WHERE username=${quote(username)};`);
    const otp = passwordResetChallenge(username);
    const { verificationToken } = await data(await verify(request, otp.id, otp.code), 200);
    expect((await reset(request, verificationToken, changed)).status()).toBe(204);
    const login = await signIn(request, username, changed);
    expect(login.status()).toBe(status === 'LOCKED' ? 200 : 401);
    expect(sql(`SELECT status_code FROM users JOIN ref_user_status USING (user_status_id) WHERE username=${quote(username)};`))
      .toBe(status === 'LOCKED' ? 'ACTIVE' : 'PENDING');
  }
});
