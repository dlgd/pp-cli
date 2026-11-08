// SPDX-License-Identifier: Apache-2.0
package ppcli.analysis;

import java.io.PrintStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Transaction;
import name.abuchen.portfolio.model.TransactionOwner;
import name.abuchen.portfolio.snapshot.ClientPerformanceSnapshot.CategoryType;
import name.abuchen.portfolio.snapshot.PerformanceIndex;
import name.abuchen.portfolio.snapshot.filter.ClientSecurityFilter;
import name.abuchen.portfolio.snapshot.filter.PortfolioClientFilter;
import name.abuchen.portfolio.util.Interval;
import ppcli.output.NumberStyle;
import ppcli.output.Numbers;
import ppcli.output.TextTable;
import ppcli.portfolio.Labels;
import ppcli.portfolio.Valuation;

/**
 * Performance of a selection of accounts over one or several periods, from PP's own performance engine
 * ({@code pp perf}): the figures of the app's <em>Reports → Performance</em> view for the same filter.
 */
public final class PerformanceReport {
  private static final int RATE_SCALE = 6;

  private PerformanceReport() {}

  /**
   * One period.
   *
   * @param label period label
   * @param start opening date
   * @param end closing date
   * @param startValue value at the opening date
   * @param endValue value at the closing date
   * @param netDeposits net money brought in (positive) or taken out of the selection, see {@code pp net-deposits}
   * @param earnings dividends and interest
   * @param fees fees paid (positive, deducted from the delta)
   * @param taxes taxes paid (positive, deducted from the delta)
   * @param delta absolute gain (PP's delta): end value - start value - net deposits
   * @param ttwror true time-weighted rate of return of the period, as a fraction
   * @param ttwrorAnnualized the same, annualized (null for a period shorter than a year or without a rate)
   * @param irr internal rate of return, annualized, as a fraction (null when PP finds none)
   */
  public record Row(String label, LocalDate start, LocalDate end, BigDecimal startValue, BigDecimal endValue,
      BigDecimal netDeposits, BigDecimal earnings, BigDecimal fees, BigDecimal taxes, BigDecimal delta,
      BigDecimal ttwror, BigDecimal ttwrorAnnualized, BigDecimal irr) {}

  /**
   * The report.
   *
   * @param currency base currency
   * @param by what the rows are: {@code none}, {@code year}, {@code quarter}, {@code month} (periods),
   *     {@code account} or {@code security} (parts of the selection over the whole range)
   * @param periods one row per period, account or security (a single row without a split)
   * @param total the whole selection and range, computed on its own (rates are not the sum or product of the rows')
   * @param warnings problems PP reported while computing (missing quotes, ...)
   */
  public record Result(String currency, String by, List<Row> periods, Row total, List<String> warnings) {}

  /** How {@link #computeBy} splits a selection. */
  public enum Breakdown {
    /**
     * One row per selected deposit or securities account, each on its own (its transfers are deposits and removals).
     */
    ACCOUNT,
    /** One row per security traded in a selected securities account, as PP's performance of a security. */
    SECURITY;

    /** {@code account} or {@code security}, else empty. */
    public static Optional<Breakdown> parse(final String text) {
      return switch (text == null ? "" : text.strip().toLowerCase(Locale.ROOT)) {
        case "account" -> Optional.of(ACCOUNT);
        case "security" -> Optional.of(SECURITY);
        default -> Optional.empty();
      };
    }
  }

  /**
   * The default opening date: the day before the first transaction of the selection, so that the first day's deposits
   * count as deposits (PP values the opening date end-of-day).
   */
  public static Optional<LocalDate> firstTransaction(final Client client, final Predicate<TransactionOwner<?>> select) {
    return Stream.<TransactionOwner<?>>concat(client.getAccounts().stream(), client.getPortfolios().stream())
        .filter(select)
        .flatMap(owner -> owner.getTransactions().stream())
        .map(t -> t.getDateTime().toLocalDate()).min(LocalDate::compareTo)
        .map(date -> date.minusDays(1));
  }

  /**
   * The client as PP's filter of the selected accounts and securities accounts sees it: transfers, buys and sells
   * with the other side outside the selection become deposits, removals and deliveries.
   */
  public static Client filter(final Client client, final Predicate<TransactionOwner<?>> select) {
    final var portfolios = client.getPortfolios().stream().filter(select::test).toList();
    final var accounts = client.getAccounts().stream().filter(select::test).toList();
    return new PortfolioClientFilter(portfolios, accounts).filter(client);
  }

  /** Computes the performance of the selection on {@code from..to}, split as requested. */
  public static Result compute(final Client client, final Predicate<TransactionOwner<?>> select, final LocalDate from,
      final LocalDate to, final Periods.Split split) {
    final var filtered = filter(client, select);
    final var converter = Valuation.converter(client);
    final var warnings = new ArrayList<Exception>();
    final var rows = Periods.split(from, to, split).stream()
        .map(p -> row(filtered, converter, p.label(), p.start(), p.end(), warnings)).toList();
    final var total = split == Periods.Split.NONE ? rows.getFirst()
        : row(filtered, converter, from + ".." + to, from, to, warnings);
    return new Result(client.getBaseCurrency(), split.name().toLowerCase(Locale.ROOT), rows, total,
        warnings.stream().map(Exception::getMessage).distinct().toList());
  }

