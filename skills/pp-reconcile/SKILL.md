---
name: pp-reconcile
description: Reconcile and sync insurer / bank / broker statements (PDF états de situation, confirmations de versement, relevés, screenshots of the provider site) into a Portfolio Performance file. Use when the user gives statements and wants their Portfolio Performance securities / deposit accounts to match them, find what is missing or wrong, or import the missing transactions without the UI. For read-only questions (balances, allocation, figures for an investment decision), use pp-analyze instead.
---

# Reconcile statements into Portfolio Performance (PP)

Goal: make PP's share counts and deposit account balances equal the provider's statements, with every change
explained and verified. Work read-only first, change a **copy**, verify, then (only after approval) replace the file.

## Hard rules
1. **Never write the user's portfolio file until they approve a verified copy.** Work in a private scratch
   directory outside any repository (your session's scratch/temp directory), called *the scratch directory* below.
2. **Replace the portfolio file only with `pp promote`**: it refuses while PP is running (PP would overwrite or
   corrupt the edit; ask the user to close it), backs up to `portfolio.<date>.pre-<topic>.xml` (the app's own
   `*.backup*.xml` are not enough), checks the copy loads, replaces the file and prints the diff.
3. **Do not parse/edit the XML by hand** (ElementTree/sed). It uses XStream nested references
   (`../../../securities/security[26]`); the first occurrence of a transaction sits in unpredictable places and
   cross-entries link the deposit and securities account sides. Use `pp` (PP's own jars, headless, safe).
4. Statements and the XML contain personal data: keep intermediate files in the scratch directory, don't publish
   or upload them.
5. Tell the user plainly what is verified and what is an assumption (e.g. a gap attributed by arithmetic only).

## Setup (once)
- Find the file: `RECENT_FILES` in `<PP workspace>/.metadata/.plugins/org.eclipse.core.runtime/.settings/name.abuchen.portfolio.ui.prefs`
  (workspace is often `~/.PortfolioPerformance/workspace`), or ask. Plain `.xml` only (`.portfolio` zip/encrypted is not handled).
- Tool: **`pp`** from the pp-cli repository that contains this skill (`../../pp`; usually symlinked onto the PATH,
  see the repository README; command guide in `docs/usage.md`, design in `docs/SPEC.md`, CSV reference in
  `docs/changes-csv.md`). Needs Java ≥ 21 (PP's bundled one on Windows/macOS; on Linux e.g.
  `sudo apt install openjdk-21-jre-headless`, ask the user to run it); finds PP's usual install folder itself
  (override with `PP_PLUGINS`, Java with `PP_JAVA`). On Windows the launcher is `pp.cmd`. `pp <command> --help` for
  details.
- Point `pp` at the portfolio file once: `export PP_FILE=/path/to/portfolio.xml` (Windows: `set PP_FILE=...` or
  `$env:PP_FILE = "..."`). Every command reads it; `-f <file.xml>` reads another file for one command (e.g. the copy:
  `pp statement -f scratch/new.xml`; options come after the command name). If your shell does not keep variables
  between commands, prefix each command with `PP_FILE=... pp ...` or pass `-f`.
- Selecting accounts: `--accounts "text,text"` (deposit and securities accounts whose name contains one of the
  texts, case-insensitive) or `--filter "<name>"` (the members of a PP filter, exact name from `pp filters`);
  neither = all accounts. Securities: a positional argument, comma-separated substrings of names, ISINs or ticker
  symbols. Exit codes: 0 ok, 1 usage, 2 abort (nothing written), 3 `check` found problems or `backfill` got no
  history. Every read command takes `--format json`.
  - `pp statement [date ...]` deposit account balances, positions (shares, quote **and its date**, value), totals,
    via PP's valuation engine (PP's Statement of Assets).
  - `pp transactions [--from d] [--to d] [--securities s]` transactions with their **UUIDs** (targets for
    Edit/Delete). Each account lists its own side of a buy/sell/transfer (one UUID per side; Edit/Delete accept
    either).
  - `pp securities [securities] [--held]` ISIN, ticker symbol, quote feed, range of historical quotes per security.
  - `pp filters` the user's PP filters (the app's *Filter* menu) and their members.
  - `pp quotes [securities] [--from d] [--to d] [--format json|csv|changes]` historical quotes and latest quote;
    `--format changes` writes them as `Quote` rows (e.g. to copy quotes between files).
  - `pp rebalance "<securities account>" targets.csv --date d [--format changes]` Buy/Sell rows that bring the
    securities account to target shares (CSV `Security,Shares`) at that date's quotes, net cash; with
    `--format changes > switch.csv` a changes CSV with a balancing `Fees`/`FeeRefund` row (keep it for a
    cash-neutral switch, delete it if cash moved).
  - `pp apply changes.csv -o scratch/new.xml [--dry-run]` all changes from one CSV (format below) into a copy;
    atomic, never writes the portfolio file, aborts on unknown/ambiguous names or duplicates, re-checks cross-entries
    after saving.
  - `pp diff [before.xml] after.xml [--brief]` (before = the portfolio file when omitted) per account: count deltas
    and added/removed/modified transactions by UUID; filter changes, taxonomy assignment changes, security attribute
    changes (incl. split events), quote rows added/changed, cross-entry integrity.
  - `pp check [--date d] [--feeds]` consistency checks: negative deposit account balances and shares, stale/manual
    quotes, held securities without ISIN, cross-entry mismatches; quote history: dates before 1900 or after the date
    (`quote-date`), jumps > ×5 without a split event (`quote-jump`, `--max-jump`; a jump of a split ratio comes with
    the `Split` row to book once the split is confirmed), gaps > 30 days while held (`quote-gap`,
    `--max-gap-days`); `--negative-tolerance 2` hides cash rounding blips.
  - `pp quotes [securities] --held --test-feeds`, `pp search <ISIN|name> [--check]` quote feeds and ticker symbols
    (see *Quotes* below).
  - `pp backfill [securities] -o scratch/new.xml [--source ft] [--from d] [--to d] [--overwrite] [--dry-run]` full
    quote history from the security's quote feed, or from FT Markets by ISIN, into a copy (see *Quotes*).
  - `pp promote scratch/new.xml --topic <slug>` the only way to replace the portfolio file.
