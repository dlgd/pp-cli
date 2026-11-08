// SPDX-License-Identifier: Apache-2.0
package ppcli.changes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.stream.IntStream;
import name.abuchen.portfolio.model.ClientFactory;
import name.abuchen.portfolio.model.LatestSecurityPrice;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.SecurityPrice;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import ppcli.cli.ExitCode;
import ppcli.portfolio.PortfolioFiles;
import ppcli.portfolio.Resolver;
import ppcli.testing.CliRunner;
import ppcli.testing.Fixtures;

class DeletePriceTest {
  static final String HEADER = "Type,Owner,Cash,Date,Security,ISIN,Ticker,Shares,Value,Fees,Taxes,Note,Feed,Target\n";

  @TempDir
  Path dir;
  Path setup;
  Path out;

  /**
   * Alpha Fund with 25 junk prices in years 0006..0030 (100000 + year), the fixture's 50 on 2025-01-02, 51 on
   * 2025-01-03 and a latest quote.
   */
  @BeforeEach
  void setUp() throws IOException {
    final var client = Fixtures.client();
    final var alpha = alpha(client);
    IntStream.rangeClosed(6, 30)
        .forEach(year -> alpha.addPrice(new SecurityPrice(LocalDate.of(year, 7, 31), (100_000L + year) * 100_000_000L)));
    alpha.addPrice(new SecurityPrice(LocalDate.of(2025, 1, 3), 51_00000000L));
    alpha.setLatest(new LatestSecurityPrice(LocalDate.of(2025, 1, 31), 52_00000000L));
    setup = dir.resolve("setup.xml");
    ClientFactory.save(client, setup.toFile());
    out = dir.resolve("out.xml");
  }

  private static Security alpha(final name.abuchen.portfolio.model.Client c) {
    return Resolver.security(c, Fixtures.ALPHA_ISIN, null, null);
  }

  private Path csv(final String rows) throws IOException {
    return Fixtures.write(dir, "changes.csv", HEADER + rows);
  }

  @Test
  void deletesARangeAndSummarizesLongLists() throws IOException {
    final var run = CliRunner.run("apply", setup, out, csv("DeletePrice,,,,,XX0000000001,,,,,,,,to=1999-12-31\n"),
        "--yes");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains("- price Alpha Fund ..1999-12-31: 25 rows, first 0006-07-31 100006.0000, "
        + "last 0030-07-31 100030.0000"), run.out());

    final var alpha = alpha(PortfolioFiles.load(out));
    assertEquals(2, alpha.getPrices().size());
    assertEquals(LocalDate.of(2025, 1, 2), alpha.getPrices().getFirst().getDate());
    assertEquals(52_00000000L, alpha.getLatest().getValue(), "latest quote untouched");

    final var cmp = CliRunner.run("cmp", setup, out);
    assertTrue(cmp.out().contains("Alpha Fund: +0 -25"), cmp.out());
  }

  @Test
  void listsEachRowOfShortRanges() throws IOException {
    final var run = CliRunner.run("apply", setup, out,
        csv("DeletePrice,,,,Alpha Fund,,,,,,,,,from=0010-01-01;to=0011-12-31\n"
            + "DeletePrice,,,,Alpha Fund,,,,,,,,,from=2025-01-03\n"));
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains("- price Alpha Fund 0010-07-31 100010.0000\n- price Alpha Fund 0011-07-31 100011.0000\n"
        + "- price Alpha Fund 2025-01-03 51.0000\n"), run.out());
    assertTrue(run.out().contains("DRY RUN (Edit/Delete/Split/DeletePrice rows need --yes)"), run.out());
    assertFalse(Files.exists(out));
  }

  @Test
  void deletesOneDateAndReportsAnEmptyRange() throws IOException {
    final var run = CliRunner.run("apply", setup, out,
        csv("DeletePrice,,,2025-01-02,,XX0000000001,,,,,,,,\n"
            + "DeletePrice,,,,,XX0000000001,,,,,,,,from=2030-01-01\n"), "--yes");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains("- price Alpha Fund 2025-01-02 50.0000"), run.out());
    assertTrue(run.out().contains("price Alpha Fund 2030-01-01..: no price to delete"), run.out());
    final var alpha = alpha(PortfolioFiles.load(out));
    assertTrue(alpha.getPrices().stream().noneMatch(p -> p.getDate().equals(LocalDate.of(2025, 1, 2))));
    assertEquals(26, alpha.getPrices().size());
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(delimiter = '|', textBlock = """
      no price on the date | DeletePrice,,,2025-01-05,,XX0000000001,,,,,,,,         | has no price on 2025-01-05
      ambiguous security   | DeletePrice,,,2025-01-02,Twin,,,,,,,,,                  | ambiguous (2 matches)
      unknown security     | DeletePrice,,,2025-01-02,,XX0000000099,,,,,,,,         | no security with ISIN
      date and range       | DeletePrice,,,2025-01-02,,XX0000000001,,,,,,,,to=2025-01-02 | give either Date or Target
      neither              | DeletePrice,,,,,XX0000000001,,,,,,,,                   | give either Date or Target
      no bound             | DeletePrice,,,,,XX0000000001,,,,,,,,from=              | bad Date
      unknown key          | DeletePrice,,,,,XX0000000001,,,,,,,,until=2025-01-01   | (from, to)
      reversed range       | DeletePrice,,,,,XX0000000001,,,,,,,,from=2025-02-01;to=2025-01-01 | empty range
      value given          | DeletePrice,,,2025-01-02,,XX0000000001,,,1,,,,,        | column Value is not used by DeletePrice
      """)
  void abortsWithoutWriting(final String name, final String row, final String message) throws IOException {
    final var run = CliRunner.run("apply", setup, out, csv(row + "\n"), "--yes");
    assertEquals(ExitCode.ABORT, run.exitCode(), run.out());
    assertTrue(run.err().contains(message), run.err());
    assertFalse(Files.exists(out));
  }
}
