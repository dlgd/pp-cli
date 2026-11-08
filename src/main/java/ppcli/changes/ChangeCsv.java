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
import java.util.function.Predicate;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;
import ppcli.cli.CliException;

/**
 * Reader and writer of the changes CSV: UTF-8, comma-separated, RFC 4180 quoting, header required, {@code #} comment
 * lines. Columns are named like those of PP's CSV import ({@code Cash Account}, {@code Securities Account},
 * {@code Offset Account}, {@code Security Name}, {@code Ticker Symbol}...). Unknown columns are an error; missing
 * columns read as empty; a value in a column the row type does not use is an error.
 *
 * <p>Rows are handed to {@link ChangeApplier} with internal fields ({@link #OWNER}, {@link #CASH}, {@link #TARGET}...)
 * whatever the column they came from: the account a row is about ({@link #OWNER}) is in {@code Cash Account} for
 * deposit account rows, in {@code Securities Account} for securities account rows and in {@code Filter} for filter
 * rows. The column layout of pp 0.1 ({@code Owner}, {@code Cash}, {@code Security}, {@code Ticker}, {@code Feed}) is
 * still read, with a warning.
 */
public final class ChangeCsv {
  /** Field and column: row type, see {@link ChangeType}. */
  public static final String TYPE = "Type";
  /** Field: the deposit account, securities account or filter the row is about. */
  public static final String OWNER = "Owner";
  /** Field: the deposit account of a Buy/Sell, or the reference account of a new securities account. */
  public static final String CASH = "Cash";
  /** Field and column: date {@code yyyy-mm-dd}. */
  public static final String DATE = "Date";
  /** Field: security name (exact, trimmed), column {@value #SECURITY_NAME}. */
  public static final String SECURITY = "Security";
  /** Field and column: security ISIN. */
  public static final String ISIN = "ISIN";
  /** Field: security ticker symbol, column {@value #TICKER_SYMBOL}. */
  public static final String TICKER = "Ticker";
  /** Field and column: number of shares. */
  public static final String SHARES = "Shares";
  /** Field and column: amount, quote for {@code Quote} rows, ratio for {@code Split} rows. */
  public static final String VALUE = "Value";
  /** Field and column: fees included in the amount. */
  public static final String FEES = "Fees";
  /** Field and column: taxes included in the amount. */
  public static final String TAXES = "Taxes";
  /** Field and column: free text; currency of a new account or security. */
  public static final String NOTE = "Note";
  /** Field: quote feed id of a new security, column {@value #QUOTE_FEED}. */
  public static final String FEED = "Feed";
  /**
   * Field: the other account of a transfer (column {@value #OFFSET_ACCOUNT}), else column {@code Target}: transaction
   * UUID or {@code key=value} list (attributes, date range, members), depending on the type.
   */
  public static final String TARGET = "Target";
  /** Key of a row map that {@link #write} prints as a {@code #} comment line instead of a row. */
  public static final String COMMENT = "#";

  /** Column: the deposit account of the row. */
  public static final String CASH_ACCOUNT = "Cash Account";
  /** Column: the securities account of the row. */
  public static final String SECURITIES_ACCOUNT = "Securities Account";
  /** Column: the other account of a transfer. */
  public static final String OFFSET_ACCOUNT = "Offset Account";
  /** Column: the PP filter of a Filter or SetFilter row. */
  public static final String FILTER = "Filter";
  /** Column: the security name. */
  public static final String SECURITY_NAME = "Security Name";
  /** Column: the security ticker symbol. */
  public static final String TICKER_SYMBOL = "Ticker Symbol";
  /** Column: the quote feed of a new security. */
  public static final String QUOTE_FEED = "Quote Feed";

  /** All columns, in the documented order. */
  public static final List<String> COLUMNS = List.of(TYPE, CASH_ACCOUNT, SECURITIES_ACCOUNT, OFFSET_ACCOUNT, FILTER,
      DATE, SECURITY_NAME, ISIN, TICKER_SYMBOL, SHARES, VALUE, FEES, TAXES, NOTE, QUOTE_FEED, TARGET);

  /** The columns of pp 0.1, still read. */
  public static final List<String> LEGACY_COLUMNS =
      List.of(TYPE, OWNER, CASH, DATE, SECURITY, ISIN, TICKER, SHARES, VALUE, FEES, TAXES, NOTE, FEED, TARGET);

  /** Columns that only the pp 0.1 layout has ({@code Security Name} was accepted there as well). */
  private static final Set<String> LEGACY_ONLY = Set.of(OWNER, CASH, SECURITY, TICKER, FEED);

  /** Columns whose field has another name; the others are the same. */
  private static final Map<String, String> RENAMED_FIELDS =
      Map.of(SECURITY_NAME, SECURITY, TICKER_SYMBOL, TICKER, QUOTE_FEED, FEED);

