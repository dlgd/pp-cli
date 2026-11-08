// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import ppcli.analysis.BalanceReport;
import ppcli.analysis.Periods;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.Json;
import ppcli.output.NumberStyle;
import ppcli.portfolio.PortfolioFiles;
import ppcli.portfolio.Resolver;
import ppcli.portfolio.Selection;

/**
 * {@code pp report <xml> <filter> [date ...]}: cash balances and positions at each date (default today). The filter
 * is a group name (PP custom filter) or comma-separated name substrings.
 */
public final class ReportCommand implements Command {

  @Override
  public String name() {
    return "report";
  }

  @Override
  public String synopsis() {
    return "<xml> <filter> [date ...] [--every year|quarter|month --from d [--to d]] [--totals | --liquidity \"group;group\"] [--json] [--precise]";
  }

  @Override
  public String description() {
    return "cash balances and positions (with price dates) of matching accounts, or of a group, at each date"
        + " (default today)";
  }

  @Override
  public String details() {
    return """
        <filter>: the exact name of a group (a custom filter of PP's filter menu; may contain commas), else
                  comma-separated, case-insensitive substrings of account names
        --every year|quarter|month  a time series instead of listed dates: --from, then each calendar period end up
                  to --to (default today), which is included
        --totals  one line per date (cash, securities, total) instead of the accounts and positions
        --liquidity "group;group"  per date, the selection split by these groups (exact names, e.g. one for freely
                  usable money and one for locked money): cash, securities, total and share of each, then the
                  selected accounts in none of them; an account in several groups counts in each (warned)""";
  }

  @Override
  public Set<String> flags() {
    return Set.of("json", "precise", "totals");
  }

  @Override
  public Set<String> options() {
    return Set.of("every", "from", "to", "liquidity");
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    final var client = PortfolioFiles.load(Path.of(args.positional(0, "xml")));
    final var text = args.positional(1, "filter");
    final var select = Selection.owners(client, text);
    final var dates = dates(args, context);
    if (!Selection.matchesAny(client, select)) {
      throw CliException.abort("filter '" + text + "' matches no account or securities account");
    }
    if (args.option("liquidity").isPresent()) {
      if (args.flag("totals")) {
        throw CliException.usage("--totals and --liquidity are exclusive");
      }
      final var groups = Arrays.stream(args.option("liquidity").get().split(";")).map(String::strip)
          .filter(g -> !g.isEmpty()).map(g -> Resolver.group(client, g)).toList();
      if (groups.isEmpty()) {
        throw CliException.usage("--liquidity needs group names separated by ;");
      }
      final var liquidity = BalanceReport.liquidity(client, select, dates, groups);
      if (args.flag("json")) {
        Json.print(context.out(), liquidity);
      } else {
        BalanceReport.printLiquidity(liquidity, context.out(), NumberStyle.DEFAULT);
      }
      if (!liquidity.getFirst().overlaps().isEmpty()) {
        context.err().println("warning: in several groups, counted in each: "
            + String.join(", ", liquidity.getFirst().overlaps()));
      }
      return ExitCode.OK;
    }
    final var snapshots = BalanceReport.compute(client, select, dates);
    if (args.flag("json")) {
      Json.print(context.out(), args.flag("totals") ? snapshots.stream().map(BalanceReport.Totals::of).toList()
          : snapshots.size() == 1 ? snapshots.getFirst() : snapshots);
    } else if (args.flag("totals")) {
      BalanceReport.printTotals(snapshots, context.out(), NumberStyle.DEFAULT);
    } else {
      BalanceReport.print(snapshots, context.out(), NumberStyle.of(args.flag("precise")));
    }
    return ExitCode.OK;
  }

  /** The listed dates, the dates of {@code --every}, or today. */
  private static List<LocalDate> dates(final Args args, final RunContext context) {
    final var parsed = args.positionalsFrom(2).stream().map(Args::parseDate).toList();
    final var every = args.option("every");
    if (every.isEmpty()) {
      if (args.option("from").isPresent() || args.option("to").isPresent()) {
        throw CliException.usage("--from and --to need --every");
      }
      return parsed.isEmpty() ? List.of(context.today()) : parsed;
    }
    if (!parsed.isEmpty()) {
      throw CliException.usage("give either dates or --every, not both");
    }
    final var split = Periods.Split.parse(every.get(), "--every");
    if (split == Periods.Split.NONE) {
      throw CliException.usage("--every needs year, quarter or month");
    }
    final var from = args.dateOption("from").orElseThrow(() -> CliException.usage("--every needs --from"));
    return Periods.dates(from, args.dateOption("to").orElse(context.today()), split);
  }
}
