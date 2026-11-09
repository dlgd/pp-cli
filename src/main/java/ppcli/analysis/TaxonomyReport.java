// SPDX-License-Identifier: Apache-2.0
package ppcli.analysis;

import java.io.PrintStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.Classification;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.Taxonomy;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.snapshot.AssetPosition;
import name.abuchen.portfolio.snapshot.ClientSnapshot;
import ppcli.changes.ChangeCsv;
import ppcli.changes.ChangeType;
import ppcli.output.NumberStyle;
import ppcli.output.Numbers;
import ppcli.output.TextTable;
import ppcli.portfolio.Labels;
import ppcli.portfolio.Valuation;

/**
 * Value and weight per top-level category of a taxonomy ({@code pp alloc}), grouped by PP's own
 * {@code GroupByTaxonomy} as in the app's asset allocation view: cash accounts count under the category they are
 * assigned to and partial assignments split a line's value.
 */
public final class TaxonomyReport {
  /** Name printed for the leftover category PP creates for values without classification. */
  public static final String WITHOUT_CLASSIFICATION = "(without classification)";
  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
  private static final int WEIGHT_SCALE = 4;

  private TaxonomyReport() {}

  /**
   * One security or deposit account (or the part of it assigned to a category).
   *
   * @param kind {@code security} or {@code account}
   * @param name security or deposit account name
   * @param isin ISIN of a security (null for accounts)
   * @param assigned percentage of the line's value counted in this category (100 unless partially assigned)
   * @param value value counted in this category
   * @param weight percentage of the total
   * @param quoteDate date of the quote used for a security (null for accounts)
   */
  public record Line(String kind, String name, String isin, BigDecimal assigned, BigDecimal value, BigDecimal weight,
      LocalDate quoteDate) {}

  /**
   * One top-level category of the taxonomy.
   *
   * @param name category name ({@link #WITHOUT_CLASSIFICATION} for values not assigned to any category)
   * @param value value of the category
   * @param weight percentage of the total
   * @param lines lines in the category, largest first
   */
  public record Category(String name, BigDecimal value, BigDecimal weight, List<Line> lines) {}

  /**
   * The allocation at one date.
   *
   * @param date valuation date
   * @param taxonomy taxonomy name
   * @param taxonomyId taxonomy id (unique, unlike the name)
   * @param currency base currency of all values
   * @param total value of all selected accounts and securities accounts
   * @param categories categories in the taxonomy's order, the one without classification last; empty categories are left out
   * @param withoutClassification lines with a value not (fully) assigned to a category
   * @param quoteDates number of security lines per quote date, most recent first
   */
  public record Result(LocalDate date, String taxonomy, String taxonomyId, String currency, BigDecimal total,
      List<Category> categories,
      List<Line> withoutClassification, Map<LocalDate, Long> quoteDates) {}

  /**
   * Filters the deposit accounts and securities accounts whose name passes {@code select} by the top-level categories
   * of {@code taxonomy} at the end of {@code date}.
   */
  public static Result compute(final Client client, final Taxonomy taxonomy, final Predicate<String> select,
      final LocalDate date) {
    final var selected = new Client();
    selected.setBaseCurrency(client.getBaseCurrency());
    client.getAccounts().stream().filter(a -> select.test(a.getName())).forEach(selected::addAccount);
    client.getPortfolios().stream().filter(p -> select.test(p.getName())).forEach(selected::addPortfolio);
    final var snapshot = ClientSnapshot.create(selected, Valuation.converter(client), date);
    final var total = Numbers.amount(snapshot.getMonetaryAssets().getAmount());
    final var byVehicle = snapshot.getPositionsByVehicle();

    final var categories = snapshot.groupByTaxonomy(taxonomy).getCategories()
        .filter(c -> !c.getPositions().isEmpty())
        .map(c -> {
          final var value = Numbers.amount(c.getValuation().getAmount());
          final var lines = c.getPositions().stream()
              .map(p -> line(p, byVehicle.get(p.getInvestmentVehicle()).getValuation(), total))
              .sorted(Comparator.comparing(Line::value).reversed().thenComparing(Line::name))
              .toList();
          final var unclassified = Classification.UNASSIGNED_ID.equals(c.getClassification().getId());
          return new Category(unclassified ? WITHOUT_CLASSIFICATION : c.getClassification().getName(), value, weight(value, total),
              lines);
        })
        .sorted(Comparator.comparing((Category c) -> WITHOUT_CLASSIFICATION.equals(c.name())))
        .toList();
    final var withoutClassification = categories.stream()
        .filter(c -> WITHOUT_CLASSIFICATION.equals(c.name()))
        .flatMap(c -> c.lines().stream())
        .toList();
    final var quoteDates = byVehicle.values().stream()
        .filter(p -> p.getInvestmentVehicle() instanceof Security && p.getPosition() != null
            && p.getPosition().getPrice() != null)
        .collect(Collectors.groupingBy(p -> p.getPosition().getPrice().getDate(),
            () -> new TreeMap<LocalDate, Long>(Comparator.reverseOrder()), Collectors.counting()));
    return new Result(date, taxonomy.getName(), taxonomy.getId(), client.getBaseCurrency(), total, categories,
        withoutClassification, quoteDates);
  }

