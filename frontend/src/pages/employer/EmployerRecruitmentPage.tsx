import { DocumentVerifiedTick } from '@/components/trainee/DocumentVerifiedTick';
import { useState, type FormEvent } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link, useParams } from 'react-router-dom';
import {
  advanceRound, closeVacancy, confirmJoining, editVacancy, getRecruitmentWorkspace, getResume,
  markDidNotJoin, saveRoundResult, sendOffer, setVacancyPaused, type Application, type Outcome, type Vacancy,
} from '@/api/recruitmentApi';
import { Modal } from '@/components/common/Modal';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingSpinner } from '@/components/feedback/LoadingSpinner';
import { DownloadRecruitmentPdf, RoundHistory, VacancyDetails } from '@/components/recruitment/RecruitmentDetails';
import { RecruitmentHistory } from '@/components/recruitment/RecruitmentHistory';
import { EmployerFormError, EmployerPageHeading, EmployerSelect, formatPay, indiaToday, showStatus, useEmployerReferences } from './EmployerUi';
import { VacancyMatches } from './VacancyMatches';

export default function EmployerRecruitmentPage() {
  const posting = Number(useParams().postingId);
  const [round, setRound] = useState<number>();
  const [editing, setEditing] = useState(false);
  const [closing, setClosing] = useState(false);
  const client = useQueryClient();
  const workspace = useQuery({
    queryKey: ['recruitment', 'workspace', posting, round],
    queryFn: ({ signal }) => getRecruitmentWorkspace(posting, round, signal),
    refetchInterval: 15_000,
  });
  const refresh = async () => {
    await Promise.all([
      client.invalidateQueries({ queryKey: ['recruitment', 'workspace', posting] }),
      client.invalidateQueries({ queryKey: ['employer', 'vacancies'] }),
      client.invalidateQueries({ queryKey: ['employer', 'placements'] }),
    ]);
  };
  const change = useMutation({
    mutationFn: ({ action, vacancy }: { action: 'advance' | 'pause' | 'resume' | 'close'; vacancy: Vacancy }) => {
      if (action === 'advance') return advanceRound(posting, vacancy.currentRound);
      if (action === 'close') return closeVacancy(posting);
      return setVacancyPaused(posting, action === 'pause');
    },
    onSuccess: async () => {
      setRound(undefined);
      setClosing(false);
      await refresh();
    },
  });
  const edit = useMutation({
    mutationFn: (data: FormData) => editVacancy(posting, {
      title: String(data.get('title') ?? '').trim(),
      description: String(data.get('description') ?? '').trim(),
      closingDate: String(data.get('closingDate') ?? '') || undefined,
    }),
    onSuccess: async () => { setEditing(false); await refresh(); },
  });

  if (workspace.isPending) return <LoadingSpinner label="Loading recruitment workspace" />;
  if (workspace.isError) return <ErrorState error={workspace.error} title="Unable to load recruitment"
    onRetry={() => void workspace.refetch()} />;
  const { vacancy, candidates } = workspace.data;
  const active = round === undefined || round === vacancy.currentRound;
  const intake = vacancy.stage === 'INTAKE' || vacancy.stage === 'PAUSED';
  const pendingResults = vacancy.stage === 'SELECTION'
    ? candidates.filter(candidate => candidate.canReview && !candidate.results.some(result => result.round === vacancy.currentRound)).length
    : 0;
  const currentName = vacancy.rounds.find(item => item.number === vacancy.currentRound)?.name;
  const roundLabel = active
    ? vacancy.stage === 'OFFERING' ? 'Final selection and offers' : currentName ?? 'Applications'
    : round === 0 ? 'All applications' : vacancy.rounds.find(item => item.number === round)?.name ?? 'Round history';

  return <div className="space-y-5">
    <EmployerPageHeading title={vacancy.title}>
      <Link to="/employer/vacancies" className="btn-secondary">Back to vacancies</Link>
    </EmployerPageHeading>
    <section className="card space-y-3">
      <div className="flex flex-wrap justify-between gap-3">
        <h2 className="text-lg font-semibold text-navy">Vacancy and intake</h2>
        <span className="badge-info">{intake && !vacancy.canApply && vacancy.stage === 'INTAKE' ? 'Intake ended' : showStatus(vacancy.stage)}</span>
      </div>
      <details><summary className="cursor-pointer text-sm font-semibold">View published details</summary>
        <div className="mt-3"><VacancyDetails job={vacancy} /></div>
      </details>
      <div className="flex flex-wrap gap-2">
        {intake && candidates.length === 0 && <button type="button" className="btn-secondary" onClick={() => { edit.reset(); setEditing(true); }}>Edit vacancy details</button>}
        {intake && <button type="button" className="btn-secondary" disabled={change.isPending}
          onClick={() => change.mutate({ vacancy, action: vacancy.stage === 'PAUSED' ? 'resume' : 'pause' })}>
          {vacancy.stage === 'PAUSED' ? 'Resume applications' : 'Pause applications'}
        </button>}
        {intake && <button type="button" className="btn-primary" disabled={change.isPending || !candidates.some(app => app.status === 'APPLIED')}
          onClick={() => change.mutate({ vacancy, action: 'advance' })}>Close intake and start selection</button>}
        {vacancy.stage !== 'CLOSED' && <button type="button" className="btn-outline" disabled={change.isPending}
          onClick={() => { change.reset(); setClosing(true); }}>Close vacancy</button>}
      </div>
      {change.isError && !closing && <EmployerFormError error={change.error} />}
    </section>
    {vacancy.canApply && <VacancyMatches key={posting} posting={posting} />}
    <section className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 className="text-lg font-semibold text-navy">{roundLabel}</h2>
        {vacancy.currentRound > 0 && <label className="flex items-center gap-2 text-sm">Candidate list
          <select className="form-input w-auto" value={round ?? ''} onChange={event => setRound(event.target.value === '' ? undefined : Number(event.target.value))}>
            <option value="">Current stage</option>
            <option value={0}>All applications</option>
            {vacancy.rounds.filter(item => item.number <= vacancy.currentRound).map(item =>
              <option key={item.number} value={item.number}>Round {item.number} · {item.name}</option>)}
          </select>
        </label>}
      </div>
      {active && vacancy.stage === 'SELECTION' && <div className="flex flex-wrap items-center gap-3">
        <button type="button" className="btn-primary" disabled={pendingResults > 0 || change.isPending}
          onClick={() => change.mutate({ vacancy, action: 'advance' })}>
          {vacancy.currentRound < vacancy.rounds.length ? 'Start next round' : 'Finish selection and open offers'}
        </button>
        {pendingResults > 0 && <p className="text-sm">{pendingResults} candidate{pendingResults === 1 ? '' : 's'} still need an outcome.</p>}
      </div>}
      {candidates.length === 0 ? <p className="card">There are no candidates in this list.</p> :
        <ul className="grid gap-4 lg:grid-cols-2">
          {candidates.map(app => <CandidateCard key={`${app.id}-${vacancy.currentRound}`} app={app} vacancy={vacancy}
            active={active} visibleRound={round ?? vacancy.currentRound} onSaved={refresh} />)}
        </ul>}
    </section>
    <Modal open={editing} title="Edit vacancy details" onClose={() => { if (!edit.isPending) setEditing(false); }}>
      <form className="space-y-3" onSubmit={event => {
        event.preventDefault();
        edit.mutate(new FormData(event.currentTarget));
      }}>
        <label className="form-label">Vacancy title
          <input className="form-input" name="title" defaultValue={vacancy.title} maxLength={200} required />
        </label>
        <label className="form-label">Job description
          <textarea className="form-input" name="description" defaultValue={vacancy.description} rows={4} maxLength={8000} required />
        </label>
        <label className="form-label">Closing date
          <input className="form-input" name="closingDate" type="date" defaultValue={vacancy.closesOn ?? ''} min={indiaToday()} />
        </label>
        {edit.isError && <EmployerFormError error={edit.error} />}
        <button className="btn-primary" type="submit" disabled={edit.isPending}>Save vacancy</button>
      </form>
    </Modal>
    <Modal open={closing} title="Close vacancy" onClose={() => { if (!change.isPending) setClosing(false); }}>
      <div className="space-y-3">
        <p>Closing ends recruitment and cancels outstanding applications. Resolve active offers first.</p>
        {change.isError && <EmployerFormError error={change.error} />}
        <button type="button" className="btn-primary" disabled={change.isPending}
          onClick={() => change.mutate({ vacancy, action: 'close' })}>Confirm closure</button>
      </div>
    </Modal>
  </div>;
}

