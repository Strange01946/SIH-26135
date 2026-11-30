import { useRef, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { getProfileShare, profileShareUrl, publishProfileShare, revokeProfileShare,
  type ProfileShareEditor, type ProfileSharePreferences } from '@/api/profileShareApi';
import { Modal } from '@/components/common/Modal';
import { LoadingSpinner } from '@/components/feedback/LoadingSpinner';
import { ErrorState } from '@/components/feedback/ErrorState';
import { SharedProfileCard } from '@/components/trainee/SharedProfileCard';
import { Link } from 'react-router-dom';

export function TraineeProfileShare({ traineeId }: { traineeId: number }) {
  const [open, setOpen] = useState(false);
  const key = ['trainee', 'profile-share', traineeId] as const;
  const share = useQuery({
    queryKey: key, queryFn: ({ signal }) => getProfileShare(signal), enabled: open,
    retry: false, refetchOnMount: 'always', refetchOnWindowFocus: 'always',
  });

  return (
    <section aria-labelledby="profile-share-heading"
      className="flex flex-wrap items-center justify-between gap-4 rounded-xl border border-[#e4d9f1] bg-linear-to-r from-[#f3ebfa] via-[#fff7e8] to-[#e7f5ee] p-5">
      <div>
        <h3 id="profile-share-heading" className="section-title text-[#34264c]">Shareable career card</h3>
        <p className="mt-1 text-sm text-[#4d4260]">Show employers your skills, completed training and certificates.</p>
      </div>
      <button type="button" className="btn-primary" onClick={() => {
        setOpen(true);
        void share.refetch();
      }}>Share my profile</button>
      <Modal open={open} onClose={() => setOpen(false)} title="Share my profile" className="max-w-6xl">
        {share.isPending || (share.isFetching && !share.data) ? <LoadingSpinner label="Loading your career card" />
          : share.isError ? <div className="p-5"><ErrorState title="Could not load your career card" error={share.error}
            onRetry={() => void share.refetch()} /></div>
            : open && <ShareEditor data={share.data} queryKey={key} />}
      </Modal>
    </section>
  );
}

function initialPreferences(data: ProfileShareEditor): ProfileSharePreferences {
  const saved = data.publication?.preferences;
  if (!saved) {
    return { skillKeys: data.skillOptions.slice(0, 3).map(option => option.key), location: 'HIDDEN', openToWork: false };
  }
  return {
    ...saved,
    skillKeys: saved.skillKeys.filter(key => data.skillOptions.some(option => option.key === key)),
    certificateId: data.certificateOptions.some(item => item.id === saved.certificateId) ? saved.certificateId : null,
  };
}

function ShareEditor({ data, queryKey }: { data: ProfileShareEditor; queryKey: readonly unknown[] }) {
  const [preferences, setPreferences] = useState(() => initialPreferences(data));
  const [notice, setNotice] = useState('');
  const linkField = useRef<HTMLInputElement>(null);
  const queryClient = useQueryClient();
  const publish = useMutation({
    mutationFn: publishProfileShare,
    onSuccess: (publication) => {
      queryClient.setQueryData<ProfileShareEditor>(queryKey, previous => previous && { ...previous, publication });
      setNotice(data.publication ? 'Shared profile updated.' : 'Share link is ready.');
    },
  });
  const revoke = useMutation({
    mutationFn: revokeProfileShare,
    onSuccess: () => {
      queryClient.setQueryData<ProfileShareEditor>(queryKey, previous => previous && { ...previous, publication: null });
      setNotice('Sharing turned off.');
    },
  });
  const busy = publish.isPending || revoke.isPending;
  const shareLink = data.publication ? profileShareUrl(data.publication.token) : '';
  const location = preferences.location === 'DISTRICT' ? [data.district, data.state].filter(Boolean).join(', ')
    : preferences.location === 'STATE' ? data.state : null;
  const card = {
    ...data.card, location, openToWork: preferences.openToWork,
    skills: preferences.skillKeys.flatMap(key => {
      const option = data.skillOptions.find(item => item.key === key);
      return option ? [option.skill] : [];
    }),
    certificate: data.certificateOptions.find(item => item.id === preferences.certificateId)?.certificate,
  };
  function change(values: Partial<ProfileSharePreferences>) {
    setPreferences(previous => ({ ...previous, ...values }));
    setNotice('');
    publish.reset();
    revoke.reset();
  }

  async function copyLink() {
    try {
      await navigator.clipboard.writeText(shareLink);
      setNotice('Link copied.');
    } catch {
      linkField.current?.focus();
      linkField.current?.select();
      setNotice('Link selected. Copy it with your keyboard or browser menu.');
    }
  }

  return (
    <div className="grid items-start gap-5 p-4 sm:p-6 lg:grid-cols-[minmax(14rem,0.7fr)_minmax(0,1.5fr)]">
      <form className="space-y-4" onSubmit={event => {
        event.preventDefault();
        if (busy || !data.canPublish) return;
        setNotice('');
        revoke.reset();
        publish.mutate(preferences);
      }}>
        <p className="text-sm text-slate-700">Anyone with the link can view this card. You can turn sharing off from this page.</p>
        {!data.canPublish && <p className="rounded-lg bg-amber-50 p-3 text-sm text-amber-950">
          Enable core data processing in <Link className="font-semibold underline" to="/trainee/consent">Privacy and consent</Link> to publish your card.
        </p>}
        <fieldset className="space-y-2" disabled={busy}>
          <legend className="text-sm font-semibold text-navy">Highlighted skills ({preferences.skillKeys.length}/3)</legend>
          {data.skillOptions.length ? <div className="max-h-37 space-y-1 overflow-y-auto rounded-lg border border-slate-200 p-2">
            {data.skillOptions.map(({ key, skill }) => {
              const checked = preferences.skillKeys.includes(key);
              return <label className="flex items-start gap-2 rounded p-1 text-sm" key={key}>
                <input type="checkbox" className="mt-0.5 size-4 shrink-0 accent-navy" checked={checked}
                  disabled={!checked && preferences.skillKeys.length >= 3} onChange={event => change({
                    skillKeys: event.target.checked ? [...preferences.skillKeys, key]
                      : preferences.skillKeys.filter(item => item !== key),
                  })} />
                <span className="wrap-anywhere">{skill.name} <span className="text-slate-600">
                  · {skill.assessed ? 'Assessed' : 'Self-reported'}</span></span>
              </label>;
            })}
          </div> : <p className="text-sm text-slate-600">Add skills to My Profile to highlight them on your card.</p>}
        </fieldset>
        <label className="form-label">Show location
          <select className="form-input" value={preferences.location} disabled={busy} onChange={event =>
            change({ location: event.target.value as ProfileSharePreferences['location'] })}>
            <option value="HIDDEN">Hidden</option>
            <option value="STATE">State or union territory</option>
            <option value="DISTRICT">District and state</option>
          </select>
        </label>
        <label className="flex items-center gap-2 text-sm">
          <input type="checkbox" className="size-4 accent-navy" disabled={busy} checked={preferences.openToWork}
            onChange={event => change({ openToWork: event.target.checked })} />
          Show Open to work
        </label>
        {data.certificateOptions.length > 0 && <label className="form-label">Certificate to share
          <select className="form-input" disabled={busy} value={preferences.certificateId ?? ''}
            onChange={event => change({ certificateId: Number(event.target.value) || null })}>
            <option value="">None</option>
            {data.certificateOptions.map(item => <option value={item.id} key={item.id}>{item.certificate.title} · {item.certificate.issuedOn}</option>)}
          </select>
        </label>}
        {publish.isError && <p role="alert" className="text-sm text-red-800">{publish.error.message}</p>}
        {revoke.isError && <p role="alert" className="text-sm text-red-800">{revoke.error.message}</p>}
        <div className="flex flex-wrap gap-2">
          <button type="submit" className="btn-primary" disabled={busy || !data.canPublish}>
            {publish.isPending ? 'Saving…' : shareLink ? 'Update shared card' : 'Publish share link'}
          </button>
          {shareLink && <button type="button" className="btn-secondary" disabled={busy} onClick={() => {
            setNotice('');
            publish.reset();
            revoke.mutate();
          }}>Turn off sharing</button>}
        </div>
        {shareLink && <div className="space-y-2 rounded-xl bg-[#f0ebf8] p-3">
          <label className="form-label">Share link
            <input ref={linkField} className="form-input" readOnly value={shareLink} />
          </label>
          <div className="flex flex-wrap items-center gap-2">
            <button type="button" className="btn-secondary" onClick={() => void copyLink()}>Copy link</button>
            <a href={shareLink} target="_blank" rel="noreferrer" className="text-sm font-semibold text-navy underline">
              Open shared card
            </a>
          </div>
        </div>}
        {notice && <p role="status" className="text-sm font-semibold text-emerald-900">{notice}</p>}
      </form>
      <div className="min-w-0 space-y-2">
        <p className="text-sm font-semibold text-[#49306c]">Preview</p>
        <SharedProfileCard card={card} shareUrl={shareLink || undefined} />
      </div>
    </div>
  );
}
