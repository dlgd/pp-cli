// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Set;
import ppcli.analysis.TransactionList;
import ppcli.cli.Args;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.Json;
import ppcli.output.NumberStyle;
import ppcli.portfolio.NameFilter;
import ppcli.portfolio.PortfolioFiles;

/** {@code pp txns <xml> <filter>}: transactions of matching accounts with their UUIDs. */
public final class TxnsCommand implements Command {

  @Override
  public String name() {
    return "txns";
  }

  @Override
  public String synopsis() {
    return "<xml> <filter> [--from d] [--to d] [--security s] [--json] [--precise]";
  }

  @Override
  public String description() {
    return "transactions of matching accounts, sorted by date, with UUIDs (targets of Edit/Delete rows)";
  }

  @Override
  public Set<String> flags() {
    return Set.of("json", "precise");
  }

  @Override
  public Set<String> options() {
    return Set.of("from", "to", "security");
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(2);
    final var client = PortfolioFiles.load(Path.of(args.positional(0, "xml")));
    final var query = new TransactionList.Query(
        NameFilter.parse(args.positional(1, "filter")),
        args.dateOption("from").orElse(LocalDate.MIN),
        args.dateOption("to").orElse(LocalDate.MAX),
        NameFilter.parse(args.option("security").orElse(null)));
    final var entries = TransactionList.list(client, query);
    if (args.flag("json")) {
      Json.print(context.out(), entries);
    } else {
      TransactionList.print(entries, context.out(), NumberStyle.of(args.flag("precise")));
    }
    return ExitCode.OK;
  }
}
