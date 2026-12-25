# Metopsis

FFmpeg library for Java 25 that must be easy to add to any project: a typed wrapper, and an engine that runs work as jobs. A starter adds it to Spring Boot. No server. The documentation site is in `docs`.

The library is the product. The CLI is a test bench for it: useful to try things by hand, but it never decides what the library offers. Design and document for Java callers first.

## Modules

`metopsis-cli` and `metopsis-spring-boot-starter` → `metopsis-engine` → `metopsis-core`, with `metopsis-bom` listing core, engine and the starter.

- core: FFmpeg/ffprobe wrapper. Its only compile dependency may be `slf4j-api`.
- engine: job engine. Its only compile dependency may be core.
- spring-boot-starter: auto-configuration for Spring Boot. Its only compile dependencies may be engine and `spring-boot-starter`. Compiled against the oldest supported Spring Boot; test the newest with `-Dspring-boot.version=<version>`.
- cli: test bench, a background service with a menu. May use third-party libraries once code needs them. The main README only links to its README.
- bom: has no parent, so it never leaks third-party versions. Keep its version equal to the parent's.

The build enforces the rules of core, engine and the starter. Do not add a module or loosen a rule without asking.

## Build

`./mvnw verify` (Windows: `.\mvnw verify`). Compiler warnings fail the build. No preview features.

## Way of working

- The owner reviews every piece before the next one starts. Finish one piece, report the decisions, then stop.
- Before a piece goes to the owner, run the `reviewer` agent (`.claude/agents/reviewer.md`) on it. Give it the files and the spec, not your opinion. Check each finding, fix the valid ones, and report the rejected ones with the reason.
- The `reviewer` agent settles design decisions. Give it the options without arguing for one, record each ruling with its reason in the spec, and tell the owner. The owner's word always wins.
- These always go to the owner: pushing or publishing, a new runtime dependency, a change to the modules or scope, and anything that cannot be undone.
- No magic strings or numbers where a type or named constant can hold them. Exact argument tests keep literal text on purpose.
- Follow the principles in `.specify/memory/constitution.md`.
- Work on a branch named after what it does, in a few plain words with hyphens, such as `add-dash-output`: never a generated name, an ID or a session's name.
- Commit or push only when the owner asks. Commits carry the owner's Git identity only: no `Co-Authored-By` or other attribution lines, in commits or pull requests (also set in `.claude/settings.json`).
