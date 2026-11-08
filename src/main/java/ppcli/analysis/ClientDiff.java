// SPDX-License-Identifier: Apache-2.0
package ppcli.analysis;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.ConfigurationSet.Configuration;
import name.abuchen.portfolio.model.InvestmentVehicle;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.SecurityEvent;
import name.abuchen.portfolio.model.SecurityPrice;
import name.abuchen.portfolio.model.Taxonomy;
import name.abuchen.portfolio.model.Transaction;
import name.abuchen.portfolio.model.TransactionOwner;
import ppcli.output.NumberStyle;
import ppcli.output.Numbers;
import ppcli.portfolio.AccountAttributes;
import ppcli.portfolio.CrossEntries;
import ppcli.portfolio.Filters;
import ppcli.portfolio.Labels;
import ppcli.portfolio.SecurityAttributes;
import ppcli.portfolio.Taxonomies;

/**
 * Differences between two versions of a PP file, matched by UUID ({@code pp cmp}), plus the cross-entry integrity
 * of the newer version.
 */
public final class ClientDiff {
  private static final NumberStyle STYLE = NumberStyle.DEFAULT;

  private ClientDiff() {}

  /**
   * Transaction changes of one account or securities account.
   *
   * @param kind {@code DEPOSIT ACCOUNT} or {@code SECURITIES ACCOUNT}
   * @param name current name
   * @param before transaction count before
   * @param after transaction count after
   * @param added added transactions
   * @param removed removed transactions
   * @param modified changed transactions ({@code old -> new})
   */
  public record OwnerChanges(String kind, String name, int before, int after, List<String> added,
      List<String> removed, List<String> modified) {}

  /**
   * The whole diff.
   *
   * @param ownersAdded accounts/portfolios only in the newer file
   * @param ownersRemoved accounts/portfolios only in the older file
   * @param owners accounts/portfolios whose transactions changed
   * @param ownersChanged attribute changes of accounts/portfolios in both files
   *     ({@code ~ DEPOSIT ACCOUNT name: contractFee 0.5% -> 0.6%})
   * @param filters filters (PP client filters) added (+), removed (-) or changed (~: renamed, members added/removed)
   * @param classifications taxonomies added (+) or removed (-), and changed assignments of a security or deposit
   *     account ({@code ~ TAXONOMY name: vehicle: before -> after})
   * @param securitiesBefore security count before
   * @param securitiesAfter security count after
   * @param securitiesAdded new securities
   * @param securitiesRemoved removed securities
   * @param securitiesChanged attribute changes (name, ISIN, ticker, WKN, feed, retired, stock splits)
   * @param quoteChanges per security: quote rows added (+), changed (~), removed (-)
   * @param mismatches broken cross-entries in the newer file
   */
  public record Result(List<String> ownersAdded, List<String> ownersRemoved, List<OwnerChanges> owners,
      List<String> ownersChanged, List<String> filters, List<String> classifications, int securitiesBefore,
      int securitiesAfter, List<String> securitiesAdded, List<String> securitiesRemoved,
      List<String> securitiesChanged, List<String> quoteChanges, List<CrossEntries.Mismatch> mismatches) {

    /** Prints the diff; {@code brief} omits the per-transaction lines. */
    public void print(final PrintStream out, final boolean brief) {
      ownersAdded.forEach(o -> out.println("+ " + o));
      ownersRemoved.forEach(o -> out.println("- " + o));
      for (final var o : owners) {
        out.printf("%-18s %s: %d -> %d  (+%d -%d ~%d)\n", o.kind(), o.name(), o.before(), o.after(),
            o.added().size(), o.removed().size(), o.modified().size());
        if (!brief) {
          o.added().forEach(t -> out.println("    + " + t));
          o.removed().forEach(t -> out.println("    - " + t));
          o.modified().forEach(t -> out.println("    ~ " + t));
        }
      }
      ownersChanged.forEach(out::println);
      filters.forEach(out::println);
      classifications.forEach(out::println);
      out.println("securities " + securitiesBefore + " -> " + securitiesAfter);
      securitiesAdded.forEach(s -> out.println("    + " + s));
      securitiesRemoved.forEach(s -> out.println("    - " + s));
      securitiesChanged.forEach(s -> out.println("    ~ " + s));
      if (!quoteChanges.isEmpty()) {
        out.println("quote rows:");
        quoteChanges.forEach(s -> out.println("    " + s));
      }
      out.println("cross-entry mismatches in after-file: " + mismatches.size());
      mismatches.forEach(m -> out.println("    ! " + m.describe()));
    }
  }

