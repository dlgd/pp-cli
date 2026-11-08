// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ppcli.cli.ExitCode;
import ppcli.testing.CliRunner;
import ppcli.testing.Fixtures;

/** {@code pp payments} on the applied fixture (see {@link ApplyCommandTest#ALL_TYPES}). */
class PaymentsCommandTest {
  @TempDir
  Path dir;
  Path file;

  @BeforeEach
  void setUp() throws IOException {
    final var base = Fixtures.baseFile(dir);
    file = dir.resolve("applied.xml");
    final var run = CliRunner.run("apply", Fixtures.write(dir, "all.csv", ApplyCommandTest.ALL_TYPES), "-f", base, "-o",
        file);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
  }

  private static JsonObject json(final Object... args) {
    final var run = CliRunner.run(args);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    return JsonParser.parseString(run.out()).getAsJsonObject();
  }

  private static String amount(final JsonObject o, final String field) {
    return o.get(field).getAsBigDecimal().toPlainString();
  }

  @Test
  void splitsEarningsIntoDividendsAndInterestWithGrossDividendsAndAllCosts() {
    final var total = json("payments", "-f", file, "--format", "json").getAsJsonObject("total");
    // Dividend 12.34 net + 2.00 tax withheld; interest 1.11; fees: 5 on the buy + 0.50; taxes: 2.00 + 1 on the sell.
    assertEquals("14.34", amount(total, "dividends"));
    assertEquals("1.11", amount(total, "interest"));
    assertEquals("15.45", amount(total, "earnings"));
    assertEquals("5.50", amount(total, "fees"));
    assertEquals("3.00", amount(total, "taxes"));
    assertEquals("6.95", amount(total, "net"));
  }

  @Test
  void matchesTheEarningsFeesAndTaxesOfPerformance() {
    final var income = json("payments", "-f", file, "--accounts", "Cash A,Depot", "--format",
        "json").getAsJsonObject("total");
    final var perf = json("performance", "-f", file, "--accounts", "Cash A,Depot", "--format",
        "json").getAsJsonObject("total");
    for (final var field : new String[] {"earnings", "fees", "taxes"}) {
      assertEquals(0, income.get(field).getAsBigDecimal().compareTo(perf.get(field).getAsBigDecimal()), field);
    }
  }

  @Test
  void listsPaymentsPerSecurityAndPerPeriod() {
    final var root = json("payments", "-f", file, "--per", "month", "--from", "2024-12-31", "--format", "json");
    assertEquals(2, root.getAsJsonArray("periods").size());
    final var securities = root.getAsJsonArray("securities").asList().stream().map(e -> e.getAsJsonObject()).toList();
    assertEquals("Alpha Fund", securities.getFirst().get("security").getAsString());
    assertEquals("14.34", amount(securities.getFirst(), "earnings"));
    assertEquals("(not linked to a security)", securities.getLast().get("security").getAsString());
    final var text = CliRunner.run("payments", "-f", file, "--per-security");
    assertTrue(text.out().matches("(?s).*Alpha Fund\\s+XX0000000001\\s+14\\.34.*"), text.out());
  }

  @Test
  void badInputs() {
    assertEquals(ExitCode.ABORT, CliRunner.run("payments", "-f", file, "--accounts", "nothing like this").exitCode());
    assertEquals(ExitCode.USAGE, CliRunner.run("payments", "-f", file, "--per", "decade").exitCode());
  }
}
