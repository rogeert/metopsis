/**
 * Layered layout for small DAGs (job batches, packaging plans: tens of nodes), left to right: a
 * node's column is the length of the longest dependency chain leading to it, so every edge points
 * right. No layout library: this is enough, and it is stable as nodes are added.
 */

export interface GraphItem {
  id: string;
  dependsOn: readonly string[];
}

/** The column of each item; dependencies on ids not in `items` are ignored, a cycle does not loop. */
export function layers(items: readonly GraphItem[]): Map<string, number> {
  const byId = new Map(items.map((j) => [j.id, j]));
  const depth = new Map<string, number>();
  const visiting = new Set<string>();
  function visit(id: string): number {
    const known = depth.get(id);
    if (known !== undefined) return known;
    if (visiting.has(id)) return 0; // a cycle cannot be submitted; don't loop if one shows up anyway
    visiting.add(id);
    const deps = (byId.get(id)?.dependsOn ?? []).filter((d) => byId.has(d));
    const d = deps.length === 0 ? 0 : 1 + Math.max(...deps.map(visit));
    visiting.delete(id);
    depth.set(id, d);
    return d;
  }
  items.forEach((j) => visit(j.id));
  return depth;
}

/**
 * Positions in the layers, in the order given within a layer; layers are centred on the largest
 * one so a single node sits beside the middle of a fan-out. Left to right by default; top to
 * bottom (`vertical`) fits a narrow box, where `column` is then the step between layers downwards
 * and `row` the step between the nodes of a layer.
 */
export function layeredPositions(
  items: readonly GraphItem[],
  spacing: { column: number; row: number },
  vertical = false,
): Map<string, { x: number; y: number }> {
  const depth = layers(items);
  const columns = new Map<number, string[]>();
  for (const item of items) {
    const c = depth.get(item.id) ?? 0;
    columns.set(c, [...(columns.get(c) ?? []), item.id]);
  }
  const tallest = Math.max(0, ...[...columns.values()].map((ids) => ids.length));
  const positions = new Map<string, { x: number; y: number }>();
  for (const [c, ids] of columns) {
    const offset = ((tallest - ids.length) * spacing.row) / 2;
    ids.forEach((id, row) => {
      const along = c * spacing.column;
      const across = offset + row * spacing.row;
      positions.set(id, vertical ? { x: across, y: along } : { x: along, y: across });
    });
  }
  return positions;
}

/** Whether adding the edge `from → to` (to waits for from) would close a cycle. */
export function wouldCycle(items: readonly GraphItem[], from: string, to: string): boolean {
  if (from === to) return true;
  const byId = new Map(items.map((j) => [j.id, j]));
  // a cycle exists if `from` already waits, directly or not, for `to`
  const stack = [...(byId.get(from)?.dependsOn ?? [])];
  const seen = new Set<string>();
  while (stack.length) {
    const id = stack.pop()!;
    if (id === to) return true;
    if (seen.has(id)) continue;
    seen.add(id);
    stack.push(...(byId.get(id)?.dependsOn ?? []));
  }
  return false;
}
