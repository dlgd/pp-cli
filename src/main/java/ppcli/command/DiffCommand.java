// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import ppcli.analysis.ClientDiff;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.Json;
import ppcli.portfolio.PortfolioFiles;

/**
 * {@code pp diff [before.xml] <after.xml>}: differences by UUID and cross-entry integrity of the newer file; the
 * older file is the portfolio file unless given.
 */
public final class DiffCommand implements Command {

  @Override
  public String name() {
    return "diff";
  }

  @Override
  public Section section() {
    return Section.CHANGE;
  }

  @Override
  public String synopsis() {
    return "[<before.xml>] <after.xml> [options]";
  }

  @Override
  public String description() {
    return "differences between two files by UUID, and a check of the cross-entries of the newer one";
  }

  @Override
  public String details() {
    return """
        Compares transactions, filters, securities, quotes, attributes and taxonomies by UUID: + added, - removed,
        ~ changed. Then checks that every buy, sell and transfer of <after.xml> still has its cross-entry.

        Arguments:
          <before.xml>           the older file (default: the portfolio file of -f or PP_FILE)
          <after.xml>            the newer file, e.g. the -o output of pp apply

        Options:
          --brief                counts per kind of change instead of every line
          --format table|json    output format (default table)
        """.stripTrailing();
  }

  @Override
  public List<String> examples() {
    return List.of("pp diff new.xml", "pp diff old.xml new.xml --brief");
  }

  @Override
  public Set<String> flags() {
    return Set.of("brief");
  }

  @Override
  public Set<String> options() {
    return Set.of(Common.FORMAT);
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(2);
    final var format = Common.format(args, Common.Format.JSON);
    final var given = args.positionalsFrom(0);
    if (given.isEmpty()) {
      throw CliException.usage("missing argument <after.xml>");
    }
    final var beforePath = given.size() == 2 ? Path.of(given.getFirst()) : Common.file(args, context);
    final var before = PortfolioFiles.load(beforePath);
    final var after = PortfolioFiles.load(Path.of(given.getLast()));
    final var diff = ClientDiff.compare(before, after);
    if (format == Common.Format.JSON) {
      Json.print(context.out(), diff);
    } else {
      diff.print(context.out(), args.flag("brief"));
    }
    return ExitCode.OK;
  }
}
