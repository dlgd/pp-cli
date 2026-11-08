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
import ppcli.feed.YahooSearch;
import ppcli.output.Json;
import ppcli.output.TextTable;
import ppcli.portfolio.Labels;

/** {@code pp search <ISIN|name>...}: finds Yahoo ticker symbols. */
public final class SearchCommand implements Command {
  private final BiFunction<String, Boolean, List<YahooSearch.Hit>> search;

  /** Searches Yahoo. */
  public SearchCommand() {
    this(YahooSearch::search);
  }

  /** Searches with {@code search} (tests): query and {@code --check} to hits. */
  SearchCommand(final BiFunction<String, Boolean, List<YahooSearch.Hit>> search) {
    this.search = search;
  }

  /**
   * Hits of one query (JSON output).
   *
   * @param query the query
   * @param results the hits
   */
  public record QueryResult(String query, List<YahooSearch.Hit> results) {}

  @Override
  public String name() {
    return "search";
  }

  @Override
  public Section section() {
    return Section.QUOTES;
  }

  @Override
  public String synopsis() {
    return "<ISIN|name>... [options]";
  }

  @Override
  public String description() {
    return "search Yahoo for ticker symbols, as the app's search for a new security";
  }

  @Override
  public String details() {
    return """
        One table per query: ticker symbol, name, exchange, type and currency of each hit. Does not need the
        portfolio file.

        Options:
          --check                fetch each ticker symbol's daily history through PP's Yahoo quote feed and show
                                 its size and last closes. Ticker symbols with a history come first; one returning
                                 at most one quote is marked latest-only (Yahoo only has the latest quote: PP and
                                 pp backfill would get no history from it) and warned about on stderr
          --format table|json    output format (default table)
        """.stripTrailing();
  }

  @Override
  public List<String> examples() {
    return List.of("pp search IE00B4L5Y983 --check", "pp search \"MSCI World\"");
  }

  @Override
  public boolean usesFile() {
    return false;
  }

  @Override
  public Set<String> flags() {
    return Set.of("check");
  }

  @Override
  public Set<String> options() {
    return Set.of(Common.FORMAT);
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    final var json = Common.format(args, Common.Format.JSON) == Common.Format.JSON;
    final var queries = args.positionalsFrom(0);
    if (queries.isEmpty()) {
      throw CliException.usage("missing argument <ISIN|name>");
    }
    final var results = new ArrayList<QueryResult>();
    for (final var query : queries) {
      final var hits = search.apply(query, args.flag("check"));
      results.add(new QueryResult(query, hits));
      if (json) {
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
      final var latestOnly = hits.stream().filter(YahooSearch.Hit::latestOnly).map(YahooSearch.Hit::symbol).toList();
      if (!latestOnly.isEmpty()) {
        context.err().println("warning: " + query + ": " + String.join(", ", latestOnly)
            + (latestOnly.size() == 1 ? " returns" : " return") + " only the latest quote, no daily history");
      }
    }
    if (json) {
      Json.print(context.out(), results);
    }
    return ExitCode.OK;
  }

  private static String history(final YahooSearch.Hit hit) {
    if (hit.latestOnly()) {
      return "latest-only";
    }
    return hit.quotes() == null ? "" : hit.quotes() + " quotes";
  }
}
