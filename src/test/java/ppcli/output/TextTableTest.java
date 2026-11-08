// SPDX-License-Identifier: Apache-2.0
package ppcli.output;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

class TextTableTest {

  @Test
  void alignsColumns() {
    final var table = TextTable.indented("  ").left("name").right("value").row("a", "1.00").row("long", "123.45");
    assertEquals(List.of("  name   value", "  a       1.00", "  long  123.45"), table.lines(true));
    assertEquals(List.of("  a       1.00", "  long  123.45"), table.lines(false));
  }

  @Test
  void nullAndMissingCellsAreEmpty() {
    assertEquals(List.of("x"), TextTable.create().left("a").left("b").row("x", null).lines(false));
    assertEquals(List.of("x"), TextTable.create().left("a").left("b").row("x").lines(false));
  }

  @Test
  void rejectsTooManyCells() {
    assertThrows(IllegalArgumentException.class, () -> TextTable.create().left("a").row("x", "y"));
  }

  @Test
  void numberStyles() {
    final var value = Numbers.shares(312345679L);
    assertEquals("3.1235", NumberStyle.DEFAULT.shares(value));
    assertEquals("3.12345679", NumberStyle.PRECISE.shares(value));
    assertEquals("-", NumberStyle.DEFAULT.money(null));
    assertEquals("1000.01", NumberStyle.DEFAULT.money(Numbers.amount(100001)));
  }
}
