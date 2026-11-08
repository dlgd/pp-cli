// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ppcli.analysis.Periods;
import ppcli.cli.ExitCode;
import ppcli.testing.CliRunner;
import ppcli.testing.Fixtures;

/** {@code pp statement --per} time series, quarterly periods and {@code --liquidity}. */
class StatementSeriesTest {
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

  @Test
  void quartersFollowTheCalendarAndAreClippedToTheRange() {
    final var periods = Periods.split(LocalDate.of(2024, 12, 31), LocalDate.of(2025, 8, 15), Periods.Split.QUARTER);
    assertEquals(List.of("2025-Q1", "2025-Q2", "2025-Q3"), periods.stream().map(Periods.Period::label).toList());
    assertEquals(LocalDate.of(2025, 3, 31), periods.getFirst().end());
    assertEquals(LocalDate.of(2025, 8, 15), periods.getLast().end());
    assertEquals(List.of(LocalDate.of(2025, 2, 10), LocalDate.of(2025, 3, 31), LocalDate.of(2025, 4, 30)),
        Periods.dates(LocalDate.of(2025, 2, 10), LocalDate.of(2025, 4, 30), Periods.Split.QUARTER));
  }

  @Test
  void everyMonthGivesTheOpeningDateEachMonthEndAndTheLastDate() {
    final var run = CliRunner.run("statement", "-f", file, "--accounts", "Cash A,Depot", "--per", "month", "--from",
        "2024-12-31", "--totals", "--format", "json");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    final var rows = JsonParser.parseString(run.out()).getAsJsonArray().asList().stream()
        .map(e -> e.getAsJsonObject()).toList();
    assertEquals(List.of("2024-12-31", "2025-01-31", "2025-02-01"),
        rows.stream().map(r -> r.get("date").getAsString()).toList());
    assertEquals("0.00", rows.getFirst().get("total").getAsBigDecimal().toPlainString());
    assertEquals("517.96", rows.get(1).get("cash").getAsBigDecimal().toPlainString());
    final var text = CliRunner.run("statement", "-f", file, "--accounts", "Cash A", "--per", "year", "--from",
        "2024-12-31", "--totals");
    assertTrue(text.out().matches("(?s).*2025-02-01\\s+517\\.96\\s+0\\.00\\s+517\\.96.*"), text.out());
  }

  @Test
  void badSeriesOptions() {
    assertEquals(ExitCode.USAGE, CliRunner.run("statement", "-f", file, "--accounts", "Cash A", "--per",
        "month").exitCode());
    assertEquals(ExitCode.USAGE, CliRunner.run("statement", "-f", file, "--accounts", "Cash A", "2025-01-01", "--per",
        "month", "--from", "2024-12-31").exitCode());
    assertEquals(ExitCode.USAGE, CliRunner.run("statement", "-f", file, "--accounts", "Cash A", "--from",
        "2024-12-31").exitCode());
    assertEquals(ExitCode.USAGE, CliRunner.run("statement", "-f", file, "--accounts", "Cash A", "--per", "week",
        "--from", "2024-12-31")
        .exitCode());
  }

  @Test
  void liquiditySplitsTheSelectionByFilters() throws IOException {
    final var grouped = dir.resolve("grouped.xml");
    final var filters = Fixtures.write(dir, "filters.csv", """
        Type,Filter,Target
        Filter,Free,Cash A
        Filter,Locked,Depot;Cash A
        """);
    assertEquals(ExitCode.OK, CliRunner.run("apply", filters, "-f", file, "-o", grouped).exitCode());
    final var run = CliRunner.run("statement", "-f", grouped, "--accounts", "Cash A,Cash B,Depot", "--liquidity",
        "Free;Locked", "--format", "json");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    final var day = JsonParser.parseString(run.out()).getAsJsonArray().get(0).getAsJsonObject();
    final var lines = day.getAsJsonArray("filters").asList().stream().map(e -> e.getAsJsonObject()).toList();
    assertEquals(List.of("Free", "Locked", "(in no filter)"),
        lines.stream().map(l -> l.get("filter").getAsString()).toList());
    assertEquals("517.96", lines.get(0).get("total").getAsBigDecimal().toPlainString());
    // Depot (Alpha 440.99 + Beta 21.23) and Cash A again
    assertEquals("462.22", lines.get(1).get("securities").getAsBigDecimal().toPlainString());
    assertEquals("980.18", lines.get(1).get("total").getAsBigDecimal().toPlainString());
    // Cash B 60.00 and Depot 2 (Beta 10.00)
    assertEquals("70.00", lines.get(2).get("total").getAsBigDecimal().toPlainString());
    assertEquals("1050.18", day.get("total").getAsBigDecimal().toPlainString());
    assertTrue(run.err().contains("warning: in several filters, counted in each: Cash A"), run.err());

    final var text = CliRunner.run("statement", "-f", grouped, "--accounts", "Cash A", "2025-02-01", "--liquidity",
        "Free");
    assertTrue(text.out().matches("(?s).*Free\\s+517\\.96\\s+0\\.00\\s+517\\.96\\s+100\\.0%.*"), text.out());
    assertEquals(ExitCode.ABORT, CliRunner.run("statement", "-f", grouped, "--accounts", "Cash A", "--liquidity",
        "Nope").exitCode());
    assertEquals(ExitCode.USAGE, CliRunner.run("statement", "-f", grouped, "--accounts", "Cash A", "--liquidity",
        "Free", "--totals")
        .exitCode());
  }
}
