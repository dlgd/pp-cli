---
name: pp-analyze
description: Read a Portfolio Performance file to answer questions about the user's money and support investment decisions - balances and net worth at any date, positions, allocation by account / security / asset type, contributions and income over a period, cash available to invest, rebalancing amounts, stale prices. Read-only. Use when the user asks "how much do I have", "what's my allocation", "how much did I put in / earn", "how should I rebalance", or wants figures before buying or selling. To book transactions or fix the file from statements, use pp-reconcile instead.
---

# Portfolio insights from Portfolio Performance (PP)

Goal: give the user correct, dated figures from their PP file, computed with PP's own engine, so they can decide.
This skill never changes the file.

## Hard rules
1. **Read-only.** Only `pp report`, `groups`, `alloc`, `fees`, `perf`, `flows`, `income`, `risk`, `txns`, `securities`, `prices`, `check`, `feed-test`, `lookup`. Never `apply` or `install`.
   If the user wants to record a trade or fix something, switch to the `pp-reconcile` skill.
2. **Every value has a date.** A position is only as fresh as its price: `pp report` prints the price date of each
   security. Flag any price older than a few days (manual-price SCPI, lagging fund NAVs) before using the total; a newer
   price from a statement is booked by pp-reconcile (`pp prices --set` drafts the row).
3. **Figures, not advice.** Compute, compare and lay out options with their numbers; the decision is the user's.
   State assumptions (target weights, prices used, what counts as "cash available") and never invent missing data.
