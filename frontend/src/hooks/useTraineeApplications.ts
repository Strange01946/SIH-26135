import { useEffect, useRef } from 'react';
import { useQuery, useQueryClient, type QueryClient } from '@tanstack/react-query';
import { getApplications, type Application } from '@/api/recruitmentApi';
import { ownDocumentsKey } from '@/api/traineeDocumentApi';

export const traineeApplicationsKey = (traineeId?: number) => ['recruitment', 'my-applications', traineeId] as const;

export function refreshTraineeEmployment(client: QueryClient, traineeId?: number) {
  return Promise.all([
    client.invalidateQueries({ queryKey: ['trainee', 'employment-history', traineeId] }),
    client.invalidateQueries({ queryKey: ['trainee', 'recorded-career-status', traineeId] }),
    client.invalidateQueries({ queryKey: ['trainee', 'outcomes', traineeId] }),
    client.invalidateQueries({ queryKey: ['trainee', 'own-profile'] }),
    client.invalidateQueries({ queryKey: ['trainee', 'identity'] }),
    client.invalidateQueries({ queryKey: ['trainee', 'profile-share'] }),
    client.invalidateQueries({ queryKey: ownDocumentsKey }),
  ]);
}

export function useTraineeApplications(traineeId?: number, trackAll = false) {
  const client = useQueryClient();
  const previous = useRef<{ traineeId: number; applications: Application[] } | null>(null);
  const applications = useQuery({
    queryKey: traineeApplicationsKey(traineeId),
    queryFn: ({ signal }) => getApplications(signal),
    enabled: Boolean(traineeId),
    retry: false,
    refetchOnWindowFocus: 'always',
    refetchInterval: query => trackAll || query.state.data?.some(app => app.status === 'OFFER_ACCEPTED') ? 15_000 : false,
  });

  useEffect(() => {
    if (!traineeId || !applications.data) return;
    const last = previous.current;
    previous.current = { traineeId, applications: applications.data };
    if (last?.traineeId !== traineeId) return;

    const pending = new Set(last.applications.filter(app => app.status === 'OFFER_ACCEPTED').map(app => app.id));
    if (applications.data.some(app => app.status === 'JOINED' && pending.has(app.id))) {
      void refreshTraineeEmployment(client, traineeId);
    }
  }, [applications.data, client, traineeId]);

  const pendingOffers = applications.data?.filter(app => app.status === 'OFFER_ACCEPTED' && app.offer) ?? [];
  return { applications, pendingOffers };
}
