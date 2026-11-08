// SPDX-License-Identifier: Apache-2.0
package ppcli.changes;

import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Security;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.output.Numbers;
import ppcli.portfolio.Labels;

/**
 * Quotes given on the command line ({@code pp quotes --set}) or in a CSV ({@code pp quotes --import}), turned into
 * {@code Quote} rows of a changes CSV. Nothing is written to the PP file.
 */
public final class QuoteImport {
  private QuoteImport() {}

  /**
   * One quote to set.
   *
   * @param security the security
   * @param date quote date
   * @param quote unit quote, exact
   */
  public record Row(Security security, LocalDate date, BigDecimal quote) {}

  /** Parses {@code yyyy-mm-dd=quote;yyyy-mm-dd=quote} for {@code security}. */
  public static List<Row> parseSet(final Security security, final String text) {
    final var rows = new ArrayList<Row>();
    for (final var pair : text.split(";")) {
      if (pair.isBlank()) {
        continue;
      }
      final var eq = pair.indexOf('=');
      if (eq < 0) {
        throw CliException.usage("--set must be yyyy-mm-dd=quote;yyyy-mm-dd=quote, got '" + pair.strip() + "'");
      }
      rows.add(new Row(security, Args.parseDate(pair.substring(0, eq)), quote(pair.substring(eq + 1))));
    }
    if (rows.isEmpty()) {
      throw CliException.usage("--set gives no quote");
    }
    return rows;
  }

  /**
   * Reads a CSV with a header: columns {@code Date} and {@code Quote} (or {@code Price} or {@code Value}), optionally
   * {@code Security}
   * (ISIN, ticker or exact name). Rows without a Security column value are for {@code fallback}; without one, every
   * row must name its security. Other columns are ignored, so an exported statement can be read as is.
   */
  public static List<Row> read(final Path csv, final Client client, final Security fallback) {
    if (!Files.isRegularFile(csv)) {
      throw CliException.abort("file not found: " + csv);
    }
    final var file = csv.getFileName().toString();
    final var delimiter = CsvInput.delimiter(csv);
    final var format = CSVFormat.DEFAULT.builder().setDelimiter(delimiter).setHeader().setSkipHeaderRecord(true)
        .setIgnoreEmptyLines(true)
        .setCommentMarker('#').setIgnoreSurroundingSpaces(true).get();
    final var rows = new ArrayList<Row>();
    try (final var reader = Files.newBufferedReader(csv, StandardCharsets.UTF_8);
        final var parser = CSVParser.builder().setReader(reader).setFormat(format).get()) {
      final var columns = new HashMap<String, String>();
      parser.getHeaderNames().forEach(h -> columns.put(h.replace("﻿", "").strip().toLowerCase(Locale.ROOT), h));
      final var date = column(columns, file, "date");
      final var quote = columns.containsKey("quote") ? columns.get("quote")
          : columns.containsKey("price") ? columns.get("price") : column(columns, file, "value");
      final var security = columns.get("security");
      for (final var record : parser) {
        final var where = file + " line " + parser.getCurrentLineNumber() + ": ";
        try {
          final var name = security == null || !record.isSet(security) ? "" : record.get(security).strip();
          final var target = name.isEmpty() ? fallback : security(client, name);
          if (target == null) {
            throw CliException.abort("no Security given and the securities argument matches several securities");
          }
          final var value = quote(CsvInput.number(record.get(quote), delimiter));
          rows.add(new Row(target, Args.parseDate(record.get(date)), value));
        } catch (final CliException e) {
          throw CliException.abort(where + e.getMessage());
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

  private static String column(final Map<String, String> columns, final String file, final String name) {
    final var column = columns.get(name);
    if (column == null) {
      throw CliException.abort(file + ": column Date and Quote (or Value) are required, optional Security");
    }
    return column;
  }

  /** The security whose ISIN, ticker or trimmed name is exactly {@code text}. */
  private static Security security(final Client client, final String text) {
    final var hits = client.getSecurities().stream()
        .filter(s -> text.equals(s.getIsin()) || text.equals(s.getTickerSymbol()) || text.equals(Labels.security(s)))
        .toList();
    return switch (hits.size()) {
      case 1 -> hits.getFirst();
      case 0 -> throw CliException.abort("no security with ISIN, ticker or name '" + text + "'");
      default -> throw CliException.abort("'" + text + "' matches " + hits.size() + " securities");
    };
  }

  private static BigDecimal quote(final String text) {
    final var value = Numbers.quote(Decimals.quote(text));
    if (value.signum() <= 0) {
      throw CliException.abort("quote must be positive, got '" + text.strip() + "'");
    }
    return value;
  }

  /** Prints the rows as {@code Quote} rows, the security by ISIN, else ticker, else name. */
  public static void print(final List<Row> rows, final PrintStream out) {
    ChangeCsv.write(out, rows.stream().map(r -> {
      final var row = securityColumns(r.security());
      row.put(ChangeCsv.TYPE, ChangeType.QUOTE.label());
      row.put(ChangeCsv.DATE, r.date().toString());
      row.put(ChangeCsv.VALUE, r.quote().toPlainString());
      return row;
    }).toList());
  }

  /** The ISIN, else ticker, else name column identifying {@code security} in a changes CSV row. */
  public static Map<String, String> securityColumns(final Security security) {
    final var row = new HashMap<String, String>();
    if (security.getIsin() != null && !security.getIsin().isBlank()) {
      row.put(ChangeCsv.ISIN, security.getIsin().strip());
    } else if (security.getTickerSymbol() != null && !security.getTickerSymbol().isBlank()) {
      row.put(ChangeCsv.TICKER, security.getTickerSymbol().strip());
    } else {
      row.put(ChangeCsv.SECURITY, Labels.security(security));
    }
    return row;
  }
}