  /** Compares {@code before} with {@code after}. */
  public static Result compare(final Client before, final Client after) {
    final var ownersBefore = owners(before);
    final var ownersAfter = owners(after);
    final var ownersRemoved = ownersBefore.entrySet().stream()
        .filter(e -> !ownersAfter.containsKey(e.getKey()))
        .map(e -> Labels.ownerKind(e.getValue()) + " " + Labels.owner(e.getValue()))
        .toList();
    final var ownersAdded = new ArrayList<String>();
    final var owners = new ArrayList<OwnerChanges>();
    for (final var e : ownersAfter.entrySet()) {
      final var owner = e.getValue();
      final var old = ownersBefore.get(e.getKey());
      if (old == null) {
        ownersAdded.add(Labels.ownerKind(owner) + " " + Labels.owner(owner));
      }
      final var was = old == null ? Map.<String, Transaction>of() : byUuid(old);
      final var now = byUuid(owner);
      final var added = now.values().stream().filter(t -> !was.containsKey(t.getUUID())).map(ClientDiff::line).toList();
      final var removed = was.values().stream().filter(t -> !now.containsKey(t.getUUID())).map(ClientDiff::line)
          .toList();
      final var modified = now.values().stream()
          .filter(t -> was.containsKey(t.getUUID()) && !same(was.get(t.getUUID()), t))
          .map(t -> line(was.get(t.getUUID())) + "\n      -> " + line(t))
          .toList();
      if (!added.isEmpty() || !removed.isEmpty() || !modified.isEmpty()) {
        owners.add(new OwnerChanges(Labels.ownerKind(owner), Labels.owner(owner), was.size(), now.size(), added,
            removed, modified));
      }
    }

    final var securitiesBefore = byUuid(before.getSecurities(), Security::getUUID);
    final var securitiesAfter = byUuid(after.getSecurities(), Security::getUUID);
    final var securitiesAdded = new ArrayList<String>();
    final var securitiesChanged = new ArrayList<String>();
    final var quoteChanges = new ArrayList<String>();
    for (final var s : securitiesAfter.values()) {
      final var old = securitiesBefore.get(s.getUUID());
      if (old == null) {
        securitiesAdded.add(securityLine(s));
        continue;
      }
      final var changes = attributeChanges(before, old, after, s);
      if (!changes.isEmpty()) {
        securitiesChanged.add(Labels.security(s) + ": " + String.join(", ", changes));
      }
      quoteChange(old, s).ifPresent(quoteChanges::add);
    }
    final var securitiesRemoved = securitiesBefore.values().stream()
        .filter(s -> !securitiesAfter.containsKey(s.getUUID()))
        .map(ClientDiff::securityLine)
        .toList();

    return new Result(List.copyOf(ownersAdded), ownersRemoved, List.copyOf(owners),
        ownerAttributeChanges(before, ownersBefore, after, ownersAfter), filterChanges(before, after),
        classificationChanges(before, after), securitiesBefore.size(),
        securitiesAfter.size(), List.copyOf(securitiesAdded), securitiesRemoved, List.copyOf(securitiesChanged),
        List.copyOf(quoteChanges), CrossEntries.mismatches(after));
  }

  /** Attribute changes (contract fee...) of the accounts and portfolios present in both files. */
  private static List<String> ownerAttributeChanges(final Client before, final Map<String, TransactionOwner<?>> was,
      final Client after, final Map<String, TransactionOwner<?>> now) {
    final var lines = new ArrayList<String>();
    now.forEach((uuid, owner) -> {
      final var old = was.get(uuid);
      if (old == null) {
        return;
      }
      final var a = AccountAttributes.of(before, old);
      final var b = AccountAttributes.of(after, owner);
      final var keys = new LinkedHashSet<>(b.keySet());
      keys.addAll(a.keySet());
      final var changes = new ArrayList<String>();
      keys.forEach(key -> attribute(changes, key, a.get(key), b.get(key)));
      if (!changes.isEmpty()) {
        lines.add("~ " + Labels.ownerKind(owner) + " " + Labels.owner(owner).strip() + ": "
            + String.join(", ", changes));
      }
    });
    return List.copyOf(lines);
  }

