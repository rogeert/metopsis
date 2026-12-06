// Custom compositions of shadcn parts for what shadcn has no component for: a titled form
// section, a label with its documentation, segmented choices, option cards and removable chips.
// Styled with shadcn tokens only.
import { ChevronDown, Info, X } from "lucide-react";
import type { ComponentProps, ReactNode } from "react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Collapsible, CollapsibleContent, CollapsibleTrigger } from "@/components/ui/collapsible";
import { Label } from "@/components/ui/label";
import { RadioGroup, RadioGroupItem } from "@/components/ui/radio-group";
import { ToggleGroup, ToggleGroupItem } from "@/components/ui/toggle-group";
import { Tooltip, TooltipContent, TooltipTrigger } from "@/components/ui/tooltip";
import { cn } from "@/lib/utils";

/** A tooltip around one element; no tooltip when there is no text. */
export function Tip({ text, children, side = "top" }: { text?: ReactNode; children: ReactNode; side?: "top" | "bottom" | "left" | "right" }) {
  if (!text) return <>{children}</>;
  return (
    <Tooltip>
      <TooltipTrigger asChild>{children}</TooltipTrigger>
      <TooltipContent side={side} className="max-w-[22rem]">
        {text}
      </TooltipContent>
    </Tooltip>
  );
}

/** A button with only an icon: its label is the tooltip and the accessible name. */
export function IconButton({
  label,
  shortcut,
  variant = "ghost",
  size = "icon-sm",
  ...props
}: ComponentProps<typeof Button> & { label: string; shortcut?: string }) {
  return (
    <Tip text={shortcut ? `${label}  ${shortcut}` : label}>
      <Button variant={variant} size={size} aria-label={label} {...props} />
    </Tip>
  );
}

/** A field label with the documentation of its key behind an info icon. */
export function DocLabel({ children, doc, htmlFor, className }: { children: ReactNode; doc?: ReactNode; htmlFor?: string; className?: string }) {
  return (
    <span className={cn("flex min-w-0 items-center gap-1", className)}>
      <Label htmlFor={htmlFor} className="truncate">
        {children}
      </Label>
      {doc && (
        <Tip text={doc}>
          <span
            tabIndex={0}
            role="img"
            aria-label="About this setting"
            className="inline-flex rounded-sm text-muted-foreground outline-none hover:text-foreground focus-visible:ring-[3px] focus-visible:ring-ring/50"
          >
            <Info className="size-3.5" />
          </span>
        </Tip>
      )}
    </span>
  );
}

// ---- FormSection: a titled part of a form (compound) ------------------------------------------

/**
 * A titled part of a form: heading and explanation on the left, fields on the right (stacked on
 * narrow containers).
 *
 * <pre>
 * &lt;FormSection>
 *   &lt;FormSection.Header title="Video" description="…">&lt;FormSection.Aside>…&lt;/FormSection.Aside>&lt;/FormSection.Header>
 *   &lt;FormSection.Content>fields&lt;/FormSection.Content>
 * &lt;/FormSection>
 * </pre>
 */
function FormSectionRoot({ children, className, ...props }: ComponentProps<"section">) {
  return (
    <section
      className={cn("grid gap-4 border-t pt-8 first:border-t-0 first:pt-0 @3xl:grid-cols-[13rem_minmax(0,1fr)] @3xl:gap-10", className)}
      {...props}
    >
      {children}
    </section>
  );
}

function FormSectionHeader({ title, description, children }: { title: ReactNode; description?: ReactNode; children?: ReactNode }) {
  return (
    <header className="flex flex-col items-start gap-1.5">
      <h2 className="text-sm leading-none font-semibold">{title}</h2>
      {description && <p className="text-sm text-muted-foreground">{description}</p>}
      {children}
    </header>
  );
}

function FormSectionAside({ children }: { children: ReactNode }) {
  return <div className="mt-1 flex flex-wrap gap-1.5">{children}</div>;
}

function FormSectionContent({ children, className }: { children: ReactNode; className?: string }) {
  return <div className={cn("grid min-w-0 gap-5 @xl:grid-cols-2", className)}>{children}</div>;
}

