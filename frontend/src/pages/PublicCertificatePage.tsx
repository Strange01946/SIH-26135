import { DocumentVerifiedTick } from '@/components/trainee/DocumentVerifiedTick';
import { useQuery } from '@tanstack/react-query';
import { useLocation } from 'react-router-dom';
import { LoadingSpinner } from '@/components/feedback/LoadingSpinner';
import { apiBaseUrl } from '@/lib/apiEnvironment';
import type { ApiResponse } from '@/api/types';

const publicApi = () => apiBaseUrl().replace(/\/$/, '') + '/api/v1/public/certificates';
const dateFormat = new Intl.DateTimeFormat('en-IN', { dateStyle: 'long', timeZone: 'UTC' });
type CertificateDetails = {
  certificateNumber: string;
  traineeName: string;
  documentsVerified?: boolean;
  training: string;
  issuer?: string | null;
  issueDate: string;
  status: string;
};

async function certificateDetails(token: string, signal: AbortSignal): Promise<CertificateDetails | null> {
  const response = await fetch(publicApi() + '/resolve', {
    method: 'POST', credentials: 'omit', cache: 'no-store', referrerPolicy: 'no-referrer', signal,
    headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
    body: JSON.stringify({ token }),
  });
  if (response.status === 404) return null;
  if (!response.ok) throw new Error('Could not check this certificate.');
  const result: ApiResponse<CertificateDetails> = await response.json();
  if (!result.success || !result.data) throw new Error('Could not check this certificate.');
  return result.data;
}

const statusText: Record<string, string> = {
  ISSUED: 'Valid and issued',
  REVOKED: 'Revoked',
  EXPIRED: 'Expired',
  SUPERSEDED: 'Superseded',
  REJECTED: 'Verification rejected',
};

export default function PublicCertificatePage() {
  const token = useLocation().hash.slice(1);
  const validLink = /^[0-9a-f]{48}$/.test(token);
  const query = useQuery({
    queryKey: ['public-certificate', token],
    queryFn: ({ signal }) => certificateDetails(token, signal),
    enabled: validLink, retry: false, gcTime: 0,
    refetchOnMount: 'always', refetchOnWindowFocus: 'always',
  });
  const details = query.data;

  return (
    <main className="min-h-screen bg-linear-to-br from-[#e8eff9] via-[#fbf8ee] to-[#e5f1ec] px-4 py-10 sm:py-16">
      <title>Certificate verification</title>
      <meta name="robots" content="noindex, nofollow, noarchive" />
      <meta name="referrer" content="strict-origin" />
      <div className="mx-auto max-w-2xl space-y-4">
        <h1 className="text-xl font-bold text-navy">Certificate verification</h1>
        {validLink && query.isPending ? <LoadingSpinner label="Checking certificate" />
          : query.isError ? <div role="alert" className="card space-y-3 p-5">
            <p>Could not check this certificate.</p>
            <button type="button" className="btn-secondary" onClick={() => void query.refetch()}>Retry</button>
          </div> : !details ? <div className="card p-5"><p>This certificate link is unavailable.</p></div>
            : <article className="overflow-hidden rounded-2xl border border-slate-200 bg-white shadow-lg">
              <header className="space-y-3 bg-navy p-5 text-white sm:p-7">
                <p className="text-sm text-slate-200">National Skill &amp; Placement Tracking Platform</p>
                <h2 className="wrap-anywhere text-2xl font-semibold">{details.traineeName}<DocumentVerifiedTick verified={details.documentsVerified} /></h2>
                <p className="wrap-anywhere text-sm text-slate-100">{details.training}</p>
              </header>
              <div className="space-y-5 p-5 sm:p-7">
                <p role="status" className={`inline-flex rounded-full px-3 py-1.5 text-sm font-semibold ${details.status === 'ISSUED'
                  ? 'bg-emerald-100 text-emerald-950' : 'bg-amber-100 text-amber-950'}`}>
                  {statusText[details.status] ?? 'Status unavailable'}
                </p>
                <dl className="grid gap-4 text-sm sm:grid-cols-2">
                  <div><dt className="text-slate-600">Certificate number</dt>
                    <dd className="wrap-anywhere font-semibold">{details.certificateNumber}</dd></div>
                  <div><dt className="text-slate-600">Issue date</dt>
                    <dd className="font-semibold"><time dateTime={details.issueDate}>{dateFormat.format(new Date(details.issueDate))}</time></dd></div>
                  <div><dt className="text-slate-600">Issuing body</dt>
                    <dd className="wrap-anywhere font-semibold">{details.issuer || 'Issuer not recorded'}</dd></div>
                </dl>
                {details.status === 'ISSUED' && <form method="post" target="_blank" rel="noopener"
                  action={publicApi() + '/pdf'}>
                  <input type="hidden" name="token" value={token} />
                  <button type="submit" className="btn-primary">View certificate PDF</button>
                </form>}
              </div>
            </article>}
      </div>
    </main>
  );
}
