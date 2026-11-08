// SPDX-License-Identifier: Apache-2.0
package ppcli.feed;

import com.google.gson.JsonParser;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import java.util.regex.Pattern;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.SecurityPrice;
import name.abuchen.portfolio.util.WebAccess;
import ppcli.cli.CliException;
import ppcli.output.Numbers;
import ppcli.portfolio.Labels;

/**
 * Downloads a fund's daily history from FT Markets ({@code pp backfill --source ft}), for funds whose Yahoo tickers
 * only have the latest quote.
 *
 * <p>The FT id (xid) of {@code <ISIN>:<currency>} is read from the {@code data-mod-config} of the fund's historical
 * tearsheet, together with the fund's inception date. The history comes from FT's ajax endpoint in requests of at
 * most one year, as html table rows (date, open, high, low, close, volume); the close is kept. FT gives 2 decimals.
 */
public final class FtDownload {
  /** Decimal places of FT prices. */
  public static final int DECIMALS = 2;
  private static final String HOST = "markets.ft.com";
  private static final DateTimeFormatter REQUEST_DATE = DateTimeFormatter.ofPattern("yyyy/MM/dd");
  private static final DateTimeFormatter ROW_DATE = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.US);
  private static final Pattern XID = Pattern.compile("&quot;xid&quot;:&quot;(\\d+)&quot;");
  private static final Pattern INCEPTION = Pattern.compile("&quot;inception&quot;:&quot;(\\d{4}-\\d{2}-\\d{2})");
  private static final Pattern ROW = Pattern.compile("<tr>(.*?)</tr>", Pattern.DOTALL);
  private static final Pattern CELL = Pattern.compile("<td[^>]*>(.*?)</td>", Pattern.DOTALL);
  private static final Pattern LONG_DATE = Pattern.compile("mod-ui-hide-small-below\">([^<]+)<");
  /** Column of the close in a row: date, open, high, low, close, volume. */
  private static final int CLOSE = 4;

  private FtDownload() {}

  /** Where FT histories come from (tests replace the network). */
  @FunctionalInterface
  public interface Source {
    /**
     * The history of {@code security} from {@code from} (or its inception when {@link LocalDate#MIN}) to {@code to}.
     *
     * @throws CliException (abort) when FT does not know the fund or the download fails
     */
    PriceDownload.History fetch(Security security, LocalDate from, LocalDate to);
  }

  /**
   * The production source; {@code to} must not be {@link LocalDate#MAX}.
   *
   * @param pause pause between two requests
   */
  public static Source network(final Duration pause) {
    return (security, from, to) -> fetch(security, from, to, pause);
  }

  private static PriceDownload.History fetch(final Security security, final LocalDate from, final LocalDate to,
      final Duration pause) {
    final var isin = Labels.orEmpty(security.getIsin()).strip();
    if (isin.isEmpty()) {
      throw CliException.abort("'" + Labels.security(security) + "' has no ISIN, FT needs <ISIN>:<currency>");
    }
    final var symbol = isin + ":" + security.getCurrencyCode();
    final Tearsheet tearsheet;
    try {
      tearsheet = parseTearsheet(new WebAccess(HOST, "/data/funds/tearsheet/historical").addParameter("s", symbol)
          .get());
    } catch (final Throwable t) { // PP's logging can throw outside OSGi
      throw CliException.abort("FT tearsheet of " + symbol + ": " + PriceDownload.message(t));
    }
    if (tearsheet.xid() == null) {
      throw CliException.abort("FT has no fund " + symbol + " (no xid on its tearsheet)");
    }
    final var start = from.equals(LocalDate.MIN) ? tearsheet.inception() : from;
    if (start == null) {
      throw CliException.abort("FT gives no inception date for " + symbol + ", pass --from");
    }
    final var source = "FT " + symbol + " xid=" + tearsheet.xid();
    final var byDate = new TreeMap<LocalDate, SecurityPrice>();
    final var chunks = chunks(start, to);
    for (final var chunk : chunks) {
      if (chunk != chunks.getFirst()) {
        sleep(pause);
      }
      try {
        final var body = new WebAccess(HOST, "/data/equities/ajax/get-historical-prices")
            .addParameter("startDate", chunk.from().format(REQUEST_DATE))
            .addParameter("endDate", chunk.to().format(REQUEST_DATE))
            .addParameter("symbol", tearsheet.xid())
            .get();
        parseHistory(body).forEach(p -> byDate.put(p.getDate(), p));
      } catch (final Throwable t) { // PP's logging can throw outside OSGi
        throw CliException.abort("download failed for '" + Labels.security(security) + "': " + source + " "
            + chunk.from() + ".." + chunk.to() + ": " + PriceDownload.message(t));
      }
    }
    if (byDate.isEmpty()) {
      throw CliException.abort("download failed for '" + Labels.security(security) + "': " + source + ": no prices");
    }
    return new PriceDownload.History(List.copyOf(byDate.values()), source, DECIMALS);
  }

  /**
   * What the tearsheet tells.
   *
   * @param xid FT id, or null when the page has none (unknown fund)
   * @param inception inception date, or null
   */
  record Tearsheet(String xid, LocalDate inception) {}

  /** The xid and inception date from the {@code data-mod-config} attributes of a tearsheet page. */
  static Tearsheet parseTearsheet(final String html) {
    final var xid = XID.matcher(html);
    final var inception = INCEPTION.matcher(html);
    return new Tearsheet(xid.find() ? xid.group(1) : null,
        inception.find() ? LocalDate.parse(inception.group(1)) : null);
  }

  /**
   * An inclusive date range.
   *
   * @param from first day
   * @param to last day
   */
  record Range(LocalDate from, LocalDate to) {}

  /** {@code from}..{@code to} in consecutive ranges of at most one year. */
  static List<Range> chunks(final LocalDate from, final LocalDate to) {
    final var chunks = new ArrayList<Range>();
    for (var start = from; !start.isAfter(to); start = start.plusYears(1)) {
      final var end = start.plusYears(1).minusDays(1);
      chunks.add(new Range(start, end.isAfter(to) ? to : end));
    }
    return chunks;
  }

  /** The closes of an ajax response ({@code {"html":"<tr>…</tr>…"}}); rows without a date or a close are skipped. */
  static List<SecurityPrice> parseHistory(final String body) {
    final var html = JsonParser.parseString(body).getAsJsonObject().get("html").getAsString();
    final var prices = new ArrayList<SecurityPrice>();
    final var rows = ROW.matcher(html);
    while (rows.find()) {
      final var cells = new ArrayList<String>();
      final var cell = CELL.matcher(rows.group(1));
      while (cell.find()) {
        cells.add(cell.group(1));
      }
      if (cells.size() <= CLOSE) {
        continue;
      }
      final var date = LONG_DATE.matcher(cells.getFirst());
      try {
        final var close = new BigDecimal(cells.get(CLOSE).replace(",", "").strip());
        if (date.find() && close.signum() > 0) {
          prices.add(new SecurityPrice(LocalDate.parse(date.group(1).strip(), ROW_DATE),
              close.movePointRight(Numbers.SHARE_SCALE).longValueExact()));
        }
      } catch (final NumberFormatException | DateTimeParseException | ArithmeticException e) {
        continue;
      }
    }
    return prices;
  }

  private static void sleep(final Duration pause) {
    if (pause.isZero()) {
      return;
    }
    try {
      Thread.sleep(pause);
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
