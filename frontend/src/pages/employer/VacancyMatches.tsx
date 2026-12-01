import { useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getVacancyMatches, sendJobInvitation } from '@/api/recruitmentApi';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingSpinner } from '@/components/feedback/LoadingSpinner';
import { RecruitmentHistory } from '@/components/recruitment/RecruitmentHistory';
import { EmployerFormError, showStatus } from './EmployerUi';

export function VacancyMatches({ posting }: { posting: number }) {
  const [visible, setVisible] = useState(false);
  const client = useQueryClient();
  const key = ['recruitment', 'matches', posting];
  const matches = useQuery({ queryKey: key, queryFn: ({ signal }) => getVacancyMatches(posting, signal),
    enabled: visible, refetchInterval: visible ? 15_000 : false });
  const invite = useMutation({
    mutationFn: (trainee: number) => sendJobInvitation(posting, trainee),
    onSuccess: async () => { await client.invalidateQueries({ queryKey: key }); },
  });
  return <section className="card space-y-3" aria-label="Matching trainees">
    <div className="flex flex-wrap items-center justify-between gap-2">
      <div>
        <h2 className="text-lg font-semibold text-navy">Matching trainees</h2>
        <p className="text-sm text-slate-600">Open to Work trainees who meet at least 70% of the vacancy’s required skill levels.</p>
      </div>
      <button className="btn-secondary" type="button" aria-expanded={visible} onClick={() => setVisible(!visible)}>
        {visible ? 'Hide matching trainees' : 'Show matching trainees'}
      </button>
    </div>
    {visible && (matches.isPending ? <LoadingSpinner label="Finding matching trainees" /> : matches.isError ? (
      <ErrorState error={matches.error} title="Unable to load matching trainees" onRetry={() => void matches.refetch()} />
    ) : matches.data.length > 0 ? <ul className="grid gap-3 lg:grid-cols-2">
      {matches.data.map(match => <li key={match.traineeId} className="space-y-3 rounded border border-slate-200 p-3">
        <div className="flex flex-wrap items-start justify-between gap-2">
          <div><h3 className="font-semibold text-navy">{match.name}</h3><p className="text-sm">{match.education}</p></div>
          <span className="badge-info">{match.matchPercent}% match</span>
        </div>
        <p className="text-sm">{match.matchedSkills} of {match.requiredSkills} required levels met · {match.assessedMatches} assessed · {match.matchedSkills - match.assessedMatches} self-reported</p>
        <p className="text-sm">{match.certificateCount} relevant issued certificates{match.bestScore != null && ` · Best assessment ${match.bestScore}%`}</p>
        <RecruitmentHistory history={match.employmentHistory} />
        {match.invitationStatus ? <span className="badge-info">{match.invitationStatus === 'PENDING' ? 'Invited' : showStatus(match.invitationStatus)}</span>
          : <button className="btn-primary" type="button" disabled={invite.isPending}
            onClick={() => invite.mutate(match.traineeId)}>Invite to apply</button>}
        {invite.isError && invite.variables === match.traineeId && <EmployerFormError error={invite.error} />}
      </li>)}
    </ul> : <p className="text-sm text-slate-600">No trainees currently meet the shortlist requirements.</p>)}
  </section>;
}
