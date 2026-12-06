import { type Document, isMap, isScalar, isSeq, type Node, type Pair, parseDocument, Scalar, YAMLMap, YAMLSeq } from "yaml";

/**
 * Edits of YAML text that keep everything the edit does not touch: comments, key order, quoting
 * and flow or block style. The forms change one value at a time through these functions; the text
 * stays the source of truth (the same approach as Config Studio).
 */

export type PathSeg = string | number;
export type Path = readonly PathSeg[];

const STRINGIFY = { lineWidth: 0, flowCollectionPadding: false, indent: 2 } as const;

export class YamlSyntaxError extends Error {}

export function parse(text: string): Document.Parsed {
  return parseDocument(text, { prettyErrors: true, uniqueKeys: false });
}

const same = (key: unknown, seg: PathSeg): boolean => {
  const k = isScalar(key) ? key.value : key;
  return k === seg || String(k) === String(seg);
};

function findPair(map: YAMLMap, seg: PathSeg): Pair | undefined {
  return map.items.find((p) => same(p.key, seg)) as Pair | undefined;
}

/** @return the node at a path, or undefined */
export function nodeAt(doc: Document, path: Path): Node | undefined {
  let node: unknown = doc.contents;
  for (const seg of path) {
    if (isMap(node)) node = findPair(node, seg)?.value;
    else if (isSeq(node) && typeof seg === "number") node = node.items[seg];
    else return undefined;
  }
  return (node ?? undefined) as Node | undefined;
}

/**
 * @return the text range of the entry at a path (its key and value in a map), or of the nearest
 *     parent that exists: where the editor jumps to show a problem
 */
export function rangeAt(doc: Document, path: Path): [number, number] | undefined {
  for (let n = path.length; n >= 0; n--) {
    const sub = path.slice(0, n);
    const node = nodeAt(doc, sub);
    if (!node?.range) continue;
    const parent = n > 0 ? nodeAt(doc, sub.slice(0, -1)) : undefined;
    const key = isMap(parent) ? (findPair(parent, sub[n - 1])?.key as Node | undefined) : undefined;
    return [key?.range?.[0] ?? node.range[0], node.range[1]];
  }
  return undefined;
}

