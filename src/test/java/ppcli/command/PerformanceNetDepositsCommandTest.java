// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ppcli.cli.ExitCode;
import ppcli.testing.CliRunner;
import ppcli.testing.Fixtures;

/** {@code pp net-deposits} and {@code pp performance} on the applied fixture (see {@link ApplyCommandTest#ALL_TYPES}). */
class PerformanceNetDepositsCommandTest {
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

  private static String net(final String json) {
    return JsonParser.parseString(json).getAsJsonObject().getAsJsonObject("total").get("net").getAsBigDecimal()
        .toPlainString();
  }

  private static java.util.List<com.google.gson.JsonObject> entries(final String json) {
    return JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("entries").asList().stream()
        .map(f -> f.getAsJsonObject()).toList();
  }

  @Test
  void movesBetweenSelectedAccountsAreInternal() {
    // Everything selected: the netDeposits, buys, sells, dividend and interest stay inside; only the deposit (1000.01),
    // the delivery of 3.12345679 BETA (30.00) and the removal (-40) cross the boundary.
    final var run = CliRunner.run("net-deposits", "-f", file, "--accounts", "Cash A,Cash B,Depot", "--format", "json");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    final var entries = entries(run.out());
    assertEquals(java.util.List.of("DEPOSIT", "DELIVERY_INBOUND", "REMOVAL"),
        entries.stream().map(f -> f.get("type").getAsString()).toList());
    assertEquals("1000.01", entries.get(0).get("amount").getAsBigDecimal().toPlainString());
    assertEquals("-40.00", entries.get(2).get("amount").getAsBigDecimal().toPlainString());
    assertEquals("990.01", net(run.out()));
  }

  @Test
  void transfersFromOutsideTheSelectionEnterWithTheirOtherSide() {
    final var securities = entries(CliRunner.run("net-deposits", "-f", file, "--accounts", "Depot 2", "--format",
        "json").out());
    assertEquals(1, securities.size());
    assertEquals("TRANSFER_IN", securities.getFirst().get("type").getAsString());
    assertEquals("Depot", securities.getFirst().get("offsetAccount").getAsString());
    assertEquals("10.00", securities.getFirst().get("amount").getAsBigDecimal().toPlainString());

    final var cash = entries(CliRunner.run("net-deposits", "-f", file, "--accounts", "Cash B", "--format", "json").out());
    assertEquals(java.util.List.of("TRANSFER_IN", "REMOVAL"),
        cash.stream().map(f -> f.get("type").getAsString()).toList());
    assertEquals("Cash A", cash.getFirst().get("offsetAccount").getAsString());
  }

