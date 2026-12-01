import { DocumentVerifiedTick } from '@/components/trainee/DocumentVerifiedTick';
import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getEmployerEmployments, getEmploymentTrainee, recordEmployerEmploymentExit, recordEmployerEmploymentPay, type EmployerEmployment } from '@/api/employerApi';
import { Modal } from '@/components/common/Modal';
import { EmptyState } from '@/components/feedback/EmptyState';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingSpinner } from '@/components/feedback/LoadingSpinner';
import { EmployerFormError, EmployerPageHeading, EmployerPager, EmployerSelect, formatPay, indiaToday, showStatus, useEmployerReferences } from './EmployerUi';
import { EmployerEmploymentChangeForm } from './EmployerEmploymentChangeForm';

export default function EmployerEmploymentPage() {
  const [page, setPage] = useState(0);
  const [active, setActive] = useState<{ job: EmployerEmployment; action: 'pay' | 'exit' }>();
  const [change, setChange] = useState<{ job: EmployerEmployment; action: 'role' | 'location' }>();
  const [profileEmploymentId, setProfileEmploymentId] = useState<number>();
  const [receipt, setReceipt] = useState('');
  const client = useQueryClient();
  const list = useQuery({
    queryKey: ['employer', 'employments', page],
    queryFn: ({ signal }) => getEmployerEmployments(page, signal),
  });
  const options = useEmployerReferences();
  const save = useMutation({
    mutationFn: ({ job, action, data }: NonNullable<typeof active> & { data: FormData }) => {
      return action === 'pay'
        ? recordEmployerEmploymentPay(job.id, {
            effectiveFrom: String(data.get('date')), pay: Number(data.get('pay')), payFrequencyId: Number(data.get('frequency')),
          })
        : recordEmployerEmploymentExit(job.id, {
            date: String(data.get('date')), reasonId: Number(data.get('reason')), separationNatureId: Number(data.get('nature')),
            notes: String(data.get('notes') ?? '').trim() || undefined,
          });
    },
    onSuccess: async () => {
      setActive(undefined);
      await client.invalidateQueries({ queryKey: ['employer', 'employments'] });
    },
  });
  return <div className="space-y-5">
    <EmployerPageHeading title="Employment records" />
    {receipt && <p className="rounded bg-green-50 p-3 text-sm text-green-900" role="status">{receipt}</p>}
    {list.isPending ? <LoadingSpinner label="Loading employment records" />
      : list.isError ? <ErrorState error={list.error} title="Unable to load employment records" onRetry={() => void list.refetch()} />
        : list.data.content.length ? <>
          <ul className="grid gap-4 lg:grid-cols-2">
            {list.data.content.map(job => <li className="card space-y-3" key={job.id}>
              <div className="flex flex-wrap justify-between gap-2">
                <h2 className="font-semibold text-navy">{job.candidate}<DocumentVerifiedTick verified={job.documentsVerified} /></h2>
                <span className="badge-info">{showStatus(job.status)}</span>
              </div>
              <p className="text-sm">{job.role ?? 'Employment'} · Joined {job.startedOn}{job.endedOn && ` · Ended ${job.endedOn}`}</p>
              {job.workLocation && <p className="text-sm">Work location <strong>{job.workLocation}</strong></p>}
              <p className="text-sm">Latest pay <strong>{formatPay(job.latestPay, job.currency)}</strong> {job.frequency}</p>
              <div className="flex flex-wrap gap-2">
                <button type="button" className="btn-secondary" onClick={() => setProfileEmploymentId(job.id)}>View trainee details</button>
                {job.canUpdate && <>
                  <button type="button" className="btn-secondary" onClick={() => { setReceipt(''); setChange({ job, action: 'role' }); }}>
                    Change job role
                  </button>
                  <button type="button" className="btn-secondary" onClick={() => { setReceipt(''); setChange({ job, action: 'location' }); }}>
                    Change work location
                  </button>
                  <button type="button" className="btn-secondary" onClick={() => { save.reset(); setActive({ job, action: 'pay' }); }}>
                    Record a pay change
                  </button>
                  <button type="button" className="btn-outline" onClick={() => { save.reset(); setActive({ job, action: 'exit' }); }}>
                    Record departure
                  </button>
                </>}
              </div>
            </li>)}
          </ul>
          <EmployerPager data={list.data} onPage={setPage} />
        </> : <EmptyState title="No employment records" description="Recorded joinings appear here." />}
    {profileEmploymentId != null && <TraineeDetails employmentId={profileEmploymentId} onClose={() => setProfileEmploymentId(undefined)} />}
    {change && <EmployerEmploymentChangeForm job={change.job} action={change.action} onClose={() => setChange(undefined)}
      onSaved={async () => {
        setChange(undefined);
        setReceipt('Change saved and added to the trainee’s Career Journey.');
        await client.invalidateQueries({ queryKey: ['employer', 'employments'] });
      }} />}
    <Modal open={!!active} title={active?.action === 'pay' ? 'Record a pay change' : 'Record departure'}
      onClose={() => { if (!save.isPending) setActive(undefined); }}>
      {options.isPending ? <LoadingSpinner label="Loading employment options" />
        : options.isError ? <ErrorState error={options.error} title="Unable to load employment options" onRetry={() => void options.refetch()} />
          : active && <form className="space-y-3" onSubmit={event => {
            event.preventDefault();
            if (!save.isPending) save.mutate({ ...active, data: new FormData(event.currentTarget) });
          }}>
            <p className="font-semibold">{active.job.candidate}<DocumentVerifiedTick verified={active.job.documentsVerified} /></p>
            <label className="form-label">{active.action === 'pay' ? 'Effective date' : 'Last working day'}
              <input className="form-input" name="date" type="date" min={active.job.startedOn} max={indiaToday()} required />
            </label>
            {active.action === 'pay' ? <>
              <label className="form-label">New pay ({active.job.currency})
                <input className="form-input" name="pay" type="number" min={0} max="9999999999.99" step="0.01" required />
              </label>
              <EmployerSelect name="frequency" label="Pay frequency" options={options.data.payFrequencies} required />
            </> : <>
              <EmployerSelect name="nature" label="Separation type" options={options.data.separationNatures} required />
              <EmployerSelect name="reason" label="Exit reason" options={options.data.exitReasons} required />
              <label className="form-label">Remarks (optional)<textarea className="form-input" name="notes" maxLength={500} /></label>
            </>}
            {save.isError && <EmployerFormError error={save.error} />}
            <button type="submit" className="btn-primary" disabled={save.isPending}>Save {active.action === 'pay' ? 'pay change' : 'departure'}</button>
          </form>}
    </Modal>
  </div>;
}

