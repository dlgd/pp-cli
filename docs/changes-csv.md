# Changes CSV (`pp apply`)

All changes to a PP file are declared in one CSV, which can be reviewed before anything is written. With the
portfolio file set once (`export PP_FILE=portfolio.xml`, or `-f portfolio.xml` on each command):

```
pp apply changes.csv -o new.xml --dry-run   # validate, show resulting balances
pp apply changes.csv -o new.xml             # write the copy
pp diff new.xml                             # review what changed against the portfolio file
pp promote new.xml --topic <slug>           # back up the portfolio file and replace it (PP closed)
```

The commands and their options are described in the [command guide](usage.md); this page is the reference of the CSV.

## Format

- UTF-8 (a byte order mark is fine), comma-separated, RFC 4180 quoting (quote cells containing commas), header line
  required.
- Spreadsheet exports with `;` separators (Excel in French, German…) are read too: when the header has a `;` and no
  `,`, fields are split on `;` and `Shares`, `Value`, `Fees` and `Taxes` accept a decimal comma (`1234,56`).
  Thousands separators (`1 234,56`, `1,234.56`) are refused. Other values (`Target`) keep `.` decimals. The same
  holds for `pp quotes --import` (`Quote`/`Value`) and `pp rebalance` targets (`Shares`).
- Lines starting with `#` are comments; blank lines are ignored.
- Columns, in any order (missing columns read as empty, unknown columns are an error):

  `Type,Cash Account,Securities Account,Offset Account,Filter,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,Fees,Taxes,Note,Quote Feed,Target`

  The names follow PP's own CSV import, so `Cash Account` is what the app elsewhere calls a **deposit account**.
  Each row type uses some of the columns (see the tables below); a value in a column the type does not use aborts.
- Numbers use `.` as decimal separator and are never negative. They are converted exactly (no floating point) and
  rounded half-up to cents (amounts) or 8 decimals (shares, quotes).
- Dates are `yyyy-mm-dd`.
- `Account` and `Portfolio` rows are applied first, then all other rows, each set in file order. So one CSV can
  open an account and fill it, and a `Security` row can be used by later rows. The run is atomic: the first invalid
  row aborts with its line number and nothing is written.
- The layout of pp 0.1 (columns `Owner`, `Cash`, `Security`, `Ticker`, `Feed`, the account in `Owner` and the other
  account of a transfer in `Target`) and its row types `Group`, `SetGroup`, `Price` and `DeletePrice` are still read,
  with a warning on stderr. They are deprecated and will be removed; a header mixing old and new column names aborts.

## Resolving names

- The account a row is about goes in `Cash Account` for deposit-account rows, in `Securities Account` for
  securities-account rows and in `Filter` for filter rows; the tables below say which. Account names are exact deposit
  or securities account names (surrounding blanks ignored). `Offset Account` is the destination of a transfer.
  Filter names are the trimmed names `pp filters` lists, with their members.
- A security is resolved by `ISIN` if given, else `Ticker Symbol`, else the exact trimmed `Security Name`. Real files
  often contain names with trailing blanks; they still match.
- Every lookup must match exactly one object. Otherwise the run aborts and lists the candidates.

## Accounts

