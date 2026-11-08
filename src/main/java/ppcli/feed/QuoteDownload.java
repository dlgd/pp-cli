// SPDX-License-Identifier: Apache-2.0
package ppcli.feed;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.SecurityPrice;
import name.abuchen.portfolio.online.Factory;
import name.abuchen.portfolio.online.QuoteFeed;
import name.abuchen.portfolio.online.impl.YahooFinanceQuoteFeed;
import name.abuchen.portfolio.util.OnlineHelper;
import name.abuchen.portfolio.util.WebAccess;
import ppcli.cli.CliException;
import ppcli.output.Numbers;
import ppcli.portfolio.Labels;

/**
 * Downloads the full quote history of a security from its configured feed, ignoring the quotes it already has.
 *
 * <p>PP's feeds only ask for the recent window when a security has quotes. For Yahoo, PP's own request asks for at
 * most 30 years; this class asks Yahoo's chart API, with PP's HTTP client and user agent (plain clients get HTTP
 * 429), for daily closes since 1970 ({@code period1=0}: {@code range=max} silently returns weekly data), else for
 * {@code range=max} weekly. It checks the granularity Yahoo reports and converts the closes like PP's
 * {@link YahooFinanceQuoteFeed} does (rounded to 4 decimals, dates in the exchange's time zone, GBp/GBP scaled).
 * Other feeds are called through PP on a copy of the security without quotes, so they fetch everything they can.
 */
public final class QuoteDownload {
  private static final String YAHOO_HOST = "query1.finance.yahoo.com";
  private static final int YAHOO_DECIMALS = 4;
  private static final int MAX_ERROR_LENGTH = 200;

  private QuoteDownload() {}

  /**
   * A downloaded history.
   *
   * @param quotes quotes by date, positive values only
   * @param source what was asked, e.g. {@code YAHOO 0P0000WH6N.SW range=max interval=1d}
   * @param decimals decimal places the source gives (quotes rounded to fewer than PP's 8 also match a stored quote
   *     that rounds to them)
   */
  public record History(List<SecurityPrice> quotes, String source, int decimals) {
    /** A history with PP's full precision. */
    public History(final List<SecurityPrice> quotes, final String source) {
      this(quotes, source, Numbers.SHARE_SCALE);
    }
  }

  /** Where histories come from (tests replace the network). */
  @FunctionalInterface
  public interface Source {
    /**
     * The full history of {@code security}.
     *
     * @throws CliException (abort) when the feed fails or returns nothing
     */
    History fetch(Security security);
  }

  /** The production source: Yahoo with {@code range=max}, any other feed through PP. */
  public static History fetch(final Security security) {
    final var feed = Labels.orEmpty(security.getFeed());
    if (feed.isEmpty() || QuoteFeed.MANUAL.equals(feed)) {
      throw CliException.abort("'" + Labels.security(security) + "' has no online feed (feed "
          + (feed.isEmpty() ? "none" : feed) + ")");
    }
    return YahooFinanceQuoteFeed.ID.equals(feed) ? yahoo(security) : viaPp(security);
  }

  private static History yahoo(final Security security) {
    final var ticker = Labels.orEmpty(security.getTickerSymbol()).strip();
    if (ticker.isEmpty()) {
      throw CliException.abort("'" + Labels.security(security) + "' has no ticker for the YAHOO feed");
    }
    final var errors = new ArrayList<String>();
    final var requests = List.of(
        new YahooRequest("all daily", "1d",
            Map.of("period1", "0", "period2", Long.toString(Instant.now().getEpochSecond()))),
        new YahooRequest("range=max weekly", "1wk", Map.of("range", "max")));
    for (final var request : requests) {
      final var source = "YAHOO " + ticker + " " + request.label();
      try {
        final var web = new WebAccess(YAHOO_HOST, "/v8/finance/chart/" + ticker)
            .addUserAgent(OnlineHelper.getYahooFinanceUserAgent());
        request.parameters().forEach(web::addParameter);
        final var body = web.addParameter("interval", request.interval()).get();
        final var chart = parseYahoo(body, security.getCurrencyCode());
        if (chart.granularity() != null && !chart.granularity().equals(request.interval())) {
          errors.add(source + ": got " + chart.granularity() + " data");
        } else if (chart.quotes().isEmpty()) {
          errors.add(source + ": no quotes");
        } else {
          return new History(chart.quotes(), source);
        }
      } catch (final Throwable t) { // PP's logging can throw outside OSGi
        errors.add(source + ": " + message(t));
      }
    }
    throw CliException.abort("download failed for '" + Labels.security(security) + "': " + String.join("; ", errors));
  }

  /**
   * One chart API request.
   *
   * @param label how the request is shown
   * @param interval requested {@code interval}
   * @param parameters other query parameters
   */
  private record YahooRequest(String label, String interval, Map<String, String> parameters) {}

