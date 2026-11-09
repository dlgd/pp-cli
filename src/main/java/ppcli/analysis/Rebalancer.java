// SPDX-License-Identifier: Apache-2.0
package ppcli.analysis;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.snapshot.PortfolioSnapshot;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import ppcli.changes.ChangeCsv;
import ppcli.changes.ChangeType;
import ppcli.changes.CsvInput;
import ppcli.changes.Decimals;
import ppcli.cli.CliException;
import ppcli.output.Numbers;
import ppcli.portfolio.Labels;
import ppcli.portfolio.Resolver;
import ppcli.portfolio.Valuation;

/**
 * The buys and sells that bring a securities account to target units at a date ({@code pp rebalance}), valued at the
 * stored quote of that date (or the last one before it).
 */
public final class Rebalancer {
  /** Column of the targets CSV naming a security by ISIN, ticker symbol or exact name. */
  private static final String TARGET_SECURITY = "Security";
  /** Note of the balancing row in the changes CSV. */
  static final String BALANCE_NOTE = "pp rebalance: balances the net cash of the rows above";

  private Rebalancer() {}

  /**
   * One target and the trade that reaches it.
   *
   * @param security security name
   * @param isin ISIN (may be null)
   * @param ticker ticker (may be null)
   * @param held shares held at the date
   * @param target target shares
   * @param delta target - held
   * @param quote unit quote used
   * @param quoteDate date of that quote
   * @param type {@code Buy}, {@code Sell} or null when nothing changes
   * @param value cash moved by the trade, rounded half-up to cents (0 when nothing changes)
   */
  public record Trade(String security, String isin, String ticker, BigDecimal held, BigDecimal target,
      BigDecimal delta, BigDecimal quote, LocalDate quoteDate, String type, BigDecimal value) {}

  /**
   * The solution.
   *
   * @param securitiesAccount securities account name
   * @param referenceAccount its reference account name
   * @param date trade date
   * @param currency the reference account's currency
   * @param trades one per target, in target order
   * @param sells sum of the sell values
   * @param buys sum of the buy values
   * @param netCash sells - buys: what the trades add to (or, negative, take from) the reference account
   */
  public record Solution(String securitiesAccount, String referenceAccount, LocalDate date, String currency,
      List<Trade> trades,
      BigDecimal sells, BigDecimal buys, BigDecimal netCash) {}

  /**
   * Reads targets from a CSV with columns {@code Security} (ISIN, ticker or exact name) and {@code Shares}.
   *
   * @return target shares (scaled by 10^8) by security, in file order
   * @throws CliException (abort) on a missing column, an unknown or repeated security, or bad shares
   */
  public static Map<Security, Long> readTargets(final Client client, final Path csv) {
    if (!Files.isRegularFile(csv)) {
      throw CliException.abort("file not found: " + csv);
    }
    final var file = csv.getFileName().toString();
    final var delimiter = CsvInput.delimiter(csv);
    final var format = CSVFormat.DEFAULT.builder()
        .setDelimiter(delimiter)
        .setHeader()
        .setSkipHeaderRecord(true)
        .setIgnoreEmptyLines(true)
        .setCommentMarker('#')
        .setTrim(true)
        .get();
    final var targets = new LinkedHashMap<Security, Long>();
    try (final var reader = Files.newBufferedReader(csv, StandardCharsets.UTF_8);
        final var parser = CSVParser.builder().setReader(reader).setFormat(format).get()) {
      final var header = parser.getHeaderNames().stream().map(h -> h.replace("﻿", "").strip()).toList();
      if (!header.contains(TARGET_SECURITY) || !header.contains(ChangeCsv.SHARES)) {
        throw CliException.abort(file + ": columns Security and Shares are required");
      }
      for (final var record : parser) {
        final var line = parser.getCurrentLineNumber();
        final var name = record.get(header.indexOf(TARGET_SECURITY));
        try {
          final var security = security(client, name);
          if (targets.put(security, Decimals.shares(
              CsvInput.number(record.get(header.indexOf(ChangeCsv.SHARES)), delimiter))) != null) {
            throw CliException.abort("security '" + Labels.security(security) + "' is listed twice");
          }
        } catch (final CliException e) {
          throw CliException.abort(file + " line " + line + ": " + e.getMessage());
        }
      }
    } catch (final IOException | UncheckedIOException e) {
      throw CliException.abort("cannot read " + file + ": " + e.getMessage());
    }
    if (targets.isEmpty()) {
      throw CliException.abort(file + ": no targets");
    }
    return targets;
  }

