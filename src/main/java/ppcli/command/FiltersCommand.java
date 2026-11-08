// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.util.List;
import java.util.Set;
import ppcli.analysis.FilterList;
import ppcli.cli.Args;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.Json;

/** {@code pp filters}: PP's filters (named sets of accounts) with their members. */
public final class FiltersCommand implements Command {

  @Override
  public String name() {
    return "filters";
  }

  @Override
  public Section section() {
    return Section.INSPECT;
  }

  @Override
  public String synopsis() {
    return "[options]";
  }

  @Override
  public String description() {
    return "PP's filters (the Filter menu of the app) in menu order, with their members";
  }

  @Override
  public String details() {
    return """
        Lists each filter under the trimmed name that --filter and --liquidity take, then its members in stored
        order: DEPOSIT ACCOUNT or SECURITIES ACCOUNT, trimmed name, and the weight when it is not 100%. A member
        whose account no longer exists is shown as MISSING with its UUID (PP ignores it). In JSON, weights are
        fractions (0.5 = 50%) and null for 100%.

        Options:
          --format table|json    output format (default table)
        """.stripTrailing();
  }

  @Override
  public List<String> examples() {
    return List.of("pp filters");
  }

  @Override
  public Set<String> options() {
    return Set.of(Common.FORMAT);
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(0);
    final var format = Common.format(args, Common.Format.JSON);
    final var filters = FilterList.list(Common.load(args, context));
    if (format == Common.Format.JSON) {
      Json.print(context.out(), filters);
    } else {
      FilterList.print(filters, context.out());
    }
    return ExitCode.OK;
  }
}
