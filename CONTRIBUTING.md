# Contributing

Thanks for helping! A few rules keep pp-cli safe for people's financial data.

## Ground rules

- **Never commit real portfolio files, statements or figures.** Tests use the synthetic client in
  `src/test/java/ppcli/testing/Fixtures.java`. Private material goes to `testdata/private/` (git-ignored).
- **Go through PP's API**, never parse or edit the XML yourself (see `docs/SPEC.md` §1 and §6).
- **Fail safe**: on any doubt (zero or several matches, invalid value) abort with `CliException.abort(...)` before
  anything is written. Messages name objects and amounts, never dump file contents.

## Building and testing

Requirements: JDK 21 or newer and a local Portfolio Performance installation (found in the usual install folders,
else set `PP_PLUGINS`). On Windows use `gradlew.bat` and `pp.cmd`.

```sh
./gradlew build          # compile with -Xlint:all -Werror, run unit tests
./gradlew networkTest    # tests tagged "network" (Yahoo)
./gradlew distZip       # the release archive, build/distributions/pp-cli-<version>.zip
./pp <command> ...       # run your working copy
```

pp-cli runs on Linux, Windows and macOS (CI tests all three): use `Path`, never string paths with `/`; end output
lines with `println` or `\n` (not `%n`); read and write files as UTF-8 explicitly.

## Code style

- Java 21: records for data, sealed interfaces, switch expressions and pattern matching, streams where they read
  better than loops.
- `final var` for local variables; `final` parameters; no wildcard imports.
- 2-space indentation, 120 columns (see `.editorconfig`).
- Javadoc on every public type and member; a `package-info.java` per package.
- Commands only parse arguments and render; logic lives in `analysis`, `changes`, `portfolio` and `feed`, returns
  records and is covered by tests.
- New behaviour comes with a JUnit test; changes to the CSV format or to a command update `docs/changes-csv.md`,
  `docs/guide.md` and the skills. The command reference `docs/commands.md` is generated from each command's help
  (`synopsis`, `description`, `details`, `examples`): edit the help, then run `./gradlew generateDocs`.
- Names follow the Portfolio Performance app, one word per concept (see the table in `docs/guide.md`).

## License of contributions

pp-cli is licensed under the [Apache License 2.0](LICENSE). By submitting a contribution you agree that it is
licensed under the same terms (Apache-2.0, section 5). New source files start with
`// SPDX-License-Identifier: Apache-2.0`.

## Commits and pull requests

Small, focused commits with an imperative subject line. Describe in the pull request what changed and how you tested
it (including, if relevant, a dry run against a real file you did *not* commit).
