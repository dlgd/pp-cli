// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.Transaction;
import name.abuchen.portfolio.snapshot.AccountSnapshot;
import name.abuchen.portfolio.snapshot.PortfolioSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import ppcli.cli.ExitCode;
import ppcli.portfolio.CrossEntries;
import ppcli.portfolio.PortfolioFiles;
import ppcli.portfolio.Resolver;
import ppcli.portfolio.Valuation;
import ppcli.testing.CliRunner;
import ppcli.testing.Fixtures;

class ApplyCommandTest {
  /** Every row type that adds data; amounts chosen so balances are easy to verify. */
  static final String ALL_TYPES = """
      Type,Cash Account,Securities Account,Offset Account,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,Fees,\
      Taxes,Note,Quote Feed,Target
      Deposit,Cash A,,,2025-01-01,,,,,1000.005,,,"first, deposit",,
      Buy,Cash A,Depot,,2025-01-02,,XX0000000001,,10,505,5,,,,
      Sell,,Depot,,2025-01-03,,XX0000000001,,2,110,,1,,,
      Dividend,Cash A,,,2025-01-04,Alpha Fund,,,8,12.34,,2.00,,,
      Interest,Cash A,,,2025-01-05,,,,,1.11,,,,,
      Fees,Cash A,,,2025-01-05,,,,,0.50,,,,,
      TransferCash,Cash A,,Cash B,2025-01-06,,,,,100,,,,,
      DeliveryIn,,Depot,,2025-01-07,,,BETA,3.123456789,30,,,,,
      TransferSecurity,,Depot,Depot 2,2025-01-08,,,BETA,1,10,,,,,
      Removal,Cash B,,,2025-01-09,,,,,40,,,,,
      Quote,,,,2025-01-10,,XX0000000001,,,55.123456789,,,,,
      Security,,,,,Gamma,XX0000000003,GAM.F,,,,,USD,YAHOO,
      SetSecurity,,,,,Beta,,,,,,,,,isin=XX0000000002;wkn=B1;retired=true
      """;
  static final LocalDate AFTER = LocalDate.of(2025, 2, 1);

  @TempDir
  Path dir;
  Path base;
  Path out;

  @BeforeEach
  void setUp() throws IOException {
    base = Fixtures.baseFile(dir);
    out = dir.resolve("out.xml");
  }

  private Path csv(final String content) throws IOException {
    return Fixtures.write(dir, "changes.csv", content);
  }

  private static long cash(final Client c, final String account) {
    return AccountSnapshot.create(Resolver.account(c, account), Valuation.converter(c), AFTER).getFunds().getAmount();
  }

  private static long shares(final Client c, final String portfolio, final String isin) {
    final var security = Resolver.security(c, isin, null, null);
    return PortfolioSnapshot.create(Resolver.portfolio(c, portfolio), Valuation.converter(c), AFTER)
        .getPositionsBySecurity().get(security).getShares();
  }

  @Test
  void appliesEveryRowType() throws IOException {
    final var run = CliRunner.run("apply", csv(ALL_TYPES), "-f", base, "-o", out);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains("applied 13 rows"));

