// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.stream.IntStream;
import name.abuchen.portfolio.model.ClientFactory;
import name.abuchen.portfolio.model.SecurityEvent;
import name.abuchen.portfolio.model.SecurityPrice;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ppcli.changes.ChangeApplier;
import ppcli.changes.ChangeCsv;
import ppcli.cli.ExitCode;
import ppcli.portfolio.Resolver;
import ppcli.testing.CliRunner;
import ppcli.testing.Fixtures;

/** The quote history checks of {@code pp check}: implausible dates, jumps and gaps while held. */
class CheckQuoteHistoryTest {
  /** Alpha Fund held from 2024-01-01 until sold on 2024-06-01; Beta held from 2024-01-01 on. */
  static final String TRADES = """
      Type,Cash Account,Securities Account,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,Fees,Taxes,Note,\
      Quote Feed,Target
      Deposit,Cash A,,2024-01-01,,,,,1000,,,,,
      Buy,,Depot,2024-01-01,,XX0000000001,,1,20,,,,,
      Sell,,Depot,2024-06-01,,XX0000000001,,1,21,,,,,
      Buy,,Depot,2024-01-01,,,BETA,1,10,,,,,
      """;
  static final LocalDate AS_OF = LocalDate.of(2025, 1, 31);

  @TempDir
  Path dir;
  Path file;

  /**
   * Alpha: weekly quotes around 20 in 2024-01..05, junk quotes in years 0006..0030 at ~100000 and one in 2026, a
   * 126-day gap from 2024-05-27, of which only 5 days before the sale (fine). Beta: weekly quotes around 10,
       a x10 jump without split, a x100 jump
   * explained by a 1:100 reverse split, and a 61-day gap while held.
   */
  @BeforeEach
  void setUp() throws IOException {
    final var client = Fixtures.client();
    new ChangeApplier(client, new ChangeApplier.Options(false, null))
        .applyAll("trades.csv", ChangeCsv.read(Fixtures.write(dir, "trades.csv", TRADES)));
    final var alpha = Resolver.security(client, Fixtures.ALPHA_ISIN, null, null);
    alpha.removeAllPrices();
    weekly(alpha, LocalDate.of(2024, 1, 1), LocalDate.of(2024, 5, 31), 20_00000000L);
    alpha.addPrice(new SecurityPrice(LocalDate.of(2024, 9, 30), 21_00000000L));
    alpha.addPrice(new SecurityPrice(LocalDate.of(2025, 1, 31), 21_00000000L));
    IntStream.rangeClosed(6, 30)
        .forEach(year -> alpha.addPrice(new SecurityPrice(LocalDate.of(year, 7, 31),
            (100_000L + year) * 100_000_000L)));
    alpha.addPrice(new SecurityPrice(LocalDate.of(2026, 1, 2), 21_00000000L));

    final var beta = Resolver.security(client, null, "BETA", null);
    beta.removeAllPrices();
    weekly(beta, LocalDate.of(2024, 1, 1), LocalDate.of(2024, 3, 1), 10_00000000L);
    beta.addPrice(new SecurityPrice(LocalDate.of(2024, 3, 8), 100_00000000L)); // x10, no split
    beta.addPrice(new SecurityPrice(LocalDate.of(2024, 3, 15), 10_00000000L)); // :10, no split
    beta.addPrice(new SecurityPrice(LocalDate.of(2024, 3, 22), 1000_00000000L)); // x100, reverse split
    beta.addEvent(new SecurityEvent(LocalDate.of(2024, 3, 20), SecurityEvent.Type.STOCK_SPLIT, "1:100"));
    beta.addPrice(new SecurityPrice(LocalDate.of(2024, 5, 22), 1000_00000000L)); // 61 days later, held
    weekly(beta, LocalDate.of(2024, 5, 29), AS_OF, 1000_00000000L);

    file = dir.resolve("quotes.xml");
    ClientFactory.save(client, file.toFile());
  }

