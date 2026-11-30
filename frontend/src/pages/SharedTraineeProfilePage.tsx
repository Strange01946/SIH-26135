import { useQuery } from '@tanstack/react-query';
import { useLocation } from 'react-router-dom';
import { profileShareUrl, resolveProfileShare } from '@/api/profileShareApi';
import { LoadingSpinner } from '@/components/feedback/LoadingSpinner';
import { SharedProfileCard } from '@/components/trainee/SharedProfileCard';

export default function SharedTraineeProfilePage() {
  const token = useLocation().hash.slice(1);
  const validLink = /^[0-9a-f]{64}$/.test(token);
  const profile = useQuery({
    queryKey: ['public-profile', token],
    queryFn: ({ signal }) => resolveProfileShare(token, signal),
    enabled: validLink, retry: false, gcTime: 0,
    refetchOnMount: 'always', refetchOnWindowFocus: 'always',
  });
  return (
    <main className="min-h-screen bg-linear-to-br from-[#f0e9fa] via-[#fbf5e8] to-[#e0f1ea] px-4 py-10 sm:py-16">
      <title>Shared trainee profile</title>
      <meta name="robots" content="noindex, nofollow, noarchive" />
      <meta name="referrer" content="no-referrer" />
      <div className="mx-auto max-w-4xl space-y-4">
        <h1 className="text-sm font-bold text-[#49306c]">Shared trainee profile</h1>
        {validLink && profile.isPending ? <LoadingSpinner label="Loading shared profile" />
          : profile.isError ? <div role="alert" className="card space-y-3 p-5">
            <p>Could not load the shared profile.</p>
            <button type="button" className="btn-secondary" onClick={() => void profile.refetch()}>Retry</button>
          </div> : profile.data ? <SharedProfileCard card={profile.data} shareUrl={profileShareUrl(token)} />
            : <div className="card p-5"><p>This profile link is unavailable.</p></div>}
      </div>
    </main>
  );
}
