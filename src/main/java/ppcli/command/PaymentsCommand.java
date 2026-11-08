// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.util.List;
import java.util.Set;
import ppcli.analysis.PaymentsReport;
import ppcli.analysis.Periods;
import ppcli.analysis.PerformanceReport;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.Json;
import ppcli.output.NumberStyle;

/** {@code pp payments}: earnings (dividends, interest), fees and taxes of the selected accounts per period. */
public final class PaymentsCommand implements Command {

  @Override
  public String name() {
    return "payments";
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
    return "earnings (dividends, interest), fees and taxes per period (PP's Payments)";
  }

  @Override
  public String details() {
    return """
        The earnings, fees and taxes of pp performance, the earnings split into dividends (linked to a security)
        and interest (the others, net of interest charges). Earnings are gross: the taxes and fees withheld on a
        dividend count as taxes and fees. Fees and taxes include those of buys and sells. Earnings of securities
        not held in a selected securities account are deposits, not earnings (select the securities account with
        its deposit account).

        Options:
        """ + Common.SELECTION_HELP + """
          --from <date>          start of the reporting period (default: the day before the first transaction)
          --to <date>            end of the reporting period (default today)
          --per year|quarter|month  one row per calendar period
          --per-security         add earnings, fees and taxes per security over the whole period
          --format table|json    output format (default table)
        """.stripTrailing();
  }

  @Override
  public List<String> examples() {
    return List.of("pp payments --per year", "pp payments --from 2024-12-31 --per-security");
  }

  @Override
  public Set<String> flags() {
    return Set.of("per-security");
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
    final var result = PaymentsReport.compute(client, select, from, to,
        Periods.Split.parse(args.option(Common.PER).orElse(null), "--per"));
    if (format == Common.Format.JSON) {
      Json.print(context.out(), result);
    } else {
      PaymentsReport.print(result, context.out(), NumberStyle.DEFAULT, args.flag("per-security"));
    }
    return ExitCode.OK;
  }
}