  /** Filters matched by UUID: {@code + FILTER name: members}, {@code - FILTER name}, {@code ~ FILTER name: changes}. */
  private static List<String> filterChanges(final Client before, final Client after) {
    final var was = byUuid(Filters.all(before), Configuration::getUUID);
    final var now = byUuid(Filters.all(after), Configuration::getUUID);
    final var lines = new ArrayList<String>();
    for (final var g : now.values()) {
      final var old = was.get(g.getUUID());
      if (old == null) {
        lines.add("+ FILTER " + filterName(g) + ": " + String.join(", ",
            Filters.memberUuids(g).stream().map(uuid -> Filters.memberName(after, uuid)).toList()));
        continue;
      }
      final var changes = new ArrayList<String>();
      attribute(changes, "name", filterName(old), filterName(g));
      final var oldMembers = Filters.memberUuids(old);
      final var newMembers = Filters.memberUuids(g);
      newMembers.stream().filter(uuid -> !oldMembers.contains(uuid))
          .forEach(uuid -> changes.add("+ " + Filters.memberName(after, uuid)));
      oldMembers.stream().filter(uuid -> !newMembers.contains(uuid))
          .forEach(uuid -> changes.add("- " + Filters.memberName(before, uuid)));
      if (!changes.isEmpty()) {
        lines.add("~ FILTER " + filterName(g) + ": " + String.join(", ", changes));
      }
    }
    was.values().stream()
        .filter(g -> !now.containsKey(g.getUUID()))
        .forEach(g -> lines.add("- FILTER " + filterName(g)));
    return List.copyOf(lines);
  }

  /** Taxonomies matched by id; assignments compared per security or deposit account (by UUID). */
  private static List<String> classificationChanges(final Client before, final Client after) {
    final var was = byUuid(before.getTaxonomies(), Taxonomy::getId);
    final var now = byUuid(after.getTaxonomies(), Taxonomy::getId);
    final var lines = new ArrayList<String>();
    for (final var t : now.values()) {
      final var old = was.get(t.getId());
      if (old == null) {
        lines.add("+ TAXONOMY " + taxonomyName(t));
        continue;
      }
      final var oldAssignments = assignments(old);
      final var newAssignments = assignments(t);
      final var vehicles = new LinkedHashMap<String, String>();
      newAssignments.keySet().forEach(v -> vehicles.put(v.getUUID(), v.getName().strip()));
      oldAssignments.keySet().forEach(v -> vehicles.putIfAbsent(v.getUUID(), v.getName().strip()));
      vehicles.forEach((uuid, name) -> {
        final var a = describe(oldAssignments, uuid);
        final var b = describe(newAssignments, uuid);
        if (!a.equals(b)) {
          lines.add("~ TAXONOMY " + taxonomyName(t) + ": " + name + ": " + a + " -> " + b);
        }
      });
    }
    was.values().stream()
        .filter(t -> !now.containsKey(t.getId()))
        .forEach(t -> lines.add("- TAXONOMY " + taxonomyName(t)));
    return List.copyOf(lines);
  }

  private static Map<InvestmentVehicle, List<Taxonomies.Assigned>> assignments(final Taxonomy taxonomy) {
    final var byVehicle = new LinkedHashMap<InvestmentVehicle, List<Taxonomies.Assigned>>();
    Taxonomies.categories(taxonomy).forEach(c -> c.getAssignments().forEach(a -> byVehicle
        .computeIfAbsent(a.getInvestmentVehicle(), v -> new ArrayList<>()).add(new Taxonomies.Assigned(c, a))));
    return byVehicle;
  }

  private static String describe(final Map<InvestmentVehicle, List<Taxonomies.Assigned>> assignments,
      final String uuid) {
    return Taxonomies.describe(assignments.entrySet().stream().filter(e -> uuid.equals(e.getKey().getUUID()))
        .flatMap(e -> e.getValue().stream()).toList());
  }

  private static String taxonomyName(final Taxonomy taxonomy) {
    return Labels.orEmpty(taxonomy.getName()).strip();
  }

  private static String filterName(final Configuration filter) {
    return Labels.orEmpty(filter.getName()).strip();
  }

  private static Map<String, TransactionOwner<?>> owners(final Client client) {
    final var owners = new LinkedHashMap<String, TransactionOwner<?>>();
    client.getAccounts().forEach(a -> owners.put(a.getUUID(), a));
    client.getPortfolios().forEach(p -> owners.put(p.getUUID(), p));
    return owners;
  }

  private static Map<String, Transaction> byUuid(final TransactionOwner<?> owner) {
    return byUuid(owner.getTransactions(), Transaction::getUUID);
  }