  private static Line line(final AssetPosition p, final Money whole, final BigDecimal total) {
    final var value = Numbers.amount(p.getValuation().getAmount());
    final var assigned = whole.getAmount() == 0 ? HUNDRED
        : weight(value, Numbers.amount(whole.getAmount()));
    final var vehicle = p.getInvestmentVehicle();
    return switch (vehicle) {
      case Security s -> new Line("security", Labels.security(s), s.getIsin(), assigned, value, weight(value, total),
          p.getPosition() == null || p.getPosition().getPrice() == null ? null : p.getPosition().getPrice().getDate());
      case Account a -> new Line("account", a.getName(), null, assigned, value, weight(value, total), null);
      default -> new Line(vehicle.getClass().getSimpleName(), vehicle.getName(), null, assigned, value,
          weight(value, total), null);
    };
  }

  private static BigDecimal weight(final BigDecimal value, final BigDecimal total) {
    return total.signum() == 0 ? BigDecimal.ZERO.setScale(WEIGHT_SCALE)
        : value.multiply(HUNDRED).divide(total, WEIGHT_SCALE, RoundingMode.HALF_UP);
  }

  /** Prints the categories with their weights, then each category's lines and the quote dates used. */
  public static void print(final Result r, final PrintStream out, final NumberStyle style) {
    out.println("== " + r.date() + "  " + r.taxonomy() + "  (" + r.currency() + ")");
    final var summary = TextTable.indented("  ").left("category").right("value").right("weight");
    r.categories().forEach(c -> summary.row(c.name(), style.money(c.value()), percent(c.weight())));
    summary.row("TOTAL", style.money(r.total()), r.categories().isEmpty() ? "" : percent(HUNDRED));
    summary.print(out, false);
    for (final var c : r.categories()) {
      out.println();
      out.println("  " + c.name() + "  " + style.money(c.value()) + "  " + percent(c.weight()));
      final var table = TextTable.indented("    ").left("kind").left("name").right("assigned").left("date")
          .right("value").right("weight");
      c.lines().forEach(l -> table.row(l.kind().equals("account") ? "[cash]" : "[sec ]", l.name(),
          l.assigned().compareTo(HUNDRED) == 0 ? "" : percent(l.assigned()),
          l.quoteDate() == null ? "" : "(" + l.quoteDate() + ")", style.money(l.value()), percent(l.weight())));
      table.print(out, false);
    }
    out.println();
    out.println("quote dates: " + (r.quoteDates().isEmpty() ? "none"
        : r.quoteDates().entrySet().stream().map(e -> e.getKey() + " (" + e.getValue() + ")")
            .collect(Collectors.joining(", "))));
  }

  /** Prints only the lines not (fully) assigned, largest first, with their total. */
  public static void printWithoutClassification(final Result r, final PrintStream out, final NumberStyle style) {
    out.println("== " + r.date() + "  " + r.taxonomy() + " (id " + r.taxonomyId() + ")  without classification  (" + r.currency()
        + ")");
    final var table = TextTable.indented("  ").left("kind").left("name").left("isin").right("not classified")
        .right("value").right("weight");
    r.withoutClassification().forEach(l -> table.row(l.kind().equals("account") ? "[cash]" : "[sec ]", l.name(),
        Labels.orEmpty(l.isin()), percent(l.assigned()), style.money(l.value()), percent(l.weight())));
    final var value = r.withoutClassification().stream().map(Line::value).reduce(BigDecimal.ZERO, BigDecimal::add);
    table.row("TOTAL", r.withoutClassification().size() + " lines", "", "", style.money(value), percent(weight(value, r.total())));
    table.print(out, true);
  }

  /**
   * Prints the lines without classification as {@code SetClassification} rows of a changes CSV with an empty category to fill in
   * (a row left empty aborts {@code pp apply}); a partly assigned line gets the missing weight.
   */
  public static void printWithoutClassificationChanges(final Result r, final PrintStream out) {
    ChangeCsv.write(out, r.withoutClassification().stream().map(l -> {
      final var row = new HashMap<String, String>();
      row.put(ChangeCsv.TYPE, ChangeType.SET_CLASSIFICATION.label());
      if (l.kind().equals("account")) {
        row.put(ChangeCsv.OWNER, l.name());
      } else if (l.isin() != null && !l.isin().isBlank()) {
        row.put(ChangeCsv.ISIN, l.isin());
      } else {
        row.put(ChangeCsv.SECURITY_NAME, l.name());
      }
      row.put(ChangeCsv.TARGET, "taxonomy=" + r.taxonomyId() + ";category="
          + (l.assigned().compareTo(HUNDRED) == 0 ? ""
              : ";weight=" + l.assigned().stripTrailingZeros().toPlainString()));
      return (Map<String, String>) row;
    }).toList());
  }

  /** The warning about lines without (full) classification, or an empty list. */
  public static List<String> warnings(final Result r) {
    final var warnings = new ArrayList<String>();
    if (!r.withoutClassification().isEmpty()) {
      warnings.add(r.withoutClassification().size() + " line(s) not fully assigned in '" + r.taxonomy() + "': "
          + r.withoutClassification().stream()
              .map(l -> l.name() + " (" + l.kind() + ", " + percent(l.assigned()) + " = " + l.value() + ")")
              .collect(Collectors.joining(", ")));
    }
    return warnings;
  }

  private static String percent(final BigDecimal p) {
    return p.setScale(1, RoundingMode.HALF_UP).toPlainString() + "%";
  }
}
