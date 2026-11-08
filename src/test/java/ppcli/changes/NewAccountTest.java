// SPDX-License-Identifier: Apache-2.0
package ppcli.changes;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import name.abuchen.portfolio.snapshot.AccountSnapshot;
import name.abuchen.portfolio.snapshot.PortfolioSnapshot;
import org.junit.jupiter.api.BeforeEach;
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

/** {@code Account} and {@code Portfolio} rows of the changes CSV. */
class NewAccountTest {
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

  private CliRunner.Result apply(final String content, final Object... flags) throws IOException {
    final var args = new Object[6 + flags.length];
    args[0] = "apply";
    args[1] = Fixtures.write(dir, "changes.csv", content);
    args[2] = "-f";
    args[3] = base;
    args[4] = "-o";
    args[5] = out;
    System.arraycopy(flags, 0, args, 6, flags.length);
    return CliRunner.run(args);
  }

  @Test
  void opensAccountsBeforeTheRowsThatFillThem() throws IOException {
    // The Buy comes first in the file: Account and Portfolio rows run before every other row.
    final var run = apply("""
        Type,Cash Account,Securities Account,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,Fees,Taxes,Note,\
        Quote Feed,Target
        Deposit,PER espèces,,2025-01-02,,,,,1000,,,,,
        Buy,,PER UC,2025-01-03,,XX0000000001,,10,500,,,,,
        Account,PER espèces,,,,,,,,,,,,
        Portfolio,PER espèces,PER UC,,,,,,,,,,,
        Account,USD cash,,,,,,,,,,USD,,
        """);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().startsWith("""
        + deposit account PER espèces EUR
        + securities account PER UC reference account=PER espèces
        + deposit account USD cash USD
        """), run.out());

    final var c = PortfolioFiles.load(out);
    final var cash = Resolver.account(c, "PER espèces");
    final var portfolio = Resolver.portfolio(c, "PER UC");
    final var alpha = Resolver.security(c, Fixtures.ALPHA_ISIN, null, null);
    assertAll(
        () -> assertEquals("EUR", cash.getCurrencyCode()),
        () -> assertEquals("USD", Resolver.account(c, "USD cash").getCurrencyCode()),
        () -> assertEquals(cash, portfolio.getReferenceAccount()),
        () -> assertEquals(500_00L, AccountSnapshot.create(cash, Valuation.converter(c), AFTER).getFunds().getAmount()),
        () -> assertEquals(10_00000000L, PortfolioSnapshot.create(portfolio, Valuation.converter(c), AFTER)
            .getPositionsBySecurity().get(alpha).getShares()),
        () -> assertEquals(0, CrossEntries.mismatches(c).size()));
    assertTrue(CliRunner.run("diff", base, out).out().contains("PER UC"), "cmp lists the new accounts");
  }

  @Test
  void dryRunShowsTheNewAccounts() throws IOException {
    final var run = apply("Type,Cash Account,Securities Account\nAccount,New cash,\nPortfolio,New cash,New depot\n",
        "--dry-run");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains("[cash]  New cash"), run.out());
    assertTrue(run.out().contains("[sec ]  New depot"), run.out());
    assertFalse(Files.exists(out));
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(delimiter = '|', textBlock = """
      account name taken       | Type,Cash Account\\nAccount,\
      Cash A                                  | name 'Cash A' is already used
      portfolio name taken     | Type,Cash Account\\nAccount,\
      Depot                                   | name 'Depot' is already used
      same name twice          | Type,Cash Account,Securities Account\\nAccount,X,\\nPortfolio,Cash A,\
      X              | name 'X' is already used
      unknown currency         | Type,Cash Account,Note\\nAccount,X,\
      euro                             | unknown currency 'euro'
      missing reference        | Type,Securities Account\\nPortfolio,\
      X                                     | column Cash Account is required
      unknown reference        | Type,Cash Account,Securities Account\\nPortfolio,Nope,\
      X                           | no deposit account 'Nope'
      reference created later  | Type,Cash Account,Securities Account\\nPortfolio,Y,X\\nAccount,Y,\
                         | no deposit account 'Y'
      unused column            | Type,Cash Account,Date\\nAccount,X,\
      2025-01-01                       | column Date is not used by Account
      missing name             | Type,Cash Account\\nPortfolio,\
      Cash A                          | column Securities Account is required
      """)
  void abortsWithoutWriting(final String name, final String content, final String message) throws IOException {
    final var run = apply(content.replace("\\n", "\n"));
    assertEquals(ExitCode.ABORT, run.exitCode(), run.out());
    assertTrue(run.err().contains(message), run.err());
    assertFalse(Files.exists(out));
  }
}
