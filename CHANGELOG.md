# Changelog

All notable changes to this project are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses [Semantic Versioning](https://semver.org).

## [Unreleased]

## [0.1.0] - 2027-01-01

First public release.

### Added
- Inspect a Portfolio Performance file with PP's own engine: `pp statement`, `transactions`, `securities`, `filters`
  and `taxonomy`.
- Analyze it: `pp performance`, `net-deposits`, `payments`, `risk` and `ter`.
- Work with quotes: `pp quotes`, `backfill` (full history from the security's quote feed or FT Markets) and `search`
  (Yahoo ticker symbols).
- Change it safely: declare transactions, accounts, filters, securities, quotes, splits and classifications in a
  [changes CSV](docs/changes-csv.md), `pp apply` it to a copy, review with `pp diff`, and replace the portfolio file
  with `pp promote`, which keeps a backup. `pp rebalance` computes the buys and sells that reach target shares.
- Verify it: `pp check` finds negative balances, stale or implausible quotes and broken cross-entries.
- `--format json` on every read command, `--help` on every command, and meaningful exit codes.
- Linux, Windows and macOS support, using the local PP installation (usual install folders, or `PP_PLUGINS`).
- Agent Skills `skills/pp-reconcile` (reconcile statements into a file) and `skills/pp-analyze` (read-only figures).
- A [guide](docs/guide.md) and a generated [command reference](docs/commands.md).

[Unreleased]: https://github.com/dlgd/pp-cli/compare/v0.1.0...HEAD
[0.1.0]: https://github.com/dlgd/pp-cli/releases/tag/v0.1.0
