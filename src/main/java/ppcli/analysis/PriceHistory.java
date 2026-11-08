// SPDX-License-Identifier: Apache-2.0
package ppcli.analysis;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.SecurityPrice;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVPrinter;
import ppcli.changes.ChangeCsv;
import ppcli.changes.ChangeType;
import ppcli.output.NumberStyle;
import ppcli.output.Numbers;
import ppcli.output.TextTable;
import ppcli.portfolio.Labels;

/** Stored prices and latest quote per security ({@code pp prices}). */
public final class PriceHistory {
  private PriceHistory() {}

  /**
   * One price.
   *
   * @param date date
   * @param price unit price
   */
  public record Quote(LocalDate date, BigDecimal price) {
    static Quote of(final SecurityPrice p) {
      return new Quote(p.getDate(), Numbers.price(p.getValue()));
    }
  }

  /**
   * The prices of one security.
   *
   * @param uuid PP's security UUID
   * @param name trimmed name
   * @param isin ISIN
   * @param ticker ticker symbol
   * @param currency currency
   * @param feed historical quote feed id
   * @param prices stored prices in the requested range, by date
   * @param latest latest quote (feed's "latest" price, not a stored price), or null
   */
  public record Entry(String uuid, String name, String isin, String ticker, String currency, String feed,
      List<Quote> prices, Quote latest) {}

  /** Securities whose name, ISIN or ticker passes {@code filter}, with their prices from {@code from} to {@code to}. */
  public static List<Entry> list(final Client client, final Predicate<String> filter, final LocalDate from,
      final LocalDate to) {
    return client.getSecurities().stream()
        .filter(s -> filter.test(s.getName()) || filter.test(s.getIsin()) || filter.test(s.getTickerSymbol()))
        .map(s -> entry(s, from, to))
        .toList();
  }

  /**
   * The entries reduced to their prices with an implausible date, as {@code pp check} flags them: before
   * {@link HealthCheck#FIRST_VALID_DATE} or after {@code asOf}. Entries without such a price are dropped.
   */
  public static List<Entry> invalid(final List<Entry> entries, final LocalDate asOf) {
    return entries.stream()
        .map(e -> new Entry(e.uuid(), e.name(), e.isin(), e.ticker(), e.currency(), e.feed(), e.prices().stream()
            .filter(q -> q.date().isBefore(HealthCheck.FIRST_VALID_DATE) || q.date().isAfter(asOf)).toList(),
            e.latest()))
        .filter(e -> !e.prices().isEmpty())
        .toList();
  }

  /**
   * Prints {@code DeletePrice} rows of a changes CSV removing the prices of the entries: per security one row with
   * {@code Target} = {@code to=<day before FIRST_VALID_DATE>} when it has prices before that date, and one with
   * {@code from=<day after asOf>} when it has prices after {@code asOf}.
   */
  public static void printInvalidDeletes(final List<Entry> entries, final LocalDate asOf, final PrintStream out) {
    final var rows = new ArrayList<Map<String, String>>();
    for (final var e : entries) {
      if (e.prices().stream().anyMatch(q -> q.date().isBefore(HealthCheck.FIRST_VALID_DATE))) {
        rows.add(deletePrice(e, "to=" + HealthCheck.FIRST_VALID_DATE.minusDays(1)));
      }
      if (e.prices().stream().anyMatch(q -> q.date().isAfter(asOf))) {
        rows.add(deletePrice(e, "from=" + asOf.plusDays(1)));
      }
    }
    ChangeCsv.write(out, rows);
  }

  private static Map<String, String> deletePrice(final Entry e, final String range) {
    final var row = new HashMap<String, String>();
    row.put(ChangeCsv.TYPE, ChangeType.DELETE_PRICE.label());
    if (e.isin() != null && !e.isin().isBlank()) {
      row.put(ChangeCsv.ISIN, e.isin().strip());
    } else if (e.ticker() != null && !e.ticker().isBlank()) {
      row.put(ChangeCsv.TICKER, e.ticker().strip());
    } else {
      row.put(ChangeCsv.SECURITY, e.name());
    }
    row.put(ChangeCsv.TARGET, range);
    return row;
  }

  private static Entry entry(final Security s, final LocalDate from, final LocalDate to) {
    final var prices = s.getPrices().stream()
        .filter(p -> !p.getDate().isBefore(from) && !p.getDate().isAfter(to))
        .map(Quote::of)
        .toList();
    final var latest = s.getLatest() == null || s.getLatest().getDate() == null ? null : Quote.of(s.getLatest());
    return new Entry(s.getUUID(), Labels.security(s), s.getIsin(), s.getTickerSymbol(), s.getCurrencyCode(),
        s.getFeed(), prices, latest);
  }

  /** Prints a block per security: header, one {@code date price} line per price, the latest quote and a count. */
  public static void print(final List<Entry> entries, final PrintStream out, final NumberStyle style) {
    for (final var e : entries) {
      out.println("== " + e.name() + " (" + String.join(", ", Labels.orEmpty(e.isin()), Labels.orEmpty(e.ticker()),
          Labels.orEmpty(e.currency()), "feed " + Labels.orEmpty(e.feed())) + ")");
      final var table = TextTable.indented("  ").left("date").right("price");
      e.prices().forEach(q -> table.row(q.date(), style.price(q.price())));
      table.print(out, false);
      out.println("  " + e.prices().size() + " prices; latest quote "
          + (e.latest() == null ? "-" : e.latest().date() + " " + style.price(e.latest().price())));
    }
  }

  /**
   * Prints CSV with exact prices: {@code Security,ISIN,Ticker,Kind,Date,Price}, where Kind is {@code price} for stored
   * prices and {@code latest} for the latest quote.
   */
  public static void printCsv(final List<Entry> entries, final PrintStream out) {
    csv(out, List.of("Security", "ISIN", "Ticker", "Kind", "Date", "Price"), printer -> {
      for (final var e : entries) {
        for (final var q : e.prices()) {
          printer.printRecord(e.name(), e.isin(), e.ticker(), "price", q.date(), q.price().toPlainString());
        }
        if (e.latest() != null) {
          printer.printRecord(e.name(), e.isin(), e.ticker(), "latest", e.latest().date(),
              e.latest().price().toPlainString());
        }
      }
    });
  }

  /**
   * Prints the stored prices as {@code Price} rows of a changes CSV (the latest quote is left out: it is not a stored
   * price).
   */
  public static void printChanges(final List<Entry> entries, final PrintStream out) {
    csv(out, ChangeCsv.COLUMNS, printer -> {
      for (final var e : entries) {
        for (final var q : e.prices()) {
          printer.printRecord(ChangeCsv.COLUMNS.stream().map(column -> switch (column) {
            case ChangeCsv.TYPE -> ChangeType.PRICE.label();
            case ChangeCsv.DATE -> q.date().toString();
            case ChangeCsv.SECURITY -> e.name();
            case ChangeCsv.ISIN -> Labels.orEmpty(e.isin());
            case ChangeCsv.TICKER -> Labels.orEmpty(e.ticker());
            case ChangeCsv.VALUE -> q.price().toPlainString();
            default -> "";
          }).toList());
        }
      }
    });
  }

  private interface Rows {
    void print(CSVPrinter printer) throws IOException;
  }

  private static void csv(final PrintStream out, final List<String> header, final Rows rows) {
    final var format = CSVFormat.DEFAULT.builder()
        .setHeader(header.toArray(String[]::new))
        .setRecordSeparator('\n')
        .get();
    try {
      final var printer = new CSVPrinter(out, format);
      rows.print(printer);
      printer.flush();
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
