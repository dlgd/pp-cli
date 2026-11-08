# Changes CSV (`pp apply`)

All changes to a PP file are declared in one CSV, which can be reviewed before anything is written:

```
pp apply portfolio.xml /tmp/new.xml changes.csv --dry-run   # validate, show resulting balances
pp apply portfolio.xml /tmp/new.xml changes.csv             # write the copy
pp cmp portfolio.xml /tmp/new.xml                           # review what changed
```

## Format

- UTF-8 (a byte order mark is fine), comma-separated, RFC 4180 quoting (quote cells containing commas), header line
  required.
- Spreadsheet exports with `;` separators (Excel in French, German…) are read too: when the header has a `;` and no
  `,`, fields are split on `;` and `Shares`, `Value`, `Fees` and `Taxes` accept a decimal comma (`1234,56`).
  Thousands separators (`1 234,56`, `1,234.56`) are refused. Other values (`Target`) keep `.` decimals. The same
  holds for `pp prices --import` (`Price`/`Value`) and `pp solve` targets (`Shares`).
- Lines starting with `#` are comments; blank lines are ignored.
- Columns, in any order (missing columns read as empty, unknown columns are an error):

  `Type,Owner,Cash,Date,Security,ISIN,Ticker,Shares,Value,Fees,Taxes,Note,Feed,Target`

- Numbers use `.` as decimal separator and are never negative. They are converted exactly (no floating point) and
  rounded half-up to cents (amounts) or 8 decimals (shares, prices).
- Dates are `yyyy-mm-dd`.
- `Account` and `Portfolio` rows are applied first, then all other rows, each group in file order. So one CSV can
  open an account and fill it, and a `Security` row can be used by later rows. The run is atomic: the first invalid
  row aborts with its line number and nothing is written.
- The header of the former `ApplyCsv` helper (`Owner,Cash,Date,Type,Security Name,ISIN,Ticker,Shares,Value,Note`) is
  accepted; `Security Name` maps to `Security`.

## Resolving names

- `Owner`, `Cash` and `Target` (for transfers and groups) are exact account or securities-account names (surrounding
  blanks ignored); for `Group`/`SetGroup`, `Owner` is a group name. `pp groups <xml>` lists the group names and
  their members.
- A security is resolved by `ISIN` if given, else `Ticker`, else the exact trimmed `Security` name. Real files often
  contain names with trailing blanks; they still match.
- Every lookup must match exactly one object. Otherwise the run aborts and lists the candidates.

## Accounts

