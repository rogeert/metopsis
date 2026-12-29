# Contributing

## Build

```sh
./mvnw verify
```

On Windows, use `.\mvnw verify`. The wrapper downloads Maven; only JDK 25 is needed. Tests that need FFmpeg are skipped if it isn't found. With `-Dmetopsis.requireFFmpeg=true`, they fail instead. Compiler warnings, lines over 120 characters and tabs fail the build.

On Linux and macOS, run the tests as a normal user and with a UTF-8 locale, such as `LC_ALL=C.UTF-8`. Otherwise, some are skipped.

The workflow **Build** runs all tests on Linux for every push. On `main`, or started by hand, it also uses Windows, macOS and the newest FFmpeg.

To use the current code in another project, run `./mvnw install` and take the version from `pom.xml`.

The skill for AI agents is in [skills/metopsis](skills/metopsis/SKILL.md). Change it together with the API, and compile and run its examples.

The documentation site is in [docs](docs/README.md). The decisions behind the library are in [specs](specs).

## Release

1. Set the new version in `README.md`, `skills/metopsis/SKILL.md`, `docs/content/docs/index.mdx` and `docs/lib/shared.ts`, and push it to `main`.
2. Run the workflow **Release** on GitHub with the version, such as `1.0.0`. It runs all tests, publishes the packages and creates the GitHub release. `metopsis-cli` isn't part of it.
3. Run the workflow **Publish docs**.
4. Set the next version with `-SNAPSHOT` in every `pom.xml`, also in `metopsis-bom`.

The tag marks the commit on `main`; the version is set only during the build. A published version can't be replaced, so a mistake needs a new version. If the workflow fails after "Publish the packages", delete that version of each package on GitHub before running it again.
