// SPDX-License-Identifier: Apache-2.0
package ppcli.feed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.LocalDate;
import name.abuchen.portfolio.model.Security;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Calls FT Markets; run with {@code ./gradlew networkTest}. */
@Tag("network")
class FtDownloadNetworkTest {

  @Test
  void downloadsTwoYearsOfAFundWhoseYahooTickersOnlyHaveTheLatestQuote() {
    final var security = new Security("Fidelity Funds Global Technology A EUR", "EUR");
    security.setIsin("LU0099574567");
    final var history = FtDownload.network(Duration.ofMillis(300))
        .fetch(security, LocalDate.of(2024, 1, 1), LocalDate.of(2025, 12, 31));
    assertTrue(history.source().startsWith("FT LU0099574567:EUR xid="), history.source());
    assertEquals(2, history.decimals());
    assertTrue(history.quotes().size() > 450, "daily over two years: " + history.quotes().size());
    assertTrue(history.quotes().getFirst().getDate().isBefore(LocalDate.of(2024, 1, 10)));
  }
}
