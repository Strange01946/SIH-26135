import { useDeferredValue, useState, type FormEvent } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link, useOutletContext, useSearchParams } from 'react-router-dom';
import {
  applyForVacancy, declineJobInvitation, findVacancies, getApplicationProfile, getJobInvitations, getOfferLetter, linkJobTraining, respondToOffer,
  type Application, type Training, type Vacancy,
} from '@/api/recruitmentApi';
import { Modal } from '@/components/common/Modal';
import { EmptyState } from '@/components/feedback/EmptyState';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingSpinner } from '@/components/feedback/LoadingSpinner';
import { DownloadRecruitmentPdf, RoundHistory, VacancyDetails } from '@/components/recruitment/RecruitmentDetails';
import { RecruitmentHistory } from '@/components/recruitment/RecruitmentHistory';
import { DocumentVerifiedTick } from '@/components/trainee/DocumentVerifiedTick';
import { refreshTraineeEmployment, traineeApplicationsKey, useTraineeApplications } from '@/hooks/useTraineeApplications';
import type { UseTraineeIdentityResult } from '@/hooks/useTraineeIdentity';
import { EmployerFormError, EmployerPager, formatPay, showStatus } from '@/pages/employer/EmployerUi';

export default function TraineeJobsPage() {
  const { trainee, traineeId, isLoading: isIdentityLoading } = useOutletContext<UseTraineeIdentityResult>();
  const [params, setParams] = useSearchParams();
  const tracking = params.get('view') === 'applications';
  const inviting = params.get('view') === 'invitations';
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(0);
  const [vacancy, setVacancy] = useState<Vacancy>();
  const [invitationId, setInvitationId] = useState<number>();
  const [receipt, setReceipt] = useState('');
  const term = useDeferredValue(search.trim());
  const client = useQueryClient();
  const listings = useQuery({
    queryKey: ['recruitment', 'vacancies', page, term],
    queryFn: ({ signal }) => findVacancies(term, page, signal),
    enabled: Boolean(traineeId) && !tracking && !inviting,
  });
  const { applications } = useTraineeApplications(traineeId, !inviting);
  const profile = useQuery({
    queryKey: ['recruitment', 'application-profile'],
    queryFn: ({ signal }) => getApplicationProfile(signal),
    enabled: Boolean(traineeId) && (!!vacancy || tracking),
    staleTime: 0,
  });
  const inviteKey = ['recruitment', 'invitations', traineeId];
  const invitations = useQuery({ queryKey: inviteKey, queryFn: ({ signal }) => getJobInvitations(signal),
    enabled: Boolean(traineeId) && inviting, refetchInterval: 15_000 });
  const alreadyApplied = vacancy && (applications.data?.some(app => app.postingId === vacancy.id)
    || invitations.data?.some(invite => invite.vacancy.id === vacancy.id && invite.status === 'ACCEPTED'));
  const decline = useMutation({
    mutationFn: declineJobInvitation,
    onSuccess: async () => { await client.invalidateQueries({ queryKey: inviteKey }); },
  });
  const apply = useMutation({
    mutationFn: ({ job, data, invite }: { job: Vacancy; data: FormData; invite?: number }) => {
      const resume = data.get('resume');
      const enrollmentId = Number(data.get('training')) || undefined;
      return applyForVacancy(job.id, { degreeName: String(data.get('degree') ?? '').trim() || undefined, enrollmentId, invitationId: invite },
        resume instanceof File && resume.name ? resume : undefined);
    },
    onSuccess: async () => {
      setVacancy(undefined);
      setReceipt('Application submitted. Follow your progress here.');
      setParams({ view: 'applications' });
      await Promise.all([client.invalidateQueries({ queryKey: traineeApplicationsKey(traineeId) }),
        client.invalidateQueries({ queryKey: inviteKey })]);
    },
  });
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (vacancy && !apply.isPending) apply.mutate({ job: vacancy, data: new FormData(event.currentTarget), invite: invitationId });
  }
  function openApplication(job: Vacancy, invite?: number) {
    apply.reset();
    setInvitationId(invite);
    setVacancy(job);
  }

  if (isIdentityLoading) return <LoadingSpinner label="Loading your trainee profile" />;
  if (!traineeId) return <EmptyState title="Trainee profile unavailable"
    description="A linked trainee profile is required to view jobs and applications." />;

  return <div className="space-y-5">
    <header className="rounded-xl bg-navy p-6 text-white">
      <h1 className="text-2xl font-bold">Jobs and applications</h1>
      <p className="mt-1 text-sm text-blue-100">Find vacancies, apply, and follow your selection progress.</p>
    </header>
    <nav aria-label="Job views" className="flex flex-wrap gap-2">
      <button type="button" className={tracking || inviting ? 'btn-secondary' : 'btn-primary'} aria-pressed={!tracking && !inviting}
        onClick={() => setParams({})}>Find jobs</button>
      <button type="button" className={tracking ? 'btn-primary' : 'btn-secondary'} aria-pressed={tracking}
        onClick={() => setParams({ view: 'applications' })}>My applications</button>
      <button type="button" className={inviting ? 'btn-primary' : 'btn-secondary'} aria-pressed={inviting}
        onClick={() => setParams({ view: 'invitations' })}>Job invitations</button>
    </nav>
    {receipt && <p className="rounded bg-emerald-50 p-3 text-emerald-900" role="status">{receipt}</p>}
    {tracking ? (
      applications.isPending ? <LoadingSpinner label="Loading your applications" />
        : applications.isError ? <ErrorState error={applications.error} title="Unable to load applications" onRetry={() => void applications.refetch()} />
          : applications.data.length ? <ul className="grid gap-4 xl:grid-cols-2">
            {applications.data.map(app => <ApplicationCard key={app.id} app={app} traineeId={traineeId}
              trainings={profile.data?.trainings ?? []} />)}
          </ul> : <EmptyState title="No applications yet" description="Applications you submit appear here." />
    ) : inviting ? (
      invitations.isPending ? <LoadingSpinner label="Loading job invitations" />
        : invitations.isError ? <ErrorState error={invitations.error} title="Unable to load job invitations" onRetry={() => void invitations.refetch()} />
          : invitations.data.length ? <ul className="grid gap-4 lg:grid-cols-2">
            {invitations.data.map(invite => <li key={invite.id} className="card space-y-3">
              <h2 className="text-lg font-semibold text-navy">{invite.vacancy.title}</h2>
              <p className="text-sm">{invite.vacancy.employer} · {invite.vacancy.district}, {invite.vacancy.state}</p>
              <span className="badge-info">{invite.status === 'ACCEPTED' ? 'Applied' : invite.status === 'PENDING' && !invite.vacancy.canApply
                ? 'Applications unavailable' : showStatus(invite.status)}</span>
              <div className="flex flex-wrap gap-2">
                <button type="button" className="btn-secondary" onClick={() => openApplication(invite.vacancy,
                  invite.status === 'PENDING' ? invite.id : undefined)}>{invite.status === 'PENDING' && invite.vacancy.canApply
                    ? 'Review invitation and apply' : 'View vacancy details'}</button>
                {invite.status === 'PENDING' && <button type="button" className="btn-outline" disabled={decline.isPending}
                  onClick={() => decline.mutate(invite.id)}>Decline invitation</button>}
              </div>
              {decline.isError && decline.variables === invite.id && <EmployerFormError error={decline.error} />}
            </li>)}
          </ul> : <EmptyState title="No job invitations yet" description="Employers can find matching trainees who enable Open to Work in My Profile." />
    ) : <>
      <label className="form-label max-w-md">Search by job, employer, skill or location
        <input type="search" className="form-input" maxLength={120} value={search}
          onChange={event => { setSearch(event.target.value); setPage(0); }} />
      </label>
      {listings.isPending ? <LoadingSpinner label="Loading vacancies" />
        : listings.isError ? <ErrorState error={listings.error} title="Unable to load vacancies" onRetry={() => void listings.refetch()} />
          : listings.data.content.length ? <>
            <ul className="grid gap-4 lg:grid-cols-2">{listings.data.content.map(job => {
              const applied = applications.data?.some(app => app.postingId === job.id);
              return <li className="card space-y-3" key={job.id}>
                <h2 className="text-lg font-bold text-navy">{job.title}</h2>
                <p className="text-sm text-slate-700">{job.employer} · {job.district}, {job.state}</p>
                <p className="font-medium">{formatPay(job.minPay, job.currency)} – {formatPay(job.maxPay, job.currency)} · {job.payFrequency}</p>
                <button type="button" className="btn-secondary" onClick={() => openApplication(job)}>
                  {applied ? 'View vacancy' : 'View vacancy and apply'}
                </button>
                {applied && <span className="ml-2 badge-info">Applied</span>}
              </li>;
            })}</ul>
            <EmployerPager data={listings.data} onPage={setPage} />
          </> : <EmptyState title="No open vacancies found" description="Try a different keyword or location." />}
    </>}
    <Modal open={!!vacancy} title={vacancy?.title ?? 'Job vacancy'} className="max-w-2xl"
      onClose={() => { if (!apply.isPending) setVacancy(undefined); }}>
      {vacancy && <div className="space-y-5">
        <VacancyDetails job={vacancy} />
        {alreadyApplied
          ? <p className="badge-info">You already applied</p>
          : !vacancy.canApply ? <p className="badge-info">This vacancy is currently closed to applications</p>
            : profile.isPending ? <LoadingSpinner label="Checking application details" />
            : profile.isError ? <ErrorState error={profile.error} title="Unable to check your profile" onRetry={() => void profile.refetch()} />
              : <form className="space-y-3 border-t border-slate-200 pt-4" onSubmit={submit}>
                <h3 className="font-semibold text-navy">Details shared with {vacancy.employer}</h3>
                <p className="text-sm">{profile.data.name}<DocumentVerifiedTick verified={trainee?.documentsVerified} />
                  {[profile.data.email, profile.data.phone, profile.data.education].filter(Boolean).map(value => ` · ${value}`).join('')}
                </p>
                <RecruitmentHistory history={profile.data.employmentHistory ?? []} />
                {profile.data.missing.length > 0 && <p className="text-sm text-amber-900">
                  Add {profile.data.missing.join(', ')} in <Link className="underline" to="/trainee/profile">My Profile</Link>.
                </p>}
                {(!profile.data.sharingConsent || !profile.data.processingConsent) && <p className="text-sm text-amber-900">
                  Enable data processing and employer sharing in <Link className="underline" to="/trainee/consent">Privacy &amp; Consent</Link>.
                </p>}
                <label className="form-label">{vacancy.degreeName ? 'Your degree name' : 'Degree or qualification details (optional)'}
                  <input className="form-input" name="degree" maxLength={200} required={!!vacancy.degreeName} />
                </label>
                <TrainingSelect trainings={profile.data.trainings} />
                <label className="form-label">Résumé (optional PDF, up to 5 MB)
                  <input className="form-input" type="file" name="resume" accept=".pdf,application/pdf" />
                </label>
                {apply.isError && <EmployerFormError error={apply.error} />}
                <button className="btn-primary" type="submit" disabled={apply.isPending || !profile.data.sharingConsent
                  || !profile.data.processingConsent || profile.data.missing.length > 0}>
                  {apply.isPending ? 'Submitting…' : 'Submit application'}
                </button>
              </form>}
      </div>}
    </Modal>
  </div>;
}

