---
name: pp-analyze
description: Read a Portfolio Performance file to answer questions about the user's money and support investment decisions - balances and net worth at any date, positions, allocation by account / security / taxonomy, net deposits and earnings over a period, performance, cash available to invest, rebalancing amounts, stale quotes. Read-only. Use when the user asks "how much do I have", "what's my allocation", "how much did I put in / earn", "how should I rebalance", or wants figures before buying or selling. To book transactions or fix the file from statements, use pp-reconcile instead.
---

# Portfolio insights from Portfolio Performance (PP)

Goal: give the user correct, dated figures from their PP file, computed with PP's own engine, so they can decide.
This skill never changes the file.

## Hard rules
1. **Read-only.** Only `pp statement`, `filters`, `taxonomy`, `ter`, `performance`, `net-deposits`, `payments`,
   `risk`, `transactions`, `securities`, `quotes` (without `--set`/`--import`), `check`, `search`. Never `apply`,
   `backfill`, `promote` or `rebalance --format changes`.
   If the user wants to record a trade or fix something, switch to the `pp-reconcile` skill.
2. **Every value has a date.** A position is only as fresh as its quote: `pp statement` prints the quote date of each
   security. Flag any quote older than a few days (manual-quote SCPI, lagging fund NAVs) before using the total; a
   newer quote from a statement is booked by pp-reconcile (`pp quotes --set` drafts the row).
3. **Figures, not advice.** Compute, compare and lay out options with their numbers; the decision is the user's.
   State assumptions (target weights, quotes used, what counts as "cash available") and never invent missing data.
4. Portfolio data is personal: keep intermediate files (JSON dumps, scripts) in a private scratch
   directory outside any repository (your session's scratch/temp directory), don't publish or upload them.

## Setup (once)
- Find the file: `RECENT_FILES` in `<PP workspace>/.metadata/.plugins/org.eclipse.core.runtime/.settings/name.abuchen.portfolio.ui.prefs`
  (workspace is often `~/.PortfolioPerformance/workspace`), or ask. Plain `.xml` only.
- Tool: **`pp`** from the pp-cli repository that contains this skill (`../../pp`; see the repository README and the
  guide `docs/guide.md` and command reference `docs/commands.md`). Needs Java ≥ 21 and a PP installation (found automatically, else `PP_PLUGINS`);
  `pp.cmd` on Windows. `pp <command> --help` for details.
- Point `pp` at the file once: `export PP_FILE=/path/to/portfolio.xml` (Windows: `set PP_FILE=...` or
  `$env:PP_FILE = "..."`). Every command then reads it; `-f <file.xml>` overrides it for one command. If your shell
  does not keep variables between commands, prefix each command with `PP_FILE=... pp ...` or pass `-f`.
  Reading the file while PP is open is fine; the figures reflect the last save.
- Selecting accounts (statement, taxonomy, performance, net-deposits, payments, risk, transactions, ter, check):
  `--accounts "text,text"` = deposit and securities accounts whose name contains one of the texts
  (case-insensitive), or `--filter "<name>"` = the accounts of one of the user's PP filters (exact name from
  `pp filters`); neither = all accounts. Securities (securities, quotes): a positional argument, comma-separated
  substrings of names, ISINs or ticker symbols.
- Prefer `--format json` and compute in a small script (Python with `-I`) rather than adding numbers by hand.

## Commands
- `pp statement [date ...]` PP's Statement of Assets: deposit account balances, positions (shares, quote and its
  date, value), totals at each date (default today). Several dates in one call give a time series;
  `--per year|quarter|month --from d [--to d]` generates them (the opening date, each period end, the last date) and
  `--totals` keeps one line per date. `--filter "<name>"` selects the members of a PP filter (e.g. one per contract
  or per liquidity).
- `pp filters` the user's PP filters (the app's *Filter* menu) in menu order with their members and weights: use it
  to get the exact names for `--filter` and `--liquidity`, and to see which accounts each one holds (`MISSING` = a
  deleted account still listed). Never read them from the XML.
