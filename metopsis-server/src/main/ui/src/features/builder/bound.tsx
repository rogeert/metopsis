import { Plus, RotateCcw, Trash2 } from "lucide-react";
import { createContext, type ReactNode, use, useId, useState } from "react";
import { Chip, DocLabel, IconButton, type Option, OptionCards, Segmented } from "@/components/form";
import { Button } from "@/components/ui/button";
import { Field, FieldContent, FieldDescription, FieldError } from "@/components/ui/field";
import { Input } from "@/components/ui/input";
import { InputGroup, InputGroupAddon, InputGroupInput, InputGroupText } from "@/components/ui/input-group";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Switch } from "@/components/ui/switch";
import { cn } from "@/lib/utils";
import { getIn, isObject } from "./model/jobFile";
import { deleteIn, type Path, type PathSeg, renameKey, setIn } from "./model/yamlDoc";
import { useBuilder } from "./store";
import { useChecked, useValue } from "./useJobFile";

/**
 * Form fields bound to a key of the job file (compound components). A {@link Scope} sets where
 * the fields below it write; each field names its key relative to it:
 *
 * <pre>
 * &lt;Bound.Scope path={["jobs", 0, "task"]}>
 *   &lt;Bound.Text name="input" label="Input" />
 *   &lt;Bound.Choice name="codec" options={CODECS} />
 * &lt;/Bound.Scope>
 * </pre>
 *
 * Fields read the parsed YAML and write through comment-preserving edits. Clearing a field removes
 * its key, so the file holds only what was set and the server's defaults apply to the rest.
 */

const ScopeContext = createContext<Path>([]);

function Scope({ path, children }: { path: Path; children: ReactNode }) {
  const parent = use(ScopeContext);
  return <ScopeContext value={[...parent, ...path]}>{children}</ScopeContext>;
}

function useScopedPath(name: PathSeg | Path): Path {
  return [...use(ScopeContext), ...(Array.isArray(name) ? name : [name as PathSeg])];
}

/** Writes a value, or removes the key for undefined, empty text and (unless kept) empty lists. */
export function writeAt(path: Path, value: unknown, opts: { flow?: boolean } = {}) {
  useBuilder.getState().edit((doc) => {
    if (value === undefined || value === "" || (Array.isArray(value) && value.length === 0)) deleteIn(doc, path);
    else setIn(doc, path, value, opts);
  });
}

/** The value at a key and a way to write it: for fields that are not one of these. */
export function useBound(name: PathSeg | Path) {
  const path = useScopedPath(name);
  const value = getIn(useValue(), path);
  return { path, value, set: (v: unknown, opts?: { flow?: boolean }) => writeAt(path, v, opts) };
}

/** Whether a path is an ancestor's path or below it, by whole segments (`ladder` is not `ladders`). */
export function isWithin(path: Path, ancestor: Path): boolean {
  return path.length >= ancestor.length && ancestor.every((seg, i) => String(seg) === String(path[i]));
}

/** The first error found at or under a key, shown under its field. */
export function useError(path: Path): string | undefined {
  const { problems } = useChecked();
  return problems.find((p) => p.severity === "error" && p.path.length > 0 && isWithin(p.path, path))?.message;
}

interface Common {
  name: PathSeg | Path;
  label: ReactNode;
  /** What the key means, behind the label's info icon. */
  doc?: ReactNode;
  /** A line under the field. */
  hint?: ReactNode;
  className?: string;
}

function Frame({ id, label, doc, hint, error, className, onReset, children }: Omit<Common, "name"> & { id?: string; error?: string; onReset?(): void; children: ReactNode }) {
  return (
    <Field className={cn("min-w-0 gap-1.5", className)} data-invalid={error ? true : undefined}>
      <div className="flex min-h-5 items-center justify-between gap-2">
        <DocLabel htmlFor={id} doc={doc}>
          {label}
        </DocLabel>
        {onReset && (
          <Button
            type="button"
            variant="ghost"
            size="xs"
            onClick={onReset}
            className="h-5 gap-0.5 px-1 text-xs font-normal text-muted-foreground"
            title="Remove this setting: the default applies"
          >
            <RotateCcw />
            default
          </Button>
        )}
      </div>
      {children}
      {error ? <FieldError className="text-xs">{error}</FieldError> : hint && <FieldDescription className="text-xs">{hint}</FieldDescription>}
    </Field>
  );
}

/**
 * Text, or a whole number. Keeps what is typed while focused: a number is written once it reads as
 * one, and text that is not a number is never written to a number key (the server would refuse it,
 * even a `${variable}`: variables are text).
 */
