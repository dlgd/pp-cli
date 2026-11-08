// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import ppcli.cli.ExitCode;
import ppcli.feed.YahooLookup;
import ppcli.testing.CliRunner;

/** {@code pp lookup} with fake search results instead of Yahoo. */
class LookupCommandTest {

  private static YahooLookup.Hit hit(final String symbol, final Integer prices, final String... closes) {
    return new YahooLookup.Hit(symbol, "Fund", "FRA", "MUTUALFUND", null, "EUR", "YAHOO", prices,
        prices != null && prices <= 1, List.of(closes));
  }

  private static final List<YahooLookup.Hit> HITS = List.of(
      hit("FUND.F", 1, "2026-10-28=12.3400"),
      hit("FUND.MU", null, "error: not found"),
      hit("0P0000XXXX.F", 212, "2026-10-27=12.3000", "2026-10-28=12.3400"));

  private static CliRunner.Result run(final Object... args) {
    return CliRunner.run(List.of(new LookupCommand((query, check) -> check ? YahooLookup.rank(HITS) : HITS)), args);
  }

  @Test
  void checkRanksTickersWithAHistoryFirstAndMarksLatestOnlyOnes() {
    final var run = run("lookup", "XX0000000009", "--check");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    final var lines = run.out().lines().toList();
    assertTrue(lines.get(1).strip().startsWith("0P0000XXXX.F"), run.out());
    assertTrue(lines.get(1).contains("212 prices"), run.out());
    assertTrue(lines.get(2).strip().startsWith("FUND.F") && lines.get(2).contains("latest-only"), run.out());
    assertTrue(lines.get(3).strip().startsWith("FUND.MU") && !lines.get(3).contains("latest-only"), run.out());
    assertEquals("warning: XX0000000009: FUND.F returns only the latest quote, no daily history\n", run.err());
  }

  @Test
  void jsonCarriesTheHistorySize() {
    final var run = run("lookup", "XX0000000009", "--check", "--json");
    assertTrue(run.out().contains("\"latestOnly\": true"), run.out());
    assertTrue(run.out().contains("\"prices\": 212"), run.out());
  }
}
