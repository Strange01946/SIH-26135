import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { careerSkillsKey } from '@/api/careerSkillsApi';
import { createEmployerCatalogEntry, deleteEmployerRoleProfile, getEmployerCatalog, getEmployerRoleProfile,
  saveEmployerRoleProfile, type CareerCatalogKind, type EmployerRoleSkill } from '@/api/employerApi';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingSpinner } from '@/components/feedback/LoadingSpinner';
import { CareerOptionField } from '@/components/career/CareerSkillsPanel';
import { EmployerSkillFields } from './EmployerSkillFields';
import { EmployerFormError, EmployerPageHeading, useEmployerReferences } from './EmployerUi';

export function EmployerSkillsCatalogPage() {
  return (
    <div className="space-y-5">
      <EmployerPageHeading title="Skills and job role catalog">
        <Link to="/employer/vacancies" className="btn-secondary">Job vacancies</Link>
      </EmployerPageHeading>
      <RoleRequirementsForm />
      <SharedCatalogEntries />
    </div>
  );
}

function SharedCatalogEntries() {
  const [open, setOpen] = useState(false);
  const [kind, setKind] = useState<CareerCatalogKind>('CATEGORY');
  const [name, setName] = useState('');
  const [parent, setParent] = useState('');
  const queryClient = useQueryClient();
  const options = useQuery({ queryKey: ['employer', 'skills-catalog'], enabled: open,
    queryFn: ({ signal }) => getEmployerCatalog(signal), retry: false });
  const create = useMutation({ mutationFn: () => createEmployerCatalogEntry(kind, { name: name.trim(), parentId: parent ? Number(parent) : undefined }),
    onSuccess: async () => {
      setName('');
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: careerSkillsKey }),
        queryClient.invalidateQueries({ queryKey: ['employer', 'skills-catalog'] }),
        queryClient.invalidateQueries({ queryKey: ['employer', 'skills'] }),
        queryClient.invalidateQueries({ queryKey: ['employer', 'references'] }),
      ]);
    } });
  const parentOptions = kind === 'SKILL' ? options.data?.categories : options.data?.sectors;
  return (
    <details className="card space-y-3 p-4" onToggle={event => setOpen(event.currentTarget.open)}>
      <summary className="cursor-pointer font-semibold text-navy">Add a missing skill, category or job role</summary>
      {open && (options.isPending ? <LoadingSpinner label="Loading catalog references" /> : options.isError ? (
        <ErrorState error={options.error} title="Could not load the skills catalog" onRetry={() => void options.refetch()} />
      ) : (
        <form className="space-y-3" onSubmit={event => { event.preventDefault(); if (!create.isPending) create.mutate(); }}>
          <fieldset className="grid items-end gap-3 sm:grid-cols-3" disabled={create.isPending}>
            <div>
              <label className="form-label" htmlFor="career-catalog-kind">Entry type</label>
              <select id="career-catalog-kind" className="form-input" value={kind} onChange={event => {
                setKind(event.target.value as CareerCatalogKind); setName(''); setParent(''); create.reset();
              }}>
                <option value="CATEGORY">Skill category</option><option value="SKILL">Skill</option><option value="ROLE">Job role</option>
              </select>
            </div>
            <label className="form-label mb-0">{kind === 'CATEGORY' ? 'Category name' : kind === 'SKILL' ? 'Skill name' : 'Job role name'}
              <input className="form-input" value={name} onChange={event => setName(event.target.value)} maxLength={kind === 'ROLE' ? 200 : 150} required />
            </label>
            {kind !== 'CATEGORY' && <div>
              <label className="form-label" htmlFor="career-catalog-parent">{kind === 'SKILL' ? 'Skill category' : 'Sector'}</label>
              <select id="career-catalog-parent" className="form-input" value={parent} onChange={event => setParent(event.target.value)} required>
                <option value="">Select an option</option>
                {parentOptions?.map(item => <option key={item.id} value={item.id}>{item.name}</option>)}
              </select>
            </div>}
          </fieldset>
          {kind === 'SKILL' && !parentOptions?.length && <p className="text-sm text-slate-600">Create a skill category first.</p>}
          <button type="submit" className="btn-primary" disabled={create.isPending || !name.trim() || (kind !== 'CATEGORY' && !parent)}>Add catalog entry</button>
          {create.isSuccess && <p role="status" className="text-sm text-emerald-800">{create.data.name} is available in the shared catalog.</p>}
          {create.isError && <p role="alert" className="text-sm text-red-800">{create.error.message}</p>}
        </form>
      ))}
    </details>
  );
}

