// SPDX-License-Identifier: Apache-2.0
package ppcli.feed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import name.abuchen.portfolio.model.Security;
import org.junit.jupiter.api.Test;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;

class PriceDownloadTest {
  /**
   * Three daily closes of a Frankfurt fund: 2025-01-02 and 2025-01-03 at 07:00 UTC (08:00 Berlin), one null close,
   * and two timestamps on 2025-01-06 (the last one wins).
   */
  static final String CHART = """
      {"chart":{"result":[{"meta":{"currency":"%s","exchangeTimezoneName":"Europe/Berlin","dataGranularity":"1d"},
        "timestamp":[1735801200,1735887600,1735974000,1736146800,1736150400],
        "indicators":{"quote":[{"close":[18.850000381469727,20.96000099182129,null,21.1,21.22]}]}}],"error":null}}
      """;

  @Test
  void parsesClosesLikePp() {
    final var chart = PriceDownload.parseYahoo(CHART.formatted("EUR"), "EUR");
    assertEquals("1d", chart.granularity());
    assertEquals(3, chart.prices().size());
    assertEquals(LocalDate.of(2025, 1, 2), chart.prices().getFirst().getDate());
    assertEquals(18_85000000L, chart.prices().getFirst().getValue(), "rounded to 4 decimals");
    assertEquals(20_96000000L, chart.prices().get(1).getValue());
    assertEquals(21_22000000L, chart.prices().getLast().getValue(), "last close of the day wins");
  }

  @Test
  void convertsPenceToPounds() {
    final var chart = PriceDownload.parseYahoo(CHART.formatted("GBp"), "GBP");
    assertEquals(18850000L, chart.prices().getFirst().getValue());
  }

  @Test
  void refusesSecuritiesWithoutAnOnlineFeed() {
    final var security = new Security("Manual", "EUR");
    security.setFeed("MANUAL");
    try {
      PriceDownload.fetch(security);
    } catch (final CliException e) {
      assertEquals(ExitCode.ABORT, e.exitCode());
      assertTrue(e.getMessage().contains("no online feed"), e.getMessage());
      return;
    }
    throw new AssertionError("expected an abort");
  }
}
