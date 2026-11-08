---
name: pp-reconcile
description: Reconcile and sync insurer / bank / broker statements (PDF états de situation, confirmations de versement, relevés, screenshots of the provider site) into a Portfolio Performance file. Use when the user gives statements and wants their Portfolio Performance securities/cash accounts to match them, find what is missing or wrong, or import the missing transactions without the UI. For read-only questions (balances, allocation, figures for an investment decision), use pp-analyze instead.
---

# Reconcile statements into Portfolio Performance (PP)

Goal: make PP's share counts and cash balances equal the provider's statements, with every change explained
and verified. Work read-only first, change a **copy**, verify, then (only after approval) replace the file.

## Hard rules
1. **Never write the user's real `.xml` until they approve a verified copy.** Work in a private scratch
   directory outside any repository (your session's scratch/temp directory), called *the scratch directory* below.
2. **Replace the real file only with `pp install`**: it refuses while PP is running (PP would overwrite or corrupt
   the edit; ask the user to close it), backs up to `portfolio.<date>.pre-<topic>.xml` (the app's own
   `*.backup*.xml` are not enough), copies, reloads and prints the diff.
3. **Do not parse/edit the XML by hand** (ElementTree/sed). It uses XStream nested references
   (`../../../securities/security[26]`); the first occurrence of a transaction sits in unpredictable places and
   cross-entries link cash and securities sides. Use `pp` (PP's own jars, headless, safe).
4. Statements and the XML contain personal data: keep intermediate files in the scratch directory, don't publish
   or upload them.
5. Tell the user plainly what is verified and what is an assumption (e.g. a gap attributed by arithmetic only).

## Setup (once)
- Find the file: `RECENT_FILES` in `<PP workspace>/.metadata/.plugins/org.eclipse.core.runtime/.settings/name.abuchen.portfolio.ui.prefs`
  (workspace is often `~/.PortfolioPerformance/workspace`), or ask. Plain `.xml` only (`.portfolio` zip/encrypted is not handled).
- Tool: **`pp`** from the pp-cli repository that contains this skill (`../../pp`; usually symlinked onto the PATH,
  see the repository README; design in `docs/SPEC.md`, CSV reference in `docs/changes-csv.md`). Needs Java ≥ 21
  (PP's bundled one on Windows/macOS; on Linux e.g. `sudo apt install openjdk-21-jre-headless`, suggest `! sudo ...`
  to the user); finds PP's usual install folder itself (override with `PP_PLUGINS`, Java with `PP_JAVA`). On Windows
  the launcher is `pp.cmd`. `pp help [command]` for details.
  `<filter>` = comma-separated case-insensitive name substrings. Exit codes: 0 ok, 1 usage, 2 abort (nothing written),
  3 `check` found problems or `backfill` got no history. Every read command takes `--json`.
  - `pp report <xml> <filter> [date ...]` (filter: name substrings, or the exact name of a PP group) cash balances, positions (shares, price **and its date**, value), totals, via PP's valuation engine.
  - `pp txns <xml> <filter> [--from d] [--to d] [--security s]` transactions with their **UUIDs** (targets for Edit/Delete).
    Each account lists its own side of a buy/sell/transfer (one UUID per side; Edit/Delete accept either).
  - `pp securities <xml> [filter] [--held]` ISIN, ticker, feed, price range per security.
  - `pp prices <xml> <security filter> [--from d] [--to d] [--json|--csv|--as-changes]` price history and latest
    quote; `--as-changes` writes them as `Price` rows (e.g. to copy prices between files).
  - `pp solve <xml> <securities account> <date> <targets.csv> [--changes out.csv]` Buy/Sell rows that bring the
    account to target units (CSV `Security,Shares`) at that date's prices, net cash, and with `--changes` a changes
    CSV with a balancing `Fees`/`FeeRefund` row (keep it for a cash-neutral switch, delete it if cash moved).
  - `pp apply <in.xml> <out.xml> <changes.csv> [--dry-run]` all changes from one CSV (format below); atomic, never
    writes `<in>`, aborts on unknown/ambiguous names or duplicates, re-checks cross-entries after saving.
  - `pp cmp <before.xml> <after.xml> [--brief]` per account: count deltas and added/removed/modified transactions by UUID;
    group changes, taxonomy assignment changes, security attribute changes (incl. split events), price rows added/changed, cross-entry integrity.
  - `pp check <xml> [filter] [--as-of d] [--feeds]` negative cash/shares, stale/manual prices, held securities without ISIN, cross-entry mismatches;
    price history: dates before 1900 or after as-of (`price-date`), jumps > ×5 without a split event (`price-jump`,
    `--max-jump`; a jump of a split ratio comes with the `Split` row to book once the split is confirmed), gaps > 30
    days while held (`price-gap`, `--max-gap-days`); `--min-negative 2` hides cash rounding blips.
  - `pp feed-test <xml> [filter] [--held]`, `pp lookup <ISIN|name> [--check]` quotes (see *Quotes* below).
  - `pp backfill <in.xml> <out.xml> <security filter> [--source ft] [--from d] [--to d] [--overwrite] [--dry-run]`
    full price history from the security's feed, or from FT Markets by ISIN, into a copy (see *Quotes*).
  - `pp install <new.xml> <real.xml> --topic <slug>` the only way to replace the real file.
- **changes.csv** header `Type,Owner,Cash,Date,Security,ISIN,Ticker,Shares,Value,Fees,Taxes,Note,Feed,Target`
  (missing columns = empty; legacy `Owner,Cash,Date,Type,Security Name,...` accepted; `#` lines are comments).
  Security = `ISIN`, else `Ticker`, else exact trimmed `Security` name; must match exactly one. Decimals with `.`.
  - `Account`: Owner = name, currency in Note (default base currency). `Portfolio`: Owner = name, Cash = reference
    account (existing, or from an earlier `Account` row). Abort if the name is taken. Both run before all other rows,
    so one CSV opens a new contract's accounts and books into them.
  - `Group`: Owner = group name (PP custom filter), Target = members `name;name` (exact account / portfolio names),
    optional Note = `after=<group>` (else last). `SetGroup`: Owner = group, Target = `add=name;name;remove=name`.
    Abort if the group exists (Group) / is missing, a member is already in it or a removed one is not (SetGroup).
    Put a new contract's accounts in the user's existing groups so PP's filtered views include them
    (`pp groups <xml>` lists the groups and their members).
  - `SetAccount`: Owner = deposit or securities account, Target = `contractFee=0.6%` (the contract's yearly
    management fee from its terms or statement; `%` required, empty clears). `pp fees` then uses it.
  - `Buy`/`Sell`: Owner = securities account, Cash = its cash account (default: reference account), Shares, Value = cash moved (gross), optional Fees/Taxes.
  - `Deposit` `Removal` `Interest` `Fees` `Taxes` `FeeRefund` `TaxRefund`: Owner = cash account, Value. `Dividend`: + security (+ Shares).
  - `DeliveryIn`/`DeliveryOut` (no cash), `TransferCash` / `TransferSecurity` (Owner → `Target` account/portfolio).
  - `Price`: security, Date, Value (unit price; replaces an existing row at that date). Manual prices from a
    statement: `pp prices <xml> <security> --set d=price;d=price` or `--import prices.csv` (Date, Price, optional
    Security) prints the rows.
  - `DeletePrice`: security + Date (that price must exist), or `Target` = `from=yyyy-mm-dd;to=yyyy-mm-dd`
    (inclusive, either bound optional, e.g. `to=1899-12-31` for junk dates) to delete a range. Needs `--yes`.
    For all junk-dated prices at once: `pp prices <xml> "" --invalid --as-changes > junk.csv`.
  - `Split`: security, Date = ex-date, Value = ratio `new:old` (`100:1`, reverse `1:10`; bare `100` = `100:1`).
    Does what PP's stock split wizard does: shares × ratio on every earlier transaction of the security in all
    accounts (amounts and cash unchanged), earlier prices ÷ ratio, split event added. Needs `--yes`; aborts if the
    split looks already booked (event on that date, or no price jump across the date). Never hand-build Edit + Price
    rows for a split.
  - `Security`: Security (name), ISIN, Ticker, Feed (`YAHOO`, `MANUAL`…), currency in Note (default base currency).
  - `SetSecurity`: resolve by current ISIN/Ticker/name; `Target` = `isin=...;ticker=...;feed=...;name=...;wkn=...;retired=true`,
    or attributes by their `pp securities --attributes` key: `ter=0.29%` (percentages need `%`), `vendor=...`.
    Missing TERs: `pp fees <xml> --as-changes` drafts rows with `ter=?%` to fill from the KIDs.
  - `SetClassification`: a security (security columns) or a deposit account (Owner), `Target` =
    `taxonomy=<name|id>;category=<id|name|path A > B>[;weight=<percent>]`. Without weight: replaces all its
    assignments in that taxonomy by 100% in the category; with weight: sets that one category (0 removes), total
    ≤ 100%. Draft rows: `pp alloc <xml> "" --taxonomy <id> --unassigned --as-changes`.
  - `Edit`: `Target` = transaction UUID + any of Date/Value/Shares/Note (cross-entry side updated too). `Delete`: `Target` = UUID
    (removes both sides). Edit/Delete/Split/DeletePrice only run with `--yes`; without it `apply` is a dry run.
  - Escape hatch only: a one-off Java class against PP's jars (see `reference.md`) for anything `pp apply` cannot express.

## Workflow
1. **Inventory the documents.** `pdftotext -layout` each PDF into the scratch directory (outputs are big: write to files, grep/sed).
   Classify: annual position statements (positions, PRM/cost, operations list, fees, yields), per-operation confirmations,
   screenshots (read the image). Note contract/account numbers, the statement dates, and which years are covered.
2. **Map statement lines to PP objects.** Run `Report` on the real file with a name filter. Identify the securities
   account(s), their reference cash account(s), and how the user already models things (see `reference.md`:
   deposit = full amount into cash, buys paid from cash, fees = sell + Fees row, SCPI income = Dividend with shares,
   euro-fund interest = Interest). **Follow the user's existing convention; ask only if truly ambiguous.**
3. **Compare at each statement date** (usually 31/12/N): shares per security and cash per account vs the statement
   (euro funds are cash accounts in PP). Compute gaps. Explain each gap with exact amounts from the operations list
   (participation aux bénéfices, distributions, fee shares, deposits). A gap that ties to the cent is a finding;
   a gap you can't tie out is reported as unexplained, never plugged silently.
4. **Reconstruct missing operations** from the statements (dates = *date de valeur*, units/prices as printed).
   Cross-check: starting shares + buys − fee shares = statement shares; cash start + flows = statement euro fund.
   Simulate expected end balances *before* writing anything.
5. **Write `changes.csv`** (format above; corrections of existing rows = `Edit`/`Delete` rows with UUIDs from
   `pp txns`, attribute fixes = `SetSecurity`). When a statement gives units after an internal switch or an
   automatic rebalancing (*arbitrage*, *transfert automatique*) but not the amounts, get the rows from
   `pp solve ... --changes`, never from a hand-written script. Show the user a
   summary table (what, count, why) and the expected end state. Keep security matching on the provider's current
   ISIN when the user asks (set the PP security's ISIN first; mergers change ISINs, shares usually unchanged).
6. **Apply to a copy**: `pp apply real.xml scratch/new.xml changes.csv --dry-run` first (validates, shows resulting
   balances), then without `--dry-run` (`--yes` if it has Edit/Delete/Split/DeletePrice rows). Then
   `pp cmp real.xml scratch/new.xml` (only the intended accounts changed; 0 cross-entry mismatches) and
   `pp report scratch/new.xml <filter> <statement dates>`.
   Compare with the statements.
7. **Residuals**: a few euros at year-end are usually price-feed rounding vs the insurer's NAV. Manual-price securities
   (SCPI, unquoted funds) need price rows (`Price` type) at the statement's date/value. Larger gaps: investigate.
8. **Report and ask approval** before replacing. Then: user closes PP → `pp install scratch/new.xml real.xml --topic <slug>`
   (refuses while PP runs, prints the backup path and diff) → `pp report` on the real file → tell the user what to look
   at in the UI. Remind: don't re-import the CSV (duplicates) and that the file format version may be upgraded
   (normal, shows `*` unsaved in the app).
9. If the user's provider site shows a different total than PP: usually (a) contract = several PP accounts
   (securities + cash accounts; suggest a Grouped Account), (b) operations after the last statement not yet booked,
   (c) different prices/NAV dates. Ask for the provider's operations history to close (b).
10. **Final check**: `pp check real.xml <filter> --feeds` — fix or report every finding (negative cash, stale/manual
    prices, missing ISINs, failing feeds, implausible price dates, jumps and gaps: delete junk with `DeletePrice`,
    book a missing split with `Split`, fill gaps with `Price` rows or a feed backfill).

## Quotes
- Find a ticker: `pp lookup <ISIN> --check` (history size and last closes; tickers with a history first). A ticker
  marked `latest-only` (warned on stderr) has only Yahoo's latest quote, no daily history: PP would never get a
  chart from it, so prefer another symbol, often a Morningstar `0P…` id, or keep the fund on manual `Price` rows. French employee-savings funds (FCPE) are on Yahoo
  as Morningstar ids on Frankfurt, e.g. `0P0000XXXX.F`. Set it with a `SetSecurity` row
  (`ticker=0P0000XXXX.F;feed=YAHOO`) or on a new `Security` row.
- Verify: `pp feed-test <xml> <filter>` (dead tickers report `Download error`; latest-quote errors about the
  "Logging bundle" are a headless artefact).
- Yahoo fund NAVs lag the provider by several days: add a manual `Price` row at the statement date as a stop-gap;
  the feed adds newer dates later. Yahoo only fetches ~1 month when the security already has prices: for a long
  history (gaps reported by `pp check`, a new ticker on an old security) use `pp backfill` on a copy, never
  hand-built `Price` rows from a manual download. It reports the overlap check (shared dates matching within 0.01%,
  worst difference) and aborts when more than 1% differ: then the ticker or its unit is wrong, fix it first. Exit
  code 3 with a warning means a security got at most one price for a range longer than a week: a latest-only
  ticker, change it.
- No ticker with a daily history (only `latest-only` ones): `pp backfill <in> <out> <security> --source ft` fills
  the history from FT Markets by `<ISIN>:<currency>` (2 decimals; the feed is left as is, so keep or fix it
  separately). Never hand-build `Price` rows from FT pages.
- Tell the user where to update in the UI: right-click the security → *Quotes → Update quotes online*; settings
  *General → Update Quotes* (auto update after opening, periodic, update mode "Active securities").

## Output style
Short tables: statement vs PP, with differences; list assumptions; never claim a match you did not compute.
See `reference.md` for the PP modelling conventions, statement-reading tips (French insurers) and pitfalls.
