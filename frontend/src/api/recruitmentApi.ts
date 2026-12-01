import { apiClient, apiDownload, apiGet, apiGetPaged, apiPut, apiUpload, apiUploadEnvelope } from './client';
import type { EmployerVacancy } from './employerApi';
import type { MisFilters } from './misApi';

const base = '/api/v1/recruitment';
const traineeVacancy = (posting: number) => `${base}/vacancies/${posting}`;
const employerVacancy = (posting: number) => `${base}/employer/vacancies/${posting}`;
const applicationPath = (app: Application, employer: boolean) =>
  `${(employer ? employerVacancy : traineeVacancy)(app.postingId)}/applications/${app.id}`;

export type Round = { number: number; name: string; description: string };
export type Outcome = 'PASSED' | 'REJECTED' | 'WITHDRAWN' | 'NO_SHOW';
export type RoundResult = { round: number; name: string; outcome: Outcome; message?: string };
export type Training = { id: number; label: string; completedOn: string };
export type WorkHistory = { role?: string; employer?: string; location?: string; startDate: string; endDate?: string; selfReported: boolean };
export type Invitation = { id: number; vacancy: Vacancy; status: 'PENDING' | 'ACCEPTED' | 'DECLINED'; invitedAt: string };
export type TraineeMatch = {
  traineeId: number; name: string; education: string; matchPercent: number; matchedSkills: number; requiredSkills: number;
  assessedMatches: number; certificateCount: number; bestScore?: number; invitationStatus?: Invitation['status']; employmentHistory: WorkHistory[];
};

export interface Vacancy {
  id: number;
  title: string;
  description: string;
  employer: string;
  jobRole: string;
  engagement: string;
  qualification?: string;
  degreeName?: string;
  state: string;
  district: string;
  openings: number;
  minPay: number;
  maxPay: number;
  payFrequency: string;
  currency: string;
  closesOn?: string;
  stage: 'INTAKE' | 'PAUSED' | 'SELECTION' | 'OFFERING' | 'CLOSED';
  currentRound: number;
  canApply: boolean;
  rounds: Round[];
  skills: EmployerVacancy['skills'];
}

export interface Application {
  documentsVerified?: boolean;
  id: number;
  postingId: number;
  vacancy: string;
  employer: string;
  status: string;
  appliedOn: string;
  currentRound: number;
  results: RoundResult[];
  enrollmentId?: number;
  employmentId?: number;
  offer?: {
    pay: number;
    payFrequency: string;
    expectedJoining: string;
    deadline: string;
    acceptedAt?: string;
    message?: string;
    filename: string;
  };
  name?: string;
  email?: string;
  phone?: string;
  education?: string;
  degreeName?: string;
  resumeName?: string;
  canReview: boolean;
  employmentHistory?: WorkHistory[];
}

export interface ApplicationProfile {
  name: string;
  email?: string;
  phone?: string;
  education?: string;
  sharingConsent: boolean;
  processingConsent: boolean;
  missing: string[];
  trainings: Training[];
  employmentHistory?: WorkHistory[];
}

export interface RecruitmentCounts {
  applications: number;
  offers: number;
  accepted: number;
  joined: number;
  expired: number;
  rounds: { name: string; passed: number; rejected: number; withdrawn: number; noShow: number }[];
}

export const findVacancies = (search: string, page: number, signal?: AbortSignal) =>
  apiGetPaged<Vacancy>(`${base}/vacancies`, { params: { search, page }, signal });
export const getApplicationProfile = (signal?: AbortSignal) =>
  apiGet<ApplicationProfile>(`${base}/profile`, { signal });
export const getApplications = (signal?: AbortSignal) =>
  apiGet<Application[]>(`${base}/applications`, { signal });
type Availability = { openToWork: boolean };
export const getOpenToWork = (signal?: AbortSignal) => apiGet<Availability>(`${base}/open-to-work`, { signal });
export const saveOpenToWork = (openToWork: boolean) => apiPut<Availability, Availability>(`${base}/open-to-work`, { openToWork });
export const getJobInvitations = (signal?: AbortSignal) => apiGet<Invitation[]>(`${base}/invitations`, { signal });
export const declineJobInvitation = (id: number) => apiClient.post(`${base}/invitations/${id}/decline`);
export const getVacancyMatches = (posting: number, signal?: AbortSignal) => apiGet<TraineeMatch[]>(`${employerVacancy(posting)}/matches`, { signal });
export const sendJobInvitation = (posting: number, trainee: number) => apiClient.post(`${employerVacancy(posting)}/invitations/${trainee}`);
export const getRecruitmentCounts = (filters: MisFilters, signal?: AbortSignal) =>
  apiGet<RecruitmentCounts>('/api/v1/dashboards/mis/recruitment', { params: filters, signal });

function withDocument(part: string, input: object, filePart: string, file?: File) {
  const form = new FormData();
  form.append(part, new Blob([JSON.stringify(input)], { type: 'application/json' }));
  if (file) form.append(filePart, file);
  return form;
}

export const applyForVacancy = (posting: number, input: { degreeName?: string; enrollmentId?: number; invitationId?: number }, resume?: File) =>
  apiUpload<number>(`${traineeVacancy(posting)}/applications`, withDocument('application', input, 'resume', resume));
export const respondToOffer = (app: Application, decision: 'ACCEPT' | 'DECLINE') =>
  apiClient.post(`${applicationPath(app, false)}/response`, { decision });
export const linkJobTraining = (app: Application, enrollmentId?: number) =>
  apiClient.put(`${applicationPath(app, false)}/training`, { enrollmentId });
export const getOfferLetter = (app: Application) => apiDownload(`${applicationPath(app, false)}/letter`);
export const getResume = (app: Application) => apiDownload(`${applicationPath(app, true)}/resume`);
export const getRecruitmentWorkspace = (posting: number, round: number | undefined, signal?: AbortSignal) =>
  apiGet<{ vacancy: Vacancy; candidates: Application[] }>(employerVacancy(posting), { params: { round }, signal });
export const editVacancy = (posting: number, input: { title: string; description: string; closingDate?: string }) =>
  apiClient.put(employerVacancy(posting), input);
export const setVacancyPaused = (posting: number, paused: boolean) =>
  apiClient.post(`${employerVacancy(posting)}/intake`, null, { params: { paused } });
export const closeVacancy = (posting: number) => apiClient.post(`${employerVacancy(posting)}/close`);
export const advanceRound = (posting: number, round: number) =>
  apiClient.post(`${employerVacancy(posting)}/advance`, null, { params: { round } });
export const saveRoundResult = (app: Application, round: number, input: { outcome: Outcome; message?: string }) =>
  apiClient.put(`${applicationPath(app, true)}/rounds/${round}`, input);
export async function sendOffer(app: Application, input: {
  pay: number; payFrequencyId: number; expectedJoining: string; deadline: string; message?: string;
}, letter: File) {
  await apiUploadEnvelope<void>(`${applicationPath(app, true)}/offer`, withDocument('offer', input, 'letter', letter));
}
export const confirmJoining = (app: Application, actualJoining: string) =>
  apiClient.post(`${applicationPath(app, true)}/join`, { actualJoining });
export const markDidNotJoin = (app: Application) => apiClient.post(`${applicationPath(app, true)}/did-not-join`);
