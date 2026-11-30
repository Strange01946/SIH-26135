import { useQuery } from '@tanstack/react-query';
import type { MisFilters } from '@/api/misApi';
import { getRecruitmentCounts } from '@/api/recruitmentApi';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingSpinner } from '@/components/feedback/LoadingSpinner';

export function RecruitmentReport({ filters }: { filters: MisFilters }) {
  const query = useQuery({
    queryKey: ['government-mis', 'recruitment', filters],
    queryFn: ({ signal }) => getRecruitmentCounts(filters, signal),
    refetchOnWindowFocus: 'always',
  });
  return <section className="card space-y-4">
    <div>
      <h2 className="section-title">Recruitment outcomes</h2>
      <p className="text-sm text-slate-700">Applications are grouped by application date and the trainee’s location. Training filters use the completed training linked to the application.</p>
    </div>
    {query.isPending ? <LoadingSpinner label="Loading recruitment outcomes" />
      : query.isError ? <ErrorState error={query.error} title="Unable to load recruitment outcomes" onRetry={() => void query.refetch()} />
        : <>
          <dl className="grid grid-cols-2 gap-3 md:grid-cols-5">
            {[
              ['Applications', query.data.applications], ['Offers sent', query.data.offers], ['Offers accepted', query.data.accepted],
              ['Actual joinings', query.data.joined], ['Expired offers', query.data.expired],
            ].map(([label, value]) => <div className="rounded-lg bg-slate-100 p-3" key={label}>
              <dt className="text-sm">{label}</dt>
              <dd className="text-xl font-bold text-navy">{value.toLocaleString('en-IN')}</dd>
            </div>)}
          </dl>
          {query.data.rounds.length > 0 && <div className="overflow-x-auto">
            <table className="w-full text-left text-sm">
              <caption className="sr-only">Recorded outcomes by recruitment round</caption>
              <thead><tr className="border-b"><th scope="col" className="p-2">Round</th><th scope="col" className="p-2">Passed</th>
                <th scope="col" className="p-2">Rejected</th><th scope="col" className="p-2">Withdrawn</th><th scope="col" className="p-2">No-show</th></tr></thead>
              <tbody>{query.data.rounds.map((row, i) => <tr key={`${row.name}-${i}`} className="border-b last:border-0">
                <th scope="row" className="p-2 font-medium">{row.name}</th>
                <td className="p-2">{row.passed}</td><td className="p-2">{row.rejected}</td>
                <td className="p-2">{row.withdrawn}</td><td className="p-2">{row.noShow}</td>
              </tr>)}</tbody>
            </table>
          </div>}
        </>}
  </section>;
}