function CandidateCard({ app, vacancy, active, visibleRound, onSaved }: {
  app: Application; vacancy: Vacancy; active: boolean; visibleRound: number; onSaved: () => Promise<void>;
}) {
  const [offering, setOffering] = useState(false);
  const [joining, setJoining] = useState(false);
  const result = app.results.find(item => item.round === vacancy.currentRound);
  const save = useMutation({
    mutationFn: (data: FormData) => saveRoundResult(app, vacancy.currentRound, {
      outcome: data.get('outcome') as Outcome,
      message: String(data.get('message') ?? '').trim() || undefined,
    }),
    onSuccess: onSaved,
  });
  const join = useMutation({
    mutationFn: (date: string) => confirmJoining(app, date),
    onSuccess: async () => { setJoining(false); await onSaved(); },
  });
  const noShow = useMutation({ mutationFn: () => markDidNotJoin(app), onSuccess: onSaved });
  return <li className="card space-y-3">
    <div className="flex flex-wrap justify-between gap-2">
      <h3 className="font-semibold text-navy">{app.name ?? 'Applicant details restricted'}<DocumentVerifiedTick verified={app.documentsVerified} /></h3>
      <span className="badge-info">{showStatus(app.status)}</span>
    </div>
    {app.name && <div className="text-sm text-slate-700">
      <p>{[app.email, app.phone].filter(Boolean).join(' · ')}</p>
      <p>{[app.education, app.degreeName].filter(Boolean).join(' · ')}</p>
    </div>}
    {app.name && <RecruitmentHistory history={app.employmentHistory ?? []} />}
    {app.resumeName && <DownloadRecruitmentPdf filename={app.resumeName} fetchPdf={() => getResume(app)} label="Download résumé" />}
    <RoundHistory results={active || visibleRound === 0 ? app.results : app.results.filter(item => item.round <= visibleRound)} />
    {active && app.canReview && <form className="space-y-2 border-t border-slate-200 pt-3" onSubmit={event => {
      event.preventDefault();
      save.mutate(new FormData(event.currentTarget));
    }}>
      <label className="form-label">Round outcome
        <select name="outcome" className="form-input" required defaultValue={result?.outcome ?? ''}>
          <option value="">Choose an outcome</option>
          {app.name && <option value="PASSED">Pass</option>}
          <option value="REJECTED">Reject</option>
          <option value="NO_SHOW">No-show</option>
          <option value="WITHDRAWN">Withdrawn</option>
        </select>
      </label>
      <label className="form-label">Message to trainee (optional)
        <textarea className="form-input" name="message" rows={2} maxLength={2000} defaultValue={result?.message ?? ''} />
      </label>
      {save.isError && <EmployerFormError error={save.error} />}
      <button className="btn-primary" type="submit" disabled={save.isPending}>Save round outcome</button>
    </form>}
    {app.offer && <p className="text-sm">{formatPay(app.offer.pay)} · {app.offer.payFrequency} · Expected joining {app.offer.expectedJoining}</p>}
    {active && vacancy.stage === 'OFFERING' && app.status === 'SELECTED' && !!app.name &&
      <button type="button" className="btn-primary" onClick={() => setOffering(true)}>Make offer</button>}
    {active && app.status === 'OFFER_ACCEPTED' && <div className="flex flex-wrap gap-2">
      <button type="button" className="btn-primary" onClick={() => { join.reset(); setJoining(true); }}>Record actual joining</button>
      {app.offer && app.offer.expectedJoining <= indiaToday() &&
        <button type="button" className="btn-outline" disabled={noShow.isPending} onClick={() => noShow.mutate()}>Mark did not join</button>}
    </div>}
    {noShow.isError && <EmployerFormError error={noShow.error} />}
    <Modal open={offering} title="Send offer letter" onClose={() => setOffering(false)}>
      {offering && <OfferForm app={app} onSent={async () => { setOffering(false); await onSaved(); }} />}
    </Modal>
    <Modal open={joining} title="Record actual joining" onClose={() => { if (!join.isPending) setJoining(false); }}>
      <form className="space-y-3 p-6" onSubmit={event => {
        event.preventDefault();
        join.mutate(String(new FormData(event.currentTarget).get('date')));
      }}>
        <p>Confirm that the candidate has started work. The job and starting pay will appear in their Career Journey.</p>
        <label className="form-label">Actual joining date
          <input className="form-input" type="date" name="date" max={indiaToday()} defaultValue={indiaToday()} required />
        </label>
        {join.isError && <EmployerFormError error={join.error} />}
        <button className="btn-primary" type="submit" disabled={join.isPending}>Confirm actual joining</button>
      </form>
    </Modal>
  </li>;
}

