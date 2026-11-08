// SPDX-License-Identifier: Apache-2.0
package ppcli.portfolio;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import name.abuchen.portfolio.model.Classification;
import name.abuchen.portfolio.model.InvestmentVehicle;
import name.abuchen.portfolio.model.Taxonomy;
import ppcli.cli.CliException;

/**
 * Categories (PP's classifications) of a taxonomy and the assignments of securities and deposit accounts to them.
 * A category is named by its id, its exact name, or its path from the top level ({@code Bonds > Government}).
 */
public final class Taxonomies {
  /** Separator of the levels of a category path. */
  public static final String PATH_SEPARATOR = " > ";

  private Taxonomies() {}

  /**
   * One assignment of a vehicle.
   *
   * @param category the category
   * @param assignment the assignment, whose weight is in hundredths of a percent ({@code 10000} = 100%)
   */
  public record Assigned(Classification category, Classification.Assignment assignment) {}

  /** The categories of the taxonomy, without its root, depth first. */
  public static List<Classification> categories(final Taxonomy taxonomy) {
    return taxonomy.getRoot() == null ? List.of()
        : taxonomy.getRoot().getTreeElements().stream().filter(c -> c != taxonomy.getRoot()).toList();
  }

  /** Names from the top level down to {@code category}, joined by {@link #PATH_SEPARATOR}. */
  public static String path(final Classification category) {
    final var names = new ArrayList<String>();
    for (var c = category; c != null && c.getParent() != null; c = c.getParent()) {
      names.addFirst(Labels.orEmpty(c.getName()).strip());
    }
    return String.join(PATH_SEPARATOR, names);
  }

  /**
   * The category with this id, else exact name (trimmed, case-insensitive), else path.
   *
   * @throws CliException (abort) listing the candidates when nothing or several categories match
   */
  public static Classification category(final Taxonomy taxonomy, final String text) {
    final var wanted = text.strip();
    final var all = categories(taxonomy);
    final var byId = all.stream().filter(c -> wanted.equals(c.getId())).toList();
    if (byId.size() == 1) {
      return byId.getFirst();
    }
    final var byName = all.stream().filter(c -> wanted.equalsIgnoreCase(Labels.orEmpty(c.getName()).strip())).toList();
    if (byName.size() == 1) {
      return byName.getFirst();
    }
    final var lower = normalizedPath(wanted);
    final var byPath = all.stream().filter(c -> lower.equals(normalizedPath(path(c)))).toList();
    if (byPath.size() == 1) {
      return byPath.getFirst();
    }
    final var listed = (byName.isEmpty() ? all : byName).stream().map(c -> "'" + path(c) + "'")
        .collect(Collectors.joining(", "));
    throw CliException.abort(byName.isEmpty()
        ? "no category '" + wanted + "' in taxonomy '" + taxonomy.getName() + "'; categories: " + listed
        : "category '" + wanted + "' is ambiguous, give its path: " + listed);
  }

  private static String normalizedPath(final String path) {
    return String.join(">", java.util.Arrays.stream(path.split(">")).map(s -> s.strip().toLowerCase(Locale.ROOT))
        .toList());
  }

  /** The vehicle's assignments in the taxonomy, depth first. */
  public static List<Assigned> assignments(final Taxonomy taxonomy, final InvestmentVehicle vehicle) {
    final var found = new ArrayList<Assigned>();
    categories(taxonomy).forEach(c -> c.getAssignments().stream()
        .filter(a -> a.getInvestmentVehicle() == vehicle)
        .forEach(a -> found.add(new Assigned(c, a))));
    return found;
  }

  /** {@code Equity 60%, Bonds > Government 40%}, or {@code (without classification)}. */
  public static String describe(final List<Assigned> assignments) {
    return assignments.isEmpty() ? "(without classification)" : assignments.stream()
        .map(a -> path(a.category()) + " " + percent(a.assignment().getWeight()))
        .collect(Collectors.joining(", "));
  }

  /** A weight in hundredths of a percent as {@code 60%} or {@code 33.33%}. */
  public static String percent(final int weight) {
    return BigDecimal.valueOf(weight, 2).stripTrailingZeros().toPlainString() + "%";
  }
}
