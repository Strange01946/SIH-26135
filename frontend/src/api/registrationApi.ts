import { apiGet, apiPost } from './client';
import type { components } from './generated/api.types';
import type { AuthResponse } from './types';

export interface ReferenceItem {
  id: number;
  code: string;
  name: string;
  parentId?: number;
}

export interface RegistrationReferenceData {
  genders: ReferenceItem[];
  states: ReferenceItem[];
  districts: ReferenceItem[];
  organizationTypes: ReferenceItem[];
  employmentStatuses: ReferenceItem[];
  educationLevels: ReferenceItem[];
}

export type RegisterTraineePayload = components['schemas']['RegisterTraineeRequest'];
export type RegisterTrainingProviderPayload = components['schemas']['RegisterTrainingProviderRequest'];
export type RegisterEmployerPayload = components['schemas']['RegisterEmployerRequest'];

export type RegistrationKind = 'TRAINEE' | 'TRAINING_PROVIDER' | 'EMPLOYER';
export const requestRegistrationEmailCode = (email: string, username: string, kind: RegistrationKind) =>
  apiPost<{ email: string; username: string; kind: RegistrationKind }, {
    challengeId: string; expiresInSeconds: number; resendAfterSeconds: number;
  }>('/api/v1/auth/register/email-otp', { email, username, kind }, { timeout: 60_000 });

export const verifyRegistrationEmailCode = (challengeId: string, code: string) =>
  apiPost<{ challengeId: string; code: string }, { verificationToken: string; expiresInSeconds: number }>(
    '/api/v1/auth/register/email-otp/verify', { challengeId, code });

export interface OnboardingApplicationResponse {
  applicationId: number;
  applicationNumber: string;
  applicantType: string;
  userId: number;
  username?: string;
  entityType: string;
  entityId: number;
  organizationName: string;
  contactPerson: string;
  contactEmail: string;
  contactPhone?: string;
  status: 'PENDING' | 'APPROVED' | 'REJECTED';
  rejectionReason?: string;
  reviewedByUserId?: number;
  reviewedAt?: string;
  createdAt: string;
  message?: string;
}

export interface ApplicationStatusResponse {
  applicationNumber: string;
  applicantType: string;
  organizationName: string;
  contactEmail: string;
  status: 'PENDING' | 'APPROVED' | 'REJECTED';
  rejectionReason?: string;
  submittedAt: string;
  reviewedAt?: string;
}

export async function registerTrainee(payload: RegisterTraineePayload): Promise<AuthResponse> {
  return apiPost<RegisterTraineePayload, AuthResponse>('/api/v1/auth/register/trainee', payload);
}

export async function registerTrainingProvider(
  payload: RegisterTrainingProviderPayload
): Promise<OnboardingApplicationResponse> {
  return apiPost<RegisterTrainingProviderPayload, OnboardingApplicationResponse>(
    '/api/v1/auth/register/training-provider',
    payload
  );
}

export async function registerEmployer(
  payload: RegisterEmployerPayload
): Promise<OnboardingApplicationResponse> {
  return apiPost<RegisterEmployerPayload, OnboardingApplicationResponse>(
    '/api/v1/auth/register/employer',
    payload
  );
}

export async function checkApplicationStatus(
  applicationNumber: string
): Promise<ApplicationStatusResponse> {
  return apiGet<ApplicationStatusResponse>(`/api/v1/auth/register/status/${encodeURIComponent(applicationNumber)}`);
}

export async function getRegistrationReferenceData(): Promise<RegistrationReferenceData> {
  return apiGet<RegistrationReferenceData>('/api/v1/auth/register/reference-data');
}
