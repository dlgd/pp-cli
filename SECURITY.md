# Security and privacy

## Your data

Portfolio files and bank, broker or insurer statements are personal data. **Never attach them, or excerpts, screenshots
or real amounts from them, to an issue, a pull request or a discussion**: everything posted there is public and stays in
the history. To report a bug, reproduce it with a small made-up file, or describe the shape of the data (account
types, transaction types, dates) with invented names and amounts.

pp-cli itself runs locally. It sends no data anywhere, except the quote requests PP's feeds make (Yahoo, FT Markets)
for `pp quotes --test-feeds`, `pp search`, `pp backfill` and `pp check --feeds`, which carry ISINs or ticker symbols,
never holdings or amounts.

## Reporting a vulnerability

Please report security problems (for example a way for a crafted changes CSV or portfolio file to write outside the
output file) privately through GitHub's
[private vulnerability reporting](https://github.com/dlgd/pp-cli/security/advisories/new), not in a public issue.
This is a personal project: reports are handled on a best-effort basis.
