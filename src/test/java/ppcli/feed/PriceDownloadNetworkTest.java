// SPDX-License-Identifier: Apache-2.0
package ppcli.feed;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import name.abuchen.portfolio.model.Security;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Calls Yahoo Finance; run with {@code ./gradlew networkTest}. */
@Tag("network")
class PriceDownloadNetworkTest {

  @Test
  void downloadsTheDailyHistoryOfAFund() {
    final var security = new Security("Carmignac Patrimoine E EUR Acc", "EUR");
    security.setTickerSymbol("0P0000WH6N.SW");
    security.setFeed("YAHOO");
    final var history = PriceDownload.fetch(security);
    assertTrue(history.source().endsWith("all daily"), history.source());
    assertTrue(history.prices().size() > 2000, "daily since 2018: " + history.prices().size());
    assertTrue(history.prices().getFirst().getDate().isBefore(LocalDate.of(2019, 1, 1)), history.prices().toString());
  }
}
