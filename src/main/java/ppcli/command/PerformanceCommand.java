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

/** {@code pp performance}: TTWROR, IRR and the gain breakdown of the selected accounts, per period. */
public final class PerformanceCommand implements Command {

  @Override
  public String name() {
    return "performance";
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
    return "performance over a reporting period: delta, TTWROR and IRR (PP's Performance > Calculation)";
  }

  @Override
  public String details() {
    return """
        Same engine and definitions as the app's Performance view with the same filter: value at the start and at
        the end, net deposits (money brought in or taken out, see pp net-deposits), earnings (dividends and
        interest), fees, taxes, delta (absolute gain), true time-weighted rate of return (TTWROR) and internal rate
        of return (IRR, annualized). TTWROR p.a. is shown for periods of a year or more. Rates are fractions in
        JSON (0.0912 = 9.12%). Warnings from PP (missing quotes) go to stderr, as does a warning when pp
        net-deposits for the same selection and period does not add up to PP's net deposits.

        Options:
        """ + Common.SELECTION_HELP + """
          --from <date>          start of the reporting period (default: the day before the first transaction
                                 of the selection); its end-of-day value is the opening value
          --to <date>            end of the reporting period (default today)
          --per year|quarter|month  one row per calendar period (the value at the previous period end is the
                                 opening value); the total line is computed on the whole period, not chained
          --per account          one row per selected account, each on its own (a securities account's buys and
                                 sells are then deposits and removals), then the whole selection
          --per security         one row per security traded in a selected securities account, as PP's Security
                                 Performance (buys and sells are its deposits, dividends its earnings)
          --format table|json    output format (default table)
          --precise              show amounts with all their decimals
        """.stripTrailing();
  }

  @Override
  public List<String> examples() {
    return List.of(
        "pp performance --filter \"Retirement\" --per year",
        "pp performance --from 2024-12-31 --to 2025-12-31 --per security");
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
    final var per = args.option(Common.PER).orElse(null);
    final var result = PerformanceReport.Breakdown.parse(per)
        .map(b -> PerformanceReport.computeBy(client, select, from, to, b))
        .orElseGet(() -> PerformanceReport.compute(client, select, from, to,
            Periods.Split.parse(per, "--per (or account, security)")));
    if (format == Common.Format.JSON) {
      Json.print(context.out(), result);
    } else {
      PerformanceReport.print(result, context.out(), NumberStyle.of(args.flag("precise")));
    }
    result.warnings().forEach(w -> context.err().println("warning: " + w));
    final var listed = NetDeposits.compute(client, select, from, to, Periods.Split.NONE).total().net();
    final var expected = result.total().netDeposits();
    if (listed.compareTo(expected) != 0) {
      context.err().println("warning: pp net-deposits adds up to " + listed + " but PP's net deposits are "
          + expected + " (" + listed.subtract(expected) + " not explained by the listed deposits and removals)");
    }
    return ExitCode.OK;
  }
}
