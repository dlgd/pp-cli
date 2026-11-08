// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.nio.file.Path;
import java.util.Set;
import ppcli.analysis.SecurityList;
import ppcli.cli.Args;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.Json;
import ppcli.output.NumberStyle;
import ppcli.portfolio.NameFilter;
import ppcli.portfolio.PortfolioFiles;
import ppcli.portfolio.Valuation;

/** {@code pp securities <xml> [filter]}: identifiers, feed and stored price range per security. */
public final class SecuritiesCommand implements Command {

  @Override
  public String name() {
    return "securities";
  }

  @Override
  public String synopsis() {
    return "<xml> [filter] [--held] [--attributes] [--json] [--precise]";
  }

  @Override
  public String description() {
    return "securities with ISIN, ticker, feed and price range; --held: only held ones, with shares";
  }

  @Override
  public String details() {
    return """
        --held        only securities held today, with their shares (all securities accounts)
        --attributes  add the security attributes (TER, fees, vendor, custom ones; logos left out), keyed by id for
                      PP's built-in types (ter, managementFee, acquisitionFee, aum, vendor) and by name for
                      user-defined ones. In JSON, percentages are fractions (0.0029 = 0.29%).""";
  }

  @Override
  public Set<String> flags() {
    return Set.of("json", "held", "attributes", "precise");
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(2);
    final var client = PortfolioFiles.load(Path.of(args.positional(0, "xml")));
    final var filter = NameFilter.parse(args.optionalPositional(1).orElse(null));
    final var held = args.flag("held")
        ? Valuation.heldShares(client, Valuation.converter(client), context.today(), NameFilter.ALL)
        : null;
    final var entries = SecurityList.list(client, filter, held, args.flag("attributes"));
    if (args.flag("json")) {
      Json.print(context.out(), entries);
    } else {
      SecurityList.print(entries, context.out(), NumberStyle.of(args.flag("precise")), held != null, client);
    }
    return ExitCode.OK;
  }
}
