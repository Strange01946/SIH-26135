import { useMutation } from '@tanstack/react-query';
import type { RoundResult, Vacancy } from '@/api/recruitmentApi';
import { EmployerFormError, formatPay, showStatus } from '@/pages/employer/EmployerUi';

export function VacancyDetails({ job }: { job: Vacancy }) {
  return <div className="space-y-3">
    <p className="text-sm text-slate-700">{job.employer} · {job.district}, {job.state} · {job.engagement}</p>
    <dl className="grid gap-3 text-sm sm:grid-cols-2">
      <div><dt>Pay range · {job.payFrequency}</dt>
        <dd className="font-semibold">{formatPay(job.minPay, job.currency)} – {formatPay(job.maxPay, job.currency)}</dd></div>
      <div><dt>Openings advertised</dt><dd className="font-semibold">{job.openings}</dd></div>
      <div><dt>Required education</dt><dd className="font-semibold">{job.degreeName || job.qualification}</dd></div>
      {job.closesOn && <div><dt>Apply by</dt><dd className="font-semibold">{job.closesOn}</dd></div>}
    </dl>
    <p className="whitespace-pre-wrap text-sm text-slate-800">{job.description}</p>
    {job.skills.length > 0 && <ul aria-label="Required skills" className="flex flex-wrap gap-2">
      {job.skills.map(skill => <li key={`${skill.custom ? 'custom' : 'catalog'}-${skill.id}`} className="badge-info">{skill.name} · {skill.level}</li>)}
    </ul>}
    <h3 className="font-semibold text-navy">Selection rounds</h3>
    <ol className="space-y-2">
      {job.rounds.map(round => <li key={round.number} className="rounded-lg border border-slate-200 p-3 text-sm">
        <span className="font-semibold">{round.number}. {round.name}</span>
        <p className="whitespace-pre-wrap text-slate-700">{round.description}</p>
      </li>)}
    </ol>
  </div>;
}

export function RoundHistory({ results }: { results: RoundResult[] }) {
  if (!results.length) return null;
  return <ol aria-label="Round outcomes" className="space-y-2 border-l-2 border-slate-200 pl-3 text-sm">
    {results.map(result => <li key={result.round}>
      <p className="font-medium">{result.round}. {result.name} · {showStatus(result.outcome)}</p>
      {result.message && <p className="whitespace-pre-wrap text-slate-700">{result.message}</p>}
    </li>)}
  </ol>;
}

export function DownloadRecruitmentPdf({ fetchPdf, filename, label }: {
  fetchPdf: () => Promise<Blob>; filename: string; label: string;
}) {
  const download = useMutation({
    mutationFn: fetchPdf,
    onSuccess: blob => {
      const url = URL.createObjectURL(blob);
      const anchor = document.createElement('a');
      anchor.href = url;
      anchor.download = filename;
      anchor.click();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    },
  });
  return <div>
    <button type="button" className="btn-outline" onClick={() => download.mutate()} disabled={download.isPending}>
      {download.isPending ? 'Downloading…' : label}
    </button>
    {download.isError && <EmployerFormError error={download.error} />}
  </div>;
}
