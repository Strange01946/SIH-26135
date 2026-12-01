import { useEffect, useState } from 'react';
import { requestRegistrationEmailCode, verifyRegistrationEmailCode, type RegistrationKind } from '@/api/registrationApi';
import type { ApiError } from '@/api/types';

export function RegistrationEmailStep({ email, username, kind, verified, onVerified, onReset }: {
  email: string;
  username: string;
  kind: RegistrationKind;
  verified: boolean;
  onVerified: (token: string, expiresAt: number) => void;
  onReset: () => void;
}) {
  const [challenge, setChallenge] = useState<{ id: string; expiresAt: number; resendAt: number }>();
  const [clock, setClock] = useState(Date.now);
  const [code, setCode] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [locked, setLocked] = useState(false);
  const seconds = challenge ? Math.max(0, Math.ceil((challenge.resendAt - clock) / 1000)) : 0;
  const expired = !!challenge && clock >= challenge.expiresAt;

  useEffect(() => {
    if (!challenge || verified) return;
    const timer = window.setInterval(() => setClock(Date.now()), 1000);
    return () => window.clearInterval(timer);
  }, [challenge, verified]);

  async function send() {
    setBusy(true);
    setError('');
    onReset();
    try {
      const result = await requestRegistrationEmailCode(email.trim(), username.trim(), kind);
      const now = Date.now();
      setClock(now);
      setChallenge({ id: result.challengeId, expiresAt: now + result.expiresInSeconds * 1000,
        resendAt: now + result.resendAfterSeconds * 1000 });
      setCode('');
      setLocked(false);
    } catch (caught) {
      const apiError = caught as ApiError;
      if (apiError.status === 503) {
        setChallenge(undefined);
        setCode('');
        setError('Email delivery is unavailable. Try again in a minute.');
      } else {
        setError(apiError.message);
      }
    } finally {
      setBusy(false);
    }
  }

  async function verify() {
    if (!challenge) return;
    setBusy(true);
    setError('');
    try {
      const result = await verifyRegistrationEmailCode(challenge.id, code);
      setCode('');
      onVerified(result.verificationToken, Date.now() + result.expiresInSeconds * 1000);
    } catch (caught) {
      const apiError = caught as ApiError;
      setError(apiError.message);
      if (apiError.code === 'REGISTRATION_OTP_ATTEMPTS') setLocked(true);
    } finally {
      setBusy(false);
    }
  }

  return <fieldset className="space-y-3 rounded-lg border border-slate-200 p-4">
    <legend className="px-1 text-sm font-semibold text-navy">Verify your account email</legend>
    {verified ? <p role="status" className="text-sm font-medium text-emerald-800">Account email verified</p> : <>
      <p className="text-sm text-gray-700">Enter your username and account email above to receive a six-digit code.</p>
      <button type="button" className="btn-secondary" disabled={busy || seconds > 0 || username.trim().length < 3
        || email.trim().length > 255 || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim())} onClick={() => void send()}>
        {challenge ? seconds ? `Resend in ${seconds}s` : 'Resend email code' : 'Send email code'}
      </button>
      {challenge && <>
        <p className="text-sm text-gray-700" role="status">{expired ? 'Your code expired. Request a new email code.' : 'Check your email for a code. It expires in five minutes.'}</p>
        {!expired && !locked && <div className="flex flex-wrap items-end gap-2">
          <label className="form-label mb-0">Email verification code
            <input className="form-input" inputMode="numeric" autoComplete="one-time-code" maxLength={6}
              value={code} onChange={event => setCode(event.target.value.replace(/[^0-9]/g, ''))} disabled={busy} />
          </label>
          <button type="button" className="btn-secondary" disabled={busy || code.length !== 6} onClick={() => void verify()}>
            Verify email code
          </button>
        </div>}
      </>}
    </>}
    {error && <p role="alert" className="text-sm text-red-800">{error}</p>}
  </fieldset>;
}
