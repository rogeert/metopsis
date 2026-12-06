// Custom component: shadcn has no code editor. CodeMirror 6 with YAML, plus completion, hover
// and lint from the job-file JSON Schema the server serves; framed like a shadcn Textarea.
import { useEffect, useMemo, useRef } from "react";
import CodeMirror, { type ReactCodeMirrorRef } from "@uiw/react-codemirror";
import { yaml } from "@codemirror/lang-yaml";
import { lintGutter } from "@codemirror/lint";
import { EditorView } from "@codemirror/view";
import { yamlSchema } from "codemirror-json-schema/yaml";
import { useTheme } from "@/lib/theme";

const frame = EditorView.theme({
  "&": { fontSize: "13px", height: "100%", backgroundColor: "transparent" },
  ".cm-gutters": { backgroundColor: "transparent", borderRight: "1px solid var(--border)" },
  ".cm-scroller": { fontFamily: "var(--font-mono)" },
});

function isDark(theme: string): boolean {
  return theme === "dark" || (theme === "system" && window.matchMedia?.("(prefers-color-scheme: dark)").matches);
}

export function YamlEditor({
  value,
  onChange,
  schema,
  reveal,
  onRevealed,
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
  className?: string;
}) {
  const theme = useTheme((s) => s.theme);
  const ref = useRef<ReactCodeMirrorRef>(null);
  useEffect(() => {
    const view = ref.current?.view;
    if (!reveal || !view) return;
    const length = view.state.doc.length;
    const from = Math.min(reveal.from, length);
    const to = Math.min(Math.max(reveal.to, from), length);
    view.dispatch({ selection: { anchor: from, head: to }, effects: EditorView.scrollIntoView(from, { y: "center" }) });
    view.focus();
    // consumed: an editor mounted later (switching views) must not jump to an old range
    onRevealed?.();
  }, [reveal]);
  const extensions = useMemo(
    () => [frame, lintGutter(), ...(schema ? [yamlSchema(schema as Parameters<typeof yamlSchema>[0])] : [yaml()])],
    [schema],
  );
  return (
    <CodeMirror
      ref={ref}
      value={value}
      onChange={onChange}
      extensions={extensions}
      theme={isDark(theme) ? "dark" : "light"}
      height="100%"
      className={className ?? "h-full overflow-hidden rounded-md border shadow-xs focus-within:ring-[3px] focus-within:ring-ring/50"}
      basicSetup={{ foldGutter: false, highlightActiveLineGutter: false }}
    />
  );
}