function OfferForm({ app, onSent }: { app: Application; onSent: () => Promise<void> }) {
  const reference = useEmployerReferences();
  const send = useMutation({
    mutationFn: (data: FormData) => sendOffer(app, {
      pay: Number(data.get('pay')), payFrequencyId: Number(data.get('frequency')),
      expectedJoining: String(data.get('expectedJoining')),
      deadline: new Date(String(data.get('deadline')) + ':00+05:30').toISOString(),
      message: String(data.get('message') ?? '').trim() || undefined,
    }, data.get('letter') as File),
    onSuccess: onSent,
  });
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!send.isPending) send.mutate(new FormData(event.currentTarget));
  }
  if (reference.isPending) return <LoadingSpinner label="Loading offer options" />;
  if (reference.isError) return <ErrorState error={reference.error} title="Unable to load offer options" onRetry={() => void reference.refetch()} />;
  return <form className="space-y-3" onSubmit={submit}>
    <p className="font-medium">{app.name}<DocumentVerifiedTick verified={app.documentsVerified} /> · {app.vacancy}</p>
    <label className="form-label">Starting pay (INR)
      <input className="form-input" name="pay" type="number" min={0} max="9999999999.99" step="0.01" required />
    </label>
    <EmployerSelect name="frequency" label="Pay frequency" options={reference.data.payFrequencies} required />
    <label className="form-label">Expected joining date
      <input className="form-input" type="date" name="expectedJoining" min={indiaToday()} required />
    </label>
    <label className="form-label">Acceptance deadline (IST)
      <input className="form-input" type="datetime-local" name="deadline" required />
    </label>
    <label className="form-label">Offer letter (PDF, up to 5 MB)
      <input className="form-input" type="file" name="letter" accept=".pdf,application/pdf" required />
    </label>
    <label className="form-label">Message to trainee (optional)
      <textarea className="form-input" name="message" rows={2} maxLength={2000} />
    </label>
    {send.isError && <EmployerFormError error={send.error} />}
    <button type="submit" className="btn-primary" disabled={send.isPending}>{send.isPending ? 'Sending…' : 'Send offer'}</button>
  </form>;
}
