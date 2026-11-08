# pp-cli — design and specification

`pp` inspects, changes and verifies [Portfolio Performance](https://www.portfolio-performance.info) (PP) XML files
from the command line, using PP's own jars. It is meant for humans in a terminal and for AI agents (see
[`skills/pp-reconcile`](../skills/pp-reconcile/SKILL.md) and [`skills/pp-analyze`](../skills/pp-analyze/SKILL.md)).

## 1. Goals and non-goals

**Goals**
- One entry point `pp <command> ...` covering read, change, compare, quote-feed checks and safe replacement of the
  portfolio file.
- Read and write **exactly like PP**: same `ClientFactory`, same valuation snapshots, same quote feeds, so numbers
  match the UI to the cent.
- All changes declared in **one reviewable CSV** ([changes-csv.md](changes-csv.md)), so routine work needs no code.
- Safe by default: only `pp promote` writes the portfolio file, aborts on ambiguity, refuses to replace the file while
  PP is running.
- Output easy to read for a human *and* an LLM: aligned text by default, `--format json` on every read command.
- PP's own vocabulary (deposit account, securities account, filter, quote, net deposits, earnings, delta...), so what
  `pp` prints can be found in the app under the same name.

**Non-goals**
- No GUI, no tax simulation, no analytics beyond what reconciliation needs.
- No encrypted or zipped `.portfolio` files: plain `.xml` only (with or without XStream id attributes).
- No own XML parser. The XML uses XStream nested references and cross-entries link both sides of a booking; editing
  it by hand corrupts files.

