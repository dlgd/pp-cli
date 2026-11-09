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

class QuotesCommandTest {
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
    file = dir.resolve("quotes.xml");
    ClientFactory.save(client, file.toFile());
  }

  @Test
  void printsQuotesAndTheLatestQuote() {
    final var run = CliRunner.run("quotes", "-f", file, "alpha", "--from", "2025-01-03");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertEquals("""
        == Alpha Fund (XX0000000001, , EUR, feed MANUAL)
          2025-01-03  51.1235
          2025-01-06  52.0000
          2 quotes; latest quote 2025-01-07 53.0000
        """, run.out());
  }

  @Test
  void jsonHasExactQuotesAndTheLatestQuoteApart() {
    final var run = CliRunner.run("quotes", "-f", file, "XX0000000001", "--to", "2025-01-03", "--format", "json");
    final var alpha = JsonParser.parseString(run.out()).getAsJsonArray().get(0).getAsJsonObject();
    final var quotes = alpha.getAsJsonArray("quotes");
    assertEquals(2, quotes.size());
    assertEquals("51.12345679", quotes.get(1).getAsJsonObject().get("quote").getAsBigDecimal().toPlainString());
    assertEquals("2025-01-07", alpha.getAsJsonObject("latest").get("date").getAsString());
  }

  @Test
  void csvMarksTheLatestQuote() {
    final var run = CliRunner.run("quotes", "-f", file, "alpha", "--from", "2025-01-06", "--format", "csv");
    assertEquals("""
        Security Name,ISIN,Ticker Symbol,Kind,Date,Quote
        Alpha Fund,XX0000000001,,quote,2025-01-06,52
        Alpha Fund,XX0000000001,,latest,2025-01-07,53
        """, run.out());
  }

  @Test
  void changesCsvRoundTripsThroughApply() throws IOException {
    final var export = CliRunner.run("quotes", "-f", file, "alpha", "--format", "changes");
    assertEquals(ExitCode.OK, export.exitCode(), export.err());
    assertFalse(export.out().contains("2025-01-07"), "latest quote is not a stored quote");
    final var cleared = dir.resolve("cleared.xml");
    CliRunner.run("apply", Fixtures.write(dir, "clear.csv",
        "Type,ISIN,Target\nDeleteQuote,XX0000000001,from=2025-01-01\n"), "-f", file, "-o", cleared, "--yes");
    final var restored = dir.resolve("restored.xml");
    final var run = CliRunner.run("apply", Fixtures.write(dir, "export.csv", export.out()), "-f", cleared, "-o",
        restored);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());

    final var before = Resolver.security(PortfolioFiles.load(file), Fixtures.ALPHA_ISIN, null, null).getPrices();
    final var after = Resolver.security(PortfolioFiles.load(restored), Fixtures.ALPHA_ISIN, null, null).getPrices();
    assertEquals(before.stream().map(SecurityPrice::toString).toList(),
        after.stream().map(SecurityPrice::toString).toList());
    assertTrue(CliRunner.run("diff", file, restored).out().contains("securities 4 -> 4\ncross-entry"));
  }

  @Test
  void rejectsUnknownSecuritiesAndConflictingFormats() {
    assertEquals(ExitCode.ABORT, CliRunner.run("quotes", "-f", file, "nothing").exitCode());
    assertEquals(ExitCode.USAGE, CliRunner.run("quotes", "-f", file, "alpha", "--format", "csv", "--format",
        "json").exitCode());
    final var all = CliRunner.run("quotes", "-f", file);
    assertEquals(ExitCode.OK, all.exitCode(), all.err());
    assertTrue(all.out().contains("== Alpha Fund") && all.out().contains("== Beta"), "all securities by default");
  }

  @Test
  void invalidQuotesBecomeDeleteQuoteRowsThatRemoveThem() throws IOException {
    final var client = PortfolioFiles.load(file);
    final var alpha = Resolver.security(client, Fixtures.ALPHA_ISIN, null, null);
    alpha.addPrice(new SecurityPrice(LocalDate.of(6, 8, 11), 65265_00000000L));
    alpha.addPrice(new SecurityPrice(LocalDate.of(37, 6, 8), 66127_00000000L));
    alpha.addPrice(new SecurityPrice(LocalDate.of(2099, 1, 1), 1_00000000L));
    final var junk = dir.resolve("junk.xml");
    ClientFactory.save(client, junk.toFile());

    final var text = CliRunner.run("quotes", "-f", junk, "--invalid");
    assertEquals(ExitCode.OK, text.exitCode(), text.err());
    assertTrue(text.out().contains("0006-08-11  65265.0000") && text.out().contains("2099-01-01"), text.out());
    assertFalse(text.out().contains("2025-01-03"), "valid quotes are left out");
    assertFalse(text.out().contains("Beta"), "securities without invalid quotes are left out");
    assertTrue(text.err().contains("1 security with 3 quotes dated before 1900-01-01 or after 2025-02-01"),
        text.err());

    final var changes = CliRunner.run("quotes", "-f", junk, "--invalid", "--format", "changes");
    assertEquals("""
        Type,Cash Account,Securities Account,Offset Account,Filter,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,\
        Fees,Taxes,Note,Quote Feed,Target
        DeleteQuote,,,,,,,XX0000000001,,,,,,,,to=1899-12-31
        DeleteQuote,,,,,,,XX0000000001,,,,,,,,from=2025-02-02
        """, changes.out());
    final var out = dir.resolve("out.xml");
    final var apply = CliRunner.run("apply", Fixtures.write(dir, "junk.csv", changes.out()), "-f", junk, "-o", out,
        "--yes");
    assertEquals(ExitCode.OK, apply.exitCode(), apply.err());
    assertEquals(3, Resolver.security(PortfolioFiles.load(out), Fixtures.ALPHA_ISIN, null, null).getPrices().size());
    assertEquals(ExitCode.USAGE, CliRunner.run("quotes", "-f", junk, "--invalid", "--to", "2025-01-01").exitCode());
  }

  @Test
  void setPrintsQuoteRowsForTheOneMatchingSecurity() throws IOException {
    final var run = CliRunner.run("quotes", "-f", file, "alpha", "--set", "2025-01-31=54.5;2025-02-01=55");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertEquals("""
        Type,Cash Account,Securities Account,Offset Account,Filter,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,\
        Fees,Taxes,Note,Quote Feed,Target
        Quote,,,,,2025-01-31,,XX0000000001,,,54.5,,,,,
        Quote,,,,,2025-02-01,,XX0000000001,,,55,,,,,
        """, run.out());
    assertTrue(run.err().contains("Alpha Fund 2025-01-31 54.5000  (stored before: 2025-01-06 52.0000)"), run.err());
    final var out = dir.resolve("out.xml");
    assertEquals(ExitCode.OK, CliRunner.run("apply", Fixtures.write(dir, "set.csv", run.out()), "-f", file, "-o",
        out).exitCode());
    assertEquals(5, Resolver.security(PortfolioFiles.load(out), Fixtures.ALPHA_ISIN, null, null).getPrices().size());

    assertEquals(ExitCode.ABORT, CliRunner.run("quotes", "-f", file, "--set", "2025-01-31=1").exitCode(),
        "several securities");
    assertEquals(ExitCode.USAGE, CliRunner.run("quotes", "-f", file, "alpha", "--set", "2025-01-31").exitCode());
    assertEquals(ExitCode.ABORT, CliRunner.run("quotes", "-f", file, "alpha", "--set", "2025-01-31=-1").exitCode());
    assertEquals(ExitCode.USAGE, CliRunner.run("quotes", "-f", file, "alpha", "--set", "2025-01-31=1", "--format",
        "json").exitCode());
  }

  @Test
  void importReadsDateAndQuoteColumnsWithAnOptionalSecurity() throws IOException {
    final var csv = Fixtures.write(dir, "statement.csv", """
        Date,Security,Quote,Comment
        2025-01-31,Beta,10.5,from the statement
        2025-01-31,XX0000000001,54,
        """);
    final var run = CliRunner.run("quotes", "-f", file, "--import", csv);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertEquals("""
        Type,Cash Account,Securities Account,Offset Account,Filter,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,\
        Fees,Taxes,Note,Quote Feed,Target
        Quote,,,,,2025-01-31,,,BETA,,10.5,,,,,
        Quote,,,,,2025-01-31,,XX0000000001,,,54,,,,,
        """, run.out());
    final var single = Fixtures.write(dir, "alpha.csv", "Date,Quote\n2025-01-31,54\n");
    assertTrue(CliRunner.run("quotes", "-f", file, "alpha", "--import",
        single).out().contains("Quote,,,,,2025-01-31,,XX0000000001"));
    final var none = CliRunner.run("quotes", "-f", file, "--import", single);
    assertEquals(ExitCode.ABORT, none.exitCode());
    assertTrue(none.err().contains("alpha.csv line 2"), none.err());
    assertEquals(ExitCode.ABORT, CliRunner.run("quotes", "-f", file, "--import", Fixtures.write(dir, "bad.csv",
        "Date,Price\n2025-01-31,1\n")).exitCode(), "only the Quote column holds quotes");
  }
}
