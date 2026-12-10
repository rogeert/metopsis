import { create } from "zustand";

export type Theme = "light" | "dark" | "system";

const KEY = "metopsis-theme";

interface ThemeState {
  theme: Theme;
  setTheme(theme: Theme): void;
}

function stored(): Theme {
  try {
    const value = window.localStorage.getItem(KEY);
    return value === "light" || value === "dark" ? value : "system";
  } catch {
    return "system";
  }
}

const darkQuery = window.matchMedia?.("(prefers-color-scheme: dark)");

function apply(theme: Theme) {
  const dark = theme === "dark" || (theme === "system" && (darkQuery?.matches ?? false));
  document.documentElement.classList.toggle("dark", dark);
}

/** Light/dark/system, kept in localStorage; toggles the `dark` class the shadcn theme keys on. */
export const useTheme = create<ThemeState>()((set) => ({
  theme: stored(),
  setTheme(theme) {
    try {
      window.localStorage.setItem(KEY, theme);
    } catch {
      // private mode: the choice lasts for this page only
    }
    apply(theme);
    set({ theme });
  },
}));

apply(useTheme.getState().theme);
darkQuery?.addEventListener("change", () => apply(useTheme.getState().theme));
