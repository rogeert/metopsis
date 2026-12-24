# Documentation of Metopsis

A static website, made with [Fumadocs](https://fumadocs.dev) and Next.js. It isn't a Maven module, and the library doesn't need it. You need Node.js 22.15 or later.

```sh
npm install
npm run dev      # shows the site at http://localhost:3000 while you write
npm run build    # makes the finished site in out/
npm start        # serves out/
```

Or with Docker: `docker build -t metopsis-docs .`, then `docker run --rm -p 8080:80 metopsis-docs`.

## Writing

- The pages are the `.mdx` files in `content/docs`. `meta.json` holds their order.
- `<LanguageTabs>` shows Java and the command line, `<BuildTabs>` Maven and Gradle.
- `lib/shared.ts` holds the name, the version and the address of the repository.

## Checks

```sh
npm run check:types
npm run check:links      # after the build
npm run check:examples   # compiles every Java example; needs JDK 25 and ./mvnw install
```
