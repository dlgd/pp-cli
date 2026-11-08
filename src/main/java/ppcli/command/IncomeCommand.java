// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.nio.file.Path;
import java.util.Set;
import ppcli.analysis.IncomeReport;
import ppcli.analysis.Periods;
import ppcli.analysis.PerformanceReport;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.Json;
import ppcli.output.NumberStyle;
import ppcli.portfolio.PortfolioFiles;
import ppcli.portfolio.Selection;

/** {@code pp income <xml> [filter|group]}: dividends, interest, fees and taxes of a selection, per period. */
public final class IncomeCommand implements Command {

  @Override
  public String name() {
    return "income";
  }

  @Override
  public String synopsis() {
    return "<xml> [filter|group] [--from d] [--to d] [--by year|quarter|month] [--securities] [--json]";
  }

  @Override
  public String description() {
    return "income and costs of matching accounts or of a group: dividends, interest, fees and taxes per period";
  }

  @Override
  public String details() {
    return """
        The earnings, fees and taxes of pp perf (PP's Reports -> Performance with the same filter), split into
        dividends (earnings linked to a security) and interest (the others, net of interest charges). Earnings are
        gross: the taxes and fees withheld on a dividend count as taxes and fees. Fees and taxes include those of
        buys and sells. Income of securities not held in a selected securities account is a flow, not income (select
        the securities account with its cash account). All accounts with an empty or missing filter.
        Range and --by as pp perf. --securities adds earnings, fees and taxes per security over the whole range.""";
  }

  @Override
  public Set<String> flags() {
    return Set.of("json", "securities");
  }

  @Override
  public Set<String> options() {
    return Set.of("from", "to", "by");
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(2);
    final var client = PortfolioFiles.load(Path.of(args.positional(0, "xml")));
    final var text = args.optionalPositional(1).orElse(null);
    final var select = Selection.ownersOrAll(client, text);
    if (!Selection.matchesAny(client, select)) {
      throw CliException.abort("filter '" + text + "' matches no account or securities account");
    }
    final var from = args.dateOption("from").or(() -> PerformanceReport.firstTransaction(client, select))
        .orElseThrow(() -> CliException.abort("the selection has no transaction"));
    final var to = args.dateOption("to").orElse(context.today());
    final var result = IncomeReport.compute(client, select, from, to,
        Periods.Split.parse(args.option("by").orElse(null)));
    if (args.flag("json")) {
      Json.print(context.out(), result);
    } else {
      IncomeReport.print(result, context.out(), NumberStyle.DEFAULT, args.flag("securities"));
    }
    return ExitCode.OK;
  }
}
