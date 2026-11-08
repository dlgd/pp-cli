// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import name.abuchen.portfolio.model.ClientFactory;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.SecurityPrice;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ppcli.cli.ExitCode;
import ppcli.feed.QuoteDownload;
import ppcli.portfolio.PortfolioFiles;
import ppcli.portfolio.Resolver;
import ppcli.testing.CliRunner;
import ppcli.testing.Fixtures;

/** {@code pp backfill} with a fake download instead of the network. */
class BackfillCommandTest {
  static final LocalDate START = LocalDate.of(2024, 1, 1);
  /** Downloaded: 100 daily quotes from 2024-01-01, value 10 + day index / 100. */
  static final int DAYS = 100;

  @TempDir
  Path dir;
  Path file;
  Path out;
  final List<String> fetched = new ArrayList<>();

  /** Beta (ticker BETA) on YAHOO, with 3 stored quotes on downloaded dates and one before them. */
  @BeforeEach
  void setUp() throws IOException {
    final var client = Fixtures.client();
    final var beta = Resolver.security(client, null, "BETA", null);
    beta.setFeed("YAHOO");
    beta.removeAllPrices();
    beta.addPrice(new SecurityPrice(LocalDate.of(2023, 6, 30), 9_00000000L));
    for (final var day : List.of(0, 10, 20)) {
      beta.addPrice(new SecurityPrice(START.plusDays(day), value(day)));
    }
    file = dir.resolve("in.xml");
    ClientFactory.save(client, file.toFile());
    out = dir.resolve("out.xml");
  }

  private static long value(final int day) {
    return 10_00000000L + day * 1_000000L;
  }

  /** The download, with {@code changed} days off by {@code factor}. */
  private BackfillCommand command(final double factor, final int... changed) {
    return new BackfillCommand(security -> {
      fetched.add(security.getTickerSymbol());
      final var quotes = new ArrayList<SecurityPrice>();
      for (var day = 0; day < DAYS; day++) {
        final var d = day;
        final var off = Arrays.stream(changed).anyMatch(c -> c == d);
        quotes.add(new SecurityPrice(START.plusDays(day), off ? Math.round(value(day) * factor) : value(day)));
      }
      return new QuoteDownload.History(quotes, "FAKE " + security.getTickerSymbol());
    }, BackfillCommandTest::noFt, Duration.ZERO);
  }

  private static QuoteDownload.History noFt(final Security security, final LocalDate from, final LocalDate to) {
    throw new AssertionError("FT called");
  }

  private CliRunner.Result run(final BackfillCommand command, final Object... args) {
    final var all = new ArrayList<Object>(List.of("backfill"));
    all.addAll(List.of(args));
    all.addAll(List.of("-f", file, "-o", out));
    return CliRunner.run(List.of(command, new DiffCommand()), all.toArray());
  }

  private static Security beta(final Path path) {
    return Resolver.security(PortfolioFiles.load(path), null, "BETA", null);
  }

