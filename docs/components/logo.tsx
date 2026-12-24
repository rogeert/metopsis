const TOP_ARC = 'M30 100 Q100 20 170 100';
const BOTTOM_ARC = 'M30 100 Q100 180 170 100';

/** The same drawing as `app/icon.svg`, without the empty space around it. */
export function Logo({ width }: { width: number }) {
  return (
    <svg width={width} height={width * 0.625} viewBox="20 50 160 100" fill="none" strokeLinecap="round" aria-hidden="true">
      <path d={TOP_ARC} stroke="#4ADE80" strokeWidth="16" />
      <path d={BOTTOM_ARC} stroke="#10B981" strokeWidth="16" />
      <path d="M100 100 C60 60, 60 140, 100 100 Z" fill="#4ADE80" />
      <path d="M100 100 C140 60, 140 140, 100 100 Z" fill="#10B981" />
      <path d="M100 100 C80 80, 80 120, 100 100 C120 80, 120 120, 100 100 Z" fill="#059669" />
      <path d={TOP_ARC} stroke="#1E293B" strokeWidth="5" />
      <path d={BOTTOM_ARC} stroke="#1E293B" strokeWidth="5" />
    </svg>
  );
}
