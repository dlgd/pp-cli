// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import ppcli.cli.ExitCode;
import ppcli.feed.YahooSearch;
import ppcli.testing.CliRunner;

/** {@code pp search} with fake search results instead of Yahoo. */
class SearchCommandTest {

  private static YahooSearch.Hit hit(final String symbol, final Integer quotes, final String... closes) {
    return new YahooSearch.Hit(symbol, "Fund", "FRA", "MUTUALFUND", null, "EUR", "YAHOO", quotes,
        quotes != null && quotes <= 1, List.of(closes));
  }

  private static final List<YahooSearch.Hit> HITS = List.of(
      hit("FUND.F", 1, "2026-10-28=12.3400"),
      hit("FUND.MU", null, "error: not found"),
      hit("0P0000XXXX.F", 212, "2026-10-27=12.3000", "2026-10-28=12.3400"));

  private static CliRunner.Result run(final Object... args) {
    return CliRunner.run(List.of(new SearchCommand((query, check) -> check ? YahooSearch.rank(HITS) : HITS)), args);
  }

  @Test
  void checkRanksTickersWithAHistoryFirstAndMarksLatestOnlyOnes() {
    final var run = run("search", "XX0000000009", "--check");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    final var lines = run.out().lines().toList();
    assertTrue(lines.get(1).strip().startsWith("0P0000XXXX.F"), run.out());
    assertTrue(lines.get(1).contains("212 quotes"), run.out());
    assertTrue(lines.get(2).strip().startsWith("FUND.F") && lines.get(2).contains("latest-only"), run.out());
    assertTrue(lines.get(3).strip().startsWith("FUND.MU") && !lines.get(3).contains("latest-only"), run.out());
    assertEquals("warning: XX0000000009: FUND.F returns only the latest quote, no daily history\n", run.err());
  }

  @Test
  void jsonCarriesTheHistorySize() {
    final var run = run("search", "XX0000000009", "--check", "--format", "json");
    assertTrue(run.out().contains("\"latestOnly\": true"), run.out());
    assertTrue(run.out().contains("\"quotes\": 212"), run.out());
  }
}
