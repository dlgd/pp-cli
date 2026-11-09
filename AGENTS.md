# AGENTS.md

Instructions for AI coding agents working on this repository. Humans: see [README.md](README.md) and
[CONTRIBUTING.md](CONTRIBUTING.md), which this file summarizes.

## Project

pp-cli (`pp`) inspects, changes and verifies [Portfolio Performance](https://www.portfolio-performance.info) (PP)
XML files from the command line, using the jars of the local PP installation. Java 21, Gradle, JUnit. Design, safety
rules and PP API pitfalls: [docs/SPEC.md](docs/SPEC.md). Guide: [docs/guide.md](docs/guide.md); command reference
(generated): [docs/commands.md](docs/commands.md). Changes CSV format: [docs/changes-csv.md](docs/changes-csv.md).

## Commands

```sh
./gradlew build          # compile with -Xlint:all -Werror, unit tests, jar: must pass before you finish
./gradlew networkTest    # tests calling Yahoo/FT (network)
./gradlew javadoc
./pp <command> ...       # run the working copy (pp.cmd / gradlew.bat on Windows)
```

A local PP installation is required (found in the usual install folders, else set `PP_PLUGINS`).

## Rules

- **Never commit or print real portfolio files, statements or figures.** Tests use the synthetic client in
  `src/test/java/ppcli/testing/Fixtures.java`; private material lives in `testdata/private/` (git-ignored, as are
  `*.xml` files).
- **Go through PP's API**; never parse or edit the portfolio XML by hand.
- **Fail safe**: on any doubt (zero or several matches, invalid value) abort with `CliException.abort(...)` before
  anything is written.
- Cross-platform: use `Path`, end output lines with `println` or `\n` (not `%n`), read and write files as UTF-8.

## Code style

- Java 21: records, sealed interfaces, switch expressions, pattern matching.
- `final var` locals, `final` parameters, no wildcard imports, 2-space indentation, 120 columns.
- Javadoc on every public type and member; a `package-info.java` per package; new files start with
  `// SPDX-License-Identifier: Apache-2.0`.
- Commands only parse arguments and render; logic lives in `analysis`, `changes`, `portfolio` and `feed`, returns
  records and is tested.
- New behaviour comes with a JUnit test. A change to the CSV format or to a command updates
  `docs/changes-csv.md`, `docs/guide.md`, the README and the skills in `skills/`; user-visible changes go in
  `CHANGELOG.md`. Never edit `docs/commands.md` by hand: change the command's help text and run
  `./gradlew generateDocs` (`CommandReferenceTest` fails while it is out of date).
- Names follow the Portfolio Performance app, one word per concept, in commands, options, output and code: deposit
  account, securities account, filter, quote, net deposits, earnings, delta (see the table in `docs/guide.md`).

## Skills

`skills/pp-reconcile` and `skills/pp-analyze` are [Agent Skills](https://agentskills.io) for *users* of `pp`, not
instructions for working on this code. Keep them harness-neutral: no tool names or paths specific to one agent.
