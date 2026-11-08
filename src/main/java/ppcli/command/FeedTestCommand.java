// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Set;
import name.abuchen.portfolio.online.QuoteFeed;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.feed.FeedProbe;
import ppcli.output.Json;
import ppcli.output.NumberStyle;
import ppcli.portfolio.Labels;
import ppcli.portfolio.NameFilter;
import ppcli.portfolio.PortfolioFiles;
import ppcli.portfolio.Valuation;

/** {@code pp feed-test <xml> [filter]}: calls PP's quote feeds for matching securities. Never writes. */
public final class FeedTestCommand implements Command {
  /** Pause between two online calls. */
  static final Duration PAUSE = Duration.ofMillis(300);

  @Override
  public String name() {
    return "feed-test";
  }

  @Override
  public String synopsis() {
    return "<xml> [filter] [--held] [--json]";
  }

  @Override
  public String description() {
    return "fetch quotes with PP's feeds for matching securities (never writes); --held: only held ones";
  }

  @Override
  public Set<String> flags() {
    return Set.of("json", "held");
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(2);
    final var client = PortfolioFiles.load(Path.of(args.positional(0, "xml")));
    final var filter = NameFilter.parse(args.optionalPositional(1).orElse(null));
    final var held = args.flag("held")
        ? Valuation.heldShares(client, Valuation.converter(client), context.today(), NameFilter.ALL).keySet()
        : null;
    final var securities = client.getSecurities().stream()
        .filter(s -> filter.testAny(s.getName(), s.getIsin(), s.getTickerSymbol()))
        .filter(s -> held == null || held.contains(s))
        .filter(s -> s.getFeed() != null && !QuoteFeed.MANUAL.equals(s.getFeed()))
        .toList();
    if (securities.isEmpty()) {
      throw CliException.abort("no matching security with an online feed");
    }
    final var json = args.flag("json");
    final var results = new FeedProbe(PAUSE).probeAll(securities, r -> {
      if (!json) {
        printLine(r, context.out());
      }
    });
    if (json) {
      Json.print(context.out(), results);
    } else {
      context.out().println(results.stream().filter(FeedProbe.Result::ok).count() + "/" + results.size() + " feeds OK");
    }
    return ExitCode.OK;
  }

  /** One line per probed security, e.g. {@code OK   name ticker YAHOO hist=20 [first .. last price] latest=…}. */
  static void printLine(final FeedProbe.Result r, final PrintStream out) {
    final var style = NumberStyle.DEFAULT;
    out.printf("%-4s %-50s %-14s %-8s hist=%s [%s .. %s %s] latest=%s%s\n",
        r.ok() ? "OK" : "FAIL", r.security(), Labels.orEmpty(r.ticker()), r.feed(), r.count(),
        r.firstDate() == null ? "" : r.firstDate(), r.lastDate() == null ? "" : r.lastDate(),
        r.lastPrice() == null ? "" : style.price(r.lastPrice()),
        r.latestDate() == null ? "-" : r.latestDate() + " " + style.price(r.latestPrice()),
        r.errors().isEmpty() ? "" : "  errors=" + r.errors());
  }
}
