import type { WorkHistory } from '@/api/recruitmentApi';

export function RecruitmentHistory({ history }: { history: WorkHistory[] }) {
  return <details className="rounded border border-slate-200 p-3 text-sm">
    <summary className="cursor-pointer font-semibold text-navy">Employment history ({history.length})</summary>
    {history.length > 0 ? <ul className="mt-2 space-y-2">
      {history.map((job, index) => <li key={index} className="border-t border-slate-100 pt-2">
        <p className="font-medium">{[job.role, job.employer].filter(Boolean).join(' · ') || 'Employment record'}</p>
        <p className="text-slate-600">{job.startDate} to {job.endDate ?? 'Present'}{job.location ? ` · ${job.location}` : ''}{job.selfReported ? ' · Self-reported' : ''}</p>
      </li>)}
    </ul> : <p className="mt-2 text-slate-600">No employment periods recorded.</p>}
  </details>;
}
