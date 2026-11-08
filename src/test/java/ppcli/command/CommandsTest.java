// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ppcli.cli.ExitCode;
import ppcli.portfolio.PortfolioFiles;
import ppcli.portfolio.Resolver;
import ppcli.testing.CliRunner;
import ppcli.testing.Fixtures;

/** The read-only commands (report, txns, securities, cmp, check) on a file produced by {@code apply}. */
class CommandsTest {
  @TempDir
  Path dir;
  Path base;
  Path applied;

  @BeforeEach
  void setUp() throws IOException {
    base = Fixtures.baseFile(dir);
    applied = dir.resolve("applied.xml");
    final var run = CliRunner.run("apply", base, applied, Fixtures.write(dir, "all.csv", ApplyCommandTest.ALL_TYPES));
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
  }

  @Test
  void reportShowsBalancesPositionsAndPriceDates() {
    final var run = CliRunner.run("report", applied, "cash a,depot", "2025-02-01");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains("== 2025-02-01"));
    assertTrue(run.out().matches("(?s).*\\[cash]\\s+Cash A\\s+517\\.96.*"), run.out());
    assertTrue(run.out().matches("(?s).*Alpha Fund\\s+8\\.0000\\s+price=55\\.1235\\s+\\(2025-01-10\\)\\s+value=440\\.99.*"),
        run.out());
    assertFalse(run.out().contains("Cash B"));
  }

  @Test
  void reportJsonHasExactNumbers() {
    final var run = CliRunner.run("report", applied, "depot", "2025-02-01", "--json");
    final var json = JsonParser.parseString(run.out()).getAsJsonObject();
    assertEquals("2025-02-01", json.get("date").getAsString());
    final var alpha = json.getAsJsonArray("portfolios").get(0).getAsJsonObject()
        .getAsJsonArray("positions").get(0).getAsJsonObject();
    assertEquals("Alpha Fund", alpha.get("security").getAsString());
    assertEquals("55.12345679", alpha.get("price").getAsBigDecimal().toPlainString());
    assertEquals("2025-01-10", alpha.get("priceDate").getAsString());
  }

  @Test
  void reportDefaultsToTodayAndRejectsUnmatchedFilter() {
    assertTrue(CliRunner.run("report", applied, "cash").out().contains("== " + CliRunner.TODAY));
    assertEquals(ExitCode.ABORT, CliRunner.run("report", applied, "nothing-matches").exitCode());
    assertEquals(ExitCode.USAGE, CliRunner.run("report", applied).exitCode());
  }

  @Test
  void txnsListsUuidsAndFilters() {
    final var buy = Resolver.portfolio(PortfolioFiles.load(applied), "Depot").getTransactions().getFirst().getUUID();
    final var run = CliRunner.run("txns", applied, "depot", "--security", "alpha", "--to", "2025-01-02");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains(buy));
    assertTrue(run.out().contains("x:Cash A"));
    assertTrue(run.out().contains("1 transactions"), run.out());
  }

  @Test
  void txnsListsEachAccountsOwnSideOfCrossEntries() throws IOException {
    final var client = PortfolioFiles.load(applied);
    final var cashBuy = Resolver.account(client, "Cash A").getTransactions().stream()
        .filter(t -> t.getType() == name.abuchen.portfolio.model.AccountTransaction.Type.BUY).findFirst().orElseThrow();
    final var cash = CliRunner.run("txns", applied, "Cash A", "--json");
    final var types = JsonParser.parseString(cash.out()).getAsJsonArray().asList().stream()
        .map(e -> e.getAsJsonObject().get("type").getAsString()).toList();
    assertEquals(java.util.List.of("DEPOSIT", "BUY", "SELL", "DIVIDENDS", "INTEREST", "FEES", "TRANSFER_OUT"), types);
    assertTrue(cash.out().contains(cashBuy.getUUID()), cash.out());
    assertTrue(CliRunner.run("txns", applied, "Cash B").out().matches("(?s).*TRANSFER_IN.*x:Cash A.*"));
    assertTrue(CliRunner.run("txns", applied, "Depot 2").out().matches("(?s).*TRANSFER_IN\\s+Beta.*x:Depot.*"));

    // Edit and Delete accept the UUID of either side
    final var edited = dir.resolve("edited.xml");
    final var run = CliRunner.run("apply", applied, edited, Fixtures.write(dir, "edit.csv",
        "Type,Value,Target\nEdit,506," + cashBuy.getUUID() + "\n"), "--yes");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    final var buy = Resolver.portfolio(PortfolioFiles.load(edited), "Depot").getTransactions().getFirst();
    assertEquals(506_00L, buy.getAmount(), "the securities side follows");
    final var deleted = dir.resolve("deleted.xml");
    assertEquals(ExitCode.OK, CliRunner.run("apply", applied, deleted, Fixtures.write(dir, "delete.csv",
        "Type,Target\nDelete," + cashBuy.getUUID() + "\n"), "--yes").exitCode());
    assertTrue(Resolver.portfolio(PortfolioFiles.load(deleted), "Depot").getTransactions().stream()
        .noneMatch(t -> t.getType() == name.abuchen.portfolio.model.PortfolioTransaction.Type.BUY));
  }

  @Test
  void securitiesWithHeldShares() {
    final var run = CliRunner.run("securities", applied, "--held");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().matches("(?s).*Alpha Fund\\s+XX0000000001.*8\\.0000.*"), run.out());
    assertFalse(run.out().contains("Gamma"), "not held");
    assertTrue(CliRunner.run("securities", applied, "gam.f").out().contains("Gamma"), "filter matches tickers");
  }

  @Test
  void cmpReportsChangesByUuid() {
    final var run = CliRunner.run("cmp", base, applied, "--brief");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains("ACCOUNT   Cash A: 0 -> 7  (+7 -0 ~0)"), run.out());
    assertTrue(run.out().contains("securities 4 -> 5"));
    assertTrue(run.out().contains("~ Beta: isin  -> XX0000000002, wkn  -> B1, retired false -> true"), run.out());
    assertTrue(run.out().contains("Alpha Fund: +1"));
    assertTrue(run.out().contains("cross-entry mismatches in after-file: 0"));
    final var json = JsonParser.parseString(CliRunner.run("cmp", base, applied, "--json").out()).getAsJsonObject();
    assertEquals(0, json.getAsJsonArray("mismatches").size());
  }

  @Test
  void checkFindsProblems() throws IOException {
    final var negative = dir.resolve("negative.xml");
    CliRunner.run("apply", applied, negative,
        Fixtures.write(dir, "neg.csv", "Type,Owner,Date,Value\nRemoval,Cash B,2025-01-07,70\n"));
    final var run = CliRunner.run("check", negative, "--as-of", "2025-02-01");
    assertEquals(ExitCode.FINDINGS, run.exitCode(), run.out());
    assertTrue(run.out().contains("first negative 2025-01-09, min -10.00 on 2025-01-09"), run.out());
    assertTrue(run.out().matches("(?s).*stale-price\\s+Beta.*"), run.out());
    assertTrue(run.out().matches("(?s).*no-live-price\\s+Alpha Fund\\s+feed MANUAL.*"), run.out());
    assertFalse(run.out().contains("no-isin"));
    final var tolerant = CliRunner.run("check", negative, "--as-of", "2025-02-01", "--min-negative", "10");
    assertFalse(tolerant.out().contains("negative-cash"), "min -10.00 is not below -10");
    assertTrue(CliRunner.run("check", negative, "--as-of", "2025-02-01", "--min-negative", "9.99").out()
        .contains("negative-cash"));
    assertEquals(ExitCode.USAGE, CliRunner.run("check", negative, "--min-negative", "-1").exitCode());
  }

  @Test
  void checkPassesOnACleanFile() {
    final var run = CliRunner.run("check", applied, "cash", "--as-of", "2025-01-01", "--json");
    assertEquals(ExitCode.OK, run.exitCode(), run.out());
    assertEquals(0, JsonParser.parseString(run.out()).getAsJsonObject().getAsJsonArray("findings").size());
  }
}
