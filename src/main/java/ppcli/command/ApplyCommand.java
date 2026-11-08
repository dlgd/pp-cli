// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import ppcli.analysis.StatementOfAssets;
import ppcli.changes.ChangeApplier;
import ppcli.changes.ChangeCsv;
import ppcli.changes.ChangeType;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.NumberStyle;
import ppcli.portfolio.CrossEntries;
import ppcli.portfolio.Labels;
import ppcli.portfolio.PortfolioFiles;

/**
 * {@code pp apply <changes.csv> -o <out.xml>}: applies a changes CSV to a copy of the portfolio file. Atomic (any
 * invalid row aborts before anything is written), never writes the portfolio file itself, and re-checks
 * cross-entries on the saved copy.
 */
public final class ApplyCommand implements Command {

  @Override
  public String name() {
    return "apply";
  }

  @Override
  public Section section() {
    return Section.CHANGE;
  }

  @Override
  public String synopsis() {
    return "<changes.csv> -o <out.xml> [options]";
  }

  @Override
  public String description() {
    return "apply a changes CSV to a copy of the portfolio file";
  }

  @Override
  public String details() {
    return """
        Reads the portfolio file (-f), applies every row of the changes CSV and writes the result to -o; the
        portfolio file itself is never written (see pp promote). The run is atomic: the first invalid row aborts
        with its line number and nothing is written. Format of the CSV: docs/changes-csv.md.

        CSV columns (any order, missing ones empty): Type, Cash Account, Securities Account, Offset Account,
          Filter, Date, Security Name, ISIN, Ticker Symbol, Shares, Value, Fees, Taxes, Note, Quote Feed, Target
        Types: Account Portfolio SetAccount Buy Sell Deposit Removal Interest Fees Taxes FeeRefund TaxRefund
          Dividend DeliveryIn DeliveryOut TransferCash TransferSecurity Filter SetFilter Quote DeleteQuote Split
          Security SetSecurity SetClassification Edit Delete

        Arguments:
          <changes.csv>          the changes to apply

        Options:
          -o, --output <out.xml>  the copy to write (must differ from the portfolio file)
          -n, --dry-run          validate and show the resulting balances of touched accounts, write nothing
          -y, --yes              confirm Edit, Delete, Split and DeleteQuote rows (without it, a CSV containing
                                 them is only a dry run)
          --allow-duplicates     skip the guard against transactions identical to existing ones, and the guard
                                 against booking a split twice
          --currency <code>      currency of new securities without one in the Note column (default: the base
                                 currency)
        """.stripTrailing();
  }

  @Override
  public List<String> examples() {
    return List.of(
        "pp apply changes.csv -o new.xml --dry-run",
        "pp apply changes.csv -o new.xml",
        "pp apply fixes.csv -o new.xml --yes");
  }

  @Override
  public Set<String> flags() {
    return Set.of("dry-run", "yes", "allow-duplicates");
  }

  @Override
  public Set<String> options() {
    return Set.of("currency", Common.OUTPUT);
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(1);
    final var csv = Path.of(args.positional(0, "changes.csv"));
    final var in = Common.file(args, context);
    final var out = Common.output(args, in);

    final var client = PortfolioFiles.load(in);
    final var rows = ChangeCsv.read(csv);
    ChangeCsv.deprecations(rows).forEach(w -> context.err().println("warning: " + w));
    final var destructive = rows.stream()
        .anyMatch(r -> ChangeType.fromLabel(r.get(ChangeCsv.TYPE)).map(ChangeType::isDestructive).orElse(false));
    final var unconfirmed = destructive && !args.flag("yes");
    final var options = new ChangeApplier.Options(args.flag("allow-duplicates"), args.option("currency").orElse(null));
    final var result = new ChangeApplier(client, options).applyAll(csv.getFileName().toString(), rows);
    result.log().forEach(context.out()::println);

    if (args.flag("dry-run") || unconfirmed) {
      final var today = context.today();
      final var dates = new ArrayList<LocalDate>();
      result.lastDate().filter(d -> d.isBefore(today)).ifPresent(dates::add);
      dates.add(result.lastDate().filter(d -> d.isAfter(today)).orElse(today));
      if (!result.touched().isEmpty()) {
        context.out().println("-- resulting balances of touched accounts:");
        final var touched = StatementOfAssets.compute(client, o -> result.touched().contains(Labels.owner(o)), dates);
        StatementOfAssets.print(touched, context.out(), NumberStyle.DEFAULT);
      }
      context.out().println((unconfirmed && !args.flag("dry-run")
          ? "DRY RUN (Edit/Delete/Split/DeleteQuote rows need --yes): " : "DRY RUN: ")
          + rows.size() + " rows validated, nothing written");
      return ExitCode.OK;
    }

    PortfolioFiles.save(client, out, reloaded -> {
      final var mismatches = CrossEntries.mismatches(reloaded);
      if (!mismatches.isEmpty()) {
        throw CliException.abort(mismatches.size() + " cross-entry mismatches after apply, nothing written:\n  "
            + String.join("\n  ", mismatches.stream().map(CrossEntries.Mismatch::describe).toList()));
      }
    });
    context.out().println("applied " + rows.size() + " rows -> " + out);
    return ExitCode.OK;
  }
}
