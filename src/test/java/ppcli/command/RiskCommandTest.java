// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

/** {@code pp risk} on a fully invested account whose quote rises to 60, falls to 45 and recovers. */
class RiskCommandTest {
  static final String INVESTED = """
      Type,Cash Account,Securities Account,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,Fees,Taxes,Note,\
      Quote Feed,Target
      Deposit,Cash A,,2025-01-02,,,,,500,,,,,
      Buy,Cash A,Depot,2025-01-02,,XX0000000001,,10,500,,,,,
      Quote,,,2025-01-06,,XX0000000001,,,60,,,,,
      Quote,,,2025-01-07,,XX0000000001,,,45,,,,,
      Quote,,,2025-01-08,,XX0000000001,,,50,,,,,
      Quote,,,2025-01-09,,XX0000000001,,,61,,,,,
      """;

  @TempDir
  Path dir;
  Path file;

  @BeforeEach
  void setUp() throws IOException {
    final var base = Fixtures.baseFile(dir);
    file = dir.resolve("applied.xml");
    final var run = CliRunner.run("apply", Fixtures.write(dir, "invested.csv", INVESTED), "-f", base, "-o", file);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
  }

  @Test
  void maxDrawdownIsTheFallFromThePeakWithItsDates() {
    final var run = CliRunner.run("risk", "-f", file, "--accounts", "Cash A,Depot", "--to", "2025-01-10", "--format",
        "json");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    final var total = JsonParser.parseString(run.out()).getAsJsonObject().getAsJsonObject("total");
    assertEquals(0, total.get("maxDrawdown").getAsBigDecimal().compareTo(new java.math.BigDecimal("0.25")),
        total.toString());
    final var span = total.getAsJsonObject("maxDrawdownSpan");
    assertEquals("2025-01-06", span.get("start").getAsString());
    assertEquals("2025-01-07", span.get("end").getAsString());
    assertEquals(0, total.get("ttwror").getAsBigDecimal().compareTo(new java.math.BigDecimal("0.22")),
        total.toString());
    assertTrue(total.get("volatility").getAsBigDecimal().signum() > 0, total.toString());
    assertTrue(total.get("semideviation").getAsBigDecimal().signum() > 0, total.toString());
  }

  @Test
  void printsPeriodsAndRejectsBadInputs() {
    final var run = CliRunner.run("risk", "-f", file, "--accounts", "Cash A,Depot", "--to", "2025-01-10", "--per",
        "month");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains("-25.00%") && run.out().contains("2025-01-06..2025-01-07"), run.out());
    assertEquals(ExitCode.ABORT, CliRunner.run("risk", "-f", file, "--accounts", "nothing like this").exitCode());
    assertEquals(ExitCode.OK, CliRunner.run("risk", "-f", file).exitCode(), "all accounts by default");
  }
}
