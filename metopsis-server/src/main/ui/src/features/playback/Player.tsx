import Hls from "hls.js";
import { useEffect, useRef, useState } from "react";
import { Select, SelectContent, SelectItem, SelectTrigger, SelectValue } from "@/components/ui/select";
import { Label } from "@/components/ui/label";
import { appendLog, describeEvent, type HlsEventData, type LogEntry } from "./model";

interface Track {
  id: number;
  label: string;
}

const LOGGED = [
  Hls.Events.MANIFEST_PARSED,
  Hls.Events.LEVEL_SWITCHED,
  Hls.Events.KEY_LOADED,
  Hls.Events.FRAG_LOADED,
  Hls.Events.ERROR,
] as const;

/**
 * An HLS player for a signed master link (custom: shadcn has no video player; the selectors are
 * shadcn's). hls.js where Media Source Extensions exist; Safari's native HLS otherwise, without
 * selectors or log (it plays AES-128 itself).
 */
export function Player({ url, onLog }: { url: string; onLog(update: (log: LogEntry[]) => LogEntry[]): void }) {
  const video = useRef<HTMLVideoElement>(null);
  const hlsRef = useRef<Hls | null>(null);
  const [levels, setLevels] = useState<Track[]>([]);
  const [audio, setAudio] = useState<Track[]>([]);
  const [subtitles, setSubtitles] = useState<Track[]>([]);
  const [level, setLevel] = useState("-1");
  const [audioTrack, setAudioTrack] = useState("0");
  const [subtitleTrack, setSubtitleTrack] = useState("-1");

  useEffect(() => {
    const media = video.current;
    if (!media) return;
    const started = performance.now();
    if (!Hls.isSupported()) {
      media.src = url; // Safari: native HLS
      onLog((log) => appendLog(log, { at: 0, kind: "info", text: "Native HLS playback (no event log)" }));
      return () => {
        media.removeAttribute("src");
        media.load();
      };
    }
    const hls = new Hls({ enableWorker: true });
    hlsRef.current = hls;
    for (const event of LOGGED) {
      hls.on(event, (_: unknown, data: unknown) => {
        const entry = describeEvent(event, data as HlsEventData, Math.round(performance.now() - started));
        if (entry) onLog((log) => appendLog(log, entry));
      });
    }
    const readTracks = () => {
      setLevels(hls.levels.map((l, i) => ({ id: i, label: l.height ? `${l.height}p · ${Math.round(l.bitrate / 1000)} kb/s` : `Variant ${i + 1}` })));
      setAudio(hls.audioTracks.map((t, i) => ({ id: i, label: [t.name, t.lang].filter(Boolean).join(" · ") || `Track ${i + 1}` })));
      setSubtitles(hls.subtitleTracks.map((t, i) => ({ id: i, label: [t.name, t.lang].filter(Boolean).join(" · ") || `Track ${i + 1}` })));
      setAudioTrack(String(Math.max(0, hls.audioTrack)));
    };
    hls.on(Hls.Events.MANIFEST_PARSED, readTracks);
    hls.on(Hls.Events.AUDIO_TRACKS_UPDATED, readTracks);
    hls.on(Hls.Events.SUBTITLE_TRACKS_UPDATED, readTracks);
    hls.loadSource(url);
    hls.attachMedia(media);
    return () => {
      hls.destroy();
      hlsRef.current = null;
      setLevels([]);
      setAudio([]);
      setSubtitles([]);
      setLevel("-1");
      setSubtitleTrack("-1");
    };
  }, [url, onLog]);

  return (
    <div className="flex flex-col gap-3">
      <video ref={video} controls playsInline className="aspect-video w-full rounded-md border bg-black" aria-label="Player" />
      <div className="grid gap-3 sm:grid-cols-3">
        <TrackSelect
          label="Quality"
          value={level}
          tracks={[{ id: -1, label: "Automatic" }, ...levels]}
          onChange={(v) => {
            setLevel(v);
            if (hlsRef.current) hlsRef.current.currentLevel = Number(v);
          }}
        />
        <TrackSelect
          label="Audio"
          value={audioTrack}
          tracks={audio}
          onChange={(v) => {
            setAudioTrack(v);
            if (hlsRef.current) hlsRef.current.audioTrack = Number(v);
          }}
        />
        <TrackSelect
          label="Subtitles"
          value={subtitleTrack}
          tracks={[{ id: -1, label: "Off" }, ...subtitles]}
          onChange={(v) => {
            setSubtitleTrack(v);
            if (hlsRef.current) hlsRef.current.subtitleTrack = Number(v);
          }}
        />
      </div>
    </div>
  );
}

function TrackSelect({ label, value, tracks, onChange }: { label: string; value: string; tracks: Track[]; onChange(value: string): void }) {
  return (
    <div className="grid gap-1.5">
      <Label className="text-xs text-muted-foreground">{label}</Label>
      <Select value={value} onValueChange={onChange} disabled={tracks.length <= 1}>
        <SelectTrigger size="sm" className="w-full" aria-label={label}>
          <SelectValue placeholder="None" />
        </SelectTrigger>
        <SelectContent>
          {tracks.map((t) => (
            <SelectItem key={t.id} value={String(t.id)}>
              {t.label}
            </SelectItem>
          ))}
        </SelectContent>
      </Select>
    </div>
  );
}
