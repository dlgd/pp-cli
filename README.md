# pp-cli

Inspect, change and verify [Portfolio Performance](https://www.portfolio-performance.info) files from the command
line, with PP's own engine, so the numbers match the app to the cent.

`pp` lets you (or an AI agent) reconcile a portfolio against bank, broker or insurer statements without clicking
through the UI: read balances and positions at any date, list transactions, declare corrections in one reviewable
CSV, apply them to a copy, diff, run consistency checks, test quote feeds and finally promote the result with a
backup. Commands and options use the words of the Portfolio Performance app: statement of assets, filters, quotes,
net deposits, payments, taxonomies...

```console
$ export PP_FILE=~/finance/portfolio.xml
$ pp statement 2025-12-31 --accounts "PEA,Broker cash"
== 2025-12-31
  [cash]  Broker cash      1250.00
  [sec ]  PEA             48210.37
         MSCI World ETF   120.0000  quote=401.7531  (2025-12-31)  value=48210.37
  TOTAL                   49460.37
```

> pp-cli is an independent project, not affiliated with Portfolio Performance. It runs against the PP installation on
> your machine and does not ship any of PP's code.

## Features

- **Same engine as the app**: files are loaded and saved with PP's `ClientFactory`, valued with PP's snapshots, and
  quotes fetched with PP's feeds.
- **Changes as data**: new deposit and securities accounts, filters, contract fees, buys, sells, deposits,
  dividends, transfers, quotes (added or deleted), splits, new securities, attribute fixes, taxonomy assignments,
  edits and deletions are rows of a [changes CSV](docs/changes-csv.md) whose columns follow PP's CSV import. No
  hand-written code, no XML editing.
- **Safe by default**: the portfolio file is never written; every lookup must match exactly one object; runs are
  atomic; re-applying a CSV is caught by a duplicate guard; edits and deletions need `--yes`; the portfolio file is
  only replaced by `pp promote`, which refuses while PP is running and keeps a dated backup.
- **Readable by humans and machines**: aligned text by default, `--format json` on every read command, `--help` on every
  command, meaningful exit codes.
- **Agent-ready**: ships two [Agent Skills](https://agentskills.io) on top of `pp`, usable from any coding agent:
  [`pp-reconcile`](skills/pp-reconcile/SKILL.md), a complete reconciliation workflow, and
  [`pp-analyze`](skills/pp-analyze/SKILL.md), read-only figures for investment decisions.

## Requirements

- Linux, Windows or macOS. Linux is used daily; Windows and macOS pass the automated tests but have seen little real
  use yet: reports are welcome.
- [Portfolio Performance](https://www.portfolio-performance.info) installed. pp-cli finds it in the usual install
  folders (`%LOCALAPPDATA%\Programs\PortfolioPerformance` on Windows, `/Applications/PortfolioPerformance.app` on
  macOS, `~/.local/share/portfolio`, `/opt/portfolio` or the AUR package on Linux); otherwise set `PP_PLUGINS`
  to the `plugins` folder of your installation.
- Java 21 or newer. The Windows installer and the macOS app of PP include one, which pp-cli uses; on Linux install
  one (`sudo apt install openjdk-21-jre-headless`) or set `PP_JAVA` to a `java` executable.
- Plain `.xml` PP files (not the encrypted or zipped `.portfolio` format).

## Install

Download `pp-cli-<version>.zip` from the [releases](https://github.com/dlgd/pp-cli/releases), unzip it anywhere and
put the `pp-cli` folder on your PATH:

```sh
# Linux, macOS
unzip pp-cli-*.zip -d ~/.local/share
ln -s ~/.local/share/pp-cli/pp ~/.local/bin/pp
pp --version
```

```bat
rem Windows: unzip, then add the pp-cli folder to your user PATH (Settings > "Edit environment variables for your
rem account"), open a new terminal and run:
pp --version
```

`java -jar pp-cli.jar ...` works too. pp-cli contains no code of Portfolio Performance: it runs against your
installation, so a PP update needs no new pp-cli unless PP changed something pp-cli uses; `pp` then says so.

### From source

Needs a JDK 21 or newer; Gradle is downloaded by the wrapper.

```sh
git clone https://github.com/dlgd/pp-cli.git
cd pp-cli
./pp --version                       # builds on first run, rebuilds when the sources change
ln -s "$PWD/pp" ~/.local/bin/pp      # put it on your PATH
```

On Windows run `gradlew.bat assemble` once (and after changing the sources), then `pp.cmd`.

## Usage

Start with the [guide](docs/guide.md): getting started, the conventions every command shares and a tour of the
commands with example output. The [command reference](docs/commands.md) lists every argument and option; it is
generated from the built-in help, so `pp help` and `pp <command> --help` show the same in the terminal.

Give the portfolio file with `-f <file.xml>`, or once for the session with `export PP_FILE=<file.xml>`.

| | Command | Shows or does |
|---|---|---|
| Inspect | [`statement`](docs/commands.md#pp-statement) | cash balances and positions at one or more dates (PP's Statement of Assets) |
| | [`transactions`](docs/commands.md#pp-transactions) | transactions with their UUIDs |
| | [`securities`](docs/commands.md#pp-securities) | ISIN, ticker symbol, quote feed, quote range, attributes such as the TER |
| | [`filters`](docs/commands.md#pp-filters) | PP's filters (named sets of accounts) with their members |
| | [`taxonomy`](docs/commands.md#pp-taxonomy) | value and weight per category of a taxonomy, e.g. Asset Allocation |
| Analyze | [`performance`](docs/commands.md#pp-performance) | delta, TTWROR and IRR over a reporting period, per year, account or security |
| | [`net-deposits`](docs/commands.md#pp-net-deposits) | the deposits and removals behind those figures |
| | [`payments`](docs/commands.md#pp-payments) | dividends, interest, fees and taxes per period |
| | [`risk`](docs/commands.md#pp-risk) | volatility, semideviation, maximum drawdown |
| | [`ter`](docs/commands.md#pp-ter) | value-weighted TER and contract fees with their yearly cost |
| Quotes | [`quotes`](docs/commands.md#pp-quotes) | historical and latest quotes; Quote rows from a statement; quote feed tests |
| | [`backfill`](docs/commands.md#pp-backfill) | download the full quote history into a copy |
| | [`search`](docs/commands.md#pp-search) | find Yahoo ticker symbols for an ISIN or a name |
| Change | [`rebalance`](docs/commands.md#pp-rebalance) | the buys and sells that reach target shares in a securities account |
| | [`apply`](docs/commands.md#pp-apply) | apply a changes CSV to a copy |
| | [`diff`](docs/commands.md#pp-diff) | differences between two files, and a cross-entry check |
| | [`promote`](docs/commands.md#pp-promote) | back up the portfolio file and replace it with the checked copy |
| Verify | [`check`](docs/commands.md#pp-check) | consistency checks: negative balances, stale or implausible quotes, broken cross-entries |

Most commands look at all accounts; `--accounts <text,...>` narrows them to the accounts whose name contains one of
the texts, `--filter <name>` to the accounts of a PP filter. Exit codes: `0` ok, `1` usage error, `2` aborted
(nothing written), `3` problems found (`check`, `backfill`).

### A typical session

```sh
export PP_FILE=~/finance/portfolio.xml
pp statement 2025-12-31 --accounts savings             # compare with the statement
pp transactions --accounts savings --from 2025-01-01   # what is booked, with UUIDs
$EDITOR changes.csv                                    # declare the missing or wrong bookings
pp apply changes.csv -o new.xml --dry-run
pp apply changes.csv -o new.xml
pp diff new.xml                                        # only the intended accounts changed?
pp statement 2025-12-31 --accounts savings -f new.xml  # now equal to the statement?
pp promote new.xml --topic savings-2025                # with Portfolio Performance closed
pp check --accounts savings --feeds
```

All documentation is indexed in [docs/](docs/README.md): the [guide](docs/guide.md), the
[command reference](docs/commands.md), the [changes CSV reference](docs/changes-csv.md) and the
[design notes](docs/SPEC.md) (safety rules and the PP API pitfalls this tool works around).

## Use with an AI agent

Two skills teach an agent to use `pp`. They are plain Markdown in the open [Agent Skills](https://agentskills.io)
format (`SKILL.md` with a `name` and `description`), so they are not tied to one harness:

- [`skills/pp-reconcile`](skills/pp-reconcile/SKILL.md) reconciles statements (PDFs, screenshots) into a PP file:
  inventory the documents, compare at statement dates, write the changes CSV, apply to a copy, verify and, after your
  approval, promote.
- [`skills/pp-analyze`](skills/pp-analyze/SKILL.md) answers questions from the file without changing it: balances and
  net worth at any date, allocation, net deposits and earnings, cash available, rebalancing amounts, stale quotes.

To enable them, link both folders into the skills directory your agent reads (a symlink keeps them up to date with
the repository; the skills find `pp` at `../../pp`, relative to their real location):

```sh
dir=~/.agents/skills          # shared location: Codex, Gemini CLI, OpenCode and other Agent Skills clients
# dir=~/.claude/skills        # Claude Code
# dir=~/.copilot/skills       # GitHub Copilot CLI
# dir=~/.cursor/skills        # Cursor
mkdir -p "$dir"
ln -s "$PWD/skills/pp-reconcile" "$dir/pp-reconcile"
ln -s "$PWD/skills/pp-analyze" "$dir/pp-analyze"
```

On Windows, use `mklink /J` junctions; if you copy the folders instead, put `pp` on the `PATH`. Check your agent's documentation for its skills directory if it is
not listed. An agent without skill support can still follow them: tell it to read `skills/pp-reconcile/SKILL.md`
(or `pp-analyze`) before starting, or paste the file into its instructions.

Statements and portfolio files contain personal data: the skills keep intermediate files in a scratch directory and
never publish them.

## Development

```sh
./gradlew build          # compile (-Xlint:all -Werror), unit tests, jar
./gradlew networkTest    # tests calling Yahoo
./gradlew javadoc
```

| Package | Contents |
|---|---|
| `ppcli` | `Main`, `Cli` (dispatch, help, exit codes) |
| `ppcli.cli` | argument parsing, exit codes, run context (streams, clock) |
| `ppcli.command` | one class per sub-command (sealed `Command` interface) |
| `ppcli.analysis` | read-only computations returning records: statement of assets, performance, transactions, securities, diffs, consistency checks |
| `ppcli.changes` | the changes CSV: reader, row types, applier |
| `ppcli.portfolio` | access to PP: files, filters, account selection, valuation, exact lookups, cross-entry integrity, running-app detection |
| `ppcli.feed` | quote feed probing, quote downloads and Yahoo search through PP's feed classes |
| `ppcli.output` | exact decimals, number formatting, text tables, JSON |

Tests build a synthetic portfolio in code (`src/test/java/ppcli/testing/Fixtures.java`); no real data is needed or
committed. Put private test material in `testdata/private/`, which is git-ignored. See
[CONTRIBUTING.md](CONTRIBUTING.md).

## Status

Version 0.1, used for real reconciliations of insurance, brokerage and employee-savings accounts on Linux. Not supported
yet: foreign-currency bookings, encrypted `.portfolio` files.

## Disclaimer

pp-cli is a personal project, shared as is in case it is useful to others, without warranty of any kind (see the
[license](LICENSE)). It changes financial records: keep backups of your files, review every `pp diff` before `pp promote`,
and check the results against your statements. It is not financial or tax advice, and neither are the answers of the
AI skills built on it. Support is best effort.

Never attach real portfolio files, statements or figures to issues or pull requests: reproduce problems with
made-up data (see [SECURITY.md](SECURITY.md)).

## License

[Apache License 2.0](LICENSE). See [NOTICE](NOTICE): pp-cli is not affiliated with Portfolio Performance and uses the
jars of your local PP installation (EPL-1.0) at build and run time without redistributing them.
