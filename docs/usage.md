# Using pp

This guide explains every `pp` command: what it shows or changes, its arguments and options, and examples.
`pp <command> --help` prints the same reference in the terminal. The changes CSV that `pp apply` reads has its own
reference: [changes-csv.md](changes-csv.md).

All examples use a made-up portfolio: two deposit accounts (`Cash A`, `Cash B`), two securities accounts (`Depot`,
`Depot 2`), two securities (`Alpha Fund`, `Beta`) and one filter (`Broker` = `Cash A` + `Depot`).

- [Getting started](#getting-started)
- [Conventions](#conventions): words, selecting accounts, matching securities, dates and periods, output formats,
  exit codes
- Commands
  - Inspect: [statement](#pp-statement), [transactions](#pp-transactions), [securities](#pp-securities),
    [filters](#pp-filters), [taxonomy](#pp-taxonomy)
  - Analyze: [performance](#pp-performance), [net-deposits](#pp-net-deposits), [payments](#pp-payments),
    [risk](#pp-risk), [ter](#pp-ter)
  - Quotes: [quotes](#pp-quotes), [backfill](#pp-backfill), [search](#pp-search)
  - Change: [rebalance](#pp-rebalance), [apply](#pp-apply), [diff](#pp-diff), [promote](#pp-promote)
  - Verify: [check](#pp-check)
- [A typical session](#a-typical-session)
- [Migrating from earlier versions](#migrating-from-earlier-versions)

## Getting started

Most commands read one Portfolio Performance file, the *portfolio file* (a plain `.xml` file). Give it with `-f` or
set it once in the environment:

```sh
pp statement -f ~/finance/portfolio.xml

export PP_FILE=~/finance/portfolio.xml     # Windows: set PP_FILE=C:\finance\portfolio.xml
pp statement
pp performance --per year
```

`-f` wins over `PP_FILE`, and may also come before the command (`pp -f portfolio.xml statement`). The examples
below assume `PP_FILE` is set.

```sh
pp help                  # the commands, grouped
pp statement --help      # one command: arguments, options, examples (-h works too)
pp --version             # versions of pp and of the Portfolio Performance it runs against (-V works too)
```

`pp` never writes the portfolio file, except through [`pp promote`](#pp-promote). Commands that change something
write a copy (`-o <out.xml>`) that you review with [`pp diff`](#pp-diff) before promoting it.

## Conventions

### Words

`pp` uses the words of the Portfolio Performance app, one word per concept:

| pp | In the app | Meaning |
|---|---|---|
| deposit account | Deposit Accounts | an account holding cash |
| securities account | Securities Accounts | an account holding securities, with a reference account (a deposit account) |
| filter | Filter menu (*New filter...*, *Manage filters...*) | a named set of deposit and securities accounts |
| quote | Historical Quotes, Latest Quote, Quote Feed | the price of a security at a date; the latest quote is the feed's live one |
| statement of assets | Statement of Assets | balances and positions at a date |
| net deposits | Net Deposits (Deposits, Withdrawals) | money (or securities) brought into or taken out of a selection of accounts |
| earnings | Earnings, Payments | dividends and interest |
| delta | Delta (for reporting period) | absolute gain: end value - start value - net deposits |
| TTWROR, IRR | True Time-Weighted Rate of Return, Internal Rate of Return | PP's rates of return |
| taxonomy, category | Taxonomies (e.g. Asset Allocation) | classifications of securities and deposit accounts |
| without classification | Without Classification | the part of a value assigned to no category |
| TER | Total Expense Ratio (TER) | the yearly cost attribute of a fund |
| consistency checks | consistency checks | what `pp check` looks for |

The changes CSV names its columns like PP's CSV import does: `Cash Account` (a deposit account), `Securities
Account`, `Offset Account`, `Security Name`, `Ticker Symbol`... See [changes-csv.md](changes-csv.md).

### Selecting accounts

Commands about accounts (`statement`, `transactions`, `taxonomy`, `performance`, `net-deposits`, `payments`, `risk`,
`ter`, `check`) look at all deposit and securities accounts unless you narrow them:

| Option | Selects |
|---|---|
| `--accounts <text,...>` | the deposit and securities accounts whose name contains one of the comma-separated texts, ignoring case: `--accounts "cash,depot 2"` |
| `--filter <name>` | the accounts of a PP filter, by its exact name (surrounding blanks ignored): `--filter Broker`. `pp filters` lists them |

The two options are exclusive. A selection that matches no account aborts (exit code 2). For the figures of a
selection (`performance`, `net-deposits`, `payments`, `risk`), select a securities account together with its
reference account, as you would in the app: otherwise its buys and sells count as deposits and removals.

### Matching securities

`securities`, `quotes` and `backfill` take an optional `<securities>` argument: comma-separated texts matched, ignoring
case, against security names, ISINs and ticker symbols (`pp quotes "alpha,IE00B4L5Y983"`). Without it, all securities
are listed. `transactions` has the same match as an option, `--securities <text,...>`.

### Dates and reporting periods

Dates are `yyyy-mm-dd`. A command valued at one date (`statement`, `taxonomy`, `ter`, `check`, `rebalance`) uses today
unless you give `--date` (or, for `statement`, dates as arguments).

The figures over a *reporting period* (`performance`, `net-deposits`, `payments`, `risk`) run from `--from` to `--to`:

- `--from` is the opening date: its end-of-day value is the opening value, so a deposit on that day is part of it,
  as in PP. Default: the day before the first transaction of the selection.
- `--to` is the closing date (inclusive). Default: today.
- `--per year|quarter|month` splits the period into calendar years, quarters or months. The total line is computed on
  the whole period, not chained from the parts.

### Output formats

Every command prints aligned text by default. `--format` chooses another format where the command offers it:

| Format | Content |
|---|---|
| `table` | aligned text for people (the default) |
| `json` | exact numbers (no rounding); rates as fractions (`0.0912` = 9.12%); dates `yyyy-mm-dd` |
| `csv` | `pp quotes`: the quotes with exact values |
| `changes` | rows of a changes CSV for `pp apply`, to review, complete and apply (`pp quotes`, `pp taxonomy`, `pp ter`, `pp rebalance`) |

Warnings go to stderr, so `pp ter --format changes > ter.csv` writes only the CSV. `--precise` (where offered) shows
shares, quotes and amounts with all their decimals in the table.

### Exit codes

| Code | Meaning |
|---|---|
| 0 | done |
| 1 | usage error (unknown command or option, missing argument): nothing was read or written |
| 2 | aborted: a check failed (no match, several matches, invalid value...); nothing was written |
| 3 | done, but problems were found: `pp check` findings, or `pp backfill` got no history for a security |

### Options shared by all commands

| Option | Meaning |
|---|---|
| `-f, --file <file.xml>` | the portfolio file (default: `$PP_FILE`) |
| `-h, --help` | the help of the command, wherever it appears on the command line |
| `-o, --output <out.xml>` | the copy a command writes (`apply`, `backfill`) |
| `-n, --dry-run` | validate and report, write nothing (`apply`, `backfill`) |
| `-y, --yes` | confirm changes to existing data (`apply`) |

Options can be written `--from 2025-01-01` or `--from=2025-01-01`. A mistyped option gets a suggestion
(`unknown option --acounts (did you mean --accounts?)`); `--` ends the options.

## Inspect

### pp statement

Cash balances and positions at one or more dates, as the app's *Statement of Assets*: the balance of each selected
deposit account, the positions of each selected securities account (shares, quote and its date, value) and the total,
in the base currency.

```
pp statement [<date>...] [--accounts <text> | --filter <name>] [--totals | --liquidity <filter;filter>]
             [--per year|quarter|month --from <date> [--to <date>]] [--format table|json] [--precise]
```

| Argument or option | Meaning |
|---|---|
| `<date>...` | the dates (default today) |
| `--per year\|quarter\|month` | a series instead of listed dates: `--from`, then the end of each calendar period up to `--to` (default today), which is included |
| `--totals` | one line per date (cash, securities, total) instead of the accounts and positions |
| `--liquidity <filter;filter>` | per date, the selection split by these PP filters (e.g. one for freely usable money and one for locked money): cash, securities, total and share of each, then the selected accounts in none of them. An account in several filters counts in each (warned) |

```console
$ pp statement 2025-01-31
== 2025-01-31
  [cash]  Cash A    517.96
  [cash]  Cash B     60.00
  [sec ]  Depot     462.22
         Alpha Fund  8.0000  quote=55.1235  (2025-01-10)  value=440.99
         Beta        2.1235  quote=10.0000  (2025-01-02)   value=21.23
  [sec ]  Depot 2    10.00
         Beta  1.0000  quote=10.0000  (2025-01-02)  value=10.00
  TOTAL            1050.18

$ pp statement --per month --from 2024-12-31 --to 2025-02-28 --totals
  date          cash  securities    total
  2024-12-31    0.00        0.00     0.00
  2025-01-31  577.96      472.22  1050.18
  2025-02-28  577.96      472.22  1050.18
```

The date next to each quote shows how fresh it is: an old date usually means a quote feed stopped (see
[`pp check`](#pp-check)).

### pp transactions

The transactions of the selected accounts, sorted by date: date, account, type, security, shares, amount, currency,
the account on the other side of a cross-entry (`x:Cash A`), UUID and note. The UUID is what `Edit` and `Delete` rows
of a changes CSV refer to. A buy, sell or transfer has one transaction per side, each with its own UUID; each account
lists its own side.

```
pp transactions [--accounts <text> | --filter <name>] [--from <date>] [--to <date>] [--securities <text>]
                [--format table|json] [--precise]
```

```console
$ pp transactions --accounts depot --to 2025-01-05
date        account  type  security     shares  amount  cur  cross     uuid                                  note
2025-01-02  Depot    BUY   Alpha Fund  10.0000  505.00  EUR  x:Cash A  0efb77d8-3f65-409b-a3e0-1d971699e313
2025-01-03  Depot    SELL  Alpha Fund   2.0000  110.00  EUR  x:Cash A  41292ac0-37be-4340-a045-1779edb8b5d9
2 transactions
```

### pp securities

The securities with ISIN, ticker symbol, WKN, quote feed, number of historical quotes, first and last quote date,
last quote, latest quote and whether they are retired.

```
pp securities [<securities>] [--held] [--attributes] [--format table|json] [--precise]
```

| Option | Meaning |
|---|---|
| `--held` | only the securities held today (in any securities account), with their shares |
| `--attributes` | add the security attributes (TER, fees, vendor, user-defined ones; logos left out), keyed by id for PP's built-in ones (`ter`, `managementFee`, `acquisitionFee`, `aum`, `vendor`) and by name for user-defined ones. These keys are those of `SetSecurity` rows. In JSON, percentages are fractions |

```console
$ pp securities
name        isin          ticker  wkn  feed    quotes  first       last        last quote  latest  retired
Alpha Fund  XX0000000001               MANUAL       2  2025-01-02  2025-01-10     55.1235
Beta        XX0000000002  BETA    B1                1  2025-01-02  2025-01-02     10.0000          retired
...
```

### pp filters

PP's filters (the *Filter* menu of the app) in menu order, each with its members in stored order: `DEPOSIT ACCOUNT`
or `SECURITIES ACCOUNT`, name, and weight when it is not 100%. A member whose account no longer exists shows as
`MISSING` with its UUID (PP ignores it). The names printed are those `--filter` and `--liquidity` take.

```
pp filters [--format table|json]
```

```console
$ pp filters
Broker  (2 members)
  DEPOSIT ACCOUNT     Cash A
  SECURITIES ACCOUNT  Depot
```

Filters are created and changed with `Filter` and `SetFilter` rows of a changes CSV.

### pp taxonomy

Value and weight per top-level category of a PP taxonomy (e.g. *Asset Allocation*) at a date, computed like the
app's taxonomy charts: deposit accounts count under the category they are assigned to, and partial assignments split
a line's value. The value assigned to no category shows as `(without classification)`, with a warning. Each
category lists its lines with the date of the quote used.

```
pp taxonomy <taxonomy> [--accounts <text> | --filter <name>] [--date <date>] [--without-classification]
            [--format table|json|changes]
```

| Argument or option | Meaning |
|---|---|
| `<taxonomy>` | the taxonomy's exact name (ignoring case) or id. Among taxonomies sharing a name, only those with assignments count |
| `--date <date>` | valuation date (default today) |
| `--without-classification` | only the lines not (fully) assigned to a category, largest first, with their total |
| `--format changes` | with `--without-classification`: those lines as `SetClassification` rows, the category left empty for you to fill in (a partly assigned line gets the missing weight) |

```sh
pp taxonomy "Asset Allocation"
pp taxonomy "Asset Allocation" --without-classification --format changes > classify.csv
# fill in the categories, then: pp apply classify.csv -o new.xml
```

## Analyze

### pp performance

The performance of the selection over a reporting period, with PP's engine and definitions (the app's *Performance*
view with the same filter): value at the start and the end, net deposits, earnings, fees, taxes, delta, TTWROR (and
TTWROR p.a. for periods of a year or more) and IRR (annualized).

```
pp performance [--accounts <text> | --filter <name>] [--from <date>] [--to <date>]
               [--per year|quarter|month|account|security] [--format table|json] [--precise]
```

| Option | Meaning |
|---|---|
| `--per year\|quarter\|month` | one row per calendar period, then the total |
| `--per account` | one row per selected account on its own (a securities account's buys and sells are then its deposits and removals), then the whole selection |
| `--per security` | one row per security traded in a selected securities account, as PP's *Security Performance* (buys and sells are its deposits, dividends its earnings), then the whole selection |

```console
$ pp performance --filter Broker --from 2024-12-31 --to 2025-01-31
== performance  (EUR, rates as PP: TTWROR time-weighted, IRR annualized)
  period                  start     end  net deposits  earnings  fees  taxes  delta  TTWROR  TTWROR p.a.  IRR p.a.
  2024-12-31..2025-01-31   0.00  980.18        920.01     15.45  5.50   3.00  60.17   6.38%            -   113.85%
```

Warnings from PP (e.g. missing quotes) go to stderr, as does a warning when [`pp net-deposits`](#pp-net-deposits)
for the same selection and period does not add up to PP's net deposits.

### pp net-deposits

What crosses the boundary of the selection over a reporting period: PP's *Net Deposits*, on which its performance
figures are computed. Deposits and removals, inbound and outbound deliveries, and transfers, buys and sells whose
other side is outside the selection. Moves between two selected accounts are internal and not listed. Amounts are in
the base currency, positive when entering the selection, negative when leaving it, with the UUID and the other side.
Earnings, fees and taxes are not deposits: see [`pp payments`](#pp-payments).

```
pp net-deposits [--accounts <text> | --filter <name>] [--from <date>] [--to <date>] [--per year|quarter|month]
                [--format table|json] [--precise]
```

`--per` prints totals per calendar period instead of the list.

```console
$ pp net-deposits --filter Broker --from 2024-12-31 --to 2025-01-31
== net deposits 2024-12-31 .. 2025-01-31  (EUR, + enters the selection, - leaves it)
  date        account  type               amount  other side  uuid                                  note
  2025-01-01  Cash A   DEPOSIT           1000.01  -           d0418dd5-9019-4a3e-afba-16a2e566effe  first, deposit
  2025-01-06  Cash A   TRANSFER_OUT      -100.00  x:Cash B    a8e7d2b1-2d0a-4579-b4fb-2036cc9ce05e
  2025-01-07  Depot    DELIVERY_INBOUND    30.00  -           37051373-4915-4f34-9e57-055442fc71ad
  2025-01-08  Depot    TRANSFER_OUT       -10.00  x:Depot 2   8c766107-124f-41e6-9ae1-63f511a235b8
         deposits  removals     net  count
  total   1030.01   -110.00  920.01      4
```

### pp payments

Earnings, fees and taxes of the selection per period, as the app's *Payments* view: the earnings of
`pp performance` split into dividends (linked to a security) and interest (the others, net of interest charges).
Earnings are gross: the taxes and fees withheld on a dividend count as taxes and fees. Fees and taxes include those of
buys and sells. Earnings of securities not held in a selected securities account count as deposits, not earnings:
select the securities account together with its deposit account.

```
pp payments [--accounts <text> | --filter <name>] [--from <date>] [--to <date>] [--per year|quarter|month]
            [--per-security] [--format table|json]
```

`--per-security` adds earnings, fees and taxes per security over the whole period.

```console
$ pp payments --from 2024-12-31 --to 2025-01-31
== payments  (EUR, earnings gross of the taxes and fees withheld)
  period                  dividends  interest  earnings  fees  taxes   net
  2024-12-31..2025-01-31      14.34      1.11     15.45  5.50   3.00  6.95
```

### pp risk

PP's *risk indicators* of the selection, on the TTWROR series of `pp performance`: volatility and semideviation of the
daily log returns (trading days while invested), as PP shows them and scaled to a year (x sqrt(365.25 / days of the
period)); the maximum drawdown with its peak and trough dates, the maximum drawdown duration and the longest recovery.

```
pp risk [--accounts <text> | --filter <name>] [--from <date>] [--to <date>] [--per year|quarter|month]
        [--format table|json]
```

Run [`pp check`](#pp-check) first: junk or stale quotes make volatility and drawdowns meaningless.

### pp ter

The value-weighted TER of the securities held in the selected securities accounts, per securities account and overall,
and their yearly cost. Each security's *Total Expense Ratio (TER)* attribute is weighted by its value at the end of the
date; the TER is averaged over the lines that have one, and lines without a TER are listed with a warning. Contract
fees (a yearly rate on an account's value, e.g. the management fee of a life insurance contract) are read from the
file and added: the contract rate, its yearly cost and the total. Selected deposit accounts are included only when
they have a contract fee.

```
pp ter [--accounts <text> | --filter <name>] [--date <date>] [--contract-fees <name=0.6%;...>]
       [--format table|json|changes]
```

| Option | Meaning |
|---|---|
| `--date <date>` | valuation date (default today) |
| `--contract-fees <name=0.6%;name=0.5%>` | yearly contract fees per deposit or securities account (exact names), replacing the rates stored in the file for these accounts; `0%` drops one. Store rates with `SetAccount` rows |
| `--format changes` | the held securities without a TER as `SetSecurity` rows with `ter=?%`, to replace by the figure of the fund's key information document (`pp apply` aborts on a `?` left in place) |

```sh
pp ter --contract-fees "Life insurance units=0.6%"
pp ter --format changes > ter.csv
```

## Quotes

### pp quotes

The historical quotes (date, quote) and the latest quote of the matching securities. The same command prepares
`Quote` rows from a statement and tests the quote feeds.

```
pp quotes [<securities>] [--held] [--from <date>] [--to <date>] [--invalid] [--format table|json|csv|changes]
pp quotes [<securities>] --set <date=quote;...> | --import <file.csv>
pp quotes [<securities>] [--held] --test-feeds [--format table|json]
```

| Option | Meaning |
|---|---|
| `--held` | only the securities held today |
| `--from`, `--to` | only the historical quotes in this range (the latest quote is always shown) |
| `--invalid` | only the quotes dated before 1900 or after today (what `pp check` reports as `quote-date`). With `--format changes`: `DeleteQuote` rows removing them, to apply with `--yes` |
| `--format csv` | `Security Name,ISIN,Ticker Symbol,Kind,Date,Quote` with exact quotes; `Kind` is `quote` or `latest` |
| `--format changes` | the historical quotes as `Quote` rows (the latest quote is left out) |
| `--set <date=quote;...>` | `Quote` rows for the one matching security, e.g. a manual quote of a fund from a statement. The quote stored before each date is shown on stderr |
| `--import <file.csv>` | `Quote` rows from a CSV with columns `Date` and `Quote` (or `Value`), optionally `Security` (ISIN, ticker symbol or exact name; rows without one are for the matching security, which must then be unique). Other columns are ignored |
| `--test-feeds` | fetch the history and the latest quote of each matching security with its online quote feed, and show what came back: `OK` or `FAIL`, count, first and last date, last quote |

`--set` and `--import` print the rows; nothing is written to the file until you `pp apply` them.

```console
$ pp quotes alpha
== Alpha Fund (XX0000000001, , EUR, feed MANUAL)
  2025-01-02  50.0000
  2025-01-10  55.1235
  2 quotes; latest quote -

$ pp quotes "Some fund" --set 2025-09-30=244.50 > quotes.csv
$ pp quotes --invalid --format changes > delete-quotes.csv
$ pp quotes --held --test-feeds
```

### pp backfill

Downloads the full quote history of the matching securities from their quote feed and adds the missing dates to a
copy (`-o`). With Yahoo it gets every daily close Yahoo has (weekly when there is no daily data); other feeds are asked
for their full history. Before changing anything, it compares stored and downloaded quotes on the dates both have and
aborts when more than 1% of them differ by more than 0.01% (wrong ticker symbol or unit).

```
pp backfill [<securities>] -o <out.xml> [--source feed|ft] [--from <date>] [--to <date>] [--overwrite] [-n]
```

| Argument or option | Meaning |
|---|---|
| `<securities>` | the securities to fill (default: every security with an online quote feed); each match needs an online quote feed, unless `--source ft` |
| `-o, --output <out.xml>` | the copy to write |
| `--source ft` | download from FT Markets by `<ISIN>:<currency>` instead (funds whose Yahoo ticker symbol only has the latest quote): daily closes since inception, with 2 decimals. The security's quote feed is left unchanged. Needs the `<securities>` argument |
| `--from`, `--to` | only add the downloaded quotes in this range |
| `--overwrite` | also replace stored quotes that differ from the downloaded ones (default: keep them) |
| `-n, --dry-run` | download and report, write nothing |

When a security gets at most one quote for a period longer than a week (a Yahoo ticker symbol with only the latest
quote, see `pp search --check`), the command still writes what it got but warns and ends with exit code 3.

```sh
pp backfill IE00B4L5Y983 -o new.xml --dry-run
pp backfill "World Fund" -o new.xml --source ft --from 2020-01-01
```

### pp search

Searches Yahoo for ticker symbols, as the app does when you add a security: one table per query with ticker symbol,
name, exchange, type and currency. It does not need the portfolio file.

```
pp search <ISIN|name>... [--check] [--format table|json]
```

`--check` also fetches each ticker symbol's daily history through PP's Yahoo quote feed and shows its size and last
closes. Ticker symbols with a history come first; one returning at most one quote is marked `latest-only` (PP and
`pp backfill` would get no history from it) and warned about.

```sh
pp search IE00B4L5Y983 --check
```

## Change

Changes are prepared as data, applied to a copy, reviewed and only then promoted:

```
changes.csv  --pp apply-->  new.xml  --pp diff-->  review  --pp promote-->  portfolio file (with a backup)
```

### pp rebalance

The buys and sells that bring a securities account to target numbers of shares, valued at the quotes of a date, and
the net cash they move on the reference account. Unlike the app's *Rebalancing* view (target weights of a taxonomy),
the targets are numbers of shares, as an insurer's or employer's statement gives them after a switch.

```
pp rebalance <securities account> <targets.csv> [--date <date>] [--format table|json|changes] [--precise]
```

| Argument or option | Meaning |
|---|---|
| `<securities account>` | exact name of the securities account |
| `<targets.csv>` | columns `Security` (ISIN, ticker symbol or exact name) and `Shares` (target shares; `0` sells everything). Securities without a target are left as they are |
| `--date <date>` | date of the holdings and quotes (default today). A security without a quote on that date is valued at its last quote before it, with a warning |
| `--format changes` | the trades as a changes CSV, plus a balancing `Fees` (net cash positive) or `FeeRefund` (negative) row on the reference account so the cash does not move, as for an insurer's internal switch. Delete that row if the cash really moved |

```sh
pp rebalance "Life insurance units" targets.csv --date 2025-09-30
pp rebalance "Life insurance units" targets.csv --date 2025-09-30 --format changes > switch.csv
```

### pp apply

Applies a changes CSV to a copy of the portfolio file. The run is atomic: the first invalid row aborts with its line
number and nothing is written. After writing, the copy is reloaded and its cross-entries are checked. The CSV format,
its row types and its safety guards are described in [changes-csv.md](changes-csv.md).

```
pp apply <changes.csv> -o <out.xml> [-n] [-y] [--allow-duplicates] [--currency <code>]
```

| Option | Meaning |
|---|---|
| `-o, --output <out.xml>` | the copy to write (must differ from the portfolio file) |
| `-n, --dry-run` | validate and show the resulting balances of the touched accounts, write nothing |
| `-y, --yes` | confirm `Edit`, `Delete`, `Split` and `DeleteQuote` rows. Without it, a CSV containing them only runs as a dry run |
| `--allow-duplicates` | skip the guard against transactions identical to existing ones, and the guard against booking a split twice |
| `--currency <code>` | currency of new securities that have none in the `Note` column (default: the base currency) |

```console
$ cat changes.csv
Type,Cash Account,Date,Value,Note
Deposit,Cash B,2025-02-03,250,February savings

$ pp apply changes.csv -o new.xml --dry-run
+ 2025-02-03 Cash B DEPOSIT amt=250.00 "February savings"
-- resulting balances of touched accounts:
== 2025-02-03
  [cash]  Cash B  310.00
  TOTAL           310.00
...
DRY RUN: 1 rows validated, nothing written

$ pp apply changes.csv -o new.xml
+ 2025-02-03 Cash B DEPOSIT amt=250.00 "February savings"
applied 1 rows -> new.xml
```

A CSV with the column layout of earlier versions (`Owner`, `Cash`, ...) is still read, with a warning.

### pp diff

The differences between two files by UUID: transactions, filters, securities, quotes, attributes and taxonomies,
marked `+` added, `-` removed, `~` changed. Then it checks that every buy, sell and transfer of the newer file still
has its cross-entry.

```
pp diff [<before.xml>] <after.xml> [--brief] [--format table|json]
```

With one file, the older one is the portfolio file. `--brief` prints counts per account and security instead of
every line.

```console
$ pp diff new.xml --brief
DEPOSIT ACCOUNT    Cash B: 2 -> 3  (+1 -0 ~0)
securities 5 -> 5
cross-entry mismatches in after-file: 0
```

### pp promote

Replaces the portfolio file with a checked copy: the only command that writes the portfolio file itself. It refuses
while Portfolio Performance is running, checks that the new file loads, copies the portfolio file to
`<name>.<yyyy-mm-dd>.pre-<topic>.xml` next to it (`-2`, `-3`... when that exists), replaces it in one step and prints
the brief diff.

```
pp promote <new.xml> --topic <slug>
```

`--topic` says what the change is about, for the name of the backup: lower case letters, digits and `-`.

```sh
pp promote new.xml --topic broker-2025-10
```

## Verify

### pp check

Consistency checks of the selected accounts. Exit code 3 when something is found. It reports:

- deposit accounts with a negative balance and negative holdings;
- held securities whose latest quote is older than `--stale-days`, whose quote feed is manual or missing, or without
  ISIN;
- quotes dated before 1900 or after the date (`quote-date`), jumps between consecutive quotes larger than
  `--max-jump` that no stock split explains, and gaps longer than `--max-gap-days` while the security is held. A jump
  close to a usual split ratio that the next quote confirms comes with the `Split` row that would book it (check the
  split with the issuer before applying it);
- buys, sells and transfers whose cross-entry is broken.

```
pp check [--accounts <text> | --filter <name>] [--date <date>] [--stale-days <n>] [--max-jump <factor>]
         [--max-gap-days <n>] [--negative-tolerance <amount>] [--feeds] [--format table|json]
```

| Option | Meaning |
|---|---|
| `--date <date>` | check as of this date (default today) |
| `--stale-days <n>` | a held security's latest quote may be at most n days old (default 10) |
| `--max-jump <factor>` | flag consecutive quotes differing by more than this factor, up or down (default 5) |
| `--max-gap-days <n>` | flag consecutive quotes more than n days apart while held (default 30) |
| `--negative-tolerance <amount>` | report a deposit account only when its balance fell below -amount (default 0; e.g. `2` hides rounding blips of a few cents) |
| `--feeds` | also fetch the quotes of held securities with PP's quote feeds and report failing ones |

```console
$ pp check --date 2025-01-12
no-live-quote  Beta        feed none
no-live-quote  Alpha Fund  feed MANUAL
2 findings (as of 2025-01-12)
```

## A typical session

Reconciling an account with a statement:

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

## Migrating from earlier versions

The first public version of pp (0.1) used other command and option names. They were renamed after the words of the
Portfolio Performance app, and the portfolio file became an option. Old command names fail with a message naming the new one, and old options name their replacement.

| Before | Now |
|---|---|
| `pp report <xml> <filter> [date...]` | `pp statement [date...] --accounts <text>` (or `--filter <name>`) |
| `pp alloc <xml> [filter] --taxonomy <name>` | `pp taxonomy <name>` |
| `pp txns <xml> <filter> --security s` | `pp transactions --accounts <text> --securities s` |
| `pp groups <xml>` | `pp filters` |
| `pp fees <xml>` | `pp ter` |
| `pp perf <xml> <filter> --by year` | `pp performance --accounts <text> --per year` |
| `pp flows <xml> <filter>` | `pp net-deposits --accounts <text>` |
| `pp income <xml> [filter] --securities` | `pp payments --per-security` |
| `pp risk <xml> <filter> --by year` | `pp risk --accounts <text> --per year` |
| `pp prices <xml> <security>` | `pp quotes <securities>` |
| `pp feed-test <xml> [filter] [--held]` | `pp quotes [<securities>] [--held] --test-feeds` |
| `pp lookup <ISIN>` | `pp search <ISIN>` |
| `pp solve <xml> <account> <date> <targets.csv> --changes out.csv` | `pp rebalance <account> <targets.csv> --date <date> --format changes > out.csv` |
| `pp apply <in.xml> <out.xml> <changes.csv>` | `pp apply <changes.csv> -f <in.xml> -o <out.xml>` |
| `pp cmp <before.xml> <after.xml>` | `pp diff <before.xml> <after.xml>` (or `pp diff <after.xml>` with `-f`) |
| `pp backfill <in.xml> <out.xml> <security>` | `pp backfill <securities> -f <in.xml> -o <out.xml>` |
| `pp install <new.xml> <real.xml> --topic t` | `pp promote <new.xml> -f <real.xml> --topic t` |
| `pp check <xml> [filter] --as-of d --min-negative x` | `pp check --accounts <text> --date d --negative-tolerance x` |

| Option before | Now |
|---|---|
| `<xml>` (first argument) | `-f <file.xml>` or `PP_FILE` |
| `<filter>`, `<filter\|group>` | `--accounts <text,...>` or `--filter <name>`; neither selects all accounts |
| `--json`, `--csv`, `--as-changes` | `--format json`, `--format csv`, `--format changes` |
| `--by`, `--every` | `--per` |
| `--unassigned` | `--without-classification` |

The changes CSV uses PP's column names (`Cash Account`, `Securities Account`, `Offset Account`, `Filter`,
`Security Name`, `Ticker Symbol`, `Quote Feed`) and the row types `Filter`, `SetFilter`, `Quote` and `DeleteQuote`
replace `Group`, `SetGroup`, `Price` and `DeletePrice`. Files in the old layout are still read, with a warning; see
[changes-csv.md](changes-csv.md). JSON output follows the same words (`netDeposits`, `delta`, `securitiesAccounts`,
`withoutClassification`...).
