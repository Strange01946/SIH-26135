import { useDeferredValue, useState, type FormEvent } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import {
  getEmployerRoleProfile, getEmployerVacancies, publishEmployerVacancy, recordPostedJobHire,
  type EmployerReferences, type EmployerRoleSkill, type EmployerVacancy, type VacancyInput,
} from '@/api/employerApi';
import { Modal } from '@/components/common/Modal';
import { EmptyState } from '@/components/feedback/EmptyState';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingSpinner } from '@/components/feedback/LoadingSpinner';
import { matchKeywords } from '@/lib/keywordSearch';
import { EmployerFormError, EmployerPageHeading, EmployerPager, EmployerSelect, formatPay, indiaToday, showStatus, useEmployerReferences } from './EmployerUi';
import { EmployerSkillFields, MAX_POSTING_SKILLS, PostingCustomSkillFields, skillNameKey, type PostingCustomSkill } from './EmployerSkillFields';

export function EmployerVacanciesPage() {
  const [page, setPage] = useState(0);
  const [search, setSearch] = useState('');
  const keyword = useDeferredValue(search.trim());
  const [open, setOpen] = useState(false);
  const [hiring, setHiring] = useState<EmployerVacancy>();
  const [receipt, setReceipt] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const queryClient = useQueryClient();
  const reference = useEmployerReferences();
  const jobs = useQuery({
    queryKey: ['employer', 'vacancies', page, keyword],
    queryFn: ({ signal }) => getEmployerVacancies(page, signal, keyword),
  });
  const hire = useMutation({
    mutationFn: ({ posting, form }: { posting: EmployerVacancy; form: FormData }) => recordPostedJobHire(posting.id, {
      registrationNumber: String(form.get('registrationNumber')).trim(),
      enrollmentNumber: String(form.get('enrollmentNumber')).trim() || undefined,
      joiningDate: String(form.get('joiningDate')),
      pay: Number(form.get('pay')),
      payFrequencyId: Number(form.get('payFrequencyId')),
    }),
    onSuccess: async () => {
      setHiring(undefined);
      setReceipt('Joining recorded. The placement and employment history are updated.');
      await queryClient.invalidateQueries({ queryKey: ['employer', 'placements'] });
    },
  });

  return (
    <div className="space-y-5">
      <EmployerPageHeading title="Job vacancies">
        <div className="flex flex-wrap gap-2">
          <Link to="/employer/skills-catalog" className="btn-secondary">Skills and job role catalog</Link>
          <button type="button" className="btn-primary" onClick={() => setOpen(true)}>New vacancy</button>
        </div>
      </EmployerPageHeading>
      <label className="form-label max-w-md">Search by job title, role, or skill
        <input type="search" className="form-input" maxLength={120} value={search}
          onChange={event => { setSearch(event.target.value); setPage(0); }} />
      </label>
      {receipt && <p role="status" className="rounded border border-emerald-200 bg-emerald-50 p-3 text-sm text-emerald-900">{receipt}</p>}
      {jobs.isPending ? <LoadingSpinner label="Loading vacancies" /> : jobs.isError ? (
        <ErrorState error={jobs.error} title="Unable to load vacancies" onRetry={() => void jobs.refetch()} />
      ) : jobs.data.content.length === 0 ? (
        <EmptyState title={keyword ? 'No vacancies match this search' : 'No vacancies yet'}
          description={keyword ? 'Try a different job title or skill.' : 'Publish a vacancy to record the role, location, pay and skills your organisation needs.'} />
      ) : (
        <>
          <ul className="grid gap-4 lg:grid-cols-2">
            {jobs.data.content.map((job) => (
              <li key={job.id} className="card space-y-3">
                <div className="flex flex-wrap items-start justify-between gap-2">
                  <div>
                    <h2 className="text-lg font-semibold text-navy">{job.title}</h2>
                    <p className="text-sm text-slate-600">{job.jobRole} · {job.district}</p>
                  </div>
                  <span className="badge-info">{showStatus(job.status)}</span>
                </div>
                <dl className="grid grid-cols-2 gap-3 text-sm">
                  <div><dt className="text-slate-600">Pay range{job.payFrequency && ` · ${job.payFrequency}`}</dt>
                    <dd className="font-medium">{formatPay(job.minimumPay, job.currency)} – {formatPay(job.maximumPay, job.currency)}</dd></div>
                  <div><dt className="text-slate-600">Openings</dt><dd>{job.vacancies}</dd></div>
                  <div><dt className="text-slate-600">Qualification</dt><dd>{job.qualification || '—'}</dd></div>
                  <div><dt className="text-slate-600">Closes</dt><dd>{job.closesOn || '—'}</dd></div>
                </dl>
                {job.skills.length > 0 && (
                  <ul aria-label="Required skills" className="flex flex-wrap gap-2">
                    {job.skills.map((skill) => (
                      <li className="rounded-full bg-slate-100 px-3 py-1 text-xs text-slate-800" key={`${skill.custom ? 'custom' : 'catalog'}-${skill.id}`}>
                        {skill.name} · {skill.level}
                      </li>
                    ))}
                  </ul>
                )}
                <p className="text-xs text-slate-500">{job.code}</p>
                {job.recruitmentManaged && <Link className="btn-primary" to={`/employer/vacancies/${job.id}`}>Manage recruitment</Link>}
                {!job.recruitmentManaged && job.status === 'OPEN' && (!job.closesOn || job.closesOn >= indiaToday()) &&
                  <button type="button" className="btn-outline" onClick={() => {
                  hire.reset();
                  setReceipt('');
                  setHiring(job);
                }}>Record joining</button>}
              </li>
            ))}
          </ul>
          <EmployerPager data={jobs.data} onPage={setPage} />
        </>
      )}
      <Modal open={open} onClose={() => { if (!submitting) setOpen(false); }} title="Publish a job vacancy" className="max-w-2xl">
        {reference.isPending ? <LoadingSpinner label="Loading vacancy options" /> : reference.isError ? (
          <ErrorState error={reference.error} title="Unable to load vacancy options" onRetry={() => void reference.refetch()} />
        ) : open && (
          <VacancyForm references={reference.data} onPending={setSubmitting} onPublished={async (title) => {
            setOpen(false);
            setPage(0);
            setReceipt(`Vacancy published · ${title}`);
            await queryClient.invalidateQueries({ queryKey: ['employer', 'vacancies'] });
          }} />
        )}
      </Modal>
      <Modal open={!!hiring} onClose={() => { if (!hire.isPending) setHiring(undefined); }} title="Record candidate joining">
        {reference.isPending ? <LoadingSpinner label="Loading joining form" /> : reference.isError ? (
          <ErrorState error={reference.error} title="Unable to load pay frequencies" onRetry={() => void reference.refetch()} />
        ) : hiring && <form className="space-y-3" onSubmit={event => {
          event.preventDefault();
          hire.mutate({ posting: hiring, form: new FormData(event.currentTarget) });
        }}>
          <p className="font-semibold">{hiring.title} · {hiring.jobRole}</p>
          <label className="form-label">Trainee registration number
            <input className="form-input" name="registrationNumber" maxLength={80} required />
          </label>
          <label className="form-label">Training enrollment number (if more than one)
            <input className="form-input" name="enrollmentNumber" maxLength={80} />
          </label>
          <div className="grid gap-3 sm:grid-cols-2">
            <label className="form-label">Joining date
              <input className="form-input" name="joiningDate" type="date" max={indiaToday()} required />
            </label>
            <label className="form-label">Starting pay ({hiring.currency})
              <input className="form-input" name="pay" type="number" min="0" max="9999999999.99" step="0.01" required />
            </label>
          </div>
          <EmployerSelect name="payFrequencyId" label="Pay frequency" options={reference.data.payFrequencies} required />
          {hire.isError && <EmployerFormError error={hire.error} />}
          <button className="btn-primary" type="submit" disabled={hire.isPending}>{hire.isPending ? 'Saving…' : 'Confirm joining'}</button>
        </form>}
      </Modal>
    </div>
  );
}

