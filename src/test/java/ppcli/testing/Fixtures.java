// SPDX-License-Identifier: Apache-2.0
package ppcli.testing;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.ClientFactory;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.SecurityPrice;

/** A small synthetic PP client (no personal data) and file helpers for tests. */
public final class Fixtures {
  /** ISIN of "Alpha Fund". */
  public static final String ALPHA_ISIN = "XX0000000001";

  private Fixtures() {}

  /**
   * EUR client with deposit accounts {@code Cash A} and {@code Cash B}, securities accounts {@code Depot} and
   * {@code Depot 2} (both referencing Cash A), securities {@code Alpha Fund  } (trailing blanks, ISIN, MANUAL feed,
   * quote 50 on 2025-01-02), {@code Beta} (ticker BETA, quote 10) and two securities both named {@code Twin}.
   */
  public static Client client() {
    final var client = new Client();
    client.setBaseCurrency("EUR");
    final var cashA = account("Cash A");
    final var cashB = account("Cash B");
    client.addAccount(cashA);
    client.addAccount(cashB);
    final var depot = new Portfolio("Depot");
    depot.setReferenceAccount(cashA);
    final var depot2 = new Portfolio("Depot 2");
    depot2.setReferenceAccount(cashA);
    client.addPortfolio(depot);
    client.addPortfolio(depot2);

    final var alpha = new Security("Alpha Fund  ", "EUR");
    alpha.setIsin(ALPHA_ISIN);
    alpha.setFeed("MANUAL");
    alpha.addPrice(new SecurityPrice(LocalDate.of(2025, 1, 2), 50_00000000L));
    final var beta = new Security("Beta", "EUR");
    beta.setTickerSymbol("BETA");
    beta.addPrice(new SecurityPrice(LocalDate.of(2025, 1, 2), 10_00000000L));
    client.addSecurity(alpha);
    client.addSecurity(beta);
    client.addSecurity(new Security("Twin", "EUR"));
    client.addSecurity(new Security("Twin ", "EUR"));
    return client;
  }

  /** Saves {@link #client()} as {@code base.xml} in {@code dir}. */
  public static Path baseFile(final Path dir) throws IOException {
    final var file = dir.resolve("base.xml");
    ClientFactory.save(client(), file.toFile());
    return file;
  }

  /** Writes a UTF-8 text file. */
  public static Path write(final Path dir, final String name, final String content) throws IOException {
    return Files.writeString(dir.resolve(name), content, StandardCharsets.UTF_8);
  }

  private static Account account(final String name) {
    final var account = new Account(name);
    account.setCurrencyCode("EUR");
    return account;
  }
}