  private static void weekly(final name.abuchen.portfolio.model.Security s, final LocalDate from, final LocalDate to,
      final long value) {
    for (var d = from; !d.isAfter(to); d = d.plusWeeks(1)) {
      s.addPrice(new SecurityPrice(d, value));
    }
  }

  @Test
  void flagsImplausibleDatesJumpsAndGapsWhileHeld() {
    final var run = CliRunner.run("check", "-f", file, "--accounts", "depot", "--date", AS_OF);
    assertEquals(ExitCode.FINDINGS, run.exitCode(), run.out());
    assertTrue(run.out().contains("26 quotes dated before 1900-01-01 or after 2025-01-31: first 0006-07-31 "
        + "100006.0000, last 2026-01-02 21.0000"), run.out());
    assertTrue(run.out().contains("2 jumps over x5 without a split: 2024-02-26 10.0000 -> 2024-03-08 100.0000; "
        + "2024-03-08 100.0000 -> 2024-03-15 10.0000"), run.out());
    assertTrue(run.out().contains("1 gap over 30 days while held: 2024-03-22 1000.0000 -> 2024-05-22 1000.0000 "
        + "(61 days)"), run.out());
    assertFalse(run.out().matches("(?s).*quote-(jump|gap)\\s+Alpha.*"), "junk dates and gaps after the sale ignored");
  }

  @Test
  void limitsAreConfigurable() {
    final var run = CliRunner.run("check", "-f", file, "--accounts", "depot", "--date", AS_OF, "--max-jump", "11",
        "--max-gap-days", "61", "--format", "json");
    final var kinds = JsonParser.parseString(run.out()).getAsJsonObject().getAsJsonArray("findings").asList().stream()
        .map(f -> f.getAsJsonObject().get("kind").getAsString())
        .toList();
    assertFalse(kinds.contains("QUOTE_JUMP"), run.out());
    assertFalse(kinds.contains("QUOTE_GAP"), run.out());
    assertTrue(kinds.contains("QUOTE_DATE"), run.out());
  }

  @Test
  void rejectsBadLimits() {
    assertEquals(ExitCode.USAGE, CliRunner.run("check", "-f", file, "--max-jump", "1").exitCode());
    assertEquals(ExitCode.USAGE, CliRunner.run("check", "-f", file, "--max-gap-days", "x").exitCode());
  }

  @Test
  void aConfirmedJumpOfASplitRatioComesWithTheSplitRow() throws IOException {
    final var client = Fixtures.client();
    new ChangeApplier(client, new ChangeApplier.Options(false, null))
        .applyAll("trades.csv", ChangeCsv.read(Fixtures.write(dir, "trades.csv", TRADES)));
    final var alpha = Resolver.security(client, Fixtures.ALPHA_ISIN, null, null);
    alpha.removeAllPrices();
    weekly(alpha, LocalDate.of(2024, 1, 1), LocalDate.of(2024, 2, 26), 500_42000000L);
    weekly(alpha, LocalDate.of(2024, 2, 27), LocalDate.of(2024, 5, 31), 5_04600000L); // 99.2:1
    final var beta = Resolver.security(client, null, "BETA", null);
    beta.removeAllPrices();
    weekly(beta, LocalDate.of(2024, 1, 1), AS_OF, 10_00000000L);
    // :10 on the last quote, nothing contradicts it
    beta.addPrice(new SecurityPrice(LocalDate.of(2025, 1, 30), 1_00000000L));
    final var split = dir.resolve("split.xml");
    ClientFactory.save(client, split.toFile());

    final var run = CliRunner.run("check", "-f", split, "--accounts", "depot", "--date", AS_OF);
    assertTrue(run.out().contains("2024-02-26 500.4200 -> 2024-02-27 5.0460 (looks like a 100:1 split: "
        + "Split,,,,,2024-02-27,,XX0000000001,,,100:1,,,,,)"), run.out());
    assertTrue(run.out().contains("2025-01-27 10.0000 -> 2025-01-30 1.0000 (looks like a 10:1 split: "
        + "Split,,,,,2025-01-30,Beta,,,,10:1,,,,,)"), run.out());
  }
}