  private static final Set<ChangeType> SECURITIES_ACCOUNT_ROWS = Set.of(ChangeType.BUY, ChangeType.SELL,
      ChangeType.DELIVERY_IN, ChangeType.DELIVERY_OUT, ChangeType.TRANSFER_SECURITY, ChangeType.PORTFOLIO);
  private static final Set<ChangeType> CASH_ACCOUNT_ROWS = Set.of(ChangeType.DEPOSIT, ChangeType.REMOVAL,
      ChangeType.INTEREST, ChangeType.FEES, ChangeType.TAXES, ChangeType.FEE_REFUND, ChangeType.TAX_REFUND,
      ChangeType.DIVIDEND, ChangeType.TRANSFER_CASH, ChangeType.ACCOUNT, ChangeType.SET_CLASSIFICATION);
  private static final Set<ChangeType> FILTER_ROWS = Set.of(ChangeType.FILTER, ChangeType.SET_FILTER);
  private static final Set<ChangeType> WITH_CASH = Set.of(ChangeType.BUY, ChangeType.SELL, ChangeType.PORTFOLIO);
  private static final Set<ChangeType> TRANSFERS = Set.of(ChangeType.TRANSFER_CASH, ChangeType.TRANSFER_SECURITY);

  /** Columns that hold plain decimals, where a {@code ;} file may use a decimal comma. */
  private static final Set<String> NUMERIC = Set.of(SHARES, VALUE, FEES, TAXES);

  private ChangeCsv() {}

