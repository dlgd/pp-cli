// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.util.List;
import java.util.Set;
import ppcli.analysis.Periods;
import ppcli.analysis.PerformanceReport;
import ppcli.analysis.RiskReport;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.Json;

/** {@code pp risk}: PP's risk indicators of the selected accounts: volatility, semideviation, maximum drawdown. */
public final class RiskCommand implements Command {

  @Override
  public String name() {
    return "risk";
  }

  @Override
  public Section section() {
    return Section.ANALYZE;
  }

  @Override
  public String synopsis() {
    return "[options]";
  }

  @Override
  public String description() {
    return "risk indicators: volatility, semideviation, maximum drawdown and its duration";
  }

  @Override
  public String details() {
    return """
        PP's risk indicators of the selection's TTWROR series (that of pp performance): volatility and
        semideviation of the daily log returns on trading days while invested, scaled to the period as PP shows
        them and to a year (x sqrt(365.25 / days of the period)); the maximum drawdown with its peak and trough
        dates, the maximum drawdown duration and the longest recovery. The total line is computed on the whole
        period. Rates are fractions in JSON. Check the quotes first (pp check): junk or stale quotes make
        volatility and drawdowns meaningless. Warnings from PP go to stderr.

        Options:
        """ + Common.SELECTION_HELP + """
          --from <date>          start of the reporting period (default: the day before the first transaction)
          --to <date>            end of the reporting period (default today)
          --per year|quarter|month  one row per calendar period
          --format table|json    output format (default table)
        """.stripTrailing();
  }

  @Override
  public List<String> examples() {
    return List.of("pp risk --filter \"Retirement\" --per year");
  }

  @Override
  public Set<String> options() {
    return Common.with(Common.SELECTION, "from", "to", Common.PER, Common.FORMAT);
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(0);
    final var format = Common.format(args, Common.Format.JSON);
    final var client = Common.load(args, context);
    final var select = Common.select(args, client).owners();
    final var from = args.dateOption("from").or(() -> PerformanceReport.firstTransaction(client, select))
        .orElseThrow(() -> CliException.abort("the selection has no transaction"));
    final var to = args.dateOption("to").orElse(context.today());
    final var result = RiskReport.compute(client, select, from, to,
        Periods.Split.parse(args.option(Common.PER).orElse(null), "--per"));
    if (format == Common.Format.JSON) {
      Json.print(context.out(), result);
    } else {
      RiskReport.print(result, context.out());
    }
    result.warnings().forEach(w -> context.err().println("warning: " + w));
    return ExitCode.OK;
  }
}
