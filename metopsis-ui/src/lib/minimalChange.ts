/**
 * The smallest change that turns `current` into `next`: the common start and end are kept. The
 * YAML editor applies form edits this way, so its folds and cursor stay where they were.
 */
export function minimalChange(current: string, next: string): { from: number; to: number; insert: string } | null {
  if (current === next) return null;
  let from = 0;
  while (from < current.length && from < next.length && current[from] === next[from]) from++;
  let end = 0;
  while (
    end < current.length - from &&
    end < next.length - from &&
    current[current.length - 1 - end] === next[next.length - 1 - end]
  )
    end++;
  return { from, to: current.length - end, insert: next.slice(from, next.length - end) };
}
