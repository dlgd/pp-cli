// SPDX-License-Identifier: Apache-2.0
package ppcli.feed;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** Calls Yahoo Finance; run with {@code ./gradlew networkTest}. */
@Tag("network")
class YahooLookupNetworkTest {

  @Test
  void findsTheMorningstarTickerOfAFund() {
    final var hits = YahooLookup.search("FR0011269596", true);
    assertTrue(hits.stream().anyMatch(h -> h.symbol().equals("0P0000WH6N.SW")), hits.toString());
    assertTrue(hits.getFirst().closes().stream().noneMatch(c -> c.startsWith("error")), hits.toString());
    assertTrue(hits.getFirst().hasHistory(), hits.toString());
  }
}