function TraineeDetails({ employmentId, onClose }: { employmentId: number; onClose: () => void }) {
  const profile = useQuery({
    queryKey: ['employer', 'employment-trainee', employmentId],
    queryFn: ({ signal }) => getEmploymentTrainee(employmentId, signal),
    gcTime: 0,
    retry: false,
  });
  return <Modal open title="Trainee details" onClose={onClose}>
    <div className="space-y-3 p-6">
      {profile.isFetching ? <LoadingSpinner label="Loading trainee details" />
        : profile.isError ? <ErrorState error={profile.error} title="Unable to load trainee details" onRetry={() => void profile.refetch()} />
          : profile.data && <>
            <p className="font-semibold text-navy">{profile.data.name}<DocumentVerifiedTick verified={profile.data.documentsVerified} /></p>
            {profile.data.sharingEnabled
              ? <dl className="grid gap-3 break-words text-sm sm:grid-cols-2">
                <div><dt>Registration number</dt><dd className="font-semibold">{profile.data.registrationNumber}</dd></div>
                <div><dt>Education level</dt><dd className="font-semibold">{profile.data.education ?? 'Unavailable'}</dd></div>
                <div><dt>Email</dt><dd className="font-semibold">{profile.data.email ?? 'Unavailable'}</dd></div>
                <div><dt>Phone</dt><dd className="font-semibold">{profile.data.phone ?? 'Unavailable'}</dd></div>
              </dl>
              : <p className="text-sm text-slate-700">Registration, education and contact details are available when the trainee grants employer sharing and data processing consent.</p>}
          </>}
    </div>
  </Modal>;
}
