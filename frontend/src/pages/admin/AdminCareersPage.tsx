import { DocumentVerifiedTick } from '@/components/trainee/DocumentVerifiedTick';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect, useRef, useState, type FormEvent } from 'react';
import {
  confirmCareerUnemployment, listCareerCandidates, getCareerExitOptions,
  getCareerHistory,
  type CareerHistory, type EmploymentPeriod,
} from '@/api/careerApi';
import { getRegistrationReferenceData } from '@/api/registrationApi';
import { getTraineeSkillGapProfile } from '@/api/traineeApi';
import { careerDate, RetentionPanel, SkillGapInsights } from '@/components/career/CareerInsights';
import { ReportedCareer } from '@/components/career/ReportedCareer';
import { StaffCareerSkills } from '@/components/career/CareerSkillsPanel';
import { Modal } from '@/components/common/Modal';
import { StateDistrictFields } from '@/components/common/StateDistrictFields';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingSpinner } from '@/components/feedback/LoadingSpinner';
import { useAuth } from '@/context/AuthContext';
import { CandidateFollowups } from './CandidateFollowups';

export function AdminCareersPage() {
  const { user, hasAnyRole, hasAuthority } = useAuth();
  const canManageEmployment = hasAnyRole(['ROLE_super_admin', 'ROLE_government_admin']) && hasAuthority('employment.manage');
  const [search, setSearch] = useState('');
  const [term, setTerm] = useState('');
  const [page, setPage] = useState(0);
  const [location, setLocation] = useState({ stateId: 0, districtId: 0 });
  const [traineeId, setTraineeId] = useState<number>();
  const workbench = useRef<HTMLElement>(null);
  const assignedState = user?.stateId ?? 0;
  const assignedDistrict = user?.districtId ?? 0;
  const reference = useQuery({ queryKey: ['registration', 'reference-data'], queryFn: getRegistrationReferenceData });
  const params = { page, search: term || undefined, stateId: location.stateId || undefined, districtId: location.districtId || undefined };
  const results = useQuery({
    queryKey: ['career', 'directory', user?.id, params],
    queryFn: ({ signal }) => listCareerCandidates(params, signal),
    retry: false,
  });
  const directory = results.data;

  useEffect(() => {
    if (traineeId) workbench.current?.focus();
  }, [traineeId]);

  useEffect(() => {
    if (directory && page >= directory.totalPages && page > 0) {
      setPage(Math.max(0, directory.totalPages - 1));
    }
  }, [directory, page]);

  function submitSearch(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const next = search.trim();
    if (next.length === 1) return;
    if (page === 0 && next === term) void results.refetch();
    setTerm(next);
    setPage(0);
    setTraineeId(undefined);
  }

  function filterLocation(stateId: number, districtId: number) {
    setLocation({ stateId: assignedState ? 0 : stateId, districtId });
    setPage(0);
    setTraineeId(undefined);
  }

  function turnPage(next: number) {
    setPage(next);
    setTraineeId(undefined);
  }

  return (
    <div className="space-y-5">
      <header>
        <h1 className="page-title">Career progression</h1>
        <p className="mt-1 text-sm text-slate-600">Browse trainees and review their employment, wages, and skill gaps.</p>
      </header>
      <section className="card space-y-4 p-4 sm:p-5" aria-labelledby="career-directory-heading">
        <h2 id="career-directory-heading" className="section-title">Trainee directory</h2>
        <form onSubmit={submitSearch} className="grid items-end gap-3 sm:grid-cols-2 xl:grid-cols-[2fr_1fr_1fr_auto]">
          <div className="min-w-0">
            <label className="form-label" htmlFor="career-candidate-search">Candidate name or registration number</label>
            <input id="career-candidate-search" className="form-input" value={search}
              onChange={(event) => setSearch(event.target.value)} maxLength={160} />
          </div>
          <StateDistrictFields prefix="career-location" reference={reference.data ?? null}
            stateId={assignedState || location.stateId} districtId={assignedDistrict || location.districtId}
            stateLocked={Boolean(assignedState)} disabled={!reference.data || Boolean(assignedDistrict)}
            statePlaceholder="All states and union territories" districtPlaceholder="All districts" onChange={filterLocation} />
          <button type="submit" className="btn-primary" disabled={search.trim().length === 1}>Search candidates</button>
        </form>
        {reference.isError && <ErrorState error={reference.error} title="Unable to load locations" onRetry={() => void reference.refetch()} />}
        {results.isPending ? <LoadingSpinner label="Loading trainees" /> : results.isError ? (
          <ErrorState error={results.error} title="Unable to load trainees" onRetry={() => void results.refetch()} />
        ) : directory && directory.content.length === 0 ? (
          <p className="text-sm text-slate-600" role="status">No trainees match the selected filters.</p>
        ) : directory && (
          <>
            <div className="overflow-x-auto rounded-lg border border-slate-200">
              <table className="w-full text-left text-sm" aria-label="Trainee directory">
                <thead className="bg-slate-50 text-slate-700">
                  <tr>{['Name', 'Registration number', 'State or union territory', 'District', 'Current employment status'].map(label => (
                    <th key={label} scope="col" className="px-4 py-3 font-semibold">{label}</th>
                  ))}</tr>
                </thead>
                <tbody className="divide-y divide-slate-200">
                  {directory.content.map(({ candidate, state, district }) => (
                    <tr key={candidate.id} className={`cursor-pointer hover:bg-slate-50 ${traineeId === candidate.id ? 'bg-navy-50' : ''}`}
                      onClick={() => setTraineeId(candidate.id)}>
                      <th scope="row" className="px-4 py-3 font-semibold text-navy">
                        <button type="button" className="rounded text-left underline focus-visible:outline-2" aria-pressed={traineeId === candidate.id}
                          aria-label={`${candidate.name} · ${candidate.registrationNumber}`}>
                          {candidate.name}
                        </button><DocumentVerifiedTick verified={candidate.documentsVerified} />
                      </th>
                      <td className="px-4 py-3">{candidate.registrationNumber}</td>
                      <td className="px-4 py-3">{state}</td>
                      <td className="px-4 py-3">{district}</td>
                      <td className="px-4 py-3">{candidate.status}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <nav className="flex flex-wrap items-center justify-between gap-3 text-sm" aria-label="Trainee directory pages">
              <span role="status">Showing {directory.page * directory.size + 1}–{directory.page * directory.size + directory.content.length} of {directory.totalElements} trainees</span>
              {directory.totalPages > 1 && <div className="flex items-center gap-3">
                <button type="button" className="btn-secondary" disabled={!directory.hasPrevious} onClick={() => turnPage(page - 1)}>Previous</button>
                <span>Page {directory.page + 1} of {directory.totalPages}</span>
                <button type="button" className="btn-secondary" disabled={!directory.hasNext} onClick={() => turnPage(page + 1)}>Next</button>
              </div>}
            </nav>
          </>
        )}
      </section>
      {traineeId ? (
        <section ref={workbench} tabIndex={-1} aria-label="Candidate career record" className="scroll-mt-24 rounded-lg focus-visible:outline-2">
          <CandidateWorkbench key={traineeId} traineeId={traineeId} canManageEmployment={canManageEmployment} />
        </section>
      ) : (
        <p className="rounded-lg border border-dashed border-slate-300 p-6 text-sm text-slate-600">Select a candidate to open their career record.</p>
      )}
    </div>
  );
}

function CandidateWorkbench({ traineeId, canManageEmployment }: { traineeId: number; canManageEmployment: boolean }) {
  const [employmentId, setEmploymentId] = useState<number>();
  const [confirmingUnemployment, setConfirmingUnemployment] = useState(false);
  const [notice, setNotice] = useState('');
  const queryClient = useQueryClient();
  const { hasAuthority } = useAuth();
  const canManageSurveys = canManageEmployment && hasAuthority('survey.manage');
  const canManageRemediation = hasAuthority('assessment.manage') || hasAuthority('enrollment.manage');
  const history = useQuery({
    queryKey: ['career', 'history', traineeId],
    queryFn: ({ signal }) => getCareerHistory(traineeId, signal),
    retry: false,
    refetchOnWindowFocus: 'always',
    refetchInterval: canManageSurveys ? 10_000 : false,
  });
  const latestSubmissionId = history.data?.reportedUpdate?.submissionId;
  useEffect(() => {
    void queryClient.invalidateQueries({ queryKey: ['career', 'candidate-surveys', traineeId] });
  }, [latestSubmissionId, queryClient, traineeId]);

  if (history.isPending) return <LoadingSpinner label="Loading career history" />;
  if (history.isError) return <ErrorState error={history.error} title="Unable to load career history" onRetry={() => void history.refetch()} />;

  const { candidate, employments, exitEvents, unemploymentEvents } = history.data;
  const employment = employments.find((item) => item.id === employmentId) ?? employments[0];
  const recordedExit = exitEvents.find((event) => event.employmentId === employment?.id);
  const canLogUnemployment = recordedExit?.separationDate && employment
    && unemploymentCanStart(history.data, employment, recordedExit.separationDate);

  function afterUnemploymentConfirmation() {
    setConfirmingUnemployment(false);
    setNotice('Unemployment confirmed for the recorded exit.');
    void queryClient.invalidateQueries({ queryKey: ['career', 'directory'] });
    void queryClient.invalidateQueries({ queryKey: ['career', 'history', traineeId] });
    void queryClient.invalidateQueries({ queryKey: ['career', 'retention', employment?.id] });
  }

  return (
    <div className="min-w-0 space-y-5">
      <header className="card flex flex-wrap items-center justify-between gap-3 border-l-4 border-l-navy p-4">
        <div>
          <p className="text-xs font-medium text-slate-600">{candidate.registrationNumber}</p>
          <h2 className="text-xl font-semibold text-navy">{candidate.name}<DocumentVerifiedTick verified={candidate.documentsVerified} /></h2>
        </div>
        {!history.data.reportedUpdate && <div className="text-sm">
          <p className="text-xs text-slate-600">Current employment status</p>
          <strong className={candidate.statusCode === 'UNEMPLOYED' ? 'badge-warning' : 'badge bg-navy-50 text-navy'}>{candidate.status}</strong>
        </div>}
      </header>
      {history.data.reportedUpdate && <ReportedCareer update={history.data.reportedUpdate} />}
      <StaffCareerSkills traineeId={traineeId} />
      {notice && <p className="rounded-md bg-emerald-50 p-3 text-sm text-emerald-900" role="status">{notice}</p>}
      <section className="card space-y-4 p-4 sm:p-5" aria-labelledby="career-employment-heading">
        <h2 id="career-employment-heading" className="section-title">Employment and retention</h2>
        {!employment ? <p className="text-sm text-slate-600">No employment periods are linked to this candidate.</p> : (
          <>
            <div className="flex flex-wrap items-end gap-3">
              <div className="min-w-0 flex-1">
                <label className="form-label" htmlFor="career-employment">Employment period</label>
                <select id="career-employment" className="form-input" value={employment.id} onChange={(event) => setEmploymentId(Number(event.target.value))}>
                  {employments.map((item) => (
                    <option key={item.id} value={item.id}>{[item.role, item.employer, careerDate(item.startDate), item.number].filter(Boolean).join(' · ')}</option>
                  ))}
                </select>
              </div>
              {canManageEmployment && canLogUnemployment && <button type="button" className="btn-secondary" onClick={() => setConfirmingUnemployment(true)}>Confirm unemployment</button>}
            </div>
            <div className="flex flex-wrap gap-x-4 gap-y-1 text-sm text-slate-700">
              <span>{careerDate(employment.startDate)}{employment.endDate ? ` to ${careerDate(employment.endDate)}` : ''}</span>
              <strong>{employment.status}</strong>
              {recordedExit && <span>{recordedExit.separationNatureName} · {recordedExit.employmentExitReasonName}</span>}
            </div>
            <RetentionPanel employmentId={employment.id} />
          </>
        )}
      </section>
      <section className="card space-y-3 p-4 sm:p-5" aria-labelledby="career-unemployment-heading">
        <h2 id="career-unemployment-heading" className="section-title">Unemployment periods</h2>
        {unemploymentEvents.length === 0 ? <p className="text-sm text-slate-600">No unemployment periods have been recorded.</p> : (
          <ul className="space-y-2">
            {unemploymentEvents.map((event) => (
              <li key={event.id} className="flex flex-wrap justify-between gap-2 rounded-md border p-3 text-sm">
                <div>
                  <p className="font-semibold">{event.unemploymentReasonName}</p>
                  <p className="text-slate-600">{careerDate(event.startDate)}{event.endDate ? ` to ${careerDate(event.endDate)}` : ''}</p>
                </div>
                <div className="text-xs text-slate-600"><strong>{event.isCurrent ? 'Current' : 'Closed'}</strong> · {event.recordVerificationStatusName}</div>
              </li>
            ))}
          </ul>
        )}
      </section>
      {canManageRemediation && <RemediationWorkbench traineeId={traineeId} />}
      {canManageSurveys && <CandidateFollowups traineeId={traineeId} />}
      {employment && confirmingUnemployment && (
        <UnemploymentDialog employment={employment}
          onClose={() => setConfirmingUnemployment(false)} onSaved={afterUnemploymentConfirmation} />
      )}
    </div>
  );
}

function unemploymentCanStart(history: CareerHistory, employment: EmploymentPeriod, separationDate: string) {
  return !history.unemploymentEvents.some((event) => event.isCurrent || event.precedingEmploymentId === employment.id
    || (event.startDate && event.startDate >= separationDate))
    && !history.employments.some((item) => item.id !== employment.id
      && (!item.endDate || item.endDate > separationDate));
}

function UnemploymentDialog({ employment, onClose, onSaved }: {
  employment: EmploymentPeriod;
  onClose: () => void;
  onSaved: () => void;
}) {
  const options = useQuery({ queryKey: ['career', 'exit-options'], queryFn: ({ signal }) => getCareerExitOptions(signal), retry: false });
  const save = useMutation({
    mutationFn: (data: FormData) => {
      const remarks = String(data.get('remarks') ?? '').trim() || undefined;
      return confirmCareerUnemployment(employment.id, Number(data.get('unemploymentReasonId')), remarks);
    },
    onSuccess: onSaved,
  });
  return (
    <Modal open onClose={() => { if (!save.isPending) onClose(); }} title="Confirm unemployment">
      <form className="space-y-4 p-6" onSubmit={(event) => { event.preventDefault(); save.mutate(new FormData(event.currentTarget)); }}>
        <p className="text-sm text-slate-700">{[employment.role, employment.employer, employment.number].filter(Boolean).join(' · ')}</p>
        {options.isPending && <LoadingSpinner label="Loading unemployment reasons" />}
        {options.isError && <ErrorState error={options.error} title="Unable to load unemployment reasons" onRetry={() => void options.refetch()} />}
        {options.data && (
          <>
            <label className="form-label">Unemployment reason
              <select name="unemploymentReasonId" className="form-input" defaultValue="" required>
                <option value="">Select a reason</option>
                {options.data.unemploymentReasons.map((reason) => <option key={reason.id} value={reason.id}>{reason.name}</option>)}
              </select>
            </label>
            <label className="form-label">Remarks (optional)
              <textarea name="remarks" className="form-input" rows={3} maxLength={500} />
            </label>
          </>
        )}
        {save.isError && <ErrorState error={save.error} title="Unable to save the career update" />}
        <div className="flex flex-wrap justify-end gap-2">
          <button type="button" className="btn-secondary" onClick={onClose} disabled={save.isPending}>Cancel</button>
          <button type="submit" className="btn-primary" disabled={!options.data || save.isPending}>
            {save.isPending ? 'Saving…' : 'Start unemployment period'}
          </button>
        </div>
      </form>
    </Modal>
  );
}

function RemediationWorkbench({ traineeId }: { traineeId: number }) {
  const profile = useQuery({
    queryKey: ['trainee', 'skillgap', traineeId],
    queryFn: () => getTraineeSkillGapProfile(traineeId),
    retry: false,
    refetchOnWindowFocus: 'always',
  });

  return (
    <section className="card space-y-4 p-4 sm:p-5" aria-label="Recorded skill gap assessments">
      <h2 className="section-title">Recorded skill gap assessments</h2>
      {profile.isPending ? <LoadingSpinner label="Loading skill gap profile" /> : profile.isError ? (
        <ErrorState error={profile.error} title="Unable to load skill gap profile" onRetry={() => void profile.refetch()} />
      ) : <>
        <SkillGapInsights profile={profile.data} />
        {Boolean(profile.data.recommendations?.length) && <ul className="space-y-2">
          {profile.data.recommendations?.map(recommendation => <li key={recommendation.id} className="rounded border p-3 text-sm">
            <strong>{recommendation.recommendedCourseName || recommendation.recommendedSkillName || 'Training recommendation'}</strong>
            <p>{recommendation.status === 'DECLINED' ? 'Declined' : recommendation.isAcceptedFlag ? 'Trainee interested' : 'Suggested'}</p>
          </li>)}
        </ul>}
      </>}
    </section>
  );
}
