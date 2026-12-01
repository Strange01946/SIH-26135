import { useEffect, useState } from 'react';
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { Link } from 'react-router-dom';
import {
  getOwnDocuments, ownDocumentsKey, replaceTraineeDocument, uploadTraineeDocument,
  type DocumentProof, type DocumentRequirement,
} from '@/api/traineeDocumentApi';
import { Modal } from '@/components/common/Modal';
import { ErrorState } from '@/components/feedback/ErrorState';
import { LoadingSpinner } from '@/components/feedback/LoadingSpinner';
import { DocumentVerifiedTick } from '@/components/trainee/DocumentVerifiedTick';
import { TraineeDocumentDownload, TraineeDocumentStatus } from '@/components/trainee/TraineeDocumentRow';
import { EmployerFormError } from '@/pages/employer/EmployerUi';
import { useAuth } from '@/context/AuthContext';
import type { TraineeProfile } from '@/types/trainee';

export default function TraineeDocumentsPage() {
  const [upload, setUpload] = useState<DocumentRequirement>();
  const [proofType, setProofType] = useState<DocumentProof | ''>('');
  const { user } = useAuth();
  const client = useQueryClient();
  const documents = useQuery({ queryKey: ownDocumentsKey, queryFn: ({ signal }) => getOwnDocuments(signal), retry: false,
    refetchOnMount: 'always', refetchOnWindowFocus: 'always', refetchInterval: 15_000 });
  const verified = documents.data?.documentsVerified;
  useEffect(() => {
    if (!user?.id || verified === undefined) return;
    client.setQueryData<TraineeProfile>(['trainee', 'identity', user.id], current =>
      current && { ...current, documentsVerified: verified });
  }, [client, user?.id, verified]);

  const refresh = () => Promise.all([
    client.invalidateQueries({ queryKey: ownDocumentsKey }),
    client.invalidateQueries({ queryKey: ['trainee', 'identity'] }),
    client.invalidateQueries({ queryKey: ['trainee', 'own-profile'] }),
    client.invalidateQueries({ queryKey: ['trainee', 'profile-share'] }),
  ]);
  const save = useMutation({
    mutationFn: async (form: FormData) => {
      if (!upload) return;
      const file = form.get('file') as File;
      const input = { proofType: proofType || undefined, masked: form.get('masked') === 'on' };
      if (upload.document) await replaceTraineeDocument(upload.document, file, input);
      else await uploadTraineeDocument(file, { slot: upload.slot, proofContext: upload.proofContext, ...input });
    },
    onSuccess: async () => {
      setUpload(undefined);
      await refresh();
    },
    onError: () => { void client.invalidateQueries({ queryKey: ownDocumentsKey }); },
  });
  function open(item: DocumentRequirement) {
    save.reset();
    setProofType(item.proofOptions.find(option => option.type === item.document?.type)?.type ?? '');
    setUpload(item);
  }

  const checklist = documents.data;
  const required = checklist?.checklist ?? [];
  const statusDocuments = required.filter(item => !item.education && item.slot !== 'IDENTITY' && item.slot !== 'PAN');
  const verifiedCount = required.filter(item => item.document?.status === 'VERIFIED').length;

  return <div className="space-y-5">
    <header className="card">
      <h2 className="text-2xl font-bold text-navy">My Documents</h2>
      <p className="text-sm text-slate-700">Upload each required item for government review.</p>
      {checklist && <p className="mt-3 text-sm font-medium" role="status">
        {checklist.documentsVerified ? <>All required documents are verified<DocumentVerifiedTick verified /></>
          : `${verifiedCount} of ${required.length} required documents verified`}
      </p>}
    </header>
    {documents.isPending ? <LoadingSpinner label="Loading your document checklist" />
      : documents.isError ? <ErrorState error={documents.error} title="Unable to load your document checklist" onRetry={() => void documents.refetch()} />
        : <>
          <section aria-labelledby="identity-docs" className="space-y-3">
            <h3 id="identity-docs" className="text-lg font-semibold text-navy">Identity</h3>
            <ul className="grid gap-4 lg:grid-cols-2">
              {required.filter(item => item.slot === 'IDENTITY' || item.slot === 'PAN').map(item =>
                <ChecklistItem key={item.slot} item={item} onUpload={open} />)}
            </ul>
          </section>
          <section aria-labelledby="status-docs" className="space-y-3">
            <h3 id="status-docs" className="text-lg font-semibold text-navy">Documents for your current status</h3>
            <p className="text-sm">Current status <strong>{documents.data.employmentStatus}</strong></p>
            {statusDocuments.length > 0 && <p className="text-sm text-slate-700">Upload proofs for your current details. A new job or pay change can make a previous proof out of date.</p>}
            {statusDocuments.length > 0 ? <ul className="grid gap-4 lg:grid-cols-2">
              {statusDocuments.map(item => <ChecklistItem key={item.slot} item={item} onUpload={open} />)}
            </ul> : <p className="text-sm text-slate-700">No additional proof is required for this status.</p>}
          </section>
          <section aria-labelledby="education-docs" className="space-y-3">
            <h3 id="education-docs" className="text-lg font-semibold text-navy">Education marksheets</h3>
            {documents.data.educationLevel ? <p className="text-sm">Profile education level <strong>{documents.data.educationLevel}</strong></p>
              : <p className="rounded-md bg-amber-50 p-3 text-sm text-amber-950">
                Set your highest completed education in <Link className="font-semibold underline" to="/trainee/profile">My Profile</Link> to see the marksheets you need and qualify for the blue tick.
              </p>}
            {documents.data.checklist.some(item => item.education) ? <ul className="grid gap-4 lg:grid-cols-2">
              {documents.data.checklist.filter(item => item.education).map(item => <ChecklistItem key={item.slot} item={item} onUpload={open} />)}
            </ul> : documents.data.educationLevel && <p className="text-sm">No marksheets are required at this education level.</p>}
          </section>
          {documents.data.previousStatusProofs?.length > 0 && <details className="card space-y-3">
            <summary className="cursor-pointer font-semibold text-navy">Previous status proofs</summary>
            <ul className="space-y-3">
              {documents.data.previousStatusProofs.map(document => <li key={document.id} className="flex flex-wrap items-center justify-between gap-2 border-t border-slate-200 pt-3">
                <div className="text-sm">
                  <p className="font-semibold">{document.typeLabel}</p>
                  <p>Submitted {document.submittedAt.slice(0, 10)} · {document.status === 'VERIFIED' ? 'Previously verified' : 'Superseded'}</p>
                </div>
                <TraineeDocumentDownload document={document} />
              </li>)}
            </ul>
          </details>}
        </>}
    <Modal open={!!upload} title={upload ? `${upload.document ? 'Re-upload' : 'Upload'} ${upload.label}` : 'Upload document'}
      onClose={() => { if (!save.isPending) setUpload(undefined); }}>
      {upload && <form className="space-y-4 p-6" onSubmit={event => {
        event.preventDefault();
        if (!save.isPending) save.mutate(new FormData(event.currentTarget));
      }}>
        {upload.proofOptions.length > 0 && <label className="form-label">
          {upload.slot === 'IDENTITY' ? 'Choose one identity proof' : 'Choose one document'}
          <select className="form-input" name="proofType" value={proofType}
            onChange={event => setProofType(event.target.value as DocumentProof | '')} required>
            <option value="">{upload.slot === 'IDENTITY' ? 'Select identity proof' : 'Select a document'}</option>
            {upload.proofOptions.map(option => <option key={option.type} value={option.type}>{option.label}</option>)}
          </select>
        </label>}
        <label className="form-label">Document file (PDF, JPEG, or PNG, up to 5 MB)
          <input className="form-input" name="file" type="file" accept=".pdf,.jpg,.jpeg,.png" required />
        </label>
        {(proofType === 'AADHAAR' || upload.slot === 'BANK_CREDIT') && <label className="flex items-start gap-2 text-sm">
          <input className="mt-1" name="masked" type="checkbox" required />
          <span>{proofType === 'AADHAAR' ? 'Only the last four Aadhaar digits are visible.'
            : 'I masked full account numbers and unrelated transactions.'}</span>
        </label>}
        {save.isError && <EmployerFormError error={save.error} />}
        <button type="submit" className="btn-primary" disabled={save.isPending}>{save.isPending ? 'Submitting…' : 'Submit for review'}</button>
      </form>}
    </Modal>
  </div>;
}

