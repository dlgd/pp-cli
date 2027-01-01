# Changelog

All notable changes to this project are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses [Semantic Versioning](https://semver.org).

## [Unreleased]

### Changed (breaking)
- Commands, options, output and the changes CSV use the words of the Portfolio Performance app, one word per
  concept (deposit account, securities account, filter, quote, net deposits, earnings, delta, without
  classification). Commands renamed: `report` → `statement`, `alloc` → `taxonomy`, `txns` → `transactions`,
  `groups` → `filters`, `fees` → `ter`, `perf` → `performance`, `flows` → `net-deposits`, `income` → `payments`,
  `prices` → `quotes`, `lookup` → `search`, `solve` → `rebalance`, `cmp` → `diff`, `install` → `promote`;
  `feed-test` became `pp quotes --test-feeds`. Old names are unknown commands.
- The portfolio file is an option, `-f, --file <file.xml>`, defaulting to the `PP_FILE` environment variable.
  `apply` and `backfill` write the copy given with `-o, --output`; `promote <new.xml>` replaces the `-f` file;
  `diff <after.xml>` compares with the `-f` file (or takes both files).
- Accounts are selected with `--accounts <text,...>` (name substrings) or `--filter <name>` (a PP filter); without
  them, every command looks at all accounts. This replaces the positional `<filter>` / `<filter|group>`.
- `--format table|json|csv|changes` replaces `--json`, `--csv` and `--as-changes`; `--per` replaces `--by` and
  `--every`; `pp check --date` and `--negative-tolerance` replace `--as-of` and `--min-negative`; `pp payments
  --per-security` replaces `--securities`; `pp taxonomy <name> --without-classification` replaces
  `--taxonomy <name> --unassigned`; `pp rebalance --date d --format changes` prints the CSV instead of
  `--changes out.csv`.
- Changes CSV columns follow PP's CSV import: `Cash Account`, `Securities Account`, `Offset Account`, `Filter`,
  `Security Name`, `Ticker Symbol`, `Quote Feed` replace `Owner`, `Cash`, `Security`, `Ticker`, `Feed`; row types
  `Filter`, `SetFilter`, `Quote`, `DeleteQuote` replace `Group`, `SetGroup`, `Price`, `DeletePrice`. A value in a
  column the row type does not use aborts. Files with the old columns or type names are rejected.
- `pp quotes --import` reads the quote from the `Quote` column only (`Price` and `Value` are no longer read).
- Output and JSON follow the same words, e.g. `DEPOSIT ACCOUNT` / `SECURITIES ACCOUNT` in `pp diff`, the
  `net deposits` and `delta` columns of `pp performance`, JSON keys `netDeposits`, `delta`, `entries`,
  `securitiesAccounts`, `depositAccounts`, `offsetAccount`, `semideviation`, `maxDrawdownDuration`,
  `withoutClassification`, and `date` in `pp check`.

### Added
- Portfolio Performance installed by the AUR package `portfolio-performance-bin` (`/opt/portfolio-performance-bin`) is
  found without setting `PP_PLUGINS`.
- [docs/guide.md](docs/guide.md): getting started, conventions and a tour of the commands with example output;
  [docs/commands.md](docs/commands.md): the reference of every command, generated from its help by
  `./gradlew generateDocs` (a test fails when it is out of date); [docs/README.md](docs/README.md) indexes them.
- `-h, --help` on every command (anywhere on the command line), `-V` for `--version`, grouped `pp help`, and
  examples in each command's help.
- "Did you mean" suggestions for mistyped commands and options; short options `-f`, `-o`, `-n` (`--dry-run`), `-y`
  (`--yes`); `--` ends the options. Giving an option twice is an error.
- `pp quotes --held` and `pp transactions`/`performance`/`net-deposits`/`risk`/`check` without a selection (all
  accounts).

The entries below use the command names of the time.

### Added
- `AGENTS.md`: project instructions for coding agents (Codex, Cursor, Copilot, Gemini CLI, Claude Code, ...).

### Changed
- The skills are documented as harness-neutral [Agent Skills](https://agentskills.io): the README explains how to
  enable them in several agents, and the skills say "scratch directory" instead of a harness-specific term.
- Output lines end with `\n` on every platform; piped output is UTF-8 (a terminal keeps its own encoding).
- `pp install` copies the new file next to the real one and moves it into place, so the real file is never
  half-written; on Windows, a file held open by a sync client or antivirus is retried for 5 seconds.
- Java 24+: the JDK's `sun.misc.Unsafe` warnings caused by PP's XStream are silenced.
- `pp txns` lists each account's own side of a cross-entry: a deposit account now shows the cash side of its buys
  and sells, the receiving account of a transfer its `TRANSFER_IN` row (`pp txns "Cash A,Depot"` lists a buy twice,
  once per side, with different UUIDs). `Edit` and `Delete` rows accept the UUID of either side.

### Added
- Windows and macOS support. `pp-cli.jar` now starts with a small bootstrap that finds Portfolio Performance itself
  (usual install folders per platform, the PP whose bundled Java runs it, or `PP_PLUGINS`) and loads its jars, so
  `java -jar pp-cli.jar` works anywhere. New `pp.cmd` launcher for Windows; `pp` is now POSIX sh (no bash or GNU
  tools needed). Both prefer PP's bundled Java (`PP_JAVA` overrides).
- Release archive `pp-cli-<version>.zip` (jar, launchers, docs, skills) on GitHub releases: no JDK or build needed.
- A PP update that breaks pp-cli is reported as a version mismatch naming both versions instead of a stack trace.
- `;`-separated CSVs as Excel writes them in French or German, with decimal commas in numeric columns.
- `pp --classpath`: PP's jars, for one-off programs against PP's API.
- CI on Linux, Windows and macOS, and weekly against the latest PP release.
- `pp groups <xml> [--json]`: PP's groups of accounts (custom filters) in menu order, with their members (deposit or
  securities account, trimmed name, weight when not 100%); a member whose account no longer exists shows its UUID.
  Gives the exact names `pp report`, `--liquidity`, `perf`, `flows`, `income` and `risk` take.
- `SetAccount` changes-CSV row: `Owner` = deposit or securities account, `Target` = `contractFee=0.6%` (empty
  clears) stores a yearly contract fee in a user-defined percentage attribute "Contract fee", created when missing.
  `pp fees` reads the stored rates, includes deposit accounts that have one (e.g. a euro fund) with their balance and
  cost, and `--contract-fees` (now also for deposit accounts; `0%` drops one) overrides them. `pp cmp` reports
  account attribute changes.
- `pp perf --by account|security`: the performance of each selected account on its own, or of each security traded
  in the selection (PP's security performance), over the whole range, then the whole selection. `pp perf` warns when
  the net of `pp flows` for the same selection and range differs from PP's transfers.
- `pp check --min-negative x`: ignores deposit accounts whose balance never fell below -x (rounding blips); a price
  jump close to a usual split ratio (2:1 .. 1000:1, or reverse, within 5%) that the next price does not undo comes
  with the `Split` row that would book it.
- `pp report --liquidity "group;group"`: per date, the selection split by groups (e.g. freely usable vs locked
  money): cash, securities, total and share of each, plus the selected accounts in none of them.
- `SetSecurity` sets or clears security attributes by the key `pp securities --attributes` shows (`ter=0.29%`,
  `managementFee`, `vendor`, user-defined ones by name); percentages need a `%` sign. `pp cmp` reports attribute
  changes.
- `pp fees --contract-fees "name=0.6%;..."`: contract fees per securities account (e.g. an assurance-vie's yearly
  management fee) with their yearly cost and the total; `pp fees --as-changes` drafts `SetSecurity` rows with a
  `ter=?%` placeholder for the held securities without a TER.
- `pp prices <xml> <security> --set yyyy-mm-dd=price[;...]` and `--import prices.csv` (columns `Date`, `Price` or
  `Value`, optional `Security`): `Price` rows of a changes CSV for manual prices (SCPI, unlisted funds), with the
  stored price before each date on stderr.
- `pp prices <xml> <filter> --invalid`: only the prices `pp check` flags as `price-date` (before 1900 or after
  today), across all matching securities (`""` = all); with `--as-changes`, `DeletePrice` rows removing them in bulk
  (`to=1899-12-31` and/or `from=<tomorrow>` per security).
- `pp alloc --unassigned`: only the lines not (fully) assigned to a category, with their total; with `--as-changes`
  as `SetClassification` rows (taxonomy by id, category to fill in, missing weight of partly assigned lines).
- `SetClassification` row in the changes CSV: assigns a security or a deposit account to a category of a taxonomy
  (by id, name or path), replacing its assignments or setting one weight; `pp cmp` reports assignment changes.
- `pp risk <xml> <filter|group> [--from d] [--to d] [--by year|quarter|month]`: volatility and semi-deviation (as
  PP shows them and annualized), maximum drawdown with its peak and trough dates, longest drawdown and longest
  recovery, from PP's `PerformanceIndex` of the selection.
- `pp report --every year|quarter|month --from d [--to d]`: a time series of the opening date and each calendar
  period end, instead of listing dates; `--totals` prints one line per date (cash, securities, total). `--by quarter`
  for `pp perf`, `pp flows` and `pp income`.
- `pp income <xml> [filter|group] [--from d] [--to d] [--by year|month] [--securities]`: dividends, interest, fees
  and taxes per period from PP's performance snapshot (the earnings, fees and taxes of `pp perf`), earnings gross of
  what is withheld; `--securities` splits them per security over the whole range.
- `pp perf <xml> <filter|group> [--from d] [--to d] [--by year|month]`: performance of an account selection or group
  with PP's own engine (the figures of Reports -> Performance): start and end value, net transfers, earnings, fees,
  taxes, absolute gain, TTWROR and IRR, per calendar year or month and for the whole range.
- `pp flows <xml> <filter|group> [--from d] [--to d] [--by year|month]`: the money crossing the boundary of a
  selection (deposits, removals, deliveries, and transfers, buys, sells and security income whose other side is
  outside it), signed, with UUID and other side; moves between selected accounts are internal. Its net equals the
  transfers of `pp perf`.
- `pp securities --attributes`: security attributes (TER, management and acquisition fees, vendor, user-defined
  ones) by id or, for user-defined types, by name; `pp fees <xml> [filter] [--date d]`: value-weighted TER per
  securities account and overall, with the yearly cost and the held lines without a TER.
- `pp alloc <xml> [filter] --taxonomy <name> [--date d]`: value and weight per category of a PP taxonomy (e.g.
  "Asset Classes", "Regions (MSCI)"), with cash accounts under their assigned category and partial assignments
  respected; lists the price dates used and warns about unassigned securities and accounts.
- Commands `report`, `txns`, `securities`, `prices`, `solve`, `apply`, `cmp`, `backfill`, `check`, `feed-test`, `lookup`, `install`, `help`.
- Changes CSV with transaction rows (buy, sell, cash, dividend, deliveries, transfers), prices, security creation and
  attribute changes, and `Edit`/`Delete` of existing transactions by UUID.
- `Split` row in the changes CSV: books a stock split like PP's wizard (shares, earlier prices, split event), with a
  guard against booking it twice; `pp cmp` reports split events.
- `DeletePrice` row in the changes CSV: deletes a security's price at one date or every price in a date range
  (needs `--yes`).
- `pp check` checks price histories: prices dated before 1900 or after the as-of date, jumps above `--max-jump`
  (default ×5/÷5) not explained by a split event, gaps above `--max-gap-days` (default 30) while held.
- `pp prices`: price history and latest quote of matching securities, as text, JSON, CSV or changes-CSV `Price`
  rows (`--as-changes`).
- `pp backfill`: downloads the full price history from a security's feed (Yahoo: all daily data, else weekly) and
  adds the missing dates to a copy, after checking that stored and downloaded prices agree on the shared dates.
- `Account` and `Portfolio` rows in the changes CSV: create a deposit account (currency in `Note`) or a securities
  account with its reference account; they run before all other rows, so one CSV can open an account and fill it.
- `Group` and `SetGroup` rows in the changes CSV: create a group of accounts (PP's custom filters, optionally placed
  after an existing one) or add/remove its members; `pp cmp` reports group changes and `pp report` accepts a group
  name as its filter.
- `pp lookup --check` shows each ticker's history size, ranks tickers with a daily history first and marks those
  returning only the latest quote as `latest-only`, with a warning; `pp backfill` warns and exits with code 3 when a
  security gets at most one price for a range longer than a week.
- `pp solve`: the buys and sells that bring a securities account to target units (`Security,Shares` CSV) at a
  date's prices, with the net cash; `--changes` writes them as a changes CSV with a balancing `Fees`/`FeeRefund` row.
- `pp backfill --source ft`: daily history from FT Markets by `<ISIN>:<currency>`, for funds whose Yahoo tickers
  only have the latest quote; prices have 2 decimals and the security's feed is left unchanged.
- `--json` output on every read command.
- Agent skills `skills/pp-reconcile` (reconcile statements into a file) and `skills/pp-analyze` (read-only
  figures for investment decisions).
- Gradle build, JUnit tests on a synthetic portfolio.
- Apache License 2.0.
