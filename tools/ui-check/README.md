# ui-check

Headless Chrome, driven over the DevTools protocol, for looking at the UI the way a user does
(used by the `browser-verifier` agent). Needs Node 22+ (built-in `WebSocket`) and Chrome.

```bash
node tools/ui-check/shot.mjs steps.json
```

`steps.json` is a list run in order:

```json
[
  { "size": [1440, 900] },
  { "go": "http://localhost:8091/sources", "settle": 2500 },
  { "eval": "localStorage.setItem('metopsis-theme', 'dark'); 'dark'" },
  { "eval": "document.querySelector('[role=listitem]:not([disabled])').click(); 'opened'" },
  { "wait": 3000 },
  { "shot": "builder.png" }
]
```

- `eval` runs JavaScript in the page; its value is printed. React inputs need the native value
  setter plus an `input` event; Radix selects open on `pointerdown`. One action per step when the
  next one depends on a re-render.
- Screenshots go to `$UI_CHECK_DIR/shots` (default `<tmp>/metopsis-ui-check/shots`); the Chrome
  profile there keeps `localStorage` between runs (the theme, the builder's draft).
- `CHROME` overrides the browser path, `CDP_PORT` the debugging port (9333).
- Run the server on **8091** for checks (`--server.port=8091`): 8080 is for your own server.
