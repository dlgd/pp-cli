// SPDX-License-Identifier: Apache-2.0
package ppcli.analysis;

import java.io.PrintStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.Transaction;
import name.abuchen.portfolio.model.TransactionOwner;
import name.abuchen.portfolio.money.Money;
import ppcli.output.NumberStyle;
import ppcli.output.Numbers;
import ppcli.output.TextTable;
import ppcli.portfolio.Labels;
import ppcli.portfolio.Valuation;

/**
 * The money (or securities) that crosses the boundary of a selection of accounts ({@code pp flows}): the transferals
 * PP's performance figures are computed on. Deposits and removals, deliveries, and transfers, buys and sells whose
 * other side lies outside the selection. Moves between two members of the selection are internal and not listed.
 */
public final class ExternalFlows {
  private ExternalFlows() {}

  /**
   * One flow.
   *
   * @param uuid UUID of the transaction (target of {@code Edit}/{@code Delete} rows)
   * @param date transaction date
   * @param owner account or securities account of the selection it enters or leaves
   * @param type PP transaction type of that transaction
   * @param amount signed amount in the base currency: positive enters the selection, negative leaves it
   * @param crossOwner owner of the other side outside the selection, or null for a plain deposit/removal/delivery
   * @param note note, or null
   */
  public record Flow(String uuid, LocalDate date, String owner, String type, BigDecimal amount, String crossOwner,
      String note) {}

  /**
   * Totals of the flows of one period.
   *
   * @param label period label
   * @param inflow sum of the positive flows
   * @param outflow sum of the negative flows (negative)
   * @param net inflow + outflow
   * @param count number of flows
   */
  public record Summary(String label, BigDecimal inflow, BigDecimal outflow, BigDecimal net, int count) {}

  /**
   * The report.
   *
   * @param from opening date: flows on this day are part of the opening value
   * @param to last date (inclusive)
   * @param currency base currency
   * @param flows the flows, by date
   * @param total totals of all flows
   * @param periods totals per period (empty without {@code --by})
   */
  public record Result(LocalDate from, LocalDate to, String currency, List<Flow> flows, Summary total,
      List<Summary> periods) {}

  /** The flows of the selection after {@code from} up to {@code to} (inclusive), as PP does, with totals per period of {@code split}. */
  public static Result compute(final Client client, final Predicate<TransactionOwner<?>> select, final LocalDate from,
      final LocalDate to, final Periods.Split split) {
    final var converter = Valuation.converter(client);
    final var held = client.getPortfolios().stream().filter(select::test)
        .flatMap(p -> p.getTransactions().stream()).map(Transaction::getSecurity).filter(Objects::nonNull)
        .collect(Collectors.toSet());
    final var flows = new ArrayList<Flow>();
    Stream.<TransactionOwner<?>>concat(client.getAccounts().stream(), client.getPortfolios().stream())
        .filter(select)
        .forEach(owner -> owner.getTransactions().forEach(t -> {
          final var date = t.getDateTime().toLocalDate();
          if (!date.isAfter(from) || date.isAfter(to) || t.getAmount() == 0) {
            return;
          }
          sign(t, select, held).ifPresent(sign -> {
            final var money = converter.convert(date, Money.of(t.getCurrencyCode(), t.getAmount()));
            flows.add(new Flow(t.getUUID(), date, Labels.owner(owner), Labels.type(t),
                Numbers.amount(sign * money.getAmount()), crossOwner(t).map(Labels::owner).orElse(null),
                t.getNote()));
          });
        }));
    flows.sort(Comparator.comparing(Flow::date).thenComparing(Flow::owner));
    final var periods = new ArrayList<Summary>();
    for (final var p : Periods.split(from, to, split)) {
      periods.add(summary(p.label(), flows.stream()
          .filter(f -> f.date().isAfter(p.start()) && !f.date().isAfter(p.end()))
          .toList()));
    }
    return new Result(from, to, client.getBaseCurrency(), flows, summary("total", flows),
        split == Periods.Split.NONE ? List.of() : List.copyOf(periods));
  }

  /**
   * {@code +1} when the transaction brings value into the selection, {@code -1} when it takes value out, empty when
   * it stays inside. {@code held} are the securities of the selected securities accounts: like PP, income, fees and
   * taxes of other securities are treated as money entering or leaving.
   */
  private static Optional<Integer> sign(final Transaction t, final Predicate<TransactionOwner<?>> select,
      final Set<Security> held) {
    final var other = crossOwner(t);
    if (other.isPresent() && select.test(other.get())) {
      return Optional.empty();
    }
    return switch (t) {
      case AccountTransaction a -> switch (a.getType()) {
        case DEPOSIT, TRANSFER_IN, SELL -> Optional.of(1);
        case REMOVAL, TRANSFER_OUT, BUY -> Optional.of(-1);
        case DIVIDENDS, TAX_REFUND, FEES_REFUND -> external(a, held, 1);
        case TAXES, FEES -> external(a, held, -1);
        default -> Optional.empty();
      };
      case PortfolioTransaction p -> switch (p.getType()) {
        case DELIVERY_INBOUND, TRANSFER_IN, BUY -> Optional.of(1);
        case DELIVERY_OUTBOUND, TRANSFER_OUT, SELL -> Optional.of(-1);
      };
      default -> Optional.empty();
    };
  }

  private static Optional<Integer> external(final AccountTransaction t, final Set<Security> held, final int sign) {
    return t.getSecurity() != null && !held.contains(t.getSecurity()) ? Optional.of(sign) : Optional.empty();
  }

  private static Optional<TransactionOwner<?>> crossOwner(final Transaction t) {
    return Optional.ofNullable(t.getCrossEntry()).map(e -> e.getCrossOwner(t));
  }

  private static Summary summary(final String label, final List<Flow> flows) {
    final var in = flows.stream().map(Flow::amount).filter(a -> a.signum() > 0).reduce(BigDecimal.ZERO,
        BigDecimal::add);
    final var out = flows.stream().map(Flow::amount).filter(a -> a.signum() < 0).reduce(BigDecimal.ZERO,
        BigDecimal::add);
    return new Summary(label, in, out, in.add(out), flows.size());
  }

  /** Prints the flows (unless totals per period were requested) and the totals. */
  public static void print(final Result r, final PrintStream out, final NumberStyle style) {
    out.println("== external flows " + r.from() + " .. " + r.to() + "  (" + r.currency()
        + ", + enters the selection, - leaves it)");
    if (r.periods().isEmpty()) {
      final var table = TextTable.indented("  ").left("date").left("owner").left("type").right("amount")
          .left("other side").left("uuid").left("note");
      r.flows().forEach(f -> table.row(f.date(), f.owner(), f.type(), style.money(f.amount()),
          f.crossOwner() == null ? "-" : "x:" + f.crossOwner(), f.uuid(), Labels.orEmpty(f.note()).replace('\n', ' ')));
      table.print(out, true);
    } else {
      final var table = TextTable.indented("  ").left("period").right("in").right("out").right("net").right("flows");
      r.periods().forEach(s -> row(table, s, style));
      table.print(out, true);
    }
    final var total = TextTable.indented("  ").left("").right("in").right("out").right("net").right("flows");
    row(total, r.total(), style);
    total.print(out, true);
  }

  private static void row(final TextTable table, final Summary s, final NumberStyle style) {
    table.row(s.label(), style.money(s.inflow()), style.money(s.outflow()), style.money(s.net()), s.count());
  }
}
