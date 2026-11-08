// SPDX-License-Identifier: Apache-2.0
package ppcli.feed;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import name.abuchen.portfolio.model.LatestSecurityPrice;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.SecurityPrice;
import name.abuchen.portfolio.online.Factory;
import name.abuchen.portfolio.online.QuoteFeed;
import ppcli.output.Numbers;
import ppcli.portfolio.Labels;

/**
 * Calls PP's own quote feeds for securities, the way PP's "Update quotes" does, without storing anything
 * ({@code pp quotes --test-feeds}, {@code pp check --feeds}). Calls are sequential with a pause in between, to be
 * friendly to rate limits.
 *
 * <p>Outside OSGi, PP's logging may throw from inside feed calls ("Logging bundle must not be null"), so every feed
 * call catches {@link Throwable} and reports it as a feed error.
 */
public final class QuoteFeedProbe {
  private static final int MAX_ERROR_LENGTH = 200;

  private final Duration pause;

  /**
   * Outcome for one security.
   *
   * @param security security name
   * @param isin ISIN
   * @param ticker ticker symbol
   * @param feed historical feed id
   * @param ok true when historical quotes came back without errors
   * @param count number of historical quotes returned (null when the call failed)
   * @param firstDate first returned date
   * @param firstQuote first returned quote
   * @param lastDate last returned date
   * @param lastQuote last returned quote
   * @param latestDate date of the latest quote
   * @param latestQuote latest quote
   * @param errors errors reported by the feed or thrown by it
   */
  public record Result(String security, String isin, String ticker, String feed, boolean ok, Integer count,
      LocalDate firstDate, BigDecimal firstQuote, LocalDate lastDate, BigDecimal lastQuote, LocalDate latestDate,
      BigDecimal latestQuote, List<String> errors) {}

  /** Historical quotes returned by a feed; {@code quotes} is null when the call failed. */
  private record History(List<? extends SecurityPrice> quotes) {
    Integer count() {
      return quotes == null ? null : quotes.size();
    }

    Optional<SecurityPrice> first() {
      return quotes == null || quotes.isEmpty() ? Optional.empty() : Optional.of(quotes.getFirst());
    }

    Optional<SecurityPrice> last() {
      return quotes == null || quotes.isEmpty() ? Optional.empty() : Optional.of(quotes.getLast());
    }
  }

  /** A probe pausing {@code pause} between two online calls. */
  public QuoteFeedProbe(final Duration pause) {
    this.pause = pause;
  }

  /** Probes each security in order and hands each result to {@code onResult} as soon as it is known. */
  public List<Result> probeAll(final List<Security> securities, final Consumer<Result> onResult) {
    final var results = new ArrayList<Result>();
    for (final var security : securities) {
      if (!results.isEmpty()) {
        sleep();
      }
      final var result = probe(security);
      onResult.accept(result);
      results.add(result);
    }
    return results;
  }

  /** Fetches historical and latest quotes of one security. */
  public Result probe(final Security security) {
    final var errors = new ArrayList<String>();
    final var feed = Optional.ofNullable(Factory.getQuoteFeedProvider(security.getFeed()));
    if (feed.isEmpty()) {
      errors.add("unknown feed " + security.getFeed());
    }
    final var history = feed.map(f -> history(f, security, errors)).orElse(new History(null));
    final var latest = feed.flatMap(f -> latest(security, errors));
    final var first = history.first();
    final var last = history.last();
    return new Result(Labels.security(security), security.getIsin(), security.getTickerSymbol(), security.getFeed(),
        history.count() != null && history.count() > 0 && errors.isEmpty(), history.count(),
        first.map(SecurityPrice::getDate).orElse(null), first.map(p -> Numbers.quote(p.getValue())).orElse(null),
        last.map(SecurityPrice::getDate).orElse(null), last.map(p -> Numbers.quote(p.getValue())).orElse(null),
        latest.map(SecurityPrice::getDate).orElse(null), latest.map(p -> Numbers.quote(p.getValue())).orElse(null),
        List.copyOf(errors));
  }

  private static History history(final QuoteFeed feed, final Security security, final List<String> errors) {
    try {
      final var data = feed.getHistoricalQuotes(security, false);
      data.getErrors().forEach(e -> errors.add(message(e)));
      return new History(data.getPrices());
    } catch (final Throwable t) {
      errors.add(message(t));
      return new History(null);
    }
  }

  private Optional<LatestSecurityPrice> latest(final Security security, final List<String> errors) {
    final var feedId = security.getLatestFeed() != null ? security.getLatestFeed() : security.getFeed();
    final var feed = Factory.getQuoteFeedProvider(feedId);
    if (feed == null) {
      return Optional.empty();
    }
    try {
      sleep();
      return feed.getLatestQuote(security);
    } catch (final Throwable t) {
      errors.add("latest: " + message(t));
      return Optional.empty();
    }
  }

  private static String message(final Throwable t) {
    final var text = t.getClass().getSimpleName() + ": " + t.getMessage();
    return text.length() > MAX_ERROR_LENGTH ? text.substring(0, MAX_ERROR_LENGTH) + "…" : text;
  }

  private void sleep() {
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
