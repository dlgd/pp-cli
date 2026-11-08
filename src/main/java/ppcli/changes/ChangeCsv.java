// SPDX-License-Identifier: Apache-2.0
package ppcli.changes;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;
import ppcli.cli.CliException;

/**
 * Reader of the changes CSV: UTF-8, comma-separated, RFC 4180 quoting, header required, {@code #} comment lines.
 * Unknown columns are an error; missing columns read as empty. The legacy header of the former {@code ApplyCsv}
 * helper ({@code Security Name}) is accepted.
 */
public final class ChangeCsv {
  /** Row type, see {@link ChangeType}. */
  public static final String TYPE = "Type";
  /** Deposit account or securities account the row applies to. */
  public static final String OWNER = "Owner";
  /** Cash account of a Buy/Sell. */
  public static final String CASH = "Cash";
  /** Date {@code yyyy-mm-dd}. */
  public static final String DATE = "Date";
  /** Security name (exact, trimmed). */
  public static final String SECURITY = "Security";
  /** Security ISIN. */
  public static final String ISIN = "ISIN";
  /** Security ticker symbol. */
  public static final String TICKER = "Ticker";
  /** Number of shares. */
  public static final String SHARES = "Shares";
  /** Amount, unit price for {@code Price} rows, ratio for {@code Split} rows. */
  public static final String VALUE = "Value";
  /** Fees included in the amount. */
  public static final String FEES = "Fees";
  /** Taxes included in the amount. */
  public static final String TAXES = "Taxes";
  /** Free text; currency of a new {@code Security}. */
  public static final String NOTE = "Note";
  /** Quote feed id of a new {@code Security}. */
  public static final String FEED = "Feed";
  /** Transfer target, transaction UUID or {@code key=value} list (attributes, date range), depending on the type. */
  public static final String TARGET = "Target";

  /** All columns, in the documented order. */
  public static final List<String> COLUMNS =
      List.of(TYPE, OWNER, CASH, DATE, SECURITY, ISIN, TICKER, SHARES, VALUE, FEES, TAXES, NOTE, FEED, TARGET);

  private static final String LEGACY_SECURITY = "Security Name";

  /** Columns that hold plain decimals, where a {@code ;} file may use a decimal comma. */
  private static final Set<String> NUMERIC = Set.of(SHARES, VALUE, FEES, TAXES);

  private ChangeCsv() {}

  /**
   * Prints a changes CSV: the header with all {@link #COLUMNS}, then one record per row (missing columns empty).
   */
  public static void write(final PrintStream out, final List<Map<String, String>> rows) {
    final var format = CSVFormat.DEFAULT.builder()
        .setHeader(COLUMNS.toArray(String[]::new))
        .setRecordSeparator('\n')
        .get();
    try {
      final var printer = new CSVPrinter(out, format);
      for (final var row : rows) {
        printer.printRecord(COLUMNS.stream().map(c -> row.getOrDefault(c, "")).toList());
      }
      printer.flush();
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** One row as a CSV line in {@link #COLUMNS} order (missing columns empty), without line separator. */
  public static String line(final Map<String, String> row) {
    return CSVFormat.DEFAULT.format(COLUMNS.stream().map(c -> row.getOrDefault(c, "")).toArray());
  }

  /** Reads all non-blank data rows. */
  public static List<ChangeRow> read(final Path csv) {
    if (!Files.isRegularFile(csv)) {
      throw CliException.abort("file not found: " + csv);
    }
    final var file = csv.getFileName().toString();
    final var delimiter = CsvInput.delimiter(csv);
    final var format = CSVFormat.DEFAULT.builder()
        .setDelimiter(delimiter)
        .setHeader()
        .setSkipHeaderRecord(true)
        .setIgnoreEmptyLines(true)
        .setCommentMarker('#')
        .get();
    final var rows = new ArrayList<ChangeRow>();
    try (final var reader = Files.newBufferedReader(csv, StandardCharsets.UTF_8);
        final var parser = CSVParser.builder().setReader(reader).setFormat(format).get()) {
      final var header = header(file, parser.getHeaderNames());
      for (final var record : parser) {
        final var line = parser.getCurrentLineNumber();
        if (record.size() > header.size()) {
          throw CliException.abort(file + " line " + line + ": more fields than header columns");
        }
        final var values = new HashMap<String, String>();
        for (var i = 0; i < record.size(); i++) {
          final var column = header.get(i);
          values.put(column, NUMERIC.contains(column) ? CsvInput.number(record.get(i), delimiter) : record.get(i));
        }
        if (values.values().stream().anyMatch(v -> !v.isBlank())) {
          rows.add(new ChangeRow(line, values));
        }
      }
    } catch (final IOException | UncheckedIOException e) {
      throw CliException.abort("cannot read " + file + ": " + e.getMessage());
    }
    if (rows.isEmpty()) {
      throw CliException.abort(file + ": no rows");
    }
    return rows;
  }

  private static List<String> header(final String file, final List<String> names) {
    final var header = new ArrayList<String>();
    for (final var raw : names) {
      final var name = raw.replace("﻿", "").strip();
      final var column = name.equals(LEGACY_SECURITY) ? SECURITY : name;
      if (!COLUMNS.contains(column)) {
        throw CliException.abort(file + ": unknown column '" + name + "' (allowed: " + String.join(",", COLUMNS) + ")");
      }
      if (header.contains(column)) {
        throw CliException.abort(file + ": duplicate column '" + column + "'");
      }
      header.add(column);
    }
    if (!header.contains(TYPE)) {
      throw CliException.abort(file + ": column " + TYPE + " is required");
    }
    return header;
  }
}
