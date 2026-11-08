// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import name.abuchen.portfolio.snapshot.AccountSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ppcli.cli.ExitCode;
import ppcli.portfolio.PortfolioFiles;
import ppcli.portfolio.Resolver;
import ppcli.portfolio.Valuation;
import ppcli.testing.CliRunner;
import ppcli.testing.Fixtures;

class RebalanceCommandTest {
  static final LocalDate DATE = LocalDate.of(2025, 1, 10);

  @TempDir
  Path dir;
  Path file;
  Path targets;

  /** Depot holds 10 Alpha (quote 52.123 on the date) and 20 Beta (last quote 10 on 2025-01-02). */
  @BeforeEach
  void setUp() throws IOException {
    final var csv = Fixtures.write(dir, "setup.csv", """
        Type,Cash Account,Securities Account,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,Fees,Taxes,Note,\
        Quote Feed,Target
        Deposit,Cash A,,2025-01-01,,,,,1000,,,,,
        Buy,,Depot,2025-01-02,,XX0000000001,,10,500,,,,,
        Buy,,Depot,2025-01-02,,,BETA,20,200,,,,,
        Quote,,,2025-01-10,,XX0000000001,,,52.123,,,,,
        """);
    file = dir.resolve("file.xml");
    assertEquals(ExitCode.OK, CliRunner.run("apply", csv, "-f", Fixtures.baseFile(dir), "-o", file).exitCode());
    targets = Fixtures.write(dir, "targets.csv", """
        Security,Shares
        XX0000000001,8
        BETA,30.123
        """);
  }

  @Test
  void printsTradesAndNetCash() {
    final var run = CliRunner.run("rebalance", "-f", file, "Depot", targets, "--date", DATE);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains("== Depot at 2025-01-10 (reference account: Cash A, EUR)"), run.out());
    assertTrue(run.out().matches("(?s).*Alpha Fund +10\\.0000 +8\\.0000 +-2\\.0000 +52\\.1230 +2025-01-10 +Sell "
        + "+104\\.25\n.*"), run.out());
    assertTrue(run.out().matches("(?s).*Beta +20\\.0000 +30\\.1230 +10\\.1230 +10\\.0000 +2025-01-02 +Buy +101\\.23\n"
        + ".*"), run.out());
    assertTrue(run.out().contains("sells 104.25, buys 101.23, net cash +3.02 EUR"), run.out());
    assertTrue(run.err().contains("warning: Beta: no quote on 2025-01-10, used 2025-01-02"), run.err());
  }

  @Test
  void changesReachTheTargetsWithoutMovingCash() throws IOException {
    final var run = CliRunner.run("rebalance", "-f", file, "Depot", targets, "--date", DATE, "--format", "changes");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertEquals("""
        Type,Cash Account,Securities Account,Offset Account,Filter,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,\
        Fees,Taxes,Note,Quote Feed,Target
        Sell,Cash A,Depot,,,2025-01-10,Alpha Fund,XX0000000001,,2,104.25,,,,,
        Buy,Cash A,Depot,,,2025-01-10,Beta,,BETA,10.123,101.23,,,,,
        # net cash 3.02 EUR; remove the next row if it really moved
        Fees,Cash A,,,,2025-01-10,,,,,3.02,,,pp rebalance: balances the net cash of the rows above,,
        """, run.out());

    final var changes = Fixtures.write(dir, "changes.csv", run.out());
    final var out = dir.resolve("out.xml");
    assertEquals(ExitCode.OK, CliRunner.run("apply", changes, "-f", file, "-o", out).exitCode());
    final var client = PortfolioFiles.load(out);
    final var held = Valuation.heldShares(client, Valuation.converter(client), DATE, "Depot"::equals);
    assertEquals(8_00000000L, held.get(Resolver.security(client, "XX0000000001", null, null)));
    assertEquals(30_12300000L, held.get(Resolver.security(client, null, "BETA", null)));
    assertEquals(300_00L, AccountSnapshot.create(Resolver.account(client, "Cash A"), Valuation.converter(client), DATE)
        .getFunds().getAmount(), "cash unchanged");
  }

  @Test
  void netCashBelowZeroIsBalancedByAFeeRefundAndUnchangedTargetsTradeNothing() throws IOException {
    final var more = Fixtures.write(dir, "more.csv", "Security,Shares\nAlpha Fund,10\nBETA,25\n");
    final var run = CliRunner.run("rebalance", "-f", file, "Depot", more, "--date", DATE);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().matches("(?s).*Alpha Fund .* - *\n.*"), run.out());
    final var changes = CliRunner.run("rebalance", "-f", file, "Depot", more, "--date", DATE, "--format", "changes")
        .out();
    assertTrue(changes.contains("\nFeeRefund,Cash A,,,,2025-01-10,,,,,50.00,"), changes);
    assertFalse(changes.contains("Alpha"));
  }

  @Test
  void abortsOnUnknownOrRepeatedSecuritiesAndMissingQuotes() throws IOException {
    final var unknown = Fixtures.write(dir, "unknown.csv", "Security,Shares\nNope,1\n");
    assertTrue(CliRunner.run("rebalance", "-f", file, "Depot", unknown, "--date", DATE).err()
        .contains("unknown.csv line 2: no security 'Nope'"));
    final var twice = Fixtures.write(dir, "twice.csv", "Security,Shares\nBETA,1\nBeta,2\n");
    assertTrue(CliRunner.run("rebalance", "-f", file, "Depot", twice, "--date", DATE).err().contains("listed twice"));
    final var early = CliRunner.run("rebalance", "-f", file, "Depot", targets, "--date", LocalDate.of(2024, 12, 31));
    assertEquals(ExitCode.ABORT, early.exitCode());
    assertTrue(early.err().contains("Alpha Fund has no quote on or before 2024-12-31"), early.err());
    assertEquals(ExitCode.ABORT, CliRunner.run("rebalance", "-f", file, "Nowhere", targets, "--date", DATE).exitCode());
  }
}
