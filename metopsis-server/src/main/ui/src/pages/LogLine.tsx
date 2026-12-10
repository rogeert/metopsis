import type { LogLineView } from "@/api/types";
import { cn } from "@/lib/utils";

const FFMPEG_LOGGER = "com.metopsis.ffmpeg";

/** One log line; the logger is shown muted unless it is FFmpeg's own output. */
export function LogLine({ line }: { line: LogLineView }) {
  return (
    <div
      className={cn(
        "whitespace-pre-wrap break-all",
        line.level === "ERROR" && "text-destructive",
        line.level === "WARN" && "text-warning",
      )}
    >
      <span className="text-muted-foreground select-none">#{line.attempt} </span>
      {line.logger !== FFMPEG_LOGGER && (
        <span className="text-xs text-muted-foreground select-none">[{line.logger}] </span>
      )}
      {line.message}
    </div>
  );
}
