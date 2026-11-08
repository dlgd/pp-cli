// SPDX-License-Identifier: Apache-2.0
package ppcli.portfolio;

import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.TransactionOwner;
import ppcli.cli.CliException;

/** The {@code <filter|group>} argument: which accounts and securities accounts a command looks at. */
public final class Selection {
  private Selection() {}

  /**
   * The members of the group named exactly {@code text} (a PP custom filter; the name may contain commas), else the
   * accounts and securities accounts whose name matches the substring filter.
   *
   * @throws CliException (abort) when the group name is ambiguous
   */
  public static Predicate<TransactionOwner<?>> owners(final Client client, final String text) {
    final var groups = Groups.named(client, text);
    if (groups.size() > 1) {
      throw CliException.abort("group name '" + text.strip() + "' is ambiguous (" + groups.size() + " groups)");
    }
    if (groups.size() == 1) {
      final var members = Set.copyOf(Groups.members(client, groups.getFirst()));
      return members::contains;
    }
    final var filter = NameFilter.parse(text);
    return o -> filter.test(Labels.owner(o));
  }

  /** Like {@link #owners}, but a null or blank {@code text} selects every account and securities account. */
  public static Predicate<TransactionOwner<?>> ownersOrAll(final Client client, final String text) {
    return text == null || text.isBlank() ? o -> true : owners(client, text);
  }

  /** Whether the selection contains at least one account or securities account of {@code client}. */
  public static boolean matchesAny(final Client client, final Predicate<TransactionOwner<?>> select) {
    return Stream.<TransactionOwner<?>>concat(client.getAccounts().stream(), client.getPortfolios().stream())
        .anyMatch(select);
  }
}
