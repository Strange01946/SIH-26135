export function DocumentVerifiedTick({ verified }: { verified?: boolean }) {
  if (!verified) return null;
  const label = 'Required documents verified';
  return <span className="ml-1 inline-block rounded-full bg-blue-50 px-1.5 align-middle text-sm font-bold text-blue-700"
    role="img" aria-label={label} title={label}>✓</span>;
}
