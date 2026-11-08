// SPDX-License-Identifier: Apache-2.0
package ppcli.analysis;

import java.io.PrintStream;
import java.math.BigDecimal;
import java.util.List;
import name.abuchen.portfolio.model.Classification;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.ConfigurationSet.Configuration;
import ppcli.output.TextTable;
import ppcli.portfolio.Groups;
import ppcli.portfolio.Labels;
import ppcli.portfolio.Taxonomies;

/** PP's groups of accounts (custom client filters) with their members ({@code pp groups}). */
public final class GroupList {
  /** Kind of a member whose UUID matches no deposit or securities account. */
  public static final String MISSING = "MISSING";

  private GroupList() {}

  /**
   * One member of a group.
   *
   * @param kind {@code ACCOUNT}, {@code PORTFOLIO}, or {@link #MISSING} when the UUID no longer exists
   * @param name trimmed name, or the UUID of a missing member
   * @param uuid PP's UUID of the account
   * @param weight weight as a fraction (0.5 = 50%), null when 100% (or unreadable)
   */
  public record Member(String kind, String name, String uuid, BigDecimal weight) {}

  /**
   * One group.
   *
   * @param name trimmed name, as {@code pp report} and {@code --liquidity} take it
   * @param uuid PP's UUID of the group
   * @param members members in stored order
   */
  public record Group(String name, String uuid, List<Member> members) {}

  /** All groups in menu order. */
  public static List<Group> list(final Client client) {
    return Groups.all(client).stream().map(g -> group(client, g)).toList();
  }

  private static Group group(final Client client, final Configuration group) {
    return new Group(Labels.orEmpty(group.getName()).strip(), group.getUUID(),
        Groups.entries(group).stream().map(e -> member(client, e)).toList());
  }

  private static Member member(final Client client, final String entry) {
    final var uuid = Groups.uuid(entry);
    final var owner = Groups.owner(client, uuid);
    final var weight = Groups.weight(entry)
        .filter(w -> w != Classification.ONE_HUNDRED_PERCENT)
        .map(w -> BigDecimal.valueOf(w, 4).stripTrailingZeros())
        .orElse(null);
    return new Member(owner.map(Labels::ownerKind).orElse(MISSING), Groups.memberName(client, uuid), uuid, weight);
  }

  /** Prints each group's name, then one indented line per member: kind, name and weight when not 100%. */
  public static void print(final List<Group> groups, final PrintStream out) {
    if (groups.isEmpty()) {
      out.println("no groups");
      return;
    }
    for (final var g : groups) {
      out.println(g.name() + "  (" + g.members().size() + " member" + (g.members().size() == 1 ? "" : "s") + ")");
      final var table = TextTable.indented("  ").left("kind").left("member").right("weight");
      g.members().forEach(m -> table.row(m.kind(), m.name(),
          m.weight() == null ? "" : Taxonomies.percent(m.weight().movePointRight(4).intValue())));
      table.print(out, false);
    }
  }
}