  /**
   * A parsed chart API response.
   *
   * @param quotes quotes by date
   * @param granularity {@code dataGranularity} reported by Yahoo ({@code 1d}, {@code 1wk}…), or null
   */
  record YahooChart(List<SecurityPrice> quotes, String granularity) {}

  /**
   * Quotes from a Yahoo chart API response: the {@code close} of each timestamp, dated in the exchange's time zone,
   * rounded to 4 decimals; the last one wins when two fall on the same date.
   */
  static YahooChart parseYahoo(final String body, final String securityCurrency) {
    final var chart = JsonParser.parseString(body).getAsJsonObject().getAsJsonObject("chart");
    final var error = chart.get("error");
    if (error != null && !error.isJsonNull()) {
      throw new IllegalStateException(error.toString());
    }
    final var result = chart.getAsJsonArray("result").get(0).getAsJsonObject();
    final var meta = result.getAsJsonObject("meta");
    final var zone = string(meta, "exchangeTimezoneName").map(ZoneId::of).orElse(ZoneOffset.UTC);
    final var currency = string(meta, "currency").orElse(null);
    final var granularity = string(meta, "dataGranularity").orElse(null);
    final var timestamps = result.getAsJsonArray("timestamp");
    if (timestamps == null) {
      return new YahooChart(List.of(), granularity);
    }
    final var closes = result.getAsJsonObject("indicators").getAsJsonArray("quote").get(0).getAsJsonObject()
        .getAsJsonArray("close");
    final var byDate = new TreeMap<LocalDate, Long>();
    for (var i = 0; i < timestamps.size() && i < closes.size(); i++) {
      if (closes.get(i).isJsonNull()) {
        continue;
      }
      final var close = closes.get(i).getAsBigDecimal().setScale(YAHOO_DECIMALS, RoundingMode.HALF_UP);
      final var value = britishPounds(close.movePointRight(Numbers.SHARE_SCALE).longValueExact(), securityCurrency,
          currency);
      if (value > 0) {
        byDate.put(Instant.ofEpochSecond(timestamps.get(i).getAsLong()).atZone(zone).toLocalDate(), value);
      }
    }
    return new YahooChart(byDate.entrySet().stream().map(e -> new SecurityPrice(e.getKey(), e.getValue())).toList(),
        granularity);
  }

  /** Like PP: a quote in pence for a security in pounds is divided by 100, and the other way round. */
  private static long britishPounds(final long value, final String securityCurrency, final String quoteCurrency) {
    if ("GBP".equals(securityCurrency) && ("GBp".equals(quoteCurrency) || "GBX".equals(quoteCurrency))) {
      return value / 100;
    }
    if (("GBp".equals(securityCurrency) || "GBX".equals(securityCurrency)) && "GBP".equals(quoteCurrency)) {
      return value * 100;
    }
    return value;
  }

  private static Optional<String> string(final JsonObject object, final String key) {
    return Optional.ofNullable(object.get(key))
        .filter(JsonElement::isJsonPrimitive)
        .map(JsonElement::getAsString)
        .filter(s -> !s.isEmpty());
  }

  private static History viaPp(final Security security) {
    final var feed = Factory.getQuoteFeedProvider(security.getFeed());
    if (feed == null) {
      throw CliException.abort("unknown feed " + security.getFeed());
    }
    final var copy = security.deepCopy();
    copy.removeAllPrices();
    final var source = security.getFeed() + " " + Labels.orEmpty(security.getTickerSymbol()) + " (full history)";
    try {
      final var data = feed.getHistoricalQuotes(copy, false);
      if (!data.getErrors().isEmpty()) {
        throw CliException.abort("download failed for '" + Labels.security(security) + "': "
            + String.join("; ", data.getErrors().stream().map(QuoteDownload::message).toList()));
      }
      final var byDate = new TreeMap<LocalDate, SecurityPrice>();
      data.getPrices().stream().filter(p -> p.getValue() > 0).forEach(p -> byDate.put(p.getDate(), p));
      if (byDate.isEmpty()) {
        throw CliException.abort("download failed for '" + Labels.security(security) + "': no quotes");
      }
      return new History(List.copyOf(byDate.values()), source);
    } catch (final CliException e) {
      throw e;
    } catch (final Throwable t) { // PP's logging can throw outside OSGi
      throw CliException.abort("download failed for '" + Labels.security(security) + "': " + message(t));
    }
  }

  /** The class and message of {@code t}, shortened. */
  static String message(final Throwable t) {
    final var text = t.getClass().getSimpleName() + ": " + t.getMessage();
    return text.length() > MAX_ERROR_LENGTH ? text.substring(0, MAX_ERROR_LENGTH) + "…" : text;
  }
}
