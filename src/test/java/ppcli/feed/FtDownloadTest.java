// SPDX-License-Identifier: Apache-2.0
package ppcli.feed;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class FtDownloadTest {
  /** Two rows of FT's ajax response (a fund, October 2026), the second with a thousands separator. */
  static final String HISTORY = """
      {"data":{},"html":"\\u003ctr\\u003e\\u003ctd class=\\"mod-ui-table__cell--text\\"\\u003e\\u003cspan \
      class=\\"mod-ui-hide-small-below\\"\\u003eTuesday, October 27, 2026\\u003c/span\\u003e\\u003cspan \
      class=\\"mod-ui-hide-medium-above\\"\\u003eTue, Oct 27, 2026\\u003c/span\\u003e\\u003c/td\\u003e\
      \\u003ctd\\u003e38.60\\u003c/td\\u003e\\u003ctd\\u003e38.70\\u003c/td\\u003e\\u003ctd\\u003e38.50\\u003c/td\\u003e\
      \\u003ctd\\u003e38.67\\u003c/td\\u003e\\u003ctd\\u003e\\u003cspan class=\\"mod-ui-hide-small-below\\"\\u003e0\
      \\u003c/span\\u003e\\u003c/td\\u003e\\u003c/tr\\u003e\
      \\u003ctr\\u003e\\u003ctd class=\\"mod-ui-table__cell--text\\"\\u003e\\u003cspan \
      class=\\"mod-ui-hide-small-below\\"\\u003eMonday, October 5, 2026\\u003c/span\\u003e\\u003c/td\\u003e\
      \\u003ctd\\u003e1,038.57\\u003c/td\\u003e\\u003ctd\\u003e1,038.57\\u003c/td\\u003e\\u003ctd\\u003e1,038.57\
      \\u003c/td\\u003e\\u003ctd\\u003e1,038.57\\u003c/td\\u003e\\u003ctd\\u003e0\\u003c/td\\u003e\\u003c/tr\\u003e"}
      """;

  @Test
  void parsesDatesAndCloses() {
    final var prices = FtDownload.parseHistory(HISTORY);
    assertEquals(2, prices.size());
    assertEquals(LocalDate.of(2026, 10, 27), prices.getFirst().getDate());
    assertEquals(38_67000000L, prices.getFirst().getValue(), "the close, not the open");
    assertEquals(LocalDate.of(2026, 10, 5), prices.getLast().getDate());
    assertEquals(1038_57000000L, prices.getLast().getValue());
    assertEquals(List.of(), FtDownload.parseHistory("{\"data\":{},\"html\":\"\"}"));
  }

  @Test
  void readsXidAndInceptionFromTheTearsheet() {
    final var tearsheet = FtDownload.parseTearsheet("""
        <div data-mod-config="{&quot;xid&quot;:&quot;1234567890&quot;,&quot;assetClass&quot;:&quot;Fund&quot;}">
        <div data-mod-config="{&quot;inception&quot;:&quot;2007-06-25T00:00:00Z&quot;,&quot;symbol&quot;:&quot;1\
        025661316&quot;}">""");
    assertEquals("1234567890", tearsheet.xid());
    assertEquals(LocalDate.of(2007, 6, 25), tearsheet.inception());
    assertNull(FtDownload.parseTearsheet("<html>no such fund</html>").xid());
  }

  @Test
  void splitsRangesIntoYears() {
    assertEquals(List.of(
        new FtDownload.Range(LocalDate.of(2024, 3, 1), LocalDate.of(2025, 2, 28)),
        new FtDownload.Range(LocalDate.of(2025, 3, 1), LocalDate.of(2026, 2, 28)),
        new FtDownload.Range(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 1))),
        FtDownload.chunks(LocalDate.of(2024, 3, 1), LocalDate.of(2026, 3, 1)));
    assertEquals(List.of(), FtDownload.chunks(LocalDate.of(2026, 3, 2), LocalDate.of(2026, 3, 1)));
  }
}
