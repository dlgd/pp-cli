// SPDX-License-Identifier: Apache-2.0
package ppcli.changes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ppcli.cli.CliException;
import ppcli.testing.Fixtures;

/** Semicolon-separated CSVs with decimal commas, as Excel writes them in French or German. */
class CsvInputTest {
  @TempDir
  Path dir;

  @Test
  void detectsTheDelimiterFromTheHeader() throws IOException {
    assertEquals(';', CsvInput.delimiter(Fixtures.write(dir, "a.csv", "﻿# note, with comma\nType;Value\n")));
    assertEquals(',', CsvInput.delimiter(Fixtures.write(dir, "b.csv", "Type,Value\nDeposit;x,1\n")));
    assertEquals(',', CsvInput.delimiter(Fixtures.write(dir, "c.csv", "Type\nDeposit\n")));
  }

  @Test
  void convertsOnlyPlainDecimalCommasInSemicolonFiles() {
    assertEquals("12.34", CsvInput.number("12,34", ';'));
    assertEquals("-0.5", CsvInput.number("-0,5", ';'));
    assertEquals("12,34", CsvInput.number("12,34", ','), "never in a comma file");
    assertEquals("1 234,5", CsvInput.number("1 234,5", ';'), "thousands separators are left to fail");
    assertEquals("1,234.5", CsvInput.number("1,234.5", ';'));
  }

  @Test
  void readsAnExcelChangesCsv() throws IOException {
    final var csv = Fixtures.write(dir, "excel.csv", "﻿Type;Cash Account;Date;Shares;Value;Note\r\n"
        + "Deposit;Cash A;2025-01-02;;1234,56;\"virement; janvier\"\r\n\r\n");
    final var row = ChangeCsv.read(csv).getFirst();
    assertEquals("1234.56", row.get(ChangeCsv.VALUE));
    assertEquals("virement; janvier", row.note());
    assertEquals(1234_56L, Decimals.amount(row.get(ChangeCsv.VALUE)));
  }

  @Test
  void thousandsSeparatorsStillAbort() throws IOException {
    final var csv = Fixtures.write(dir, "t.csv", "Type;Cash Account;Value\nDeposit;Cash A;1 234,56\n");
    final var value = ChangeCsv.read(csv).getFirst().get(ChangeCsv.VALUE);
    final var e = assertThrows(CliException.class, () -> Decimals.amount(value));
    assertTrue(e.getMessage().contains("bad amount"), e.getMessage());
  }
}
