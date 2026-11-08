// SPDX-License-Identifier: Apache-2.0
package ppcli.analysis;

import java.io.PrintStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.TransactionOwner;
import name.abuchen.portfolio.money.CurrencyConverter;
import name.abuchen.portfolio.snapshot.ClientPerformanceSnapshot;
import name.abuchen.portfolio.snapshot.ClientPerformanceSnapshot.CategoryType;
import name.abuchen.portfolio.util.Interval;
import ppcli.output.NumberStyle;
import ppcli.output.Numbers;
import ppcli.output.TextTable;
import ppcli.portfolio.Labels;
import ppcli.portfolio.Valuation;

/**
 * Income and costs of a selection of accounts per period ({@code pp income}): the earnings, fees and taxes
 * categories of PP's {@link ClientPerformanceSnapshot}, the same figures {@code pp perf} sums up, split into
 * dividends (earnings linked to a security) and interest (the others) and, over the whole range, per security.
 */
public final class IncomeReport {
  /** Label of the per-security line for earnings, fees and taxes not linked to a security. */
  public static final String OTHER = "(not linked to a security)";

  private IncomeReport() {}

  /**
   * One period.
   *
   * @param label period label
   * @param start opening date (flows on this day belong to the previous period, like PP)
   * @param end closing date
   * @param dividends gross earnings linked to a security (dividends, interest of bonds)
   * @param interest gross earnings not linked to a security (account interest, net of interest charges)
   * @param earnings dividends + interest
   * @param fees fees paid (positive), including the fees of buys and sells
   * @param taxes taxes paid (positive), including the taxes withheld on dividends and sells
   * @param net earnings - fees - taxes
   */
  public record Row(String label, LocalDate start, LocalDate end, BigDecimal dividends, BigDecimal interest,
      BigDecimal earnings, BigDecimal fees, BigDecimal taxes, BigDecimal net) {}

  /**
   * Income and costs of one security over the whole range.
   *
   * @param security security name, or {@link #OTHER}
   * @param isin ISIN (null for {@link #OTHER} or a security without one)
   * @param earnings gross earnings
   * @param fees fees
   * @param taxes taxes
   * @param net earnings - fees - taxes
   */
  public record SecurityRow(String security, String isin, BigDecimal earnings, BigDecimal fees, BigDecimal taxes,
      BigDecimal net) {}

  /**
   * The report.
   *
   * @param currency base currency
   * @param periods one row per period (a single row without a split)
   * @param total the whole range
   * @param securities per security over the whole range, largest earnings first, {@link #OTHER} last
   */
  public record Result(String currency, List<Row> periods, Row total, List<SecurityRow> securities) {}

  /** Computes income and costs of the selection on {@code from..to}, split as requested. */
  public static Result compute(final Client client, final Predicate<TransactionOwner<?>> select, final LocalDate from,
      final LocalDate to, final Periods.Split split) {
    final var filtered = PerformanceReport.filter(client, select);
    final var converter = Valuation.converter(client);
    final var rows = Periods.split(from, to, split).stream()
        .map(p -> row(p.label(), p.start(), p.end(), snapshot(filtered, converter, p.start(), p.end())))
        .toList();
    final var whole = snapshot(filtered, converter, from, to);
    final var total = split == Periods.Split.NONE ? rows.getFirst() : row(from + ".." + to, from, to, whole);
    return new Result(client.getBaseCurrency(), rows, total, securities(whole));
  }

  private static ClientPerformanceSnapshot snapshot(final Client filtered, final CurrencyConverter converter,
      final LocalDate start, final LocalDate end) {
    return new ClientPerformanceSnapshot(filtered, converter, Interval.of(start, end));
  }

  private static Row row(final String label, final LocalDate start, final LocalDate end,
      final ClientPerformanceSnapshot snapshot) {
    final var earnings = value(snapshot, CategoryType.EARNINGS);
    final var dividends = snapshot.getCategoryByType(CategoryType.EARNINGS).getPositions().stream()
        .filter(p -> p.getSecurity() != null)
        .map(p -> Numbers.amount(p.getValue().getAmount()))
        .reduce(BigDecimal.ZERO.setScale(Numbers.AMOUNT_SCALE), BigDecimal::add);
    final var fees = value(snapshot, CategoryType.FEES);
    final var taxes = value(snapshot, CategoryType.TAXES);
    return new Row(label, start, end, dividends, earnings.subtract(dividends), earnings, fees, taxes,
        earnings.subtract(fees).subtract(taxes));
  }

  private static BigDecimal value(final ClientPerformanceSnapshot snapshot, final CategoryType type) {
    return Numbers.amount(snapshot.getValue(type).getAmount());
  }

  /** Earnings, fees and taxes per security from the positions of the three categories. */
  private static List<SecurityRow> securities(final ClientPerformanceSnapshot snapshot) {
    final var bySecurity = new LinkedHashMap<Security, BigDecimal[]>();
    final var types = List.of(CategoryType.EARNINGS, CategoryType.FEES, CategoryType.TAXES);
    for (var i = 0; i < types.size(); i++) {
      final var column = i;
      snapshot.getCategoryByType(types.get(i)).getPositions().forEach(p -> add(bySecurity, p.getSecurity(), column,
          Numbers.amount(p.getValue().getAmount())));
    }
    final var rows = new ArrayList<SecurityRow>();
    bySecurity.forEach((security, v) -> rows.add(new SecurityRow(security == null ? OTHER : Labels.security(security),
        security == null ? null : security.getIsin(), v[0], v[1], v[2], v[0].subtract(v[1]).subtract(v[2]))));
    rows.sort(Comparator.comparing((SecurityRow r) -> OTHER.equals(r.security()))
        .thenComparing(Comparator.comparing(SecurityRow::earnings).reversed())
        .thenComparing(SecurityRow::security));
    return rows;
  }

  private static void add(final Map<Security, BigDecimal[]> map, final Security security, final int column,
      final BigDecimal amount) {
    final var zero = BigDecimal.ZERO.setScale(Numbers.AMOUNT_SCALE);
    final var values = map.computeIfAbsent(security, s -> new BigDecimal[] {zero, zero, zero});
    values[column] = values[column].add(amount);
  }

  /** Prints one line per period and the total, then optionally the lines per security. */
  public static void print(final Result r, final PrintStream out, final NumberStyle style,
      final boolean withSecurities) {
    out.println("== income and costs  (" + r.currency() + ", earnings gross of the taxes and fees withheld)");
    final var table = TextTable.indented("  ").left("period").right("dividends").right("interest")
        .right("earnings").right("fees").right("taxes").right("net");
    final var rows = new ArrayList<>(r.periods());
    if (r.periods().size() > 1) {
      rows.add(r.total());
    }
    rows.forEach(p -> table.row(p.label(), style.money(p.dividends()), style.money(p.interest()),
        style.money(p.earnings()), style.money(p.fees()), style.money(p.taxes()), style.money(p.net())));
    table.print(out, true);
    if (withSecurities) {
      out.println();
      out.println("  per security, " + r.total().label());
      final var securities = TextTable.indented("    ").left("security").left("isin").right("earnings")
          .right("fees").right("taxes").right("net");
      r.securities().forEach(s -> securities.row(s.security(), Labels.orEmpty(s.isin()), style.money(s.earnings()),
          style.money(s.fees()), style.money(s.taxes()), style.money(s.net())));
      securities.print(out, true);
    }
  }
}
