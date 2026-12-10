import { FilePlus2, FolderSearch, LayoutList, LogOut, Monitor, Moon, MonitorPlay, Server, Sun, Workflow } from "lucide-react";
import { lazy, Suspense, useEffect, useMemo, useState } from "react";
import { NavLink, useLocation } from "react-router";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuLabel,
  DropdownMenuRadioGroup,
  DropdownMenuRadioItem,
  DropdownMenuSeparator,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { Kbd } from "@/components/ui/kbd";
import {
  Sidebar,
  SidebarContent,
  SidebarFooter,
  SidebarGroup,
  SidebarGroupContent,
  SidebarGroupLabel,
  SidebarHeader,
  SidebarMenu,
  SidebarMenuBadge,
  SidebarMenuButton,
  SidebarMenuItem,
  SidebarRail,
  useSidebar,
} from "@/components/ui/sidebar";
import { authEnabled, currentUserName, logout } from "@/auth/auth";
import { type Theme, useTheme } from "@/lib/theme";
import { cn } from "@/lib/utils";
import { type Connection, useJobs } from "@/store/jobs";

// the builder's sections (and the YAML library) load with the builder, not with the jobs list
const BuilderSections = lazy(() => import("@/features/builder/BuilderSections").then((m) => ({ default: m.BuilderSections })));

const CONNECTION: Record<Connection, { label: string; dot: string; hint: string }> = {
  connecting: { label: "Connecting", dot: "bg-muted-foreground", hint: "Opening the event stream" },
  live: { label: "Live", dot: "bg-success", hint: "Job changes arrive as they happen" },
  reconnecting: { label: "Reconnecting", dot: "bg-warning animate-pulse", hint: "The server is unreachable; retrying" },
  unauthorized: { label: "Signed out", dot: "bg-destructive", hint: "The server refused the token" },
  forbidden: { label: "No access", dot: "bg-destructive", hint: "Your account lacks the viewer role" },
};

function NavItem({ to, label, icon: Icon, badge }: { to: string; label: string; icon: typeof LayoutList; badge?: number }) {
  const { pathname } = useLocation();
  const { setOpenMobile } = useSidebar();
  const active = pathname === to || pathname.startsWith(to + "/");
  return (
    <SidebarMenuItem>
      <SidebarMenuButton asChild isActive={active} tooltip={label}>
        <NavLink to={to} onClick={() => setOpenMobile(false)}>
          <Icon />
          <span>{label}</span>
        </NavLink>
      </SidebarMenuButton>
      {badge !== undefined && badge > 0 && (
        <SidebarMenuBadge className="num" title={`${badge} running`}>
          {badge}
        </SidebarMenuBadge>
      )}
    </SidebarMenuItem>
  );
}

function useRunningCount() {
  const jobs = useJobs((s) => s.jobs);
  return useMemo(() => Object.values(jobs).filter((j) => j.status === "RUNNING").length, [jobs]);
}

const THEMES: { value: Theme; label: string; icon: typeof Sun }[] = [
  { value: "light", label: "Light", icon: Sun },
  { value: "dark", label: "Dark", icon: Moon },
  { value: "system", label: "System", icon: Monitor },
];

/** Connection state, theme and (under oidc) the user, in one menu at the foot of the sidebar. */
function FooterMenu() {
  const connection = useJobs((s) => s.connection);
  const { theme, setTheme } = useTheme();
  const [user, setUser] = useState<string | null>(null);
  const { isMobile } = useSidebar();
  useEffect(() => {
    if (authEnabled()) void currentUserName().then(setUser);
  }, []);
  const c = CONNECTION[connection];
  return (
    <SidebarMenu>
      <SidebarMenuItem>
        <DropdownMenu>
          <DropdownMenuTrigger asChild>
            <SidebarMenuButton size="lg" className="data-[state=open]:bg-sidebar-accent" tooltip={c.hint}>
              <span className="flex size-8 shrink-0 items-center justify-center rounded-lg border bg-background" role="status" aria-label={c.label}>
                <span className={cn("size-2 rounded-full", c.dot)} />
              </span>
              <span className="grid flex-1 text-left leading-tight">
                <span className="truncate text-sm font-medium">{user ?? c.label}</span>
                <span className="truncate text-xs text-muted-foreground">{user ? c.label : c.hint}</span>
              </span>
            </SidebarMenuButton>
          </DropdownMenuTrigger>
          <DropdownMenuContent side={isMobile ? "top" : "right"} align="end" className="min-w-56">
            <DropdownMenuLabel className="text-xs text-muted-foreground">Theme</DropdownMenuLabel>
            <DropdownMenuRadioGroup value={theme} onValueChange={(v) => setTheme(v as Theme)}>
              {THEMES.map((t) => (
                <DropdownMenuRadioItem key={t.value} value={t.value}>
                  <t.icon />
                  {t.label}
                </DropdownMenuRadioItem>
              ))}
            </DropdownMenuRadioGroup>
            {authEnabled() && (
              <>
                <DropdownMenuSeparator />
                <DropdownMenuItem onSelect={() => void logout()}>
                  <LogOut />
                  Sign out
                </DropdownMenuItem>
              </>
            )}
          </DropdownMenuContent>
        </DropdownMenu>
      </SidebarMenuItem>
    </SidebarMenu>
  );
}

export function AppSidebar() {
  const running = useRunningCount();
  const { pathname } = useLocation();
  return (
    <Sidebar collapsible="icon" aria-label="Metopsis">
      <SidebarHeader>
        <SidebarMenu>
          <SidebarMenuItem>
            <SidebarMenuButton size="lg" asChild>
              <NavLink to="/jobs">
                <span className="flex aspect-square size-8 items-center justify-center rounded-lg bg-primary text-primary-foreground">
                  <Workflow className="size-4" />
                </span>
                <span className="grid flex-1 text-left leading-tight">
                  <span className="truncate font-semibold">Metopsis</span>
                  <span className="truncate text-xs text-muted-foreground">Media jobs</span>
                </span>
              </NavLink>
            </SidebarMenuButton>
          </SidebarMenuItem>
        </SidebarMenu>
      </SidebarHeader>
      <SidebarContent>
        <SidebarGroup>
          <SidebarGroupLabel>Workspace</SidebarGroupLabel>
          <SidebarGroupContent>
            <SidebarMenu>
              <NavItem to="/jobs" label="Jobs" icon={LayoutList} badge={running} />
              <NavItem to="/sources" label="Sources" icon={FolderSearch} />
              <NavItem to="/submit" label="Job builder" icon={FilePlus2} />
              <NavItem to="/playback" label="Playback" icon={MonitorPlay} />
              <NavItem to="/pools" label="Pools" icon={Server} />
            </SidebarMenu>
          </SidebarGroupContent>
        </SidebarGroup>
        {pathname === "/submit" && (
          <Suspense>
            <BuilderSections />
          </Suspense>
        )}
      </SidebarContent>
      <SidebarFooter>
        <div className="flex items-center justify-between px-2 text-xs text-muted-foreground group-data-[collapsible=icon]:hidden">
          <span>Commands</span>
          <Kbd>Ctrl K</Kbd>
        </div>
        <FooterMenu />
      </SidebarFooter>
      <SidebarRail />
    </Sidebar>
  );
}