function VacancyForm({ references, onPublished, onPending }: {
  references: EmployerReferences;
  onPublished: (title: string) => Promise<void>;
  onPending: (pending: boolean) => void;
}) {
  const [education, setEducation] = useState<'level' | 'degree'>('level');
  const [rounds, setRounds] = useState([1]);
  const [nextRound, setNextRound] = useState(2);
  const [roleSearch, setRoleSearch] = useState('');
  const [roleId, setRoleId] = useState('');
  const matchingRoles = matchKeywords(references.jobRoles, roleSearch, role => [role.label, ...(role.aliases ?? [])]);
  const selectedRole = references.jobRoles.find(role => String(role.id) === roleId);
  const roleOptions = selectedRole && !matchingRoles.includes(selectedRole) ? [selectedRole, ...matchingRoles] : matchingRoles;
  const [selected, setSelected] = useState<EmployerRoleSkill[]>([]);
  const [customSkills, setCustomSkills] = useState<PostingCustomSkill[]>([]);
  const customNames = new Set(customSkills.map(skill => skillNameKey(skill.name)));
  const [formError, setFormError] = useState('');
  const profile = useQuery({
    queryKey: ['employer', 'role-profile', roleId],
    queryFn: ({ signal }) => getEmployerRoleProfile(roleId, signal),
    enabled: !!roleId,
    retry: false,
  });
  const privateSkills = profile.data?.skills ?? [];
  const savedSkills = privateSkills.length ? privateSkills : profile.data?.catalogSkills ?? [];
  const submit = useMutation({
    mutationFn: publishEmployerVacancy,
    onMutate: () => onPending(true),
    onSuccess: (job) => onPublished(job.title),
    onSettled: () => onPending(false),
  });

  function publish(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (submit.isPending) return;
    const form = new FormData(event.currentTarget);
    const read = (field: string) => String(form.get(field) ?? '').trim();
    const input: VacancyInput = {
      title: read('title'), description: read('description') || undefined,
      jobRoleId: Number(read('jobRoleId')), engagementTypeId: Number(read('engagementTypeId')),
      educationLevelId: education === 'level' ? Number(read('educationLevelId')) : undefined,
      degreeName: education === 'degree' ? read('degreeName') : undefined,
      districtId: Number(read('districtId')),
      vacancies: Number(read('vacancies')), minimumPay: Number(read('minimumPay')), maximumPay: Number(read('maximumPay')),
      payFrequencyId: Number(read('payFrequencyId')), closingDate: read('closingDate') || undefined,
      skills: selected.map(({ skillId, levelId }) => ({ skillId, levelId })), customSkills,
      rounds: rounds.map(id => ({ name: read(`roundName-${id}`), description: read(`roundDescription-${id}`) })),
    };
    if (!input.title || input.minimumPay > input.maximumPay || selected.length + customSkills.length === 0) {
      setFormError(!input.title ? 'Enter a vacancy title.'
        : input.minimumPay > input.maximumPay ? 'Maximum pay must be at least the minimum pay.'
          : 'Add at least one required skill.');
      return;
    }
    setFormError('');
    submit.mutate(input);
  }

  function loadRoleSkills() {
    const defaults = savedSkills.filter(skill => !customNames.has(skillNameKey(skill.label)));
    if (defaults.length + customSkills.length > MAX_POSTING_SKILLS) {
      setFormError(`Remove some custom skills before loading defaults. A vacancy can have up to ${MAX_POSTING_SKILLS} skills.`);
      return;
    }
    setSelected(defaults);
    setFormError('');
  }

  return (
    <form onSubmit={publish} className="space-y-4 p-6">
      <fieldset disabled={submit.isPending} className="grid gap-4 sm:grid-cols-2">
        <label className="space-y-1 text-sm font-medium sm:col-span-2">
          <span>Vacancy title</span><input name="title" className="form-input" required maxLength={200} />
        </label>
        <div className="space-y-2">
          <input type="search" className="form-input" aria-label="Search job roles" placeholder="Search job roles"
            maxLength={120} value={roleSearch} onChange={event => setRoleSearch(event.target.value)} />
          <EmployerSelect name="jobRoleId" label="Job role" options={roleOptions} required
            value={roleId} onChange={event => setRoleId(event.target.value)} />
        </div>
        <EmployerSelect name="engagementTypeId" label="Engagement type" options={references.engagementTypes} required />
        <div className="space-y-2 sm:col-span-2">
          <fieldset className="flex flex-wrap gap-4">
            <legend className="form-label">Education requirement</legend>
            <label><input type="radio" name="educationMode" checked={education === 'level'}
              onChange={() => setEducation('level')} /> Education level</label>
            <label><input type="radio" name="educationMode" checked={education === 'degree'}
              onChange={() => setEducation('degree')} /> Specific degree</label>
          </fieldset>
          {education === 'level'
            ? <EmployerSelect name="educationLevelId" label="Required qualification" options={references.educationLevels} required />
            : <label className="form-label">Degree name
              <input className="form-input" name="degreeName" placeholder="e.g. B.Sc. Computer Science" maxLength={200} required />
            </label>}
        </div>
        <EmployerSelect name="districtId" label="Work district" options={references.districts} required />
        <label className="space-y-1 text-sm font-medium"><span>Number of openings</span>
          <input name="vacancies" className="form-input" type="number" min={1} max={65535} defaultValue={1} required /></label>
        <EmployerSelect name="payFrequencyId" label="Pay frequency" options={references.payFrequencies} required />
        <label className="space-y-1 text-sm font-medium"><span>Minimum pay (INR)</span>
          <input name="minimumPay" className="form-input" type="number" min={0} max={9999999999.99} step={0.01} required /></label>
        <label className="space-y-1 text-sm font-medium"><span>Maximum pay (INR)</span>
          <input name="maximumPay" className="form-input" type="number" min={0} max={9999999999.99} step={0.01} required /></label>
        <label className="space-y-1 text-sm font-medium"><span>Closing date</span>
          <input name="closingDate" type="date" className="form-input" min={indiaToday()} /></label>
        <label className="space-y-1 text-sm font-medium sm:col-span-2"><span>Job description</span>
          <textarea name="description" rows={3} maxLength={8000} className="form-input" required /></label>
      </fieldset>
      {savedSkills.length > 0 && (
        <button type="button" className="btn-secondary" disabled={submit.isPending} onClick={loadRoleSkills}>{privateSkills.length
          ? selected.length ? 'Replace skills with saved role profile' : 'Use saved role profile'
          : selected.length ? 'Replace skills with catalog defaults' : 'Use catalog skill defaults'}</button>
      )}
      {!!roleId && profile.isError && <p role="alert" className="text-sm text-red-800">
        Could not load the saved role profile. <button type="button" className="underline" onClick={() => void profile.refetch()}>Retry</button>
      </p>}
      <EmployerSkillFields levels={references.skillLevels} selected={selected} disabled={submit.isPending}
        maxSkills={MAX_POSTING_SKILLS - customSkills.length} excludedNames={customNames} onChange={skills => {
          setSelected(skills);
          setFormError('');
        }} />
      <PostingCustomSkillFields levels={references.skillLevels} selected={customSkills} catalogSkills={selected}
        disabled={submit.isPending} onChange={skills => { setCustomSkills(skills); setFormError(''); }} />
      <fieldset className="space-y-3" disabled={submit.isPending}>
        <legend className="font-semibold text-navy">Selection rounds</legend>
        {rounds.map((id, index) => <div key={id} className="space-y-2 rounded-lg border border-slate-200 p-3">
          <div className="flex items-center justify-between gap-2">
            <h3 className="text-sm font-semibold">Round {index + 1}</h3>
            {rounds.length > 1 && <button type="button" className="btn-outline" aria-label={`Remove round ${index + 1}`}
              onClick={() => setRounds(items => items.filter(item => item !== id))}>Remove</button>}
          </div>
          <label className="form-label">Round {index + 1} name
            <input name={`roundName-${id}`} className="form-input" maxLength={120} required />
          </label>
          <label className="form-label">Round {index + 1} description
            <textarea name={`roundDescription-${id}`} className="form-input" maxLength={2000} rows={2} required />
          </label>
        </div>)}
        <button type="button" className="btn-secondary" disabled={rounds.length >= 12} onClick={() => {
          setRounds(items => [...items, nextRound]);
          setNextRound(id => id + 1);
        }}>Add round</button>
      </fieldset>
      {formError && <p role="alert" className="text-sm text-red-800">{formError}</p>}
      {submit.isError && <EmployerFormError error={submit.error} />}
      <button type="submit" className="btn-primary" disabled={submit.isPending}>{submit.isPending ? 'Publishing…' : 'Publish vacancy'}</button>
    </form>
  );
}
