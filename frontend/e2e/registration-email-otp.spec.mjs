import { expect, test } from './support/browser.mjs';
import { quote, sql } from './support/database.mjs';
import { emailOtp, registrationChallenge } from './support/registration-otp.mjs';

const base = '/api/v1/auth/register';

test('registration blocks missing grants and rejects wrong, expired, replaced and reused codes', async ({ request, smoke }) => {
  const { run } = smoke;
  const username = run.users.invalid_registration;
  const email = username + '@example.invalid';
  const input = { username, email, password: run.password, firstName: 'Synthetic OTP', genderId: 1,
    educationLevelId: 2, currentEmploymentStatusId: 1, dataProcessingConsent: true, stateId: run.state,
    districtId: run.district, pincode: '110001' };
  const verify = (challengeId, code) => request.post(`${emailOtp}/verify`, { data: { challengeId, code } });
  const register = (data = input) => request.post(base + '/trainee', { data });
  const unavailable = await request.post(emailOtp, { data: { kind: 'TRAINEE', username, email } });
  expect(unavailable.status()).toBe(503);
  expect(await unavailable.json()).toMatchObject({ code: 'REGISTRATION_OTP_UNAVAILABLE' });
  expect((await register()).status()).toBe(400);
  const organization = { username, email, password: run.password, stateId: run.state, districtId: run.district,
    contactPersonName: 'Synthetic contact', registrationNumber: run.id + '-otp', pincode: '110001' };
  expect((await request.post(base + '/training-provider', { data: { ...organization, providerName: 'Synthetic provider' } })).status()).toBe(400);
  expect((await request.post(base + '/employer', { data: { ...organization, employerName: 'Synthetic employer' } })).status()).toBe(400);
  expect(sql(`SELECT COUNT(*) FROM users WHERE username=${quote(username)};`)).toBe('0');

  const expired = registrationChallenge('TRAINEE', email, username, { expired: true });
  try {
    expect((await verify(expired.id, expired.code)).status()).toBe(400);
    const limited = registrationChallenge('TRAINEE', email, username);
    const badCode = limited.code === '000000' ? '000001' : '000000';
    for (let attempt = 0; attempt < 5; attempt++) expect((await verify(limited.id, badCode)).status()).toBe(400);
    const locked = await verify(limited.id, limited.code);
    expect(locked.status()).toBe(400);
    expect((await locked.json()).code).toBe('REGISTRATION_OTP_ATTEMPTS');

    const current = registrationChallenge('TRAINEE', email, username);
    expect((await verify(limited.id, limited.code)).status()).toBe(400);
    const attempts = await Promise.all([verify(current.id, current.code), verify(current.id, current.code)]);
    expect(attempts.map(response => response.status()).sort()).toEqual([200, 400]);
    const verification = (await attempts.find(response => response.ok()).json()).data;
    const grant = { emailVerificationToken: verification.verificationToken };
    expect((await verify(current.id, current.code)).status()).toBe(400);
    expect((await register({ ...input, ...grant, username: `${username}_changed` })).status()).toBe(400);
    expect((await register({ ...input, ...grant, email: `other-${email}` })).status()).toBe(400);
    expect((await request.post(base + '/training-provider', { data: { ...organization, ...grant, providerName: 'Synthetic provider' } })).status()).toBe(400);
    const registered = await Promise.all([register({ ...input, ...grant }), register({ ...input, ...grant })]);
    expect(registered.map(response => response.status()).sort()).toEqual([201, 400]);
    expect(sql(`SELECT COUNT(*) FROM users WHERE username=${quote(username)};`)).toBe('1');
  } finally {
    expired.close();
  }
});
