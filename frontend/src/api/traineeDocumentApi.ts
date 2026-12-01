import { apiClient, apiDownload, apiGet, apiGetPaged, apiUpload, apiUploadEnvelope } from './client';
import type { components } from './generated/api.types';

const own = '/api/v1/trainees/me/documents';
const review = '/api/v1/admin/trainee-documents';
export const documentReviewerAuthorities = ['role_super_admin', 'role_state_admin', 'role_district_officer'];
export const ownDocumentsKey = ['trainee', 'documents'] as const;
export const documentReviewKey = ['trainee-documents', 'admin'] as const;
export type DocumentStatus = 'PENDING' | 'VERIFIED' | 'REJECTED';
export type DocumentProof = NonNullable<components['schemas']['TraineeDocument']['type']>;
export interface TraineeDocument {
  id: number;
  slot: string;
  requirementLabel: string;
  type: DocumentProof;
  typeLabel: string;
  mediaType: string;
  version: number;
  status: DocumentStatus;
  submittedAt: string;
  reviewedAt?: string;
  rejectionReason?: string;
}
export interface DocumentRequirement {
  slot: string;
  label: string;
  education: boolean;
  applicability: 'REQUIRED';
  proofOptions: { type: DocumentProof; label: string }[];
  document?: TraineeDocument;
  proofContext: string;
}
interface DocumentChecklist {
  checklist: DocumentRequirement[];
  educationLevel?: string;
  employmentStatusCode: string;
  employmentStatus: string;
  documentsVerified: boolean;
  previousStatusProofs: TraineeDocument[];
}
export interface DocumentReviewRow {
  candidate: string;
  registrationNumber: string;
  district: string;
  state: string;
  documentsVerified: boolean;
  document: TraineeDocument;
}

function multipart(file: File, submission: object) {
  const form = new FormData();
  form.append('submission', new Blob([JSON.stringify(submission)], { type: 'application/json' }));
  form.append('file', file, 'document');
  return form;
}

export const getOwnDocuments = (signal?: AbortSignal) =>
  apiGet<DocumentChecklist>(own, { signal });

type Submission = { proofType?: DocumentProof; masked: boolean };

export const uploadTraineeDocument = (file: File, input: Submission & { slot: string; proofContext: string }) =>
  apiUpload<number>(own, multipart(file, input));

export async function replaceTraineeDocument(document: TraineeDocument, file: File, input: Submission) {
  await apiUploadEnvelope<void>(`${own}/${document.id}/replacement`, multipart(file, { version: document.version, ...input }));
}

export const getDocumentReviewQueue = (status: DocumentStatus, search: string, page: number, signal?: AbortSignal) =>
  apiGetPaged<DocumentReviewRow>(review, { params: { status, search, page }, signal });

export async function reviewTraineeDocument(document: TraineeDocument,
  input: { status: 'VERIFIED' | 'REJECTED'; reason?: string; masked: boolean }) {
  await apiClient.post(`${review}/${document.id}/verdict`, { ...input, version: document.version });
}

export const downloadTraineeDocument = (id: number, reviewMode: boolean) =>
  apiDownload(`${reviewMode ? review : own}/${id}/file`);
