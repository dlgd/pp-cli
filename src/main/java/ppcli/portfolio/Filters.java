// SPDX-License-Identifier: Apache-2.0
package ppcli.portfolio;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.ConfigurationSet;
import name.abuchen.portfolio.model.ConfigurationSet.Configuration;
import name.abuchen.portfolio.model.ConfigurationSet.WellKnownConfigurationSets;
import name.abuchen.portfolio.model.TransactionOwner;

/**
 * PP's filters (the "Filter" menu of the app: named sets of deposit and securities accounts), stored in the client
 * settings under {@code client-filter-definitions}. Each one is a {@link Configuration} whose name is the filter name
 * and whose data lists the members as {@code uuid,uuid,...}; an entry may carry a weight ({@code uuid:weight}), which
 * is kept as is.
 */
public final class Filters {
  private Filters() {}

  /** The client's filter definitions, in menu order. */
  public static ConfigurationSet definitions(final Client client) {
    return client.getSettings().getConfigurationSet(WellKnownConfigurationSets.CLIENT_FILTER_DEFINITIONS);
  }

  /** All filters, in menu order. */
  public static List<Configuration> all(final Client client) {
    return definitions(client).getConfigurations().toList();
  }

  /** The filters whose trimmed name is exactly {@code name} (trimmed). */
  public static List<Configuration> named(final Client client, final String name) {
    final var wanted = name.strip();
    return all(client).stream().filter(g -> wanted.equals(Labels.orEmpty(g.getName()).strip())).toList();
  }

  /** The raw member entries ({@code uuid} or {@code uuid:weight}). */
  public static List<String> entries(final Configuration filter) {
    return Arrays.stream(Labels.orEmpty(filter.getData()).split(","))
        .map(String::strip)
        .filter(e -> !e.isEmpty())
        .toList();
  }

  /** The member UUID of an entry. */
  public static String uuid(final String entry) {
    final var colon = entry.indexOf(':');
    return colon < 0 ? entry : entry.substring(0, colon);
  }

  /** The member UUIDs, in stored order. */
  public static List<String> memberUuids(final Configuration filter) {
    return entries(filter).stream().map(Filters::uuid).toList();
  }

  /** The accounts and securities accounts of the filter; UUIDs of deleted ones are skipped, as PP does. */
  public static List<TransactionOwner<?>> members(final Client client, final Configuration filter) {
    return memberUuids(filter).stream().map(uuid -> owner(client, uuid)).flatMap(Optional::stream).toList();
  }

  /** The member's name, or its UUID when it no longer exists in {@code client}. */
  public static String memberName(final Client client, final String uuid) {
    return owner(client, uuid).map(o -> Labels.owner(o).strip()).orElse(uuid);
  }

  /** The weight of an entry in hundredths of a percent (10000 = 100%), if it has a readable one. */
  public static Optional<Integer> weight(final String entry) {
    final var colon = entry.indexOf(':');
    if (colon < 0) {
      return Optional.empty();
    }
    try {
      return Optional.of(Integer.parseInt(entry.substring(colon + 1).strip()));
    } catch (final NumberFormatException e) {
      return Optional.empty();
    }
  }

  /** The deposit or securities account with this UUID, if it still exists. */
  public static Optional<TransactionOwner<?>> owner(final Client client, final String uuid) {
    return Stream.<TransactionOwner<?>>concat(client.getAccounts().stream(), client.getPortfolios().stream())
        .filter(o -> uuid.equals(o.getUUID()))
        .findFirst();
  }
}
