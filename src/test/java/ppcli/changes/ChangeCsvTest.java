// SPDX-License-Identifier: Apache-2.0
package ppcli.changes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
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
        ﻿Type,Cash Account,Value,Note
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
  void mapsTheAccountColumnsByRowType() throws IOException {
    final var csv = Fixtures.write(dir, "c.csv", """
        Type,Cash Account,Securities Account,Offset Account,Filter,Security Name,Ticker Symbol,Quote Feed,Target
        Buy,Cash A,Depot,,,Alpha,ALF,,
        Deposit,Cash A,,,,,,,
        TransferCash,Cash A,,Cash B,,,,,
        TransferSecurity,,Depot,Depot 2,,Alpha,,,
        SetFilter,,,,Mine,,,,add=Depot
        SetAccount,,Depot,,,,,,contractFee=1%
        Security,,,,,Beta,BET,YAHOO,
        """);
    final var rows = ChangeCsv.read(csv);
    assertEquals(List.of("Depot", "Cash A"), List.of(rows.get(0).get(ChangeCsv.OWNER),
        rows.get(0).get(ChangeCsv.CASH)));
    assertEquals("ALF", rows.get(0).get(ChangeCsv.TICKER));
    assertEquals("Cash A", rows.get(1).get(ChangeCsv.OWNER));
    assertEquals("Cash B", rows.get(2).get(ChangeCsv.TARGET));
    assertEquals("Offset Account", rows.get(2).column(ChangeCsv.TARGET));
    assertEquals(List.of("Depot", "Depot 2"), List.of(rows.get(3).get(ChangeCsv.OWNER),
        rows.get(3).get(ChangeCsv.TARGET)));
    assertEquals("Mine", rows.get(4).get(ChangeCsv.OWNER));
    assertEquals("Securities Account", rows.get(5).column(ChangeCsv.OWNER));
    assertEquals(List.of("Beta", "YAHOO"), List.of(rows.get(6).get(ChangeCsv.SECURITY),
        rows.get(6).get(ChangeCsv.FEED)));
    assertEquals(List.of(), ChangeCsv.deprecations(rows));
  }

  @Test
  void rejectsAColumnTheRowTypeDoesNotUse() throws IOException {
    assertMessage("Type,Securities Account,Value\nDeposit,Depot,1\n", "line 2 (Deposit): column Securities Account is"
        + " not used by Deposit");
    assertMessage("Type,Offset Account,Cash Account\nDeposit,Cash B,Cash A\n", "column Offset Account is not used");
    assertMessage("Type,Cash Account,Securities Account,Target\nSetAccount,Cash A,Depot,contractFee=1%\n",
        "give either Cash Account or Securities Account, not both");
  }

  @Test
  void acceptsTheLayoutAndRowTypesOfVersion01WithAWarning() throws IOException {
    final var csv = Fixtures.write(dir, "legacy.csv", """
        Owner,Cash,Date,Type,Security Name,ISIN,Ticker,Shares,Value,Note,Target
        Depot,Cash A,2025-01-02,Buy,Alpha,,,1,50,,
        ,,2025-01-02,Price,,XX1,,,50,,
        Mine,,,SetGroup,,,,,,,add=Depot
        """);
    final var rows = ChangeCsv.read(csv);
    assertEquals("Alpha", rows.getFirst().get(ChangeCsv.SECURITY));
    assertEquals(List.of("Depot", "Cash A"), List.of(rows.get(0).get(ChangeCsv.OWNER),
        rows.get(0).get(ChangeCsv.CASH)));
    assertEquals("Owner", rows.getFirst().column(ChangeCsv.OWNER));
    final var warnings = ChangeCsv.deprecations(rows);
    assertEquals(3, warnings.size(), warnings.toString());
    assertTrue(warnings.get(0).startsWith("the columns Owner, Cash, Security, Ticker and Feed are deprecated"));
    assertTrue(warnings.contains("row type Price is deprecated: use Quote"), warnings.toString());
    assertTrue(warnings.contains("row type SetGroup is deprecated: use SetFilter"), warnings.toString());
  }

  @Test
  void writesTheColumnsOfEachRowType() {
    final var out = new ByteArrayOutputStream();
    ChangeCsv.write(new PrintStream(out, true, StandardCharsets.UTF_8), List.of(
        Map.of(ChangeCsv.TYPE, "Buy", ChangeCsv.OWNER, "Depot", ChangeCsv.CASH, "Cash A",
            ChangeCsv.TICKER, "ALF"),
        Map.of(ChangeCsv.COMMENT, "a comment"),
        Map.of(ChangeCsv.TYPE, "TransferCash", ChangeCsv.OWNER, "Cash A", ChangeCsv.TARGET, "Cash B")));
    assertEquals(String.join(",", ChangeCsv.COLUMNS) + "\n"
        + "Buy,Cash A,Depot,,,,,,ALF,,,,,,,\n"
        + "# a comment\n"
        + "TransferCash,Cash A,,Cash B,,,,,,,,,,,,\n", out.toString(StandardCharsets.UTF_8));
  }

  @Test
  void rejectsBadHeaders() throws IOException {
    assertMessage("Type,Cash Account,Foo\nDeposit,A,\n", "unknown column 'Foo'");
    assertMessage("Type,Cash Account,Cash Account\nDeposit,A,B\n", "duplicate column");
    assertMessage("Cash Account,Value\nA,1\n", "column Type is required");
    assertMessage("Type,Cash Account\n", "no rows");
    assertMessage("Type,Cash Account\nDeposit,A,extra\n", "more fields than header columns");
    assertMessage("Type,Owner,Cash Account\nDeposit,A,B\n", "columns of the old layout (Owner) mixed with the current"
        + " ones (Cash Account)");
  }

  private void assertMessage(final String content, final String expected) throws IOException {
    final var csv = Fixtures.write(dir, "bad.csv", content);
    final var e = assertThrows(CliException.class, () -> ChangeCsv.read(csv));
    assertTrue(e.getMessage().contains(expected), e.getMessage());
  }
}