- **changes.csv** header
  `Type,Cash Account,Securities Account,Offset Account,Filter,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,Fees,Taxes,Note,Quote Feed,Target`
  (column names as in PP's CSV import: `Cash Account` = a deposit account; missing columns = empty, a value in a
  column the row type does not use aborts; `#` lines are comments). The account a row is about goes in
  `Cash Account` (deposit account rows), `Securities Account` (securities account rows) or `Filter` (filter rows).
  Security = `ISIN`, else `Ticker Symbol`, else exact trimmed `Security Name`; must match exactly one. Decimals with
  `.`. Files in the pp 0.1 layout (`Owner`, `Cash`, `Security`, `Ticker`, `Feed`) are still read with a deprecation
  warning: write new ones in this layout.
  - `Account`: Cash Account = name, currency in Note (default base currency). `Portfolio`: Securities Account =
    name, Cash Account = reference account (existing, or from an earlier `Account` row). Abort if the name is taken.
    Both run before all other rows, so one CSV opens a new contract's accounts and books into them.
  - `Filter`: Filter = filter name, Target = members `name;name` (exact deposit / securities account names),
    optional Note = `after=<filter>` (else last). `SetFilter`: Filter = filter name, Target =
    `add=name;name;remove=name`. Abort if the filter exists (Filter) / is missing, a member is already in it or a
    removed one is not (SetFilter). Put a new contract's accounts in the user's existing filters so PP's filtered
    views include them (`pp filters` lists the filters and their members).
  - `SetAccount`: Cash Account = deposit account or Securities Account = securities account (not both), Target =
    `contractFee=0.6%` (the contract's yearly management fee from its terms or statement; `%` required, empty
    clears). `pp ter` then uses it.
  - `Buy`/`Sell`: Securities Account, Cash Account = the deposit account (default: the reference account), Shares,
    Value = cash moved (gross), optional Fees/Taxes.
  - `Deposit` `Removal` `Interest` `Fees` `Taxes` `FeeRefund` `TaxRefund`: Cash Account, Value. `Dividend`:
    Cash Account + security (+ Shares).
  - `DeliveryIn`/`DeliveryOut`: Securities Account, no cash. `TransferCash`: Cash Account → Offset Account (deposit
    accounts). `TransferSecurity`: Securities Account → Offset Account (securities accounts).
  - `Quote`: security, Date, Value (the quote; replaces an existing one at that date). Manual quotes from a
    statement: `pp quotes <security> --set d=quote;d=quote > quotes.csv` or `pp quotes --import file.csv`
    (Date, Quote, optional Security) prints the rows.
  - `DeleteQuote`: security + Date (that quote must exist), or `Target` = `from=yyyy-mm-dd;to=yyyy-mm-dd`
    (inclusive, either bound optional, e.g. `to=1899-12-31` for junk dates) to delete a range. Needs `--yes`.
    For all junk-dated quotes at once: `pp quotes --invalid --format changes > junk.csv`.
  - `Split`: security, Date = ex-date, Value = ratio `new:old` (`100:1`, reverse `1:10`; bare `100` = `100:1`).
    Does what PP's stock split wizard does: shares × ratio on every earlier transaction of the security in all
    accounts (amounts and cash unchanged), earlier quotes ÷ ratio, split event added. Needs `--yes`; aborts if the
    split looks already booked (event on that date, or no quote jump across the date). Never hand-build Edit +
    Quote rows for a split.
  - `Security`: Security Name, ISIN, Ticker Symbol, Quote Feed (`YAHOO`, `MANUAL`…), currency in Note (default base
    currency).
  - `SetSecurity`: resolve by current ISIN/Ticker Symbol/Security Name; `Target` =
    `isin=...;ticker=...;feed=...;name=...;wkn=...;retired=true`, or attributes by their `pp securities --attributes`
    key: `ter=0.29%` (percentages need `%`), `vendor=...`. Missing TERs: `pp ter --format changes` drafts rows with
    `ter=?%` to fill from the KIDs.
  - `SetClassification`: a security (security columns) or a deposit account (Cash Account), `Target` =
    `taxonomy=<name|id>;category=<id|name|path A > B>[;weight=<percent>]`. Without weight: replaces all its
    assignments in that taxonomy by 100% in the category; with weight: sets that one category (0 removes), total
    ≤ 100%. Draft rows: `pp taxonomy "<name|id>" --without-classification --format changes`.
  - `Edit`: `Target` = transaction UUID + any of Date/Value/Shares/Note (cross-entry side updated too). `Delete`:
    `Target` = UUID (removes both sides). Edit/Delete/Split/DeleteQuote only run with `--yes`; without it `apply`
    is a dry run.
  - Escape hatch only: a one-off Java class against PP's jars (see `reference.md`) for anything `pp apply` cannot
    express.