- `pp taxonomy "<name|id>" [--date d]` value and weight per top-level category of one of the file's taxonomies
  ("Asset Allocation", "Regions (MSCI)"...), deposit accounts included under their category, partial assignments
  split; warns about the lines without classification and lists the quote dates used. Two taxonomies with the same
  name: it aborts and lists their ids. `--without-classification` lists only the lines missing from the taxonomy,
  with its id; `--without-classification --format changes` drafts `SetClassification` rows for the user to complete
  (booking them is pp-reconcile's job).
- `pp performance [--from d] [--to d] [--per year|quarter|month|account|security]` PP's own performance for the
  selection (same figures as Performance → Calculation; `--per account|security` = one row per account or security
  over the period): start/end value, net deposits, earnings, fees, taxes, delta (absolute gain), TTWROR, IRR p.a.,
  per calendar year, quarter or month plus the whole period. Use it for returns; never hand-roll them from
  `transactions`. Default start = day before the first transaction. Check `pp net-deposits` first for what counts
  as money brought in: PP treats *every* deposit as such, so opening balances booked as deposits (e.g. a year's
  first-day balances of savings accounts) make that period's return meaningless: start after them with `--from`.
- `pp net-deposits [--from d] [--to d] [--per year|quarter|month]` PP's Net Deposits: the deposits and removals of
  the selection, i.e. what crosses its boundary, signed, with UUID and other side (moves between selected accounts
  are internal and not listed). Its total = the net deposits of `performance`. A securities account selected without
  its deposit account turns its buys and sells into deposits and removals: select them together.
- `pp payments [--from d] [--to d] [--per year|quarter|month] [--per-security]` PP's Payments: earnings (dividends,
  interest), fees and taxes per period (the same as `performance`'s; dividends gross of withholding tax), and per
  security with `--per-security`. Use it for earnings and cost questions instead of summing `transactions`.
- `pp risk [--from d] [--to d] [--per year|quarter|month]` volatility, semideviation (PP's per-period figure and
  annualized), max drawdown with peak and trough dates, longest drawdown and recovery, from PP's own index. Run
  `pp check` first: junk-dated or jumping quotes distort them.
- `pp transactions [--from d] [--to d] [--securities s]` transactions: deposits, removals, buys, sells, dividends,
  interest, fees, taxes. Each account lists its own side, so a buy shows on the securities account and on its
  deposit account: don't add both when summing.
- `pp securities [securities] [--held] [--attributes]` ISIN, ticker symbol, quote feed, range of historical quotes,
  shares held; with `--attributes` the TER, management/acquisition fees and other attributes (JSON: percentages as
  fractions). Never read them from the XML.
- `pp ter [--date d] [--contract-fees "name=0.6%;name=0.5%"]` value-weighted TER per securities account and overall,
  yearly cost, and the held lines without a TER (say how much value they represent; don't fill them in silently:
  `--format changes` drafts the `SetSecurity ter=` rows pp-reconcile books). Contract fees (an assurance-vie's
  management fee on its unit-linked value or euro fund) are read from the file when stored (`SetAccount` rows, booked
  by pp-reconcile); deposit accounts with one are listed with their balance. When a contract has no stored rate, ask
  the user and pass it with `--contract-fees` (it also overrides a stored rate) to get the all-in yearly cost, and
  suggest storing it.
- `pp quotes [securities] [--from d] [--to d] [--format json|csv]` historical quotes (exact) and the latest quote
  (`--invalid`: only junk-dated quotes, as `pp check` flags them): basis for tracking error or a single security's
  figures (use `pp risk` for an account selection), and for comparing with an external source. Never parse the XML
  for this. `pp quotes --held --test-feeds` fetches current quotes with PP's quote feeds without writing, to value
  with fresher quotes than the file.
- `pp check [--date d] [--stale-days n] [--negative-tolerance x] [--feeds]` consistency checks: stale/manual quotes,
  negative deposit account balances, missing ISIN, implausible quote histories (junk dates, unexplained jumps, gaps
  while held): check before computing returns or volatility.
- `pp search <ISIN|name> [--check]` ticker symbol and last closes of a security the user is considering
  (`latest-only` = no daily history on that ticker symbol).

## Recipes
- **Net worth / balances**: `pp statement <date> [--accounts ... | --filter ...]`; group by contract (a contract is
  often one securities account plus its deposit accounts), by owner or by account type, as the user organises it.
- **Allocation**: by asset class or region, `pp taxonomy "<name>" [--date d]` uses the classification kept in the
  file; report the lines without classification it warns about rather than guessing them. By security or account,
  weights from `pp statement --format json`. Only when the file has no suitable taxonomy, classify by hand (ask the
  user or infer from names/ISINs and say so: equity ETF, bond, euro fund = deposit account, SCPI = real estate).
- **Net deposits and earnings** over a period: money brought in and taken out from `pp net-deposits`, earnings and
  costs from `pp payments` (dividends, interest, fees, taxes per year or month, per security with
  `--per-security`). Delta and returns: `pp performance` (delta, TTWROR, IRR per year or period) gives PP's own
  numbers; use those, not a hand computation.
- **Cash available to invest**: `pp statement --liquidity "<free filter>;<locked filter>"` splits cash and securities
  by the user's liquidity filters (exact names from `pp filters`; ask the user which ones mean free and locked money,
  never guess which accounts are free). Mention what is not freely usable (euro funds inside an assurance-vie,
  employee savings, PEL) as the user's filters and situation say.
- **Rebalancing**: with target weights from the user, current value per line, and any new money, compute the amount
  and approximate shares to buy/sell per line (using the quote and its date). Prefer showing a buy-only option when
  new money allows it. Note fees, taxes and envelope constraints (PEA, assurance-vie) the user should check. Once the
  user picks target shares, `pp rebalance "<securities account>" targets.csv --date d` (CSV `Security,Shares`)
  gives the exact Buy/Sell values and the net cash.
- **Before a trade**: show current position, weight before/after, cash after, and the quote date used.

## Output style
Short tables with dates and totals; a line per assumption; note stale quotes. Never claim a figure you did not
compute. For modelling conventions of the file (how deposits, fees and euro funds are booked), see
`../pp-reconcile/reference.md`.