  @Test
  void netDepositsPerYearAreListedByPeriod() {
    final var run = CliRunner.run("net-deposits", "-f", file, "--accounts", "Cash A,Cash B,Depot", "--per", "year",
        "--from", "2024-12-31");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains("2025"), run.out());
    assertTrue(run.out().contains("total"), run.out());
  }

  @Test
  void performanceNetDepositsEqualTheListedDepositsOfTheSameSelection() {
    for (final var selection : new String[] {"Cash A,Cash B,Depot", "Cash A", "Cash B", "Depot 2", "Cash A,Depot 2"}) {
      final var entries = CliRunner.run("net-deposits", "-f", file, "--accounts", selection, "--format", "json");
      final var perf = CliRunner.run("performance", "-f", file, "--accounts", selection, "--format", "json");
      assertEquals(ExitCode.OK, perf.exitCode(), perf.err());
      final var netDeposits = JsonParser.parseString(perf.out()).getAsJsonObject().getAsJsonObject("total")
          .get("netDeposits").getAsBigDecimal();
      assertEquals(0, new java.math.BigDecimal(net(entries.out())).compareTo(netDeposits),
          selection + ": net-deposits " + net(entries.out()) + " vs performance " + netDeposits);
    }
  }

  @Test
  void performanceSplitsIntoYearsAndGivesDeltaAsValueChangeMinusNetDeposits() {
    final var run = CliRunner.run("performance", "-f", file, "--accounts", "Cash A,Cash B,Depot", "--from",
        "2024-12-31", "--per", "year", "--format", "json");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    final var root = JsonParser.parseString(run.out()).getAsJsonObject();
    assertEquals(1, root.getAsJsonArray("periods").size());
    final var total = root.getAsJsonObject("total");
    final var delta = total.get("endValue").getAsBigDecimal().subtract(total.get("startValue").getAsBigDecimal())
        .subtract(total.get("netDeposits").getAsBigDecimal());
    assertEquals(0, delta.compareTo(total.get("delta").getAsBigDecimal()), total.toString());
    final var text = CliRunner.run("performance", "-f", file, "--accounts", "Cash A,Cash B,Depot", "--from",
        "2024-12-31");
    assertTrue(text.out().contains("TTWROR") && text.out().contains("IRR"), text.out());
  }

  @Test
  void badInputs() {
    assertEquals(ExitCode.ABORT, CliRunner.run("performance", "-f", file, "--accounts",
        "nothing like this").exitCode());
    assertEquals(ExitCode.USAGE, CliRunner.run("net-deposits", "-f", file, "--accounts", "Cash A", "--per",
        "decade").exitCode());
    assertEquals(ExitCode.USAGE, CliRunner.run("performance", "-f", file, "--accounts", "Cash A", "--from",
        "2025-02-01", "--to", "2025-01-01")
        .exitCode());
  }

  @Test
  void performancePerAccountAddsUpToTheSelectionsDelta() {
    final var run = CliRunner.run("performance", "-f", file, "--accounts", "Cash A,Cash B,Depot", "--per", "account",
        "--format", "json");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertFalse(run.err().contains("pp net-deposits adds up to"), run.err());
    final var root = JsonParser.parseString(run.out()).getAsJsonObject();
    assertEquals("account", root.get("by").getAsString());
    final var rows = root.getAsJsonArray("periods").asList().stream().map(e -> e.getAsJsonObject()).toList();
    assertEquals(java.util.List.of("Cash A", "Cash B", "Depot", "Depot 2"),
        rows.stream().map(r -> r.get("label").getAsString()).toList());
    final var sum = rows.stream().map(r -> r.get("delta").getAsBigDecimal()).reduce(java.math.BigDecimal.ZERO,
        java.math.BigDecimal::add);
    assertEquals(0, sum.compareTo(root.getAsJsonObject("total").get("delta").getAsBigDecimal()),
        "internal moves cancel out: " + sum + " vs " + root.getAsJsonObject("total"));
    assertTrue(CliRunner.run("performance", "-f", file, "--accounts", "Cash A,Depot", "--per",
        "account").out().contains("  account "));
  }

  @Test
  void performancePerSecurity() {
    final var run = CliRunner.run("performance", "-f", file, "--accounts", "Cash A,Depot", "--per", "security",
        "--format", "json");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    final var rows = JsonParser.parseString(run.out()).getAsJsonObject().getAsJsonArray("periods").asList().stream()
        .map(e -> e.getAsJsonObject()).toList();
    assertEquals(java.util.List.of("Alpha Fund", "Beta"),
        rows.stream().map(r -> r.get("label").getAsString()).toList());
    final var alpha = rows.getFirst();
    // PP's view of the security: the dividend (14.34 gross) is its earning, paid out of it as a flow
    assertEquals("14.34", alpha.get("earnings").getAsBigDecimal().toPlainString());
    final var delta = alpha.get("endValue").getAsBigDecimal().subtract(alpha.get("startValue").getAsBigDecimal())
        .subtract(alpha.get("netDeposits").getAsBigDecimal());
    assertEquals(0, delta.compareTo(alpha.get("delta").getAsBigDecimal()), alpha.toString());
    assertEquals(ExitCode.USAGE, CliRunner.run("performance", "-f", file, "--accounts", "Cash A", "--per",
        "owner").exitCode());
  }
}
