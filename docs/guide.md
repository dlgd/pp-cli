# pp guide

How to use `pp`: getting started, the words and conventions every command shares, then a tour of the commands with
example output. For the exact arguments and options of each command, see the [command reference](commands.md), which
is generated from `pp <command> --help`. The changes CSV that `pp apply` reads has its own reference:
[changes-csv.md](changes-csv.md).

All examples use a made-up portfolio: two deposit accounts (`Cash A`, `Cash B`), two securities accounts (`Depot`,
`Depot 2`), two securities (`Alpha Fund`, `Beta`) and one filter (`Broker` = `Cash A` + `Depot`).

- [Getting started](#getting-started)
- [A typical session](#a-typical-session): reconciling an account with a statement
- [Conventions](#conventions): words, selecting accounts, matching securities, dates and periods, output formats,
  exit codes
- A tour of the commands
  - [Inspect](#inspect): [statement](#pp-statement), [transactions](#pp-transactions), [securities](#pp-securities),
    [filters](#pp-filters), [taxonomy](#pp-taxonomy)
  - [Analyze](#analyze): [performance](#pp-performance), [net-deposits](#pp-net-deposits),
    [payments](#pp-payments), [risk](#pp-risk), [ter](#pp-ter)
  - [Quotes](#quotes): [quotes](#pp-quotes), [backfill](#pp-backfill), [search](#pp-search)
  - [Change](#change): [rebalance](#pp-rebalance), [apply](#pp-apply), [diff](#pp-diff), [promote](#pp-promote)
  - [Verify](#verify): [check](#pp-check)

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

## A typical session

Reconciling an account with a statement, from reading to promoting the corrected file:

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

All arguments and options: [`pp statement` in the command reference](commands.md#pp-statement).

### pp transactions

The transactions of the selected accounts, sorted by date: date, account, type, security, shares, amount, currency,
the account on the other side of a cross-entry (`x:Cash A`), UUID and note. The UUID is what `Edit` and `Delete` rows
of a changes CSV refer to. A buy, sell or transfer has one transaction per side, each with its own UUID; each account
lists its own side.

```console
$ pp transactions --accounts depot --to 2025-01-05
date        account  type  security     shares  amount  cur  cross     uuid                                  note
2025-01-02  Depot    BUY   Alpha Fund  10.0000  505.00  EUR  x:Cash A  0efb77d8-3f65-409b-a3e0-1d971699e313
2025-01-03  Depot    SELL  Alpha Fund   2.0000  110.00  EUR  x:Cash A  41292ac0-37be-4340-a045-1779edb8b5d9
2 transactions
```

All arguments and options: [`pp transactions` in the command reference](commands.md#pp-transactions).

### pp securities

The securities with ISIN, ticker symbol, WKN, quote feed, number of historical quotes, first and last quote date,
last quote, latest quote and whether they are retired.

```console
$ pp securities
name        isin          ticker  wkn  feed    quotes  first       last        last quote  latest  retired
Alpha Fund  XX0000000001               MANUAL       2  2025-01-02  2025-01-10     55.1235
Beta        XX0000000002  BETA    B1                1  2025-01-02  2025-01-02     10.0000          retired
...
```

All arguments and options: [`pp securities` in the command reference](commands.md#pp-securities).

### pp filters

PP's filters (the *Filter* menu of the app) in menu order, each with its members in stored order: `DEPOSIT ACCOUNT`
or `SECURITIES ACCOUNT`, name, and weight when it is not 100%. A member whose account no longer exists shows as
`MISSING` with its UUID (PP ignores it). The names printed are those `--filter` and `--liquidity` take.

```console
$ pp filters
Broker  (2 members)
  DEPOSIT ACCOUNT     Cash A
  SECURITIES ACCOUNT  Depot
```

Filters are created and changed with `Filter` and `SetFilter` rows of a changes CSV.

All arguments and options: [`pp filters` in the command reference](commands.md#pp-filters).

### pp taxonomy

Value and weight per top-level category of a PP taxonomy (e.g. *Asset Allocation*) at a date, computed like the
app's taxonomy charts: deposit accounts count under the category they are assigned to, and partial assignments split
a line's value. The value assigned to no category shows as `(without classification)`, with a warning. Each
category lists its lines with the date of the quote used.

```sh
pp taxonomy "Asset Allocation"
pp taxonomy "Asset Allocation" --without-classification --format changes > classify.csv
# fill in the categories, then: pp apply classify.csv -o new.xml
```

All arguments and options: [`pp taxonomy` in the command reference](commands.md#pp-taxonomy).

## Analyze

### pp performance

The performance of the selection over a reporting period, with PP's engine and definitions (the app's *Performance*
view with the same filter): value at the start and the end, net deposits, earnings, fees, taxes, delta, TTWROR (and
TTWROR p.a. for periods of a year or more) and IRR (annualized).

```console
$ pp performance --filter Broker --from 2024-12-31 --to 2025-01-31
== performance  (EUR, rates as PP: TTWROR time-weighted, IRR annualized)
  period                  start     end  net deposits  earnings  fees  taxes  delta  TTWROR  TTWROR p.a.  IRR p.a.
  2024-12-31..2025-01-31   0.00  980.18        920.01     15.45  5.50   3.00  60.17   6.38%            -   113.85%
```

Warnings from PP (e.g. missing quotes) go to stderr, as does a warning when [`pp net-deposits`](#pp-net-deposits)
for the same selection and period does not add up to PP's net deposits.

All arguments and options: [`pp performance` in the command reference](commands.md#pp-performance).

### pp net-deposits

What crosses the boundary of the selection over a reporting period: PP's *Net Deposits*, on which its performance
figures are computed. Deposits and removals, inbound and outbound deliveries, and transfers, buys and sells whose
other side is outside the selection. Moves between two selected accounts are internal and not listed. Amounts are in
the base currency, positive when entering the selection, negative when leaving it, with the UUID and the other side.
Earnings, fees and taxes are not deposits: see [`pp payments`](#pp-payments).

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

All arguments and options: [`pp net-deposits` in the command reference](commands.md#pp-net-deposits).

### pp payments

Earnings, fees and taxes of the selection per period, as the app's *Payments* view: the earnings of
`pp performance` split into dividends (linked to a security) and interest (the others, net of interest charges).
Earnings are gross: the taxes and fees withheld on a dividend count as taxes and fees. Fees and taxes include those of
buys and sells. Earnings of securities not held in a selected securities account count as deposits, not earnings:
select the securities account together with its deposit account.

```console
$ pp payments --from 2024-12-31 --to 2025-01-31
== payments  (EUR, earnings gross of the taxes and fees withheld)
  period                  dividends  interest  earnings  fees  taxes   net
  2024-12-31..2025-01-31      14.34      1.11     15.45  5.50   3.00  6.95
```

All arguments and options: [`pp payments` in the command reference](commands.md#pp-payments).

### pp risk

PP's *risk indicators* of the selection, on the TTWROR series of `pp performance`: volatility and semideviation of the
daily log returns (trading days while invested), as PP shows them and scaled to a year (x sqrt(365.25 / days of the
period)); the maximum drawdown with its peak and trough dates, the maximum drawdown duration and the longest recovery.

Run [`pp check`](#pp-check) first: junk or stale quotes make volatility and drawdowns meaningless.

All arguments and options: [`pp risk` in the command reference](commands.md#pp-risk).

### pp ter

The value-weighted TER of the securities held in the selected securities accounts, per securities account and overall,
and their yearly cost. Each security's *Total Expense Ratio (TER)* attribute is weighted by its value at the end of the
date; the TER is averaged over the lines that have one, and lines without a TER are listed with a warning. Contract
fees (a yearly rate on an account's value, e.g. the management fee of a life insurance contract) are read from the
file and added: the contract rate, its yearly cost and the total. Selected deposit accounts are included only when
they have a contract fee.

```sh
pp ter --contract-fees "Life insurance units=0.6%"
pp ter --format changes > ter.csv
```

All arguments and options: [`pp ter` in the command reference](commands.md#pp-ter).

## Quotes

### pp quotes

The historical quotes (date, quote) and the latest quote of the matching securities. The same command prepares
`Quote` rows from a statement and tests the quote feeds.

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

All arguments and options: [`pp quotes` in the command reference](commands.md#pp-quotes).

### pp backfill

Downloads the full quote history of the matching securities from their quote feed and adds the missing dates to a
copy (`-o`). With Yahoo it gets every daily close Yahoo has (weekly when there is no daily data); other feeds are asked
for their full history. Before changing anything, it compares stored and downloaded quotes on the dates both have and
aborts when more than 1% of them differ by more than 0.01% (wrong ticker symbol or unit).

When a security gets at most one quote for a period longer than a week (a Yahoo ticker symbol with only the latest
quote, see `pp search --check`), the command still writes what it got but warns and ends with exit code 3.

```sh
pp backfill IE00B4L5Y983 -o new.xml --dry-run
pp backfill "World Fund" -o new.xml --source ft --from 2020-01-01
```

All arguments and options: [`pp backfill` in the command reference](commands.md#pp-backfill).

### pp search

Searches Yahoo for ticker symbols, as the app does when you add a security: one table per query with ticker symbol,
name, exchange, type and currency. It does not need the portfolio file.

`--check` also fetches each ticker symbol's daily history through PP's Yahoo quote feed and shows its size and last
closes. Ticker symbols with a history come first; one returning at most one quote is marked `latest-only` (PP and
`pp backfill` would get no history from it) and warned about.

```sh
pp search IE00B4L5Y983 --check
```

All arguments and options: [`pp search` in the command reference](commands.md#pp-search).

## Change

Changes are prepared as data, applied to a copy, reviewed and only then promoted:

```
changes.csv  --pp apply-->  new.xml  --pp diff-->  review  --pp promote-->  portfolio file (with a backup)
```

### pp rebalance

The buys and sells that bring a securities account to target numbers of shares, valued at the quotes of a date, and
the net cash they move on the reference account. Unlike the app's *Rebalancing* view (target weights of a taxonomy),
the targets are numbers of shares, as an insurer's or employer's statement gives them after a switch.

```sh
pp rebalance "Life insurance units" targets.csv --date 2025-09-30
pp rebalance "Life insurance units" targets.csv --date 2025-09-30 --format changes > switch.csv
```

All arguments and options: [`pp rebalance` in the command reference](commands.md#pp-rebalance).

### pp apply

Applies a changes CSV to a copy of the portfolio file. The run is atomic: the first invalid row aborts with its line
number and nothing is written. After writing, the copy is reloaded and its cross-entries are checked. The CSV format,
its row types and its safety guards are described in [changes-csv.md](changes-csv.md).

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

All arguments and options: [`pp apply` in the command reference](commands.md#pp-apply).

### pp diff

The differences between two files by UUID: transactions, filters, securities, quotes, attributes and taxonomies,
marked `+` added, `-` removed, `~` changed. Then it checks that every buy, sell and transfer of the newer file still
has its cross-entry.

With one file, the older one is the portfolio file. `--brief` prints counts per account and security instead of
every line.

```console
$ pp diff new.xml --brief
DEPOSIT ACCOUNT    Cash B: 2 -> 3  (+1 -0 ~0)
securities 5 -> 5
cross-entry mismatches in after-file: 0
```

All arguments and options: [`pp diff` in the command reference](commands.md#pp-diff).

### pp promote

Replaces the portfolio file with a checked copy: the only command that writes the portfolio file itself. It refuses
while Portfolio Performance is running, checks that the new file loads, copies the portfolio file to
`<name>.<yyyy-mm-dd>.pre-<topic>.xml` next to it (`-2`, `-3`... when that exists), replaces it in one step and prints
the brief diff.

`--topic` says what the change is about, for the name of the backup: lower case letters, digits and `-`.

```sh
pp promote new.xml --topic broker-2025-10
```

All arguments and options: [`pp promote` in the command reference](commands.md#pp-promote).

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

```console
$ pp check --date 2025-01-12
no-live-quote  Beta        feed none
no-live-quote  Alpha Fund  feed MANUAL
2 findings (as of 2025-01-12)
```

All arguments and options: [`pp check` in the command reference](commands.md#pp-check).
