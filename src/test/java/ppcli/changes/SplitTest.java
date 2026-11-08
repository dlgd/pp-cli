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
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.ClientFactory;
import name.abuchen.portfolio.model.LatestSecurityPrice;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.SecurityEvent;
import name.abuchen.portfolio.snapshot.AccountSnapshot;
import name.abuchen.portfolio.snapshot.PortfolioSnapshot;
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

class SplitTest {
  /**
   * Alpha Fund in both securities accounts before 2025-01-10 (buy, delivery, transfer, dividend), one buy on the split
   * date, quotes 50 (fixture) and 52.5 before it; the quote on 2025-01-10 and the latest quote are {@code %1$s}.
   */
  static final String SETUP = """
      Type,Cash Account,Securities Account,Offset Account,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,Fees,\
      Taxes,Note,Quote Feed
      Deposit,Cash A,,,2025-01-01,,,,,1000,,,,
      DeliveryIn,,Depot,,2025-01-01,,,BETA,1,10,,,,
      Buy,,Depot,,2025-01-02,,XX0000000001,,10,505,5,,,
      DeliveryIn,,Depot 2,,2025-01-03,,XX0000000001,,4,200,,,,
      TransferSecurity,,Depot,Depot 2,2025-01-04,,XX0000000001,,2,100,,,,
      Dividend,Cash A,,,2025-01-05,,XX0000000001,,12,6,,,,
      Quote,,,,2025-01-06,,XX0000000001,,,52.5,,,,
      Buy,,Depot,,2025-01-10,,XX0000000001,,1,5.20,,,,
      Quote,,,,2025-01-10,,XX0000000001,,,%1$s,,,,
      """;
  static final LocalDate SPLIT_DATE = LocalDate.of(2025, 1, 10);
  static final LocalDate AFTER = LocalDate.of(2025, 2, 1);
  static final LocalDate LATEST = LocalDate.of(2025, 1, 31);

  @TempDir
  Path dir;

  /** The fixture plus {@link #SETUP}, saved; {@code postQuote} on and after the split date. */
  private Path setup(final String postQuote) throws IOException {
    final var client = Fixtures.client();
    final var csv = Fixtures.write(dir, "setup.csv", SETUP.formatted(postQuote));
    new ChangeApplier(client, new ChangeApplier.Options(false, null)).applyAll("setup.csv", ChangeCsv.read(csv));
    alpha(client).setLatest(new LatestSecurityPrice(LATEST, Decimals.quote(postQuote)));
    final var file = dir.resolve("setup.xml");
    ClientFactory.save(client, file.toFile());
    return file;
  }

  private Path splitCsv(final String date, final String ratio) throws IOException {
    return Fixtures.write(dir, "split.csv",
        "Type,Cash Account,Securities Account,Offset Account,Filter,Date,Security Name,ISIN,Ticker "
            + "Symbol,Shares,Value,Fees,Taxes,Note,Quote Feed,Target\n"
            + "Split,,,,,%s,Alpha Fund,XX0000000001,,,%s,,,stock split,,\n".formatted(date, ratio));
  }

  private static Security alpha(final Client c) {
    return Resolver.security(c, Fixtures.ALPHA_ISIN, null, null);
  }

  private static long shares(final Client c, final String portfolio) {
    return PortfolioSnapshot.create(Resolver.portfolio(c, portfolio), Valuation.converter(c), AFTER)
        .getPositionsBySecurity().get(alpha(c)).getShares();
  }

  private static long cash(final Client c) {
    return AccountSnapshot.create(Resolver.account(c, "Cash A"), Valuation.converter(c), AFTER).getFunds().getAmount();
  }

  private static long quote(final Client c, final LocalDate date) {
    return Valuation.storedQuote(alpha(c), date).orElseThrow().getValue();
  }

  private static PortfolioTransaction portfolioTransaction(final Client c, final String portfolio,
      final PortfolioTransaction.Type type, final LocalDate date) {
    return Resolver.portfolio(c, portfolio).getTransactions().stream()
        .filter(t -> t.getType() == type && t.getDateTime().toLocalDate().equals(date))
        .findFirst().orElseThrow();
  }

  @Test
  void forwardSplitScalesSharesAndEarlierQuotesOnly() throws IOException {
    final var setup = setup("0.52");
    final var out = dir.resolve("out.xml");
    final var run = CliRunner.run("apply", splitCsv("2025-01-10", "100:1"), "-f", setup, "-o", out, "--yes");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains("2 quote rows before 2025-01-10: 2025-01-02 50.0000 -> 0.5000 ... "
        + "2025-01-06 52.5000 -> 0.5250"), run.out());

