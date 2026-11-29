import { useState, type ReactNode } from 'react';
import { useQuery, type UseQueryResult } from '@tanstack/react-query';
import { Link, useSearchParams } from 'react-router-dom';
import { getMisOptions, type MisFilters } from '@/api/misApi';
import {
  getMisOperations, getSpecializedCohort, getSpecializedOutcomes, getSpecializedOutreach,
  type OperationsScope,
} from '@/api/specializedAnalyticsApi';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingSpinner } from '@/components/feedback/LoadingSpinner';
import { useAuth } from '@/context/AuthContext';
import { MisExports } from './MisExports';
import { FilterStrip, loadFilters } from './MisFilters';
import { CleanlinessPanel, IncidentPanel, RiskPanels, SystemHealthPanel, WageDistributionsPanel } from './SpecializedCharts';
import { OutcomePanels, OutreachPanels } from './SpecializedQueryPanels';

const views = {
  outcomes: 'Retention, skills and attrition',
  outreach: 'Outreach and verification',
  cohorts: 'Wages and early warnings',
  operations: 'Data quality and operations',
} as const;
type View = keyof typeof views;

export default function SpecializedAnalyticsPage() {
  const { user, hasAuthority } = useAuth();
  const scope = { stateId: user?.stateId ?? undefined, districtId: user?.districtId ?? undefined };
  const scoped = scope.stateId != null || scope.districtId != null;
  const [params, setParams] = useSearchParams();
  const selected = params.get('view');
  const view = selected && Object.prototype.hasOwnProperty.call(views, selected) ? selected as View : 'outcomes';
  const report = `specialized-${view}` as const;
  const [operationsDays, setOperationsDays] = useState(30);
  const canViewDiagnostics = ['system.manage', 'ROLE_ADMIN', 'ROLE_super_admin'].some(hasAuthority);
  const options = useQuery({
    queryKey: ['government-mis', 'filters', user?.id], queryFn: ({ signal }) => getMisOptions(signal),
    staleTime: 300_000, retry: false,
  });
  const filters = options.data ? loadFilters(params, options.data, scope) : {};
  const location = { stateId: filters.stateId, districtId: filters.districtId };
  const dashboardParams = new URLSearchParams(params);
  dashboardParams.delete('view');
  const dashboardSearch = dashboardParams.toString();

  const update = (key: keyof MisFilters | 'view', value: string) => {
    const updated = new URLSearchParams(params);
    if (value) updated.set(key, value);
    else updated.delete(key);
    if (key === 'stateId') updated.delete('districtId');
    if (key === 'districtId' && value) {
      const district = options.data?.districts.find((item) => item.id === Number(value));
      if (district) updated.set('stateId', String(district.stateId));
    }
    setParams(updated, { replace: true });
  };

  return (
    <div className="mx-auto max-w-screen-2xl space-y-5">
      <header className="flex flex-wrap items-center justify-between gap-4 rounded-xl bg-navy px-5 py-6 text-white sm:px-7">
        <div>
          <Link to={{ pathname: '/analytics', search: dashboardSearch }} className="text-sm text-blue-100 underline">Executive analytics</Link>
          <h1 className="mt-1 text-2xl font-semibold sm:text-3xl">Specialized analytics &amp; MIS exports</h1>
        </div>
      </header>
      {options.isError && <ErrorState error={options.error} title="Unable to load MIS report options" onRetry={() => void options.refetch()} />}
      <MisExports filters={filters} options={options.data} scopedReportsOnly={scoped} defaultReport={report}
        operationsDays={operationsDays} />
      <nav className="flex flex-wrap gap-2" aria-label="Specialized analytics views">
        {Object.entries(views).map(([key, label]) => (
          <button key={key} type="button" className={view === key ? 'btn-primary' : 'btn-secondary'}
            aria-pressed={view === key} onClick={() => update('view', key)}>{label}</button>
        ))}
      </nav>
      {options.data ? (
        <>
          <FilterStrip options={options.data} filters={view === 'operations' ? location : filters}
            geographyOnly={view === 'operations'} scope={scope} setFilter={update}
            reset={() => setParams({ view }, { replace: true })}>
            {view === 'operations' && (
              <div>
                <label htmlFor="operations-period" className="form-label">Reporting period</label>
                <select id="operations-period" className="form-input" value={operationsDays}
                  onChange={(event) => setOperationsDays(Number(event.target.value))}>
                  <option value={7}>Last 7 days</option>
                  <option value={30}>Last 30 days</option>
                  <option value={90}>Last 90 days</option>
                </select>
              </div>
            )}
          </FilterStrip>
          {view === 'outcomes' && <Outcomes filters={filters} userId={user?.id} />}
          {view === 'outreach' && <Outreach filters={filters} userId={user?.id} />}
          {view === 'cohorts' && <CohortReports filters={filters} userId={user?.id} />}
          {view === 'operations' && <Operations filters={location} userId={user?.id}
            days={operationsDays} canViewDiagnostics={canViewDiagnostics} />}
        </>
      ) : options.isPending && <LoadingSpinner label="Loading reporting filters" />}
    </div>
  );
}

