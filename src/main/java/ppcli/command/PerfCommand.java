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

/** {@code pp perf <xml> <filter|group>}: TTWROR, IRR and the gain breakdown of a selection, per period. */
public final class PerfCommand implements Command {

  @Override
  public String name() {
    return "perf";
  }

  @Override
  public String synopsis() {
    return "<xml> <filter|group> [--from d] [--to d] [--by year|quarter|month|account|security] [--json] [--precise]";
  }

  @Override
  public String description() {
    return "performance of matching accounts or of a group: gain, TTWROR and IRR, over a range or per year/quarter/month";
  }

  @Override
  public String details() {
    return """
        Same engine and definitions as the app's Reports -> Performance with the same filter: start and end value,
        net transfers (money brought in or taken out, see pp flows), earnings (dividends and interest), fees,
        taxes, absolute gain, true time-weighted return (TTWROR) and internal rate of return (IRR, annualized).
        Default range: the day before the first transaction of the selection .. today. --by splits it into calendar years, quarters or months
        (the value at the previous 31 December is the opening value); the total line is computed on the whole
        range, not chained from the periods. TTWROR p.a. is shown for ranges of a year or more. Rates are
        fractions in JSON (0.0912 = 9.12%). Warnings from PP (missing prices) go to stderr.
        --by account   one row per selected account over the whole range, each on its own (a securities account's
                       buys and sells are then flows), then the whole selection
        --by security  one row per security traded in a selected securities account, as PP's performance of that
                       security (buys and sells are its flows, dividends its earnings), then the whole selection
        A warning goes to stderr when the net of pp flows for the same selection and range differs from the
        transfers (then pp flows does not explain the contributions PP sees).""";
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
    final var by = args.option("by").orElse(null);
    final var result = PerformanceReport.Breakdown.parse(by)
        .map(b -> PerformanceReport.computeBy(client, select, from, to, b))
        .orElseGet(() -> PerformanceReport.compute(client, select, from, to,
            Periods.Split.parse(by, "--by (or account, security)")));
    if (args.flag("json")) {
      Json.print(context.out(), result);
    } else {
      PerformanceReport.print(result, context.out(), NumberStyle.of(args.flag("precise")));
    }
    result.warnings().forEach(w -> context.err().println("warning: " + w));
    final var flows = ExternalFlows.compute(client, select, from, to, Periods.Split.NONE).total().net();
    if (flows.compareTo(result.total().transfers()) != 0) {
      context.err().println("warning: pp flows nets " + flows + " but PP's transfers are " + result.total().transfers()
          + " (" + flows.subtract(result.total().transfers()) + " not explained by the listed flows)");
    }
    return ExitCode.OK;
  }
}