function Text({
  name,
  label,
  doc,
  hint,
  className,
  placeholder,
  mono,
  integer,
  suffix,
  resettable,
}: Common & { placeholder?: string; mono?: boolean; integer?: boolean; suffix?: string; resettable?: boolean }) {
  const id = useId();
  const { path, value, set } = useBound(name);
  const error = useError(path);
  const shown = value === undefined || value === null ? "" : String(value);
  const [draft, setDraft] = useState<string | null>(null);
  const write = (text: string) => {
    setDraft(text);
    if (!integer) return set(text);
    const t = text.trim();
    if (t === "") set(undefined);
    else if (/^\d+$/.test(t)) set(Number(t));
  };
  return (
    <Frame id={id} label={label} doc={doc} hint={hint} error={error} className={className} onReset={resettable && value !== undefined ? () => set(undefined) : undefined}>
      <InputGroup>
        <InputGroupInput
          id={id}
          value={draft ?? shown}
          placeholder={placeholder}
          inputMode={integer ? "numeric" : undefined}
          spellCheck={false}
          aria-invalid={error ? true : undefined}
          className={cn(mono && "font-mono text-xs")}
          onFocus={() => setDraft(shown)}
          onBlur={() => setDraft(null)}
          onChange={(e) => write(e.target.value)}
        />
        {suffix && (
          <InputGroupAddon align="inline-end">
            <InputGroupText>{suffix}</InputGroupText>
          </InputGroupAddon>
        )}
      </InputGroup>
    </Frame>
  );
}

/** On or off; not set means the default. */
function Toggle({ name, label, doc, hint, className, defaultValue = false }: Common & { defaultValue?: boolean }) {
  const id = useId();
  const { value, set } = useBound(name);
  const on = typeof value === "boolean" ? value : defaultValue;
  return (
    <Field orientation="horizontal" className={cn("min-w-0 items-start justify-between gap-3 rounded-lg border p-3", className)}>
      <FieldContent className="min-w-0 gap-0.5">
        <DocLabel htmlFor={id} doc={doc}>
          {label}
        </DocLabel>
        {hint && <FieldDescription className="text-xs">{hint}</FieldDescription>}
      </FieldContent>
      <Switch id={id} checked={on} onCheckedChange={(v) => set(v === defaultValue ? undefined : v)} />
    </Field>
  );
}

/**
 * One value among a few: segmented buttons, or cards when each needs a sentence. Choosing the
 * default removes the key.
 */
function Choice({ name, label, doc, hint, className, options, cards, columns, defaultValue }: Common & { options: readonly Option[]; cards?: boolean; columns?: 2 | 3; defaultValue?: string }) {
  const { path, value, set } = useBound(name);
  const error = useError(path);
  const current = typeof value === "string" ? value : (defaultValue ?? null);
  const change = (v: string) => set(v === defaultValue ? undefined : v);
  return (
    <Frame label={label} doc={doc} hint={hint} error={error} className={cn(cards && "col-span-full", className)}>
      {cards ? (
        <OptionCards value={current} options={options} onChange={change} columns={columns} label={typeof label === "string" ? label : undefined} />
      ) : (
        <Segmented value={current} options={options} onChange={change} label={typeof label === "string" ? label : undefined} />
      )}
    </Frame>
  );
}

const UNSET = "\u0000unset";

/** One value from a longer list; "default" removes the key. */
function Pick({ name, label, doc, hint, className, options, placeholder = "Default" }: Common & { options: readonly Option[]; placeholder?: string }) {
  const id = useId();
  const { value, set } = useBound(name);
  const current = typeof value === "string" ? value : UNSET;
  const all = typeof value === "string" && !options.some((o) => o.value === value) ? [...options, { value, label: value }] : options;
  return (
    <Frame id={id} label={label} doc={doc} hint={hint} className={className}>
      <Select value={current} onValueChange={(v) => set(v === UNSET ? undefined : v)}>
        <SelectTrigger id={id} className="w-full">
          <SelectValue />
        </SelectTrigger>
        <SelectContent>
          <SelectItem value={UNSET}>
            <span className="text-muted-foreground">{placeholder}</span>
          </SelectItem>
          {all.map((o) => (
            <SelectItem key={o.value} value={o.value}>
              {o.label}
            </SelectItem>
          ))}
        </SelectContent>
      </Select>
    </Frame>
  );
}