function QueryContent<T>({ query, label, children }: {
  query: UseQueryResult<T>; label: string; children: (data: T) => ReactNode;
}) {
  if (query.isError) return <ErrorState error={query.error} title={`Unable to load ${label}`} onRetry={() => void query.refetch()} />;
  return query.isPending ? <LoadingSpinner label={`Loading ${label}`} /> : <div className="space-y-4">{children(query.data)}</div>;
}

function Outcomes({ filters, userId }: { filters: MisFilters; userId?: number }) {
  const query = useQuery({ queryKey: ['specialized-analytics', 'outcomes', userId, filters],
    queryFn: ({ signal }) => getSpecializedOutcomes(filters, signal), retry: false,
    refetchOnWindowFocus: 'always', refetchOnMount: 'always' });
  return <QueryContent query={query} label="retention, skills and attrition">{(data) => <OutcomePanels {...data} />}</QueryContent>;
}

function Outreach({ filters, userId }: { filters: MisFilters; userId?: number }) {
  const query = useQuery({ queryKey: ['specialized-analytics', 'outreach', userId, filters],
    queryFn: ({ signal }) => getSpecializedOutreach(filters, signal), retry: false,
    refetchOnWindowFocus: 'always', refetchOnMount: 'always' });
  return <QueryContent query={query} label="outreach and verification">{(data) => <OutreachPanels {...data} />}</QueryContent>;
}

function CohortReports({ filters, userId }: { filters: MisFilters; userId?: number }) {
  const query = useQuery({ queryKey: ['specialized-analytics', 'cohorts', userId, filters],
    queryFn: ({ signal }) => getSpecializedCohort(filters, signal), retry: false,
    refetchOnWindowFocus: 'always', refetchOnMount: 'always' });
  return (
    <QueryContent query={query} label="wages and early warnings">{({ wages, exits, signals }) => (
      <>
        <WageDistributionsPanel wages={wages} />
        <RiskPanels {...exits} signals={signals} />
      </>
    )}</QueryContent>
  );
}

function Operations({ filters, userId, days, canViewDiagnostics }: {
  filters: OperationsScope; userId?: number; days: number; canViewDiagnostics: boolean;
}) {
  const query = useQuery({ queryKey: ['specialized-analytics', 'operations', userId, filters, days],
    queryFn: ({ signal }) => getMisOperations(filters, days, signal), retry: false,
    refetchOnWindowFocus: 'always', refetchOnMount: 'always' });
  return <QueryContent query={query} label="data quality and operations">{({ scorecard, health, incidents }) => (
    <>
      <CleanlinessPanel score={scorecard} />
      <SystemHealthPanel data={health} days={days} canViewDiagnostics={canViewDiagnostics} />
      <IncidentPanel data={incidents} />
    </>
  )}</QueryContent>;
}
