# Contributing

Thanks for helping! A few rules keep pp-cli safe for people's financial data.

## Ground rules

- **Never commit real portfolio files, statements or figures.** Tests use the synthetic client in
  `src/test/java/ppcli/testing/Fixtures.java`. Private material goes to `testdata/private/` (git-ignored).
- **Go through PP's API**, never parse or edit the XML yourself (see `docs/SPEC.md` §1 and §6).
- **Fail safe**: on any doubt (zero or several matches, invalid value) abort with `CliException.abort(...)` before
  anything is written. Messages name objects and amounts, never dump file contents.

## Building and testing

Requirements: JDK 21 and a local Portfolio Performance installation (`PP_PLUGINS` if not in
`~/.local/share/portfolio/plugins`).

```sh
./gradlew build          # compile with -Xlint:all -Werror, run unit tests
./gradlew networkTest    # tests tagged "network" (Yahoo)
./pp <command> ...       # run your working copy
```

## Code style

- Java 21: records for data, sealed interfaces, switch expressions and pattern matching, streams where they read
  better than loops.
- `final var` for local variables; `final` parameters; no wildcard imports.
- 2-space indentation, 120 columns (see `.editorconfig`).
- Javadoc on every public type and member; a `package-info.java` per package.
- Commands only parse arguments and render; logic lives in `analysis`, `changes`, `portfolio` and `feed`, returns
  records and is covered by tests.
- New behaviour comes with a JUnit test; changes to the CSV format update `docs/changes-csv.md` and the skill.

## License of contributions

pp-cli is licensed under the [Apache License 2.0](LICENSE). By submitting a contribution you agree that it is
licensed under the same terms (Apache-2.0, section 5). New source files start with
`// SPDX-License-Identifier: Apache-2.0`.

## Commits and pull requests

Small, focused commits with an imperative subject line. Describe in the pull request what changed and how you tested
it (including, if relevant, a dry run against a real file you did *not* commit).
