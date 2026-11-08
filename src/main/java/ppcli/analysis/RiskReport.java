// SPDX-License-Identifier: Apache-2.0
package ppcli.analysis;

import java.io.PrintStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.TransactionOwner;
import name.abuchen.portfolio.money.CurrencyConverter;
import name.abuchen.portfolio.snapshot.PerformanceIndex;
import name.abuchen.portfolio.util.Interval;
import ppcli.output.TextTable;
import ppcli.portfolio.Valuation;

/**
 * Risk figures of a selection of accounts ({@code pp risk}) from PP's {@link PerformanceIndex}, as in the app's
 * performance chart and widgets: volatility and semideviation of the daily returns, maximum drawdown with its dates,
 * maximum drawdown duration and longest recovery.
 */
public final class RiskReport {
  private static final int RATE_SCALE = 6;
  private static final double DAYS_PER_YEAR = 365.25;

  private RiskReport() {}

  /**
   * A date range of the index.
   *
   * @param start first date
   * @param end last date
   * @param days days in between
   */
  public record Span(LocalDate start, LocalDate end, long days) {
    static Span of(final Interval interval) {
      return interval == null ? null : new Span(interval.getStart(), interval.getEnd(), interval.getDays());
    }
  }

  /**
   * One period.
   *
   * @param label period label
   * @param start opening date
   * @param end closing date
   * @param ttwror true time-weighted return of the period, as a fraction
   * @param volatility PP's volatility: standard deviation of the daily log returns (trading days while invested)
   *     scaled to the whole period, as a fraction
   * @param volatilityAnnualized the same scaled to one year (× √(365.25 / days of the period))
   * @param semideviation PP's semideviation: like the volatility, over the returns below the average
   * @param semideviationAnnualized the same scaled to one year
   * @param maxDrawdown largest fall from a peak of the TTWROR index, as a positive fraction
   * @param maxDrawdownSpan from that peak to the following trough
   * @param maxDrawdownDuration longest time spent below a previous peak (PP's maximum drawdown duration)
   * @param longestRecovery longest time from a trough back to the previous peak
   */
  public record Row(String label, LocalDate start, LocalDate end, BigDecimal ttwror, BigDecimal volatility,
      BigDecimal volatilityAnnualized, BigDecimal semideviation, BigDecimal semideviationAnnualized,
      BigDecimal maxDrawdown, Span maxDrawdownSpan, Span maxDrawdownDuration, Span longestRecovery) {}

  /**
   * The report.
   *
   * @param periods one row per period (a single row without a split)
   * @param total the whole range, computed on its own
   * @param warnings problems PP reported while computing (missing quotes, ...)
   */
  public record Result(List<Row> periods, Row total, List<String> warnings) {}

  /** Computes the risk figures of the selection on {@code from..to}, split as requested. */
  public static Result compute(final Client client, final Predicate<TransactionOwner<?>> select, final LocalDate from,
      final LocalDate to, final Periods.Split split) {
    final var filtered = PerformanceReport.filter(client, select);
    final var converter = Valuation.converter(client);
    final var warnings = new ArrayList<Exception>();
    final var rows = Periods.split(from, to, split).stream()
        .map(p -> row(filtered, converter, p.label(), p.start(), p.end(), warnings)).toList();
    final var total = split == Periods.Split.NONE ? rows.getFirst()
        : row(filtered, converter, from + ".." + to, from, to, warnings);
    return new Result(rows, total, warnings.stream().map(Exception::getMessage).distinct().toList());
  }

  private static Row row(final Client filtered, final CurrencyConverter converter, final String label,
      final LocalDate start, final LocalDate end, final List<Exception> warnings) {
    final var index = PerformanceIndex.forClient(filtered, converter, Interval.of(start, end), warnings);
    final var volatility = index.getVolatility();
    final var drawdown = index.getDrawdown();
    final var scale = Math.sqrt(DAYS_PER_YEAR / Math.max(1, end.toEpochDay() - start.toEpochDay()));
    return new Row(label, start, end, rate(index.getFinalAccumulatedPercentage()),
        rate(volatility.getStandardDeviation()), rate(volatility.getStandardDeviation() * scale),
        rate(volatility.getSemiDeviation()), rate(volatility.getSemiDeviation() * scale),
        rate(drawdown.getMaxDrawdown()), Span.of(drawdown.getIntervalOfMaxDrawdown()),
        Span.of(drawdown.getMaxDrawdownDuration()), Span.of(drawdown.getLongestRecoveryTime()));
  }

  private static BigDecimal rate(final double value) {
    return Double.isNaN(value) || Double.isInfinite(value) ? null
        : BigDecimal.valueOf(value).setScale(RATE_SCALE, RoundingMode.HALF_UP);
  }

  /** Prints one line per period and the total. */
  public static void print(final Result r, final PrintStream out) {
    out.println("== risk  (PP's figures on daily returns; p.a. = scaled by sqrt(365.25 / days))");
    final var table = TextTable.indented("  ").left("period").right("TTWROR").right("volatility")
        .right("vol. p.a.").right("semidev.").right("semi p.a.").right("max drawdown").left("peak .. trough")
        .left("max drawdown duration").left("longest recovery");
    final var rows = new ArrayList<>(r.periods());
    if (r.periods().size() > 1) {
      rows.add(r.total());
    }
    rows.forEach(p -> table.row(p.label(), percent(p.ttwror()), percent(p.volatility()),
        percent(p.volatilityAnnualized()), percent(p.semideviation()), percent(p.semideviationAnnualized()),
        percent(p.maxDrawdown() == null ? null : p.maxDrawdown().negate()), span(p.maxDrawdownSpan()),
        span(p.maxDrawdownDuration()), span(p.longestRecovery())));
    table.print(out, true);
  }

  private static String span(final Span s) {
    return s == null ? "-" : s.start() + ".." + s.end() + " (" + s.days() + "d)";
  }

  private static String percent(final BigDecimal fraction) {
    return fraction == null ? "-" : fraction.movePointRight(2).setScale(2, RoundingMode.HALF_UP).toPlainString() + "%";
  }
}