  @Test
  void addsMissingDatesAndKeepsStoredQuotes() {
    final var run = run(command(1.00005, 10), "beta");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains("fetched 100 quotes 2024-01-01..2024-04-09, stored 4"), run.out());
    assertTrue(run.out().contains("overlap 3 dates: 3 match within 0.01%, worst 2024-01-11 stored 10.1000 fetched "
        + "10.1005 (0.0050%)"), run.out());
    assertTrue(run.out().contains("+ 97 quotes added 2024-01-02..2024-04-09"), run.out());
    final var beta = beta(out);
    assertEquals(101, beta.getPrices().size());
    assertEquals(value(10), beta.getPrices().stream()
        .filter(p -> p.getDate().equals(START.plusDays(10))).findFirst().orElseThrow().getValue(), "kept");
    assertTrue(CliRunner.run("diff", file, out).out().contains("Beta: +97\n"), "no quote changed");
  }

  @Test
  void overwriteReplacesDifferingQuotesAndRangeLimitsWhatIsAdded() {
    final var run = run(command(1.00005, 10), "BETA", "--overwrite", "--from", "2024-01-05", "--to", "2024-01-31");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains("+ 25 quotes added 2024-01-05..2024-01-31, ~ 1 replaced"), run.out());
    assertEquals(Math.round(value(10) * 1.00005), beta(out).getPrices().stream()
        .filter(p -> p.getDate().equals(START.plusDays(10))).findFirst().orElseThrow().getValue());
  }

  @Test
  void abortsWhenMoreThanOnePercentOfTheOverlapDiffers() {
    final var run = run(command(1.5, 20), "beta");
    assertEquals(ExitCode.ABORT, run.exitCode(), run.out());
    assertTrue(run.err().contains("1 of 3 shared dates do not match within 0.01% (worst 2024-01-21 stored 10.2000 "
        + "fetched 15.3000)"), run.err());
    assertFalse(Files.exists(out));
  }

  @Test
  void dryRunWritesNothing() {
    final var run = run(command(1), "beta", "--dry-run");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains("overlap 3 dates: 3 match within 0.01%, all identical"), run.out());
    assertTrue(run.out().contains("DRY RUN: nothing written"));
    assertFalse(Files.exists(out));
  }

  /** A download with only the latest quote, as Yahoo gives for some fund tickers. */
  private BackfillCommand latestOnly() {
    return new BackfillCommand(security -> new QuoteDownload.History(
        List.of(new SecurityPrice(LocalDate.of(2025, 1, 31), value(0))), "FAKE " + security.getTickerSymbol()),
        BackfillCommandTest::noFt, Duration.ZERO);
  }

  @Test
  void warnsWhenALongRangeGivesAtMostOneQuote() {
    final var run = run(latestOnly(), "beta");
    assertEquals(ExitCode.FINDINGS, run.exitCode(), run.err());
    assertTrue(run.out().contains("fetched 1 quotes 2025-01-31..2025-01-31"), run.out());
    assertTrue(run.out().contains("wrote "), "still writes what it got");
    assertTrue(run.err().contains("warning: Beta: FAKE BETA gave 1 quote for the full history: no daily history"),
        run.err());
    assertTrue(Files.exists(out));

    final var dry = run(latestOnly(), "beta", "--from", "2025-01-01", "--dry-run");
    assertEquals(ExitCode.FINDINGS, dry.exitCode(), dry.err());
    assertTrue(dry.err().contains("gave 1 quote for 2025-01-01..:"), dry.err());
  }

  @Test
  void aWeekOrLessMayGiveOneQuote() {
    final var run = run(latestOnly(), "beta", "--from", "2025-01-25", "--dry-run");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.err().isEmpty(), run.err());
    assertEquals(ExitCode.FINDINGS, run(latestOnly(), "beta", "--from", "2025-01-24", "--dry-run").exitCode());
  }

  @Test
  void refusesManualFeedsUnknownSecuritiesAndTheInputFile() {
    assertTrue(run(command(1), "alpha").err().contains("no online quote feed for Alpha Fund"));
    assertEquals(ExitCode.ABORT, run(command(1), "nothing").exitCode());
    assertEquals(ExitCode.ABORT,
        CliRunner.run(List.of(command(1)), "backfill", "beta", "-f", file, "-o", file).exitCode());
    assertTrue(fetched.isEmpty(), "nothing downloaded");
  }

  /** FT: 10.00, 10.01… daily from 2025-01-01, 2 decimals; records the requested range. */
  private BackfillCommand ft(final List<String> requested) {
    return new BackfillCommand(security -> {
      throw new AssertionError("feed called");
    }, (security, from, to) -> {
      requested.add(security.getIsin() + " " + from + ".." + to);
      final var quotes = new ArrayList<SecurityPrice>();
      for (var day = 0; day < 31; day++) {
        quotes.add(new SecurityPrice(LocalDate.of(2025, 1, 1).plusDays(day), 10_00000000L + day * 1_000000L));
      }
      return new QuoteDownload.History(quotes, "FAKE FT", 2);
    }, Duration.ZERO);
  }

  @Test
  void sourceFtFillsAManualSecurityAndKeepsItsFeed() throws IOException {
    final var client = PortfolioFiles.load(file);
    final var alpha = Resolver.security(client, Fixtures.ALPHA_ISIN, null, null);
    alpha.removeAllPrices();
    alpha.addPrice(new SecurityPrice(LocalDate.of(2025, 1, 2), 10_01400000L)); // 10.014: 0.04% off, 10.01 rounded
    ClientFactory.save(client, file.toFile());

    final var requested = new ArrayList<String>();
    final var run = run(ft(requested), "alpha", "--source", "ft");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertEquals(List.of(Fixtures.ALPHA_ISIN + " -999999999-01-01..2025-02-01"), requested, "to clamped to today");
    assertTrue(run.out().contains("Alpha Fund: FAKE FT"), run.out());
    assertTrue(run.out().contains("overlap 1 dates: 1 match within 0.01% or at 2 decimals"), run.out());
    assertTrue(run.out().contains("+ 30 quotes added"), run.out());
    assertTrue(run.err().contains("warning: FT gives quotes with 2 decimals; quote feeds unchanged"), run.err());
    final var saved = Resolver.security(PortfolioFiles.load(out), Fixtures.ALPHA_ISIN, null, null);
    assertEquals("MANUAL", saved.getFeed());
    assertEquals(31, saved.getPrices().size());
  }

  @Test
  void sourceFtKeepsTheOverlapCheckAndRejectsUnknownSources() throws IOException {
    final var client = PortfolioFiles.load(file);
    final var alpha = Resolver.security(client, Fixtures.ALPHA_ISIN, null, null);
    alpha.removeAllPrices();
    alpha.addPrice(new SecurityPrice(LocalDate.of(2025, 1, 2), 10_02000000L));
    ClientFactory.save(client, file.toFile());

    final var run = run(ft(new ArrayList<>()), "alpha", "--source", "ft", "--from", "2025-01-01");
    assertEquals(ExitCode.ABORT, run.exitCode(), run.out());
    assertTrue(run.err().contains("1 of 1 shared dates do not match within 0.01% or at 2 decimals"), run.err());
    assertFalse(Files.exists(out));
    assertEquals(ExitCode.USAGE, run(command(1), "beta", "--source", "boursorama").exitCode());
    assertEquals(ExitCode.USAGE, run(ft(new ArrayList<>()), "--source", "ft").exitCode(), "ft needs securities");
  }
}
