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

/** Stored quotes and latest quote per security ({@code pp quotes}). */
public final class QuoteHistory {
  private QuoteHistory() {}

  /**
   * One quote.
   *
   * @param date date
   * @param quote unit quote
   */
  public record Quote(LocalDate date, BigDecimal quote) {
    static Quote of(final SecurityPrice p) {
      return new Quote(p.getDate(), Numbers.quote(p.getValue()));
    }
  }

  /**
   * The quotes of one security.
   *
   * @param uuid PP's security UUID
   * @param name trimmed name
   * @param isin ISIN
   * @param ticker ticker symbol
   * @param currency currency
   * @param feed historical quote feed id
   * @param quotes stored quotes in the requested range, by date
   * @param latest latest quote (feed's "latest" quote, not a stored quote), or null
   */
  public record Entry(String uuid, String name, String isin, String ticker, String currency, String feed,
      List<Quote> quotes, Quote latest) {}

  /** The securities with their historical quotes from {@code from} to {@code to}. */
  public static List<Entry> list(final List<Security> securities, final LocalDate from, final LocalDate to) {
    return securities.stream().map(s -> entry(s, from, to)).toList();
  }

  /**
   * The entries reduced to their quotes with an implausible date, as {@code pp check} flags them: before
   * {@link ConsistencyCheck#FIRST_VALID_DATE} or after {@code asOf}. Entries without such a quote are dropped.
   */
  public static List<Entry> invalid(final List<Entry> entries, final LocalDate asOf) {
    return entries.stream()
        .map(e -> new Entry(e.uuid(), e.name(), e.isin(), e.ticker(), e.currency(), e.feed(), e.quotes().stream()
            .filter(q -> q.date().isBefore(ConsistencyCheck.FIRST_VALID_DATE) || q.date().isAfter(asOf)).toList(),
            e.latest()))
        .filter(e -> !e.quotes().isEmpty())
        .toList();
  }

  /**
   * Prints {@code DeleteQuote} rows of a changes CSV removing the quotes of the entries: per security one row with
   * {@code Target} = {@code to=<day before FIRST_VALID_DATE>} when it has quotes before that date, and one with
   * {@code from=<day after asOf>} when it has quotes after {@code asOf}.
   */
  public static void printInvalidDeletes(final List<Entry> entries, final LocalDate asOf, final PrintStream out) {
    final var rows = new ArrayList<Map<String, String>>();
    for (final var e : entries) {
      if (e.quotes().stream().anyMatch(q -> q.date().isBefore(ConsistencyCheck.FIRST_VALID_DATE))) {
        rows.add(deleteQuote(e, "to=" + ConsistencyCheck.FIRST_VALID_DATE.minusDays(1)));
      }
      if (e.quotes().stream().anyMatch(q -> q.date().isAfter(asOf))) {
        rows.add(deleteQuote(e, "from=" + asOf.plusDays(1)));
      }
    }
    ChangeCsv.write(out, rows);
  }

  private static Map<String, String> deleteQuote(final Entry e, final String range) {
    final var row = new HashMap<String, String>();
    row.put(ChangeCsv.TYPE, ChangeType.DELETE_QUOTE.label());
    if (e.isin() != null && !e.isin().isBlank()) {
      row.put(ChangeCsv.ISIN, e.isin().strip());
    } else if (e.ticker() != null && !e.ticker().isBlank()) {
      row.put(ChangeCsv.TICKER_SYMBOL, e.ticker().strip());
    } else {
      row.put(ChangeCsv.SECURITY_NAME, e.name());
    }
    row.put(ChangeCsv.TARGET, range);
    return row;
  }

  private static Entry entry(final Security s, final LocalDate from, final LocalDate to) {
    final var quotes = s.getPrices().stream()
        .filter(p -> !p.getDate().isBefore(from) && !p.getDate().isAfter(to))
        .map(Quote::of)
        .toList();
    final var latest = s.getLatest() == null || s.getLatest().getDate() == null ? null : Quote.of(s.getLatest());
    return new Entry(s.getUUID(), Labels.security(s), s.getIsin(), s.getTickerSymbol(), s.getCurrencyCode(),
        s.getFeed(), quotes, latest);
  }

  /** Prints a block per security: header, one {@code date quote} line per quote, the latest quote and a count. */
  public static void print(final List<Entry> entries, final PrintStream out, final NumberStyle style) {
    for (final var e : entries) {
      out.println("== " + e.name() + " (" + String.join(", ", Labels.orEmpty(e.isin()), Labels.orEmpty(e.ticker()),
          Labels.orEmpty(e.currency()), "feed " + Labels.orEmpty(e.feed())) + ")");
      final var table = TextTable.indented("  ").left("date").right("quote");
      e.quotes().forEach(q -> table.row(q.date(), style.quote(q.quote())));
      table.print(out, false);
      out.println("  " + e.quotes().size() + " quotes; latest quote "
          + (e.latest() == null ? "-" : e.latest().date() + " " + style.quote(e.latest().quote())));
    }
  }

  /**
   * Prints CSV with exact quotes: {@code Security Name,ISIN,Ticker Symbol,Kind,Date,Quote}, where Kind is
   * {@code quote} for historical quotes and {@code latest} for the latest quote.
   */
  public static void printCsv(final List<Entry> entries, final PrintStream out) {
    csv(out, List.of(ChangeCsv.SECURITY_NAME, ChangeCsv.ISIN, ChangeCsv.TICKER_SYMBOL, "Kind", "Date", "Quote"),
        printer -> {
      for (final var e : entries) {
        for (final var q : e.quotes()) {
          printer.printRecord(e.name(), e.isin(), e.ticker(), "quote", q.date(), q.quote().toPlainString());
        }
        if (e.latest() != null) {
          printer.printRecord(e.name(), e.isin(), e.ticker(), "latest", e.latest().date(),
              e.latest().quote().toPlainString());
        }
      }
    });
  }

  /**
   * Prints the stored quotes as {@code Quote} rows of a changes CSV (the latest quote is left out: it is not a stored
   * quote).
   */
  public static void printChanges(final List<Entry> entries, final PrintStream out) {
    final var rows = new ArrayList<Map<String, String>>();
    for (final var e : entries) {
      for (final var q : e.quotes()) {
        rows.add(Map.of(ChangeCsv.TYPE, ChangeType.QUOTE.label(), ChangeCsv.DATE, q.date().toString(),
            ChangeCsv.SECURITY_NAME, e.name(), ChangeCsv.ISIN, Labels.orEmpty(e.isin()), ChangeCsv.TICKER_SYMBOL,
            Labels.orEmpty(e.ticker()), ChangeCsv.VALUE, q.quote().toPlainString()));
      }
    }
    ChangeCsv.write(out, rows);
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
