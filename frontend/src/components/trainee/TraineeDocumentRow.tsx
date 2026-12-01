import { downloadTraineeDocument, type DocumentStatus, type TraineeDocument } from '@/api/traineeDocumentApi';
import { DownloadRecruitmentPdf } from '@/components/recruitment/RecruitmentDetails';

export const documentStatusLabels: Record<DocumentStatus, string> = {
  PENDING: 'Pending review', VERIFIED: 'Verified', REJECTED: 'Rejected',
};

const statusClasses: Record<DocumentStatus, string> = {
  PENDING: 'badge-warning', VERIFIED: 'badge-success', REJECTED: 'badge-error',
};

export function TraineeDocumentStatus({ status }: { status: DocumentStatus }) {
  return <span className={statusClasses[status]}>{documentStatusLabels[status]}</span>;
}

export function TraineeDocumentDownload({ document, reviewer = false }: { document: TraineeDocument; reviewer?: boolean }) {
  const suffix = document.mediaType === 'image/jpeg' ? 'jpg' : document.mediaType === 'image/png' ? 'png' : 'pdf';
  return <DownloadRecruitmentPdf fetchPdf={() => downloadTraineeDocument(document.id, reviewer)}
    filename={`document-${document.id}.${suffix}`} label="Download document" />;
}
