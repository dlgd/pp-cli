// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.nio.file.Path;
import java.util.Set;
import ppcli.analysis.GroupList;
import ppcli.cli.Args;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.Json;
import ppcli.portfolio.PortfolioFiles;

/** {@code pp groups <xml>}: PP's groups of accounts (custom filters) with their members. */
public final class GroupsCommand implements Command {

  @Override
  public String name() {
    return "groups";
  }

  @Override
  public String synopsis() {
    return "<xml> [--json]";
  }

  @Override
  public String description() {
    return "groups of accounts (PP's custom filters) in menu order, with their members";
  }

  @Override
  public String details() {
    return """
        Lists each group under the trimmed name pp report, perf, flows, income, risk and --liquidity take, then its
        members in stored order: ACCOUNT (deposit account) or PORTFOLIO (securities account), trimmed name, and the
        weight when it is not 100%. A member whose account no longer exists is shown as MISSING with its UUID (PP
        ignores it). In JSON, weights are fractions (0.5 = 50%) and null for 100%.""";
  }

  @Override
  public Set<String> flags() {
    return Set.of("json");
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(1);
    final var client = PortfolioFiles.load(Path.of(args.positional(0, "xml")));
    final var groups = GroupList.list(client);
    if (args.flag("json")) {
      Json.print(context.out(), groups);
    } else {
      GroupList.print(groups, context.out());
    }
    return ExitCode.OK;
  }
}
