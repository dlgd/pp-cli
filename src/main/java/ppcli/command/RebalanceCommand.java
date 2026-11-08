// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import ppcli.analysis.Rebalancer;
import ppcli.cli.Args;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.Json;
import ppcli.output.NumberStyle;
import ppcli.output.TextTable;
import ppcli.portfolio.Resolver;

/**
 * {@code pp rebalance <securities account> <targets.csv>}: the buys and sells that bring the securities account to
 * target shares at the date's quotes, optionally as a changes CSV. Never writes the portfolio file.
 */
public final class RebalanceCommand implements Command {

  @Override
  public String name() {
    return "rebalance";
  }

  @Override
  public Section section() {
    return Section.CHANGE;
  }

  @Override
  public String synopsis() {
    return "<securities account> <targets.csv> [options]";
  }

  @Override
  public String description() {
    return "the buys and sells that bring a securities account to target shares, and the net cash";
  }

  @Override
  public String details() {
    return """
        Unlike the app's Rebalancing view (target weights of a taxonomy), the targets are numbers of shares, as an
        insurer's or employer's statement gives them. Holdings are those at the end of the date as booked; each
        trade is valued at the quote of the date, or the last one before it (with a warning), rounded half-up to
        cents. Prints held, target and delta shares, the quote, Buy/Sell and its value, then sells, buys and the
        net cash (sells - buys) on the reference account.

        Arguments:
          <securities account>   exact name of the securities account
          <targets.csv>          columns Security (ISIN, ticker symbol or exact name) and Shares (target shares,
                                 0 sells everything); securities without a target are left as they are

        Options:
          --date <date>          date of the holdings and quotes (default today)
          --format table|json|changes  output format (default table); changes: the trades as a changes CSV for
                                 pp apply, plus a balancing Fees (net cash positive) or FeeRefund (negative) row on
                                 the reference account, so the cash does not move, as for an insurer's internal
                                 switch; delete that row if the cash really moved
          --precise              show shares and quotes with all their decimals
        """.stripTrailing();
  }

  @Override
  public List<String> examples() {
    return List.of(
        "pp rebalance \"Life insurance units\" targets.csv --date 2025-09-30",
        "pp rebalance \"Life insurance units\" targets.csv --format changes > switch.csv");
  }

  @Override
  public Set<String> flags() {
    return Set.of("precise");
  }

  @Override
  public Set<String> options() {
    return Set.of("date", Common.FORMAT);
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(2);
    final var format = Common.format(args, Common.Format.JSON, Common.Format.CHANGES);
    final var client = Common.load(args, context);
    final var portfolio = Resolver.portfolio(client, args.positional(0, "securities account"));
    final var targets = Rebalancer.readTargets(client, Path.of(args.positional(1, "targets.csv")));
    final var date = args.dateOption("date").orElse(context.today());
    final var solution = Rebalancer.rebalance(client, portfolio, date, targets);
    switch (format) {
      case CHANGES -> Rebalancer.printChanges(solution, context.out());
      case JSON -> Json.print(context.out(), solution);
      default -> print(solution, context, NumberStyle.of(args.flag("precise")));
    }
    solution.trades().stream()
        .filter(t -> t.type() != null && !t.quoteDate().equals(date))
        .forEach(t -> context.err().println("warning: " + t.security() + ": no quote on " + date + ", used "
            + t.quoteDate()));
    return ExitCode.OK;
  }

  private static void print(final Rebalancer.Solution s, final RunContext context, final NumberStyle style) {
    final var out = context.out();
    out.println("== " + s.securitiesAccount() + " at " + s.date() + " (reference account: " + s.referenceAccount()
        + ", " + s.currency() + ")");
    final var table = TextTable.indented("  ").left("security").right("held").right("target").right("delta")
        .right("quote").left("date").left("trade").right("value");
    s.trades().forEach(t -> table.row(t.security(), style.shares(t.held()), style.shares(t.target()),
        style.shares(t.delta()), style.quote(t.quote()), t.quoteDate(), t.type() == null ? "-" : t.type(),
        t.type() == null ? "" : style.money(t.value())));
    table.lines(true).forEach(out::println);
    out.println("  sells " + style.money(s.sells()) + ", buys " + style.money(s.buys()) + ", net cash "
        + (s.netCash().signum() > 0 ? "+" : "") + style.money(s.netCash()) + " " + s.currency());
  }
}