| Type | Columns | Effect |
|---|---|---|
| `Account` | `Owner` = name, optional currency as a 3-letter code in `Note` (default: the file's base currency) | Creates a deposit (cash) account |
| `Portfolio` | `Owner` = name, `Cash` = reference account | Creates a securities account whose reference account is `Cash` |

Both abort when the name (trimmed) is already used by any deposit or securities account. The reference account of a
`Portfolio` must exist: in the file, or created by an `Account` row **earlier** in the CSV. Other columns must be
empty. Example, a new retirement plan with its cash and unit-linked accounts, then its first booking:

```csv
Type,Owner,Cash,Date,Security,ISIN,Ticker,Shares,Value,Fees,Taxes,Note,Feed,Target
Account,PER cash,,,,,,,,,,,,
Portfolio,PER units,PER cash,,,,,,,,,,,
Deposit,PER cash,,2026-10-01,,,,,1000,,,,,
Buy,PER units,,2026-10-02,,XX0000000009,,40,1000,,,,,
```

Contract fees (a yearly rate on an account's value, e.g. an assurance-vie's management fee on its unit-linked
value or on its euro fund) are stored on the account:

| Type | Columns | Effect |
|---|---|---|
| `SetAccount` | `Owner` = deposit or securities account, `Target` = `contractFee=0.6%` (key case-insensitive; empty value clears) | Sets or clears the account's contract fee |

The rate needs a `%` sign (stored as PP does, as the fraction 0.006) and may not be negative. It goes into a
user-defined percentage attribute type named `Contract fee` (one for deposit accounts, one for securities accounts,
as PP keeps attribute types per kind of object), created when missing; a type of that name that is not a percentage aborts. `pp fees`
reads the rates (`--contract-fees` overrides them), `pp cmp` shows `~ ACCOUNT name: contractFee  -> 0.6%`. Setting
the rate already stored is logged as unchanged. Other columns must be empty.

```csv
Type,Owner,Cash,Date,Security,ISIN,Ticker,Shares,Value,Fees,Taxes,Note,Feed,Target
SetAccount,AV units,,,,,,,,,,,,contractFee=0.5%
SetAccount,AV euro fund,,,,,,,,,,,,contractFee=0.6%
```

## Groups

Groups are PP's custom filters (the *Filter* menu of most views), stored in the file's settings. Their members are
deposit and securities accounts.

| Type | Columns | Effect |
|---|---|---|
| `Group` | `Owner` = group name, `Target` = members `name;name`, optional `Note` = `after=<group name>` | Creates the group, after the named group or else last in the menu |
| `SetGroup` | `Owner` = group name, `Target` = `add=name;name;remove=name;name` (either part optional, any order) | Adds and removes members |

Member names are exact account or securities-account names, resolved like `Owner`: each must match exactly one
deposit **or** securities account. `Group` aborts when a group with that name exists or a member is listed twice;
`SetGroup` aborts when the group does not exist, a member to add is already in it, a member to remove is not in it, a
name is listed twice, or no member would be left (PP hides an empty group). Members keep their order and weights;
new ones are appended with full weight. Other columns must be empty; quote a name containing a comma.

Group rows run in file order with the other rows (after `Account`/`Portfolio`), so a CSV can open a contract's
accounts and file them into the user's groups. `pp cmp` shows `+ GROUP`, `- GROUP` and `~ GROUP name: + member,
- member`; `pp report <xml> "<group name>"` reports exactly the members of a group.

```csv
Type,Owner,Cash,Date,Security,ISIN,Ticker,Shares,Value,Fees,Taxes,Note,Feed,Target
Group,PER,,,,,,,,,,after=PEE,,PER units;PER cash
SetGroup,"Locked (PER, PEE)",,,,,,,,,,,,add=PER units;PER cash
```

## Transaction rows

| Type | Owner | Other columns | Effect |
|---|---|---|---|
| `Buy`, `Sell` | securities account | `Cash` (default: its reference account), security, `Shares`, `Value` = cash moved (gross), optional `Fees`, `Taxes` | Buy/sell with cross-entry in the cash account |
| `Deposit`, `Removal`, `Interest`, `Fees`, `Taxes`, `FeeRefund`, `TaxRefund` | deposit account | `Value`; `Fees`/`Taxes` units on `Interest`; optional security on fee/tax rows | Cash transaction |
| `Dividend` | deposit account | security, `Value`, optional `Shares`, `Fees`, `Taxes` | Dividend linked to the security |
| `DeliveryIn`, `DeliveryOut` | securities account | security, `Shares`, `Value`, optional `Fees`, `Taxes` | Inbound/outbound delivery, no cash |
| `TransferCash` | source deposit account | `Target` = destination account, `Value` | Cash transfer (same currency) |
| `TransferSecurity` | source securities account | `Target` = destination securities account, security, `Shares`, `Value` | Security transfer |

`Note` is stored as the transaction note. The security's currency must match the cash account's (foreign-currency
bookings are not supported and abort).

**Duplicate guard**: a row identical (owner, date, type, security, shares, amount) to a transaction already in the
input file aborts, so re-applying a CSV is harmless. Use `--allow-duplicates` for genuine repeats. Identical rows
within one CSV are allowed.

## Securities and prices

| Type | Columns | Effect |
|---|---|---|
| `Price` | security, `Date`, `Value` (unit price) | Adds the price, or replaces the one stored at that date |
| `DeletePrice` | security, and either `Date` or `Target` = `from=yyyy-mm-dd;to=yyyy-mm-dd` (inclusive, either bound optional) | Deletes the price stored at that date, or every price in the range |
| `Security` | `Security` (name), optional `ISIN`, `Ticker`, `Feed` (`YAHOO`, `MANUAL`… default `MANUAL`), currency as a 3-letter code in `Note` (default: `--currency` or the file's base currency) | Creates a security. Aborts if the name, ISIN or ticker is already used |
| `SetSecurity` | security (resolved by its **current** ISIN/ticker/name), `Target` = `key=value;key=value` with keys `name`, `isin`, `ticker`, `wkn`, `feed`, `retired` (`true`/`false`), or an attribute key as `pp securities --attributes` prints it (`ter`, `managementFee`, `acquisitionFee`, `vendor`, a user-defined attribute by name; case-insensitive); an empty value clears | Updates attributes |

`DeletePrice` is destructive and only runs with `--yes`. A single-date row aborts when no price is stored at that
date; a range may match nothing (the log says so, so re-applying the CSV is harmless). The latest quote is never
touched. The log lists each removed price, or for more than 20 the count with the first and last one; `pp cmp`
shows them as `price rows: <security>: +0 -n`. `pp prices <xml> "" --invalid --as-changes` writes these rows for every
security with prices dated before 1900 or after today (what `pp check` reports as `price-date`). Example, junk prices
dated in years 0006..0037:

```csv
Type,Owner,Cash,Date,Security,ISIN,Ticker,Shares,Value,Fees,Taxes,Note,Feed,Target
DeletePrice,,,,,XX0000000009,,,,,,,,to=1999-12-31
```

Manual prices (SCPI, unlisted funds) from a statement: `pp prices <xml> <security> --set 2026-09-30=244.50` or
`pp prices <xml> "" --import prices.csv` (columns `Date`, `Price` or `Value`, optional `Security` = ISIN, ticker or
exact name) print the `Price` rows, the security by ISIN, else ticker, else name.

Percentage attributes need a `%` sign (`ter=0.29%`, stored as PP does, as the fraction 0.0029); a bare number
aborts, so `0.29` cannot silently become 29%. `pp fees <xml> --as-changes` prints the held securities without a TER as
`SetSecurity` rows with `ter=?%`, a placeholder that aborts until replaced by the KID's figure:

```csv
Type,Owner,Cash,Date,Security,ISIN,Ticker,Shares,Value,Fees,Taxes,Note,Feed,Target
SetSecurity,,,,,XX0000000009,,,,,,,,ter=0.29%
SetSecurity,,,,Some SCPI,,,,,,,,,ter=1.2%;vendor=Some manager
```

Feed ids are those of PP (`pp feed-test` shows them; `YAHOO` is the usual one, see `pp lookup` for tickers).

## Taxonomies

Taxonomies are PP's classifications ("Asset Classes", "Regions (MSCI)"...), used by `pp alloc` and the app's asset
allocation views. Securities and deposit accounts are assigned to their categories, possibly partially.

| Type | Columns | Effect |
|---|---|---|
| `SetClassification` | a security (`ISIN`, `Ticker` or `Security`) **or** `Owner` = deposit account, `Target` = `taxonomy=<name or id>;category=<id, name or path>`, optional `;weight=<percent>` | Assigns it to the category |

- `taxonomy` is resolved like `pp alloc --taxonomy`: id, else exact name (case-insensitive); when several
  taxonomies share the name only those with assignments count, and an ambiguity aborts with their ids.
- `category` is the category's id, its exact name (case-insensitive), or, when names repeat, its path from the top
  level with ` > ` (`Bonds > Government`). An unknown or ambiguous category aborts and lists the candidates.
- Without `weight`, all assignments of the security or account in that taxonomy are replaced by 100% in the
  category. With `weight` (`60` or `60%`, at most 2 decimals), only its assignment to that category is set and the
  others are kept: the total may not exceed 100%; `weight=0` removes the assignment.
- The log shows the assignments before and after; `pp cmp` shows `~ TAXONOMY <name>: <security>: before -> after`.

`pp alloc <xml> "" --taxonomy <id> --unassigned --as-changes` prints the unassigned lines as rows with an empty
category to fill in (a row left empty aborts):

```csv
Type,Owner,Cash,Date,Security,ISIN,Ticker,Shares,Value,Fees,Taxes,Note,Feed,Target
SetClassification,,,,,XX0000000009,,,,,,,,taxonomy=Asset Classes;category=Equity
SetClassification,Broker cash,,,,,,,,,,,,taxonomy=3ea60775-cc69-46ac-9b23-fcf423716ea5;category=Cash > Livret
SetClassification,,,,,XX0000000010,,,,,,,,taxonomy=Asset Classes;category=Bonds;weight=40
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
  and transfers go through their cross-entry, so both sides stay consistent and cash balances do not move;
- every stored price: value ÷ ratio, rounded half-up to 8 decimals (exact decimals, no floating point). Prices on or
  after the ex-date and the latest quote are left alone;
- a *stock split* event `new:old` is added to the security at the ex-date (shown in PP's chart and events list).

`Owner`, `Cash`, `Shares`, `Fees`, `Taxes`, `Feed` and `Target` must be empty. The run aborts when the security has
no transaction or no price before the ex-date.

**Split guard**: a split cannot be detected by the duplicate guard (nothing is added), so a `Split` row also aborts
when the security already has a split event on that date, or when the prices already look adjusted: the jump from
the last price before the ex-date to the first one on or after it (or the latest quote) is closer to 1 than to the
ratio. Without a price on or after the date this check is skipped and the log says so. `--allow-duplicates` skips
both checks (e.g. a small ratio such as `21:20`, where the jump is within normal price moves).

A `Split` row is destructive and, like `Edit`/`Delete`, only runs with `--yes`. The dry run lists every transaction
with its shares before and after, and the number of price rows changed with the first and last old -> new values.
`pp cmp` then shows the transactions as modified, `price rows: <security>: +0 ~n` and the new `splits` attribute.

## Editing and deleting existing transactions

Find the transaction's UUID with `pp txns`. A buy, sell or transfer has one UUID per side (`pp txns` of the cash
account shows the cash side); either one works and the other side is updated too.

| Type | Columns | Effect |
|---|---|---|
| `Edit` | `Target` = UUID, any of `Date`, `Value`, `Shares`, `Note` | Changes the transaction and the other side of its cross-entry (buy/sell, transfers) |
| `Delete` | `Target` = UUID | Deletes the transaction and the other side of its cross-entry |

A CSV containing `Edit`, `Delete`, `Split` or `DeletePrice` rows only runs with `--yes`; without it the run prints the before/after
lines and writes nothing.

## Example

```csv
Type,Owner,Cash,Date,Security,ISIN,Ticker,Shares,Value,Fees,Taxes,Note,Feed,Target
# new fund, fetched from Yahoo
Security,,,,World Equity Fund,XX0000000009,0P0000XXXX.F,,,,,,YAHOO,
# employee payment + employer top-up, invested in the fund
Deposit,Savings cash,,2026-07-01,,,,,4751.23,,,Payment 1281.00 + top-up 3470.23,,
Buy,Savings securities,Savings cash,2026-07-01,,XX0000000009,,388.6582,4751.23,,,,,
# price from the statement until the feed catches up
Price,,,2026-10-28,,XX0000000009,,,12.3180,,,,,
# fix an attribute of an existing security
SetSecurity,,,,Old Fund Name,,,,,,,,,isin=XX0000000010;feed=YAHOO
```

A 1:100 split (needs `--yes`):

```csv
Type,Owner,Cash,Date,Security,ISIN,Ticker,Shares,Value,Fees,Taxes,Note,Feed,Target
Split,,,2026-10-27,S&P 500 ETF,XX0000000011,,,100:1,,,1:100 split,,
```
