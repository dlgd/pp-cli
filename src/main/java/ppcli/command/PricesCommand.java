// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import name.abuchen.portfolio.model.Client;
import ppcli.analysis.HealthCheck;
import ppcli.analysis.PriceHistory;
import ppcli.changes.PriceImport;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.Json;
import ppcli.output.NumberStyle;
import ppcli.output.Numbers;
import ppcli.portfolio.Labels;
import ppcli.portfolio.NameFilter;
import ppcli.portfolio.PortfolioFiles;
import ppcli.portfolio.Valuation;

/** {@code pp prices <xml> <filter>}: stored prices and latest quote of matching securities. */
public final class PricesCommand implements Command {

  @Override
  public String name() {
    return "prices";
  }

  @Override
  public String synopsis() {
    return "<xml> <security filter> [--from d] [--to d] [--invalid] [--json|--csv|--as-changes] [--set d=p;d=p | --import f.csv]";
  }

  @Override
  public String description() {
    return "price history (date, unit price) and latest quote of matching securities";
  }

  @Override
  public String details() {
    return """
        <security filter> matches security names, ISINs and tickers.
        --from d, --to d  only stored prices in this inclusive range (the latest quote is always shown)
        --json            exact prices, the latest quote in its own field
        --csv             Security,ISIN,Ticker,Kind,Date,Price with exact prices; Kind = price or latest
        --as-changes      the stored prices as Price rows of a changes CSV (pp apply), without the latest quote
        --invalid         only securities with prices dated before 1900 or after today (pp check's price-date), and
                          only those prices; with --as-changes, DeletePrice rows removing them (to=1899-12-31 and/or
                          from=<tomorrow>, one per security and side), to apply with --yes. "" matches every security.
        --set d=price;d=price  Price rows (changes CSV) for the one matching security, e.g. a manual SCPI price from
                          a statement; nothing is written to the file
        --import f.csv    Price rows from a CSV with columns Date and Price (or Value), optionally Security (ISIN,
                          ticker or exact name; rows without one are for the matching security, which must then be
                          unique); other columns are ignored. Both print the stored price before each date on stderr.""";
  }

  @Override
  public Set<String> flags() {
    return Set.of("json", "csv", "as-changes", "invalid");
  }

  @Override
  public Set<String> options() {
    return Set.of("from", "to", "set", "import");
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(2);
    final var formats = Set.of("json", "csv", "as-changes").stream().filter(args::flag).count();
    if (formats > 1) {
      throw CliException.usage("--json, --csv and --as-changes are exclusive");
    }
    final var client = PortfolioFiles.load(Path.of(args.positional(0, "xml")));
    final var text = args.positional(1, "security filter");
    if (args.option("set").isPresent() || args.option("import").isPresent()) {
      return setPrices(args, client, text, context);
    }
    final var invalid = args.flag("invalid");
    if (invalid && (args.option("from").isPresent() || args.option("to").isPresent())) {
      throw CliException.usage("--invalid excludes --from and --to");
    }
    final var all = PriceHistory.list(client, NameFilter.parse(text), args.dateOption("from").orElse(LocalDate.MIN),
        args.dateOption("to").orElse(LocalDate.MAX));
    if (all.isEmpty()) {
      throw CliException.abort("filter '" + text + "' matches no security");
    }
    final var entries = invalid ? PriceHistory.invalid(all, context.today()) : all;
    if (invalid) {
      context.err().println(entries.size() + " securit" + (entries.size() == 1 ? "y" : "ies") + " with "
          + entries.stream().mapToInt(e -> e.prices().size()).sum() + " prices dated before "
          + HealthCheck.FIRST_VALID_DATE + " or after " + context.today());
    }
    if (invalid && args.flag("as-changes")) {
      PriceHistory.printInvalidDeletes(entries, context.today(), context.out());
    } else if (args.flag("json")) {
      Json.print(context.out(), entries);
    } else if (args.flag("csv")) {
      PriceHistory.printCsv(entries, context.out());
    } else if (args.flag("as-changes")) {
      PriceHistory.printChanges(entries, context.out());
    } else {
      PriceHistory.print(entries, context.out(), NumberStyle.DEFAULT);
    }
    return ExitCode.OK;
  }

  /** {@code --set} and {@code --import}: Price rows on stdout, the stored price before each on stderr. */
  private static ExitCode setPrices(final Args args, final Client client, final String text, final RunContext context) {
    if (args.option("set").isPresent() == args.option("import").isPresent()
        || Set.of("json", "csv", "as-changes", "invalid").stream().anyMatch(args::flag)
        || args.option("from").isPresent() || args.option("to").isPresent()) {
      throw CliException.usage("--set and --import exclude each other and the other options");
    }
    final var filter = NameFilter.parse(text);
    final var matches = client.getSecurities().stream()
        .filter(s -> filter.test(s.getName()) || filter.test(s.getIsin()) || filter.test(s.getTickerSymbol()))
        .toList();
    if (matches.isEmpty()) {
      throw CliException.abort("filter '" + text + "' matches no security");
    }
    final var only = matches.size() == 1 ? matches.getFirst() : null;
    final var rows = args.option("set").isPresent()
        ? PriceImport.parseSet(Optional.ofNullable(only).orElseThrow(() -> CliException.abort("filter '" + text
            + "' matches " + matches.size() + " securities, --set needs exactly one")), args.option("set").get())
        : PriceImport.read(Path.of(args.option("import").get()), client, only);
    PriceImport.print(rows, context.out());
    rows.forEach(r -> context.err().println(Labels.security(r.security()) + " " + r.date() + " "
        + NumberStyle.DEFAULT.price(r.price()) + "  (stored before: " + Valuation.priceOnOrBefore(r.security(),
            r.date()).map(p -> p.getDate() + " " + NumberStyle.DEFAULT.price(Numbers.price(p.getValue())))
            .orElse("none") + ")"));
    return ExitCode.OK;
  }
}
