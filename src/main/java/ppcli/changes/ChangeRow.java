// SPDX-License-Identifier: Apache-2.0
package ppcli.changes;

import java.util.Map;
import ppcli.cli.CliException;

/**
 * One data row of a changes CSV, by field (see {@link ChangeCsv}).
 *
 * @param line physical line number in the file (for error messages)
 * @param values cell values by field
 * @param columns the CSV column of each field, for error messages
 * @param legacy whether the row comes from a file with the column layout of pp 0.1
 */
public record ChangeRow(long line, Map<String, String> values, Map<String, String> columns, boolean legacy) {

  public ChangeRow {
    values = Map.copyOf(values);
    columns = Map.copyOf(columns);
  }

  /** A row of the current layout whose columns are given by its type (tests). */
  public ChangeRow(final long line, final Map<String, String> values) {
    this(line, values, ChangeCsv.columns(ChangeType.fromLabel(values.getOrDefault(ChangeCsv.TYPE, "").strip())
        .orElse(null), ChangeCsv.CASH_ACCOUNT), false);
  }

  /** The trimmed value of {@code field}, empty when missing. */
  public String get(final String field) {
    return values.getOrDefault(field, "").strip();
  }

  /** Whether {@code field} has a non-blank value. */
  public boolean has(final String field) {
    return !get(field).isEmpty();
  }

  /** The CSV column a field is read from, for messages. */
  public String column(final String field) {
    return columns.getOrDefault(field, field);
  }

  /** The trimmed value of {@code field}, or abort when it is blank. */
  public String require(final String field) {
    if (!has(field)) {
      throw CliException.abort("column " + column(field) + " is required for " + get(ChangeCsv.TYPE));
    }
    return get(field);
  }

  /** The Note field as is (not trimmed), or null when blank. */
  public String note() {
    final var note = values.getOrDefault(ChangeCsv.NOTE, "");
    return note.isBlank() ? null : note;
  }

  /** Whether the row references a security (ISIN, ticker symbol or security name). */
  public boolean hasSecurity() {
    return has(ChangeCsv.ISIN) || has(ChangeCsv.TICKER) || has(ChangeCsv.SECURITY);
  }
}