| Type | Columns | Effect |
|---|---|---|
| `Account` | `Cash Account` = name, optional currency as a 3-letter code in `Note` (default: the file's base currency) | Creates a deposit account |
| `Portfolio` | `Securities Account` = name, `Cash Account` = reference account | Creates a securities account whose reference account is `Cash Account` |

Both abort when the name (trimmed) is already used by any deposit or securities account. The reference account of a
`Portfolio` must exist: in the file, or created by an `Account` row **earlier** in the CSV. Other columns must be
empty. Example, a new retirement plan with its deposit account and its unit-linked securities account, then its
first booking:

```csv
Type,Cash Account,Securities Account,Offset Account,Filter,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,Fees,Taxes,Note,Quote Feed,Target
Account,PER cash,,,,,,,,,,,,,,
Portfolio,PER cash,PER units,,,,,,,,,,,,,
Deposit,PER cash,,,,2026-10-01,,,,,1000,,,,,
Buy,,PER units,,,2026-10-02,,XX0000000009,,40,1000,,,,,
```

Contract fees (a yearly rate on an account's value, e.g. an assurance-vie's management fee on its unit-linked
value or on its euro fund) are stored on the account:

| Type | Columns | Effect |
|---|---|---|
| `SetAccount` | `Cash Account` = deposit account **or** `Securities Account` = securities account (not both), `Target` = `contractFee=0.6%` (key case-insensitive; empty value clears) | Sets or clears the account's contract fee |

The rate needs a `%` sign (stored as PP does, as the fraction 0.006) and may not be negative. It goes into a
user-defined percentage attribute type named `Contract fee` (one for deposit accounts, one for securities accounts,
as PP keeps attribute types per kind of object), created when missing; a type of that name that is not a percentage
aborts. `pp ter` reads the rates (`--contract-fees` overrides them), `pp diff` shows
`~ DEPOSIT ACCOUNT name: contractFee  -> 0.6%` (or `SECURITIES ACCOUNT`). Setting the rate already stored is logged
as unchanged. Other columns must be empty.

```csv
Type,Cash Account,Securities Account,Offset Account,Filter,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,Fees,Taxes,Note,Quote Feed,Target
SetAccount,,AV units,,,,,,,,,,,,,contractFee=0.5%
SetAccount,AV euro fund,,,,,,,,,,,,,,contractFee=0.6%
```

## Filters

Filters are PP's named sets of accounts (the *Filter* menu of most views), stored in the file's settings. Their
members are deposit and securities accounts.

| Type | Columns | Effect |
|---|---|---|
| `Filter` | `Filter` = filter name, `Target` = members `name;name`, optional `Note` = `after=<filter name>` | Creates the filter, after the named filter or else last in the menu |
| `SetFilter` | `Filter` = filter name, `Target` = `add=name;name;remove=name;name` (either part optional, any order) | Adds and removes members |

Member names are exact deposit or securities account names: each must match exactly one deposit **or** securities
account. `Filter` aborts when a filter with that name exists or a member is listed twice; `SetFilter` aborts when the
filter does not exist, a member to add is already in it, a member to remove is not in it, a name is listed twice, or
no member would be left (PP hides an empty filter). Members keep their order and weights; new ones are appended with
full weight. Other columns must be empty; quote a name containing a comma.

Filter rows run in file order with the other rows (after `Account`/`Portfolio`), so a CSV can open a contract's
accounts and add them to the user's filters. `pp diff` shows `+ FILTER`, `- FILTER` and
`~ FILTER name: + member, - member`; `pp statement --filter "<filter name>"` reports exactly the members of a filter.

```csv
Type,Cash Account,Securities Account,Offset Account,Filter,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,Fees,Taxes,Note,Quote Feed,Target
Filter,,,,PER,,,,,,,,,after=PEE,,PER units;PER cash
SetFilter,,,,"Locked (PER, PEE)",,,,,,,,,,,add=PER units;PER cash
```

## Transaction rows

| Type | Account column | Other columns | Effect |
|---|---|---|---|
| `Buy`, `Sell` | `Securities Account` | `Cash Account` (default: the reference account), security, `Shares`, `Value` = cash moved (gross), optional `Fees`, `Taxes` | Buy/sell with cross-entry in the deposit account |
| `Deposit`, `Removal`, `Interest`, `Fees`, `Taxes`, `FeeRefund`, `TaxRefund` | `Cash Account` | `Value`; `Fees`/`Taxes` units on `Interest`; optional security on fee/tax rows | Deposit account transaction |
| `Dividend` | `Cash Account` | security, `Value`, optional `Shares`, `Fees`, `Taxes` | Dividend linked to the security |
| `DeliveryIn`, `DeliveryOut` | `Securities Account` | security, `Shares`, `Value`, optional `Fees`, `Taxes` | Inbound/outbound delivery, no cash |
| `TransferCash` | `Cash Account` = source | `Offset Account` = destination deposit account, `Value` | Cash transfer (same currency) |
| `TransferSecurity` | `Securities Account` = source | `Offset Account` = destination securities account, security, `Shares`, `Value` | Security transfer |

`Note` is stored as the transaction note. The security's currency must match the deposit account's
(foreign-currency bookings are not supported and abort).

**Duplicate guard**: a row identical (account, date, type, security, shares, amount) to a transaction already in
the input file aborts, so re-applying a CSV is harmless. Use `--allow-duplicates` for genuine repeats. Identical rows
within one CSV are allowed.

## Securities and quotes

| Type | Columns | Effect |
|---|---|---|
| `Quote` | security, `Date`, `Value` (the quote) | Adds the historical quote, or replaces the one stored at that date |
| `DeleteQuote` | security, and either `Date` or `Target` = `from=yyyy-mm-dd;to=yyyy-mm-dd` (inclusive, either bound optional) | Deletes the quote stored at that date, or every historical quote in the range |
| `Security` | `Security Name`, optional `ISIN`, `Ticker Symbol`, `Quote Feed` (`YAHOO`, `MANUAL`… default `MANUAL`), currency as a 3-letter code in `Note` (default: `--currency` or the file's base currency) | Creates a security. Aborts if the name, ISIN or ticker symbol is already used |
| `SetSecurity` | security (resolved by its **current** ISIN/ticker symbol/name), `Target` = `key=value;key=value` with keys `name`, `isin`, `ticker`, `wkn`, `feed`, `retired` (`true`/`false`), or an attribute key as `pp securities --attributes` prints it (`ter`, `managementFee`, `acquisitionFee`, `vendor`, a user-defined attribute by name; case-insensitive); an empty value clears | Updates attributes |

`DeleteQuote` is destructive and only runs with `--yes`. A single-date row aborts when no quote is stored at that
date; a range may match nothing (the log says so, so re-applying the CSV is harmless). The latest quote is never
touched. The log lists each removed quote, or for more than 20 the count with the first and last one; `pp diff`
shows them under `quote rows:` as `<security>: +0 -n`. `pp quotes --invalid --format changes` writes these rows for
every security with quotes dated before 1900 or after today (what `pp check` reports as `quote-date`). Example, junk
quotes dated in years 0006..0037:

```csv
Type,Cash Account,Securities Account,Offset Account,Filter,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,Fees,Taxes,Note,Quote Feed,Target
DeleteQuote,,,,,,,XX0000000009,,,,,,,,to=1899-12-31
```

Manual quotes (SCPI, unlisted funds) from a statement: `pp quotes <security> --set 2026-09-30=244.50` or
`pp quotes --import quotes.csv` (columns `Date`, `Quote` or `Value`, optional `Security` = ISIN, ticker symbol or
exact name) print the `Quote` rows, the security by ISIN, else ticker symbol, else name. Redirect them to a file
(`> quotes.csv`) and apply it.

Percentage attributes need a `%` sign (`ter=0.29%`, stored as PP does, as the fraction 0.0029); a bare number
aborts, so `0.29` cannot silently become 29%. `pp ter --format changes` prints the held securities without a TER as
`SetSecurity` rows with `ter=?%`, a placeholder that aborts until replaced by the KID's figure:

```csv
Type,Cash Account,Securities Account,Offset Account,Filter,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,Fees,Taxes,Note,Quote Feed,Target
SetSecurity,,,,,,,XX0000000009,,,,,,,,ter=0.29%
SetSecurity,,,,,,Some SCPI,,,,,,,,,ter=1.2%;vendor=Some manager
```

Quote feed ids are those of PP (`pp securities` shows them; `YAHOO` is the usual one, see `pp search` for ticker
symbols and `pp quotes --test-feeds` to try a feed).

## Taxonomies

Taxonomies are PP's classifications ("Asset Allocation", "Regions (MSCI)"...), used by `pp taxonomy` and the app's
taxonomy views. Securities and deposit accounts are assigned to their categories, possibly partially.

| Type | Columns | Effect |
|---|---|---|
| `SetClassification` | a security (`ISIN`, `Ticker Symbol` or `Security Name`) **or** `Cash Account` = deposit account, `Target` = `taxonomy=<name or id>;category=<id, name or path>`, optional `;weight=<percent>` | Assigns it to the category |

- `taxonomy` is resolved like `pp taxonomy <taxonomy>`: id, else exact name (case-insensitive); when several
  taxonomies share the name only those with assignments count, and an ambiguity aborts with their ids.
- `category` is the category's id, its exact name (case-insensitive), or, when names repeat, its path from the top
  level with ` > ` (`Bonds > Government`). An unknown or ambiguous category aborts and lists the candidates.
- Without `weight`, all assignments of the security or deposit account in that taxonomy are replaced by 100% in the
  category. With `weight` (`60` or `60%`, at most 2 decimals), only its assignment to that category is set and the
  others are kept: the total may not exceed 100%; `weight=0` removes the assignment.
- The log shows the assignments before and after; `pp diff` shows `~ TAXONOMY <name>: <security>: before -> after`.

`pp taxonomy <taxonomy> --without-classification --format changes` prints the lines without classification as rows
with the taxonomy given by id and an empty category to fill in (a row left empty aborts):

```csv
Type,Cash Account,Securities Account,Offset Account,Filter,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,Fees,Taxes,Note,Quote Feed,Target
SetClassification,,,,,,,XX0000000009,,,,,,,,taxonomy=Asset Allocation;category=Equity
SetClassification,Broker cash,,,,,,,,,,,,,,taxonomy=3ea60775-cc69-46ac-9b23-fcf423716ea5;category=Cash > Savings
SetClassification,,,,,,,XX0000000010,,,,,,,,taxonomy=Asset Allocation;category=Bonds;weight=40
```

## Stock splits

| Type | Columns | Effect |
|---|---|---|
| `Split` | security, `Date` = ex-date, `Value` = ratio, optional `Note` (only a comment) | Books the split the way PP's *Stock split* wizard does |

The ratio is `new:old`, new shares per old share: `100:1` (each share becomes 100), `1:10` (reverse split: ten shares
become one), `3:2`. A bare decimal `n` means `n:1`. Both terms must be positive and different.

Everything strictly **before** the ex-date is adjusted, exactly like the wizard (`StockSplitModel.applyChanges`):

- every transaction of the security, in all securities accounts (buy, sell, deliveries, both sides of security
  transfers) and the dividend/interest/fee/tax rows that reference it: shares × ratio, amounts unchanged. Buy/sell
  and transfers go through their cross-entry, so both sides stay consistent and deposit account balances do not move;
- every historical quote: value ÷ ratio, rounded half-up to 8 decimals (exact decimals, no floating point). Quotes on
  or after the ex-date and the latest quote are left alone;
- a *stock split* event `new:old` is added to the security at the ex-date (shown in PP's chart and events list).

Only the security columns, `Date`, `Value` and `Note` may be filled. The run aborts when the security has no
transaction or no historical quote before the ex-date.

**Split guard**: a split cannot be detected by the duplicate guard (nothing is added), so a `Split` row also aborts
when the security already has a split event on that date, or when the quotes already look adjusted: the jump from
the last quote before the ex-date to the first one on or after it (or the latest quote) is closer to 1 than to the
ratio. Without a quote on or after the date this check is skipped and the log says so. `--allow-duplicates` skips
both checks (e.g. a small ratio such as `21:20`, where the jump is within normal quote moves).

A `Split` row is destructive and, like `Edit`/`Delete`, only runs with `--yes`. The dry run lists every transaction
with its shares before and after, and the number of quote rows changed with the first and last old -> new values.
`pp diff` then shows the transactions as modified, the quote rows as `<security>: +0 ~n` and the new `splits`
attribute.

## Editing and deleting existing transactions

Find the transaction's UUID with `pp transactions`. A buy, sell or transfer has one UUID per side
(`pp transactions --accounts <deposit account>` shows the cash side); either one works and the other side is updated
too.

| Type | Columns | Effect |
|---|---|---|
| `Edit` | `Target` = UUID, any of `Date`, `Value`, `Shares`, `Note` | Changes the transaction and the other side of its cross-entry (buy/sell, transfers) |
| `Delete` | `Target` = UUID | Deletes the transaction and the other side of its cross-entry |

A CSV containing `Edit`, `Delete`, `Split` or `DeleteQuote` rows only runs with `--yes`; without it the run prints
the before/after lines and writes nothing.

## Example

```csv
Type,Cash Account,Securities Account,Offset Account,Filter,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,Fees,Taxes,Note,Quote Feed,Target
# new fund, quotes from Yahoo
Security,,,,,,World Equity Fund,XX0000000009,0P0000XXXX.F,,,,,,YAHOO,
# employee payment + employer top-up, invested in the fund
Deposit,Savings cash,,,,2026-07-01,,,,,4751.23,,,Payment 1281.00 + top-up 3470.23,,
Buy,Savings cash,Savings securities,,,2026-07-01,,XX0000000009,,388.6582,4751.23,,,,,
# move cash between two deposit accounts
TransferCash,Savings cash,,Broker cash,,2026-07-15,,,,,500,,,,,
# quote from the statement until the quote feed catches up
Quote,,,,,2026-10-28,,XX0000000009,,,12.3180,,,,,
# fix an attribute of an existing security
SetSecurity,,,,,,Old Fund Name,,,,,,,,,isin=XX0000000010;feed=YAHOO
```

A 1:100 split (needs `--yes`):

```csv
Type,Cash Account,Securities Account,Offset Account,Filter,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,Fees,Taxes,Note,Quote Feed,Target
Split,,,,,2026-10-27,S&P 500 ETF,XX0000000011,,,100:1,,,1:100 split,,
```
