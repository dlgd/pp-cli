// SPDX-License-Identifier: Apache-2.0
package ppcli.analysis;

import java.io.PrintStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.ConfigurationSet.Configuration;
import name.abuchen.portfolio.model.TransactionOwner;
import name.abuchen.portfolio.snapshot.AccountSnapshot;
import name.abuchen.portfolio.snapshot.PortfolioSnapshot;
import name.abuchen.portfolio.snapshot.SecurityPosition;
import ppcli.output.NumberStyle;
import ppcli.output.Numbers;
import ppcli.output.TextTable;
import ppcli.portfolio.Filters;
import ppcli.portfolio.Labels;
import ppcli.portfolio.Valuation;

/** Cash balances and positions of selected accounts at given dates, valued by PP's snapshots ({@code pp report}). */
public final class StatementOfAssets {
  private StatementOfAssets() {}

  /**
   * Balance of one deposit account.
   *
   * @param name account name
   * @param currency account currency
   * @param balance balance in the client's base currency
   */
  public record CashBalance(String name, String currency, BigDecimal balance) {}

  /**
   * One security position.
   *
   * @param security security name
   * @param isin ISIN (may be null)
   * @param shares shares held
   * @param quote unit quote used (null when there is none)
   * @param quoteDate date of that quote (makes stale quotes obvious)
   * @param value market value
   */
  public record Position(String security, String isin, BigDecimal shares, BigDecimal quote, LocalDate quoteDate,
      BigDecimal value) {}

  /**
   * Value and positions of one securities account.
   *
   * @param name securities account name
   * @param value total market value
   * @param positions positions sorted by security name
   */
  public record Holdings(String name, BigDecimal value, List<Position> positions) {}

  /**
   * The report for one date.
   *
   * @param date valuation date
   * @param currency base currency of all values
   * @param depositAccounts deposit accounts
   * @param securitiesAccounts securities accounts
   * @param total sum of all balances and values
   */
  public record Snapshot(LocalDate date, String currency, List<CashBalance> depositAccounts,
      List<Holdings> securitiesAccounts,
      BigDecimal total) {}

  /**
   * One line of a time series.
   *
   * @param date valuation date
   * @param cash sum of the deposit account balances
   * @param securities sum of the securities account values
   * @param total cash + securities
   */
  public record Totals(LocalDate date, BigDecimal cash, BigDecimal securities, BigDecimal total) {
    /** The totals of a snapshot. */
    public static Totals of(final Snapshot s) {
      return new Totals(s.date(), s.depositAccounts().stream().map(CashBalance::balance).reduce(BigDecimal.ZERO,
          BigDecimal::add),
          s.securitiesAccounts().stream().map(Holdings::value).reduce(BigDecimal.ZERO, BigDecimal::add), s.total());
    }
  }

  /**
   * The part of the selection in one filter.
   *
   * @param filter filter name, or {@link #OTHER_FILTER} for the selected accounts in none of the filters
   * @param cash deposit account balances
   * @param securities securities account values
   * @param total cash + securities
   */
  public record FilterTotals(String filter, BigDecimal cash, BigDecimal securities, BigDecimal total) {}

  /**
   * The selection split by filters at one date.
   *
   * @param date valuation date
   * @param filters one line per filter, in the given order, then {@link #OTHER_FILTER} when not empty
   * @param total value of the whole selection
   * @param overlaps accounts of the selection in more than one filter (counted in each)
   */
  public record Liquidity(LocalDate date, List<FilterTotals> filters, BigDecimal total, List<String> overlaps) {}

  /** Name of the line of {@link Liquidity} for the selected accounts in none of the filters. */
  public static final String OTHER_FILTER = "(in no filter)";

  /**
   * Splits the selection by {@code filters} (PP's custom filters, e.g. freely usable and locked money) at each date.
   */
  public static List<Liquidity> liquidity(final Client client, final Predicate<TransactionOwner<?>> select,
      final List<LocalDate> dates, final List<Configuration> filters) {
    final var members = filters.stream().map(g -> Set.copyOf(Filters.members(client, g))).toList();
    final var selected = Stream.<TransactionOwner<?>>concat(client.getAccounts().stream(),
        client.getPortfolios().stream()).filter(select).toList();
    final var overlaps = selected.stream().filter(o -> members.stream().filter(m -> m.contains(o)).count() > 1)
        .map(o -> Labels.owner(o).strip()).toList();
    final var parts = new ArrayList<List<Totals>>();
    for (final var m : members) {
      parts.add(compute(client, o -> select.test(o) && m.contains(o), dates).stream().map(Totals::of).toList());
    }
    final Predicate<TransactionOwner<?>> other = o -> select.test(o) && members.stream().noneMatch(m -> m.contains(o));
    final var hasOther = selected.stream().anyMatch(other);
    final var rest = compute(client, other, dates).stream().map(Totals::of).toList();
    final var all = compute(client, select, dates);
    final var result = new ArrayList<Liquidity>();
    for (var i = 0; i < dates.size(); i++) {
      final var lines = new ArrayList<FilterTotals>();
      for (var g = 0; g < filters.size(); g++) {
        final var t = parts.get(g).get(i);
        lines.add(new FilterTotals(Labels.orEmpty(filters.get(g).getName()).strip(), t.cash(), t.securities(),
            t.total()));
      }
      if (hasOther) {
        final var t = rest.get(i);
        lines.add(new FilterTotals(OTHER_FILTER, t.cash(), t.securities(), t.total()));
      }
      result.add(new Liquidity(dates.get(i), List.copyOf(lines), all.get(i).total(), overlaps));
    }
    return List.copyOf(result);
  }

