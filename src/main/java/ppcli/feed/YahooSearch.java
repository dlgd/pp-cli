// SPDX-License-Identifier: Apache-2.0
package ppcli.feed;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.online.Factory;
import name.abuchen.portfolio.online.SecuritySearchProvider.ResultItem;
import name.abuchen.portfolio.online.impl.YahooSearchProvider;
import ppcli.cli.CliException;
import ppcli.output.NumberStyle;
import ppcli.output.Numbers;

/**
 * Ticker search on Yahoo Finance ({@code pp search}) through PP's own {@link YahooSearchProvider}: plain HTTP clients
 * are answered with HTTP 429 by Yahoo, PP's client is not.
 */
public final class YahooSearch {
  private static final int CLOSES = 5;
  private static final String YAHOO = "YAHOO";

  private YahooSearch() {}

  /**
   * One search hit.
   *
   * @param symbol Yahoo ticker symbol (e.g. {@code 0P0000WH6N.SW})
   * @param name name as known by Yahoo
   * @param exchange exchange code
   * @param type instrument type (Equity, Mutual fund, ETF…)
   * @param isin ISIN when Yahoo reports one
   * @param currency currency when known
   * @param feed PP feed id to use with this symbol
   * @param quotes number of daily quotes the feed returned (only with {@code --check}; null when not checked or the
   *     call failed)
   * @param latestOnly true when the feed returned at most one quote: Yahoo only has the latest quote for this symbol,
   *     no daily history
   * @param closes last closes as {@code yyyy-mm-dd=value} (only with {@code --check})
   */
  public record Hit(String symbol, String name, String exchange, String type, String isin, String currency,
      String feed, Integer quotes, boolean latestOnly, List<String> closes) {

    /** Whether the check returned a daily history (more than one quote). */
    public boolean hasHistory() {
      return quotes != null && quotes > 1;
    }
  }

  /**
   * What the feed returned for one symbol.
   *
   * @param quotes number of quotes, null when the call failed
   * @param closes last closes, or one {@code error: …} entry
   */
  public record Check(Integer quotes, List<String> closes) {}

  /**
   * Searches Yahoo for an ISIN, ticker or name; with {@code check} also fetches each symbol's history and ranks the
   * symbols with a daily history first (see {@link #rank}).
   */
  public static List<Hit> search(final String query, final boolean check) {
    final var hits = searchProvider(query).stream()
        .map(i -> hit(i, check ? check(i.getSymbol()) : null))
        .toList();
    return check ? rank(hits) : hits;
  }

  /** A hit from a search result and the outcome of its check (null when not checked). */
  private static Hit hit(final ResultItem item, final Check check) {
    return new Hit(item.getSymbol(), item.getName(), item.getExchange(), item.getType(), item.getIsin(),
        item.getCurrencyCode(), item.getFeedId(), check == null ? null : check.quotes(),
        check != null && check.quotes() != null && check.quotes() <= 1, check == null ? null : check.closes());
  }

  /** The hits with a daily history first, otherwise in Yahoo's order. */
  public static List<Hit> rank(final List<Hit> hits) {
    return hits.stream().sorted(Comparator.comparing((Hit h) -> !h.hasHistory())).toList();
  }

  private static List<ResultItem> searchProvider(final String query) {
    try {
      return new YahooSearchProvider().search(query);
    } catch (final IOException | RuntimeException e) {
      throw CliException.abort("Yahoo search failed: " + e.getMessage());
    }
  }

  /**
   * The number of daily quotes and the last closes of {@code symbol} from PP's Yahoo feed; a failure gives one
   * {@code error: …} entry.
   */
  public static Check check(final String symbol) {
    final var probe = new Security(symbol, null);
    probe.setTickerSymbol(symbol);
    probe.setFeed(YAHOO);
    try {
      final var data = Factory.getQuoteFeedProvider(YAHOO).getHistoricalQuotes(probe, false);
      if (!data.getErrors().isEmpty()) {
        return new Check(null, List.of("error: " + data.getErrors().getFirst().getMessage()));
      }
      final var quotes = data.getPrices();
      return new Check(quotes.size(), quotes.subList(Math.max(0, quotes.size() - CLOSES), quotes.size()).stream()
          .map(p -> p.getDate() + "=" + NumberStyle.DEFAULT.quote(Numbers.quote(p.getValue())))
          .toList());
    } catch (final Throwable t) { // PP's logging can throw outside OSGi
      return new Check(null, List.of("error: " + t.getMessage()));
    }
  }
}