    final var before = PortfolioFiles.load(setup);
    final var c = PortfolioFiles.load(out);
    final var buy = portfolioTransaction(c, "Depot", PortfolioTransaction.Type.BUY, LocalDate.of(2025, 1, 2));
    final var cashSide = buy.getCrossEntry().getCrossTransaction(buy);
    final var transferOut = portfolioTransaction(c, "Depot", PortfolioTransaction.Type.TRANSFER_OUT,
        LocalDate.of(2025, 1, 4));
    final var dividend = Resolver.account(c, "Cash A").getTransactions().stream()
        .filter(t -> t.getType() == AccountTransaction.Type.DIVIDENDS).findFirst().orElseThrow();
    final var event = alpha(c).getEvents().getFirst();
    assertAll(
        () -> assertEquals(1000_00000000L, buy.getShares()),
        () -> assertEquals(50500L, buy.getAmount(), "amount unchanged"),
        () -> assertEquals(50500L, cashSide.getAmount(), "cash side unchanged"),
        () -> assertEquals(200_00000000L, transferOut.getShares()),
        () -> assertEquals(200_00000000L, transferOut.getCrossEntry().getCrossTransaction(transferOut).getShares()),
        () -> assertEquals(1200_00000000L, dividend.getShares(), "dividend shares scaled like PP does"),
        () -> assertEquals(600L, dividend.getAmount()),
        () -> assertEquals(1_00000000L,
            portfolioTransaction(c, "Depot", PortfolioTransaction.Type.BUY, SPLIT_DATE).getShares(), "on the date"),
        () -> assertEquals(50000000L, quote(c, LocalDate.of(2025, 1, 2))),
        () -> assertEquals(52500000L, quote(c, LocalDate.of(2025, 1, 6))),
        () -> assertEquals(52000000L, quote(c, SPLIT_DATE), "quote on the date unchanged"),
        () -> assertEquals(52000000L, alpha(c).getLatest().getValue(), "latest quote unchanged"),
        () -> assertEquals(cash(before), cash(c), "cash unchanged"),
        () -> assertEquals(SecurityEvent.Type.STOCK_SPLIT, event.getType()),
        () -> assertEquals(SPLIT_DATE, event.getDate()),
        () -> assertEquals("100:1", event.getDetails()),
        () -> assertEquals(0, CrossEntries.mismatches(c).size()));

