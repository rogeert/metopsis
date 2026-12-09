import { FilePlus2, FolderSearch, LayoutList, MonitorPlay, Server } from "lucide-react";
import { Outlet, useNavigate } from "react-router";
import { SidebarInset, SidebarProvider } from "@/components/ui/sidebar";
import { useTheme } from "@/lib/theme";
import { AppSidebar } from "./AppSidebar";
import { CommandPalette } from "./CommandPalette";
import { useRegisterCommands } from "./commands";

/** Navigation and theme in the palette, on every page. */
function useShellCommands() {
  const navigate = useNavigate();
  useRegisterCommands("navigate", {
    heading: "Go to",
    commands: [
      { id: "jobs", label: "Jobs", icon: LayoutList, run: () => navigate("/jobs") },
      { id: "sources", label: "Sources", icon: FolderSearch, keywords: ["browse", "probe", "extract", "movie", "episode"], run: () => navigate("/sources") },
      { id: "builder", label: "Job builder", icon: FilePlus2, keywords: ["submit", "new", "yaml"], run: () => navigate("/submit") },
      { id: "playback", label: "Playback", icon: MonitorPlay, keywords: ["play", "stream", "nginx", "link", "hls", "security"], run: () => navigate("/playback") },
      { id: "pools", label: "Pools", icon: Server, run: () => navigate("/pools") },
    ],
  });
  useRegisterCommands("theme", {
    heading: "Theme",
    commands: (["light", "dark", "system"] as const).map((t) => ({
      id: t,
      label: `${t[0].toUpperCase()}${t.slice(1)} theme`,
      run: () => useTheme.getState().setTheme(t),
    })),
  });
}

/** The app: sidebar navigation, the page, and the command palette. */
export function AppShell() {
  useShellCommands();
  return (
    <SidebarProvider className="h-svh min-h-0">
      <AppSidebar />
      <SidebarInset className="min-h-0 min-w-0 overflow-hidden">
        <Outlet />
      </SidebarInset>
      <CommandPalette />
    </SidebarProvider>
  );
}
