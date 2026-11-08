// SPDX-License-Identifier: Apache-2.0
package ppcli.output;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;

/** A plain-text table with aligned columns (left or right aligned), meant for humans and LLMs alike. */
public final class TextTable {
  private final String indent;
  private final List<String> headers = new ArrayList<>();
  private final List<Boolean> rightAligned = new ArrayList<>();
  private final List<List<String>> rows = new ArrayList<>();

  private TextTable(final String indent) {
    this.indent = indent;
  }

  /** A new table whose lines start with {@code indent}. */
  public static TextTable indented(final String indent) {
    return new TextTable(indent);
  }

  /** A new table without indentation. */
  public static TextTable create() {
    return new TextTable("");
  }

  /** Adds a left-aligned column. */
  public TextTable left(final String header) {
    return column(header, false);
  }

  /** Adds a right-aligned column (numbers). */
  public TextTable right(final String header) {
    return column(header, true);
  }

  private TextTable column(final String header, final boolean right) {
    headers.add(header);
    rightAligned.add(right);
    return this;
  }

  /** Adds a row; missing trailing cells are empty and {@code null} cells print as empty. */
  public TextTable row(final Object... cells) {
    if (cells.length > headers.size()) {
      throw new IllegalArgumentException("row has " + cells.length + " cells, table has " + headers.size() + " "
          + "columns");
    }
    rows.add(IntStream.range(0, headers.size())
        .mapToObj(i -> i < cells.length ? Objects.toString(cells[i], "") : "")
        .toList());
    return this;
  }

  /** Whether no row was added. */
  public boolean isEmpty() {
    return rows.isEmpty();
  }

  /** The rendered lines, optionally starting with the header line; trailing blanks are stripped. */
  public List<String> lines(final boolean withHeader) {
    final var widths = IntStream.range(0, headers.size())
        .map(i -> {
          final var cells = rows.stream().mapToInt(r -> r.get(i).length()).max().orElse(0);
          return withHeader ? Math.max(cells, headers.get(i).length()) : cells;
        })
        .toArray();
    final var out = new ArrayList<String>();
    if (withHeader) {
      out.add(line(headers, widths));
    }
    rows.forEach(r -> out.add(line(r, widths)));
    return out;
  }

  /** Prints the rows, optionally with a header line. */
  public void print(final PrintStream out, final boolean withHeader) {
    lines(withHeader).forEach(out::println);
  }

  private String line(final List<String> cells, final int[] widths) {
    final var b = new StringBuilder(indent);
    for (var i = 0; i < cells.size(); i++) {
      final var cell = cells.get(i);
      final var pad = " ".repeat(widths[i] - cell.length());
      if (i > 0) {
        b.append("  ");
      }
      b.append(rightAligned.get(i) ? pad + cell : cell + pad);
    }
    return b.toString().stripTrailing();
  }
}
