<!-- Generated from the help of each command by ./gradlew generateDocs: do not edit by hand. -->

# Command reference

Every `pp` command with its arguments, options and examples, as `pp <command> --help` prints them. For the words `pp` uses, how accounts and securities are selected, dates, output formats and exit codes, read the [guide](guide.md) first. The changes CSV read by `pp apply` has its own reference: [changes-csv.md](changes-csv.md).

- Inspect: [statement](#pp-statement), [transactions](#pp-transactions), [securities](#pp-securities), [filters](#pp-filters), [taxonomy](#pp-taxonomy)
- Analyze: [performance](#pp-performance), [net-deposits](#pp-net-deposits), [payments](#pp-payments), [risk](#pp-risk), [ter](#pp-ter)
- Quotes: [quotes](#pp-quotes), [backfill](#pp-backfill), [search](#pp-search)
- Change: [rebalance](#pp-rebalance), [apply](#pp-apply), [diff](#pp-diff), [promote](#pp-promote)
- Verify: [check](#pp-check)

## Global options

| Option | Meaning |
|---|---|
| `-f, --file <file.xml>` | the portfolio file (default: the `PP_FILE` environment variable); may come before the command |
| `-h, --help` | the help of `pp` or of a command, wherever it appears on the command line |
| `-V, --version` | the versions of `pp` and of Portfolio Performance |

## Inspect

### pp statement

Cash balances and positions at one or more dates (PP's Statement of Assets).

```
pp statement [<date>...] [options]
```

For each date (default today): the balance of each selected deposit account, the positions of each selected securities account (shares, quote and its date, value), and the total, in the base currency.

Arguments:

| Argument | Meaning |
|---|---|
| `<date>...` | dates as yyyy-mm-dd (default today) |

Options:

| Option | Meaning |
|---|---|
| `--accounts <text,...>` | only the deposit and securities accounts whose name contains one of the texts (case-insensitive) |
| `--filter <name>` | only the accounts of this PP filter (exact name, see `pp filters`) |
| `--per year\|quarter\|month` | a series instead of listed dates: `--from`, then the end of each calendar period up to `--to` (default today), which is included |
| `--from <date>` | first date of the `--per` series |
| `--to <date>` | last date of the `--per` series (default today) |
| `--totals` | one line per date (cash, securities, total) instead of accounts and positions |
| `--liquidity <filter;filter>` | per date, the selection split by these PP filters (exact names, e.g. one for freely usable money and one for locked money): cash, securities, total and share of each, then the selected accounts in none of them; an account in several filters counts in each (warned) |
| `--format table\|json` | output format (default table) |
| `--precise` | show shares and quotes with all their decimals |
| `-f, --file <file.xml>` | the portfolio file (default: `$PP_FILE`) |

Examples:

```sh
pp statement
pp statement 2025-12-31 --filter "Retirement"
pp statement --per month --from 2025-01-31 --totals
pp statement --liquidity "Available;Locked"
```

### pp transactions

Transactions of the selected accounts, sorted by date, with their UUIDs.

```
pp transactions [options]
```

One line per transaction: date, account, type, security, shares, amount, note and UUID. The UUID is what Edit and Delete rows of a changes CSV (`pp apply`) refer to; a buy, sell or transfer has one per side.

Options:

| Option | Meaning |
|---|---|
| `--accounts <text,...>` | only the deposit and securities accounts whose name contains one of the texts (case-insensitive) |
| `--filter <name>` | only the accounts of this PP filter (exact name, see `pp filters`) |
| `--from <date>` | only transactions on or after this date |
| `--to <date>` | only transactions on or before this date |
| `--securities <text,...>` | only transactions of securities whose name contains one of the texts |
| `--format table\|json` | output format (default table) |
| `--precise` | show shares with all their decimals |
| `-f, --file <file.xml>` | the portfolio file (default: `$PP_FILE`) |

Examples:

```sh
pp transactions --accounts "Broker" --from 2025-01-01
pp transactions --securities "MSCI World" --format json
```

### pp securities

Securities with ISIN, ticker symbol, quote feed and the range of their historical quotes.

```
pp securities [<securities>] [options]
```

Arguments:

| Argument | Meaning |
|---|---|
| `<securities>` | comma-separated texts matched (case-insensitive) against security names, ISINs and ticker symbols (default: all securities) |

Options:

| Option | Meaning |
|---|---|
| `--held` | only securities held today (in any securities account), with their shares |
| `--attributes` | add the security attributes (TER, fees, vendor, user-defined ones; logos left out), keyed by id for PP's built-in types (ter, managementFee, acquisitionFee, aum, vendor) and by name for user-defined ones. In JSON, percentages are fractions (0.0029 = 0.29%) |
| `--format table\|json` | output format (default table) |
| `--precise` | show shares and quotes with all their decimals |
| `-f, --file <file.xml>` | the portfolio file (default: `$PP_FILE`) |

Examples:

```sh
pp securities --held
pp securities IE00B4L5Y983 --attributes
```

### pp filters

PP's filters (the Filter menu of the app) in menu order, with their members.

```
pp filters [options]
```

Lists each filter under the trimmed name that `--filter` and `--liquidity` take, then its members in stored order: DEPOSIT ACCOUNT or SECURITIES ACCOUNT, trimmed name, and the weight when it is not 100%. A member whose account no longer exists is shown as MISSING with its UUID (PP ignores it). In JSON, weights are fractions (0.5 = 50%) and null for 100%.

Options:

| Option | Meaning |
|---|---|
| `--format table\|json` | output format (default table) |
| `-f, --file <file.xml>` | the portfolio file (default: `$PP_FILE`) |

Examples:

```sh
pp filters
```

### pp taxonomy

Value and weight per category of a PP taxonomy (e.g. Asset Allocation) at a date.

```
pp taxonomy <taxonomy> [options]
```

Groups the selected deposit and securities accounts by the top-level categories of the taxonomy, as the app's taxonomy charts do: deposit accounts count under the category they are assigned to, partial assignments split a line's value. Values assigned to no category go to (without classification), with a warning on stderr. Prints each category's lines with the date of the quote used, then the count of lines per quote date.

Arguments:

| Argument | Meaning |
|---|---|
| `<taxonomy>` | exact name (case-insensitive) or id; among taxonomies sharing a name, only those with assignments are considered |

Options:

| Option | Meaning |
|---|---|
| `--accounts <text,...>` | only the deposit and securities accounts whose name contains one of the texts (case-insensitive) |
| `--filter <name>` | only the accounts of this PP filter (exact name, see `pp filters`) |
| `--date <date>` | valuation date (default today) |
| `--without-classification` | only the lines not (fully) assigned to a category, largest first, with their total |
| `--format table\|json\|changes` | output format (default table); changes (with `--without-classification`): the lines as SetClassification rows of a changes CSV, the taxonomy given by id and the category left empty to fill in (a partly assigned line gets the missing weight) |
| `-f, --file <file.xml>` | the portfolio file (default: `$PP_FILE`) |

Examples:

```sh
pp taxonomy "Asset Allocation"
pp taxonomy "Asset Allocation" --without-classification --format changes > classify.csv
```

## Analyze

### pp performance

Performance over a reporting period: delta, TTWROR and IRR (PP's Performance > Calculation).

```
pp performance [options]
```

Same engine and definitions as the app's Performance view with the same filter: value at the start and at the end, net deposits (money brought in or taken out, see `pp net-deposits`), earnings (dividends and interest), fees, taxes, delta (absolute gain), true time-weighted rate of return (TTWROR) and internal rate of return (IRR, annualized). TTWROR p.a. is shown for periods of a year or more. Rates are fractions in JSON (0.0912 = 9.12%). Warnings from PP (missing quotes) go to stderr, as does a warning when `pp net-deposits` for the same selection and period does not add up to PP's net deposits.

Options:

| Option | Meaning |
|---|---|
| `--accounts <text,...>` | only the deposit and securities accounts whose name contains one of the texts (case-insensitive) |
| `--filter <name>` | only the accounts of this PP filter (exact name, see `pp filters`) |
| `--from <date>` | start of the reporting period (default: the day before the first transaction of the selection); its end-of-day value is the opening value |
| `--to <date>` | end of the reporting period (default today) |
| `--per year\|quarter\|month` | one row per calendar period (the value at the previous period end is the opening value); the total line is computed on the whole period, not chained |
| `--per account` | one row per selected account, each on its own (a securities account's buys and sells are then deposits and removals), then the whole selection |
| `--per security` | one row per security traded in a selected securities account, as PP's Security Performance (buys and sells are its deposits, dividends its earnings) |
| `--format table\|json` | output format (default table) |
| `--precise` | show amounts with all their decimals |
| `-f, --file <file.xml>` | the portfolio file (default: `$PP_FILE`) |

Examples:

```sh
pp performance --filter "Retirement" --per year
pp performance --from 2024-12-31 --to 2025-12-31 --per security
```

### pp net-deposits

Deposits and removals of the selection over a reporting period (PP's Net Deposits).

```
pp net-deposits [options]
```

Lists what crosses the boundary of the selection, the net deposits PP's performance figures use: deposits and removals, inbound and outbound deliveries, and transfers, buys and sells whose other side is outside the selection. Moves between two selected accounts are internal and not listed. Amounts are signed in the base currency (+ in, - out) with the transaction UUID and the other side. Earnings (dividends, interest), fees and taxes are not deposits; see `pp payments`.

Options:

| Option | Meaning |
|---|---|
| `--accounts <text,...>` | only the deposit and securities accounts whose name contains one of the texts (case-insensitive) |
| `--filter <name>` | only the accounts of this PP filter (exact name, see `pp filters`) |
| `--from <date>` | start of the reporting period (default: the day before the first transaction); like PP, a deposit on that day is part of the opening value |
| `--to <date>` | end of the reporting period (default today) |
| `--per year\|quarter\|month` | totals per calendar period instead of the list |
| `--format table\|json` | output format (default table) |
| `--precise` | show amounts with all their decimals |
| `-f, --file <file.xml>` | the portfolio file (default: `$PP_FILE`) |

Examples:

```sh
pp net-deposits --filter "Retirement" --per year
```

### pp payments

Earnings (dividends, interest), fees and taxes per period (PP's Payments).

```
pp payments [options]
```

The earnings, fees and taxes of `pp performance`, the earnings split into dividends (linked to a security) and interest (the others, net of interest charges). Earnings are gross: the taxes and fees withheld on a dividend count as taxes and fees. Fees and taxes include those of buys and sells. Earnings of securities not held in a selected securities account are deposits, not earnings (select the securities account with its deposit account).

Options:

| Option | Meaning |
|---|---|
| `--accounts <text,...>` | only the deposit and securities accounts whose name contains one of the texts (case-insensitive) |
| `--filter <name>` | only the accounts of this PP filter (exact name, see `pp filters`) |
| `--from <date>` | start of the reporting period (default: the day before the first transaction) |
| `--to <date>` | end of the reporting period (default today) |
| `--per year\|quarter\|month` | one row per calendar period |
| `--per-security` | add earnings, fees and taxes per security over the whole period |
| `--format table\|json` | output format (default table) |
| `-f, --file <file.xml>` | the portfolio file (default: `$PP_FILE`) |

Examples:

```sh
pp payments --per year
pp payments --from 2024-12-31 --per-security
```

### pp risk

Risk indicators: volatility, semideviation, maximum drawdown and its duration.

```
pp risk [options]
```

PP's risk indicators of the selection's TTWROR series (that of `pp performance`): volatility and semideviation of the daily log returns on trading days while invested, scaled to the period as PP shows them and to a year (x sqrt(365.25 / days of the period)); the maximum drawdown with its peak and trough dates, the maximum drawdown duration and the longest recovery. The total line is computed on the whole period. Rates are fractions in JSON. Check the quotes first (`pp check`): junk or stale quotes make volatility and drawdowns meaningless. Warnings from PP go to stderr.

Options:

| Option | Meaning |
|---|---|
| `--accounts <text,...>` | only the deposit and securities accounts whose name contains one of the texts (case-insensitive) |
| `--filter <name>` | only the accounts of this PP filter (exact name, see `pp filters`) |
| `--from <date>` | start of the reporting period (default: the day before the first transaction) |
| `--to <date>` | end of the reporting period (default today) |
| `--per year\|quarter\|month` | one row per calendar period |
| `--format table\|json` | output format (default table) |
| `-f, --file <file.xml>` | the portfolio file (default: `$PP_FILE`) |

Examples:

```sh
pp risk --filter "Retirement" --per year
```

### pp ter

Value-weighted TER of the held securities, contract fees and their yearly cost.

```
pp ter [options]
```

Values the securities held in the selected securities accounts at the end of the date and weights each security's TER attribute (PP's "Total Expense Ratio (TER)") by value, per securities account and overall. The TER is averaged over the lines that have one ("with TER"); cost/year is the sum of value x TER. Lines without a TER are listed, largest first, with a warning on stderr. Contract fees (yearly rates on an account's value, e.g. an assurance-vie's management fee) are read from the file (SetAccount rows of `pp apply` store them) and add the contract rate, its yearly cost and the total. Selected deposit accounts are included only when they have a contract fee: their balance and its cost. In JSON, TERs and rates are fractions (0.0029 = 0.29%).

Options:

| Option | Meaning |
|---|---|
| `--accounts <text,...>` | only the deposit and securities accounts whose name contains one of the texts (case-insensitive) |
| `--filter <name>` | only the accounts of this PP filter (exact name, see `pp filters`) |
| `--date <date>` | valuation date (default today) |
| `--contract-fees <name=0.6%;name=0.5%>` | yearly contract fees per deposit or securities account (exact names); they replace the rates stored in the file for these accounts (0% drops one) |
| `--format table\|json\|changes` | output format (default table); changes: the held securities without a TER as SetSecurity rows with ter=?% to replace by the KID's TER (`pp apply` aborts on a placeholder left as is) |
| `-f, --file <file.xml>` | the portfolio file (default: `$PP_FILE`) |

Examples:

```sh
pp ter
pp ter --contract-fees "Life insurance units=0.6%"
pp ter --format changes > ter.csv
```

## Quotes

### pp quotes

Historical quotes and latest quote of securities; prepare Quote rows; test quote feeds.

```
pp quotes [<securities>] [options]
```

Lists the historical quotes (date, quote) and the latest quote of the matching securities. With `--set` or `--import`, prints Quote rows of a changes CSV for `pp apply` instead (e.g. a manual quote of a fund from a statement), and on stderr the quote stored before each date; nothing is written to the file. With `--test-feeds`, fetches quotes with PP's quote feeds (nothing is written either).

Arguments:

| Argument | Meaning |
|---|---|
| `<securities>` | comma-separated texts matched (case-insensitive) against security names, ISINs and ticker symbols (default: all securities) |

Options:

| Option | Meaning |
|---|---|
| `--held` | only securities held today (in any securities account) |
| `--from <date>` | only historical quotes on or after this date (the latest quote is always shown) |
| `--to <date>` | only historical quotes on or before this date |
| `--invalid` | only securities with quotes dated before 1900 or after today (what `pp check` reports as quote-date), and only those quotes; with `--format` changes, DeleteQuote rows removing them (to=1899-12-31 and/or `from=<tomorrow>`), to apply with `--yes` |
| `--format table\|json\|csv\|changes` | output format (default table); json and csv carry exact quotes (csv columns Security Name,ISIN,Ticker Symbol,Kind,Date,Quote with Kind = quote or latest); changes: the historical quotes as Quote rows, without the latest quote |
| `--set <date=quote;...>` | Quote rows for the one matching security |
| `--import <file.csv>` | Quote rows from a CSV with columns Date and Quote, optionally Security (ISIN, ticker symbol or exact name; rows without one are for the matching security, which must then be unique); other columns are ignored |
| `--test-feeds` | fetch the historical and latest quotes of each matching security with an online quote feed and show what came back (OK or FAIL, count, last quote) |
| `-f, --file <file.xml>` | the portfolio file (default: `$PP_FILE`) |

Examples:

```sh
pp quotes IE00B4L5Y983 --from 2025-01-01
pp quotes "Some SCPI" --set 2025-09-30=244.50 > quotes.csv
pp quotes --invalid --format changes > delete-quotes.csv
pp quotes --held --test-feeds
```

### pp backfill

Download the full quote history from the quote feed (or FT) and add the missing dates to a copy.

```
pp backfill [<securities>] -o <out.xml> [options]
```

YAHOO: every daily close Yahoo has (weekly with range=max when it has no daily data); other quote feeds: PP's feed asked for its full history. Before changing anything, compares stored and downloaded quotes on the dates both have: how many match within 0.01% and the worst difference; aborts when more than 1% of them differ (wrong ticker symbol or unit). When a security gets at most one quote for a period longer than a week (Yahoo ticker symbols that only have the latest quote, see `pp search --check`), the command still writes what it got but ends with a warning and exit code 3.

Arguments:

| Argument | Meaning |
|---|---|
| `<securities>` | comma-separated texts matched (case-insensitive) against security names, ISINs and ticker symbols (default: every security with an online quote feed); each match needs an online quote feed |

Options:

| Option | Meaning |
|---|---|
| `-o, --output <out.xml>` | the copy to write (must differ from the portfolio file) |
| `--source feed\|ft` | feed (default): the security's quote feed; ft: FT Markets by `<ISIN>:<currency>` (funds whose Yahoo ticker symbols only have the latest quote), daily closes since inception (or `--from`) with 2 decimals; the quote feed is left unchanged; needs the `<securities>` argument |
| `--from <date>` | only add downloaded quotes on or after this date |
| `--to <date>` | only add downloaded quotes on or before this date |
| `--overwrite` | also replace stored quotes that differ from the downloaded ones (default: keep) |
| `-n, --dry-run` | download and report, write nothing |
| `-f, --file <file.xml>` | the portfolio file (default: `$PP_FILE`) |

Examples:

```sh
pp backfill IE00B4L5Y983 -o new.xml --dry-run
pp backfill "World Fund" -o new.xml --source ft --from 2020-01-01
```

### pp search

Search Yahoo for ticker symbols, as the app's search for a new security.

```
pp search <ISIN|name>... [options]
```

One table per query: ticker symbol, name, exchange, type and currency of each hit. Does not need the portfolio file.

Options:

| Option | Meaning |
|---|---|
| `--check` | fetch each ticker symbol's daily history through PP's Yahoo quote feed and show its size and last closes. Ticker symbols with a history come first; one returning at most one quote is marked latest-only (Yahoo only has the latest quote: PP and `pp backfill` would get no history from it) and warned about on stderr |
| `--format table\|json` | output format (default table) |

Examples:

```sh
pp search IE00B4L5Y983 --check
pp search "MSCI World"
```

## Change

### pp rebalance

The buys and sells that bring a securities account to target shares, and the net cash.

```
pp rebalance <securities account> <targets.csv> [options]
```

Unlike the app's Rebalancing view (target weights of a taxonomy), the targets are numbers of shares, as an insurer's or employer's statement gives them. Holdings are those at the end of the date as booked; each trade is valued at the quote of the date, or the last one before it (with a warning), rounded half-up to cents. Prints held, target and delta shares, the quote, Buy/Sell and its value, then sells, buys and the net cash (sells - buys) on the reference account.

Arguments:

| Argument | Meaning |
|---|---|
| `<securities account>` | exact name of the securities account |
| `<targets.csv>` | columns Security (ISIN, ticker symbol or exact name) and Shares (target shares, 0 sells everything); securities without a target are left as they are |

Options:

| Option | Meaning |
|---|---|
| `--date <date>` | date of the holdings and quotes (default today) |
| `--format table\|json\|changes` | output format (default table); changes: the trades as a changes CSV for `pp apply`, plus a balancing Fees (net cash positive) or FeeRefund (negative) row on the reference account, so the cash does not move, as for an insurer's internal switch; delete that row if the cash really moved |
| `--precise` | show shares and quotes with all their decimals |
| `-f, --file <file.xml>` | the portfolio file (default: `$PP_FILE`) |

Examples:

```sh
pp rebalance "Life insurance units" targets.csv --date 2025-09-30
pp rebalance "Life insurance units" targets.csv --format changes > switch.csv
```

### pp apply

Apply a changes CSV to a copy of the portfolio file.

```
pp apply <changes.csv> -o <out.xml> [options]
```

Reads the portfolio file (`-f`), applies every row of the changes CSV and writes the result to `-o`; the portfolio file itself is never written (see `pp promote`). The run is atomic: the first invalid row aborts with its line number and nothing is written. Format of the CSV: [docs/changes-csv.md](changes-csv.md).

CSV columns (any order, missing ones empty): Type, Cash Account, Securities Account, Offset Account, Filter, Date, Security Name, ISIN, Ticker Symbol, Shares, Value, Fees, Taxes, Note, Quote Feed, Target.

Types: Account, Portfolio, SetAccount, Buy, Sell, Deposit, Removal, Interest, Fees, Taxes, FeeRefund, TaxRefund, Dividend, DeliveryIn, DeliveryOut, TransferCash, TransferSecurity, Filter, SetFilter, Quote, DeleteQuote, Split, Security, SetSecurity, SetClassification, Edit, Delete.

Arguments:

| Argument | Meaning |
|---|---|
| `<changes.csv>` | the changes to apply |

Options:

| Option | Meaning |
|---|---|
| `-o, --output <out.xml>` | the copy to write (must differ from the portfolio file) |
| `-n, --dry-run` | validate and show the resulting balances of touched accounts, write nothing |
| `-y, --yes` | confirm Edit, Delete, Split and DeleteQuote rows (without it, a CSV containing them is only a dry run) |
| `--allow-duplicates` | skip the guard against transactions identical to existing ones, and the guard against booking a split twice |
| `--currency <code>` | currency of new securities without one in the Note column (default: the base currency) |
| `-f, --file <file.xml>` | the portfolio file (default: `$PP_FILE`) |

Examples:

```sh
pp apply changes.csv -o new.xml --dry-run
pp apply changes.csv -o new.xml
pp apply fixes.csv -o new.xml --yes
```

### pp diff

Differences between two files by UUID, and a check of the cross-entries of the newer one.

```
pp diff [<before.xml>] <after.xml> [options]
```

Compares transactions, filters, securities, quotes, attributes and taxonomies by UUID: + added, - removed, ~ changed. Then checks that every buy, sell and transfer of `<after.xml>` still has its cross-entry.

Arguments:

| Argument | Meaning |
|---|---|
| `<before.xml>` | the older file (default: the portfolio file of `-f` or PP_FILE) |
| `<after.xml>` | the newer file, e.g. the `-o` output of `pp apply` |

Options:

| Option | Meaning |
|---|---|
| `--brief` | counts per kind of change instead of every line |
| `--format table\|json` | output format (default table) |
| `-f, --file <file.xml>` | the portfolio file (default: `$PP_FILE`) |

Examples:

```sh
pp diff new.xml
pp diff old.xml new.xml --brief
```

### pp promote

Back up the portfolio file and replace it with a checked copy (PP must be closed).

```
pp promote <new.xml> --topic <slug>
```

The only command that writes the portfolio file (`-f` or PP_FILE) itself. Refuses while Portfolio Performance is running, checks that `<new.xml>` loads, copies the portfolio file to `<name>.<yyyy-mm-dd>.pre-<slug>.xml` next to it (-2, -3... when that exists), replaces it with `<new.xml>` in one step and prints the brief diff.

Arguments:

| Argument | Meaning |
|---|---|
| `<new.xml>` | the copy to install, e.g. the `-o` output of `pp apply` |

Options:

| Option | Meaning |
|---|---|
| `--topic <slug>` | what the change is about, for the backup name (lower case, digits and -) |
| `-f, --file <file.xml>` | the portfolio file (default: `$PP_FILE`) |

Examples:

```sh
pp promote new.xml --topic broker-2025-10
```

## Verify

### pp check

Consistency checks: negative balances and holdings, stale or implausible quotes, cross-entries....

```
pp check [options]
```

Reports negative deposit account balances and holdings, held securities with stale, manual or missing quotes, quotes dated before 1900 or after the date (quote-date), jumps and gaps in the historical quotes, securities without ISIN, and broken cross-entries. Exit code 3 when something is found.

The quote checks cover every security traded in a selected securities account; quotes dated before 1900 or after the date are reported and left out of the jump and gap checks. A jump close to a usual split ratio (2:1 .. 1000:1 or reverse, within 5%) that the next quote confirms comes with the Split row that would book it (check the split with the issuer before applying it).

Options:

| Option | Meaning |
|---|---|
| `--accounts <text,...>` | only the deposit and securities accounts whose name contains one of the texts (case-insensitive) |
| `--filter <name>` | only the accounts of this PP filter (exact name, see `pp filters`) |
| `--date <date>` | check as of this date (default today) |
| `--stale-days <n>` | a held security's latest quote may be at most n days old (default 10) |
| `--max-jump <factor>` | flag consecutive quotes differing by more than this factor, up or down, unless a stock split lies between them (default 5) |
| `--max-gap-days <n>` | flag consecutive quotes more than n days apart while the security is held (default 30) |
| `--negative-tolerance <amount>` | report a deposit account only when its balance fell below `-amount` (default 0: any negative balance; e.g. 2 hides rounding blips of a few cents) |
| `--feeds` | also fetch quotes of held securities with PP's quote feeds and report failing ones |
| `--format table\|json` | output format (default table) |
| `-f, --file <file.xml>` | the portfolio file (default: `$PP_FILE`) |

Examples:

```sh
pp check
pp check --filter "Retirement" --feeds
pp check --negative-tolerance 2
```
