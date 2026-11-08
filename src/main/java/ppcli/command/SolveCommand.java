// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import ppcli.analysis.UnitSolver;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.Json;
import ppcli.output.NumberStyle;
import ppcli.output.TextTable;
import ppcli.portfolio.PortfolioFiles;
import ppcli.portfolio.Resolver;

/**
 * {@code pp solve <xml> <securities account> <date> <targets.csv>}: the buys and sells that bring the account to
 * target units at the date's prices, optionally written as a changes CSV. Never writes the PP file.
 */
public final class SolveCommand implements Command {

  @Override
  public String name() {
    return "solve";
  }

  @Override
  public String synopsis() {
    return "<xml> <securities account> <date> <targets.csv> [--changes out.csv] [--json] [--precise]";
  }

  @Override
  public String description() {
    return "the buys and sells that bring a securities account to target units at a date, and the net cash";
  }

  @Override
  public String details() {
    return """
        <securities account> is an exact name. <targets.csv> has the columns Security (ISIN, ticker or exact name)
        and Shares (target units, 0 sells everything); securities without a target are left as they are.
        Holdings are those at the end of <date> as booked; each trade is valued at the stored price of <date>, or
        the last one before it (with a warning), rounded half-up to cents.
        Prints held, target and delta units, the price, Buy/Sell and its value, then sells, buys and the net cash
        (sells - buys) on the reference account.
        --changes out.csv  also write the trades as a changes CSV for pp apply, plus a balancing Fees (net cash
                           positive) or FeeRefund (negative) row on the reference account, so the cash does not move,
                           as for an insurer's internal switch; delete that row if the cash really moved.
                           Refuses to overwrite an existing file.""";
  }

  @Override
  public Set<String> flags() {
    return Set.of("json", "precise");
  }

  @Override
  public Set<String> options() {
    return Set.of("changes");
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(4);
    final var client = PortfolioFiles.load(Path.of(args.positional(0, "xml")));
    final var portfolio = Resolver.portfolio(client, args.positional(1, "securities account"));
    final var date = Args.parseDate(args.positional(2, "date"));
    final var targets = UnitSolver.readTargets(client, Path.of(args.positional(3, "targets.csv")));
    final var changes = args.option("changes").map(Path::of);
    if (changes.isPresent() && Files.exists(changes.get())) {
      throw CliException.abort(changes.get() + " already exists");
    }

    final var solution = UnitSolver.solve(client, portfolio, date, targets);
    if (args.flag("json")) {
      Json.print(context.out(), solution);
    } else {
      print(solution, context, NumberStyle.of(args.flag("precise")));
    }
    solution.trades().stream()
        .filter(t -> t.type() != null && !t.priceDate().equals(date))
        .forEach(t -> context.err().println("warning: " + t.security() + ": no price on " + date + ", used "
            + t.priceDate()));
    if (changes.isPresent()) {
      try (final var writer = Files.newBufferedWriter(changes.get(), StandardCharsets.UTF_8)) {
        UnitSolver.writeChanges(solution, writer);
      } catch (final IOException | UncheckedIOException e) {
        throw CliException.abort("cannot write " + changes.get() + ": " + e.getMessage());
      }
      if (!args.flag("json")) {
        context.out().println("wrote " + changes.get());
      }
    }
    return ExitCode.OK;
  }

  private static void print(final UnitSolver.Solution s, final RunContext context, final NumberStyle style) {
    final var out = context.out();
    out.println("== " + s.portfolio() + " at " + s.date() + " (cash: " + s.cash() + ", " + s.currency() + ")");
    final var table = TextTable.indented("  ").left("security").right("held").right("target").right("delta")
        .right("price").left("date").left("trade").right("value");
    s.trades().forEach(t -> table.row(t.security(), style.shares(t.held()), style.shares(t.target()),
        style.shares(t.delta()), style.price(t.price()), t.priceDate(), t.type() == null ? "-" : t.type(),
        t.type() == null ? "" : style.money(t.value())));
    table.lines(true).forEach(out::println);
    out.println("  sells " + style.money(s.sells()) + ", buys " + style.money(s.buys()) + ", net cash "
        + (s.netCash().signum() > 0 ? "+" : "") + style.money(s.netCash()) + " " + s.currency());
  }
}
