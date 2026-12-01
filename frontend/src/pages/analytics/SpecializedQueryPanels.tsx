import { useState, type ReactNode } from 'react';
import type { getSpecializedOutcomes, getSpecializedOutreach, Schema } from '@/api/specializedAnalyticsApi';
import { MisTable, Panel, Value, type Format, type TableColumn } from './MisUi';
import { matchKeywords } from '@/lib/keywordSearch';

type Outcomes = Awaited<ReturnType<typeof getSpecializedOutcomes>>;
type Outreach = Awaited<ReturnType<typeof getSpecializedOutreach>>;

function tableColumns<T>(name: TableColumn<T>, fields: [keyof T, string, Format?][]): TableColumn<T>[] {
  return [name, ...fields.map(([key, title, format]) => ({
    key: String(key), title, sortable: true, format: format ?? 'count',
    value: (row: T) => {
      const value = row[key];
      return typeof value === 'number' ? value : null;
    },
  }))];
}

function QueryTable<T>({ code, title, rows, columns, rowKey, sort, searchLabel, keywordSearch = false }: {
  code: string; title: string; rows: T[]; columns: TableColumn<T>[]; rowKey: (row: T) => string | number | undefined;
  sort?: string; searchLabel?: string; keywordSearch?: boolean;
}) {
  const [search, setSearch] = useState('');
  const term = search.trim().toLocaleLowerCase();
  const filtered = keywordSearch
    ? matchKeywords(rows, term, row => String(columns[0].value(row) ?? ''))
    : rows.filter(row => String(columns[0].value(row) ?? '').toLocaleLowerCase().includes(term));
  return (
    <Panel code={code} title={title}>
      {searchLabel && rows.length > 0 && (
        <div className="max-w-65">
          <label className="form-label" htmlFor={`search-${code}`}>{searchLabel}</label>
          <input id={`search-${code}`} type="search" className="form-input" value={search} onChange={(event) => setSearch(event.target.value)} />
        </div>
      )}
      <MisTable key={term} title={title} rows={filtered} columns={columns} rowKey={rowKey} initialSort={sort} />
    </Panel>
  );
}

export function MetricTiles({ metrics }: { metrics: { label: string; value: ReactNode }[] }) {
  return (
    <dl className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
      {metrics.map(({ label, value }) => (
        <div key={label} className="rounded-lg border border-slate-200 bg-slate-50 p-3">
          <dt className="text-sm text-slate-600">{label}</dt>
          <dd className="mt-1.5 text-xl font-semibold tabular-nums text-navy">{value}</dd>
        </div>
      ))}
    </dl>
  );
}

type Gap = Schema['JobGoalSkillGap'];
const gapColumns = tableColumns<Gap>({ key: 'skill', title: 'Skill', sortable: true, value: (row) => row.skill }, [
  ['trainees', 'Trainees with a gap'], ['missingLevels', 'Level unrecorded'], ['belowRequiredLevels', 'Below required level'],
]);
type Coverage = Schema['EmploymentFollowupCoverage'];
const coverageColumns = tableColumns<Coverage>({
  key: 'source', title: 'Assignment source', value: (row) => row.source === 'AUTOMATIC' ? 'Automatic' : 'Staff assigned',
}, [
  ['scheduled', 'Scheduled'], ['due', 'Open and due'], ['completed', 'Completed'],
]);

type Demand = Schema['VacancySkillDemand'];
const demandColumns: TableColumn<Demand>[] = [
  { key: 'skill', title: 'Skill', sortable: true, value: row => row.skill },
  { key: 'role', title: 'Job role', sortable: true, value: row => row.role },
  { key: 'sector', title: 'Sector', sortable: true, value: row => row.sector },
  { key: 'state', title: 'State', sortable: true, value: row => row.state },
  { key: 'district', title: 'District', sortable: true, value: row => row.district },
  { key: 'postings', title: 'Open job postings', sortable: true, format: 'count', value: row => row.postings },
  { key: 'openings', title: 'Advertised openings', sortable: true, format: 'count', value: row => row.openings },
  { key: 'upcomingBatches', title: 'Upcoming local batches', sortable: true, format: 'count', value: row => row.upcomingBatches },
];

function EmployerSkillDemand({ rows }: { rows: Demand[] }) {
  const [search, setSearch] = useState('');
  const matches = matchKeywords(rows, search, row => [row.skill, row.role, row.sector, row.state, row.district].join(' '));
  return (
    <section className="card min-w-0 space-y-4 p-4 sm:p-5" aria-labelledby="mis-vacancy-skill-demand">
      <h2 className="section-title" id="mis-vacancy-skill-demand">Employer skill demand and local training</h2>
      <p className="text-sm text-slate-600">Shows currently open vacancies by posting date, sector and work location. Upcoming batches are matched by skill and district. One posting or batch can appear under multiple skills.</p>
      <label className="form-label max-w-sm">Search demand by skill, role or location
        <input type="search" className="form-input" value={search} onChange={event => setSearch(event.target.value)} />
      </label>
      <MisTable key={search} title="Employer skill demand and local training" rows={matches} columns={demandColumns}
        rowKey={row => `${row.skillId}-${row.roleId}-${row.districtId}`} initialSort="postings" />
    </section>
  );
}

