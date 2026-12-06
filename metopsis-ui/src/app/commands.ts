import type { LucideIcon } from "lucide-react";
import { useEffect } from "react";
import { create } from "zustand";

/**
 * The command palette's registry. The shell registers navigation; a page registers its own
 * commands while it is shown (the builder: templates, views, dry run). The palette lists what is
 * registered, so it never imports the pages.
 */

export interface Command {
  id: string;
  label: string;
  /** Extra words the search matches. */
  keywords?: string[];
  icon?: LucideIcon;
  shortcut?: string;
  run(): void;
}

export interface CommandGroup {
  heading: string;
  commands: Command[];
}

interface CommandsState {
  open: boolean;
  groups: Record<string, CommandGroup>;
  setOpen(open: boolean): void;
  register(id: string, group: CommandGroup): void;
  unregister(id: string): void;
}

export const useCommands = create<CommandsState>()((set) => ({
  open: false,
  groups: {},
  setOpen: (open) => set({ open }),
  register: (id, group) => set((s) => ({ groups: { ...s.groups, [id]: group } })),
  unregister: (id) =>
    set((s) => {
      const groups = { ...s.groups };
      delete groups[id];
      return { groups };
    }),
}));

/** Registers a group of commands while the calling component is mounted. */
export function useRegisterCommands(id: string, group: CommandGroup) {
  const { register, unregister } = useCommands.getState();
  // The group is rebuilt on every render: register only when what it shows changes. So a
  // command's run() must read current state when it runs (store.getState()), not capture it.
  const signature = group.heading + group.commands.map((c) => c.id + c.label).join();
  useEffect(() => {
    register(id, group);
  }, [id, signature]); // eslint-disable-line react-hooks/exhaustive-deps
  useEffect(() => () => unregister(id), [id, unregister]);
}
