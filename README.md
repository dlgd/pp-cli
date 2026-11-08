# pp-cli

Inspect, change and verify [Portfolio Performance](https://www.portfolio-performance.info) files from the command
line, with PP's own engine, so the numbers match the app to the cent.

`pp` lets you (or an AI agent) reconcile a portfolio against bank, broker or insurer statements without clicking
through the UI: read balances and positions at any date, list transactions, declare corrections in one reviewable
CSV, apply them to a copy, diff, health-check, test quote feeds and finally install the result with a backup.

```console
$ pp report portfolio.xml "PEA,Broker cash" 2025-12-31
== 2025-12-31
  [cash]  Broker cash      1250.00
  [sec ]  PEA             48210.37
         MSCI World ETF   120.0000  price=401.7531  (2025-12-31)  value=48210.37
  TOTAL                   49460.37
```

> pp-cli is an independent project, not affiliated with Portfolio Performance. It runs against the PP installation on
> your machine and does not ship any of PP's code.

## Features

- **Same engine as the app**: files are loaded and saved with PP's `ClientFactory`, valued with PP's snapshots, and
  quotes fetched with PP's feeds.
- **Changes as data**: new accounts and securities accounts, groups of accounts, contract fees, buys, sells, deposits, dividends, transfers, prices
  (added or deleted), splits, new securities, attribute fixes, taxonomy assignments, edits and deletions are rows of a
  [changes CSV](docs/changes-csv.md). No hand-written code, no XML editing.
- **Safe by default**: the input file is never written; every lookup must match exactly one object; runs are atomic;
  re-applying a CSV is caught by a duplicate guard; edits and deletions need `--yes`; the real file is only replaced
  by `pp install`, which refuses while PP is running and keeps a dated backup.
- **Readable by humans and machines**: aligned text by default, `--json` on every read command, meaningful exit codes.
- **Agent-ready**: ships two [Agent Skills](https://agentskills.io) on top of `pp`, usable from any coding agent:
  [`pp-reconcile`](skills/pp-reconcile/SKILL.md), a complete reconciliation workflow, and
  [`pp-analyze`](skills/pp-analyze/SKILL.md), read-only figures for investment decisions.

## Requirements

- Linux, Windows or macOS. Linux is used daily; Windows and macOS pass the automated tests but have seen little real
  use yet: reports are welcome.
- [Portfolio Performance](https://www.portfolio-performance.info) installed. pp-cli finds it in the usual install
  folders (`%LOCALAPPDATA%\Programs\PortfolioPerformance` on Windows, `/Applications/PortfolioPerformance.app` on
  macOS, `~/.local/share/portfolio` or `/opt/portfolio` on Linux); otherwise set `PP_PLUGINS` to the `plugins`
  folder of your installation.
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

```
pp report     <xml> <filter|group> [date ...] [--every year|quarter|month --from d] [--totals | --liquidity "g1;g2"]   balances and positions (with price dates)
pp alloc      <xml> [filter] --taxonomy <name> [--date d] [--unassigned [--as-changes]]   value and weight per taxonomy category
pp txns       <xml> <filter> [--from d] [--to d] [--security s]   transactions with UUIDs
pp securities <xml> [filter] [--held] [--attributes]    identifiers, feed, price range, TER and other attributes
pp groups     <xml> [--json]                            groups of accounts (PP's custom filters) with their members
pp fees       <xml> [filter] [--date d] [--contract-fees "name=0.6%"] [--as-changes]   TER and contract fees per account
pp perf       <xml> <filter|group> [--from d] [--to d] [--by year|quarter|month|account|security]   gain, TTWROR and IRR
pp flows      <xml> <filter|group> [--from d] [--to d] [--by year|quarter|month]   contributions and withdrawals of a selection
pp income    <xml> [filter|group] [--from d] [--to d] [--by year|quarter|month] [--securities]   dividends, interest, fees, taxes
pp risk      <xml> <filter|group> [--from d] [--to d] [--by year|quarter|month]   volatility, semi-deviation, max drawdown
pp prices     <xml> <security> [--from d] [--to d] [--invalid] [--csv|--as-changes]   price history and latest quote
pp prices     <xml> <security> --set d=price;d=price | --import prices.csv   Price rows for pp apply
pp solve      <xml> <portfolio> <date> <targets.csv> [--changes out.csv]   buys/sells that reach target units
pp apply      <in.xml> <out.xml> <changes.csv> [--dry-run] [--yes]   apply a changes CSV to a copy
pp cmp        <before.xml> <after.xml> [--brief]        diff by UUID + cross-entry integrity
pp check      <xml> [filter] [--as-of d] [--min-negative x] [--feeds]   health check, incl. price history (exit 3 on findings)
pp backfill   <in.xml> <out.xml> <security> [--source ft] [--from d] [--to d] [--overwrite] [--dry-run]   full price history
pp feed-test  <xml> [filter] [--held]                   test PP's quote feeds
pp lookup     <ISIN|name> ... [--check]                 find Yahoo tickers (--check flags latest-only ones)
pp install    <new.xml> <real.xml> --topic <slug>       back up and replace the real file
pp help [command]
```

`<filter>` is a comma-separated list of case-insensitive substrings of account, portfolio or security names. Read
commands accept `--json`. Exit codes: `0` ok, `1` usage error, `2` aborted (nothing written), `3` `check` found
problems or `backfill` got no history.

### A typical session

```sh
pp report portfolio.xml savings 2025-12-31            # compare with the statement
pp txns portfolio.xml savings --from 2025-01-01       # what is booked, with UUIDs
$EDITOR changes.csv                                   # declare the missing / wrong bookings
pp apply portfolio.xml /tmp/new.xml changes.csv --dry-run
pp apply portfolio.xml /tmp/new.xml changes.csv
pp cmp portfolio.xml /tmp/new.xml                     # only the intended accounts changed?
pp report /tmp/new.xml savings 2025-12-31             # now equal to the statement?
pp install /tmp/new.xml portfolio.xml --topic savings-2025   # with PP closed
pp check portfolio.xml savings --feeds
```

See [docs/changes-csv.md](docs/changes-csv.md) for the CSV reference and [docs/SPEC.md](docs/SPEC.md) for the design,
the safety rules and the PP API pitfalls this tool works around.

## Use with an AI agent

Two skills teach an agent to use `pp`. They are plain Markdown in the open [Agent Skills](https://agentskills.io)
format (`SKILL.md` with a `name` and `description`), so they are not tied to one harness:

- [`skills/pp-reconcile`](skills/pp-reconcile/SKILL.md) reconciles statements (PDFs, screenshots) into a PP file:
  inventory the documents, compare at statement dates, write the changes CSV, apply to a copy, verify and, after your
  approval, install.
- [`skills/pp-analyze`](skills/pp-analyze/SKILL.md) answers questions from the file without changing it: balances and
  net worth at any date, allocation, contributions and income, cash available, rebalancing amounts, stale prices.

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
| `ppcli.analysis` | read-only computations returning records: balances, transactions, securities, diffs, health checks |
| `ppcli.changes` | the changes CSV: reader, row types, applier |
| `ppcli.portfolio` | access to PP: files, valuation, exact lookups, cross-entry integrity, running-app detection |
| `ppcli.feed` | quote feed probing and Yahoo lookup through PP's feed classes |
| `ppcli.output` | exact decimals, number formatting, text tables, JSON |

Tests build a synthetic portfolio in code (`src/test/java/ppcli/testing/Fixtures.java`); no real data is needed or
committed. Put private test material in `testdata/private/`, which is git-ignored. See
[CONTRIBUTING.md](CONTRIBUTING.md).

## Status

Version 0.1, used for real reconciliations of insurance, brokerage and employee-savings accounts on Linux. Not supported
yet: foreign-currency bookings, encrypted `.portfolio` files.

## Disclaimer

pp-cli is a personal project, shared as is in case it is useful to others, without warranty of any kind (see the
[license](LICENSE)). It changes financial records: keep backups of your files, review every `pp cmp` before `pp install`,
and check the results against your statements. It is not financial or tax advice, and neither are the answers of the
AI skills built on it. Support is best effort.

Never attach real portfolio files, statements or figures to issues or pull requests: reproduce problems with
made-up data (see [SECURITY.md](SECURITY.md)).

## License

[Apache License 2.0](LICENSE). See [NOTICE](NOTICE): pp-cli is not affiliated with Portfolio Performance and uses the
jars of your local PP installation (EPL-1.0) at build and run time without redistributing them.
