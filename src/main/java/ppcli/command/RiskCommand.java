// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.nio.file.Path;
import java.util.Set;
import ppcli.analysis.Periods;
import ppcli.analysis.PerformanceReport;
import ppcli.analysis.RiskReport;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.Json;
import ppcli.portfolio.PortfolioFiles;
import ppcli.portfolio.Selection;

/** {@code pp risk <xml> <filter|group>}: volatility, semi-deviation and drawdowns of a selection, per period. */
public final class RiskCommand implements Command {

  @Override
  public String name() {
    return "risk";
  }

  @Override
  public String synopsis() {
    return "<xml> <filter|group> [--from d] [--to d] [--by year|quarter|month] [--json]";
  }

  @Override
  public String description() {
    return "risk of matching accounts or of a group: volatility, semi-deviation, max drawdown with its dates";
  }

  @Override
  public String details() {
    return """
        PP's PerformanceIndex of the selection (the TTWROR series of pp perf): volatility and semi-deviation of the
        daily log returns on trading days while invested, scaled to the period as PP shows them, and scaled to a
        year (x sqrt(365.25 / days of the period)); the maximum drawdown of the TTWROR index with its peak and
        trough dates, the longest time below a previous peak and the longest recovery. Range and --by as pp perf;
        the total line is computed on the whole range. Rates are fractions in JSON. Check prices first (pp check):
        junk or stale prices make volatility and drawdowns meaningless. Warnings from PP go to stderr.""";
  }

  @Override
  public Set<String> flags() {
    return Set.of("json");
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
    final var result = RiskReport.compute(client, select, from, to,
        Periods.Split.parse(args.option("by").orElse(null)));
    if (args.flag("json")) {
      Json.print(context.out(), result);
    } else {
      RiskReport.print(result, context.out());
    }
    result.warnings().forEach(w -> context.err().println("warning: " + w));
    return ExitCode.OK;
  }
}
