import { apiGet } from './client';
import type { components } from './generated/api.types';
import type { MisFilters } from './misApi';
import { apiBaseUrl } from '@/lib/apiEnvironment';

export type Schema = components['schemas'];
const dashboards = '/api/v1/dashboards';
const specialized = `${dashboards}/specialized`;
const exportsApi = '/api/v1/analytics/export';
export type Bucket = { label: string; count: number };
export type WageDistributions = {
  currentWages: Bucket[]; beforeTraining: Bucket[]; afterTraining: Bucket[]; pairedChange: Bucket[];
  pairedWages: { trainees: number; medianBeforePay?: number; medianAfterPay?: number; medianChangePct?: number };
};
export type ExitArea = { key: string; name: string; exits: number };
export type ExitAreas = { sectors: ExitArea[]; districts: ExitArea[] };
export type DropoutSignal = {
  key: string; district: string; provider: string;
  attendanceDips: number; assessmentLags: number; candidatesWithSignal: number; candidatesMonitored: number;
};
export type IncidentDay = { day: string; errors: number; critical: number };
export type OperationsScope = Pick<MisFilters, 'stateId' | 'districtId'>;
export type ExportColumn = { key: string; label: string };
export type Report = 'specialized-outcomes' | 'specialized-outreach' | 'specialized-cohorts' | 'specialized-operations'
  | 'candidates' | 'dsdp' | 'qpr' | 'provider-scorecard';
export type ExportFormat = 'csv' | 'json';

export const getSpecializedOutcomes = (filters: MisFilters, signal?: AbortSignal) =>
  apiGet<Schema['SpecializedOutcomes']>(`${specialized}/outcomes`, { params: filters, signal });

export const getSpecializedOutreach = (filters: MisFilters, signal?: AbortSignal) =>
  apiGet<Schema['SpecializedOutreach']>(`${specialized}/outreach`, { params: filters, signal });

export const getSpecializedCohort = (filters: MisFilters, signal?: AbortSignal) =>
  apiGet<{ wages: WageDistributions; exits: ExitAreas; signals: DropoutSignal[] }>(
    `${specialized}/cohorts`, { params: filters, signal });

export const getMisOperations = (filters: OperationsScope, days: number, signal?: AbortSignal) =>
  apiGet<{
    scorecard: Schema['OperationalDataQualityScorecardResponse'];
    health: Schema['OperationalSystemHealthResponse'];
    incidents: IncidentDay[];
  }>(`${specialized}/operations`, { params: { ...filters, days }, signal });

export const getCleanlinessScore = (signal?: AbortSignal) =>
  apiGet<Schema['OperationalDataQualityScorecardResponse']>('/api/v1/operational/data-quality-scorecard', { signal });

export const getCandidateExportColumns = (signal?: AbortSignal) =>
  apiGet<ExportColumn[]>(`${exportsApi}/candidates/columns`, { signal });

export function makeExportUrl(report: Report, format: ExportFormat, filters: MisFilters, columns: string[], quarter: string,
  operationsDays = 30) {
  const params = new URLSearchParams();
  const reportFilters = report === 'specialized-operations' ? { stateId: filters.stateId, districtId: filters.districtId } : filters;
  for (const [name, value] of Object.entries(reportFilters)) {
    if (value != null) params.set(name, String(value));
  }
  if (report === 'specialized-operations') params.set('days', String(operationsDays));
  if (report === 'qpr') params.set('quarter', quarter);
  if (report === 'candidates') params.set('columns', columns.join(','));
  const base = apiBaseUrl().replace(/\/$/, '');
  return `${base}${exportsApi}/${report}/${format}?${params}`;
}
