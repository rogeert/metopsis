import { FileCog, ListChecks, Settings2, Workflow, type LucideIcon } from "lucide-react";
import type { Section } from "./model/problems";

export interface SectionInfo {
  id: Section;
  label: string;
  description: string;
  icon: LucideIcon;
}

/** The builder's sections, in the order a file is filled in. */
export const SECTIONS: readonly SectionInfo[] = [
  { id: "file", label: "Batch", description: "The group of the jobs and the variables their paths use", icon: FileCog },
  { id: "defaults", label: "Defaults", description: "Settings every job gets unless it sets its own", icon: Settings2 },
  { id: "jobs", label: "Jobs", description: "What runs: HLS streams, thumbnails, FFmpeg commands, and their order", icon: Workflow },
  { id: "review", label: "Review & submit", description: "Check the plan against the real inputs, then submit", icon: ListChecks },
];

export function sectionInfo(id: Section): SectionInfo {
  return SECTIONS.find((s) => s.id === id) ?? SECTIONS[0];
}
