// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.nio.file.Path;
import java.util.Set;
import ppcli.analysis.Allocation;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.Json;
import ppcli.output.NumberStyle;
import ppcli.portfolio.NameFilter;
import ppcli.portfolio.PortfolioFiles;
import ppcli.portfolio.Resolver;

/** {@code pp alloc <xml> [filter] --taxonomy <name>}: value and weight per category of a taxonomy. */
public final class AllocCommand implements Command {

  @Override
  public String name() {
    return "alloc";
  }

  @Override
  public String synopsis() {
    return "<xml> [filter] --taxonomy <name|id> [--date d] [--unassigned [--as-changes]] [--json]";
  }

  @Override
  public String description() {
    return "value and weight per category of a PP taxonomy (e.g. \"Asset Classes\") at a date (default today)";
  }

  @Override
  public String details() {
    return """
        Groups the matching deposit accounts and securities accounts (all with an empty filter) by the top-level
        categories of the taxonomy, with PP's own grouping (as in the app's asset allocation chart): cash accounts
        count under the category they are assigned to, partial assignments split a line's value ("assigned").
        Values not assigned to any category go to (unassigned), with a warning on stderr.
        --taxonomy  exact name (case-insensitive) or id; among taxonomies sharing a name, only those with
                    assignments are considered.
        Prints each category's lines with the price date used, then the count of lines per price date.
        --unassigned  only the lines not (fully) assigned, largest first, with their total
        --as-changes  with --unassigned: them as SetClassification rows of a changes CSV, the taxonomy given by id
                      and the category left empty to fill in (a partly assigned line gets the missing weight)""";
  }

  @Override
  public Set<String> flags() {
    return Set.of("json", "unassigned", "as-changes");
  }

  @Override
  public Set<String> options() {
    return Set.of("taxonomy", "date");
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(2);
    final var client = PortfolioFiles.load(Path.of(args.positional(0, "xml")));
    final var filterText = args.optionalPositional(1).orElse(null);
    final var filter = NameFilter.parse(filterText);
    final var taxonomy = Resolver.taxonomy(client,
        args.option("taxonomy").orElseThrow(() -> CliException.usage("missing --taxonomy <name>")));
    final var date = args.dateOption("date").orElse(context.today());
    final var matches = client.getAccounts().stream().anyMatch(a -> filter.test(a.getName()))
        || client.getPortfolios().stream().anyMatch(p -> filter.test(p.getName()));
    if (!matches) {
      throw CliException.abort("filter '" + filterText + "' matches no account or securities account");
    }
    if (args.flag("as-changes") && (!args.flag("unassigned") || args.flag("json"))) {
      throw CliException.usage("--as-changes needs --unassigned and excludes --json");
    }
    final var result = Allocation.compute(client, taxonomy, filter, date);
    if (args.flag("as-changes")) {
      Allocation.printUnassignedChanges(result, context.out());
    } else if (args.flag("json")) {
      Json.print(context.out(), args.flag("unassigned") ? result.unassigned() : result);
    } else if (args.flag("unassigned")) {
      Allocation.printUnassigned(result, context.out(), NumberStyle.DEFAULT);
    } else {
      Allocation.print(result, context.out(), NumberStyle.DEFAULT);
    }
    if (!args.flag("unassigned")) {
      Allocation.warnings(result).forEach(w -> context.err().println("warning: " + w));
    }
    return ExitCode.OK;
  }
}
