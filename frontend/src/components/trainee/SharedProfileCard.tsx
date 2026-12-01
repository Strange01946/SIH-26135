import { useEffect, useRef } from 'react';
import qrcode from 'qrcode-generator';
import type { ProfileShareCard } from '@/api/profileShareApi';
import { DocumentVerifiedTick } from './DocumentVerifiedTick';

const skillColours = ['bg-[#e4f4eb] text-[#15483b]', 'bg-[#efe6ff] text-[#49306c]', 'bg-[#ffeadc] text-[#633d29]'];
const numberFormat = new Intl.NumberFormat('en-IN');
const formatDate = new Intl.DateTimeFormat('en-IN', { dateStyle: 'medium', timeZone: 'UTC' });

function ProfileShareQr({ url }: { url: string }) {
  const canvas = useRef<HTMLCanvasElement>(null);
  useEffect(() => {
    const element = canvas.current;
    const context = element?.getContext('2d');
    if (!element || !context) return;
    const code = qrcode(0, 'M');
    code.addData(url);
    code.make();
    const modules = code.getModuleCount();
    const scale = 4;
    const quietZone = 4;
    const size = (modules + 2 * quietZone) * scale;
    element.width = size;
    element.height = size;
    context.fillStyle = '#fff';
    context.fillRect(0, 0, size, size);
    context.fillStyle = '#000';
    for (let row = 0; row < modules; row += 1) {
      for (let column = 0; column < modules; column += 1) {
        if (code.isDark(row, column)) context.fillRect((column + quietZone) * scale, (row + quietZone) * scale, scale, scale);
      }
    }
  }, [url]);
  return (
    <figure className="shrink-0 space-y-1.5 text-center">
      <canvas ref={canvas} role="img" aria-label="QR code for this shared profile"
        className="block size-28 rounded-sm bg-white [image-rendering:pixelated] @min-[32rem]:size-[8.5rem]" />
      <figcaption className="text-xs font-semibold text-[#e8f5ef]">Scan to open</figcaption>
    </figure>
  );
}

export function SharedProfileCard({ card, shareUrl }: { card: ProfileShareCard; shareUrl?: string }) {
  const initials = card.name.trim().split(/\s+/).slice(0, 2).map(word => Array.from(word)[0] ?? '').join('');

  return (
    <article aria-label="Trainee career card"
      className="@container overflow-hidden rounded-2xl border border-[#e0d9e9] bg-[#fffcf5] text-[#25203a] shadow-[0_18px_45px_#281e411a]">
      <div className="grid @min-[32rem]:grid-cols-[minmax(11.5rem,1fr)_minmax(0,2.4fr)]">
        <header className="relative isolate flex flex-wrap items-start justify-between gap-4 overflow-hidden bg-linear-to-br from-[#262042] via-[#34264c] to-[#164849] p-4 text-white @min-[32rem]:min-h-80 @min-[32rem]:flex-col @min-[32rem]:flex-nowrap @min-[32rem]:p-6">
          <div aria-hidden="true" className="pointer-events-none absolute -right-10 -top-14 -z-10 h-48 w-48 rounded-full border-28 border-[#c0a4dd]/20" />
          <div aria-hidden="true" className="pointer-events-none absolute -bottom-20 right-12 -z-10 h-44 w-44 rounded-full bg-[#64b3a6]/20" />
          <div className="min-w-0 flex-1 basis-30 space-y-3 @min-[32rem]:w-full @min-[32rem]:flex-none">
            <span aria-hidden="true" className="grid size-12 shrink-0 place-items-center rounded-xl bg-[#e9daff] text-lg font-bold text-[#34264c]">
              {initials.toLocaleUpperCase('en-IN')}
            </span>
            <div>
              <h2 className="wrap-anywhere text-2xl font-semibold leading-tight sm:text-3xl">{card.name}<DocumentVerifiedTick verified={card.documentsVerified} /></h2>
              {card.role && <p className="mt-1 wrap-anywhere text-sm text-[#f1e8fc]">
                <span className="font-semibold">{card.roleKind === 'CURRENT' ? 'Current role' : 'Seeking'}</span>
                {' · '}{card.role}
              </p>}
              {card.location && <p className="mt-2 wrap-anywhere text-sm text-[#d2f2e8]">{card.location}</p>}
            </div>
            {card.openToWork && <span className="inline-block rounded-full bg-[#d7f7e7] px-3 py-1.5 text-xs font-bold text-[#174d3d]">Open to work</span>}
          </div>
          {shareUrl && <div className="@min-[32rem]:self-start"><ProfileShareQr url={shareUrl} /></div>}
        </header>
        <div className="min-w-0 space-y-4 p-4 @min-[32rem]:p-6">
          <dl className="grid grid-cols-2 gap-3">
            <div className="flex flex-col-reverse gap-1 rounded-xl bg-[#e2f2eb] p-3 sm:p-4">
              <dt className="text-xs font-semibold text-[#225a4c] sm:text-sm">Trainings completed</dt>
              <dd className="text-2xl font-bold tabular-nums text-[#15483b]">{numberFormat.format(card.completedTraining)}</dd>
            </div>
            <div className="flex flex-col-reverse gap-1 rounded-xl bg-[#f9e5b9] p-3 sm:p-4">
              <dt className="text-xs font-semibold text-[#6a4a1b] sm:text-sm">Certificates earned</dt>
              <dd className="text-2xl font-bold tabular-nums text-[#553a17]">{numberFormat.format(card.certificatesEarned)}</dd>
            </div>
          </dl>
          {card.skills.length > 0 && <section aria-label="Highlighted skills" className="space-y-2">
            <h3 className="text-sm font-bold text-[#33274a]">Highlighted skills</h3>
            <ul className="flex flex-wrap gap-2">
              {card.skills.map((skill, index) => <li key={index}
                className={`max-w-full rounded-lg px-3 py-2 text-sm ${skillColours[index]}`}>
                <p className="wrap-anywhere font-semibold">{skill.name}</p>
                <p className="text-xs">{[skill.level, skill.assessed ? 'Assessed' : 'Self-reported'].filter(Boolean).join(' · ')}</p>
              </li>)}
            </ul>
          </section>}
          {card.recentTraining.length > 0 && <section aria-label="Recent completed training" className="space-y-2">
            <h3 className="text-sm font-bold text-[#33274a]">Recent completed training</h3>
            <ul className="space-y-1 border-l-2 border-[#89b5a5] pl-3 text-sm">
              {card.recentTraining.map((title, index) => <li key={index} className="wrap-anywhere">{title}</li>)}
            </ul>
          </section>}
          {card.certificate && <details className="rounded-xl border border-[#dccce7] bg-[#f4ecfa] p-3">
            <summary className="cursor-pointer rounded text-sm font-bold text-[#49306c] focus-visible:outline-2">
              View shared certificate
            </summary>
            <div className="mt-2 space-y-1 wrap-anywhere text-sm">
              <p className="font-semibold">{card.certificate.title}</p>
              {card.certificate.issuer && <p>{card.certificate.issuer}</p>}
              <p>Issued <time dateTime={card.certificate.issuedOn}>{formatDate.format(new Date(card.certificate.issuedOn))}</time></p>
            </div>
          </details>}
        </div>
      </div>
    </article>
  );
}