    final var cmp = CliRunner.run("diff", setup, out);
    assertTrue(cmp.out().contains("Alpha Fund: +0 ~2"), cmp.out());
    assertTrue(cmp.out().contains("splits  -> 2025-01-10 100:1"), cmp.out());
  }

  @Test
  void scalesASecurityHeldInTwoAccounts() throws IOException {
    final var out = dir.resolve("out.xml");
    final var run = CliRunner.run("apply", splitCsv("2025-01-10", "100"), "-f", setup("0.52"), "-o", out, "--yes");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    final var c = PortfolioFiles.load(out);
    assertAll(
        // Depot: 1000 bought - 200 transferred + 1 bought on the split date; Depot 2: 400 delivered + 200 transferred
        () -> assertEquals(801_00000000L, shares(c, "Depot")),
        () -> assertEquals(600_00000000L, shares(c, "Depot 2")),
        () -> assertEquals(0, CrossEntries.mismatches(c).size()));
  }

  @Test
  void reverseSplitDividesShares() throws IOException {
    final var out = dir.resolve("out.xml");
    final var run = CliRunner.run("apply", splitCsv("2025-01-10", "1:10"), "-f", setup("525"), "-o", out, "--yes");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    final var c = PortfolioFiles.load(out);
    assertAll(
        () -> assertEquals(1_80000000L, shares(c, "Depot")),
        () -> assertEquals(60000000L, shares(c, "Depot 2")),
        () -> assertEquals(500_00000000L, quote(c, LocalDate.of(2025, 1, 2))),
        () -> assertEquals(525_00000000L, quote(c, LocalDate.of(2025, 1, 6))),
        () -> assertEquals("1:10", alpha(c).getEvents().getFirst().getDetails()),
        () -> assertEquals(0, CrossEntries.mismatches(c).size()));
  }

  @Test
  void needsConfirmation() throws IOException {
    final var out = dir.resolve("out.xml");
    final var run = CliRunner.run("apply", splitCsv("2025-01-10", "100:1"), "-f", setup("0.52"), "-o", out);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains("DRY RUN (Edit/Delete/Split/DeleteQuote rows need --yes)"), run.out());
    assertTrue(run.out().contains("BUY Alpha Fund sh=10.0000 amt=505.00 -> sh=1000.0000"), run.out());
    assertTrue(run.out().contains("2 quote rows before 2025-01-10"), run.out());
    assertFalse(Files.exists(out));
  }

  @Test
  void refusesToBookTheSameSplitTwice() throws IOException {
    final var out = dir.resolve("out.xml");
    final var again = dir.resolve("again.xml");
    final var csv = splitCsv("2025-01-10", "100:1");
    assertEquals(ExitCode.OK, CliRunner.run("apply", csv, "-f", setup("0.52"), "-o", out, "--yes").exitCode());

    final var run = CliRunner.run("apply", csv, "-f", out, "-o", again, "--yes");
    assertEquals(ExitCode.ABORT, run.exitCode());
    assertTrue(run.err().contains("a split 100:1 is already recorded on 2025-01-10"), run.err());
    assertFalse(Files.exists(again));
  }

  @Test
  void refusesQuotesThatAreAlreadyAdjusted() throws IOException {
    // Quotes continuous across the date (split done by hand, no event): 52.5 before, 52 after.
    final var setup = setup("52");
    final var out = dir.resolve("out.xml");
    final var csv = splitCsv("2025-01-10", "100:1");
    final var run = CliRunner.run("apply", csv, "-f", setup, "-o", out, "--yes");
    assertEquals(ExitCode.ABORT, run.exitCode());
    assertTrue(run.err().contains("quotes already look split: 2025-01-06 52.5000, 2025-01-10 52.0000"), run.err());
    assertFalse(Files.exists(out));

    assertEquals(ExitCode.OK, CliRunner.run("apply", csv, "-f", setup, "-o", out, "--yes",
        "--allow-duplicates").exitCode());
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(delimiter = '|', quoteCharacter = '"', textBlock = """
      zero ratio          | Split,,,,,2025-01-10,,XX0000000001,,,0,,,,,          | ratio terms must be positive
      negative ratio      | Split,,,,,2025-01-10,,XX0000000001,,,-2,,,,,         | ratio terms must be positive
      zero old shares     | Split,,,,,2025-01-10,,XX0000000001,,,100:0,,,,,      | ratio terms must be positive
      one to one          | Split,,,,,2025-01-10,,XX0000000001,,,1:1,,,,,        | changes nothing
      not a number        | Split,,,,,2025-01-10,,XX0000000001,,,abc,,,,,        | bad ratio 'abc'
      three terms         | Split,,,,,2025-01-10,,XX0000000001,,,1:2:3,,,,,      | bad ratio '1:2:3'
      missing ratio       | Split,,,,,2025-01-10,,XX0000000001,,,,,,,,           | column Value is required
      account given       | Split,Depot,,,,2025-01-10,,XX0000000001,,,2,,,,,\
           | column Cash Account is not used by Split
      no transactions     | Split,,,,,2025-01-01,,,BETA,,2,,,,,\
                        | 'Beta' has no transactions before 2025-01-01
      no quotes           | Split,,,,,2025-01-02,,,BETA,,2,,,,,\
                        | 'Beta' has no quotes before 2025-01-02
      """)
  void abortsWithoutWriting(final String name, final String row, final String message) throws IOException {
    final var out = dir.resolve("out.xml");
    final var csv = Fixtures.write(dir, "split.csv",
        "Type,Cash Account,Securities Account,Offset Account,Filter,Date,Security Name,ISIN,Ticker "
            + "Symbol,Shares,Value,Fees,Taxes,Note,Quote Feed,Target\n" + row + "\n");
    final var run = CliRunner.run("apply", csv, "-f", setup("0.52"), "-o", out, "--yes");
    assertEquals(ExitCode.ABORT, run.exitCode(), run.out());
    assertTrue(run.err().contains(message), run.err());
    assertFalse(Files.exists(out));
  }

  @Test
  void ratioRoundsHalfUpWithEightDecimals() {
    final var threeForOne = Decimals.ratio("3:1");
    assertAll(
        () -> assertEquals(33333333L, threeForOne.quote(1_00000000L)),
        () -> assertEquals(66666667L, threeForOne.quote(2_00000000L)),
        () -> assertEquals(1L, Decimals.ratio("2").quote(1L), "0.5 rounds up"),
        () -> assertEquals(30_00000000L, threeForOne.shares(10_00000000L)),
        () -> assertEquals("3:1", threeForOne.label()),
        () -> assertEquals("1:2.5", Decimals.ratio("1.0:2.50").label()),
        () -> assertTrue(threeForOne.looksApplied(10_00000000L, 9_00000000L)),
        () -> assertFalse(threeForOne.looksApplied(30_00000000L, 10_00000000L)),
        () -> assertTrue(Decimals.ratio("1:10").looksApplied(10_00000000L, 11_00000000L)),
        () -> assertFalse(Decimals.ratio("1:10").looksApplied(10_00000000L, 100_00000000L)));
  }
}