type Priority = Schema['TrainingPriority'];
const priorityColumns: TableColumn<Priority>[] = [
  { key: 'skill', title: 'Skill', sortable: true, value: row => row.skill },
  { key: 'state', title: 'State', sortable: true, value: row => row.state },
  { key: 'district', title: 'District', sortable: true, value: row => row.district },
  { key: 'traineesWithGap', title: 'Trainees with a gap', sortable: true, format: 'count', value: row => row.traineesWithGap },
  { key: 'postings', title: 'Open job postings', sortable: true, format: 'count', value: row => row.postings },
  { key: 'openings', title: 'Advertised openings', sortable: true, format: 'count', value: row => row.openings },
  { key: 'upcomingBatches', title: 'Upcoming batches with seats', sortable: true, format: 'count', value: row => row.upcomingBatches },
  { key: 'action', title: 'Suggested action', value: row => row.upcomingBatches ? 'Review upcoming batches' : 'Consider planning a batch' },
];

function TrainingPriorities({ rows }: { rows: Priority[] }) {
  const [search, setSearch] = useState('');
  const matches = matchKeywords(rows, search, row => [row.skill, row.state, row.district].join(' '));
  return (
    <section className="card min-w-0 space-y-4 p-4 sm:p-5" aria-labelledby="mis-training-priorities">
      <h2 className="section-title" id="mis-training-priorities">District training priorities</h2>
      <p className="text-sm text-slate-600">Compare trainees’ skill gaps with open vacancies and upcoming local batches that have seats.</p>
      <label className="form-label max-w-sm">Search priorities by skill or location
        <input type="search" className="form-input" value={search} onChange={event => setSearch(event.target.value)} />
      </label>
      <MisTable key={search} title="District training priorities" rows={matches} columns={priorityColumns}
        rowKey={row => `${row.skillId}-${row.districtId}`} />
    </section>
  );
}

type Unemployment = Schema['ScopedUnemploymentReason'];
const unemploymentColumns = tableColumns<Unemployment>({ key: 'reason', title: 'Reason', value: (row) => row.reason, sortable: true }, [
  ['periods', 'Recorded periods'], ['trainees', 'Trainees'], ['averageDays', 'Average duration', 'days'],
]);

type Exit = Schema['ScopedEmploymentExit'];
const exitColumns = tableColumns<Exit>({ key: 'reason', title: 'Exit reason', value: (row) => row.reason, sortable: true }, [
  ['events', 'Exit events'], ['trainees', 'Trainees'],
]);
exitColumns.splice(1, 0, { key: 'nature', title: 'Separation type', value: (row) => row.nature, sortable: true });

