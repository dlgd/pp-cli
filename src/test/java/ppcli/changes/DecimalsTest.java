// SPDX-License-Identifier: Apache-2.0
package ppcli.changes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import ppcli.cli.CliException;

class DecimalsTest {

  @ParameterizedTest
  @CsvSource({"0, 0", "1, 100", "1000.005, 100001", "1000.004, 100000", "0.1, 10", "11062.62, 1106262", " 7 , 700"})
  void amountsRoundHalfUpToCents(final String text, final long cents) {
    assertEquals(cents, Decimals.amount(text));
  }

  @Test
  void sharesAndPricesHaveEightDecimals() {
    assertEquals(312345679L, Decimals.shares("3.123456789"));
    assertEquals(5512345679L, Decimals.price("55.123456789"));
    assertEquals(285221990000L, Decimals.shares("2852.2199"));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "1,5", "abc", "-1", "1e400"})
  void rejectsBadNumbers(final String text) {
    assertThrows(CliException.class, () -> Decimals.amount(text));
  }
}