## Workflow
1. **Inventory the documents.** `pdftotext -layout` each PDF into the scratch directory (outputs are big: write to
   files, grep/sed). Classify: annual position statements (positions, PRM/cost, operations list, fees, yields),
   per-operation confirmations, screenshots (read the image). Note contract/account numbers, the statement dates,
   and which years are covered.
2. **Map statement lines to PP objects.** Run `pp statement --accounts "<name part>"` (or `--filter "<filter>"`) on
   the portfolio file. Identify the securities account(s), their reference deposit account(s), and how the user
   already models things (see `reference.md`: deposit = full amount into the deposit account, buys paid from it,
   fees = sell + Fees row, SCPI distributions = Dividend with shares, euro-fund interest = Interest). **Follow the
   user's existing convention; ask only if truly ambiguous.**
3. **Compare at each statement date** (usually 31/12/N): shares per security and balance per deposit account vs the
   statement (euro funds are deposit accounts in PP). Compute gaps. Explain each gap with exact amounts from the
   operations list (participation aux bénéfices, distributions, fee shares, deposits). A gap that ties to the cent is
   a finding; a gap you can't tie out is reported as unexplained, never plugged silently.
4. **Reconstruct missing operations** from the statements (dates = *date de valeur*, shares/quotes as printed).
   Cross-check: starting shares + buys − fee shares = statement shares; deposit account start + deposits and
   removals = statement euro fund. Simulate expected end balances *before* writing anything.
