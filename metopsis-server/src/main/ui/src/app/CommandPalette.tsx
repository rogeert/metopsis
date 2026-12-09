import { Briefcase } from "lucide-react";
import { useEffect, useMemo, useState } from "react";
import { useNavigate } from "react-router";
import {
  CommandDialog,
  CommandEmpty,
  CommandGroup,
  CommandInput,
  CommandItem,
  CommandList,
  CommandSeparator,
  CommandShortcut,
} from "@/components/ui/command";
import { JobStatusBadge } from "@/components/JobStatusBadge";
import { useJobs } from "@/store/jobs";
import { type CommandGroup as CommandGroupSpec, useCommands } from "./commands";

const JOB_MATCHES = 8;

/** Ctrl+K: every registered command, and the jobs by name or id. */
export function CommandPalette() {
  const open = useCommands((s) => s.open);
  const setOpen = useCommands((s) => s.setOpen);
  const groups = useCommands((s) => s.groups);
  const [search, setSearch] = useState("");
  const navigate = useNavigate();

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (e.key.toLowerCase() === "k" && (e.metaKey || e.ctrlKey)) {
        e.preventDefault();
        setOpen(!useCommands.getState().open);
      }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [setOpen]);

  const run = (fn: () => void) => {
    setOpen(false);
    setSearch("");
    fn();
  };

  return (
    <CommandDialog open={open} onOpenChange={setOpen} title="Commands" description="Run a command or open a job">
      <CommandInput placeholder="Type a command or a job name…" value={search} onValueChange={setSearch} />
      <CommandList>
        <CommandEmpty>Nothing found.</CommandEmpty>
        {ordered(groups).map(([id, group], i) => (
          <div key={id}>
            {i > 0 && <CommandSeparator />}
            <CommandGroup heading={group.heading}>
              {group.commands.map((c) => (
                <CommandItem key={c.id} value={`${group.heading} ${c.label}`} keywords={c.keywords} onSelect={() => run(c.run)}>
                  {c.icon && <c.icon />}
                  {c.label}
                  {c.shortcut && <CommandShortcut>{c.shortcut}</CommandShortcut>}
                </CommandItem>
              ))}
            </CommandGroup>
          </div>
        ))}
        {search.trim().length > 1 && <JobMatches search={search} onOpen={(id) => run(() => navigate(`/jobs/${id}`))} />}
      </CommandList>
    </CommandDialog>
  );
}

const SHELL_GROUPS = ["navigate", "theme"];

/** The page's commands first, then navigation and theme. */
function ordered(groups: Record<string, CommandGroupSpec>): [string, CommandGroupSpec][] {
  const entries = Object.entries(groups);
  return [...entries.filter(([id]) => !SHELL_GROUPS.includes(id)), ...entries.filter(([id]) => SHELL_GROUPS.includes(id))];
}

/** Jobs matching the search, newest first; only searched once something is typed. */
function JobMatches({ search, onOpen }: { search: string; onOpen(id: string): void }) {
  const jobs = useJobs((s) => s.jobs);
  const matches = useMemo(() => {
    const text = search.trim().toLowerCase();
    return Object.values(jobs)
      .filter((j) => j.name.toLowerCase().includes(text) || j.id.startsWith(text) || (j.group ?? "").toLowerCase().includes(text))
      .sort((a, b) => b.createdAt.localeCompare(a.createdAt))
      .slice(0, JOB_MATCHES);
  }, [jobs, search]);
  if (matches.length === 0) return null;
  return (
    <>
      <CommandSeparator />
      <CommandGroup heading="Jobs">
        {matches.map((j) => (
          // the value contains the search, so cmdk's own filter keeps it
          <CommandItem key={j.id} value={`job ${j.id} ${j.name} ${j.group ?? ""} ${search}`} onSelect={() => onOpen(j.id)}>
            <Briefcase />
            <span className="truncate">{j.name}</span>
            <span className="ml-auto">
              <JobStatusBadge status={j.status} />
            </span>
          </CommandItem>
        ))}
      </CommandGroup>
    </>
  );
}
