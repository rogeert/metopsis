# Secure HLS delivery (nginx)

nginx serves Metopsis HLS packages for VOD playback. No folder or file name ever appears in a
URL, every URL expires, and segments are AES-128 encrypted (packages made with
`encryption: aes-128`). Metopsis is not on the streaming path: nginx checks every request itself
(njs, no state).

```
https://<host>/movie/3234/master/K7Q2…        the link Metopsis hands out (POST /api/playback/links)
               /movie/3234/playlist/…          ┐
               /movie/3234/init/…              │ written by nginx into the playlists it serves,
               /movie/3234/segment/…           │ one token per file, same expiry as the master
               /movie/3234/key/…               ┘ (key: Cache-Control no-store)
```

`movie` is the library kind (`movie`, `episode`, else `v`), `3234` the caller's content id.

## How it works

- **Tokens.** A token is the file's path (relative to the media root) and an expiry, plus
  optionally the client's IP, sealed with AES-256-GCM under `HLS_TOKEN_KEY` and written in
  Crockford base32. Decoding a token reveals nothing.
- **A token belongs to its URL.** The prefix, content id and type are its associated data, so a
  token works only where it was issued:
  - not under another content id;
  - a segment token is not a key token;
  - a master token is not a segment token.
- **Playlists are rewritten when served.** nginx opens the master token and reads the playlist from
  `/media`. Every URI in it (variants, renditions, init, segments, key) becomes a token URL. On
  disk the package stays plain relative HLS.
- **Files are served by nginx itself.** Segments and init sections come from `/media` through an
  internal location, so `sendfile` and byte ranges work. Keys come from `/keys`.
- **Only checked paths are served.**
  - A path must stay inside the media root, have no hidden segments, and carry the extension its
    type allows.
  - Anything else gives 403.
  - `/_media`, `/_keys` and plain paths give 404.
- **Content keys** live outside the media root (`METOPSIS_KEY_STORE`). The playlists name them
  `metopsis-key:<kid>`, which only this server resolves.
- **Rotate `HLS_TOKEN_KEY`** at least yearly, and sooner on a busy server. Every playlist request
  seals one token per segment with a random 96-bit GCM nonce, and one key should not seal more
  than about 2^32 tokens. Rotating ends every link that is still open.

The token format is shared with the Java side (`PlaybackTokens`); `test-vectors.json` keeps the
two identical.

## Run

On Linux the nginx workers run as user `nginx` (uid and gid 101), while Metopsis writes keys as
`rw-r-----`. Give the key store that group, and make new keys inherit it:

```bash
sudo chgrp 101 "$METOPSIS_KEY_STORE" && sudo chmod 2750 "$METOPSIS_KEY_STORE"   # setgid: keys get group 101
```

Docker Desktop (Windows, macOS) ignores these modes on bind mounts.

```bash
cp env.example .env           # then fill it in
openssl rand -base64 32       # HLS_TOKEN_KEY; give the server the same value as METOPSIS_PLAYBACK_TOKEN_KEY
docker compose up -d          # http://localhost:8088/healthz
```

Configure the server to match the `.env` values. The token key is not in this block: the server
reads it from the environment variable `METOPSIS_PLAYBACK_TOKEN_KEY`, never from YAML.

```yaml
metopsis:
  server:
    playback:
      base-url: http://localhost:8088
      media-root: D:/Media/library       # = METOPSIS_MEDIA_ROOT
      key-store: D:/Media/keys           # = METOPSIS_KEY_STORE, outside media-root
```

Test from the server UI: **Playback** page, or **Play** on a finished `hls` job.

Self-test of the njs module (token vectors, tampering, path rules, rewriting):

```bash
docker run --rm -v "$PWD:/w" -w /w nginx:1.29.8-alpine njs -n QuickJS -m -p /w/njs test/selftest.js
```

## Notes

- **TLS** terminates in front of this container (a load balancer or reverse proxy). If you bind
  links to client IPs, configure the real-IP module so `$remote_addr` is the viewer's address.
- **Access logs** record the route (`/movie/3234/segment/…`) but never tokens.
- **Revocation** works by expiry (the default link lives 2 h, at most 24 h) or by rotating
  `HLS_TOKEN_KEY` on both sides, which ends every link at once.
- **CDN caching.** Every session has its own segment URLs, so a CDN in front cannot share cached
  segments between viewers unless it opens the token at the edge. nginx's own file serving is
  unaffected.
- **FFmpeg as a client** (ffplay, mpv) refuses segment URLs without a media extension unless given
  `-extension_picky 0`. Browsers (hls.js, Safari) and most players do not check.
- **njs** runs on QuickJS (`js_engine qjs`): the classic njs engine lacks `for…of` and `await` in
  arguments.
