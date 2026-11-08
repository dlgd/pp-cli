// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.online.QuoteFeed;
import ppcli.analysis.ConsistencyCheck;
import ppcli.analysis.QuoteHistory;
import ppcli.changes.QuoteImport;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.feed.QuoteFeedProbe;
import ppcli.output.Json;
import ppcli.output.NumberStyle;
import ppcli.output.Numbers;
import ppcli.portfolio.Labels;
import ppcli.portfolio.NameMatch;
import ppcli.portfolio.Valuation;

/**
 * {@code pp quotes [securities]}: historical quotes and latest quote of securities; also prepares Quote rows
 * ({@code --set}, {@code --import}) and tests the quote feeds ({@code --test-feeds}).
 */
public final class QuotesCommand implements Command {
  /** Pause between two quote feed requests, to be gentle with the providers. */
  static final Duration FEED_PAUSE = Duration.ofMillis(300);

  @Override
  public String name() {
    return "quotes";
  }

  @Override
  public Section section() {
    return Section.QUOTES;
  }

  @Override
  public String synopsis() {
    return "[<securities>] [options]";
  }

  @Override
  public String description() {
    return "historical quotes and latest quote of securities; prepare Quote rows; test quote feeds";
  }

  @Override
  public String details() {
    return """
        Lists the historical quotes (date, quote) and the latest quote of the matching securities. With --set or
        --import, prints Quote rows of a changes CSV for pp apply instead (e.g. a manual quote of a fund from a
        statement), and on stderr the quote stored before each date; nothing is written to the file. With
        --test-feeds, fetches quotes with PP's quote feeds (nothing is written either).

        Arguments:
          <securities>           comma-separated texts matched (case-insensitive) against security names, ISINs
                                 and ticker symbols (default: all securities)

        Options:
          --held                 only securities held today (in any securities account)
          --from <date>          only historical quotes on or after this date (the latest quote is always shown)
          --to <date>            only historical quotes on or before this date
          --invalid              only securities with quotes dated before 1900 or after today (what pp check
                                 reports as quote-date), and only those quotes; with --format changes,
                                 DeleteQuote rows removing them (to=1899-12-31 and/or from=<tomorrow>), to apply
                                 with --yes
          --format table|json|csv|changes  output format (default table); json and csv carry exact quotes (csv
                                 columns Security Name,ISIN,Ticker Symbol,Kind,Date,Quote with Kind = quote or
                                 latest); changes: the historical quotes as Quote rows, without the latest quote
          --set <date=quote;...>  Quote rows for the one matching security
          --import <file.csv>    Quote rows from a CSV with columns Date and Quote (or Value), optionally
                                 Security (ISIN, ticker symbol or exact name; rows without one are for the matching
                                 security, which must then be unique); other columns are ignored
          --test-feeds           fetch the historical and latest quotes of each matching security with an online
                                 quote feed and show what came back (OK or FAIL, count, last quote)
        """.stripTrailing();
  }

  @Override
  public List<String> examples() {
    return List.of(
        "pp quotes IE00B4L5Y983 --from 2025-01-01",
        "pp quotes \"Some SCPI\" --set 2025-09-30=244.50 > quotes.csv",
        "pp quotes --invalid --format changes > delete-quotes.csv",
        "pp quotes --held --test-feeds");
  }

  @Override
  public Set<String> flags() {
    return Set.of("invalid", "held", "test-feeds");
  }

  @Override
  public Set<String> options() {
    return Set.of("from", "to", "set", "import", Common.FORMAT);
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(1);
    final var client = Common.load(args, context);
    final var text = args.optionalPositional(0).orElse("");
    final var match = NameMatch.parse(text);
    final var held = args.flag("held")
        ? Valuation.heldShares(client, Valuation.converter(client), context.today(), NameMatch.ALL).keySet()
        : null;
    final var securities = client.getSecurities().stream()
        .filter(s -> match.testAny(s.getName(), s.getIsin(), s.getTickerSymbol()))
        .filter(s -> held == null || held.contains(s))
        .toList();
    if (securities.isEmpty()) {
      throw CliException.abort(text.isBlank() ? "no security" : "'" + text + "' matches no security");
    }
    if (args.option("set").isPresent() || args.option("import").isPresent()) {
      return setQuotes(args, client, securities, text, context);
    }
    if (args.flag("test-feeds")) {
      return testFeeds(args, securities, context);
    }
    final var format = Common.format(args, Common.Format.JSON, Common.Format.CSV, Common.Format.CHANGES);
    final var invalid = args.flag("invalid");
    if (invalid && (args.option("from").isPresent() || args.option("to").isPresent())) {
      throw CliException.usage("--invalid excludes --from and --to");
    }
    final var all = QuoteHistory.list(securities, args.dateOption("from").orElse(LocalDate.MIN),
        args.dateOption("to").orElse(LocalDate.MAX));
    final var entries = invalid ? QuoteHistory.invalid(all, context.today()) : all;
    if (invalid) {
      context.err().println(entries.size() + " securit" + (entries.size() == 1 ? "y" : "ies") + " with "
          + entries.stream().mapToInt(e -> e.quotes().size()).sum() + " quotes dated before "
          + ConsistencyCheck.FIRST_VALID_DATE + " or after " + context.today());
    }
    switch (format) {
      case CHANGES -> {
        if (invalid) {
          QuoteHistory.printInvalidDeletes(entries, context.today(), context.out());
        } else {
          QuoteHistory.printChanges(entries, context.out());
        }
      }
      case JSON -> Json.print(context.out(), entries);
      case CSV -> QuoteHistory.printCsv(entries, context.out());
      default -> QuoteHistory.print(entries, context.out(), NumberStyle.DEFAULT);
    }
    return ExitCode.OK;
  }

