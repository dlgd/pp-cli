// SPDX-License-Identifier: Apache-2.0
package ppcli.portfolio;

import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.TransactionOwner;
import ppcli.cli.CliException;

/**
 * Which deposit accounts and securities accounts a command looks at: those of a PP filter ({@code --filter}), those
 * whose name matches {@code --accounts}, or all of them.
 *
 * @param owners the selected deposit and securities accounts
 * @param names the same selection as a test on account names (trimmed or not)
 * @param description how the selection was given, for messages
 */
public record Selection(Predicate<TransactionOwner<?>> owners, Predicate<String> names, String description) {
  /** Every deposit account and securities account. */
  public static final Selection ALL = new Selection(o -> true, n -> true, "all accounts");

  /**
   * The selection given by {@code --accounts} or {@code --filter} (at most one of them; both null selects all).
   *
   * @param accounts comma-separated, case-insensitive substrings of account names, or null
   * @param filter the exact (trimmed) name of a PP filter, or null
   * @throws CliException (usage) when both are given, (abort) when the filter does not exist or is ambiguous
   */
  public static Selection of(final Client client, final String accounts, final String filter) {
    if (accounts != null && filter != null) {
      throw CliException.usage("--accounts and --filter are exclusive");
    }
    if (filter != null) {
      final var named = Filters.named(client, filter);
      if (named.isEmpty()) {
        throw CliException.abort("no filter named '" + filter.strip() + "' (see pp filters)");
      }
      if (named.size() > 1) {
        throw CliException.abort("filter name '" + filter.strip() + "' is ambiguous (" + named.size() + " filters)");
      }
      final Set<TransactionOwner<?>> members = Set.copyOf(Filters.members(client, named.getFirst()));
      final var names = members.stream().map(o -> Labels.owner(o).strip()).collect(Collectors.toSet());
      return new Selection(members::contains, n -> n != null && names.contains(n.strip()),
          "filter '" + filter.strip() + "'");
    }
    if (accounts != null) {
      final var match = NameMatch.parse(accounts);
      return new Selection(o -> match.test(Labels.owner(o)), match, "--accounts '" + accounts + "'");
    }
    return ALL;
  }

  /**
   * This selection, after checking that it contains at least one deposit or securities account of {@code client}.
   *
   * @throws CliException (abort) when it selects nothing
   */
  public Selection requireAny(final Client client) {
    if (Stream.<TransactionOwner<?>>concat(client.getAccounts().stream(), client.getPortfolios().stream())
        .noneMatch(owners)) {
      throw CliException.abort(description + " matches no deposit account or securities account");
    }
    return this;
  }
}