export const FormSection = Object.assign(FormSectionRoot, {
  Header: FormSectionHeader,
  Aside: FormSectionAside,
  Content: FormSectionContent,
});

// ---- choices ----------------------------------------------------------------------------------

export interface Option {
  value: string;
  label: ReactNode;
  description?: ReactNode;
}

/** A choice among a few values, as toggle buttons. `null`: none chosen. */
export function Segmented({
  value,
  options,
  onChange,
  label,
  className,
}: {
  value: string | null;
  options: readonly Option[];
  onChange(value: string): void;
  label?: string;
  className?: string;
}) {
  return (
    <ToggleGroup
      type="single"
      variant="outline"
      size="sm"
      aria-label={label}
      value={value ?? ""}
      className={className}
      onValueChange={(v) => v && onChange(v)}
    >
      {options.map((o) => (
        // a native title: a tooltip trigger would replace the data-state that marks the choice
        <ToggleGroupItem
          key={o.value}
          value={o.value}
          title={typeof o.description === "string" ? o.description : undefined}
          className="px-3 data-[state=on]:bg-primary data-[state=on]:text-primary-foreground"
        >
          {o.label}
        </ToggleGroupItem>
      ))}
    </ToggleGroup>
  );
}

/** A choice among a few values where each needs a sentence: radio cards. */
export function OptionCards({
  value,
  options,
  onChange,
  label,
  columns = 2,
}: {
  value: string | null;
  options: readonly Option[];
  onChange(value: string): void;
  label?: string;
  columns?: 2 | 3;
}) {
  return (
    <RadioGroup
      value={value ?? ""}
      onValueChange={onChange}
      aria-label={label}
      className={cn("grid gap-2", columns === 3 ? "@xl:grid-cols-3" : "@md:grid-cols-2")}
    >
      {options.map((o) => (
        <Label
          key={o.value}
          className="flex cursor-pointer items-start gap-3 rounded-lg border p-3 font-normal transition-colors hover:bg-accent/50 has-[[data-state=checked]]:border-primary has-[[data-state=checked]]:bg-accent/40"
        >
          <RadioGroupItem value={o.value} className="mt-0.5" />
          <span className="grid gap-1">
            <span className="text-sm font-medium">{o.label}</span>
            {o.description && <span className="text-xs leading-snug text-muted-foreground">{o.description}</span>}
          </span>
        </Label>
      ))}
    </RadioGroup>
  );
}

/** A small removable label: a list value, a name. */
export function Chip({ children, onRemove, className }: { children: ReactNode; onRemove?(): void; className?: string }) {
  return (
    <Badge variant="outline" className={cn("h-6 max-w-full gap-1 rounded-md px-1.5 font-mono text-xs font-normal", className)}>
      <span className="truncate">{children}</span>
      {onRemove && (
        <button type="button" onClick={onRemove} aria-label={`Remove ${String(children)}`} className="-mr-0.5 rounded-sm text-muted-foreground hover:text-destructive">
          <X className="size-3" />
        </button>
      )}
    </Badge>
  );
}

/** A part of a form closed until needed, with a summary of what it holds. */
export function Disclosure({ title, summary, children, defaultOpen = false }: { title: ReactNode; summary?: ReactNode; children: ReactNode; defaultOpen?: boolean }) {
  return (
    <Collapsible defaultOpen={defaultOpen} className="col-span-full overflow-hidden rounded-lg border">
      <CollapsibleTrigger asChild>
        <Button variant="ghost" className="group h-auto w-full justify-start gap-2 rounded-none px-3 py-2 text-left font-normal">
          <ChevronDown className="size-4 shrink-0 text-muted-foreground transition-transform group-data-[state=closed]:-rotate-90" />
          <span className="shrink-0 font-medium">{title}</span>
          {summary && <span className="min-w-0 truncate text-xs text-muted-foreground">{summary}</span>}
        </Button>
      </CollapsibleTrigger>
      <CollapsibleContent>
        <div className="@container grid gap-5 border-t p-4 @xl:grid-cols-2">{children}</div>
      </CollapsibleContent>
    </Collapsible>
  );
}