function TrainingSelect({ trainings }: { trainings: Training[] }) {
  return <label className="form-label">Related completed training (optional)
    <select className="form-input" name="training">
      <option value="">No related training selected</option>
      {trainings.map(training => <option key={training.id} value={training.id}>{training.label}</option>)}
    </select>
  </label>;
}

function ApplicationCard({ app, traineeId, trainings }: { app: Application; traineeId?: number; trainings: Training[] }) {
  const client = useQueryClient();
  const refresh = () => client.invalidateQueries({ queryKey: traineeApplicationsKey(traineeId) });
  const respond = useMutation({
    mutationFn: (decision: 'ACCEPT' | 'DECLINE') => respondToOffer(app, decision),
    onSuccess: refresh,
  });
  const link = useMutation({
    mutationFn: (id: number) => linkJobTraining(app, id),
    onSuccess: async () => {
      await refresh();
      if (app.status === 'JOINED') await refreshTraineeEmployment(client, traineeId);
    },
  });
  const offer = app.offer;
  return <li className="card space-y-3">
    <div className="flex flex-wrap justify-between gap-2">
      <h2 className="text-lg font-semibold text-navy">{app.vacancy}</h2>
      <span className="badge-info">{showStatus(app.status)}</span>
    </div>
    <p className="text-sm text-slate-600">{app.employer} · Applied {app.appliedOn}{app.status === 'IN_REVIEW' && ` · Round ${app.currentRound}`}</p>
    <RoundHistory results={app.results} />
    {offer && <div className="space-y-2 rounded-lg border border-blue-200 bg-blue-50 p-3 text-sm">
      <h3 className="font-semibold">Offer details</h3>
      <p>{formatPay(offer.pay)} · {offer.payFrequency} · Expected joining {offer.expectedJoining}</p>
      <p>Respond by {new Date(offer.deadline).toLocaleString('en-IN', { timeZone: 'Asia/Kolkata' })} IST</p>
      {offer.message && <p className="whitespace-pre-wrap">{offer.message}</p>}
      <DownloadRecruitmentPdf fetchPdf={() => getOfferLetter(app)} filename={offer.filename} label="Download offer letter" />
      {app.status === 'OFFERED' && <div className="flex flex-wrap gap-2">
        <button type="button" className="btn-primary" disabled={respond.isPending}
          onClick={() => respond.mutate('ACCEPT')}>Accept offer</button>
        <button type="button" className="btn-outline" disabled={respond.isPending}
          onClick={() => respond.mutate('DECLINE')}>Decline offer</button>
      </div>}
      {respond.isError && <EmployerFormError error={respond.error} />}
    </div>}
    {app.status === 'OFFER_ACCEPTED' && <p className="text-sm">Joining pending. Your employer will record your actual joining.</p>}
    {['OFFER_ACCEPTED', 'JOINED'].includes(app.status)
      && <Link className="text-sm font-semibold text-navy underline" to="/trainee/journey">View in Career Journey</Link>}
    {!app.enrollmentId && trainings.length > 0 && ['OFFER_ACCEPTED', 'JOINED'].includes(app.status) &&
      <form className="space-y-2" onSubmit={event => {
        event.preventDefault();
        const id = Number(new FormData(event.currentTarget).get('training'));
        if (id) link.mutate(id);
      }}>
        <p className="text-sm">If a completed training helped you get this job, link it here.</p>
        <TrainingSelect trainings={trainings} />
        <button type="submit" className="btn-secondary" disabled={link.isPending}>Link training</button>
        {link.isError && <EmployerFormError error={link.error} />}
      </form>}
    {app.enrollmentId && <p className="text-sm font-medium">Completed training linked</p>}
  </li>;
}