function ChecklistItem({ item, onUpload }: {
  item: DocumentRequirement; onUpload: (item: DocumentRequirement) => void;
}) {
  const document = item.document;
  return <li className="card space-y-3">
    <div className="flex flex-wrap items-center justify-between gap-2">
      <h4 className="font-semibold text-navy">{item.label}</h4>
      {document ? <TraineeDocumentStatus status={document.status} /> : <span className="badge-warning">Upload required</span>}
    </div>
    {!document && item.proofOptions.length > 0 && <p className="text-sm">Choose one of {item.proofOptions.map(option => option.label).join(', ')}.</p>}
    {document && <p className="text-sm text-slate-700">
      {item.proofOptions.length > 0 && `${document.typeLabel} · `}Submitted {document.submittedAt.slice(0, 10)}
    </p>}
    {document?.rejectionReason && <p className="break-words rounded bg-red-50 p-2 text-sm text-red-900">
      <strong>Rejection reason</strong> {document.rejectionReason}</p>}
    <div className="flex flex-wrap gap-2">
      {document && <TraineeDocumentDownload document={document} />}
      {(!document || document.status === 'REJECTED') && <button type="button" className="btn-primary" onClick={() => onUpload(item)}
        aria-label={`${document ? 'Re-upload' : 'Upload'} ${item.label}`}>{document ? 'Re-upload' : 'Upload'}</button>}
    </div>
  </li>;
}