  /**
   * The performance of each account, or of each security, of the selection on {@code from..to}, and of the whole
   * selection. Accounts and securities without any value or deposit in the range are left out.
   */
  public static Result computeBy(final Client client, final Predicate<TransactionOwner<?>> select,
      final LocalDate from, final LocalDate to, final Breakdown by) {
    final var converter = Valuation.converter(client);
    final var warnings = new ArrayList<Exception>();
    final var filtered = filter(client, select);
    final var rows = new ArrayList<Row>();
    if (by == Breakdown.ACCOUNT) {
      Stream.<TransactionOwner<?>>concat(client.getAccounts().stream(), client.getPortfolios().stream())
          .filter(select)
          .forEach(o -> rows.add(row(filter(client, x -> x == o), converter, Labels.owner(o).strip(), from, to,
              warnings)));
    } else {
      client.getPortfolios().stream().filter(select::test)
          .flatMap(p -> p.getTransactions().stream())
          .filter(t -> !t.getDateTime().toLocalDate().isAfter(to))
          .map(Transaction::getSecurity)
          .distinct()
          .sorted(Comparator.comparing(Labels::security))
          .forEach(s -> rows.add(row(new ClientSecurityFilter(s).filter(filtered), converter, Labels.security(s), from,
              to, warnings)));
    }
    rows.removeIf(r -> r.startValue().signum() == 0 && r.endValue().signum() == 0 && r.netDeposits().signum() == 0
        && r.earnings().signum() == 0);
    final var total = row(filtered, converter, from + ".." + to, from, to, warnings);
    return new Result(client.getBaseCurrency(), by.name().toLowerCase(Locale.ROOT), List.copyOf(rows), total,
        warnings.stream().map(Exception::getMessage).distinct().toList());
  }

  private static Row row(final Client filtered, final name.abuchen.portfolio.money.CurrencyConverter converter,
      final String label, final LocalDate start, final LocalDate end, final List<Exception> warnings) {
    final var index = PerformanceIndex.forClient(filtered, converter, Interval.of(start, end), warnings);
    final var snapshot = index.getClientPerformanceSnapshot().orElseThrow();
    final var days = end.toEpochDay() - start.toEpochDay();
    return new Row(label, start, end,
        Numbers.amount(snapshot.getValue(CategoryType.INITIAL_VALUE).getAmount()),
        Numbers.amount(snapshot.getValue(CategoryType.FINAL_VALUE).getAmount()),
        Numbers.amount(snapshot.getValue(CategoryType.TRANSFERS).getAmount()),
        Numbers.amount(snapshot.getValue(CategoryType.EARNINGS).getAmount()),
        Numbers.amount(snapshot.getValue(CategoryType.FEES).getAmount()),
        Numbers.amount(snapshot.getValue(CategoryType.TAXES).getAmount()),
        Numbers.amount(snapshot.getAbsoluteDelta().getAmount()),
        rate(index.getFinalAccumulatedPercentage()),
        days < 365 ? null : rate(index.getFinalAccumulatedAnnualizedPercentage()),
        rate(index.getPerformanceIRR()));
  }

  private static BigDecimal rate(final double value) {
    return Double.isNaN(value) || Double.isInfinite(value) ? null
        : BigDecimal.valueOf(value).setScale(RATE_SCALE, RoundingMode.HALF_UP);
  }

  /** Prints one line per period and the total. */
  public static void print(final Result r, final PrintStream out, final NumberStyle style) {
    out.println("== performance  (" + r.currency() + ", rates as PP: TTWROR time-weighted, IRR annualized)");
    final var first = switch (r.by()) {
      case "account", "security" -> r.by();
      default -> "period";
    };
    final var table = TextTable.indented("  ").left(first).right("start").right("end").right("net deposits")
        .right("earnings").right("fees").right("taxes").right("delta").right("TTWROR").right("TTWROR p.a.")
        .right("IRR p.a.");
    final var rows = new ArrayList<>(r.periods());
    if (r.periods().size() > 1 || !first.equals("period")) {
      rows.add(r.total());
    }
    rows.forEach(p -> table.row(p.label(), style.money(p.startValue()), style.money(p.endValue()),
        style.money(p.netDeposits()), style.money(p.earnings()), style.money(p.fees()), style.money(p.taxes()),
        style.money(p.delta()), percent(p.ttwror()), percent(p.ttwrorAnnualized()), percent(p.irr())));
    table.print(out, true);
  }

  private static String percent(final BigDecimal fraction) {
    return fraction == null ? "-" : fraction.movePointRight(2).setScale(2, RoundingMode.HALF_UP).toPlainString() + "%";
  }
}
