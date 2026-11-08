// SPDX-License-Identifier: Apache-2.0
package ppcli.analysis;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.Writer;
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
import org.apache.commons.csv.CSVPrinter;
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
 * The buys and sells that bring a securities account to target units at a date ({@code pp solve}), valued at the
 * stored price of that date (or the last one before it).
 */
public final class UnitSolver {
  /** Note of the balancing row in the changes CSV. */
  static final String BALANCE_NOTE = "pp solve: balances the net cash of the rows above";

  private UnitSolver() {}

  /**
   * One target and the trade that reaches it.
   *
   * @param security security name
   * @param isin ISIN (may be null)
   * @param ticker ticker (may be null)
   * @param held shares held at the date
   * @param target target shares
   * @param delta target - held
   * @param price unit price used
   * @param priceDate date of that price
   * @param type {@code Buy}, {@code Sell} or null when nothing changes
   * @param value cash moved by the trade, rounded half-up to cents (0 when nothing changes)
   */
  public record Trade(String security, String isin, String ticker, BigDecimal held, BigDecimal target,
      BigDecimal delta, BigDecimal price, LocalDate priceDate, String type, BigDecimal value) {}

  /**
   * The solution.
   *
   * @param portfolio securities account name
   * @param cash its reference account name
   * @param date trade date
   * @param currency the reference account's currency
   * @param trades one per target, in target order
   * @param sells sum of the sell values
   * @param buys sum of the buy values
   * @param netCash sells - buys: what the trades add to (or, negative, take from) the reference account
   */
  public record Solution(String portfolio, String cash, LocalDate date, String currency, List<Trade> trades,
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
      if (!header.contains(ChangeCsv.SECURITY) || !header.contains(ChangeCsv.SHARES)) {
        throw CliException.abort(file + ": columns Security and Shares are required");
      }
      for (final var record : parser) {
        final var line = parser.getCurrentLineNumber();
        final var name = record.get(header.indexOf(ChangeCsv.SECURITY));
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
   * Solves for {@code targets} in {@code portfolio} at the end of {@code date}; securities without a target are left
   * as they are.
   *
   * @throws CliException (abort) when a security has no price on or before the date, or is not in the reference
   *     account's currency
   */
  public static Solution solve(final Client client, final Portfolio portfolio, final LocalDate date,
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
      final var price = Valuation.priceOnOrBefore(security, date)
          .orElseThrow(() -> CliException.abort(name + " has no price on or before " + date));
      final var before = Numbers.shares(held.getOrDefault(security, 0L));
      final var target = Numbers.shares(entry.getValue());
      final var delta = target.subtract(before);
      final var unit = Numbers.price(price.getValue());
      final var value = delta.abs().multiply(unit).setScale(Numbers.AMOUNT_SCALE, RoundingMode.HALF_UP);
      final var type = delta.signum() > 0 ? ChangeType.BUY : delta.signum() < 0 ? ChangeType.SELL : null;
      if (type == ChangeType.BUY) {
        buys = buys.add(value);
      } else if (type == ChangeType.SELL) {
        sells = sells.add(value);
      }
      trades.add(new Trade(name, security.getIsin(), security.getTickerSymbol(), before, target, delta, unit,
          price.getDate(), type == null ? null : type.label(), value));
    }
    return new Solution(portfolio.getName().strip(), cash.getName().strip(), date, cash.getCurrencyCode(),
        List.copyOf(trades), sells, buys, sells.subtract(buys));
  }

  /**
   * Writes the trades as a changes CSV ({@code pp apply}): one {@code Buy}/{@code Sell} row per trade, then, unless
   * the net cash is zero, a {@code Fees} (net cash positive) or {@code FeeRefund} (negative) row on the reference
   * account that brings the net cash back to zero.
   */
  public static void writeChanges(final Solution solution, final Writer out) {
    final var format = CSVFormat.DEFAULT.builder()
        .setHeader(ChangeCsv.COLUMNS.toArray(String[]::new))
        .setRecordSeparator('\n')
        .setCommentMarker('#')
        .get();
    try {
      final var printer = new CSVPrinter(out, format);
      for (final var t : solution.trades()) {
        if (t.type() != null) {
          printer.printRecord(row(t.type(), solution.portfolio(), solution.cash(), solution.date(), t.security(),
              t.isin(), t.ticker(), t.delta().abs().toPlainString(), t.value().toPlainString(), ""));
        }
      }
      if (solution.netCash().signum() != 0) {
        printer.printComment("net cash " + solution.netCash().toPlainString() + " " + solution.currency()
            + "; remove the next row if it really moved");
        printer.printRecord(row(solution.netCash().signum() > 0 ? ChangeType.FEES.label()
            : ChangeType.FEE_REFUND.label(), solution.cash(), "", solution.date(), "", "", "", "",
            solution.netCash().abs().toPlainString(), BALANCE_NOTE));
      }
      printer.flush();
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static List<String> row(final String type, final String owner, final String cash, final LocalDate date,
      final String security, final String isin, final String ticker, final String shares, final String value,
      final String note) {
    return ChangeCsv.COLUMNS.stream().map(column -> switch (column) {
      case ChangeCsv.TYPE -> type;
      case ChangeCsv.OWNER -> owner;
      case ChangeCsv.CASH -> cash;
      case ChangeCsv.DATE -> date.toString();
      case ChangeCsv.SECURITY -> security;
      case ChangeCsv.ISIN -> Labels.orEmpty(isin);
      case ChangeCsv.TICKER -> Labels.orEmpty(ticker);
      case ChangeCsv.SHARES -> shares;
      case ChangeCsv.VALUE -> value;
      case ChangeCsv.NOTE -> note;
      default -> "";
    }).toList();
  }
}
