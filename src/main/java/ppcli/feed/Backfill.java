// SPDX-License-Identifier: Apache-2.0
package ppcli.feed;

import java.io.PrintStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.SecurityPrice;
import ppcli.cli.CliException;
import ppcli.output.NumberStyle;
import ppcli.output.Numbers;
import ppcli.portfolio.Labels;

/**
 * Merges a downloaded history into a security's stored quotes ({@code pp backfill}): adds every missing date, keeps
 * existing quotes unless asked to overwrite, and first compares both on the dates they share, so a wrong ticker or a
 * history in another unit is caught before anything changes.
 */
public final class Backfill {
  /**
   * Two quotes match when they differ by at most this fraction of the stored one (0.01%), or when the source gives
   * fewer decimals and the stored quote rounds to the downloaded one.
   */
  static final BigDecimal TOLERANCE = new BigDecimal("0.0001");
  /** The merge aborts when more than this fraction of the shared dates do not match (1%). */
  static final BigDecimal MAX_MISMATCH_SHARE = new BigDecimal("0.01");
  private static final NumberStyle STYLE = NumberStyle.DEFAULT;

  private Backfill() {}

  /**
   * The largest difference on a shared date.
   *
   * @param date date
   * @param stored stored quote
   * @param fetched downloaded quote
   * @param percent (fetched - stored) / stored in percent, 4 decimals (null when the stored quote is 0)
   */
  public record Difference(LocalDate date, BigDecimal stored, BigDecimal fetched, BigDecimal percent) {}

  /**
   * Comparison on the dates both histories have.
   *
   * @param dates number of shared dates
   * @param matching shared dates whose quotes match within {@link #TOLERANCE}
   * @param worst the largest difference, or null when every shared quote is identical
   * @param decimals decimal places of the downloaded quotes
   */
  public record Overlap(int dates, int matching, Difference worst, int decimals) {

    /** How quotes are compared, e.g. {@code within 0.01%} or {@code within 0.01% or at 2 decimals}. */
    public String rule() {
      return "within 0.01%" + (decimals < Numbers.SHARE_SCALE ? " or at " + decimals + " decimals" : "");
    }
  }

  /**
   * Outcome for one security.
   *
   * @param security security name
   * @param source what was downloaded
   * @param fetched downloaded quotes within the requested range
   * @param fetchedFirst first downloaded date in the range
   * @param fetchedLast last downloaded date in the range
   * @param stored stored quotes before the merge
   * @param overlap comparison on the shared dates
   * @param added quotes added for missing dates
   * @param addedFirst first added date, or null
   * @param addedLast last added date, or null
   * @param replaced stored quotes replaced by a different downloaded one (only with overwrite)
   */
  public record Result(String security, String source, int fetched, LocalDate fetchedFirst, LocalDate fetchedLast,
      int stored, Overlap overlap, int added, LocalDate addedFirst, LocalDate addedLast, int replaced) {

    /** Prints the result in a few lines. */
    public void print(final PrintStream out) {
      out.println(security + ": " + source);
      out.println("  fetched " + fetched + " quotes" + (fetched == 0 ? "" : " " + fetchedFirst + ".." + fetchedLast)
          + ", stored " + stored);
      out.println("  overlap " + overlap.dates() + " dates: " + overlap.matching() + " match " + overlap.rule()
          + (overlap.worst() == null ? ", all identical" : ", worst " + overlap.worst().date() + " stored "
              + STYLE.quote(overlap.worst().stored()) + " fetched " + STYLE.quote(overlap.worst().fetched()) + " ("
              + (overlap.worst().percent() == null ? "n/a" : overlap.worst().percent().toPlainString() + "%") + ")"));
      out.println("  + " + added + " quotes added" + (added == 0 ? "" : " " + addedFirst + ".." + addedLast)
          + (replaced == 0 ? "" : ", ~ " + replaced + " replaced"));
    }
  }

