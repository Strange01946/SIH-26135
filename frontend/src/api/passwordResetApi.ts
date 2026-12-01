import { apiPost } from './client';

const path = '/api/v1/auth/password-reset';

export const requestPasswordReset = (usernameOrEmail: string) =>
  apiPost<{ usernameOrEmail: string }, { challengeId: string; expiresInSeconds: number; resendAfterSeconds: number }>(
    `${path}/request`, { usernameOrEmail });

export const verifyPasswordReset = (challengeId: string, code: string) =>
  apiPost<{ challengeId: string; code: string }, { verificationToken: string; expiresInSeconds: number }>(
    `${path}/verify`, { challengeId, code });

export const completePasswordReset = (verificationToken: string, newPassword: string, confirmPassword: string) =>
  apiPost<{ verificationToken: string; newPassword: string; confirmPassword: string }, void>(
    `${path}/complete`, { verificationToken, newPassword, confirmPassword });
