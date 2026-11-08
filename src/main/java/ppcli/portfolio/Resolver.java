// SPDX-License-Identifier: Apache-2.0
package ppcli.portfolio;

import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.ConfigurationSet.Configuration;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.Taxonomy;
import name.abuchen.portfolio.model.TransactionOwner;
import name.abuchen.portfolio.model.TransactionPair;
import ppcli.cli.CliException;

/** Exact lookups for changes: exactly one match, otherwise abort and list the candidates. */
public final class Resolver {
  private static final int MAX_CANDIDATES = 10;

  private Resolver() {}

  /** The deposit account with this exact (trimmed) name. */
  public static Account account(final Client client, final String name) {
    return one("deposit account", client.getAccounts(), Account::getName, name);
  }

  /** The securities account with this exact (trimmed) name. */
  public static Portfolio portfolio(final Client client, final String name) {
    return one("securities account", client.getPortfolios(), Portfolio::getName, name);
  }

  /** The deposit account or securities account with this exact (trimmed) name. */
  public static TransactionOwner<?> owner(final Client client, final String name) {
    final var all = Stream.<TransactionOwner<?>>concat(client.getAccounts().stream(), client.getPortfolios().stream())
        .toList();
    return one("deposit account or securities account", all, Labels::owner, name);
  }

  /** The filter (PP's Filter menu) with this exact (trimmed) name. */
  public static Configuration filter(final Client client, final String name) {
    return one("filter", Filters.all(client), Configuration::getName, name);
  }

  /** By ISIN if given, else by ticker, else by exact trimmed name. */
  public static Security security(final Client client, final String isin, final String ticker, final String name) {
    final var i = Labels.orEmpty(isin).strip();
    final var t = Labels.orEmpty(ticker).strip();
    final var n = Labels.orEmpty(name).strip();
    if (!i.isEmpty()) {
      return one("security with ISIN", client.getSecurities(), Security::getIsin, i);
    }
    if (!t.isEmpty()) {
      return one("security with ticker", client.getSecurities(), Security::getTickerSymbol, t);
    }
    if (!n.isEmpty()) {
      return one("security", client.getSecurities(), Security::getName, n);
    }
    throw CliException.abort("no security given (need ISIN, Ticker or Security)");
  }

  /**
   * The taxonomy with this id or exact (trimmed, case-insensitive) name. When several taxonomies share the name, only
   * those with at least one assignment are candidates.
   */
  public static Taxonomy taxonomy(final Client client, final String nameOrId) {
    final var wanted = Labels.orEmpty(nameOrId).strip();
    final var all = client.getTaxonomies();
    final var byId = all.stream().filter(t -> wanted.equals(t.getId())).toList();
    if (byId.size() == 1) {
      return byId.getFirst();
    }
    final var byName = all.stream().filter(t -> wanted.equalsIgnoreCase(Labels.orEmpty(t.getName()).strip())).toList();
    final var used = byName.size() > 1
        ? byName.stream().filter(t -> t.getRoot() != null && t.getRoot().getTreeElements().stream()
            .anyMatch(c -> !c.getAssignments().isEmpty())).toList()
        : byName;
    if (used.size() == 1) {
      return used.getFirst();
    }
    final var listed = (byName.isEmpty() ? all : byName).stream()
        .map(t -> "'" + t.getName() + "' (id " + t.getId() + ")")
        .collect(Collectors.joining(", "));
    throw CliException.abort(byName.isEmpty()
        ? "no taxonomy '" + wanted + "'; taxonomies: " + listed
        : "taxonomy '" + wanted + "' is ambiguous (" + used.size() + " with assignments), give its id: " + listed);
  }

  /** The transaction with this UUID (as printed by {@code pp transactions}), on either side of a cross-entry. */
  public static TransactionPair<?> transaction(final Client client, final String uuid) {
    final var wanted = Labels.orEmpty(uuid).strip();
    if (wanted.isEmpty()) {
      throw CliException.abort("Target must be a transaction UUID (see pp transactions)");
    }
    final var hits = CrossEntries.everySide(client).stream()
        .filter(p -> wanted.equals(p.getTransaction().getUUID()))
        .toList();
    return switch (hits.size()) {
      case 0 -> throw CliException.abort("no transaction with UUID " + wanted);
      case 1 -> hits.getFirst();
      default -> throw CliException.abort("transaction UUID " + wanted + " is not unique");
    };
  }

  private static <T> T one(final String what, final List<T> all, final Function<T, String> key, final String wanted) {
    final var w = wanted.strip();
    final var hits = all.stream().filter(x -> w.equals(Labels.orEmpty(key.apply(x)).strip())).toList();
    if (hits.size() == 1) {
      return hits.getFirst();
    }
    if (hits.size() > 1) {
      throw CliException.abort(what + " '" + w + "' is ambiguous (" + hits.size() + " matches): " + quoted(hits, key));
    }
    final var lower = w.toLowerCase(Locale.ROOT);
    final var near = all.stream()
        .filter(x -> {
          final var k = Labels.orEmpty(key.apply(x)).strip().toLowerCase(Locale.ROOT);
          return !k.isEmpty() && (k.contains(lower) || lower.contains(k));
        })
        .limit(MAX_CANDIDATES)
        .toList();
    throw CliException.abort("no " + what + " '" + w + "'" + (near.isEmpty() ? "" : "; candidates: " + quoted(near,
        key)));
  }

  private static <T> String quoted(final List<T> items, final Function<T, String> key) {
    return items.stream().map(x -> "'" + Labels.orEmpty(key.apply(x)).strip() + "'").collect(Collectors.joining(", "));
  }
}
