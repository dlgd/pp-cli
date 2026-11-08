// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Set;
import ppcli.analysis.BalanceReport;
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
 * {@code pp apply <in.xml> <out.xml> <changes.csv>}: applies a changes CSV to a copy. Atomic (any invalid row aborts
 * before anything is written), never writes {@code <in.xml>}, and re-checks cross-entries on the saved file.
 */
public final class ApplyCommand implements Command {

  @Override
  public String name() {
    return "apply";
  }

  @Override
  public String synopsis() {
    return "<in.xml> <out.xml> <changes.csv> [--dry-run] [--yes] [--allow-duplicates] [--currency CUR]";
  }

  @Override
  public String description() {
    return "apply a changes CSV to a copy of the file (see docs/changes-csv.md)";
  }

  @Override
  public String details() {
    return """
        CSV columns: %s
        Types: Account Portfolio Buy Sell Deposit Removal Interest Fees Taxes FeeRefund TaxRefund Dividend
               DeliveryIn DeliveryOut TransferCash TransferSecurity Group SetGroup Price DeletePrice Split Security
               SetSecurity Edit Delete
        Account: Owner = name, Note = currency (default: base currency); Portfolio: Owner = name, Cash = reference
               account. Both run before every other row, so one CSV can open an account and fill it
        Split: Date = ex-date, security, Value = ratio new:old (100:1, 1:10 reverse; a bare 100 means 100:1);
               scales shares and earlier prices like PP's stock split wizard
        Group: Owner = group name, Target = members (name;name), optional Note = after=<group>; SetGroup: Owner =
               group, Target = add=name;name;remove=name;name. Groups are PP's custom filters
        DeletePrice: security and Date (that price must exist), or Target = from=d;to=d (inclusive, either bound
               optional) to delete every price in the range
        --dry-run          validate and show the resulting balances of touched accounts, write nothing
        --yes              confirm Edit/Delete/Split/DeletePrice rows (without it, a CSV containing them is only a dry run)
        --allow-duplicates skip the guard against transactions identical to existing ones, and the guard against
                           booking a split twice
        --currency CUR     currency of new securities without one in the Note column (default: base currency)"""
        .formatted(String.join(",", ChangeCsv.COLUMNS));
  }

  @Override
  public Set<String> flags() {
    return Set.of("dry-run", "yes", "allow-duplicates");
  }

  @Override
  public Set<String> options() {
    return Set.of("currency");
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(3);
    final var in = Path.of(args.positional(0, "in.xml"));
    final var out = Path.of(args.positional(1, "out.xml"));
    final var csv = Path.of(args.positional(2, "changes.csv"));
    if (!out.getFileName().toString().endsWith(".xml")) {
      throw CliException.usage("<out.xml> must end in .xml");
    }
    if (PortfolioFiles.sameFile(in, out)) {
      throw CliException.abort("<out.xml> must differ from <in.xml>");
    }

    final var client = PortfolioFiles.load(in);
    final var rows = ChangeCsv.read(csv);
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
        final var touched = BalanceReport.compute(client, o -> result.touched().contains(Labels.owner(o)), dates);
        BalanceReport.print(touched, context.out(), NumberStyle.DEFAULT);
      }
      context.out().println((unconfirmed && !args.flag("dry-run")
          ? "DRY RUN (Edit/Delete/Split/DeletePrice rows need --yes): " : "DRY RUN: ")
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
