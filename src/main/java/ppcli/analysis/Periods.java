// SPDX-License-Identifier: Apache-2.0
package ppcli.analysis;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import ppcli.cli.CliException;

/** Splits a date range into calendar years, quarters or months, the way PP's "Year X" reporting periods do. */
public final class Periods {
  private Periods() {}

  /** How to split a range. */
  public enum Split {
    /** One period for the whole range. */
    NONE,
    /** One period per calendar year. */
    YEAR,
    /** One period per calendar quarter. */
    QUARTER,
    /** One period per calendar month. */
    MONTH;

    /** Parses {@code none}, {@code year}, {@code quarter} or {@code month} (null gives {@link #NONE}). */
    public static Split parse(final String text) {
      return parse(text, "--by");
    }

    /** Like {@link #parse(String)}; {@code option} names the option in the error message. */
    public static Split parse(final String text, final String option) {
      if (text == null) {
        return NONE;
      }
      return switch (text.strip().toLowerCase(java.util.Locale.ROOT)) {
        case "none" -> NONE;
        case "year" -> YEAR;
        case "quarter" -> QUARTER;
        case "month" -> MONTH;
        default -> throw CliException.usage("bad " + option + " '" + text + "' (expected none, year, quarter or "
            + "month)");
      };
    }
  }

  /**
   * One period. Following PP, the value at {@code start} is the opening value, so a calendar year runs from the
   * previous 31 December to its own.
   *
   * @param label {@code 2024}, {@code 2024-Q1}, {@code 2024-03} or the range for an unsplit report
   * @param start opening date (its end-of-day value is the opening value)
   * @param end closing date
   */
  public record Period(String label, LocalDate start, LocalDate end) {}

  /**
   * The dates of a time series: {@code from}, then the end of each period up to {@code to} (included).
   */
  public static List<LocalDate> dates(final LocalDate from, final LocalDate to, final Split every) {
    final var dates = new ArrayList<LocalDate>();
    dates.add(from);
    split(from, to, every).forEach(p -> dates.add(p.end()));
    return List.copyOf(dates);
  }

  /** The periods covering {@code from..to}; the first and the last one are clipped to the range. */
  public static List<Period> split(final LocalDate from, final LocalDate to, final Split by) {
    if (from.isAfter(to)) {
      throw CliException.usage("--from " + from + " is after --to " + to);
    }
    if (by == Split.NONE) {
      return List.of(new Period(from + ".." + to, from, to));
    }
    final var periods = new ArrayList<Period>();
    var start = from;
    while (start.isBefore(to)) {
      final var next = start.plusDays(1);
      final var end = switch (by) {
        case YEAR -> LocalDate.of(next.getYear(), 12, 31);
        case QUARTER -> {
          final var last = next.withMonth((next.getMonthValue() - 1) / 3 * 3 + 3);
          yield last.withDayOfMonth(last.lengthOfMonth());
        }
        default -> next.withDayOfMonth(next.lengthOfMonth());
      };
      final var clipped = end.isAfter(to) ? to : end;
      final var label = switch (by) {
        case YEAR -> String.valueOf(clipped.getYear());
        case QUARTER -> "%d-Q%d".formatted(clipped.getYear(), (clipped.getMonthValue() - 1) / 3 + 1);
        default -> "%d-%02d".formatted(clipped.getYear(), clipped.getMonthValue());
      };
      periods.add(new Period(label, start, clipped));
      start = clipped;
    }
    return periods;
  }
}
