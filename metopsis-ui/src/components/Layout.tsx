import { useEffect, useState } from "react";
import { NavLink, Outlet } from "react-router";
import { LogOut, Monitor, Moon, Sun } from "lucide-react";
import { Button } from "@/components/ui/button";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { Tooltip, TooltipContent, TooltipTrigger } from "@/components/ui/tooltip";
import { authEnabled, currentUserName, logout } from "@/auth/auth";
import { type Theme, useTheme } from "@/lib/theme";
import { cn } from "@/lib/utils";
import { type Connection, useJobs } from "@/store/jobs";

const NAV = [
  { to: "/jobs", label: "Jobs" },
  { to: "/submit", label: "Submit" },
  { to: "/pools", label: "Pools" },
];

const CONNECTION: Record<Connection, { label: string; dot: string; hint: string }> = {
  connecting: { label: "Connecting", dot: "bg-muted-foreground", hint: "Opening the event stream" },
  live: { label: "Live", dot: "bg-success", hint: "Job changes arrive as they happen" },
  reconnecting: { label: "Reconnecting", dot: "bg-warning animate-pulse", hint: "The server is unreachable; retrying" },
  unauthorized: { label: "Signed out", dot: "bg-destructive", hint: "The server refused the token" },
  forbidden: { label: "No access", dot: "bg-destructive", hint: "Your account lacks the viewer role" },
};

function ConnectionIndicator() {
  const connection = useJobs((s) => s.connection);
  const c = CONNECTION[connection];
  return (
    <Tooltip>
      <TooltipTrigger asChild>
        <span className="flex items-center gap-2 text-xs text-muted-foreground" role="status">
          <span className={cn("size-2 rounded-full", c.dot)} aria-hidden />
          {c.label}
        </span>
      </TooltipTrigger>
      <TooltipContent>{c.hint}</TooltipContent>
    </Tooltip>
  );
}

const THEME_ICON: Record<Theme, typeof Sun> = { light: Sun, dark: Moon, system: Monitor };

function ThemeMenu() {
  const { theme, setTheme } = useTheme();
  const Icon = THEME_ICON[theme];
  return (
    <DropdownMenu>
      <DropdownMenuTrigger asChild>
        <Button variant="ghost" size="icon-sm" aria-label="Theme">
          <Icon />
        </Button>
      </DropdownMenuTrigger>
      <DropdownMenuContent align="end">
        {(Object.keys(THEME_ICON) as Theme[]).map((t) => (
          <DropdownMenuItem key={t} onSelect={() => setTheme(t)} className="capitalize">
            {t}
          </DropdownMenuItem>
        ))}
      </DropdownMenuContent>
    </DropdownMenu>
  );
}

function UserMenu() {
  const [name, setName] = useState<string | null>(null);
  useEffect(() => {
    void currentUserName().then(setName);
  }, []);
  if (!authEnabled()) {
    return null;
  }
  return (
    <Button variant="ghost" size="sm" onClick={() => void logout()} title="Sign out">
      {name}
      <LogOut />
    </Button>
  );
}

export function Layout() {
  return (
    <div className="flex h-svh flex-col">
      <header className="flex h-12 shrink-0 items-center gap-6 border-b px-4">
        <span className="font-semibold tracking-tight">Metopsis</span>
        <nav className="flex items-center gap-1">
          {NAV.map((item) => (
            <NavLink
              key={item.to}
              to={item.to}
              className={({ isActive }) =>
                cn(
                  "rounded-md px-3 py-1.5 text-sm text-muted-foreground transition-colors hover:text-foreground",
                  isActive && "bg-accent text-foreground",
                )
              }
            >
              {item.label}
            </NavLink>
          ))}
        </nav>
        <div className="ml-auto flex items-center gap-2">
          <ConnectionIndicator />
          <ThemeMenu />
          <UserMenu />
        </div>
      </header>
      <main className="min-h-0 flex-1 overflow-hidden">
        <Outlet />
      </main>
    </div>
  );
}
