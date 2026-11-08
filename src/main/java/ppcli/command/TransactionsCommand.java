// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import ppcli.analysis.TransactionList;
import ppcli.cli.Args;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.Json;
import ppcli.output.NumberStyle;
import ppcli.portfolio.NameMatch;

/** {@code pp transactions}: transactions of the selected accounts with their UUIDs. */
public final class TransactionsCommand implements Command {

  @Override
  public String name() {
    return "transactions";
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
    return "transactions of the selected accounts, sorted by date, with their UUIDs";
  }

  @Override
  public String details() {
    return """
        One line per transaction: date, account, type, security, shares, amount, note and UUID. The UUID is what
        Edit and Delete rows of a changes CSV (pp apply) refer to; a buy, sell or transfer has one per side.

        Options:
        """ + Common.SELECTION_HELP + """
          --from <date>          only transactions on or after this date
          --to <date>            only transactions on or before this date
          --securities <text,...>  only transactions of securities whose name contains one of the texts
          --format table|json    output format (default table)
          --precise              show shares with all their decimals
        """.stripTrailing();
  }

  @Override
  public List<String> examples() {
    return List.of(
        "pp transactions --accounts \"Broker\" --from 2025-01-01",
        "pp transactions --securities \"MSCI World\" --format json");
  }

  @Override
  public Set<String> flags() {
    return Set.of("precise");
  }

  @Override
  public Set<String> options() {
    return Common.with(Common.SELECTION, "from", "to", "securities", Common.FORMAT);
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(0);
    final var format = Common.format(args, Common.Format.JSON);
    final var client = Common.load(args, context);
    final var query = new TransactionList.Query(
        Common.select(args, client).names(),
        args.dateOption("from").orElse(LocalDate.MIN),
        args.dateOption("to").orElse(LocalDate.MAX),
        NameMatch.parse(args.option("securities").orElse(null)));
    final var entries = TransactionList.list(client, query);
    if (format == Common.Format.JSON) {
      Json.print(context.out(), entries);
    } else {
      TransactionList.print(entries, context.out(), NumberStyle.of(args.flag("precise")));
    }
    return ExitCode.OK;
  }
}
