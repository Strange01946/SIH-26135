import { apiClient, apiGet, apiPut } from './client';
import type { ApiResponse } from './types';
import { apiBaseUrl } from '@/lib/apiEnvironment';

export type ProfileShareSkill = { name: string; level?: string | null; assessed: boolean };
export type ProfileShareCertificate = { title: string; issuer?: string | null; issuedOn: string };
export type ProfileShareCard = {
  name: string;
  documentsVerified?: boolean;
  role?: string | null;
  roleKind?: 'CURRENT' | 'SEEKING' | null;
  location?: string | null;
  openToWork: boolean;
  completedTraining: number;
  recentTraining: string[];
  certificatesEarned: number;
  skills: ProfileShareSkill[];
  certificate?: ProfileShareCertificate | null;
};
export type ProfileSharePreferences = {
  skillKeys: string[];
  location: 'HIDDEN' | 'STATE' | 'DISTRICT';
  openToWork: boolean;
  certificateId?: number | null;
};
type Publication = { token: string; preferences: ProfileSharePreferences };

export type ProfileShareEditor = {
  card: ProfileShareCard;
  district?: string | null;
  state?: string | null;
  skillOptions: { key: string; skill: ProfileShareSkill }[];
  certificateOptions: { id: number; certificate: ProfileShareCertificate }[];
  canPublish: boolean;
  publication?: Publication | null;
};

export const sharedProfilePath = '/share/profile';
const ownShare = '/api/v1/trainees/me/profile-share';

export const getProfileShare = (signal?: AbortSignal) => apiGet<ProfileShareEditor>(ownShare, { signal });
export const publishProfileShare = (preferences: ProfileSharePreferences) =>
  apiPut<ProfileSharePreferences, Publication>(ownShare, preferences);
export const revokeProfileShare = () => apiClient.delete(ownShare);

export function profileShareUrl(token: string) {
  const url = new URL(sharedProfilePath, window.location.origin);
  url.hash = token;
  return url.toString();
}

export async function resolveProfileShare(token: string, signal?: AbortSignal): Promise<ProfileShareCard | null> {
  // Visitors and signed-in recipients both use the public link without sending session credentials.
  const url = apiBaseUrl().replace(/\/$/, '') + '/api/v1/public/trainee-profile/resolve';
  const response = await fetch(url, {
    method: 'POST', credentials: 'omit', cache: 'no-store', referrerPolicy: 'no-referrer', signal,
    headers: { 'Content-Type': 'application/json', Accept: 'application/json' },
    body: JSON.stringify({ token }),
  });
  if (response.status === 404) return null;
  if (!response.ok) throw new Error('Could not load the shared profile.');
  const result: ApiResponse<ProfileShareCard> = await response.json();
  if (!result.success || !result.data) throw new Error('Could not load the shared profile.');
  return result.data;
}