  /** Prints, per date, one line per filter with its share of the selection's value. */
  public static void printLiquidity(final List<Liquidity> liquidity, final PrintStream out, final NumberStyle style) {
    for (final var l : liquidity) {
      out.println("== " + l.date());
      final var table = TextTable.indented("  ").left("filter").right("cash").right("securities").right("total")
          .right("share");
      l.filters().forEach(g -> table.row(g.filter(), style.money(g.cash()), style.money(g.securities()),
          style.money(g.total()), share(g.total(), l.total())));
      table.row("TOTAL", "", "", style.money(l.total()), "");
      table.print(out, true);
    }
  }

  private static String share(final BigDecimal part, final BigDecimal total) {
    return total.signum() == 0 ? "-"
        : part.multiply(BigDecimal.valueOf(100)).divide(total, 1, RoundingMode.HALF_UP).toPlainString() + "%";
  }

  /** Computes the report for each date, for the accounts and portfolios that pass {@code select}. */
  public static List<Snapshot> compute(final Client client, final Predicate<TransactionOwner<?>> select,
      final List<LocalDate> dates) {
    final var converter = Valuation.converter(client);
    return dates.stream().map(date -> {
      final var accounts = client.getAccounts().stream()
          .filter(select::test)
          .map(a -> new CashBalance(a.getName(), a.getCurrencyCode(),
              Numbers.amount(AccountSnapshot.create(a, converter, date).getFunds().getAmount())))
          .toList();
      final var portfolios = client.getPortfolios().stream()
          .filter(select::test)
          .map(p -> {
            final var snapshot = PortfolioSnapshot.create(p, converter, date);
            final var positions = snapshot.getPositions().stream()
                .map(StatementOfAssets::position)
                .sorted(Comparator.comparing(Position::security))
                .toList();
            return new Holdings(p.getName(), Numbers.amount(snapshot.getValue().getAmount()), positions);
          })
          .toList();
      final var total = accounts.stream().map(CashBalance::balance).reduce(BigDecimal.ZERO, BigDecimal::add)
          .add(portfolios.stream().map(Holdings::value).reduce(BigDecimal.ZERO, BigDecimal::add));
      return new Snapshot(date, client.getBaseCurrency(), accounts, portfolios, total);
    }).toList();
  }

  private static Position position(final SecurityPosition p) {
    final var quote = p.getPrice();
    return new Position(Labels.security(p.getSecurity()), p.getSecurity().getIsin(), Numbers.shares(p.getShares()),
        quote == null ? null : Numbers.quote(quote.getValue()), quote == null ? null : quote.getDate(),
        Numbers.amount(p.calculateValue().getAmount()));
  }

  /** Prints one line per snapshot: date, cash, securities, total. */
  public static void printTotals(final List<Snapshot> snapshots, final PrintStream out, final NumberStyle style) {
    final var table = TextTable.indented("  ").left("date").right("cash").right("securities").right("total");
    snapshots.stream().map(Totals::of).forEach(t -> table.row(t.date(), style.money(t.cash()),
        style.money(t.securities()), style.money(t.total())));
    table.print(out, true);
  }

  /**
   * Prints each snapshot: account rows, then each securities account followed by its positions, then the total.
   */
  public static void print(final List<Snapshot> snapshots, final PrintStream out, final NumberStyle style) {
    for (final var s : snapshots) {
      out.println("== " + s.date());
      final var summary = TextTable.indented("  ").left("kind").left("name").right("value");
      s.depositAccounts().forEach(a -> summary.row("[cash]", a.name(), style.money(a.balance())));
      s.securitiesAccounts().forEach(p -> summary.row("[sec ]", p.name(), style.money(p.value())));
      summary.row("TOTAL", "", style.money(s.total()));
      final var lines = summary.lines(false);
      final var positionLines = new ArrayList<List<String>>();
      for (final var p : s.securitiesAccounts()) {
        final var table = TextTable.indented("         ")
            .left("security").right("shares").right("quote").left("date").right("value");
        p.positions().forEach(pos -> table.row(pos.security(), style.shares(pos.shares()),
            "quote=" + style.quote(pos.quote()), pos.quoteDate() == null ? "" : "(" + pos.quoteDate() + ")",
            "value=" + style.money(pos.value())));
        positionLines.add(table.lines(false));
      }
      for (var i = 0; i < lines.size(); i++) {
        out.println(lines.get(i));
        final var portfolioIndex = i - s.depositAccounts().size();
        if (portfolioIndex >= 0 && portfolioIndex < positionLines.size()) {
          positionLines.get(portfolioIndex).forEach(out::println);
        }
      }
    }
  }
}
