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

/** The read-only commands (statement, transactions, securities, diff, check) on a file produced by {@code apply}. */
class CommandsTest {
  @TempDir
  Path dir;
  Path base;
  Path applied;

  @BeforeEach
  void setUp() throws IOException {
    base = Fixtures.baseFile(dir);
    applied = dir.resolve("applied.xml");
    final var run = CliRunner.run("apply", Fixtures.write(dir, "all.csv", ApplyCommandTest.ALL_TYPES), "-f", base, "-o",
        applied);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
  }

  @Test
  void statementShowsBalancesPositionsAndQuoteDates() {
    final var run = CliRunner.run("statement", "-f", applied, "--accounts", "cash a,depot", "2025-02-01");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains("== 2025-02-01"));
    assertTrue(run.out().matches("(?s).*\\[cash]\\s+Cash A\\s+517\\.96.*"), run.out());
    assertTrue(run.out().matches("(?s).*Alpha "
        + "Fund\\s+8\\.0000\\s+quote=55\\.1235\\s+\\(2025-01-10\\)\\s+value=440\\.99.*"),
        run.out());
    assertFalse(run.out().contains("Cash B"));
  }

  @Test
  void statementJsonHasExactNumbers() {
    final var run = CliRunner.run("statement", "-f", applied, "--accounts", "depot", "2025-02-01", "--format", "json");
    final var json = JsonParser.parseString(run.out()).getAsJsonObject();
    assertEquals("2025-02-01", json.get("date").getAsString());
    final var alpha = json.getAsJsonArray("securitiesAccounts").get(0).getAsJsonObject()
        .getAsJsonArray("positions").get(0).getAsJsonObject();
    assertEquals("Alpha Fund", alpha.get("security").getAsString());
    assertEquals("55.12345679", alpha.get("quote").getAsBigDecimal().toPlainString());
    assertEquals("2025-01-10", alpha.get("quoteDate").getAsString());
  }

  @Test
  void statementDefaultsToTodayAndAllAccountsAndRejectsAnUnmatchedSelection() {
    assertTrue(CliRunner.run("statement", "-f", applied, "--accounts", "cash").out().contains("== " + CliRunner.TODAY));
    assertEquals(ExitCode.ABORT, CliRunner.run("statement", "-f", applied, "--accounts", "nothing-matches").exitCode());
    assertTrue(CliRunner.run("statement", "-f", applied).out().contains("[sec ]  Depot 2"), "all accounts by default");
  }

  @Test
  void transactionsListsUuidsAndFilters() {
    final var buy = Resolver.portfolio(PortfolioFiles.load(applied), "Depot").getTransactions().getFirst().getUUID();
    final var run = CliRunner.run("transactions", "-f", applied, "--accounts", "depot", "--securities", "alpha", "--to",
        "2025-01-02");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains(buy));
    assertTrue(run.out().contains("x:Cash A"));
    assertTrue(run.out().contains("1 transactions"), run.out());
  }

  @Test
  void transactionsListsEachAccountsOwnSideOfCrossEntries() throws IOException {
    final var client = PortfolioFiles.load(applied);
    final var cashBuy = Resolver.account(client, "Cash A").getTransactions().stream()
        .filter(t -> t.getType() == name.abuchen.portfolio.model.AccountTransaction.Type.BUY).findFirst().orElseThrow();
    final var cash = CliRunner.run("transactions", "-f", applied, "--accounts", "Cash A", "--format", "json");
    final var types = JsonParser.parseString(cash.out()).getAsJsonArray().asList().stream()
        .map(e -> e.getAsJsonObject().get("type").getAsString()).toList();
    assertEquals(java.util.List.of("DEPOSIT", "BUY", "SELL", "DIVIDENDS", "INTEREST", "FEES", "TRANSFER_OUT"), types);
    assertTrue(cash.out().contains(cashBuy.getUUID()), cash.out());
    assertTrue(CliRunner.run("transactions", "-f", applied, "--accounts",
        "Cash B").out().matches("(?s).*TRANSFER_IN.*x:Cash A.*"));
    assertTrue(CliRunner.run("transactions", "-f", applied, "--accounts",
        "Depot 2").out().matches("(?s).*TRANSFER_IN\\s+Beta.*x:Depot.*"));

    // Edit and Delete accept the UUID of either side
    final var edited = dir.resolve("edited.xml");
    final var run = CliRunner.run("apply", Fixtures.write(dir, "edit.csv",
        "Type,Value,Target\nEdit,506," + cashBuy.getUUID() + "\n"), "-f", applied, "-o", edited, "--yes");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    final var buy = Resolver.portfolio(PortfolioFiles.load(edited), "Depot").getTransactions().getFirst();
    assertEquals(506_00L, buy.getAmount(), "the securities side follows");
    final var deleted = dir.resolve("deleted.xml");
    assertEquals(ExitCode.OK, CliRunner.run("apply", Fixtures.write(dir, "delete.csv",
        "Type,Target\nDelete," + cashBuy.getUUID() + "\n"), "-f", applied, "-o", deleted, "--yes").exitCode());
    assertTrue(Resolver.portfolio(PortfolioFiles.load(deleted), "Depot").getTransactions().stream()
        .noneMatch(t -> t.getType() == name.abuchen.portfolio.model.PortfolioTransaction.Type.BUY));
  }

  @Test
  void securitiesWithHeldShares() {
    final var run = CliRunner.run("securities", "-f", applied, "--held");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().matches("(?s).*Alpha Fund\\s+XX0000000001.*8\\.0000.*"), run.out());
    assertFalse(run.out().contains("Gamma"), "not held");
    assertTrue(CliRunner.run("securities", "-f", applied, "gam.f").out().contains("Gamma"), "filter matches tickers");
  }

  @Test
  void diffReportsChangesByUuid() {
    final var run = CliRunner.run("diff", base, applied, "--brief");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains("DEPOSIT ACCOUNT    Cash A: 0 -> 7  (+7 -0 ~0)"), run.out());
    assertTrue(run.out().contains("securities 4 -> 5"));
    assertTrue(run.out().contains("~ Beta: isin  -> XX0000000002, wkn  -> B1, retired false -> true"), run.out());
    assertTrue(run.out().contains("Alpha Fund: +1"));
    assertTrue(run.out().contains("cross-entry mismatches in after-file: 0"));
    final var json = JsonParser.parseString(CliRunner.run("diff", base, applied, "--format",
        "json").out()).getAsJsonObject();
    assertEquals(0, json.getAsJsonArray("mismatches").size());
    assertEquals(run.out(), CliRunner.run("diff", applied, "--brief", "-f", base).out(), "before = the -f file");
    assertEquals(ExitCode.USAGE, CliRunner.run("diff", "-f", base).exitCode());
  }

  @Test
  void checkFindsProblems() throws IOException {
    final var negative = dir.resolve("negative.xml");
    CliRunner.run("apply", Fixtures.write(dir, "neg.csv",
        "Type,Cash Account,Date,Value\nRemoval,Cash B,2025-01-07,70\n"), "-f", applied, "-o", negative);
    final var run = CliRunner.run("check", "-f", negative, "--date", "2025-02-01");
    assertEquals(ExitCode.FINDINGS, run.exitCode(), run.out());
    assertTrue(run.out().contains("first negative 2025-01-09, min -10.00 on 2025-01-09"), run.out());
    assertTrue(run.out().matches("(?s).*stale-quote\\s+Beta.*"), run.out());
    assertTrue(run.out().matches("(?s).*no-live-quote\\s+Alpha Fund\\s+feed MANUAL.*"), run.out());
    assertFalse(run.out().contains("no-isin"));
    final var tolerant = CliRunner.run("check", "-f", negative, "--date", "2025-02-01", "--negative-tolerance", "10");
    assertFalse(tolerant.out().contains("negative-cash"), "min -10.00 is not below -10");
    assertTrue(CliRunner.run("check", "-f", negative, "--date", "2025-02-01", "--negative-tolerance", "9.99").out()
        .contains("negative-cash"));
    assertEquals(ExitCode.USAGE, CliRunner.run("check", "-f", negative, "--negative-tolerance", "-1").exitCode());
  }

  @Test
  void checkPassesOnACleanFile() {
    final var run = CliRunner.run("check", "-f", applied, "--accounts", "cash", "--date", "2025-01-01", "--format",
        "json");
    assertEquals(ExitCode.OK, run.exitCode(), run.out());
    assertEquals(0, JsonParser.parseString(run.out()).getAsJsonObject().getAsJsonArray("findings").size());
  }
}