5. **Write `changes.csv`** (format above; corrections of existing rows = `Edit`/`Delete` rows with UUIDs from
   `pp transactions`, attribute fixes = `SetSecurity`). When a statement gives shares after an internal switch or
   an automatic rebalancing (*arbitrage*, *transfert automatique*) but not the amounts, get the rows from
   `pp rebalance ... --format changes`, never from a hand-written script. Show the user a summary table (what,
   count, why) and the expected end state. Keep security matching on the provider's current ISIN when the user asks
   (set the PP security's ISIN first; mergers change ISINs, shares usually unchanged).
6. **Apply to a copy**: `pp apply changes.csv -o scratch/new.xml --dry-run` first (validates, shows resulting
   balances), then without `--dry-run` (`--yes` if it has Edit/Delete/Split/DeleteQuote rows). Then
   `pp diff scratch/new.xml` (only the intended accounts changed; 0 cross-entry mismatches) and
   `pp statement -f scratch/new.xml <statement dates> --accounts "<name part>"`. Compare with the statements.
7. **Residuals**: a few euros at year-end are usually quote-feed rounding vs the insurer's NAV. Manual-quote
   securities (SCPI, unquoted funds) need `Quote` rows at the statement's date and value. Larger gaps: investigate.
8. **Report and ask approval** before replacing. Then: user closes PP → `pp promote scratch/new.xml --topic <slug>`
   (refuses while PP runs, prints the backup path and diff) → `pp statement` on the portfolio file → tell the user
   what to look at in the UI. Remind: don't re-import the CSV (duplicates) and that the file format version may be
   upgraded (normal, shows `*` unsaved in the app).
9. If the user's provider site shows a different total than PP: usually (a) contract = several PP accounts
   (securities + deposit accounts; suggest a PP filter for the contract, a `Filter` row creates it), (b) operations
   after the last statement not yet booked, (c) different quotes/NAV dates. Ask for the provider's operations
   history to close (b).
10. **Final check**: `pp check --accounts "<name part>" --feeds` (or `--filter`) — fix or report every finding
    (negative balances, stale/manual quotes, missing ISINs, failing quote feeds, implausible quote dates, jumps and
    gaps: delete junk with `DeleteQuote`, book a missing split with `Split`, fill gaps with `Quote` rows or
    `pp backfill`).

## Quotes
- Find a ticker symbol: `pp search <ISIN> --check` (history size and last closes; ticker symbols with a history
  first). One marked `latest-only` (warned on stderr) has only Yahoo's latest quote, no daily history: PP would
  never get a chart from it, so prefer another symbol, often a Morningstar `0P…` id, or keep the fund on manual
  `Quote` rows. French employee-savings funds (FCPE) are on Yahoo as Morningstar ids on Frankfurt, e.g.
  `0P0000XXXX.F`. Set it with a `SetSecurity` row (`ticker=0P0000XXXX.F;feed=YAHOO`) or on a new `Security` row.
- Verify: `pp quotes <securities> --test-feeds` (dead ticker symbols report `Download error`; latest-quote errors
  about the "Logging bundle" are a headless artefact).
- Yahoo fund NAVs lag the provider by several days: add a manual `Quote` row at the statement date as a stop-gap;
  the quote feed adds newer dates later. Yahoo only fetches ~1 month when the security already has quotes: for a
  long history (gaps reported by `pp check`, a new ticker symbol on an old security) use `pp backfill` on a copy,
  never hand-built `Quote` rows from a manual download. It reports the overlap check (shared dates matching within
  0.01%, worst difference) and aborts when more than 1% differ: then the ticker symbol or its unit is wrong, fix it
  first. Exit code 3 with a warning means a security got at most one quote for a range longer than a week: a
  latest-only ticker symbol, change it.
- No ticker symbol with a daily history (only `latest-only` ones):
  `pp backfill <security> -o scratch/new.xml --source ft` fills the history from FT Markets by `<ISIN>:<currency>`
  (2 decimals; the quote feed is left as is, so keep or fix it separately). Never hand-build `Quote` rows from FT
  pages.
- Tell the user where to update in the UI: right-click the security → *Quotes → Update quotes online*; settings
  *General → Update Quotes* (auto update after opening, periodic, update mode "Active securities").

## Output style
Short tables: statement vs PP, with differences; list assumptions; never claim a match you did not compute.
See `reference.md` for the PP modelling conventions, statement-reading tips (French insurers) and pitfalls.
