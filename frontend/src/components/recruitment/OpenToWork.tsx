import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import { getOpenToWork, saveOpenToWork } from '@/api/recruitmentApi';
import { ErrorState } from '@/components/feedback/ErrorState';
import { EmployerFormError } from '@/pages/employer/EmployerUi';

export function OpenToWork({ traineeId }: { traineeId: number }) {
  const client = useQueryClient();
  const key = ['recruitment', 'open-to-work', traineeId];
  const preference = useQuery({ queryKey: key, queryFn: ({ signal }) => getOpenToWork(signal) });
  const save = useMutation({
    mutationFn: saveOpenToWork,
    onSuccess: value => { client.setQueryData(key, value); },
  });
  return <section className="card space-y-3" aria-label="Open to Work">
    <h2 className="section-title">Open to Work</h2>
    <p className="text-sm text-slate-700">Employers can invite you to apply when you match their vacancy. Turning this on shares your name, education, skill match and employment history with those employers before you apply.</p>
    {preference.isError && <ErrorState error={preference.error} title="Unable to load job availability" onRetry={() => void preference.refetch()} />}
    {preference.data && <label className="flex items-center gap-2 font-medium">
      <input type="checkbox" checked={preference.data.openToWork} disabled={save.isPending}
        onChange={event => save.mutate(event.target.checked)} /> Open to Work
    </label>}
    {save.isError && <EmployerFormError error={save.error} />}
    <div className="flex flex-wrap gap-4 text-sm text-navy">
      <Link className="underline" to="/trainee/consent">Manage employer sharing consent</Link>
      <Link className="underline" to="/trainee/jobs?view=invitations">View job invitations</Link>
    </div>
  </section>;
}
