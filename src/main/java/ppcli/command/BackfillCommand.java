// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Set;
import name.abuchen.portfolio.online.QuoteFeed;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.feed.Backfill;
import ppcli.feed.FtDownload;
import ppcli.feed.PriceDownload;
import ppcli.portfolio.CrossEntries;
import ppcli.portfolio.NameFilter;
import ppcli.portfolio.PortfolioFiles;

/**
 * {@code pp backfill <in.xml> <out.xml> <security filter>}: downloads the full price history of matching securities
 * from their feed, or from FT Markets with {@code --source ft}, and adds the missing dates to a copy. Atomic, never
 * writes {@code <in.xml>}.
 */
public final class BackfillCommand implements Command {
  /** A range longer than this many days should give more than one price; otherwise the command warns. */
  static final int SHORT_RANGE_DAYS = 7;

  private final PriceDownload.Source source;
  private final FtDownload.Source ft;
  private final Duration pause;

  /** Downloads from the network, pausing between two securities and two FT requests. */
  public BackfillCommand() {
    this(PriceDownload::fetch, FtDownload.network(FeedTestCommand.PAUSE), FeedTestCommand.PAUSE);
  }

  /** Downloads from {@code source} or {@code ft} (tests). */
  BackfillCommand(final PriceDownload.Source source, final FtDownload.Source ft, final Duration pause) {
    this.source = source;
    this.ft = ft;
    this.pause = pause;
  }

  @Override
  public String name() {
    return "backfill";
  }

  @Override
  public String synopsis() {
    return "<in.xml> <out.xml> <security filter> [--source ft] [--from d] [--to d] [--overwrite] [--dry-run]";
  }

  @Override
  public String description() {
    return "download the full price history from the security's feed (or FT) and add the missing dates to a copy";
  }

  @Override
  public String details() {
    return """
        <security filter> matches security names, ISINs and tickers; each match needs an online feed.
        YAHOO: every daily close Yahoo has (weekly with range=max when it has no daily data); other feeds: PP's
        feed asked for its full history.
        Before changing anything, compares stored and downloaded prices on the dates both have: how many match within
        0.01% and the worst difference; aborts when more than 1% of them differ (wrong ticker or unit).
        --source ft       download from FT Markets instead of the feed, by <ISIN>:<currency> (funds whose Yahoo
                          tickers only have the latest quote); daily closes since inception (or --from), with 2
                          decimals; the security's feed is left unchanged, so PP keeps updating it as before
        --from d, --to d  only add downloaded prices in this inclusive range
        --overwrite       also replace stored prices that differ from the downloaded ones (default: keep them)
        --dry-run         download and report, write nothing
        When a security gets at most one price for a range longer than a week (Yahoo tickers that only have the
        latest quote, see pp lookup --check), the command still writes what it got but ends with a warning and
        exit code 3.""";
  }

  @Override
  public Set<String> flags() {
    return Set.of("overwrite", "dry-run");
  }

  @Override
  public Set<String> options() {
    return Set.of("from", "to", "source");
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(3);
    final var in = Path.of(args.positional(0, "in.xml"));
    final var out = Path.of(args.positional(1, "out.xml"));
    final var text = args.positional(2, "security filter");
    if (!out.getFileName().toString().endsWith(".xml")) {
      throw CliException.usage("<out.xml> must end in .xml");
    }
    if (PortfolioFiles.sameFile(in, out)) {
      throw CliException.abort("<out.xml> must differ from <in.xml>");
    }
    final var from = args.dateOption("from").orElse(LocalDate.MIN);
    final var to = args.dateOption("to").orElse(LocalDate.MAX);
    final var fromFt = switch (args.option("source").orElse("feed")) {
      case "feed" -> false;
      case "ft" -> true;
      default -> throw CliException.usage("--source must be feed or ft");
    };

    final var client = PortfolioFiles.load(in);
    final var filter = NameFilter.parse(text);
    final var securities = client.getSecurities().stream()
        .filter(s -> filter.testAny(s.getName(), s.getIsin(), s.getTickerSymbol()))
        .toList();
    if (securities.isEmpty()) {
      throw CliException.abort("filter '" + text + "' matches no security");
    }
    final var manual = securities.stream()
        .filter(s -> s.getFeed() == null || QuoteFeed.MANUAL.equals(s.getFeed()))
        .map(s -> s.getName().strip())
        .toList();
    if (!fromFt && !manual.isEmpty()) {
      throw CliException.abort("no online feed for " + String.join(", ", manual) + " (narrow the filter)");
    }

    final var longRange = from.equals(LocalDate.MIN)
        || ChronoUnit.DAYS.between(from, to.isAfter(context.today()) ? context.today() : to) > SHORT_RANGE_DAYS;
    final var noHistory = new ArrayList<Backfill.Result>();
    var changed = 0;
    for (final var security : securities) {
      if (security != securities.getFirst()) {
        sleep();
      }
      final var history = fromFt
          ? ft.fetch(security, from, to.isAfter(context.today()) ? context.today() : to)
          : source.fetch(security);
      final var result = Backfill.merge(security, history, from, to, args.flag("overwrite"));
      result.print(context.out());
      changed += result.added() + result.replaced();
      if (longRange && result.fetched() <= 1) {
        noHistory.add(result);
      }
    }

    if (args.flag("dry-run")) {
      context.out().println("DRY RUN: nothing written");
    } else if (changed == 0) {
      context.out().println("nothing to add, nothing written");
    } else {
      PortfolioFiles.save(client, out, reloaded -> {
        if (!CrossEntries.mismatches(reloaded).isEmpty()) {
          throw CliException.abort("cross-entry mismatches after saving, nothing written");
        }
      });
      context.out().println("wrote " + out);
    }
    if (fromFt) {
      context.err().println("warning: FT gives prices with " + FtDownload.DECIMALS + " decimals; feeds unchanged");
    }
    noHistory.forEach(r -> context.err().println("warning: " + r.security() + ": " + r.source() + " gave "
        + r.fetched() + (r.fetched() == 1 ? " price" : " prices") + " for " + range(from, to)
        + ": no daily history, only the latest quote? Try another ticker (pp lookup <ISIN> --check)"));
    return noHistory.isEmpty() ? ExitCode.OK : ExitCode.FINDINGS;
  }

  private static String range(final LocalDate from, final LocalDate to) {
    if (from.equals(LocalDate.MIN) && to.equals(LocalDate.MAX)) {
      return "the full history";
    }
    return (from.equals(LocalDate.MIN) ? "" : from.toString()) + ".." + (to.equals(LocalDate.MAX) ? "" : to);
  }

  private void sleep() {
    if (pause.isZero()) {
      return;
    }
    try {
      Thread.sleep(pause);
    } catch (final InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
