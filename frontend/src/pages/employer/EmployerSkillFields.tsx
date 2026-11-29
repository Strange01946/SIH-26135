import { useDeferredValue, useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { searchEmployerSkills, type EmployerReference, type EmployerRoleSkill } from '@/api/employerApi';
import { EmployerSelect } from './EmployerUi';

export function EmployerSkillFields({ levels, selected, onChange, disabled }: {
  levels: EmployerReference[];
  selected: EmployerRoleSkill[];
  onChange: (skills: EmployerRoleSkill[]) => void;
  disabled?: boolean;
}) {
  const [search, setSearch] = useState('');
  const [skillId, setSkillId] = useState('');
  const [levelId, setLevelId] = useState('');
  const keyword = useDeferredValue(search.trim());
  const skills = useQuery({
    queryKey: ['employer', 'skills', keyword],
    queryFn: ({ signal }) => searchEmployerSkills(keyword, signal),
  });
  const options = (skills.data ?? []).filter(({ id }) => !selected.some((skill) => skill.skillId === id));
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
        <button type="button" className="btn-outline" disabled={!candidate || !levelId || selected.length >= 20} onClick={() => {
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
