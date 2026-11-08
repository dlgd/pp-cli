// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import name.abuchen.portfolio.model.ClientFactory;
import name.abuchen.portfolio.model.LatestSecurityPrice;
import name.abuchen.portfolio.model.SecurityPrice;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ppcli.cli.ExitCode;
import ppcli.portfolio.PortfolioFiles;
import ppcli.portfolio.Resolver;
import ppcli.testing.CliRunner;
import ppcli.testing.Fixtures;

class PricesCommandTest {
  @TempDir
  Path dir;
  Path file;

  /** Alpha Fund: 50 on 2025-01-02 (fixture), 51.123456789 on 2025-01-03, 52 on 2025-01-06, latest 53 on 2025-01-07. */
  @BeforeEach
  void setUp() throws IOException {
    final var client = Fixtures.client();
    final var alpha = Resolver.security(client, Fixtures.ALPHA_ISIN, null, null);
    alpha.addPrice(new SecurityPrice(LocalDate.of(2025, 1, 3), 51_12345679L));
    alpha.addPrice(new SecurityPrice(LocalDate.of(2025, 1, 6), 52_00000000L));
    alpha.setLatest(new LatestSecurityPrice(LocalDate.of(2025, 1, 7), 53_00000000L));
    file = dir.resolve("prices.xml");
    ClientFactory.save(client, file.toFile());
  }

  @Test
  void printsPricesAndTheLatestQuote() {
    final var run = CliRunner.run("prices", file, "alpha", "--from", "2025-01-03");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertEquals("""
        == Alpha Fund (XX0000000001, , EUR, feed MANUAL)
          2025-01-03  51.1235
          2025-01-06  52.0000
          2 prices; latest quote 2025-01-07 53.0000
        """, run.out());
  }

  @Test
  void jsonHasExactPricesAndTheLatestQuoteApart() {
    final var run = CliRunner.run("prices", file, "XX0000000001", "--to", "2025-01-03", "--json");
    final var alpha = JsonParser.parseString(run.out()).getAsJsonArray().get(0).getAsJsonObject();
    final var prices = alpha.getAsJsonArray("prices");
    assertEquals(2, prices.size());
    assertEquals("51.12345679", prices.get(1).getAsJsonObject().get("price").getAsBigDecimal().toPlainString());
    assertEquals("2025-01-07", alpha.getAsJsonObject("latest").get("date").getAsString());
  }

  @Test
  void csvMarksTheLatestQuote() {
    final var run = CliRunner.run("prices", file, "alpha", "--from", "2025-01-06", "--csv");
    assertEquals("""
        Security,ISIN,Ticker,Kind,Date,Price
        Alpha Fund,XX0000000001,,price,2025-01-06,52
        Alpha Fund,XX0000000001,,latest,2025-01-07,53
        """, run.out());
  }

  @Test
  void changesCsvRoundTripsThroughApply() throws IOException {
    final var export = CliRunner.run("prices", file, "alpha", "--as-changes");
    assertEquals(ExitCode.OK, export.exitCode(), export.err());
    assertFalse(export.out().contains("2025-01-07"), "latest quote is not a stored price");
    final var cleared = dir.resolve("cleared.xml");
    CliRunner.run("apply", file, cleared, Fixtures.write(dir, "clear.csv",
        "Type,ISIN,Target\nDeletePrice,XX0000000001,from=2025-01-01\n"), "--yes");
    final var restored = dir.resolve("restored.xml");
    final var run = CliRunner.run("apply", cleared, restored, Fixtures.write(dir, "export.csv", export.out()));
    assertEquals(ExitCode.OK, run.exitCode(), run.err());

    final var before = Resolver.security(PortfolioFiles.load(file), Fixtures.ALPHA_ISIN, null, null).getPrices();
    final var after = Resolver.security(PortfolioFiles.load(restored), Fixtures.ALPHA_ISIN, null, null).getPrices();
    assertEquals(before.stream().map(SecurityPrice::toString).toList(),
        after.stream().map(SecurityPrice::toString).toList());
    assertTrue(CliRunner.run("cmp", file, restored).out().contains("securities 4 -> 4\ncross-entry"));
  }

  @Test
  void rejectsUnknownSecuritiesAndConflictingFormats() {
    assertEquals(ExitCode.ABORT, CliRunner.run("prices", file, "nothing").exitCode());
    assertEquals(ExitCode.USAGE, CliRunner.run("prices", file, "alpha", "--csv", "--json").exitCode());
    assertEquals(ExitCode.USAGE, CliRunner.run("prices", file).exitCode());
  }

