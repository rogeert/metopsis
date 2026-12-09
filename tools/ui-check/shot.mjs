// Drives headless Chrome over the DevTools protocol, for looking at the UI as a user would:
//   node tools/ui-check/shot.mjs <steps.json>
// Steps, run in order: { "size": [w, h] }, { "go": url, "settle": ms }, { "eval": "js" },
// { "wait": ms }, { "shot": "name.png", "full": bool }. Screenshots, the Chrome profile (and so
// localStorage, e.g. the theme) live in $UI_CHECK_DIR, default <tmp>/metopsis-ui-check.
// Chrome: $CHROME, else the usual Windows path. Console errors and page exceptions are printed.
import { spawn } from "node:child_process";
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

const dir = process.env.UI_CHECK_DIR ?? join(tmpdir(), "metopsis-ui-check");
const chromePath = process.env.CHROME ?? "C:/Program Files/Google/Chrome/Application/chrome.exe";
const steps = JSON.parse(readFileSync(process.argv[2], "utf8"));
const port = Number(process.env.CDP_PORT ?? 9333);
mkdirSync(join(dir, "shots"), { recursive: true });

const chrome = spawn(
  chromePath,
  [
    "--headless=new",
    `--remote-debugging-port=${port}`,
    `--user-data-dir=${join(dir, "chrome-profile")}`,
    "--no-first-run",
    "--hide-scrollbars",
    "--window-size=1440,900",
    "about:blank",
  ],
  { stdio: "ignore" },
);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

let targets;
for (let i = 0; i < 50 && !targets; i++) {
  try {
    targets = await (await fetch(`http://127.0.0.1:${port}/json`)).json();
  } catch {
    await sleep(200);
  }
}
if (!targets) {
  console.error(`Chrome did not answer on port ${port} (CHROME=${chromePath})`);
  chrome.kill();
  process.exit(2);
}
const page = targets.find((t) => t.type === "page");
const ws = new WebSocket(page.webSocketDebuggerUrl);
await new Promise((r) => ws.addEventListener("open", r));

let id = 0;
const pending = new Map();
ws.addEventListener("message", (e) => {
  const msg = JSON.parse(e.data);
  if (msg.id && pending.has(msg.id)) {
    pending.get(msg.id)(msg);
    pending.delete(msg.id);
  }
  if (msg.method === "Runtime.exceptionThrown") {
    console.log("EXCEPTION", JSON.stringify(msg.params.exceptionDetails.exception?.description ?? msg.params.exceptionDetails.text));
  }
  if (msg.method === "Runtime.consoleAPICalled" && ["error", "warning"].includes(msg.params.type)) {
    console.log("CONSOLE", msg.params.type, msg.params.args.map((a) => a.value ?? a.description).join(" ").slice(0, 300));
  }
});
const send = (method, params = {}) =>
  new Promise((r) => {
    const n = ++id;
    pending.set(n, r);
    ws.send(JSON.stringify({ id: n, method, params }));
  });

await send("Runtime.enable");
await send("Page.enable");
for (const s of steps) {
  if (s.size) await send("Emulation.setDeviceMetricsOverride", { width: s.size[0], height: s.size[1], deviceScaleFactor: 1, mobile: false });
  if (s.go) {
    await send("Page.navigate", { url: s.go });
    await sleep(s.settle ?? 1500);
  }
  if (s.eval) {
    const r = await send("Runtime.evaluate", { expression: s.eval, awaitPromise: true, returnByValue: true });
    if (r.result?.exceptionDetails) console.log("EVAL ERROR", JSON.stringify(r.result.exceptionDetails).slice(0, 400));
    else if (r.result?.result?.value !== undefined) console.log("EVAL", JSON.stringify(r.result.result.value).slice(0, 2000));
  }
  if (s.wait) await sleep(s.wait);
  if (s.shot) {
    const r = await send("Page.captureScreenshot", { format: "png", captureBeyondViewport: !!s.full });
    const file = join(dir, "shots", s.shot);
    writeFileSync(file, Buffer.from(r.result.data, "base64"));
    console.log("SHOT", file);
  }
}
ws.close();
chrome.kill();
process.exit(0);
