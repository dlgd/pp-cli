# Reference: modelling conventions and pitfalls

## PP model for a French assurance-vie (a suggestion, adapt to how the file is organised)
- Contract = 1 securities account (UC: ETF, SCPI) + 1..n deposit accounts that represent the euro funds, named as
  the statement names them. The securities account's *reference account* pays for buys.
- Versement libre / programmé: `Deposit` of the FULL gross amount into the deposit account on the date de valeur;
  each ETF share of the split is a `Buy` (shares and quote as printed); the euro-fund share simply stays as cash.
- Frais de gestion sur UC (quarterly): statement lists negative shares per support. Model as `Sell` of those shares
  (value = amount) + a `Fees` row of the total on the same date so no phantom cash is created.
- SCPI "Distribution de revenus": `Dividend` with security + shares held; cash goes to the euro-fund deposit account the
  statement names. "Reset fiscal" distributions are also dividends.
- Participation aux bénéfices (year-end, per euro fund): `Interest` on 31/12 in the matching deposit account.
- Fusion-absorption / ISIN change: no transaction, update the security's ISIN (`SetSecurity` row, `isin=...`).
  Statement prints the new ISIN.
- Manual-quote securities (SCPI, some funds): add `Quote` rows dated as the statement's "date de valeur" of the part.
- Contract total on the provider site = sum of ALL PP accounts of the contract → a PP filter with them (`Filter`
  row), then `pp statement --filter "<contract>"`.

## Reading French insurer statements
- État de situation (annual): "SITUATION AU 31 DÉCEMBRE": shares, unit value, value per support; "PRIX DE REVIENT MOYEN";
  "DÉTAIL DES OPÉRATIONS": every operation since the previous statement with date de valeur, gross amount, split by
  support (net amount, unit value, shares); "FRAIS LIÉS AUX OPÉRATIONS"; "Total des versements" / rachats.
  Statement printed in year N+1 covers year N. Yields per euro fund are in the intro.
- Confirmation de versement libre: date de valeur, gross, split by support with shares. Page 2 may add bonus-offer text.
- Useful ties: Σ(PB per fund) = year-end euro-fund value − (previous + deposits kept in the fund);
  Σ(distributions) in the euro fund; fee shares × unit value = fee amount; total versements = Σ deposits.
- pdftotext wraps long names on two lines: join with the following numbers line before parsing.

## Pitfalls seen
- Buys dated before the money arrived (wrong dates in the PP file) → negative deposit account balance; compare
  dates with the statement.
- Earlier "Adjustment" plug rows (e.g. Interest/Sell on one date) hide real deposits and removals; decompose them against the statements and
  reduce/replace instead of stacking new rows on top (double counting).
- Transfers modelled via another account (e.g. sale in a PEE crediting the contract) can be off by cents vs the confirmed amount.
- PP quote feed (Yahoo) ≠ insurer NAV → tiny differences (≈0.02%); stale or manual quotes cause larger gaps.
- Counting by walking the XML double counts; always use PP snapshots (`pp statement`).

## Employee savings plans (PEE / PERCO)
- PP model: one securities account (e.g. "PEE titres") + its reference deposit account ("PEE espèces"), which should end at 0.
- Employee payment + employer top-up (*abondement*, use the **net** amount) = one `Deposit` of the total + one `Buy` per fund
  (separate Buy rows for versement and abondement are fine; Note says which).
- *Intéressement* / *participation* / *prime de partage de la valeur* invested = `Deposit` + `Buy`. When paid to the bank
  instead, nothing in PP.
- *Remboursement anticipé* / *remboursement*: `Sell` (gross) + `Taxes` (social contributions) + `Removal` (net paid out).
- *Arbitrage / transfert* between funds: `Sell` + `Buy`, cash-neutral (the Buy may be dated a few days later).
- Date = the NAV date shown ("NAV at …"), not the request date. Maturity (*disponibilité*) is irrelevant in PP.
- Sources can be provider-site screenshots: "Available savings by fund and date" gives shares per fund; fund KID/DIC
  PDFs give ISINs. Fund renames/new share classes: new ISIN via `SetSecurity`, new funds via `Security` rows.
- Rounding residue of past payments (a few cents of negative balance): one explicit `Deposit` with a Note, never hidden.

## Escape hatch: one-off class (only when `pp apply` cannot express the change)
```java
// load: try (InputStream is = new FileInputStream(in)) { c = ClientFactory.load(is); }
// find the row, assert exactly one match, then change it. For buy/sell/transfers use the CrossEntry setters
// (BuySellEntry.setAmount/setShares/setDate/setNote update both sides). CrossEntry.updateFrom(t) only copies
// date/security/note/source, NOT amount or shares.
// ClientFactory.save(c, new File(out));
```
Amounts are in cents (long), shares ×1e8, quotes ×1e8. Assert match counts and abort on mismatch. Compile and run with
PP's jars on the classpath (`java -cp "$(pp --classpath)" Fix.java in.xml out.xml`), then verify with `pp diff` / `pp check`.