  /**
   * Prints a changes CSV: the header with all {@link #COLUMNS}, then one record per row (fields as in
   * {@link ChangeApplier}, missing ones empty); a row with a {@link #COMMENT} key is printed as a comment line.
   */
  public static void write(final PrintStream out, final List<Map<String, String>> rows) {
    final var format = CSVFormat.DEFAULT.builder()
        .setHeader(COLUMNS.toArray(String[]::new))
        .setRecordSeparator('\n')
        .setCommentMarker('#')
        .get();
    try {
      final var printer = new CSVPrinter(out, format);
      for (final var row : rows) {
        if (row.containsKey(COMMENT)) {
          printer.printComment(row.get(COMMENT));
        } else {
          printer.printRecord(cells(row));
        }
      }
      printer.flush();
    } catch (final IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** One row (fields as in {@link ChangeApplier}) as a CSV line in {@link #COLUMNS} order, without separator. */
  public static String line(final Map<String, String> row) {
    return CSVFormat.DEFAULT.format(cells(row).toArray());
  }

  /** The cells of a row in {@link #COLUMNS} order. */
  private static List<String> cells(final Map<String, String> row) {
    final var type = ChangeType.fromLabel(row.getOrDefault(TYPE, "")).orElse(null);
    final var columns = columns(type, row.containsKey(OWNER) && type == ChangeType.SET_ACCOUNT ? CASH_ACCOUNT : null);
    final var byColumn = new HashMap<String, String>();
    row.forEach((field, value) -> {
      final var column = columns.get(field);
      if (column == null) {
        throw new IllegalArgumentException("field " + field + " has no column for " + type);
      }
      byColumn.put(column, value);
    });
    return COLUMNS.stream().map(c -> byColumn.getOrDefault(c, "")).toList();
  }

  /**
   * The column of each field for a row type ({@code null}: unknown type). {@code setAccountColumn} is the column of
   * {@link #OWNER} for {@code SetAccount} rows, which take either a deposit or a securities account.
   */
  static Map<String, String> columns(final ChangeType type, final String setAccountColumn) {
    final var columns = new HashMap<String, String>();
    for (final var field : LEGACY_COLUMNS) {
      columns.put(field, field);
    }
    RENAMED_FIELDS.forEach((column, field) -> columns.put(field, column));
    columns.remove(OWNER);
    columns.remove(CASH);
    if (type != null && SECURITIES_ACCOUNT_ROWS.contains(type)) {
      columns.put(OWNER, SECURITIES_ACCOUNT);
    } else if (type != null && CASH_ACCOUNT_ROWS.contains(type)) {
      columns.put(OWNER, CASH_ACCOUNT);
    } else if (type != null && FILTER_ROWS.contains(type)) {
      columns.put(OWNER, FILTER);
    } else if (type == ChangeType.SET_ACCOUNT && setAccountColumn != null) {
      columns.put(OWNER, setAccountColumn);
    }
    if (type != null && WITH_CASH.contains(type)) {
      columns.put(CASH, CASH_ACCOUNT);
    }
    if (type != null && TRANSFERS.contains(type)) {
      columns.put(TARGET, OFFSET_ACCOUNT);
    }
    return columns;
  }

  /** Warnings about a file using the layout or row types of pp 0.1 (empty when it uses the current ones). */
  public static List<String> deprecations(final List<ChangeRow> rows) {
    final var warnings = new ArrayList<String>();
    if (rows.stream().anyMatch(ChangeRow::legacy)) {
      warnings.add("the columns Owner, Cash, Security, Ticker and Feed are deprecated: use Cash Account, Securities"
          + " Account, Offset Account, Filter, Security Name, Ticker Symbol and Quote Feed (docs/changes-csv.md)");
    }
    rows.stream().map(r -> r.get(TYPE)).filter(ChangeType::isLegacyLabel).distinct().forEach(label ->
        warnings.add("row type " + label + " is deprecated: use " + ChangeType.fromLabel(label).orElseThrow().label()));
    return warnings;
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
      final var legacy = header.stream().anyMatch(LEGACY_ONLY::contains);
      for (final var record : parser) {
        final var line = parser.getCurrentLineNumber();
        if (record.size() > header.size()) {
          throw CliException.abort(file + " line " + line + ": more fields than header columns");
        }
        final var cells = new HashMap<String, String>();
        for (var i = 0; i < record.size(); i++) {
          final var column = header.get(i);
          cells.put(column, NUMERIC.contains(column) ? CsvInput.number(record.get(i), delimiter) : record.get(i));
        }
        if (cells.values().stream().anyMatch(v -> !v.isBlank())) {
          rows.add(legacy ? legacyRow(line, cells) : row(file, line, cells));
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

  /** A row of the current layout: cells by column to fields, with the column of each field for messages. */
  private static ChangeRow row(final String file, final long line, final Map<String, String> cells) {
    final var label = cells.getOrDefault(TYPE, "").strip();
    final var type = ChangeType.fromLabel(label).orElse(null);
    final Predicate<String> given = c -> !cells.getOrDefault(c, "").isBlank();
    String setAccountColumn = null;
    if (type == ChangeType.SET_ACCOUNT) {
      if (given.test(CASH_ACCOUNT) && given.test(SECURITIES_ACCOUNT)) {
        throw CliException.abort(file + " line " + line + " (SetAccount): give either Cash Account or Securities"
            + " Account, not both");
      }
      setAccountColumn = given.test(SECURITIES_ACCOUNT) ? SECURITIES_ACCOUNT : CASH_ACCOUNT;
    }
    final var columns = columns(type, setAccountColumn);
    final var fieldOf = new HashMap<String, String>();
    columns.forEach((field, column) -> fieldOf.put(column, field));
    final var values = new HashMap<String, String>();
    for (final var cell : cells.entrySet()) {
      final var field = fieldOf.get(cell.getKey());
      if (field != null) {
        values.put(field, cell.getValue());
      } else if (!cell.getValue().isBlank() && type != null) {
        throw CliException.abort(file + " line " + line + " (" + label + "): column " + cell.getKey()
            + " is not used by " + label);
      }
    }
    return new ChangeRow(line, values, columns, false);
  }

  /** A row of the pp 0.1 layout: columns are fields ({@code Security Name} is {@code Security}). */
  private static ChangeRow legacyRow(final long line, final Map<String, String> cells) {
    final var values = new HashMap<String, String>();
    cells.forEach((column, value) -> values.put(column.equals(SECURITY_NAME) ? SECURITY : column, value));
    final var columns = new HashMap<String, String>();
    LEGACY_COLUMNS.forEach(c -> columns.put(c, c));
    return new ChangeRow(line, values, columns, true);
  }

  private static List<String> header(final String file, final List<String> names) {
    final var header = new ArrayList<String>();
    for (final var raw : names) {
      final var column = raw.replace("\uFEFF", "").strip();
      if (!COLUMNS.contains(column) && !LEGACY_COLUMNS.contains(column)) {
        throw CliException.abort(file + ": unknown column '" + column + "' (allowed: " + String.join(",", COLUMNS)
            + ")");
      }
      if (header.contains(column)) {
        throw CliException.abort(file + ": duplicate column '" + column + "'");
      }
      header.add(column);
    }
    if (!header.contains(TYPE)) {
      throw CliException.abort(file + ": column " + TYPE + " is required");
    }
    final var legacy = header.stream().filter(LEGACY_ONLY::contains).toList();
    final var current = header.stream().filter(c -> !LEGACY_COLUMNS.contains(c) && !c.equals(SECURITY_NAME)).toList();
    if (!legacy.isEmpty() && !current.isEmpty()) {
      throw CliException.abort(file + ": columns of the old layout (" + String.join(", ", legacy)
          + ") mixed with the current ones (" + String.join(", ", current) + ")");
    }
    return header;
  }
}
