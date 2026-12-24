# Documentation of Metopsis

A static website, made with [Fumadocs](https://fumadocs.dev) and Next.js. It isn't a Maven module, and the library doesn't need it. You need [Bun](https://bun.sh) 1.5 or later.

```sh
bun install
bun run dev      # shows the site at http://localhost:3000 while you write
bun run build    # makes the finished site in out/
bun run start    # serves out/
```

Or with Docker: `docker build -t metopsis-docs .`, then `docker run --rm -p 8080:80 metopsis-docs`.

## Publishing

The GitHub workflow "Publish docs" builds the site and publishes it on Cloudflare. `wrangler.jsonc` has the settings.

## Writing

- The pages are the `.mdx` files in `content/docs`. `meta.json` holds their order.
- `<BuildTabs>` shows Maven and Gradle.
- The pages are about the Java library. The command line is only a tool to try it, so it stays on its own page.
- `lib/shared.ts` holds the name, the version and the address of the repository.

## Checks

```sh
bun run check:types
bun run check:links      # after the build
bun run check:examples   # compiles every Java example; needs JDK 25 and ./mvnw install
```
