// SPDX-License-Identifier: Apache-2.0
package ppcli.portfolio;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Predicate;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.SecurityPrice;
import name.abuchen.portfolio.money.CurrencyConverter;
import name.abuchen.portfolio.money.CurrencyConverterImpl;
import name.abuchen.portfolio.money.ExchangeRateProviderFactory;
import name.abuchen.portfolio.snapshot.PortfolioSnapshot;

/** Valuation through PP's own snapshot engine, so numbers match the UI to the cent. */
public final class Valuation {
  private Valuation() {}

  /** PP's converter into the client's base currency. */
  public static CurrencyConverter converter(final Client client) {
    return new CurrencyConverterImpl(new ExchangeRateProviderFactory(client), client.getBaseCurrency());
  }

  /** Shares held per security on {@code date}, summed over the portfolios whose name passes {@code portfolios}. */
  public static Map<Security, Long> heldShares(final Client client, final CurrencyConverter converter,
      final LocalDate date, final Predicate<String> portfolios) {
    final var held = new LinkedHashMap<Security, Long>();
    client.getPortfolios().stream()
        .filter(p -> portfolios.test(p.getName()))
        .flatMap(p -> PortfolioSnapshot.create(p, converter, date).getPositions().stream())
        .filter(position -> position.getShares() != 0)
        .forEach(position -> held.merge(position.getSecurity(), position.getShares(), Long::sum));
    return held;
  }

  /** The last stored price on or before {@code date}. */
  public static Optional<SecurityPrice> priceOnOrBefore(final Security security, final LocalDate date) {
    return security.getPrices().stream()
        .takeWhile(p -> !p.getDate().isAfter(date))
        .reduce((first, second) -> second);
  }

  /**
   * The stored price exactly at {@code date}. Not {@code Security.getSecurityPrice(date)}, which returns a synthetic
   * zero price when nothing is stored.
   */
  public static Optional<SecurityPrice> storedPrice(final Security security, final LocalDate date) {
    return security.getPrices().stream().filter(p -> date.equals(p.getDate())).findFirst();
  }
}
