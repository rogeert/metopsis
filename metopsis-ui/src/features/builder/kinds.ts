import { AudioLines, Captions, Film, FileAudio, Images, type LucideIcon, Scissors, Terminal } from "lucide-react";
import type { JobKind } from "./model/jobFile";

/** One icon per kind of job, the same in the menus, the task cards and the pipeline graph. */
export const KIND_ICONS: Record<JobKind, LucideIcon> = {
  hls: Film,
  "hls-audio-only": AudioLines,
  "hls-audio": FileAudio,
  "hls-subtitles": Captions,
  extract: Scissors,
  thumbnails: Images,
  ffmpeg: Terminal,
};
