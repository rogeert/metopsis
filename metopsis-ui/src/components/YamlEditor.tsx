// Custom component: shadcn has no code editor. CodeMirror 6 with YAML, plus completion, hover
// and lint from the job-file JSON Schema the server serves; framed like a shadcn Textarea.
import { useMemo } from "react";
import CodeMirror from "@uiw/react-codemirror";
import { yaml } from "@codemirror/lang-yaml";
import { lintGutter } from "@codemirror/lint";
import { EditorView } from "@codemirror/view";
import { yamlSchema } from "codemirror-json-schema/yaml";
import { useTheme } from "@/lib/theme";

const frame = EditorView.theme({
  "&": { fontSize: "13px", height: "100%", backgroundColor: "transparent" },
  ".cm-gutters": { backgroundColor: "transparent", borderRight: "1px solid var(--border)" },
  ".cm-scroller": { fontFamily: "ui-monospace, SFMono-Regular, Menlo, Consolas, monospace" },
});

function isDark(theme: string): boolean {
  return theme === "dark" || (theme === "system" && window.matchMedia?.("(prefers-color-scheme: dark)").matches);
}

export function YamlEditor({
  value,
  onChange,
  schema,
}: {
  value: string;
  onChange(value: string): void;
  /** null until loaded: plain YAML highlighting meanwhile. */
  schema: object | null;
}) {
  const theme = useTheme((s) => s.theme);
  const extensions = useMemo(
    () => [frame, lintGutter(), ...(schema ? [yamlSchema(schema as Parameters<typeof yamlSchema>[0])] : [yaml()])],
    [schema],
  );
  return (
    <CodeMirror
      value={value}
      onChange={onChange}
      extensions={extensions}
      theme={isDark(theme) ? "dark" : "light"}
      height="100%"
      className="h-full overflow-hidden rounded-md border shadow-xs focus-within:ring-[3px] focus-within:ring-ring/50"
      basicSetup={{ foldGutter: false, highlightActiveLineGutter: false }}
    />
  );
}
