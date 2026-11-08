// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.util.List;
import java.util.Set;
import ppcli.analysis.SecurityList;
import ppcli.cli.Args;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.Json;
import ppcli.output.NumberStyle;
import ppcli.portfolio.NameMatch;
import ppcli.portfolio.Valuation;

/** {@code pp securities [securities]}: securities with ISIN, ticker symbol, quote feed and quote range. */
public final class SecuritiesCommand implements Command {

  @Override
  public String name() {
    return "securities";
  }

  @Override
  public Section section() {
    return Section.INSPECT;
  }

  @Override
  public String synopsis() {
    return "[<securities>] [options]";
  }

  @Override
  public String description() {
    return "securities with ISIN, ticker symbol, quote feed and the range of their historical quotes";
  }

  @Override
  public String details() {
    return """
        Arguments:
          <securities>           comma-separated texts matched (case-insensitive) against security names, ISINs
                                 and ticker symbols (default: all securities)

        Options:
          --held                 only securities held today (in any securities account), with their shares
          --attributes           add the security attributes (TER, fees, vendor, user-defined ones; logos left
                                 out), keyed by id for PP's built-in types (ter, managementFee, acquisitionFee, aum,
                                 vendor) and by name for user-defined ones. In JSON, percentages are fractions
                                 (0.0029 = 0.29%)
          --format table|json    output format (default table)
          --precise              show shares and quotes with all their decimals
        """.stripTrailing();
  }

  @Override
  public List<String> examples() {
    return List.of("pp securities --held", "pp securities IE00B4L5Y983 --attributes");
  }

  @Override
  public Set<String> flags() {
    return Set.of("held", "attributes", "precise");
  }

  @Override
  public Set<String> options() {
    return Set.of(Common.FORMAT);
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(1);
    final var format = Common.format(args, Common.Format.JSON);
    final var client = Common.load(args, context);
    final var match = NameMatch.parse(args.optionalPositional(0).orElse(null));
    final var held = args.flag("held")
        ? Valuation.heldShares(client, Valuation.converter(client), context.today(), NameMatch.ALL)
        : null;
    final var entries = SecurityList.list(client, match, held, args.flag("attributes"));
    if (format == Common.Format.JSON) {
      Json.print(context.out(), entries);
    } else {
      SecurityList.print(entries, context.out(), NumberStyle.of(args.flag("precise")), held != null, client);
    }
    return ExitCode.OK;
  }
}