    final var c = PortfolioFiles.load(out);
    final var alpha = Resolver.security(c, Fixtures.ALPHA_ISIN, null, null);
    final var beta = Resolver.security(c, "XX0000000002", null, null);
    final var gamma = Resolver.security(c, null, "GAM.F", null);
    final var buy = Resolver.portfolio(c, "Depot").getTransactions().stream()
        .filter(t -> t.getType() == PortfolioTransaction.Type.BUY).findFirst().orElseThrow();
    assertAll(
        // 1000.01 - 505 + 110 + 12.34 + 1.11 - 0.50 - 100 = 517.96
        () -> assertEquals(51796L, cash(c, "Cash A")),
        () -> assertEquals(6000L, cash(c, "Cash B")),
        () -> assertEquals(8_00000000L, shares(c, "Depot", Fixtures.ALPHA_ISIN)),
        () -> assertEquals(2_12345679L, shares(c, "Depot", "XX0000000002"), "8 decimals, half-up"),
        () -> assertEquals(1_00000000L, shares(c, "Depot 2", "XX0000000002")),
        () -> assertEquals(55_12345679L, Valuation.quoteOnOrBefore(alpha, AFTER).orElseThrow().getValue()),
        () -> assertEquals(500L, buy.getUnitSum(Transaction.Unit.Type.FEE).getAmount()),
        () -> assertEquals("first, deposit", Resolver.account(c, "Cash A").getTransactions().getFirst().getNote()),
        () -> assertEquals("USD", gamma.getCurrencyCode()),
        () -> assertEquals("YAHOO", gamma.getFeed()),
        () -> assertEquals("B1", beta.getWkn()),
        () -> assertTrue(beta.isRetired()),
        () -> assertEquals(0, CrossEntries.mismatches(c).size()));
  }

  @Test
  void quoteRowReplacesAStoredQuote() throws IOException {
    final var run = CliRunner.run("apply", csv("Type,Date,ISIN,Value\nQuote,2025-01-02,XX0000000001,51\n"), "-f", base,
        "-o", out);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains("~ quote Alpha Fund 2025-01-02 51.0000 (was 50.0000)"), run.out());
    final var alpha = Resolver.security(PortfolioFiles.load(out), Fixtures.ALPHA_ISIN, null, null);
    assertEquals(1, alpha.getPrices().size());
  }

  @Test
  void dryRunValidatesAndWritesNothing() throws IOException {
    final var run = CliRunner.run("apply", csv(ALL_TYPES), "-f", base, "-o", out, "--dry-run");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertFalse(Files.exists(out));
    assertTrue(run.out().contains("[cash]  Cash A"), run.out());
    assertTrue(run.out().contains("DRY RUN: 13 rows validated, nothing written"));
  }

  @Test
  void readsTheLayoutOfVersion01WithAWarning() throws IOException {
    final var run = CliRunner.run("apply", csv("""
        Type,Owner,Cash,Date,Security,ISIN,Ticker,Shares,Value,Fees,Taxes,Note,Feed,Target
        Deposit,Cash A,,2025-01-02,,,,,100,,,,,
        Buy,Depot,Cash A,2025-01-03,,XX0000000001,,1,50,,,,,
        Price,,,2025-01-03,,XX0000000001,,,50,,,,,
        """), "-f", base, "-o", out);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.err().contains("warning: the columns Owner, Cash, Security, Ticker and Feed are deprecated"),
        run.err());
    assertTrue(run.err().contains("warning: row type Price is deprecated: use Quote"), run.err());
    assertTrue(Files.exists(out));
  }

  @Test
  void neverWritesTheInputFile() throws IOException {
    final var run = CliRunner.run("apply", csv(ALL_TYPES), "-f", base, "-o", base);
    assertEquals(ExitCode.ABORT, run.exitCode());
    assertTrue(run.err().contains("must differ"));
  }

  @Nested
  class DuplicateGuard {
    @Test
    void abortsWhenATransactionAlreadyExists() throws IOException {
      assertEquals(ExitCode.OK, CliRunner.run("apply", csv(ALL_TYPES), "-f", base, "-o", out).exitCode());
      final var again = dir.resolve("again.xml");
      final var deposit = Fixtures.write(dir, "dep.csv",
          "Type,Cash Account,Date,Value\nDeposit,Cash A,2025-01-01,1000.01\n");

      final var run = CliRunner.run("apply", deposit, "-f", out, "-o", again);
      assertEquals(ExitCode.ABORT, run.exitCode());
      assertTrue(run.err().contains("identical transaction already in file"), run.err());
      assertFalse(Files.exists(again));

      assertEquals(ExitCode.OK, CliRunner.run("apply", deposit, "-f", out, "-o", again,
          "--allow-duplicates").exitCode());
    }

    @Test
    void allowsIdenticalRowsWithinOneCsv() throws IOException {
      final var run = CliRunner.run("apply",
          csv("Type,Cash Account,Date,Value\nDeposit,Cash A,2025-03-01,5\nDeposit,Cash A,2025-03-01,5\n"), "-f", base,
          "-o", out);
      assertEquals(ExitCode.OK, run.exitCode(), run.err());
    }
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(delimiter = '|', textBlock = """
      ambiguous security   | Type,Cash Account,Date,Security Name,Shares,Value\\nDividend,Cash A,2025-01-01,Twin,1,\
      1         | ambiguous (2 matches)
      unknown security     | Type,Cash Account,Date,Security Name,Shares,Value\\nDividend,Cash A,2025-01-01,Nope,1,\
      1         | no security 'Nope'
      near-miss candidates | Type,Cash Account,Date,Security Name,Shares,Value\\nDividend,Cash A,2025-01-01,Alpha,1,\
      1        | candidates: 'Alpha Fund'
      unknown account      | Type,Cash Account,Date,Value\\nDeposit,Cash Z,2025-01-01,\
      1                                 | no deposit account 'Cash Z'
      bad number           | Type,Cash Account,Date,Value\\nDeposit,Cash A,2025-01-01,\
      1;5                               | bad amount
      negative number      | Type,Cash Account,Date,Value\\nDeposit,Cash A,2025-01-01,\
      -1                                | must not be negative
      bad date             | Type,Cash Account,Date,Value\\nDeposit,Cash A,01/01/2025,\
      1                                 | bad Date
      unknown type         | Type,Cash Account,Date,Value\\nGift,Cash A,2025-01-01,\
      1                                    | unknown Type 'Gift'
      missing column       | Type,Cash Account,Date\\nDeposit,Cash A,\
      2025-01-01                                         | column Value is required
      line number          | Type,Cash Account,Date,Value\\n# c\\nDeposit,Cash A,2025-01-01,1\\nDeposit,Cash Z,\
      2025-01-01,1 | changes.csv line 4 (Deposit)
      existing ISIN        | Type,Security Name,ISIN\\nSecurity,New,\
      XX0000000001                                     | already used
      existing name        | Type,Security Name\\nSecurity,\
      Beta                                                       | already exists
      unknown feed         | Type,Security Name,Quote Feed\\nSecurity,New,\
      NOPE                                              | unknown feed 'NOPE'
      deposit with shares  | Type,Cash Account,Date,Shares,Value\\nDeposit,Cash A,2025-01-01,2,\
      1                         | Shares given without a security
      fees on transfer     | Type,Cash Account,Offset Account,Date,Value,Fees\\nTransferCash,Cash A,Cash B,2025-01-01,\
      1,1        | not supported for TransferCash
      unknown SetSecurity  | Type,Security Name,Target\\nSetSecurity,Beta,\
      colour=red                                  | unknown key 'colour'
      """)
  void abortsWithoutWriting(final String name, final String content, final String message) throws IOException {
    final var run = CliRunner.run("apply", csv(content.replace("\\n", "\n")), "-f", base, "-o", out);
    assertEquals(ExitCode.ABORT, run.exitCode(), run.out());
    assertTrue(run.err().contains(message), run.err());
    assertFalse(Files.exists(out));
  }

  @Nested
  class EditAndDelete {
    Path applied;
    String buyUuid;
    String transferUuid;

    @BeforeEach
    void applyAllTypes() throws IOException {
      applied = dir.resolve("applied.xml");
      assertEquals(ExitCode.OK, CliRunner.run("apply", csv(ALL_TYPES), "-f", base, "-o", applied).exitCode());
      final var c = PortfolioFiles.load(applied);
      buyUuid = Resolver.portfolio(c, "Depot").getTransactions().stream()
          .filter(t -> t.getType() == PortfolioTransaction.Type.BUY).findFirst().orElseThrow().getUUID();
      transferUuid = Resolver.account(c, "Cash A").getTransactions().stream()
          .filter(t -> t.getType() == AccountTransaction.Type.TRANSFER_OUT).findFirst().orElseThrow().getUUID();
    }

    private Path editCsv() throws IOException {
      return csv("Type,Target,Date,Value,Shares,Note\nEdit," + buyUuid + ",2025-01-03,600,11,edited\nDelete,"
          + transferUuid + ",,,,\n");
    }

    @Test
    void needConfirmation() throws IOException {
      final var run = CliRunner.run("apply", editCsv(), "-f", applied, "-o", out);
      assertEquals(ExitCode.OK, run.exitCode(), run.err());
      assertTrue(run.out().contains("DRY RUN (Edit/Delete/Split/DeleteQuote rows need --yes)"));
      assertFalse(Files.exists(out));
    }

    @Test
    void updateBothSidesOfTheCrossEntry() throws IOException {
      final var run = CliRunner.run("apply", editCsv(), "-f", applied, "-o", out, "--yes");
      assertEquals(ExitCode.OK, run.exitCode(), run.err());
      final var c = PortfolioFiles.load(out);
      final var buy = Resolver.transaction(c, buyUuid).getTransaction();
      final var cashSide = buy.getCrossEntry().getCrossTransaction(buy);
      assertAll(
          () -> assertEquals(60000L, buy.getAmount()),
          () -> assertEquals(60000L, cashSide.getAmount()),
          () -> assertEquals(LocalDate.of(2025, 1, 3), cashSide.getDateTime().toLocalDate()),
          () -> assertEquals(11_00000000L, buy.getShares()),
          () -> assertEquals("edited", cashSide.getNote()),
          () -> assertTrue(c.getAllTransactions().stream()
              .noneMatch(p -> p.getTransaction().getUUID().equals(transferUuid))),
          () -> assertTrue(Resolver.account(c, "Cash B").getTransactions().stream()
              .noneMatch(t -> t.getType() == AccountTransaction.Type.TRANSFER_IN), "cross side deleted too"),
          () -> assertEquals(0, CrossEntries.mismatches(c).size()));
    }

    @Test
    void rejectSharesOnACashTransfer() throws IOException {
      final var run = CliRunner.run("apply", csv("Type,Target,Shares\nEdit," + transferUuid + ",1\n"), "-f", applied,
          "-o", out, "--yes");
      assertEquals(ExitCode.ABORT, run.exitCode());
      assertTrue(run.err().contains("no security"), run.err());
    }
  }
}