/** Text that YAML would read as something else (a number, a comment, a mapping) is quoted. */
const NEEDS_QUOTES = /^[^\p{L}\p{N}_~/.$-]|^$|[:#]\s|\s$|^(true|false|null|yes|no|on|off|~)$/iu;

function quoteStrings(node: unknown): void {
  if (isScalar(node)) {
    if (typeof node.value === "string" && NEEDS_QUOTES.test(node.value)) node.type = "QUOTE_DOUBLE";
  } else if (isMap(node)) {
    node.items.forEach((p) => quoteStrings(p.value));
  } else if (isSeq(node)) {
    node.items.forEach(quoteStrings);
  }
}

export interface EditOptions {
  /** Write a new list or map inline: `[ita, eng]`. */
  flow?: boolean;
}

function makeNode(doc: Document, value: unknown, opts: EditOptions): Node {
  const node = doc.createNode(value) as Node;
  if (opts.flow && (isMap(node) || isSeq(node))) node.flow = true;
  quoteStrings(node);
  return node;
}

/** Sets the value at a path, creating the maps (or, before a number, the lists) on the way. */
export function setIn(doc: Document, path: Path, value: unknown, opts: EditOptions = {}): void {
  if (path.length === 0) {
    doc.contents = makeNode(doc, value, opts) as never;
    return;
  }
  if (!isMap(doc.contents) && !isSeq(doc.contents)) doc.contents = new YAMLMap() as never;
  let node: unknown = doc.contents;
  for (let i = 0; i < path.length; i++) {
    const seg = path[i];
    const last = i === path.length - 1;
    const container = () => (typeof path[i + 1] === "number" ? new YAMLSeq() : new YAMLMap());
    if (isSeq(node) && typeof seg === "number") {
      if (seg > node.items.length) {
        throw new YamlSyntaxError(`Cannot set ${path.join(".")}: the list has ${node.items.length} items`);
      }
      if (last) {
        node.items[seg] = makeNode(doc, value, opts);
        return;
      }
      if (!isMap(node.items[seg]) && !isSeq(node.items[seg])) node.items[seg] = container();
      node = node.items[seg];
      continue;
    }
    if (!isMap(node)) {
      throw new YamlSyntaxError(`Cannot set ${path.join(".")}: ${path.slice(0, i).join(".") || "the file"} is not a map`);
    }
    // an empty {} would keep what goes into it inline
    if (node.flow && node.items.length === 0) node.flow = false;
    const pair = findPair(node, seg);
    if (last) {
      if (pair && isScalar(pair.value) && (value === null || typeof value !== "object")) {
        // a scalar replaced by a scalar keeps its comment
        const scalar = pair.value as Scalar;
        scalar.value = value;
        scalar.type = typeof value === "string" && NEEDS_QUOTES.test(value) ? "QUOTE_DOUBLE" : undefined;
        // the old number's formatting (1.50, 0x1F) must not shape the new value
        delete scalar.format;
        delete scalar.minFractionDigits;
      } else if (pair) {
        pair.value = makeNode(doc, value, opts);
      } else {
        node.items.push(doc.createPair(new Scalar(seg), makeNode(doc, value, opts)) as Pair);
      }
      return;
    }
    if (!pair) {
      const child = container();
      if (node.flow) child.flow = true;
      node.items.push(doc.createPair(new Scalar(seg), child) as Pair);
      node = child;
    } else {
      if (!isMap(pair.value) && !isSeq(pair.value)) pair.value = container();
      node = pair.value;
    }
  }
}

/**
 * Removes the value at a path. A map left empty goes too when it is the value of a key (up to the
 * top level); an item of a list stays, even empty, so list indexes never shift under the caller.
 */
export function deleteIn(doc: Document, path: Path): void {
  if (path.length === 0) return;
  const parent = nodeAt(doc, path.slice(0, -1));
  const seg = path[path.length - 1];
  if (isMap(parent)) {
    const i = parent.items.findIndex((p) => same(p.key, seg));
    if (i >= 0) parent.items.splice(i, 1);
    if (parent.items.length === 0 && path.length > 1 && typeof path[path.length - 2] === "string") deleteIn(doc, path.slice(0, -1));
  } else if (isSeq(parent) && typeof seg === "number") {
    parent.items.splice(seg, 1);
  }
}

/**
 * Renames a key of the map at a path in place: its value, comments and position stay.
 *
 * @return false if the key is missing or the new name is taken
 */
export function renameKey(doc: Document, path: Path, from: string, to: string): boolean {
  const map = nodeAt(doc, path);
  if (!isMap(map) || findPair(map, to)) return false;
  const pair = findPair(map, from);
  if (!pair) return false;
  if (isScalar(pair.key)) {
    pair.key.value = to;
    pair.key.type = NEEDS_QUOTES.test(to) ? "QUOTE_DOUBLE" : undefined;
  } else {
    pair.key = new Scalar(to);
  }
  return true;
}

/** Moves an item of the list at a path. */
export function moveItem(doc: Document, path: Path, from: number, to: number): void {
  const node = nodeAt(doc, path);
  if (!isSeq(node)) return;
  if (from < 0 || from >= node.items.length || to < 0 || to >= node.items.length) return;
  const [item] = node.items.splice(from, 1);
  node.items.splice(to, 0, item);
}

/** Appends a value to the list at a path, creating the list when it is missing. */
export function appendIn(doc: Document, path: Path, value: unknown): number {
  const node = nodeAt(doc, path);
  if (isSeq(node)) {
    // `jobs: []` grows into an indented list: a map inside [ ] would be written inline
    if (node.flow && typeof value === "object" && value !== null) node.flow = false;
    node.items.push(makeNode(doc, value, {}));
    return node.items.length - 1;
  }
  setIn(doc, path, [value]);
  return 0;
}

export function stringify(doc: Document): string {
  const text = doc.toString(STRINGIFY);
  return text === "{}\n" || text === "null\n" ? "" : text;
}

/**
 * Applies an edit to YAML text.
 *
 * @throws YamlSyntaxError if the text is not valid YAML: the forms cannot change what they cannot read
 */
export function edit(text: string, change: (doc: Document) => void): string {
  const doc = parse(text);
  if (doc.errors.length) {
    throw new YamlSyntaxError("Fix the YAML first: " + doc.errors[0].message.split("\n")[0]);
  }
  change(doc);
  return stringify(doc);
}
