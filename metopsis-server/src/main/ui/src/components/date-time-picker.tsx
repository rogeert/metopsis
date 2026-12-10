// shadcn has a Calendar but no date-and-time picker: this is its documented pattern (Calendar in a
// Popover) with a time field and a few quick choices, styled with the shadcn tokens.
import { CalendarClock, X } from "lucide-react";
import { useId, useState } from "react";
import { Button } from "@/components/ui/button";
import { Calendar } from "@/components/ui/calendar";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { Popover, PopoverContent, PopoverTrigger } from "@/components/ui/popover";
import { Separator } from "@/components/ui/separator";
import { cn } from "@/lib/utils";

const pad = (n: number) => String(n).padStart(2, "0");

/** "Tue 8 Dec 2026, 02:00", in the browser's language and time zone. */
export function formatDateTime(date: Date): string {
  return new Intl.DateTimeFormat(undefined, { weekday: "short", day: "numeric", month: "short", year: "numeric", hour: "2-digit", minute: "2-digit" }).format(date);
}

/** The day of `day` at the hours and minutes of `time` (`HH:MM`). */
export function atTime(day: Date, time: string): Date {
  const [h, m] = time.split(":").map(Number);
  const d = new Date(day);
  d.setHours(Number.isFinite(h) ? h : 0, Number.isFinite(m) ? m : 0, 0, 0);
  return d;
}

/** Quick choices, computed from `now`: the usual reasons to schedule a job. */
export function presets(now: Date): { label: string; at: Date }[] {
  const tonight = atTime(now, "02:00");
  if (tonight <= now) tonight.setDate(tonight.getDate() + 1);
  const tomorrow = atTime(now, "08:00");
  tomorrow.setDate(tomorrow.getDate() + 1);
  const inAnHour = new Date(now.getTime() + 60 * 60 * 1000);
  inAnHour.setSeconds(0, 0);
  return [
    { label: "In 1 hour", at: inAnHour },
    { label: "Tonight, 02:00", at: tonight },
    { label: "Tomorrow, 08:00", at: tomorrow },
  ];
}

/**
 * A date and a time, in the browser's time zone: a button showing the choice, a popover with quick
 * choices, a calendar (past days off) and the time. `null` is "not set" (the placeholder).
 */
export function DateTimePicker({
  value,
  onChange,
  placeholder = "Pick a date and time",
  id,
  className,
}: {
  value: Date | null;
  onChange(value: Date | null): void;
  placeholder?: string;
  id?: string;
  className?: string;
}) {
  const [open, setOpen] = useState(false);
  const timeId = useId();
  const now = new Date();
  const today = new Date(now.getFullYear(), now.getMonth(), now.getDate());
  const time = value ? `${pad(value.getHours())}:${pad(value.getMinutes())}` : "02:00";
  const zone = Intl.DateTimeFormat().resolvedOptions().timeZone;

  return (
    <div className={cn("flex min-w-0 gap-2", className)}>
      <Popover open={open} onOpenChange={setOpen}>
        <PopoverTrigger asChild>
          <Button id={id} variant="outline" className={cn("min-w-0 flex-1 justify-start font-normal", !value && "text-muted-foreground")}>
            <CalendarClock />
            <span className="truncate">{value ? formatDateTime(value) : placeholder}</span>
          </Button>
        </PopoverTrigger>
        <PopoverContent align="start" className="w-auto p-0">
          <div className="flex max-sm:flex-col">
            <div className="flex flex-col gap-1 p-3 sm:w-40 max-sm:flex-row max-sm:flex-wrap" role="group" aria-label="Quick choices">
              {presets(now).map((p) => (
                <Button
                  key={p.label}
                  variant="ghost"
                  size="sm"
                  className="justify-start"
                  onClick={() => {
                    onChange(p.at);
                    setOpen(false);
                  }}
                >
                  {p.label}
                </Button>
              ))}
            </div>
            <Separator orientation="vertical" className="max-sm:hidden" />
            <div className="grid gap-3 p-3">
              <Calendar
                mode="single"
                selected={value ?? undefined}
                defaultMonth={value ?? now}
                disabled={{ before: today }}
                onSelect={(day) => day && onChange(atTime(day, time))}
                className="p-0"
              />
              <div className="flex items-end gap-2">
                <div className="grid flex-1 gap-1.5">
                  <Label htmlFor={timeId} className="text-xs">
                    Time
                  </Label>
                  <Input
                    id={timeId}
                    type="time"
                    value={time}
                    onChange={(e) => e.target.value && onChange(atTime(value ?? today, e.target.value))}
                    className="[&::-webkit-calendar-picker-indicator]:hidden"
                  />
                </div>
                <Button size="sm" onClick={() => setOpen(false)}>
                  Done
                </Button>
              </div>
              <p className="text-xs text-muted-foreground">Your time zone: {zone}</p>
            </div>
          </div>
        </PopoverContent>
      </Popover>
      {value && (
        <Button variant="ghost" size="icon" onClick={() => onChange(null)} aria-label="Clear the date">
          <X />
        </Button>
      )}
    </div>
  );
}
