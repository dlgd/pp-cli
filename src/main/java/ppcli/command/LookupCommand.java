// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BiFunction;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.feed.YahooLookup;
import ppcli.output.Json;
import ppcli.output.TextTable;
import ppcli.portfolio.Labels;

/** {@code pp lookup <ISIN|name> ...}: finds Yahoo ticker symbols. */
public final class LookupCommand implements Command {
  private final BiFunction<String, Boolean, List<YahooLookup.Hit>> search;

  /** Searches Yahoo. */
  public LookupCommand() {
    this(YahooLookup::search);
  }

  /** Searches with {@code search} (tests): query and {@code --check} to hits. */
  LookupCommand(final BiFunction<String, Boolean, List<YahooLookup.Hit>> search) {
    this.search = search;
  }

  /**
   * Hits of one query (JSON output).
   *
   * @param query the query
   * @param results the hits
   */
  public record QueryResult(String query, List<YahooLookup.Hit> results) {}

  @Override
  public String name() {
    return "lookup";
  }

  @Override
  public String synopsis() {
    return "<ISIN|name> ... [--check] [--json]";
  }

  @Override
  public String description() {
    return "search Yahoo for quote tickers; --check also fetches the history and last closes";
  }

  @Override
  public String details() {
    return """
        --check  fetch each ticker's daily history through PP's Yahoo feed and show its size and last closes.
                 Tickers with a history come first; a ticker returning at most one price is marked latest-only
                 (Yahoo only has the latest quote: PP and pp backfill would get no history from it) and warned
                 about on stderr.""";
  }

  @Override
  public Set<String> flags() {
    return Set.of("json", "check");
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    final var queries = args.positionalsFrom(0);
    if (queries.isEmpty()) {
      throw CliException.usage("missing argument <ISIN|name>");
    }
    final var results = new ArrayList<QueryResult>();
    for (final var query : queries) {
      final var hits = search.apply(query, args.flag("check"));
      results.add(new QueryResult(query, hits));
      if (args.flag("json")) {
        continue;
      }
      context.out().println("== " + query + (hits.isEmpty() ? ": no result" : ""));
      final var table = TextTable.indented("  ")
          .left("symbol").left("name").left("exchange").left("type").left("currency").left("history")
          .left("closes");
      hits.forEach(h -> table.row(h.symbol(), Labels.orEmpty(h.name()), Labels.orEmpty(h.exchange()),
          Labels.orEmpty(h.type()), Labels.orEmpty(h.currency()), history(h),
          h.closes() == null ? "" : String.join(" ", h.closes())));
      table.print(context.out(), false);
      final var latestOnly = hits.stream().filter(YahooLookup.Hit::latestOnly).map(YahooLookup.Hit::symbol).toList();
      if (!latestOnly.isEmpty()) {
        context.err().println("warning: " + query + ": " + String.join(", ", latestOnly)
            + (latestOnly.size() == 1 ? " returns" : " return") + " only the latest quote, no daily history");
      }
    }
    if (args.flag("json")) {
      Json.print(context.out(), results);
    }
    return ExitCode.OK;
  }

  private static String history(final YahooLookup.Hit hit) {
    if (hit.latestOnly()) {
      return "latest-only";
    }
    return hit.prices() == null ? "" : hit.prices() + " prices";
  }
}
