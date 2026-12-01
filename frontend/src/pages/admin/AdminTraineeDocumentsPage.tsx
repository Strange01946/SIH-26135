import { useDeferredValue, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { documentReviewKey, getDocumentReviewQueue, reviewTraineeDocument, type DocumentReviewRow, type DocumentStatus } from '@/api/traineeDocumentApi';
import { Modal } from '@/components/common/Modal';
import { EmptyState } from '@/components/feedback/EmptyState';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingSpinner } from '@/components/feedback/LoadingSpinner';
import { DocumentVerifiedTick } from '@/components/trainee/DocumentVerifiedTick';
import { documentStatusLabels, TraineeDocumentDownload, TraineeDocumentStatus } from '@/components/trainee/TraineeDocumentRow';
import { EmployerFormError, EmployerPager } from '@/pages/employer/EmployerUi';

export default function AdminTraineeDocumentsPage() {
  const [status, setStatus] = useState<DocumentStatus>('PENDING');
  const [search, setSearch] = useState('');
  const keyword = useDeferredValue(search);
  const [page, setPage] = useState(0);
  const [target, setTarget] = useState<DocumentReviewRow>();
  const [decision, setDecision] = useState<'VERIFIED' | 'REJECTED' | ''>('');
  const client = useQueryClient();
  const queue = useQuery({ queryKey: [...documentReviewKey, status, keyword, page],
    queryFn: ({ signal }) => getDocumentReviewQueue(status, keyword, page, signal), retry: false });
  const review = useMutation({
    mutationFn: (form: FormData) => reviewTraineeDocument(target!.document, {
      status: decision as 'VERIFIED' | 'REJECTED', reason: String(form.get('reason') ?? '').trim() || undefined,
      masked: form.get('masked') === 'on',
    }),
    onSuccess: async () => {
      setTarget(undefined);
      setPage(0);
      await client.invalidateQueries({ queryKey: documentReviewKey });
    },
  });

  return <div className="space-y-5">
    <header className="card">
      <h1 className="text-2xl font-bold text-navy">Trainee document review</h1>
      <p className="text-sm text-slate-700">Review submissions for trainees in your assigned jurisdiction.</p>
    </header>
    <div className="grid gap-3 sm:grid-cols-2">
      <label className="form-label">Search by name or registration number
        <input className="form-input" type="search" maxLength={100} value={search}
          onChange={event => { setSearch(event.target.value); setPage(0); }} />
      </label>
      <label className="form-label">Review status
        <select className="form-input" value={status} onChange={event => { setStatus(event.target.value as DocumentStatus); setPage(0); }}>
          {Object.entries(documentStatusLabels).map(([value, label]) => <option value={value} key={value}>{label}</option>)}
        </select>
      </label>
    </div>
    {queue.isPending ? <LoadingSpinner label="Loading document review queue" />
      : queue.isError ? <ErrorState error={queue.error} title="Unable to load document reviews" onRetry={() => void queue.refetch()} />
        : queue.data.content.length === 0 ? <EmptyState title="No matching documents" />
          : <>
            <ul className="grid gap-4 lg:grid-cols-2">{queue.data.content.map(row => <li className="card space-y-3" key={row.document.id}>
              <div className="flex flex-wrap justify-between gap-2">
                <h2 className="font-semibold text-navy">{row.candidate}<DocumentVerifiedTick verified={row.documentsVerified} /></h2>
                <TraineeDocumentStatus status={row.document.status} />
              </div>
              <p className="text-sm text-slate-700">{row.registrationNumber} · {row.district}, {row.state}</p>
              <p className="text-sm">{row.document.requirementLabel}{row.document.slot === 'IDENTITY' && ` · ${row.document.typeLabel}`}</p>
              {row.document.rejectionReason && <p className="break-words text-sm text-red-900">{row.document.rejectionReason}</p>}
              <div className="flex flex-wrap gap-2">
                <TraineeDocumentDownload document={row.document} reviewer />
                {row.document.status === 'PENDING' && <button type="button" className="btn-primary" onClick={() => {
                  setTarget(row); setDecision(''); review.reset();
                }}>Review document</button>}
              </div>
            </li>)}</ul>
            <EmployerPager data={queue.data} onPage={setPage} />
          </>}
    <Modal open={!!target} title="Review trainee document" onClose={() => { if (!review.isPending) setTarget(undefined); }}>
      {target && <form className="space-y-4 p-6" onSubmit={event => {
        event.preventDefault();
        if (decision && !review.isPending) review.mutate(new FormData(event.currentTarget));
      }}>
        <p className="font-semibold">{target.candidate}<DocumentVerifiedTick verified={target.documentsVerified} /> · {target.document.requirementLabel}</p>
        {target.document.slot === 'IDENTITY' && <p className="text-sm">{target.document.typeLabel}</p>}
        <TraineeDocumentDownload document={target.document} reviewer />
        <label className="form-label">Decision
          <select className="form-input" value={decision} required onChange={event => setDecision(event.target.value as typeof decision)}>
            <option value="">Select a decision</option><option value="VERIFIED">Verify</option><option value="REJECTED">Reject</option>
          </select>
        </label>
        {decision === 'REJECTED' && <label className="form-label">Reason for rejection
          <textarea className="form-input" name="reason" rows={3} maxLength={500} required />
        </label>}
        {decision === 'VERIFIED' && ['AADHAAR', 'BANK_CREDIT'].includes(target.document.type) && <label className="flex items-start gap-2 text-sm">
          <input className="mt-1" type="checkbox" name="masked" required />
          <span>{target.document.type === 'AADHAAR' ? 'I checked that only the last four Aadhaar digits are visible.'
            : 'I checked that full account numbers and unrelated transactions are masked.'}</span>
        </label>}
        {review.isError && <EmployerFormError error={review.error} />}
        <button type="submit" className="btn-primary" disabled={review.isPending}>Save decision</button>
      </form>}
    </Modal>
  </div>;
}
