// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.util.List;
import java.util.Set;
import ppcli.analysis.TaxonomyReport;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.Json;
import ppcli.output.NumberStyle;
import ppcli.portfolio.Resolver;

/** {@code pp taxonomy <name|id>}: value and weight per category of a PP taxonomy. */
public final class TaxonomyCommand implements Command {

  @Override
  public String name() {
    return "taxonomy";
  }

  @Override
  public Section section() {
    return Section.INSPECT;
  }

  @Override
  public String synopsis() {
    return "<taxonomy> [options]";
  }

  @Override
  public String description() {
    return "value and weight per category of a PP taxonomy (e.g. Asset Allocation) at a date";
  }

  @Override
  public String details() {
    return """
        Groups the selected deposit and securities accounts by the top-level categories of the taxonomy, as the
        app's taxonomy charts do: deposit accounts count under the category they are assigned to, partial
        assignments split a line's value. Values assigned to no category go to (without classification), with a
        warning on stderr. Prints each category's lines with the date of the quote used, then the count of lines
        per quote date.

        Arguments:
          <taxonomy>             exact name (case-insensitive) or id; among taxonomies sharing a name, only those
                                 with assignments are considered

        Options:
        """ + Common.SELECTION_HELP + """
          --date <date>          valuation date (default today)
          --without-classification  only the lines not (fully) assigned to a category, largest first, with their
                                 total
          --format table|json|changes  output format (default table); changes (with --without-classification): the
                                 lines as SetClassification rows of a changes CSV, the taxonomy given by id and
                                 the category left empty to fill in (a partly assigned line gets the missing weight)
        """.stripTrailing();
  }

  @Override
  public List<String> examples() {
    return List.of(
        "pp taxonomy \"Asset Allocation\"",
        "pp taxonomy \"Asset Allocation\" --without-classification --format changes > classify.csv");
  }

  @Override
  public Set<String> flags() {
    return Set.of("without-classification");
  }

  @Override
  public Set<String> options() {
    return Common.with(Common.SELECTION, "date", Common.FORMAT);
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(1);
    final var format = Common.format(args, Common.Format.JSON, Common.Format.CHANGES);
    if (format == Common.Format.CHANGES && !args.flag("without-classification")) {
      throw CliException.usage("--format changes needs --without-classification");
    }
    final var client = Common.load(args, context);
    final var taxonomy = Resolver.taxonomy(client, args.positional(0, "taxonomy"));
    final var select = Common.select(args, client).names();
    final var date = args.dateOption("date").orElse(context.today());
    final var result = TaxonomyReport.compute(client, taxonomy, select, date);
    switch (format) {
      case CHANGES -> TaxonomyReport.printWithoutClassificationChanges(result, context.out());
      case JSON -> Json.print(context.out(), args.flag("without-classification") ? result.withoutClassification() : result);
      default -> {
        if (args.flag("without-classification")) {
          TaxonomyReport.printWithoutClassification(result, context.out(), NumberStyle.DEFAULT);
        } else {
          TaxonomyReport.print(result, context.out(), NumberStyle.DEFAULT);
        }
      }
    }
    if (!args.flag("without-classification")) {
      TaxonomyReport.warnings(result).forEach(w -> context.err().println("warning: " + w));
    }
    return ExitCode.OK;
  }
}