function RoleRequirementsForm() {
  const [roleId, setRoleId] = useState('');
  const reference = useEmployerReferences();
  return (
    <section className="card space-y-3" aria-labelledby="role-profiles-heading">
      <h2 id="role-profiles-heading" className="section-title">Job role profiles</h2>
      <p className="text-sm text-slate-600">Save your organisation’s skill requirements for a role and reuse them when publishing a vacancy.</p>
      {reference.isPending ? <LoadingSpinner label="Loading job roles" /> : reference.isError ? (
        <ErrorState error={reference.error} title="Could not load job roles" onRetry={() => void reference.refetch()} />
      ) : (
        <>
          <CareerOptionField label="Job role" options={reference.data.jobRoles.map(({ id, label, aliases }) => ({ id, name: label, aliases }))}
            value={roleId} onChange={setRoleId} searchable />
          {roleId && <RoleProfileEditor key={roleId} roleId={roleId} levels={reference.data.skillLevels} />}
        </>
      )}
    </section>
  );
}

function RoleProfileEditor({ roleId, levels }: {
  roleId: string;
  levels: { id: number; label: string }[];
}) {
  const key = ['employer', 'role-profile', roleId];
  const [draft, setDraft] = useState<EmployerRoleSkill[] | null>(null);
  const [notice, setNotice] = useState('');
  const queryClient = useQueryClient();
  const profile = useQuery({ queryKey: key, queryFn: ({ signal }) => getEmployerRoleProfile(roleId, signal), retry: false });
  const selected = draft ?? profile.data?.skills ?? [];
  const save = useMutation({
    mutationFn: () => saveEmployerRoleProfile(roleId, { skills: selected.map(({ skillId, levelId }) => ({ skillId, levelId })) }),
    onSuccess: (updated) => {
      queryClient.setQueryData(key, updated);
      setDraft(null);
      setNotice('Role profile saved.');
    },
  });
  const remove = useMutation({
    mutationFn: () => deleteEmployerRoleProfile(roleId),
    onSuccess: () => {
      queryClient.setQueryData(key, { ...profile.data, jobRoleId: Number(roleId), skills: [] });
      setDraft(null);
      setNotice('Role profile removed.');
    },
  });
  const busy = save.isPending || remove.isPending;
  if (profile.isPending) return <LoadingSpinner label="Loading role profile" />;
  if (profile.isError) return <ErrorState error={profile.error} title="Could not load role profile" onRetry={() => void profile.refetch()} />;
  const catalogSkills = profile.data.catalogSkills ?? [];
  return (
    <form className="space-y-3" onSubmit={(event) => {
      event.preventDefault();
      if (busy || !selected.length) return;
      setNotice('');
      remove.reset();
      save.mutate();
    }}>
      <EmployerSkillFields levels={levels} selected={selected} disabled={busy} onChange={(skills) => {
        setDraft(skills);
        setNotice('');
        save.reset();
        remove.reset();
      }} />
      <div className="flex flex-wrap gap-2">
        {catalogSkills.length > 0 && <button type="button" className="btn-secondary" disabled={busy} onClick={() => {
          setDraft(catalogSkills);
          setNotice('');
          save.reset();
          remove.reset();
        }}>{selected.length ? 'Replace draft with catalog defaults' : 'Use catalog skill defaults'}</button>}
        <button type="submit" className="btn-primary" disabled={busy || !draft || !selected.length}>Save role profile</button>
        {!!profile.data.skills.length && <button type="button" className="btn-secondary" disabled={busy} onClick={() => {
          setNotice('');
          save.reset();
          remove.mutate();
        }}>Remove role profile</button>}
      </div>
      {notice && <p role="status" className="text-sm text-emerald-800">{notice}</p>}
      {save.isError && <EmployerFormError error={save.error} />}
      {remove.isError && <EmployerFormError error={remove.error} />}
    </form>
  );
}
