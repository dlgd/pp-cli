// SPDX-License-Identifier: Apache-2.0
package ppcli.analysis;

import java.io.PrintStream;
import java.math.BigDecimal;
import java.util.List;
import name.abuchen.portfolio.model.Classification;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.ConfigurationSet.Configuration;
import ppcli.output.TextTable;
import ppcli.portfolio.Filters;
import ppcli.portfolio.Labels;
import ppcli.portfolio.Taxonomies;

/** PP's filters of accounts (custom client filters) with their members ({@code pp filters}). */
public final class FilterList {
  /** Kind of a member whose UUID matches no deposit or securities account. */
  public static final String MISSING = "MISSING";

  private FilterList() {}

  /**
   * One member of a filter.
   *
   * @param kind {@code DEPOSIT ACCOUNT}, {@code SECURITIES ACCOUNT}, or {@link #MISSING} when the UUID no longer exists
   * @param name trimmed name, or the UUID of a missing member
   * @param uuid PP's UUID of the account
   * @param weight weight as a fraction (0.5 = 50%), null when 100% (or unreadable)
   */
  public record Member(String kind, String name, String uuid, BigDecimal weight) {}

  /**
   * One filter.
   *
   * @param name trimmed name, as {@code pp report} and {@code --liquidity} take it
   * @param uuid PP's UUID of the filter
   * @param members members in stored order
   */
  public record Filter(String name, String uuid, List<Member> members) {}

  /** All filters in menu order. */
  public static List<Filter> list(final Client client) {
    return Filters.all(client).stream().map(g -> filter(client, g)).toList();
  }

  private static Filter filter(final Client client, final Configuration filter) {
    return new Filter(Labels.orEmpty(filter.getName()).strip(), filter.getUUID(),
        Filters.entries(filter).stream().map(e -> member(client, e)).toList());
  }

  private static Member member(final Client client, final String entry) {
    final var uuid = Filters.uuid(entry);
    final var owner = Filters.owner(client, uuid);
    final var weight = Filters.weight(entry)
        .filter(w -> w != Classification.ONE_HUNDRED_PERCENT)
        .map(w -> BigDecimal.valueOf(w, 4).stripTrailingZeros())
        .orElse(null);
    return new Member(owner.map(Labels::ownerKind).orElse(MISSING), Filters.memberName(client, uuid), uuid, weight);
  }

  /** Prints each filter's name, then one indented line per member: kind, name and weight when not 100%. */
  public static void print(final List<Filter> filters, final PrintStream out) {
    if (filters.isEmpty()) {
      out.println("no filters");
      return;
    }
    for (final var g : filters) {
      out.println(g.name() + "  (" + g.members().size() + " member" + (g.members().size() == 1 ? "" : "s") + ")");
      final var table = TextTable.indented("  ").left("kind").left("member").right("weight");
      g.members().forEach(m -> table.row(m.kind(), m.name(),
          m.weight() == null ? "" : Taxonomies.percent(m.weight().movePointRight(4).intValue())));
      table.print(out, false);
    }
  }
}
