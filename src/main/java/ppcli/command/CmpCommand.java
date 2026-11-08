// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.nio.file.Path;
import java.util.Set;
import ppcli.analysis.ClientDiff;
import ppcli.cli.Args;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.Json;
import ppcli.portfolio.PortfolioFiles;

/** {@code pp cmp <before.xml> <after.xml>}: differences by UUID and cross-entry integrity of the newer file. */
public final class CmpCommand implements Command {

  @Override
  public String name() {
    return "cmp";
  }

  @Override
  public String synopsis() {
    return "<before.xml> <after.xml> [--brief] [--json]";
  }

  @Override
  public String description() {
    return "diff two files by UUID (transactions, groups, securities, prices) and check cross-entries of <after>";
  }

  @Override
  public Set<String> flags() {
    return Set.of("brief", "json");
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(2);
    final var before = PortfolioFiles.load(Path.of(args.positional(0, "before.xml")));
    final var after = PortfolioFiles.load(Path.of(args.positional(1, "after.xml")));
    final var diff = ClientDiff.compare(before, after);
    if (args.flag("json")) {
      Json.print(context.out(), diff);
    } else {
      diff.print(context.out(), args.flag("brief"));
    }
    return ExitCode.OK;
  }
}
