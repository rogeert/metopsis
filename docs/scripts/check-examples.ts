// Compiles every Java example of the pages against the library.
// Needs JDK 25 or later, and the library installed with `./mvnw install -DskipTests`.
import { execFileSync, spawnSync } from 'node:child_process';
import { mkdirSync, mkdtempSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, resolve } from 'node:path';

const PAGES = resolve('content/docs');
const LIBRARY = resolve('..');
const STARTER = 'metopsis-spring-boot-starter';
const IS_WINDOWS = process.platform === 'win32';

const IMPORTS = `import com.metopsis.core.*;
import com.metopsis.engine.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.springframework.context.*;
import org.springframework.context.annotation.*;
import org.springframework.stereotype.*;
`;

// What examples use without declaring it, because the text around them does
const KNOWN = `FFmpeg ffmpeg; MediaInfo film; List<MediaInfo> films; FFmpegCommand command; JobEngine engine;
JobSnapshot end; Path target, folder; VideoEncoder encoder; HlsPackage hls;`;

const work = mkdtempSync(join(tmpdir(), 'metopsis-examples-'));
try {
  const sources = join(work, 'src');
  mkdirSync(sources);
  const files = examples().map(({ page, line, code }, i) => {
    const file = join(sources, `Example${i}.java`);
    writeFileSync(file, `// ${page}, line ${line}\npackage example${i};\n${IMPORTS}${wrapped(code)}`);
    return file;
  });
  const result = spawnSync('javac', ['-proc:none', '-d', join(work, 'out'), '-cp', classpath(), ...files], {
    encoding: 'utf8',
  });
  if (result.error) throw result.error;
  if (result.status !== 0) {
    console.error(explained(result.stderr));
    process.exitCode = 1;
  } else {
    console.log(`${files.length} Java examples compile.`);
  }
} finally {
  rmSync(work, { recursive: true, force: true });
}

interface Example {
  page: string;
  line: number;
  code: string;
}

function examples(): Example[] {
  return readdirSync(PAGES)
    .filter((name) => name.endsWith('.mdx'))
    .flatMap((page) => {
      const text = readFileSync(join(PAGES, page), 'utf8');
      return [...text.matchAll(/^```java.*\n([\s\S]*?)^```/gm)].map((match) => ({
        page,
        line: text.slice(0, match.index).split('\n').length,
        code: match[1],
      }));
    });
}

function wrapped(code: string): string {
  const body = code.replace(/^import .*\n/gm, '').trim();
  if (/^(@\w+\s+)*(final )?class /.test(body)) return body;
  if (body.startsWith('@Bean')) return `@Configuration class Beans {\n${body}\n}`;
  return `class Example {\n${KNOWN}\nvoid run() throws Exception {\n${withResults(body)}\n}\n}`;
}

/** An example may show only a value, which isn't a statement in Java. */
function withResults(body: string): string {
  let count = 0;
  return body.replace(/^(Output\.of|HlsPackage\.of|Recipes\.join|JobEngine\.create)\(/gm, (start) => `var value${count++} = ${start}`);
}

function classpath(): string {
  const list = join(work, 'classpath.txt');
  const maven = join(LIBRARY, IS_WINDOWS ? 'mvnw.cmd' : 'mvnw');
  const args = ['-q', '-B', '-pl', STARTER, 'dependency:build-classpath', `-Dmdep.outputFile=${list}`];
  const [command, ...before] = IS_WINDOWS ? ['cmd.exe', '/c', maven] : ['sh', maven];
  execFileSync(command, [...before, ...args], { cwd: LIBRARY, stdio: ['ignore', 'inherit', 'inherit'] });
  return readFileSync(list, 'utf8').trim();
}

/** Names the page instead of the temporary file. */
function explained(errors: string): string {
  return errors.replace(/^(.*Example\d+\.java):\d+:/gm, (_, file: string) => `${readFileSync(file, 'utf8').split('\n')[0].slice(3)}:`);
}
