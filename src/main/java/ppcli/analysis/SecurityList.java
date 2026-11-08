// SPDX-License-Identifier: Apache-2.0
package ppcli.analysis;

import java.io.PrintStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Security;
import ppcli.output.NumberStyle;
import ppcli.output.Numbers;
import ppcli.output.TextTable;
import ppcli.portfolio.Labels;
import ppcli.portfolio.SecurityAttributes;

/** Identifiers, feed and stored price range per security ({@code pp securities}). */
public final class SecurityList {
  private SecurityList() {}

  /**
   * One security.
   *
   * @param uuid PP's security UUID
   * @param name trimmed name
   * @param isin ISIN
   * @param ticker ticker symbol
   * @param wkn WKN
   * @param currency currency
   * @param feed historical quote feed id
   * @param prices number of stored prices
   * @param firstDate date of the first stored price
   * @param firstPrice first stored price
   * @param lastDate date of the last stored price
   * @param lastPrice last stored price
   * @param latestDate date of the latest quote (feed's "latest" price)
   * @param latestPrice latest quote
   * @param retired whether the security is retired
   * @param held shares held across all portfolios (only with {@code --held})
   * @param attributes attribute values by readable key (only with {@code --attributes}, see {@link SecurityAttributes})
   */
  public record Entry(String uuid, String name, String isin, String ticker, String wkn, String currency, String feed,
      int prices, LocalDate firstDate, BigDecimal firstPrice, LocalDate lastDate, BigDecimal lastPrice,
      LocalDate latestDate, BigDecimal latestPrice, boolean retired, BigDecimal held, Map<String, Object> attributes) {}

  /**
   * Securities whose name, ISIN or ticker passes {@code filter}.
   *
   * @param held shares held per security, or null to list all securities
   * @param withAttributes whether to include the security attributes
   */
  public static List<Entry> list(final Client client, final Predicate<String> filter, final Map<Security, Long> held,
      final boolean withAttributes) {
    return client.getSecurities().stream()
        .filter(s -> filter.test(s.getName()) || filter.test(s.getIsin()) || filter.test(s.getTickerSymbol()))
        .filter(s -> held == null || held.containsKey(s))
        .map(s -> entry(s, held == null ? null : held.get(s),
            withAttributes ? SecurityAttributes.of(client, s) : null))
        .toList();
  }

  private static Entry entry(final Security s, final Long held, final Map<String, Object> attributes) {
    final var prices = s.getPrices();
    final var first = prices.isEmpty() ? null : prices.getFirst();
    final var last = prices.isEmpty() ? null : prices.getLast();
    final var latest = s.getLatest();
    return new Entry(s.getUUID(), Labels.security(s), s.getIsin(), s.getTickerSymbol(), s.getWkn(),
        s.getCurrencyCode(), s.getFeed(), prices.size(),
        first == null ? null : first.getDate(), first == null ? null : Numbers.price(first.getValue()),
        last == null ? null : last.getDate(), last == null ? null : Numbers.price(last.getValue()),
        latest == null ? null : latest.getDate(), latest == null ? null : Numbers.price(latest.getValue()),
        s.isRetired(), held == null ? null : Numbers.shares(held), attributes);
  }

  /** Prints one aligned line per security plus a count; attributes last, when listed. */
  public static void print(final List<Entry> entries, final PrintStream out, final NumberStyle style,
      final boolean withHeld, final Client client) {
    final var table = TextTable.create().left("name").left("isin").left("ticker").left("wkn").left("feed")
        .right("prices").left("first").left("last").right("last price").left("latest").left("retired");
    if (withHeld) {
      table.right("held");
    }
    final var withAttributes = entries.stream().anyMatch(e -> e.attributes() != null);
    if (withAttributes) {
      table.left("attributes");
    }
    entries.forEach(e -> {
      final var cells = new ArrayList<Object>(List.of(e.name(), Labels.orEmpty(e.isin()), Labels.orEmpty(e.ticker()),
          Labels.orEmpty(e.wkn()), Labels.orEmpty(e.feed()), e.prices()));
      cells.addAll(Arrays.asList(e.firstDate(), e.lastDate(), e.lastPrice() == null ? "" : style.price(e.lastPrice()),
          e.latestDate(), e.retired() ? "retired" : ""));
      if (withHeld) {
        cells.add(e.held() == null ? "" : style.shares(e.held()));
      }
      if (withAttributes) {
        cells.add(e.attributes() == null ? "" : SecurityAttributes.format(e.attributes(), client));
      }
      table.row(cells.toArray());
    });
    table.print(out, true);
    out.println(entries.size() + " securities");
  }
}
