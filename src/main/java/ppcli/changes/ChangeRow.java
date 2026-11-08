// SPDX-License-Identifier: Apache-2.0
package ppcli.changes;

import java.util.Map;
import ppcli.cli.CliException;

/**
 * One data row of a changes CSV.
 *
 * @param line physical line number in the file (for error messages)
 * @param values cell values by column name
 */
public record ChangeRow(long line, Map<String, String> values) {

  public ChangeRow {
    values = Map.copyOf(values);
  }

  /** The trimmed value of {@code column}, empty when missing. */
  public String get(final String column) {
    return values.getOrDefault(column, "").strip();
  }

  /** Whether {@code column} has a non-blank value. */
  public boolean has(final String column) {
    return !get(column).isEmpty();
  }

  /** The trimmed value of {@code column}, or abort when it is blank. */
  public String require(final String column) {
    if (!has(column)) {
      throw CliException.abort("column " + column + " is required for " + get(ChangeCsv.TYPE));
    }
    return get(column);
  }

  /** The Note column as is (not trimmed), or null when blank. */
  public String note() {
    final var note = values.getOrDefault(ChangeCsv.NOTE, "");
    return note.isBlank() ? null : note;
  }

  /** Whether the row references a security (ISIN, Ticker or Security column). */
  public boolean hasSecurity() {
    return has(ChangeCsv.ISIN) || has(ChangeCsv.TICKER) || has(ChangeCsv.SECURITY);
  }
}
