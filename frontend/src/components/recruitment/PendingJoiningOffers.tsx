import { Link } from 'react-router-dom';
import type { Application } from '@/api/recruitmentApi';
import { careerDate } from '@/components/career/CareerInsights';
import { formatPay } from '@/pages/employer/EmployerUi';

export function PendingJoiningOffers({ offers }: { offers: Application[] }) {
  if (!offers.length) return null;

  return <div className="space-y-2">
    <ul aria-label="Accepted offers awaiting joining" className="space-y-2">
      {offers.map(app => app.offer && <li key={app.id} className="space-y-2 rounded-lg border border-blue-200 bg-blue-50 p-3 text-sm">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <p className="font-semibold text-navy">{app.vacancy}</p>
          <span className="badge-info">Offer accepted · Joining pending</span>
        </div>
        <p>{app.employer}</p>
        <dl className="flex flex-wrap gap-x-6 gap-y-2">
          <div><dt className="text-slate-600">Expected joining</dt>
            <dd className="font-medium">{careerDate(app.offer.expectedJoining)}</dd></div>
          <div><dt className="text-slate-600">Offered pay</dt>
            <dd className="font-medium">{formatPay(app.offer.pay)} · {app.offer.payFrequency}</dd></div>
        </dl>
      </li>)}
    </ul>
    <Link to="/trainee/jobs?view=applications" className="text-sm font-semibold text-navy underline">View offer details</Link>
  </div>;
}