export function OutcomePanels({ retention, followups, skillGaps, vacancySkillDemand, trainingPriorities, trainingChoices, unemployment, unemploymentReasons,
  exitReasons, separations }: Outcomes) {
  return (
    <>
      <Panel code="Q12" title="Post-training employment retention">
        <p className="text-sm text-slate-600">The clock starts on the joining date of a wage job attributed to the trainee’s primary completed training. Each eligible trainee counts once per milestone.</p>
        <ol className="grid gap-3 sm:grid-cols-3" aria-label="Retention by milestone">
          {(retention ?? []).map((milestone) => (
            <li key={milestone.months} className="space-y-2 rounded-lg border border-slate-200 bg-slate-50 p-4">
              <h3 className="font-semibold text-navy">{milestone.months} months</h3>
              <p className="text-xl font-semibold tabular-nums"><Value value={milestone.ratePct} format="percent" noData /></p>
              <p className="text-sm text-slate-600"><Value value={milestone.retainedTrainees} /> retained of <Value value={milestone.eligibleTrainees} /> eligible</p>
              {milestone.ratePct != null && <div className="h-2 rounded bg-slate-200" aria-hidden="true">
                <div className="h-2 rounded bg-cyan-800" style={{ width: `${milestone.ratePct}%` }} />
              </div>}
            </li>
          ))}
        </ol>
        <section className="space-y-2" aria-labelledby="mis-employment-followup-coverage">
          <h3 className="font-semibold text-navy" id="mis-employment-followup-coverage">Employment follow-up surveys</h3>
          <p className="text-sm text-slate-600">Automatic surveys use the earlier six-month milestone from last attendance or the last completed follow-up.</p>
          <MisTable title="Employment follow-up surveys" rows={followups ?? []} columns={coverageColumns} rowKey={(row) => row.source} />
        </section>
      </Panel>
      <QueryTable code="Q13" title="Current skill gaps for desired jobs" rows={skillGaps ?? []}
        columns={gapColumns} rowKey={(row) => row.skillId} sort="trainees" searchLabel="Search skills" keywordSearch />
      <EmployerSkillDemand rows={vacancySkillDemand ?? []} />
      <TrainingPriorities rows={trainingPriorities ?? []} />
      <Panel code="Q14" title="Trainee choices on suggested training">
        <MetricTiles metrics={[
          { label: 'Marked interested', value: <Value value={trainingChoices?.interested} /> },
          { label: 'Dismissed', value: <Value value={trainingChoices?.dismissed} /> },
          { label: 'Interested and enrolled', value: <Value value={trainingChoices?.interestedAndEnrolled} /> },
        ]} />
      </Panel>
      <Panel code="Q15" title="Unemployment and re-employment">
        <p className="text-sm text-slate-600">Current status includes trainee updates. Duration and re-employment use recorded unemployment periods.</p>
        <MetricTiles metrics={[
          { label: 'Currently recorded as unemployed', value: <Value value={unemployment?.currentTrainees} /> },
          { label: 'Recorded unemployment periods', value: <Value value={unemployment?.periods} /> },
          { label: 'Periods with re-employment', value: <Value value={unemployment?.reemployedPeriods} /> },
          { label: 'Average duration', value: <Value value={unemployment?.averageDays} format="days" noData /> },
          { label: 'Re-employment rate', value: <Value value={unemployment?.reemploymentRatePct} format="percent" noData /> },
        ]} />
      </Panel>
      <QueryTable code="Q16" title="Reasons for recorded unemployment" rows={unemploymentReasons ?? []}
        columns={unemploymentColumns} rowKey={(row) => row.reason} sort="periods" searchLabel="Search unemployment reasons" />
      <QueryTable code="Q17" title="Employment exit reasons" rows={exitReasons ?? []}
        columns={exitColumns} rowKey={(row) => `${row.reason}-${row.nature}`} sort="events" searchLabel="Search exit reasons" />
      <Panel code="Q18" title="Voluntary and involuntary separations">
        <MetricTiles metrics={[
          { label: 'Voluntary exits', value: <Value value={separations?.voluntary} /> },
          { label: 'Involuntary exits', value: <Value value={separations?.involuntary} /> },
          { label: 'Other or unclassified exits', value: <Value value={separations?.other} /> },
        ]} />
      </Panel>
    </>
  );
}

type Assignment = Schema['OutreachAssignmentCounts'];
const assignmentColumns = tableColumns<Assignment>({
  key: 'source', title: 'Assignment source', value: (row) => row.source === 'AUTOMATIC' ? 'Automatic' : 'Staff assigned',
}, [
  ['scheduled', 'Scheduled'], ['due', 'Open and due'], ['upcoming', 'Upcoming'], ['completed', 'Completed'],
  ['unavailable', 'Unavailable'], ['cancelled', 'Cancelled'],
]);

type Survey = Schema['OutreachSurveyCounts'];
const surveyColumns = tableColumns<Survey>({
  key: 'purpose', title: 'Survey purpose', value: (row) => row.purpose, sortable: true,
}, [
  ['assigned', 'Assigned'], ['due', 'Open and due'], ['assignedSubmitted', 'Assigned surveys submitted'],
  ['directSubmitted', 'Direct submissions'],
]);

export function OutreachPanels({ followups, surveys, directJobs }: Outreach) {
  return (
    <>
      <Panel code="Q19" title="Employment follow-up assignments">
        <p className="text-sm text-slate-600">Availability uses the trainee’s follow-up consent and the survey’s open dates. Cancelled assignments have their own count.</p>
        <MisTable title="Employment follow-up assignments" rows={followups ?? []}
          columns={assignmentColumns} rowKey={(row) => row.source} />
      </Panel>
      <QueryTable code="Q20" title="Survey submissions by purpose" rows={surveys ?? []}
        columns={surveyColumns} rowKey={(row) => row.purposeCode} sort="assigned" searchLabel="Search survey purposes" />
      <Panel code="Q21" title="Employment records by source">
        <MetricTiles metrics={[
          { label: 'Trainee-reported jobs', value: <Value value={directJobs?.traineeReported} /> },
          { label: 'Employer-confirmed jobs', value: <Value value={directJobs?.employerConfirmed} /> },
        ]} />
      </Panel>
    </>
  );
}
