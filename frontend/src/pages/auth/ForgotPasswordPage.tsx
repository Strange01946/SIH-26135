import { useEffect, useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { completePasswordReset, requestPasswordReset, verifyPasswordReset } from '@/api/passwordResetApi';
import type { ApiError } from '@/api/types';
import { useAuth } from '@/context/AuthContext';

export function ForgotPasswordPage() {
  const navigate = useNavigate();
  const { logout } = useAuth();
  const [identifier, setIdentifier] = useState('');
  const [challenge, setChallenge] = useState<{ id: string; resendAt: number }>();
  const [clock, setClock] = useState(Date.now);
  const [code, setCode] = useState('');
  const [failedAttempts, setFailedAttempts] = useState(0);
  const [verificationToken, setVerificationToken] = useState('');
  const [password, setPassword] = useState('');
  const [confirmation, setConfirmation] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const resendIn = challenge ? Math.max(0, Math.ceil((challenge.resendAt - clock) / 1000)) : 0;
  const attemptsUsed = failedAttempts >= 5;

  useEffect(() => {
    if (!challenge || verificationToken || !resendIn) return;
    const timer = window.setTimeout(() => setClock(Date.now()), 1000);
    return () => window.clearTimeout(timer);
  }, [challenge, clock, resendIn, verificationToken]);

  function startOver() {
    setChallenge(undefined);
    setVerificationToken('');
    setFailedAttempts(0);
    setCode('');
    setPassword('');
    setConfirmation('');
    setError('');
  }

  async function sendCode() {
    setBusy(true);
    setError('');
    try {
      const response = await requestPasswordReset(identifier.trim());
      const now = Date.now();
      setClock(now);
      setChallenge({ id: response.challengeId, resendAt: now + response.resendAfterSeconds * 1000 });
      setCode('');
      setFailedAttempts(0);
    } catch (caught) {
      setError((caught as ApiError).message || 'Unable to request a code. Try again.');
    } finally {
      setBusy(false);
    }
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy) return;
    if (!challenge) {
      if (identifier.trim()) await sendCode();
      return;
    }
    if (verificationToken && password !== confirmation) {
      setError('New passwords must match.');
      return;
    }
    if (!verificationToken && (code.length !== 6 || attemptsUsed)) return;
    setBusy(true);
    setError('');
    try {
      if (verificationToken) {
        await completePasswordReset(verificationToken, password, confirmation);
        logout();
        navigate('/login', { replace: true, state: { passwordResetComplete: true, loginIdentifier: identifier.trim() } });
      } else {
        const result = await verifyPasswordReset(challenge.id, code);
        setVerificationToken(result.verificationToken);
        setCode('');
      }
    } catch (caught) {
      const problem = caught as ApiError;
      if (problem.code === 'PASSWORD_RESET_INVALID_CODE') setFailedAttempts(count => count + 1);
      if (problem.code === 'PASSWORD_RESET_INVALID_GRANT') startOver();
      setError(problem.code === 'PASSWORD_RESET_INVALID_CODE' && failedAttempts >= 4
        ? 'Request a new code to try again.' : problem.message || 'Unable to complete the password reset. Try again.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <main className="min-h-screen bg-gray-50 px-4 py-12 sm:px-6 sm:py-16">
      <div className="mx-auto max-w-md">
        <Link to="/login" className="text-sm font-semibold text-navy underline">← Back to sign in</Link>
        <section aria-labelledby="forgot-password-heading" className="mt-4 rounded-lg border border-gray-200 bg-white p-6 shadow-sm sm:p-8">
          <h1 id="forgot-password-heading" className="mb-5 text-2xl font-bold text-navy">Reset your password</h1>
          <form onSubmit={event => void submit(event)} className="space-y-4">
            {!challenge ? <>
              <p className="text-sm text-gray-700">Enter your username or account email to request a reset code.</p>
              <label className="form-label">Username or email
                <input className="form-input" autoComplete="username" value={identifier}
                  onChange={event => setIdentifier(event.target.value)} disabled={busy} maxLength={255} required />
              </label>
            </> : verificationToken ? <>
              <p className="text-sm font-semibold text-emerald-800" role="status">Email verified. Choose a new password.</p>
              <label className="form-label">New password
                <input className="form-input" type="password" autoComplete="new-password" value={password}
                  onChange={event => setPassword(event.target.value)} minLength={8} maxLength={100} disabled={busy} required />
              </label>
              <label className="form-label">Confirm new password
                <input className="form-input" type="password" autoComplete="new-password" value={confirmation}
                  onChange={event => setConfirmation(event.target.value)} minLength={8} maxLength={100} disabled={busy} required />
              </label>
            </> : <>
              <p className="text-sm text-gray-700" role="status">If the account is eligible, a six-digit code will be sent to its registered email. The code expires in five minutes.</p>
              <label className="form-label">Email verification code
                <input className="form-input" value={code} inputMode="numeric" autoComplete="one-time-code" maxLength={6}
                  onChange={event => setCode(event.target.value.replace(/[^0-9]/g, ''))} disabled={busy || attemptsUsed} required />
              </label>
            </>}
            {error && <p className="form-error" role="alert">{error}</p>}
            <button type="submit" className="btn-primary w-full justify-center" disabled={busy || (!challenge && !identifier.trim())
              || (!!challenge && !verificationToken && (code.length !== 6 || attemptsUsed))}>
              {busy ? 'Please wait…' : !challenge ? 'Send email code' : verificationToken ? 'Save new password' : 'Verify email code'}
            </button>
            {challenge && !verificationToken && <div className="flex flex-wrap gap-4">
              <button type="button" className="btn-secondary" disabled={busy || resendIn > 0} onClick={() => void sendCode()}>
                {resendIn > 0 ? `Resend in ${resendIn}s` : 'Resend email code'}
              </button>
              <button type="button" className="text-sm font-semibold text-navy underline" disabled={busy} onClick={startOver}>Change username or email</button>
            </div>}
          </form>
        </section>
      </div>
    </main>
  );
}