  /**
   * Merges {@code history} (restricted to {@code from}..{@code to}) into {@code security}.
   *
   * @param overwrite replace stored quotes that differ from the downloaded ones
   * @throws CliException (abort) before changing anything when more than 1% of the shared dates differ
   */
  public static Result merge(final Security security, final QuoteDownload.History history, final LocalDate from,
      final LocalDate to, final boolean overwrite) {
    final var name = Labels.security(security);
    final var fetched = history.quotes().stream()
        .filter(p -> !p.getDate().isBefore(from) && !p.getDate().isAfter(to))
        .sorted(Comparator.comparing(SecurityPrice::getDate))
        .toList();
    final var stored = security.getPrices().stream()
        .collect(Collectors.toMap(SecurityPrice::getDate, Function.identity(), (a, b) -> b));
    final var overlap = overlap(fetched, stored, history.decimals());
    final var mismatches = overlap.dates() - overlap.matching();
    final var allowed = MAX_MISMATCH_SHARE.multiply(BigDecimal.valueOf(overlap.dates()));
    if (BigDecimal.valueOf(mismatches).compareTo(allowed) > 0) {
      throw CliException.abort(name + ": " + mismatches + " of " + overlap.dates() + " shared dates do not match "
          + overlap.rule() + " (worst " + overlap.worst().date() + " stored " + STYLE.quote(overlap.worst().stored())
          + " fetched " + STYLE.quote(overlap.worst().fetched()) + "); wrong ticker or unit? Nothing written");
    }

    final var added = new ArrayList<SecurityPrice>();
    var replaced = 0;
    for (final var p : fetched) {
      final var old = stored.get(p.getDate());
      if (old == null) {
        security.addPrice(new SecurityPrice(p.getDate(), p.getValue()));
        added.add(p);
      } else if (overwrite && old.getValue() != p.getValue()) {
        security.removePrice(old);
        security.addPrice(new SecurityPrice(p.getDate(), p.getValue()));
        replaced++;
      }
    }
    return new Result(name, history.source(), fetched.size(),
        fetched.isEmpty() ? null : fetched.getFirst().getDate(), fetched.isEmpty() ? null : fetched.getLast().getDate(),
        stored.size(), overlap, added.size(), added.isEmpty() ? null : added.getFirst().getDate(),
        added.isEmpty() ? null : added.getLast().getDate(), replaced);
  }

  private static Overlap overlap(final List<SecurityPrice> fetched, final Map<LocalDate, SecurityPrice> stored,
      final int decimals) {
    var dates = 0;
    var matching = 0;
    Difference worst = null;
    for (final var p : fetched) {
      final var old = stored.get(p.getDate());
      if (old == null) {
        continue;
      }
      dates++;
      final var s = BigDecimal.valueOf(old.getValue());
      final var f = BigDecimal.valueOf(p.getValue());
      final var diff = f.subtract(s).abs();
      if (diff.compareTo(s.multiply(TOLERANCE)) <= 0
          || decimals < Numbers.SHARE_SCALE && Numbers.quote(old.getValue()).setScale(decimals, RoundingMode.HALF_UP)
              .compareTo(Numbers.quote(p.getValue())) == 0) {
        matching++;
      }
      if (diff.signum() != 0 && (worst == null || relative(diff, s).compareTo(relative(worst)) > 0)) {
        worst = new Difference(p.getDate(), Numbers.quote(old.getValue()), Numbers.quote(p.getValue()),
            s.signum() == 0 ? null : f.subtract(s).movePointRight(2).divide(s, 4, RoundingMode.HALF_UP));
      }
    }
    return new Overlap(dates, matching, worst, decimals);
  }

  private static BigDecimal relative(final BigDecimal diff, final BigDecimal stored) {
    return stored.signum() == 0 ? diff : diff.divide(stored, 12, RoundingMode.HALF_UP);
  }

  private static BigDecimal relative(final Difference d) {
    return relative(d.fetched().subtract(d.stored()).abs(), d.stored());
  }
}
