import { useDeferredValue, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { searchEmployerSkills, type EmployerReference, type EmployerRoleSkill } from '@/api/employerApi';
import { EmployerSelect } from './EmployerUi';

export const MAX_POSTING_SKILLS = 20;
const cleanSkillName = (name: string) => name.normalize('NFKC').trim().replace(/\s+/gu, ' ');
export const skillNameKey = (name: string) => cleanSkillName(name).toLowerCase();

export type PostingCustomSkill = { name: string; levelId: number };

export function EmployerSkillFields({ levels, selected, onChange, disabled, maxSkills = MAX_POSTING_SKILLS, excludedNames }: {
  levels: EmployerReference[];
  selected: EmployerRoleSkill[];
  onChange: (skills: EmployerRoleSkill[]) => void;
  disabled?: boolean;
  maxSkills?: number;
  excludedNames?: ReadonlySet<string>;
}) {
  const [search, setSearch] = useState('');
  const [skillId, setSkillId] = useState('');
  const [levelId, setLevelId] = useState('');
  const keyword = useDeferredValue(search.trim());
  const skills = useQuery({
    queryKey: ['employer', 'skills', keyword],
    queryFn: ({ signal }) => searchEmployerSkills(keyword, signal),
  });
  const options = (skills.data ?? []).filter(({ id, label }) => !selected.some((skill) => skill.skillId === id)
    && !excludedNames?.has(skillNameKey(label)));
  const candidate = options.find(({ id }) => String(id) === skillId);

  return (
    <fieldset disabled={disabled} className="space-y-2 rounded-lg border border-slate-200 p-3">
      <legend className="px-1 text-sm font-semibold">Required skills</legend>
      <label className="block space-y-1 text-sm font-medium">Search skills by name or code
        <input className="form-input" value={search} onChange={(event) => { setSearch(event.target.value); setSkillId(''); }} maxLength={100} />
      </label>
      {skills.isError && <p role="alert" className="text-sm text-red-800">Skill search failed. <button type="button" className="underline" onClick={() => void skills.refetch()}>Retry</button></p>}
      {skills.isSuccess && skills.data.length === 0 && <p className="text-sm text-slate-600">No active skills match this search.</p>}
      <div className="grid items-end gap-2 sm:grid-cols-[2fr_1fr_auto]">
        <EmployerSelect label="Skill" value={skillId} onChange={(event) => setSkillId(event.target.value)} options={options} />
        <EmployerSelect label="Skill level" value={levelId} onChange={(event) => setLevelId(event.target.value)} options={levels} />
        <button type="button" className="btn-outline" disabled={!candidate || !levelId || selected.length >= maxSkills} onClick={() => {
          if (!candidate) return;
          onChange([...selected, { skillId: candidate.id, label: candidate.label, levelId: Number(levelId) }]);
          setSkillId('');
          setLevelId('');
        }}>Add skill</button>
      </div>
      {selected.length > 0 && <ul className="space-y-2" aria-label="Selected skills">
        {selected.map((skill) => <li key={skill.skillId} className="grid items-end gap-2 sm:grid-cols-[2fr_1fr_auto]">
          <span className="pb-2 text-sm">{skill.label}</span>
          <EmployerSelect label={`Level for ${skill.label}`} value={String(skill.levelId)} options={levels} required
            onChange={(event) => onChange(selected.map((item) =>
              item.skillId === skill.skillId ? { ...item, levelId: Number(event.target.value) } : item))} />
          <button type="button" className="btn-outline" aria-label={`Remove ${skill.label}`}
            onClick={() => onChange(selected.filter(({ skillId }) => skillId !== skill.skillId))}>Remove</button>
        </li>)}
      </ul>}
    </fieldset>
  );
}

export function PostingCustomSkillFields({ levels, selected, onChange, disabled, catalogSkills }: {
  levels: EmployerReference[];
  selected: PostingCustomSkill[];
  onChange: (skills: PostingCustomSkill[]) => void;
  disabled: boolean;
  catalogSkills: EmployerRoleSkill[];
}) {
  const [name, setName] = useState('');
  const [level, setLevel] = useState('');
  const cleanName = cleanSkillName(name);
  const duplicate = [...catalogSkills.map(skill => skill.label), ...selected.map(skill => skill.name)]
    .some(label => skillNameKey(label) === skillNameKey(cleanName));
  const atLimit = catalogSkills.length + selected.length >= MAX_POSTING_SKILLS;
  return (
    <fieldset disabled={disabled} className="space-y-3 rounded-lg border border-slate-200 p-3">
      <legend className="px-1 text-sm font-semibold">Custom skills for this vacancy</legend>
      <div className="grid items-end gap-2 sm:grid-cols-[2fr_1fr_auto]">
        <label className="form-label mb-0">Custom skill name
          <input className="form-input" value={name} onChange={event => setName(event.target.value)} maxLength={150} />
        </label>
        <EmployerSelect label="Custom skill level" options={levels} value={level} onChange={event => setLevel(event.target.value)} />
        <button type="button" className="btn-outline" disabled={!level || !cleanName || cleanName.length > 150 || duplicate || atLimit}
          onClick={() => {
            onChange([...selected, { name: cleanName, levelId: Number(level) }]);
            setName('');
            setLevel('');
          }}>Add custom skill</button>
      </div>
      {duplicate && <p className="text-sm text-slate-700" role="status">This skill is already listed for this vacancy.</p>}
      {atLimit && <p className="text-sm text-slate-700">This vacancy has the maximum of {MAX_POSTING_SKILLS} skills.</p>}
      {selected.length > 0 && <ul className="space-y-2" aria-label="Selected custom skills">
        {selected.map(skill => <li key={skillNameKey(skill.name)} className="grid items-end gap-2 sm:grid-cols-[2fr_1fr_auto]">
          <span className="pb-2 text-sm">{skill.name}</span>
          <EmployerSelect label={`Level for ${skill.name}`} options={levels} value={String(skill.levelId)} required
            onChange={event => onChange(selected.map(item => item === skill ? { ...item, levelId: Number(event.target.value) } : item))} />
          <button type="button" className="btn-outline" aria-label={`Remove ${skill.name}`}
            onClick={() => onChange(selected.filter(item => item !== skill))}>Remove</button>
        </li>)}
      </ul>}
    </fieldset>
  );
}