Prior art: [`ma4nn/pp-terminal`](https://github.com/ma4nn/pp-terminal) (Python, read-only, own parser). Not used as a
base because it cannot write and does not use PP's engine. Its `validate` idea lives on in `pp check`.

## 2. Runtime and build

- Java 21 (Linux, Windows, macOS). PP is not on Maven Central: the build compiles against the jars of the local PP
  installation (`PP_PLUGINS`, else the platform's usual install folder), which are never copied or redistributed.
- Classpath: the **highest** `name.abuchen.portfolio_<version>.jar` (several versions can coexist after updates) plus
  every other jar of the folder except other core versions, `*.ui_*`, `bootstrap` and `pdfbox`. Gson and commons-csv
  come from the same folder, so pp-cli has no third-party runtime dependency of its own.
- Gradle (wrapper) builds `build/libs/pp-cli.jar`; `./gradlew distZip` the release archive (jar, launchers, docs,
  skills), published by `.github/workflows/release.yml` on a `v*` tag. The manifest records the PP core version
  compiled against (`PP-Core-Version`).
- Start-up (`ppcli.boot`, JDK only, no PP class): `Boot` finds the plugins folder (`PpInstall`: `PP_PLUGINS`, else
  the folder of the bundled Java running it, else the platform's usual install folders), builds the classpath above
  in a class loader of its own with the jar itself, and runs `ppcli.Main`. A `LinkageError` (PP changed an API
  pp-cli uses) is reported as a version mismatch naming both versions. It drops PP's harmless OSGi warnings from
  stderr. On Java 24+ it restarts once with `--sun-misc-unsafe-memory-access=allow` (unknown to Java 21) to silence
  the JDK's warnings about XStream's use of `sun.misc.Unsafe`, which bypass `System.err`. `pp --classpath` prints the
  classpath for one-off programs.
- Launchers: `pp` (POSIX sh) and `pp.cmd` run the jar next to them (release) or `build/libs/pp-cli.jar` (checkout;
  `pp` rebuilds it when sources changed, `pp.cmd` only when missing) with `PP_JAVA`, else PP's bundled Java
  (`plugins/name.abuchen.zulu.jre.*/jre`), else `JAVA_HOME`, else `java` on the PATH.
- Output: `println` ends lines with `\n` on every platform; stdout/stderr are UTF-8 except on an interactive terminal,
  which gets its own encoding (Windows console code page). Files are replaced by a move in the same folder, atomic
  where supported, retried for 5 s when Windows reports the target in use (antivirus, indexer, sync clients).
- Tests: JUnit 6 on synthetic files (`./gradlew test`); tests calling Yahoo are tagged `network`
  (`./gradlew networkTest`).

## 3. Commands

The command guide with examples is [usage.md](usage.md); `pp <command> --help` prints the arguments and options of a
command. Conventions:
- The portfolio file is `-f, --file <file.xml>`, default the environment variable `PP_FILE`; only `pp promote` writes
  it. Commands that write produce a copy given with `-o, --output <out.xml>`, which must differ from the portfolio file.
- Selecting accounts (statement, transactions, taxonomy, performance, net-deposits, payments, risk, ter, check):
  `--accounts <text,...>` = comma-separated, case-insensitive substrings of deposit and securities account names;
  `--filter <name>` = the members of a PP filter (exact trimmed name, see `pp filters`); the two are exclusive, and
  neither selects all accounts. A selection matching no account aborts.
- Selecting securities (securities, quotes, backfill): a positional `[<securities>]`, comma-separated,
  case-insensitive substrings of security names, ISINs and ticker symbols (default: all); `pp transactions` takes
  `--securities <text,...>`.
- Dates are `yyyy-mm-dd`; the default date is today. `--from`/`--to` bound a reporting period, `--date` is a single
  valuation date, `--per year|quarter|month` splits a period by calendar period (some commands also take
  `--per account|security`).
- `--format table|json|csv|changes` (each command offers a subset; default `table`): `json` gives the same fields,
  machine-readable, with exact decimals; `changes` prints rows of a changes CSV for `pp apply` on stdout (redirect
  with `>`), never writing anything itself.
- `-h, --help` on every command, `-V, --version` for pp and PP. Repeating an option that takes a value is a usage
  error. The pp 0.1 command names (`report`, `alloc`, `txns`, `groups`, `fees`, `perf`, `flows`, `income`, `prices`,
  `lookup`, `solve`, `cmp`, `install`, `feed-test`) abort with a usage error naming the new command.
- Exit codes: `0` ok, `1` usage error, `2` validation error/abort (nothing written), `3` `check` found problems or
  `backfill` got at most one quote for a security over a range longer than a week.
- Money is printed with 2 decimals, shares with 4 (8 with `--precise`), quotes with 4.

| Command | Purpose |
|---|---|
| `statement [date ...] [--per year\|quarter\|month --from d [--to d]] [--totals \| --liquidity f1;f2]` | PP's Statement of Assets per date: balance of the selected deposit accounts, positions of the selected securities accounts (shares, quote **and its date**, value), totals. `--per` replaces the dates by a time series: `--from`, each calendar period end after it, and `--to` (default today). `--totals` prints one line per date: cash, securities, total. `--liquidity "f1;f2"` prints instead, per date, the selection split by these filters (exact names): cash, securities, total and share of each, then `(in no filter)`; an account in several filters counts in each, with a warning. |
| `taxonomy <name\|id> [--date d] [--without-classification [--format changes]]` | Value and weight per top-level category of a PP taxonomy at the end of the date (default today), grouped by PP's `GroupByTaxonomy` over a client holding only the selected deposit and securities accounts: deposit accounts count under their assigned category, partial assignments split a line's value. Each category lists its lines (assigned percentage, quote date, value, weight of the total), then the number of lines per quote date. Values assigned to no category go to `(without classification)` and are warned about on stderr; `--without-classification` lists only them (with the taxonomy id) and `--format changes` prints them as `SetClassification` rows with the category to fill in. The taxonomy is matched by id or exact name; when several share the name, only those with assignments are candidates, and an ambiguity aborts with their ids. |
| `transactions [--from d] [--to d] [--securities s]` | Transactions of the selected accounts sorted by date: account, type, security, shares, amount, currency, account of the other side (`x:`), note and **UUID**. Each account lists its own side of a cross-entry (the cash side of a buy, both sides of a transfer), so a buy appears twice, with two UUIDs, when both accounts are selected; `Edit`/`Delete` accept either UUID. |
| `securities [securities] [--held] [--attributes]` | Name, ISIN, ticker symbol, WKN, quote feed, number of historical quotes, first/last quote, latest quote, retired; `--held` adds shares held today; `--attributes` adds the security attributes (logos left out) keyed by id for PP's built-in types (`ter`, `managementFee`, `acquisitionFee`, `aum`, `vendor`) and by name for user-defined ones (whose id is a UUID); percentages are fractions in JSON. |
| `performance [--from d] [--to d] [--per year\|quarter\|month\|account\|security]` | Performance of the selection from PP's `PerformanceIndex` and `ClientPerformanceSnapshot` on a `PortfolioClientFilter` of the selection, as in Performance → Calculation: start/end value (end-of-day at the opening date, so a year runs from the previous 31 December), net deposits, earnings, fees, taxes, delta, TTWROR (and annualized from a year), IRR. Default period: the day before the first transaction .. today. `--per year\|quarter\|month` adds one row per calendar period; the total row is computed on the whole period. `--per account` gives one row per selected account, each filtered on its own (its transfers with the other selected accounts become deposits and removals, so the deltas add up to the selection's); `--per security` one row per security traded in a selected securities account, from a `ClientSecurityFilter` of the selection (PP's Security Performance: buys, sells and paid-out dividends are its deposits and removals). PP's warnings go to stderr, and a warning when the total of `net-deposits` differs from the net deposits. |
| `net-deposits [--from d] [--to d] [--per year\|quarter\|month]` | PP's Net Deposits of the same selection: deposits, removals, deliveries and the transfers, buys and sells whose other side is outside the selection, plus earnings, taxes and fees of securities not held by a selected securities account (PP's filter converts them to deposits/removals). Signed amounts in the base currency, with UUID and other side; `--per` prints totals per period. Period `(from, to]`, like PP. Its total equals the net deposits of `performance` for the same selection and period (tested). |
| `payments [--from d] [--to d] [--per year\|quarter\|month] [--per-security]` | PP's Payments per period, from PP's `ClientPerformanceSnapshot` on the same filter as `performance`: dividends (earnings linked to a security, gross of the taxes and fees withheld), interest (the other earnings, net of interest charges), earnings, fees and taxes (including those of buys and sells) and net = earnings − fees − taxes. Its earnings, fees and taxes equal `performance`'s (tested). `--per-security` lists them per security over the whole period, plus a line for those not linked to a security. |
| `risk [--from d] [--to d] [--per year\|quarter\|month]` | From the `PerformanceIndex` of the same filter as `performance`: TTWROR, PP's volatility and semideviation (`Risk.Volatility`: standard deviation of the daily log returns on trading days while invested, scaled to the period by √n) and the same scaled to a year by √(365.25 / days), PP's maximum drawdown of the TTWROR index with its peak..trough interval, longest drawdown duration and longest recovery time (`Risk.Drawdown`). `--per` adds a row per period; the total is computed on the whole period. |
| `filters` | PP's filters (`client-filter-definitions`, the app's *Filter* menu) in menu order: trimmed name (as `--filter` and `--liquidity` take it), UUID, then each member in stored order: `DEPOSIT ACCOUNT` or `SECURITIES ACCOUNT`, trimmed name, weight when not 100% (JSON: fraction, null for 100%). A member UUID that matches no account is listed as `MISSING` with the UUID as name (PP ignores it). |
| `ter [--date d] [--contract-fees name=x%;...] [--format changes]` | Per selected securities account and overall, at the end of the date (default today): value of the held securities, value of those with a TER attribute, TER weighted by value over the latter, yearly cost (Σ value × TER) and the number of lines without a TER; then those lines, largest first, warned about on stderr. Contract fees (a yearly rate on an account's value) are read from the account's "Contract fee" attribute (`SetAccount` rows store it): contract rate, contract cost and total cost per year. Selected deposit accounts are included only when they have a contract fee, with their balance and its cost (the total value includes them; the TER columns do not). `--contract-fees` gives rates per deposit or securities account (exact names) that replace the stored ones (`0%` drops one). `--format changes` prints the securities without a TER as `SetSecurity` rows with `ter=?%`, a placeholder that aborts `apply` until replaced. |
| `quotes [securities] [--held] [--from d] [--to d] [--invalid] [--format table\|json\|csv\|changes]` | Historical quotes (date, quote) of the matching securities, plus the latest quote apart. `--format csv` gives exact quotes with a `Kind` column (`quote`/`latest`); `--format changes` gives the historical quotes as `Quote` rows of a changes CSV, ready for `pp apply`. `--invalid` keeps only the quotes dated before 1900 or after today (`check`'s `quote-date`) and the securities that have some; with `--format changes` it prints one `DeleteQuote` row per security and side (`to=1899-12-31`, `from=<tomorrow>`) instead. |
| `quotes [securities] --set d=q;d=q \| --import f.csv` | Prints `Quote` rows of a changes CSV: `--set` for the one matching security; `--import` from a CSV with `Date` and `Quote` (or `Value`) columns and optionally `Security` (ISIN, ticker symbol or exact name; rows without one need the securities argument to match exactly one security), other columns ignored. Quotes must be positive. The stored quote on or before each date goes to stderr. Never writes the PP file. |
| `quotes [securities] [--held] --test-feeds` | Calls PP's quote feeds (`getHistoricalQuotes`, `getLatestQuote`) sequentially for each matching security with an online quote feed; reports OK/FAIL, counts, last quote and errors. Never writes. |
| `rebalance <securities account> <targets.csv> [--date d] [--format changes]` | Targets CSV `Security,Shares` (security by ISIN, ticker symbol or exact name). Per target: shares held at the end of the date (PP's snapshot), delta, the historical quote of the date or the last before it (warned), `Buy`/`Sell` and its value rounded half-up to cents; then sells, buys and net cash (sells − buys) on the reference account. Securities without a target are untouched. `--format changes` prints the trades as a changes CSV plus a `Fees` (net cash > 0) or `FeeRefund` (< 0) row on the reference account that keeps the cash unchanged, preceded by a comment. Never writes the PP file. |
| `apply <changes.csv> -o <out>` | Applies a changes CSV (section 4) to a copy. `--dry-run`/`-n`, `--yes`/`-y` (Edit/Delete/Split/DeleteQuote), `--allow-duplicates`, `--currency`. |
| `diff [<before>] <after>` | Diff matched **by UUID** (`<before>` defaults to the portfolio file): per deposit and securities account the added/removed/modified transactions, account attribute changes (`~ DEPOSIT ACCOUNT name: contractFee  -> 0.6%`), filters added/removed/renamed and their members, taxonomies added/removed and changed assignments per security or deposit account, security additions and attribute changes (including split events and attributes such as the TER), quote rows, cross-entry integrity of `<after>`. `--brief` gives counts. |
| `backfill [securities] -o <out> [--source feed\|ft] [--from d] [--to d] [--overwrite] [--dry-run]` | Downloads the full history from each matching security's quote feed (or from FT Markets with `--source ft`, see section 6) and adds a quote for every missing date to a copy. Stored quotes are kept unless `--overwrite`. First compares stored and downloaded quotes on the shared dates (how many match within 0.01%, or at the source's decimals when it rounds, as FT does; worst difference) and aborts when more than 1% differ. A security that gets at most one quote over a range longer than a week (Yahoo ticker symbols with only the latest quote) is reported with a warning and exit code 3, after writing what was fetched. |
| `search <ISIN\|name> ... [--check]` | Yahoo ticker symbol search through PP's `YahooSearchProvider`; `--check` fetches each symbol's history through PP's Yahoo quote feed: count and last 5 closes, symbols with a daily history first, those returning at most one quote marked `latest-only` and warned about on stderr. Needs no portfolio file. |
| `promote <new> --topic <slug>` | Refuses while PP runs; checks `<new>` loads; backs the portfolio file up to `<name>.<date>.pre-<slug>.xml` next to it (never overwriting: `-2`, `-3`…); replaces it with `<new>`; prints the brief diff. |
| `check [--date d] [--stale-days n] [--max-jump x] [--max-gap-days n] [--negative-tolerance x] [--feeds]` | Consistency checks: negative deposit account balances (below −x with `--negative-tolerance`, default 0) or shares on any date, held securities with a stale quote, no online quote feed or no ISIN, cross-entry mismatches, optionally failing quote feeds. Historical quotes of every security traded in a selected securities account: quotes dated before 1900 or after the date (`quote-date`), day-to-day jumps above ×x or below ÷x (default 5) without a split event in between (`quote-jump`), gaps of more than n days (default 30) while held (`quote-gap`); each reported with count and first/last date and value. A jump within 5% of a split ratio (2, 3, 4, 5, 8, 10, 20, 25, 50, 100, 200, 250, 500, 1000, forward or reverse) that the next quote does not jump back from is followed by the `Split` row (ex-date = date of the first quote after the jump) that would book it. |

## 4. Changes CSV

See [changes-csv.md](changes-csv.md). In short: one row per change, applied in file order (`Account` and `Portfolio`
rows first), atomically; columns named like PP's CSV import (`Cash Account` = a deposit account, `Securities Account`,
`Offset Account`, `Filter`, `Security Name`, `Ticker Symbol`, `Quote Feed`...), a value in a column the row type does
not use aborts; `Filter`/`SetFilter` rows edit PP's filters; `SetAccount` rows store an account's contract fee;
`SetClassification` rows assign securities and deposit accounts to taxonomy categories; securities resolved by ISIN,
then ticker symbol, then exact name, and every lookup must match exactly one object. The pp 0.1 layout (`Owner`,
`Cash`, `Security`, `Ticker`, `Feed`; types `Group`, `SetGroup`, `Price`, `DeletePrice`) is still read with a
deprecation warning.

## 5. Safety rules (enforced in code)

- `apply` and `backfill` never write the portfolio file; `-o <out>` must differ from it (canonical paths).
- `apply` saves to a temporary file, reloads it with `ClientFactory`, checks cross-entries and only then renames it to
  `<out>`; on any problem nothing is written.
- Duplicate guard: a transaction identical (account, date, type, security, shares, amount) to one already in the input
  aborts, unless `--allow-duplicates`. Identical rows within one CSV are allowed.
- Edit, Delete, Split and DeleteQuote rows run only with `--yes`; without it the run is a dry run.
- Split guard: a `Split` row aborts when the security already has a split event on that date or its quotes already
  look adjusted across the ex-date, unless `--allow-duplicates`.
- `promote` is the only command writing the portfolio file, and only with the running-PP check and a backup.
- Zero or multiple matches abort and list the candidates.
- Error messages contain names, amounts and line numbers only, never file contents.

## 6. PP API facts and pitfalls

- Load/save: `ClientFactory.load(InputStream)`, `ClientFactory.save(client, File)`. Saving may bump the file format
  version; PP then shows the file as modified (`*`) when opened, which is normal.
- Valuation: `AccountSnapshot.create(account, converter, date)`, `PortfolioSnapshot.create(portfolio, converter,
  date)`, with `new CurrencyConverterImpl(new ExchangeRateProviderFactory(client), client.getBaseCurrency())`.
- Buy/Sell: `new BuySellEntry(portfolio, account)`, set type/date/security/shares/currency/amount/note, `insert()`.
- `CrossEntry.updateFrom(t)` copies only date, security, note and source, **not** amount or shares. Edits therefore
  use the entry setters (`BuySellEntry`, `AccountTransferEntry`, `PortfolioTransferEntry` `.setAmount/setShares/
  setDate/setNote`), which update both sides. `TransactionPair.deleteTransaction(client)` removes both sides.
- PP stores whatever date a quote feed or import gives it: files seen in the wild hold thousands of quotes dated in
  years 0006..0037 (a misparsed date format) at ~1000× the real value. Charts and performance then break silently;
  `pp check` reports them (`quote-date`) and `pp quotes --invalid --format changes` writes the `DeleteQuote` rows
  (`Target` = `to=1899-12-31`) that remove them from every security at once.
- Stock split (`ui.wizards.splits.StockSplitModel.applyChanges`): adds `SecurityEvent(exDate, STOCK_SPLIT,
  "new:old")`, sets shares × new/old on every pair of `security.getTransactions(client)` dated before the ex-date
  (portfolio transactions plus dividend/interest/fee/tax account transactions; not the cash side of a buy/sell, which
  has no shares) and quote × old/new on `getPrices()` before it; the latest quote is untouched. PP rounds half-even
  on the 10^8 fixed point, `pp apply` half-up like every other CSV decimal (differs only on exact ties).
- `Client.getAllTransactions()` lists each cross-entry once (buys and sells on the securities account side,
  transfers on the outbound side). `pp transactions`, UUID lookups and `pp net-deposits` iterate
  `owner.getTransactions()` of every account instead.
- `Security.getSecurityPrice(date)` returns a synthetic zero quote when nothing is stored at or before that date;
  look in `getPrices()` instead.
- `online.Factory.getQuoteFeedProvider(id)` works outside OSGi. `getLatestQuote` may throw
  `IllegalArgumentException: Logging bundle must not be null` (PP's logging outside OSGi): catch `Throwable` around
  feed calls and report it as a feed error.
- Plain HTTP clients get HTTP 429 from Yahoo; PP's `YahooSearchProvider` and `YahooFinanceQuoteFeed` still work.
- Yahoo returns only the recent window (~1 month) when the security already has quotes; dead tickers report
  `IOException: Download error` in `QuoteFeedData.getErrors()`. Fund NAVs on Yahoo lag the provider by several days.
  PP's own request asks for at most `range=30y`. `pp backfill` asks the chart API (`/v8/finance/chart/<ticker>`,
  through PP's `WebAccess` and Yahoo user agent) for `period1=0&period2=<now>&interval=1d`: `range=max` silently
  answers with weekly data (`meta.dataGranularity` = `1wk`) even for `interval=1d`. It checks the reported granularity
  and falls back to `range=max&interval=1wk`. Closes are converted like `YahooFinanceQuoteFeed` (rounded to 4
  decimals, dated in `meta.exchangeTimezoneName`, GBp/GBP scaled by 100).
- Some fund ticker symbols on Yahoo only return the latest quote (e.g. `FJ2P.F` for Fidelity Global Technology A, LU0099574567).
  `pp backfill --source ft` reads the history from FT Markets instead: the xid of `<ISIN>:<currency>` from the
  `data-mod-config` attributes of `markets.ft.com/data/funds/tearsheet/historical?s=…` (one of them also carries
  `inception`, the default start), then `markets.ft.com/data/equities/ajax/get-historical-prices?startDate=yyyy/MM/dd
  &endDate=…&symbol=<xid>` per year at most, a JSON object whose `html` holds table rows (long date, open, high, low,
  close, volume; thousands separated by commas). FT gives 2 decimals; the security's quote feed is not touched.
- `promote` detects PP by matching the command line against `PortfolioPerformance` (Linux: `/proc/<pid>/cmdline`;
  Windows and macOS: the executable path from `ProcessHandle.Info`), excluding its own process tree
  (`PP_CLI_PROC_PATTERN` overrides the pattern for tests).
- PP UI names for messages to users: right-click a security → *Quotes → Update quotes online*; settings
  *General → Update Quotes*.

## 7. Tests

- `./gradlew test`: unit and command tests on a synthetic client built in code (no personal data), including every
  CSV row type, the column layout and its pp 0.1 predecessor, aborts, duplicate guard, quote deletion, Edit/Delete
  cross-entries, splits (forward, reverse, split guard), filters, diff, check (including quote dates, jumps and gaps)
  and promote (with a fake PP process).
- `./gradlew networkTest`: Yahoo search and full-history download.
- Real-data acceptance tests are kept outside the repository (`testdata/private/`, git-ignored): they replay a real
  reconciliation and compare the resulting statement of assets to the cent.
