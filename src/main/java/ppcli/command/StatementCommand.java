// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import ppcli.analysis.StatementOfAssets;
import ppcli.analysis.Periods;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.Json;
import ppcli.output.NumberStyle;
import ppcli.portfolio.Resolver;

/**
 * {@code pp statement [date ...]}: cash balances and positions of the selected accounts at each date (default today),
 * as PP's Statement of Assets.
 */
public final class StatementCommand implements Command {

  @Override
  public String name() {
    return "statement";
  }

  @Override
  public Section section() {
    return Section.INSPECT;
  }

  @Override
  public String synopsis() {
    return "[<date>...] [options]";
  }

  @Override
  public String description() {
    return "cash balances and positions at one or more dates (PP's Statement of Assets)";
  }

  @Override
  public String details() {
    return """
        For each date (default today): the balance of each selected deposit account, the positions of each selected
        securities account (shares, quote and its date, value), and the total, in the base currency.

        Arguments:
          <date>...              dates as yyyy-mm-dd (default today)

        Options:
        """ + Common.SELECTION_HELP + """
          --per year|quarter|month  a series instead of listed dates: --from, then the end of each calendar period up
                                 to --to (default today), which is included
          --from <date>          first date of the --per series
          --to <date>            last date of the --per series (default today)
          --totals               one line per date (cash, securities, total) instead of accounts and positions
          --liquidity <filter;filter>  per date, the selection split by these PP filters (exact names, e.g. one for
                                 freely usable money and one for locked money): cash, securities, total and share
                                 of each, then the selected accounts in none of them; an account in several filters
                                 counts in each (warned)
          --format table|json    output format (default table)
          --precise              show shares and quotes with all their decimals
        """.stripTrailing();
  }

  @Override
  public List<String> examples() {
    return List.of(
        "pp statement",
        "pp statement 2025-12-31 --filter \"Retirement\"",
        "pp statement --per month --from 2025-01-31 --totals",
        "pp statement --liquidity \"Available;Locked\"");
  }

  @Override
  public Set<String> flags() {
    return Set.of("precise", "totals");
  }

  @Override
  public Set<String> options() {
    return Common.with(Common.SELECTION, Common.PER, "from", "to", "liquidity", Common.FORMAT);
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    final var format = Common.format(args, Common.Format.JSON);
    final var client = Common.load(args, context);
    final var select = Common.select(args, client).owners();
    final var dates = dates(args, context);
    final var json = format == Common.Format.JSON;
    if (args.option("liquidity").isPresent()) {
      if (args.flag("totals")) {
        throw CliException.usage("--totals and --liquidity are exclusive");
      }
      final var filters = Arrays.stream(args.option("liquidity").get().split(";")).map(String::strip)
          .filter(g -> !g.isEmpty()).map(g -> Resolver.filter(client, g)).toList();
      if (filters.isEmpty()) {
        throw CliException.usage("--liquidity needs filter names separated by ;");
      }
      final var liquidity = StatementOfAssets.liquidity(client, select, dates, filters);
      if (json) {
        Json.print(context.out(), liquidity);
      } else {
        StatementOfAssets.printLiquidity(liquidity, context.out(), NumberStyle.DEFAULT);
      }
      if (!liquidity.getFirst().overlaps().isEmpty()) {
        context.err().println("warning: in several filters, counted in each: "
            + String.join(", ", liquidity.getFirst().overlaps()));
      }
      return ExitCode.OK;
    }
    final var snapshots = StatementOfAssets.compute(client, select, dates);
    if (json) {
      Json.print(context.out(), args.flag("totals") ? snapshots.stream().map(StatementOfAssets.Totals::of).toList()
          : snapshots.size() == 1 ? snapshots.getFirst() : snapshots);
    } else if (args.flag("totals")) {
      StatementOfAssets.printTotals(snapshots, context.out(), NumberStyle.DEFAULT);
    } else {
      StatementOfAssets.print(snapshots, context.out(), NumberStyle.of(args.flag("precise")));
    }
    return ExitCode.OK;
  }

  /** The listed dates, the dates of {@code --per}, or today. */
  private static List<LocalDate> dates(final Args args, final RunContext context) {
    final var parsed = args.positionalsFrom(0).stream().map(Args::parseDate).toList();
    final var per = args.option(Common.PER);
    if (per.isEmpty()) {
      if (args.option("from").isPresent() || args.option("to").isPresent()) {
        throw CliException.usage("--from and --to need --per");
      }
      return parsed.isEmpty() ? List.of(context.today()) : parsed;
    }
    if (!parsed.isEmpty()) {
      throw CliException.usage("give either dates or --per, not both");
    }
    final var split = Periods.Split.parse(per.get(), "--per");
    if (split == Periods.Split.NONE) {
      throw CliException.usage("--per needs year, quarter or month");
    }
    final var from = args.dateOption("from").orElseThrow(() -> CliException.usage("--per needs --from"));
    return Periods.dates(from, args.dateOption("to").orElse(context.today()), split);
  }
}
