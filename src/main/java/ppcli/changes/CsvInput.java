// SPDX-License-Identifier: Apache-2.0
package ppcli.changes;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import ppcli.cli.CliException;

/**
 * What the CSV readers accept besides plain RFC 4180: a UTF-8 byte order mark, and the {@code ;}-separated files that
 * spreadsheets write in locales with a decimal comma (Excel in French, German…), where {@code 12,34} means 12.34.
 */
public final class CsvInput {
  private static final Pattern DECIMAL_COMMA = Pattern.compile("\\s*-?\\d+,\\d+\\s*");

  private CsvInput() {}

  /**
   * The field delimiter of {@code csv}: {@code ;} when its header (first line that is not blank or a {@code #}
   * comment) has a {@code ;} and no {@code ,}, else {@code ,}.
   */
  public static char delimiter(final Path csv) {
    try (final var lines = Files.lines(csv, StandardCharsets.UTF_8)) {
      final var header = lines.map(l -> l.replace("\uFEFF", ""))
          .filter(l -> !l.isBlank() && !l.stripLeading().startsWith("#"))
          .findFirst()
          .orElse("");
      return header.contains(";") && !header.contains(",") ? ';' : ',';
    } catch (final IOException | UncheckedIOException e) {
      throw CliException.abort("cannot read " + csv.getFileName() + ": " + e.getMessage());
    }
  }

  /**
   * A number as read from a file with {@code delimiter}: in a {@code ;} file a decimal comma ({@code 12,34}) becomes
   * {@code 12.34}; anything else is returned unchanged (so {@code 1,234.5} or {@code 1 234,5} still fail to parse).
   */
  public static String number(final String value, final char delimiter) {
    return delimiter == ';' && DECIMAL_COMMA.matcher(value).matches() ? value.replace(',', '.') : value;
  }
}
