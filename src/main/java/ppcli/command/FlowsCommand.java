// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.nio.file.Path;
import java.util.Set;
import ppcli.analysis.ExternalFlows;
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

/** {@code pp flows <xml> <filter|group>}: money entering or leaving a selection of accounts. */
public final class FlowsCommand implements Command {

  @Override
  public String name() {
    return "flows";
  }

  @Override
  public String synopsis() {
    return "<xml> <filter|group> [--from d] [--to d] [--by year|quarter|month] [--json] [--precise]";
  }

  @Override
  public String description() {
    return "external flows of matching accounts or of a group: contributions and withdrawals, internal moves excluded";
  }

  @Override
  public String details() {
    return """
        Lists what crosses the boundary of the selection, the transferals PP's performance figures use: deposits and
        removals, deliveries, and transfers, buys and sells whose other side is outside the selection. Moves between
        two selected accounts are internal and not listed. Amounts are signed in the base currency (+ in, - out)
        with the transaction UUID and the other side. Range: after --from (default: the day before the first
        transaction) up to --to (default today), like PP: a flow on the --from day is part of the opening value. --by year|quarter|month prints totals per period instead of the list.
        Income (dividends, interest), fees and taxes are not flows; see pp perf.""";
  }

  @Override
  public Set<String> flags() {
    return Set.of("json", "precise");
  }

  @Override
  public Set<String> options() {
    return Set.of("from", "to", "by");
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(2);
    final var client = PortfolioFiles.load(Path.of(args.positional(0, "xml")));
    final var text = args.positional(1, "filter");
    final var select = Selection.owners(client, text);
    if (!Selection.matchesAny(client, select)) {
      throw CliException.abort("filter '" + text + "' matches no account or securities account");
    }
    final var from = args.dateOption("from").or(() -> PerformanceReport.firstTransaction(client, select))
        .orElseThrow(() -> CliException.abort("the selection has no transaction"));
    final var to = args.dateOption("to").orElse(context.today());
    final var result = ExternalFlows.compute(client, select, from, to,
        Periods.Split.parse(args.option("by").orElse(null)));
    if (args.flag("json")) {
      Json.print(context.out(), result);
    } else {
      ExternalFlows.print(result, context.out(), NumberStyle.of(args.flag("precise")));
    }
    return ExitCode.OK;
  }
}