  @Test
  void invalidPricesBecomeDeletePriceRowsThatRemoveThem() throws IOException {
    final var client = PortfolioFiles.load(file);
    final var alpha = Resolver.security(client, Fixtures.ALPHA_ISIN, null, null);
    alpha.addPrice(new SecurityPrice(LocalDate.of(6, 8, 11), 65265_00000000L));
    alpha.addPrice(new SecurityPrice(LocalDate.of(37, 6, 8), 66127_00000000L));
    alpha.addPrice(new SecurityPrice(LocalDate.of(2099, 1, 1), 1_00000000L));
    final var junk = dir.resolve("junk.xml");
    ClientFactory.save(client, junk.toFile());

    final var text = CliRunner.run("prices", junk, "", "--invalid");
    assertEquals(ExitCode.OK, text.exitCode(), text.err());
    assertTrue(text.out().contains("0006-08-11  65265.0000") && text.out().contains("2099-01-01"), text.out());
    assertFalse(text.out().contains("2025-01-03"), "valid prices are left out");
    assertFalse(text.out().contains("Beta"), "securities without invalid prices are left out");
    assertTrue(text.err().contains("1 security with 3 prices dated before 1900-01-01 or after 2025-02-01"),
        text.err());

    final var changes = CliRunner.run("prices", junk, "", "--invalid", "--as-changes");
    assertEquals("""
        Type,Owner,Cash,Date,Security,ISIN,Ticker,Shares,Value,Fees,Taxes,Note,Feed,Target
        DeletePrice,,,,,XX0000000001,,,,,,,,to=1899-12-31
        DeletePrice,,,,,XX0000000001,,,,,,,,from=2025-02-02
        """, changes.out());
    final var out = dir.resolve("out.xml");
    final var apply = CliRunner.run("apply", junk, out, Fixtures.write(dir, "junk.csv", changes.out()), "--yes");
    assertEquals(ExitCode.OK, apply.exitCode(), apply.err());
    assertEquals(3, Resolver.security(PortfolioFiles.load(out), Fixtures.ALPHA_ISIN, null, null).getPrices().size());
    assertEquals(ExitCode.USAGE, CliRunner.run("prices", junk, "", "--invalid", "--to", "2025-01-01").exitCode());
  }

  @Test
  void setPrintsPriceRowsForTheOneMatchingSecurity() throws IOException {
    final var run = CliRunner.run("prices", file, "alpha", "--set", "2025-01-31=54.5;2025-02-01=55");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertEquals("""
        Type,Owner,Cash,Date,Security,ISIN,Ticker,Shares,Value,Fees,Taxes,Note,Feed,Target
        Price,,,2025-01-31,,XX0000000001,,,54.5,,,,,
        Price,,,2025-02-01,,XX0000000001,,,55,,,,,
        """, run.out());
    assertTrue(run.err().contains("Alpha Fund 2025-01-31 54.5000  (stored before: 2025-01-06 52.0000)"), run.err());
    final var out = dir.resolve("out.xml");
    assertEquals(ExitCode.OK, CliRunner.run("apply", file, out, Fixtures.write(dir, "set.csv", run.out())).exitCode());
    assertEquals(5, Resolver.security(PortfolioFiles.load(out), Fixtures.ALPHA_ISIN, null, null).getPrices().size());

    assertEquals(ExitCode.ABORT, CliRunner.run("prices", file, "", "--set", "2025-01-31=1").exitCode(),
        "several securities");
    assertEquals(ExitCode.USAGE, CliRunner.run("prices", file, "alpha", "--set", "2025-01-31").exitCode());
    assertEquals(ExitCode.ABORT, CliRunner.run("prices", file, "alpha", "--set", "2025-01-31=-1").exitCode());
    assertEquals(ExitCode.USAGE, CliRunner.run("prices", file, "alpha", "--set", "2025-01-31=1", "--json").exitCode());
  }

  @Test
  void importReadsDateAndPriceColumnsWithAnOptionalSecurity() throws IOException {
    final var csv = Fixtures.write(dir, "statement.csv", """
        Date,Security,Price,Comment
        2025-01-31,Beta,10.5,from the statement
        2025-01-31,XX0000000001,54,
        """);
    final var run = CliRunner.run("prices", file, "", "--import", csv);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertEquals("""
        Type,Owner,Cash,Date,Security,ISIN,Ticker,Shares,Value,Fees,Taxes,Note,Feed,Target
        Price,,,2025-01-31,,,BETA,,10.5,,,,,
        Price,,,2025-01-31,,XX0000000001,,,54,,,,,
        """, run.out());
    final var single = Fixtures.write(dir, "alpha.csv", "Date,Value\n2025-01-31,54\n");
    assertTrue(CliRunner.run("prices", file, "alpha", "--import", single).out().contains("Price,,,2025-01-31,,XX0000000001"));
    final var none = CliRunner.run("prices", file, "", "--import", single);
    assertEquals(ExitCode.ABORT, none.exitCode());
    assertTrue(none.err().contains("alpha.csv line 2"), none.err());
    assertEquals(ExitCode.ABORT, CliRunner.run("prices", file, "", "--import",
        Fixtures.write(dir, "bad.csv", "Day,Price\n2025-01-31,1\n")).exitCode());
  }
}
