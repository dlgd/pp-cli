// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.util.List;
import java.util.Set;
import ppcli.analysis.NetDeposits;
import ppcli.analysis.Periods;
import ppcli.analysis.PerformanceReport;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.Json;
import ppcli.output.NumberStyle;

/** {@code pp net-deposits}: the deposits and removals across the boundary of the selected accounts. */
public final class NetDepositsCommand implements Command {

  @Override
  public String name() {
    return "net-deposits";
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
    return "deposits and removals of the selection over a reporting period (PP's Net Deposits)";
  }

  @Override
  public String details() {
    return """
        Lists what crosses the boundary of the selection, the net deposits PP's performance figures use: deposits
        and removals, inbound and outbound deliveries, and transfers, buys and sells whose other side is outside
        the selection. Moves between two selected accounts are internal and not listed. Amounts are signed in the
        base currency (+ in, - out) with the transaction UUID and the other side. Earnings (dividends, interest),
        fees and taxes are not deposits; see pp payments.

        Options:
        """ + Common.SELECTION_HELP + """
          --from <date>          start of the reporting period (default: the day before the first transaction);
                                 like PP, a deposit on that day is part of the opening value
          --to <date>            end of the reporting period (default today)
          --per year|quarter|month  totals per calendar period instead of the list
          --format table|json    output format (default table)
          --precise              show amounts with all their decimals
        """.stripTrailing();
  }

  @Override
  public List<String> examples() {
    return List.of("pp net-deposits --filter \"Retirement\" --per year");
  }

  @Override
  public Set<String> flags() {
    return Set.of("precise");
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
    final var result = NetDeposits.compute(client, select, from, to,
        Periods.Split.parse(args.option(Common.PER).orElse(null), "--per"));
    if (format == Common.Format.JSON) {
      Json.print(context.out(), result);
    } else {
      NetDeposits.print(result, context.out(), NumberStyle.of(args.flag("precise")));
    }
    return ExitCode.OK;
  }
}
