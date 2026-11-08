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

class ChangeCsvTest {
  @TempDir
  Path dir;

  @Test
  void readsRowsWithLineNumbersSkippingCommentsAndBlankRows() throws IOException {
    final var csv = Fixtures.write(dir, "c.csv", """
        ﻿Type,Owner,Value,Note
        # a comment
        Deposit,Cash A,1,"quoted, with comma"
        ,,,

        Removal,Cash A,2,
        """);
    final var rows = ChangeCsv.read(csv);
    assertEquals(2, rows.size());
    assertEquals(3, rows.getFirst().line());
    assertEquals("quoted, with comma", rows.getFirst().note());
    assertEquals(6, rows.get(1).line());
    assertEquals("", rows.get(1).get(ChangeCsv.SECURITY), "missing columns read as empty");
  }

  @Test
  void acceptsTheLegacyHeader() throws IOException {
    final var csv = Fixtures.write(dir, "legacy.csv",
        "Owner,Cash,Date,Type,Security Name,ISIN,Ticker,Shares,Value,Note\nDepot,Cash A,2025-01-02,Buy,Alpha,,,1,50,\n");
    assertEquals("Alpha", ChangeCsv.read(csv).getFirst().get(ChangeCsv.SECURITY));
  }

  @Test
  void rejectsBadHeaders() throws IOException {
    assertMessage("Type,Owner,Foo\nDeposit,A,\n", "unknown column 'Foo'");
    assertMessage("Type,Owner,Owner\nDeposit,A,B\n", "duplicate column");
    assertMessage("Owner,Value\nA,1\n", "column Type is required");
    assertMessage("Type,Owner\n", "no rows");
    assertMessage("Type,Owner\nDeposit,A,extra\n", "more fields than header columns");
  }

  private void assertMessage(final String content, final String expected) throws IOException {
    final var csv = Fixtures.write(dir, "bad.csv", content);
    final var e = assertThrows(CliException.class, () -> ChangeCsv.read(csv));
    assertTrue(e.getMessage().contains(expected), e.getMessage());
  }
}