4. Portfolio data is personal: keep intermediate files (JSON dumps, scripts) in a private scratch
   directory outside any repository (your session's scratch/temp directory), don't publish or upload them.

## Setup (once)
- Find the file: `RECENT_FILES` in `<PP workspace>/.metadata/.plugins/org.eclipse.core.runtime/.settings/name.abuchen.portfolio.ui.prefs`
  (workspace is often `~/.PortfolioPerformance/workspace`), or ask. Plain `.xml` only.
- Tool: **`pp`** from the pp-cli repository that contains this skill (`../../pp`; see the repository README).
  Needs Java ≥ 21 and a PP installation (found automatically, else `PP_PLUGINS`); `pp.cmd` on Windows. `pp help [command]` for details. `<filter>` = comma-separated
  case-insensitive substrings of account / portfolio / security names.
  Reading the file while PP is open is fine; the figures reflect the last save.
- Prefer `--json` and compute in a small script (Python with `-I`) rather than adding numbers by hand.

## Commands
- `pp report <xml> <filter> [date ...]` cash balances, positions (shares, price and its date, value), totals at each
  date (default today). Several dates in one call give a time series; `--every year|quarter|month --from d [--to d]`
  generates them (the opening date, each period end, the last date) and `--totals` keeps one line per date. The filter
  may be the exact name of a group (PP's custom filter, e.g. one per contract or per liquidity), which selects its
  members.
- `pp groups <xml> [--json]` the groups (PP's custom filters) in menu order with their members and weights: use it
  to get the exact group names for `report`, `--liquidity`, `perf`, `flows`, `income` and `risk`, and to see which
  accounts each one holds (`MISSING` = a deleted account still listed). Never read them from the XML.
- `pp alloc <xml> [filter] --taxonomy <name|id> [--date d]` value and weight per top-level category of one of the
  file's taxonomies ("Asset Classes", "Regions (MSCI)"...), cash accounts included under their category, partial
  assignments split; warns about unassigned lines and lists the price dates used. Two taxonomies with the same name:
  it aborts and lists their ids. `--unassigned` lists only the lines missing from the taxonomy, with its id;
  `--unassigned --as-changes` drafts `SetClassification` rows for the user to complete (booking them is pp-reconcile's job).
- `pp perf <xml> <filter|group> [--from d] [--to d] [--by year|quarter|month|account|security]` PP's own
  performance for the selection (same figures as Reports → Performance; `--by account|security` = one row per
  account or security over the range): start/end value, net transfers, earnings, fees, taxes, absolute gain, TTWROR,
  IRR p.a., per calendar year, quarter or month plus the whole range. Use it for returns; never hand-roll them from `txns`.
  Default start = day before the first transaction. Check `pp flows` first for what counts as a contribution:
  PP treats *every* deposit as a flow, so opening balances booked as deposits (e.g. a year's first-day balances of
  savings accounts) make that period's return meaningless: start after them with `--from`.
- `pp flows <xml> <filter|group> [--from d] [--to d] [--by year|quarter|month]` contributions and withdrawals of the
  selection: what crosses its boundary, signed, with UUID and other side (internal moves between selected accounts
  are not flows). Net = the `transfers` of `perf`. A securities account selected without its cash account turns its
  buys and sells into flows: select them together.
- `pp income <xml> [filter|group] [--from d] [--to d] [--by year|quarter|month] [--securities]` dividends, interest, fees
  and taxes per period (PP's figures, the same as `perf`'s earnings/fees/taxes; dividends gross of withholding tax),
  and per security with `--securities`. Use it for income and cost questions instead of summing `txns`.
- `pp risk <xml> <filter|group> [--from d] [--to d] [--by year|quarter|month]` volatility, semi-deviation (PP's
  per-period figure and annualized), max drawdown with peak and trough dates, longest drawdown and recovery, from
  PP's own index. Run `pp check` first: junk-dated or jumping prices distort them.
- `pp txns <xml> <filter> [--from d] [--to d] [--security s]` transactions: deposits, removals, buys, sells,
  dividends, interest, fees, taxes. Each account lists its own side, so a buy shows on the securities account and
  on its cash account: don't add both when summing. Basis for contributions, income and cost.
- `pp securities <xml> [filter] [--held] [--attributes]` ISIN, ticker, feed, price range, shares held; with
  `--attributes` the TER, management/acquisition fees and other attributes (JSON: percentages as fractions). Never
  read them from the XML.
- `pp fees <xml> [filter] [--date d] [--contract-fees "name=0.6%;name=0.5%"]` value-weighted TER per securities
  account and overall, yearly cost, and the held lines without a TER (say how much value they represent; don't fill
  them in silently: `--as-changes` drafts the `SetSecurity ter=` rows pp-reconcile books). Contract fees (an
  assurance-vie's management fee on its UC value or euro fund) are read from the file when stored (`SetAccount`
  rows, booked by pp-reconcile); deposit accounts with one are listed with their balance. When a contract has no
  stored rate, ask the user and pass it with `--contract-fees` (it also overrides a stored rate) to get the all-in
  yearly cost, and suggest storing it.
- `pp prices <xml> <security filter> [--from d] [--to d] [--json|--csv]` stored prices (unit, exact) and the latest
  quote (`--invalid`: only junk-dated prices, as `pp check` flags them): basis for tracking error or a single security's figures (use `pp risk` for an account selection), and for comparing with an external source. Never parse
  the XML for this.
- `pp check <xml> [filter] [--as-of d] [--stale-days n] [--min-negative x] [--feeds]` stale/manual prices, negative cash, missing ISIN,
  implausible price histories (junk dates, unexplained jumps, gaps while held): check before computing returns or
  volatility.
- `pp feed-test <xml> [filter] [--held]` fetch current quotes without writing, to value with fresher prices than the file.
- `pp lookup <ISIN|name> [--check]` ticker and last closes of a security the user is considering (`latest-only` =
  no daily history on that ticker).

## Recipes
- **Net worth / balances**: `pp report <xml> <filter> <date>`; group by contract (a contract is often one securities
  account plus its cash accounts), by owner or by account type, as the user organises it.
- **Allocation**: by asset class or region, `pp alloc <xml> "" --taxonomy "<name>" [--date d]` (empty filter = all
  accounts) uses the classification kept in the file; report the unassigned lines it warns about rather than
  guessing them. By security or account, weights from `report --json`. Only when the file has no suitable taxonomy,
  classify by hand (ask the user or infer from names/ISINs and say so: equity ETF, bond, euro fund = cash account,
  SCPI = real estate).
- **Contributions and income** over a period: contributions from `pp flows` (net in/out), income and costs from
  `pp income` (dividends, interest, fees, taxes per year or month, per security with `--securities`).
  Gain and returns: `pp perf` (gain, TTWROR, IRR per year or period) and `pp flows` (net contributions) give PP's
  own numbers; use those, not a hand computation.
- **Cash available to invest**: `pp report <xml> "" --liquidity "<free group>;<locked group>"` splits cash and
  securities by the user's liquidity groups (exact names from `pp groups`; ask the user which ones mean free and
  locked money, never guess which accounts are free). Mention what is not freely usable (euro funds inside an assurance-vie, employee savings, PEL)
  as the user's groups and situation say.
- **Rebalancing**: with target weights from the user, current value per line, and any new money, compute the amount and
  approximate shares to buy/sell per line (using the price and its date). Prefer showing a buy-only option when new
  money allows it. Note fees, taxes and envelope constraints (PEA, assurance-vie) the user should check. Once the
  user picks target units, `pp solve <xml> <securities account> <date> <targets.csv>` (CSV `Security,Shares`) gives
  the exact Buy/Sell values and the net cash.
- **Before a trade**: show current position, weight before/after, cash after, and the price date used.

## Output style
Short tables with dates and totals; a line per assumption; note stale prices. Never claim a figure you did not compute.
For modelling conventions of the file (how deposits, fees and euro funds are booked), see
`../pp-reconcile/reference.md`.
