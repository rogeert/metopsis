// Custom component: shadcn has no code editor. CodeMirror 6 with YAML, plus completion, hover
// and lint from the job-file JSON Schema the server serves. It has no CodeMirror theme of its
// own: every colour comes from the shadcn tokens (index.css, "CodeMirror"), so it follows the
// light and dark themes like the rest of the UI.
import { useEffect, useMemo, useState } from "react";
import CodeMirror, { ExternalChange } from "@uiw/react-codemirror";
import { autocompletion, closeBrackets, closeBracketsKeymap, completionKeymap } from "@codemirror/autocomplete";
import { defaultKeymap, history, historyKeymap, indentWithTab } from "@codemirror/commands";
import { yaml } from "@codemirror/lang-yaml";
import {
  bracketMatching,
  codeFolding,
  ensureSyntaxTree,
  foldEffect,
  foldGutter,
  foldKeymap,
  foldable,
  HighlightStyle,
  indentOnInput,
  indentUnit,
  syntaxHighlighting,
  unfoldAll,
} from "@codemirror/language";
import { lintGutter } from "@codemirror/lint";
import { highlightSelectionMatches, searchKeymap } from "@codemirror/search";
import { EditorSelection } from "@codemirror/state";
import {
  drawSelection,
  EditorView,
  highlightActiveLine,
  highlightActiveLineGutter,
  keymap,
  lineNumbers,
  placeholder,
} from "@codemirror/view";
import { tags as t } from "@lezer/highlight";
import { yamlSchema } from "codemirror-json-schema/yaml";
import { minimalChange } from "@/lib/minimalChange";

/** Token classes, coloured in index.css: keys, strings, numbers, booleans, comments, punctuation. */
const highlight = syntaxHighlighting(
  HighlightStyle.define([
    { tag: [t.propertyName, t.definition(t.propertyName)], class: "tok-key" },
    { tag: [t.string, t.special(t.string)], class: "tok-str" },
    { tag: [t.number], class: "tok-num" },
    { tag: [t.bool, t.null, t.atom, t.keyword], class: "tok-bool" },
    { tag: [t.comment, t.lineComment], class: "tok-comment" },
    { tag: [t.punctuation, t.separator, t.brace, t.squareBracket, t.operator], class: "tok-punct" },
  ]),
);

const foldMarkers = foldGutter({
  markerDOM: (open) => {
    const el = document.createElement("span");
    el.className = "cm-fold-marker";
    el.textContent = open ? "▾" : "▸";
    el.title = open ? "Fold this block" : "Unfold";
    return el;
  },
});

/**
 * Folds every block that starts at a depth: level 1 folds the top-level keys (defaults, jobs),
 * level 2 what is directly inside them (each job), and so on. List items count one level deeper
 * than their list, which is how the job file indents them.
 */
export function foldToLevel(view: EditorView, level: number): void {
  unfoldAll(view);
  const { state } = view;
  // the parser reads a long file lazily; blocks further down are found only once it is all read
  ensureSyntaxTree(state, state.doc.length, 500);
  const want = (level - 1) * 2;
  const effects = [];
  for (let i = 1; i <= state.doc.lines; i++) {
    const line = state.doc.line(i);
    const trimmed = line.text.trim();
    const indent = /^ */.exec(line.text)![0].length;
    if (indent !== want || !trimmed || trimmed.startsWith("#")) continue;
    const range = foldable(state, line.from, line.to);
    if (range) effects.push(foldEffect.of(range));
  }
  if (effects.length) view.dispatch({ effects });
}

export { unfoldAll };

export function YamlEditor({
  value,
  onChange,
  schema,
  reveal,
  onRevealed,
  onView,
  className,
}: {
  value: string;
  onChange(value: string): void;
  /** null until loaded: plain YAML highlighting meanwhile. */
  schema: object | null;
  /** Selects and scrolls to a range of the text, each time `at` changes. */
  reveal?: { from: number; to: number; at: number } | null;
  /** Called once the editor has moved to `reveal`. */
  onRevealed?: () => void;
  /** The editor, once created: for folding from a toolbar. */
  onView?: (view: EditorView) => void;
  className?: string;
}) {
  // CodeMirror gets its first text only; later changes from the forms are applied as the smallest edit
  const [initial] = useState(value);
  const [view, setView] = useState<EditorView | null>(null);

  useEffect(() => {
    if (!view) return;
    const change = minimalChange(view.state.doc.toString(), value);
    if (change) view.dispatch({ changes: change, annotations: [ExternalChange.of(true)] });
  }, [value, view]);

  useEffect(() => {
    if (!reveal || !view) return;
    const length = view.state.doc.length;
    const from = Math.min(reveal.from, length);
    const to = Math.min(Math.max(reveal.to, from), length);
    view.dispatch({ selection: EditorSelection.single(from, to), effects: EditorView.scrollIntoView(from, { y: "center" }) });
    view.focus();
    // consumed: an editor mounted later (switching views) must not jump to an old range
    onRevealed?.();
  }, [reveal, view]);

  const extensions = useMemo(
    () => [
      lineNumbers(),
      foldMarkers,
      codeFolding({ placeholderText: "…" }),
      highlightActiveLineGutter(),
      history(),
      drawSelection(),
      indentOnInput(),
      bracketMatching(),
      closeBrackets(),
      highlightActiveLine(),
      highlightSelectionMatches(),
      indentUnit.of("  "),
      EditorView.lineWrapping,
      ...(schema ? [yamlSchema(schema as Parameters<typeof yamlSchema>[0])] : [yaml()]),
      highlight,
      lintGutter(),
      autocompletion({ activateOnTyping: true, icons: false, maxRenderedOptions: 80 }),
      keymap.of([
        ...closeBracketsKeymap,
        ...defaultKeymap,
        ...searchKeymap,
        ...historyKeymap,
        ...completionKeymap,
        ...foldKeymap,
        indentWithTab,
      ]),
      placeholder("# Start with version: 1 and jobs: (Ctrl+Space lists the keys), or pick a template from New."),
    ],
    [schema],
  );

  return (
    <CodeMirror
      value={initial}
      onCreateEditor={(v) => {
        setView(v);
        onView?.(v);
      }}
      onChange={onChange}
      extensions={extensions}
      theme="none"
      basicSetup={false}
      height="100%"
      aria-label="Job file YAML"
      className={className ?? "h-full overflow-hidden rounded-md border shadow-xs focus-within:ring-[3px] focus-within:ring-ring/50"}
    />
  );
}