  /** {@code --set} and {@code --import}: Quote rows on stdout, the quote stored before each on stderr. */
  private static ExitCode setQuotes(final Args args, final Client client, final List<Security> securities,
      final String text, final RunContext context) {
    if (args.option("set").isPresent() == args.option("import").isPresent()
        || Set.of("invalid", "test-feeds").stream().anyMatch(args::flag) || args.option(Common.FORMAT).isPresent()
        || args.option("from").isPresent() || args.option("to").isPresent()) {
      throw CliException.usage("--set and --import exclude each other and the other options");
    }
    final var only = securities.size() == 1 ? securities.getFirst() : null;
    final var rows = args.option("set").isPresent()
        ? QuoteImport.parseSet(Optional.ofNullable(only).orElseThrow(() -> CliException.abort("'" + text
            + "' matches " + securities.size() + " securities, --set needs exactly one")), args.option("set").get())
        : QuoteImport.read(Path.of(args.option("import").get()), client, only);
    QuoteImport.print(rows, context.out());
    rows.forEach(r -> context.err().println(Labels.security(r.security()) + " " + r.date() + " "
        + NumberStyle.DEFAULT.quote(r.quote()) + "  (stored before: " + Valuation.quoteOnOrBefore(r.security(),
            r.date()).map(p -> p.getDate() + " " + NumberStyle.DEFAULT.quote(Numbers.quote(p.getValue())))
            .orElse("none") + ")"));
    return ExitCode.OK;
  }

  /** {@code --test-feeds}: fetches quotes with PP's quote feeds, one line per security. */
  private static ExitCode testFeeds(final Args args, final List<Security> securities, final RunContext context) {
    if (args.flag("invalid") || args.option("from").isPresent() || args.option("to").isPresent()) {
      throw CliException.usage("--test-feeds excludes --invalid, --from and --to");
    }
    final var format = Common.format(args, Common.Format.JSON);
    final var online = securities.stream()
        .filter(s -> s.getFeed() != null && !QuoteFeed.MANUAL.equals(s.getFeed()))
        .toList();
    if (online.isEmpty()) {
      throw CliException.abort("no matching security with an online quote feed");
    }
    final var json = format == Common.Format.JSON;
    final var results = new QuoteFeedProbe(FEED_PAUSE).probeAll(online, r -> {
      if (!json) {
        printFeedLine(r, context.out());
      }
    });
    if (json) {
      Json.print(context.out(), results);
    } else {
      context.out().println(results.stream().filter(QuoteFeedProbe.Result::ok).count() + "/" + results.size()
          + " quote feeds OK");
    }
    return ExitCode.OK;
  }

  /** One line per probed security, e.g. {@code OK   name ticker YAHOO hist=20 [first .. last quote] latest=…}. */
  static void printFeedLine(final QuoteFeedProbe.Result r, final PrintStream out) {
    final var style = NumberStyle.DEFAULT;
    out.printf("%-4s %-50s %-14s %-8s hist=%s [%s .. %s %s] latest=%s%s\n",
        r.ok() ? "OK" : "FAIL", r.security(), Labels.orEmpty(r.ticker()), r.feed(), r.count(),
        r.firstDate() == null ? "" : r.firstDate(), r.lastDate() == null ? "" : r.lastDate(),
        r.lastQuote() == null ? "" : style.quote(r.lastQuote()),
        r.latestDate() == null ? "-" : r.latestDate() + " " + style.quote(r.latestQuote()),
        r.errors().isEmpty() ? "" : "  errors=" + r.errors());
  }
}
