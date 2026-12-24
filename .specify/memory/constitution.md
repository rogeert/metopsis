# Metopsis Constitution

## Core Principles

### I. Easy Integration First

Adding Metopsis to a Java project MUST take one dependency and a few lines of code. The public API stays small, with one obvious entry point. Dependencies stay few, and the library never requires a framework.

The library is the product, and Java callers are its users. The CLI is a test bench: it MUST NOT decide what the library offers.

### II. Immutable Data and Sealed Types

Data passed through the API is immutable, using records where they fit. A closed set of alternatives is a sealed type, so the compiler checks that every case is handled.

### III. Behaviour Changes Come With Tests

Every change in behaviour MUST include a test that fails without it.

### IV. Exact Tests for FFmpeg Arguments

Code that builds an FFmpeg or ffprobe command MUST have tests that compare the full argument list, in order. These tests do not need FFmpeg to be installed.

### V. No Abstraction Without a Second Use

An interface, base class, factory or option is added when a second real use exists, not in case one appears.

### VI. No Hidden Global State

No mutable static state, singletons or settings read behind the caller's back. Everything an object needs is passed to it, so two instances never affect each other.

### VII. Errors Say What to Do

An error message states what failed, with which input, and what the caller can do about it. Failures are never swallowed.

### VIII. The Owner Reviews Every Piece

Work is done in small pieces. Each piece is reviewed by the owner before the next one starts.

### IX. No Magic Strings or Numbers

Where a type or a named constant can hold a value, it MUST be used. Callers get enums or typed methods for every known set of values, and text only for open sets and escape hatches. Inside the library, each FFmpeg flag, ffprobe key and environment variable name is defined once. Exact argument tests are the exception: they keep literal text on purpose.

## Technical Constraints

- Java 25 or newer, without preview features.
- Five modules only: `metopsis-bom`, `metopsis-core`, `metopsis-engine`, `metopsis-cli`, `metopsis-spring-boot-starter`. No server. The documentation site is in `docs`.
- `metopsis-core` may depend only on `slf4j-api` at compile scope, `metopsis-engine` only on `metopsis-core`, and `metopsis-spring-boot-starter` only on `metopsis-engine` and `spring-boot-starter`.
- Compiler warnings fail the build.

## Development Workflow

- `mvnw verify` MUST pass before a piece is handed over for review.
- The `reviewer` agent MUST review a piece before it goes to the owner. Valid findings are fixed; rejected ones are reported with the reason.
- The handover lists the decisions the owner should review.
- Commits and pushes happen only when the owner asks for them.

## Governance

This constitution takes precedence over other project guidance. A change to it needs the owner's approval and a new version number: major for a removed or redefined principle, minor for an added one, patch for wording. Specs, plans and reviews check their work against it.

**Version**: 1.3.0 | **Ratified**: 2026-12-23 | **Last Amended**: 2026-12-24