/** A list of short values typed one by one (Enter or comma), written inline: `[ita, eng]`. */
function Tags({ name, label, doc, hint, className, placeholder, suggestions = [] }: Common & { placeholder?: string; suggestions?: readonly string[] }) {
  const id = useId();
  const { path, value, set } = useBound(name);
  const error = useError(path);
  const items = Array.isArray(value) ? value.map(String) : [];
  const [draft, setDraft] = useState("");
  const add = (text: string) => {
    const parts = text.split(",").map((t) => t.trim()).filter((t) => t && !items.includes(t));
    if (parts.length) set([...items, ...parts], { flow: true });
    setDraft("");
  };
  const offered = suggestions.filter((s) => !items.includes(s));
  return (
    <Frame id={id} label={label} doc={doc} hint={hint} error={error} className={className}>
      <div className="flex min-h-9 flex-wrap items-center gap-1 rounded-md border border-input bg-transparent px-1.5 py-1 shadow-xs transition-[color,box-shadow] focus-within:border-ring focus-within:ring-[3px] focus-within:ring-ring/50 dark:bg-input/30">
        {items.map((item, i) => (
          <Chip key={`${item}-${i}`} onRemove={() => set(items.filter((_, j) => j !== i), { flow: true })}>
            {item}
          </Chip>
        ))}
        <input
          id={id}
          value={draft}
          placeholder={items.length ? "" : (placeholder ?? "Type, then Enter")}
          className="h-6 min-w-24 flex-1 bg-transparent px-1 text-sm outline-none placeholder:text-muted-foreground"
          onChange={(e) => setDraft(e.target.value)}
          onBlur={() => add(draft)}
          onKeyDown={(e) => {
            if (e.key === "Enter" || e.key === ",") {
              e.preventDefault();
              add(draft);
            } else if (e.key === "Backspace" && !draft && items.length) {
              set(items.slice(0, -1), { flow: true });
            }
          }}
        />
      </div>
      {offered.length > 0 && (
        <div className="flex flex-wrap items-center gap-1 text-xs text-muted-foreground">
          <span>Add</span>
          {offered.map((s) => (
            <Button key={s} type="button" variant="outline" size="xs" onClick={() => add(s)} className="h-5 px-1.5 font-mono font-normal">
              {s}
            </Button>
          ))}
        </div>
      )}
    </Frame>
  );
}

/**
 * A map of names to values (vars, labels): one row each. Values are written as text, exactly as
 * typed (the server reads vars and labels as text: `1.0` stays `1.0`); a value already in the file
 * keeps its YAML type until it is edited. Renaming changes the key in place: the order and the
 * comments stay.
 */
function Entries({ name, label, doc, hint, className, keyPlaceholder = "name", valuePlaceholder = "value" }: Common & { keyPlaceholder?: string; valuePlaceholder?: string }) {
  const { path, value } = useBound(name);
  const error = useError(path);
  const entries = isObject(value) ? Object.entries(value) : [];
  const addRow = () => {
    let key = keyPlaceholder;
    for (let n = 2; entries.some(([k]) => k === key); n++) key = `${keyPlaceholder}${n}`;
    // an empty value is kept here (writeAt would remove the key): it is written as ""
    useBuilder.getState().edit((doc) => setIn(doc, [...path, key], ""));
  };
  return (
    <Frame label={label} doc={doc} hint={hint} error={error} className={cn("col-span-full", className)}>
      <div className="grid gap-1.5">
        {entries.map(([k, v]) => (
          <EntryRow key={k} path={path} name={k} value={v} taken={entries.map(([e]) => e)} valuePlaceholder={valuePlaceholder} />
        ))}
        <div>
          <Button type="button" variant="outline" size="sm" onClick={addRow}>
            <Plus />
            Add
          </Button>
        </div>
      </div>
    </Frame>
  );
}

function EntryRow({ path, name, value, taken, valuePlaceholder }: { path: Path; name: string; value: unknown; taken: string[]; valuePlaceholder: string }) {
  const shown = value === null || value === undefined ? "" : String(value);
  const [draft, setDraft] = useState<string | null>(null);
  const rename = (input: HTMLInputElement) => {
    const to = input.value.trim();
    const ok = to !== "" && to !== name && !taken.includes(to) && useBuilder.getState().edit((doc) => {
      if (!renameKey(doc, path, name, to)) throw new Error(`"${to}" is already there`);
    });
    if (!ok) input.value = name;
  };
  return (
    <div className="grid grid-cols-[minmax(0,2fr)_minmax(0,3fr)_auto] gap-1.5">
      <Input
        defaultValue={name}
        aria-label={`Name of ${name}`}
        spellCheck={false}
        className="font-mono text-xs"
        onBlur={(e) => rename(e.currentTarget)}
        onKeyDown={(e) => {
          if (e.key === "Enter") e.currentTarget.blur();
          if (e.key === "Escape") {
            e.currentTarget.value = name;
            e.currentTarget.blur();
          }
        }}
      />
      <Input
        value={draft ?? shown}
        aria-label={`Value of ${name}`}
        placeholder={valuePlaceholder}
        spellCheck={false}
        className="font-mono text-xs"
        onFocus={() => setDraft(shown)}
        onBlur={() => setDraft(null)}
        onChange={(e) => {
          setDraft(e.target.value);
          const text = e.target.value;
          useBuilder.getState().edit((doc) => setIn(doc, [...path, name], text));
        }}
      />
      <IconButton label={`Remove ${name}`} onClick={() => writeAt([...path, name], undefined)}>
        <Trash2 />
      </IconButton>
    </div>
  );
}

export const Bound = { Scope, Text, Toggle, Choice, Pick, Tags, Entries };
