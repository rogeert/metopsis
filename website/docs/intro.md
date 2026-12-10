---
slug: /
sidebar_position: 1
title: Introduction
---

# Metopsis

Metopsis is a set of Java 25 libraries for media processing with FFmpeg. Two of them are meant to be used
in your own projects:

| Module | What you get | Dependencies |
|---|---|---|
| **`metopsis-core`** | A typed FFmpeg command model and process runner (progress, timeouts, graceful cancel), `ffprobe` parsing, HLS playlists, and media recipes: ABR ladders, hardware profiles, HLS packaging, stream extraction | SLF4J API only |
| **`metopsis-engine`** | A single-process job engine: dependency graphs, resource pools, priorities, retries, timeouts, scheduled starts, and listeners for persistence. Also YAML job files, compiled into job graphs | core, SLF4J API, SnakeYAML Engine |

The repository also contains `metopsis-cli` (a command-line front end) and `metopsis-server` (Spring Boot
with a web UI). Both are built on the two libraries exactly as these pages describe, so they make good
reference integrations.

## The design in brief

- **Commands are values.** They are rendered to an argument vector and never pass through a shell.
- **Results are sealed.** Running a command returns `Succeeded | Failed | Cancelled | TimedOut`, and a
  failure is decided from FFmpeg's log as well as from its exit code.
- **Planning is separate from running.** A **pure planner** (no I/O) computes what to do, so a plan can be
  tested or shown as a dry run. Its steps run in-process or as engine jobs.
- **The engine keeps jobs in memory** and never touches a database. Your application persists what it
  needs through **listeners**, which receive every change in order.

## Where to go next

- [Installation](getting-started/installation): build the modules and add them to your project.
- [Your first program](getting-started/first-program): probe a file and transcode it.
- [Core overview](core/overview) and [Engine overview](engine/overview): the concepts.
- [Spring Boot](integration/spring-boot): wiring the engine into an application.