  /** By ISIN, else by ticker, else by exact trimmed name. */
  private static Security security(final Client client, final String text) {
    final var t = text.strip();
    if (client.getSecurities().stream().anyMatch(s -> t.equals(Labels.orEmpty(s.getIsin()).strip()))) {
      return Resolver.security(client, t, null, null);
    }
    if (client.getSecurities().stream().anyMatch(s -> t.equals(Labels.orEmpty(s.getTickerSymbol()).strip()))) {
      return Resolver.security(client, null, t, null);
    }
    return Resolver.security(client, null, null, t);
  }

  /**
   * The trades for {@code targets} in {@code portfolio} at the end of {@code date}; securities without a target are
   * left
   * as they are.
   *
   * @throws CliException (abort) when a security has no quote on or before the date, or is not in the reference
   *     account's currency
   */
  public static Solution rebalance(final Client client, final Portfolio portfolio, final LocalDate date,
      final Map<Security, Long> targets) {
    final var cash = portfolio.getReferenceAccount();
    if (cash == null) {
      throw CliException.abort("securities account '" + portfolio.getName().strip() + "' has no reference account");
    }
    final var held = new LinkedHashMap<Security, Long>();
    PortfolioSnapshot.create(portfolio, Valuation.converter(client), date).getPositions()
        .forEach(p -> held.merge(p.getSecurity(), p.getShares(), Long::sum));
    final var trades = new ArrayList<Trade>();
    var sells = BigDecimal.ZERO.setScale(Numbers.AMOUNT_SCALE);
    var buys = BigDecimal.ZERO.setScale(Numbers.AMOUNT_SCALE);
    for (final var entry : targets.entrySet()) {
      final var security = entry.getKey();
      final var name = Labels.security(security);
      if (!cash.getCurrencyCode().equals(security.getCurrencyCode())) {
        throw CliException.abort(name + " is in " + security.getCurrencyCode() + ", '" + cash.getName().strip()
            + "' in " + cash.getCurrencyCode() + " (foreign-currency bookings are not supported)");
      }
      final var quote = Valuation.quoteOnOrBefore(security, date)
          .orElseThrow(() -> CliException.abort(name + " has no quote on or before " + date));
      final var before = Numbers.shares(held.getOrDefault(security, 0L));
      final var target = Numbers.shares(entry.getValue());
      final var delta = target.subtract(before);
      final var unit = Numbers.quote(quote.getValue());
      final var value = delta.abs().multiply(unit).setScale(Numbers.AMOUNT_SCALE, RoundingMode.HALF_UP);
      final var type = delta.signum() > 0 ? ChangeType.BUY : delta.signum() < 0 ? ChangeType.SELL : null;
      if (type == ChangeType.BUY) {
        buys = buys.add(value);
      } else if (type == ChangeType.SELL) {
        sells = sells.add(value);
      }
      trades.add(new Trade(name, security.getIsin(), security.getTickerSymbol(), before, target, delta, unit,
          quote.getDate(), type == null ? null : type.label(), value));
    }
    return new Solution(portfolio.getName().strip(), cash.getName().strip(), date, cash.getCurrencyCode(),
        List.copyOf(trades), sells, buys, sells.subtract(buys));
  }

  /**
   * Prints the trades as a changes CSV ({@code pp apply}): one {@code Buy}/{@code Sell} row per trade, then, unless
   * the net cash is zero, a {@code Fees} (net cash positive) or {@code FeeRefund} (negative) row on the reference
   * account that brings the net cash back to zero.
   */
  public static void printChanges(final Solution solution, final PrintStream out) {
    final var rows = new ArrayList<Map<String, String>>();
    for (final var t : solution.trades()) {
      if (t.type() != null) {
        rows.add(Map.of(ChangeCsv.TYPE, t.type(), ChangeCsv.OWNER, solution.securitiesAccount(),
            ChangeCsv.CASH_ACCOUNT, solution.referenceAccount(), ChangeCsv.DATE, solution.date().toString(),
            ChangeCsv.SECURITY_NAME, t.security(), ChangeCsv.ISIN, Labels.orEmpty(t.isin()),
            ChangeCsv.TICKER_SYMBOL, Labels.orEmpty(t.ticker()), ChangeCsv.SHARES, t.delta().abs().toPlainString(),
            ChangeCsv.VALUE, t.value().toPlainString()));
      }
    }
    if (solution.netCash().signum() != 0) {
      rows.add(Map.of(ChangeCsv.COMMENT, "net cash " + solution.netCash().toPlainString() + " " + solution.currency()
          + "; remove the next row if it really moved"));
      rows.add(Map.of(ChangeCsv.TYPE, solution.netCash().signum() > 0 ? ChangeType.FEES.label()
          : ChangeType.FEE_REFUND.label(), ChangeCsv.OWNER, solution.referenceAccount(), ChangeCsv.DATE,
          solution.date().toString(), ChangeCsv.VALUE, solution.netCash().abs().toPlainString(), ChangeCsv.NOTE,
          BALANCE_NOTE));
    }
    ChangeCsv.write(out, rows);
  }
}
