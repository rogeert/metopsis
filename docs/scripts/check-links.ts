// Finds links in the built site that lead nowhere. Run `bun run build` first.
import { existsSync, readFileSync, readdirSync } from 'node:fs';
import { join, resolve } from 'node:path';

const OUT = resolve('out');
const pages = new Map<string, string>(
  readdirSync(OUT)
    .filter((name) => name.endsWith('.html') && !name.startsWith('_') && name !== '404.html')
    .map((name) => [name === 'index.html' ? '/' : `/${name.slice(0, -'.html'.length)}`, readFileSync(join(OUT, name), 'utf8')]),
);

const broken: string[] = [];
for (const [url, html] of pages) {
  for (const [, link] of html.matchAll(/<a\b[^>]*?\bhref="([^"]+)"/g)) {
    if (/^[a-z]+:/.test(link)) continue;
    const [path, id] = link.split('#');
    const target = pages.get(path || url);
    const isFound = target ? !id || target.includes(`id="${id}"`) : existsSync(join(OUT, path));
    if (!isFound) broken.push(`${url}: ${link}`);
  }
}

if (broken.length > 0) {
  console.error(`Broken links:\n${[...new Set(broken)].join('\n')}`);
  process.exitCode = 1;
} else {
  console.log(`All links on ${pages.size} pages work.`);
}