  private static <T> Map<String, T> byUuid(final List<? extends T> items, final Function<T, String> uuid) {
    return items.stream().collect(Collectors.toMap(uuid, Function.identity(), (a, b) -> a, LinkedHashMap::new));
  }

  private static boolean same(final Transaction a, final Transaction b) {
    return a.getDateTime().equals(b.getDateTime())
        && a.getAmount() == b.getAmount()
        && a.getShares() == b.getShares()
        && Objects.equals(uuidOf(a.getSecurity()), uuidOf(b.getSecurity()))
        && Labels.orEmpty(a.getNote()).equals(Labels.orEmpty(b.getNote()))
        && Labels.type(a).equals(Labels.type(b));
  }

  private static String uuidOf(final Security s) {
    return s == null ? null : s.getUUID();
  }

  private static List<String> attributeChanges(final Client before, final Security old, final Client after,
      final Security now) {
    final var changes = new ArrayList<String>();
    attribute(changes, "name", Labels.security(old), Labels.security(now));
    attribute(changes, "isin", old.getIsin(), now.getIsin());
    attribute(changes, "ticker", old.getTickerSymbol(), now.getTickerSymbol());
    attribute(changes, "wkn", old.getWkn(), now.getWkn());
    attribute(changes, "feed", old.getFeed(), now.getFeed());
    attribute(changes, "retired", Boolean.toString(old.isRetired()), Boolean.toString(now.isRetired()));
    attribute(changes, "splits", splits(old), splits(now));
    final var was = SecurityAttributes.of(before, old);
    final var is = SecurityAttributes.of(after, now);
    final var keys = new LinkedHashSet<>(is.keySet());
    keys.addAll(was.keySet());
    keys.forEach(key -> attribute(changes, key, attributeText(before, was, key), attributeText(after, is, key)));
    return changes;
  }

  private static String attributeText(final Client client, final Map<String, Object> attributes, final String key) {
    return attributes.containsKey(key)
        ? SecurityAttributes.format(Map.of(key, attributes.get(key)), client).substring(key.length() + 1) : null;
  }

  /** Stock split events as {@code date new:old}, or null when there are none. */
  private static String splits(final Security s) {
    final var splits = s.getEvents().stream()
        .filter(e -> e.getType() == SecurityEvent.Type.STOCK_SPLIT)
        .map(e -> e.getDate() + " " + e.getDetails())
        .collect(Collectors.joining(" "));
    return splits.isEmpty() ? null : splits;
  }

  private static void attribute(final List<String> changes, final String key, final String a, final String b) {
    if (!Objects.equals(a, b)) {
      changes.add(key + " " + Labels.orEmpty(a) + " -> " + Labels.orEmpty(b));
    }
  }

  private static Optional<String> quoteChange(final Security old, final Security now) {
    final var was = old.getPrices().stream()
        .collect(Collectors.toMap(SecurityPrice::getDate, SecurityPrice::getValue, (a, b) -> b));
    final var added = now.getPrices().stream().filter(p -> !was.containsKey(p.getDate())).count();
    final var changed = now.getPrices().stream()
        .filter(p -> was.containsKey(p.getDate()) && was.get(p.getDate()) != p.getValue())
        .count();
    final var removed = was.size() - (now.getPrices().size() - added);
    if (added + changed + removed == 0) {
      return Optional.empty();
    }
    return Optional.of(Labels.security(now) + ": +" + added + (changed > 0 ? " ~" + changed : "")
        + (removed > 0 ? " -" + removed : ""));
  }

  private static String line(final Transaction t) {
    final var parts = new ArrayList<String>();
    parts.add(t.getDateTime().toLocalDate().toString());
    parts.add(Labels.type(t));
    if (t.getSecurity() != null) {
      parts.add(Labels.security(t.getSecurity()));
    }
    if (t.getShares() != 0) {
      parts.add("sh=" + STYLE.shares(Numbers.shares(t.getShares())));
    }
    parts.add("amt=" + STYLE.money(Numbers.amount(t.getAmount())));
    if (t.getNote() != null && !t.getNote().isBlank()) {
      parts.add("\"" + t.getNote() + "\"");
    }
    parts.add("[" + t.getUUID() + "]");
    return String.join(" ", parts);
  }

  private static String securityLine(final Security s) {
    return Labels.security(s) + " (" + Labels.orEmpty(s.getIsin())
        + (s.getTickerSymbol() == null ? "" : ", " + s.getTickerSymbol()) + ", feed " + s.getFeed() + ")";
  }
}
