// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.time.Duration;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.online.QuoteFeed;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.feed.Backfill;
import ppcli.feed.FtDownload;
import ppcli.feed.QuoteDownload;
import ppcli.portfolio.CrossEntries;
import ppcli.portfolio.NameMatch;
import ppcli.portfolio.PortfolioFiles;

/**
 * {@code pp backfill [securities] -o <out.xml>}: downloads the full quote history of matching securities from their
 * quote feed, or from FT Markets with {@code --source ft}, and adds the missing dates to a copy. Atomic, never writes
 * the portfolio file itself.
 */
public final class BackfillCommand implements Command {
  /** A range longer than this many days should give more than one quote; otherwise the command warns. */
  static final int SHORT_RANGE_DAYS = 7;

  private final QuoteDownload.Source source;
  private final FtDownload.Source ft;
  private final Duration pause;

  /** Downloads from the network, pausing between two securities and two FT requests. */
  public BackfillCommand() {
    this(QuoteDownload::fetch, FtDownload.network(QuotesCommand.FEED_PAUSE), QuotesCommand.FEED_PAUSE);
  }

  /** Downloads from {@code source} or {@code ft} (tests). */
  BackfillCommand(final QuoteDownload.Source source, final FtDownload.Source ft, final Duration pause) {
    this.source = source;
    this.ft = ft;
    this.pause = pause;
  }

  @Override
  public String name() {
    return "backfill";
  }

  @Override
  public Section section() {
    return Section.QUOTES;
  }

  @Override
  public String synopsis() {
    return "[<securities>] -o <out.xml> [options]";
  }

  @Override
  public String description() {
    return "download the full quote history from the quote feed (or FT) and add the missing dates to a copy";
  }

  @Override
  public String details() {
    return """
        YAHOO: every daily close Yahoo has (weekly with range=max when it has no daily data); other quote feeds:
        PP's feed asked for its full history. Before changing anything, compares stored and downloaded quotes on
        the dates both have: how many match within 0.01% and the worst difference; aborts when more than 1% of
        them differ (wrong ticker symbol or unit). When a security gets at most one quote for a period longer than
        a week (Yahoo ticker symbols that only have the latest quote, see pp search --check), the command still
        writes what it got but ends with a warning and exit code 3.

        Arguments:
          <securities>           comma-separated texts matched (case-insensitive) against security names, ISINs
                                 and ticker symbols (default: every security with an online quote feed); each
                                 match needs an online quote feed

        Options:
          -o, --output <out.xml>  the copy to write (must differ from the portfolio file)
          --source feed|ft       feed (default): the security's quote feed; ft: FT Markets by <ISIN>:<currency>
                                 (funds whose Yahoo ticker symbols only have the latest quote), daily closes since
                                 inception (or --from) with 2 decimals; the quote feed is left unchanged; needs
                                 the <securities> argument
          --from <date>          only add downloaded quotes on or after this date
          --to <date>            only add downloaded quotes on or before this date
          --overwrite            also replace stored quotes that differ from the downloaded ones (default: keep)
          -n, --dry-run          download and report, write nothing
        """.stripTrailing();
  }

  @Override
  public List<String> examples() {
    return List.of(
        "pp backfill IE00B4L5Y983 -o new.xml --dry-run",
        "pp backfill \"World Fund\" -o new.xml --source ft --from 2020-01-01");
  }

  @Override
  public Set<String> flags() {
    return Set.of("overwrite", "dry-run");
  }

  @Override
  public Set<String> options() {
    return Set.of("from", "to", "source", Common.OUTPUT);
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(1);
    final var in = Common.file(args, context);
    final var out = Common.output(args, in);
    final var text = args.optionalPositional(0).orElse(null);
    final var from = args.dateOption("from").orElse(LocalDate.MIN);
    final var to = args.dateOption("to").orElse(LocalDate.MAX);
    final var fromFt = switch (args.option("source").orElse("feed")) {
      case "feed" -> false;
      case "ft" -> true;
      default -> throw CliException.usage("--source must be feed or ft");
    };

    if (fromFt && text == null) {
      throw CliException.usage("--source ft needs the <securities> argument");
    }
    final var client = PortfolioFiles.load(in);
    final var match = NameMatch.parse(text);
    final var securities = client.getSecurities().stream()
        .filter(s -> match.testAny(s.getName(), s.getIsin(), s.getTickerSymbol()))
        .filter(s -> text != null || fromFt || online(s))
        .toList();
    if (securities.isEmpty()) {
      throw CliException.abort(text == null ? "no security with an online quote feed"
          : "'" + text + "' matches no security");
    }
    final var manual = securities.stream().filter(s -> !online(s)).map(s -> s.getName().strip()).toList();
    if (!fromFt && !manual.isEmpty()) {
      throw CliException.abort("no online quote feed for " + String.join(", ", manual)
          + " (match fewer securities)");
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
      context.err().println("warning: FT gives quotes with " + FtDownload.DECIMALS + " decimals; quote feeds "
          + "unchanged");
    }
    noHistory.forEach(r -> context.err().println("warning: " + r.security() + ": " + r.source() + " gave "
        + r.fetched() + (r.fetched() == 1 ? " quote" : " quotes") + " for " + range(from, to)
        + ": no daily history, only the latest quote? Try another ticker symbol (pp search <ISIN> --check)"));
    return noHistory.isEmpty() ? ExitCode.OK : ExitCode.FINDINGS;
  }

  private static boolean online(final Security security) {
    return security.getFeed() != null && !QuoteFeed.MANUAL.equals(security.getFeed());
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
