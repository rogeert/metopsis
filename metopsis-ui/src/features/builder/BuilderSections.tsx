import { Plus } from "lucide-react";
import {
  SidebarGroup,
  SidebarGroupAction,
  SidebarGroupContent,
  SidebarGroupLabel,
  SidebarMenu,
  SidebarMenuBadge,
  SidebarMenuButton,
  SidebarMenuItem,
  SidebarMenuSub,
  SidebarMenuSubButton,
  SidebarMenuSubItem,
  useSidebar,
} from "@/components/ui/sidebar";
import { jobsOf, taskTypeOf } from "./model/jobFile";
import { addJob } from "./actions";
import { SECTIONS } from "./sections";
import { useBuilder } from "./store";
import { useErrorCounts, useValue } from "./useJobFile";

/** The builder's sections in the app sidebar, with their error counts and the file's jobs. */
export function BuilderSections() {
  const section = useBuilder((s) => s.section);
  const job = useBuilder((s) => s.job);
  const setSection = useBuilder((s) => s.setSection);
  const openJob = useBuilder((s) => s.openJob);
  const errors = useErrorCounts();
  const jobs = jobsOf(useValue());
  const { setOpenMobile } = useSidebar();
  const go = (fn: () => void) => {
    fn();
    setOpenMobile(false);
  };
  return (
    <SidebarGroup>
      <SidebarGroupLabel>Job file</SidebarGroupLabel>
      <SidebarGroupAction title="Add an HLS job" onClick={() => addJob("hls")}>
        <Plus />
        <span className="sr-only">Add a job</span>
      </SidebarGroupAction>
      <SidebarGroupContent>
        <SidebarMenu>
          {SECTIONS.map((s) => {
            const count = errors.sections.get(s.id) ?? 0;
            return (
              <SidebarMenuItem key={s.id}>
                <SidebarMenuButton isActive={section === s.id} tooltip={s.label} onClick={() => go(() => setSection(s.id))}>
                  <s.icon />
                  <span>{s.label}</span>
                </SidebarMenuButton>
                {count > 0 && (
                  <SidebarMenuBadge className="num text-destructive" title={`${count} errors`}>
                    {count}
                  </SidebarMenuBadge>
                )}
                {s.id === "jobs" && jobs.length > 0 && (
                  <SidebarMenuSub>
                    {jobs.map((j, i) => (
                      <SidebarMenuSubItem key={i}>
                        <SidebarMenuSubButton asChild isActive={section === "jobs" && job === i}>
                          <button type="button" className="w-full" onClick={() => go(() => openJob(i))}>
                            <span className="truncate font-mono text-xs">{typeof j.id === "string" && j.id ? j.id : `job ${i + 1}`}</span>
                            <span className="ml-auto text-[10px] text-muted-foreground uppercase">
                              {(errors.jobs.get(i) ?? 0) > 0 ? <span className="text-destructive">●</span> : taskTypeOf(j)}
                            </span>
                          </button>
                        </SidebarMenuSubButton>
                      </SidebarMenuSubItem>
                    ))}
                  </SidebarMenuSub>
                )}
              </SidebarMenuItem>
            );
          })}
        </SidebarMenu>
      </SidebarGroupContent>
    </SidebarGroup>
  );
}
