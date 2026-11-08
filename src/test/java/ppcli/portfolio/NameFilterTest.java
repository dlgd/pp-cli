// SPDX-License-Identifier: Apache-2.0
package ppcli.portfolio;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class NameFilterTest {

  @Test
  void matchesAnyCaseInsensitiveSubstring() {
    final var filter = NameFilter.parse("savings, Insurer");
    assertTrue(filter.test("Savings cash"));
    assertTrue(filter.test("Contract INSURER"));
    assertFalse(filter.test("Broker"));
    assertFalse(filter.test(null));
    assertTrue(filter.testAny(null, "x savings"));
  }

  @Test
  void emptyFilterMatchesEverything() {
    assertTrue(NameFilter.parse(null).test("anything"));
    assertTrue(NameFilter.parse(" , ").test(null));
  }
}
