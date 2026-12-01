import { useQuery } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { getEmployerCompanyProfile, getEmployerPlacements, getEmployerVacancies } from '@/api/employerApi';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingSpinner } from '@/components/feedback/LoadingSpinner';
import { EmployerPageHeading } from './EmployerUi';

export function EmployerDashboardPage() {
  const profile = useQuery({ queryKey: ['employer', 'company-profile'],
    queryFn: ({ signal }) => getEmployerCompanyProfile(signal) });
  const company = profile.data;
  const vacancies = useQuery({
    queryKey: ['employer', 'vacancies', 0],
    queryFn: ({ signal }) => getEmployerVacancies(0, signal),
    enabled: profile.isSuccess,
  });
  const placements = useQuery({
    queryKey: ['employer', 'placements', 0],
    queryFn: ({ signal }) => getEmployerPlacements(0, signal),
    enabled: profile.isSuccess,
  });

  return (
    <div className="space-y-5">
      <EmployerPageHeading title="Employer portal" />
      {profile.isPending ? <LoadingSpinner label="Loading employer profile" /> : profile.isError ? (
        <ErrorState error={profile.error} title="Unable to load the employer profile" onRetry={() => void profile.refetch()} />
      ) : company && (
        <>
          <section className="card space-y-5" aria-labelledby="company-registration-details">
            <h2 id="company-registration-details" className="text-xl font-semibold text-navy">Company registration details</h2>
            <dl className="grid gap-x-6 gap-y-4 text-sm sm:grid-cols-2 lg:grid-cols-3">
              {([
                ['Company / Enterprise Name', company.companyName], ['CIN / Registration No.', company.registrationNumber], ['GSTIN', company.gstin],
                ['Contact Person', company.contactPerson], ['Contact Email', company.contactEmail], ['Phone', company.contactPhone],
                ['State or union territory', company.state], ['District', company.district], ['Username', company.username],
                ['Account Email', company.accountEmail],
              ]).map(([label, value]) => <div key={label} className="min-w-0">
                <dt className="text-slate-600">{label}</dt>
                <dd className="font-medium break-words">{value || 'Not provided'}</dd>
              </div>)}
            </dl>
          </section>
          <div className="grid gap-4 sm:grid-cols-2">
            {[
              { label: 'Job vacancies', path: 'vacancies', query: vacancies },
              { label: 'Candidate placements', path: 'placements', query: placements },
            ].map(({ label, path, query }) => (
              <Link key={path} to={`/employer/${path}`} className="card block space-y-2 border-l-4 border-l-navy hover:bg-slate-50 focus-visible:outline-2 focus-visible:outline-navy">
                <h3 className="text-sm font-medium text-slate-700">{label}</h3>
                <p className="text-2xl font-bold text-navy">
                  {query.isPending ? '…' : query.isError ? <span className="text-sm">Unavailable</span> : query.data.totalElements}
                </p>
              </Link>
            ))}
          </div>
        </>
      )}
    </div>
  );
}
