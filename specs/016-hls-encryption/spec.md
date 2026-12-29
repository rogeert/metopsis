# Feature Specification: Encrypted HLS Packages

**Feature**: `016-hls-encryption`

**Created**: 2026-12-24

**Status**: Asked for by the owner. Built.

**Input**: Owner: "add encryption".

```java
HlsKey key = HlsKey.random("https://example.com/keys/holiday");
save(key.bytes());
ffmpeg.run(HlsPackage.of(film, Path.of("holiday-stream")).encryptedWith(key));
```

The segments are encrypted. Players ask the address for the key, and your server decides who gets it.

## Rules

- The method is `AES-128` of HLS (RFC 8216): each segment as a whole, with AES-128 in CBC mode. The start value is the number of the segment, which players take without being told.
- One key is for the whole package. The address must be complete, or start with `/`, because each playlist has its own folder.
- The start files of fragmented MP4 and the subtitles stay readable. The start files say only which codec was used.
- FFmpeg writes the segments unencrypted, and Metopsis encrypts them when FFmpeg is done, also after an early stop. The master playlist comes last. So the folder must not be published before the run has ended.
- When sound is added to a published package, it is unencrypted in the folder `metopsis.added` until the end. A web server must not serve that folder.
- If a run fails, is aborted, or is stopped before every track has a segment, the unencrypted files are deleted. Only if the program is killed can they stay. A stop during the encryption waits 10 seconds, and the end of the program 3; then they are deleted too.
- Encrypting reads and writes the whole package once more. The progress has reached the end by then.
- FFmpeg never gets the key. It isn't in the command, in logs or in `toString()`.
- Metopsis doesn't store the key. Without it, the package can't be played by anyone.
- New sound for an encrypted package must be encrypted too, or the run is refused. It may have another key.

## Checked

FFmpeg 6.1.1 and 9.1 decode both segment formats to exactly the same pictures and sound as without encryption. hls.js 1.7.5 in Chromium plays both without an error, with a language and subtitles that were added later. Safari was not tested. Apple has supported this method the longest for MPEG-TS, so that is the safer format there.

## Decisions

| Question | Decision | Why |
| --- | --- | --- |
| Let FFmpeg encrypt? | No. | It can only do that for MPEG-TS, and it needs a file with the key. |
| `SAMPLE-AES`, or DRM such as Widevine? | No. | hls.js and Safari need different files for them, and DRM needs a contract and a licence server. |
| Change the key within a film? | Not now. | It only helps live streams. |
| Encrypt subtitles? | No. | Not all players can read them then. |
