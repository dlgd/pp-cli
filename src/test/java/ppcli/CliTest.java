// SPDX-License-Identifier: Apache-2.0
package ppcli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import ppcli.cli.ExitCode;
import ppcli.command.Command;
import ppcli.testing.CliRunner;

class CliTest {

  @Test
  void helpListsEveryCommand() {
    final var run = CliRunner.run("help");
    assertEquals(ExitCode.OK, run.exitCode());
    Command.all().forEach(c -> assertTrue(run.out().contains("pp " + c.name() + " "), c.name()));
  }

  @Test
  void helpForOneCommandShowsDetails() {
    final var run = CliRunner.run("help", "apply");
    assertTrue(run.out().contains("CSV columns: Type,Owner,Cash,Date"), run.out());
  }

  @Test
  void versionNamesThePortfolioPerformanceCore() {
    assertTrue(CliRunner.run("--version").out().matches("pp-cli \\S+ \\(PP core name\\.abuchen\\.portfolio.*\\)\\R"));
  }

  @Test
  void usageErrors() {
    final var none = CliRunner.run();
    assertEquals(ExitCode.USAGE, none.exitCode());
    assertTrue(none.out().contains("pp report"));

    final var unknown = CliRunner.run("bogus");
    assertEquals(ExitCode.USAGE, unknown.exitCode());
    assertTrue(unknown.err().contains("unknown command 'bogus'"));
    assertFalse(unknown.err().contains("see: pp help"));

    final var badOption = CliRunner.run("report", "x.xml", "f", "--nope");
    assertEquals(ExitCode.USAGE, badOption.exitCode());
    assertTrue(badOption.err().contains("see: pp help report"));
  }

  @Test
  void missingFileAborts() {
    final var run = CliRunner.run("report", "/nonexistent/x.xml", "f");
    assertEquals(ExitCode.ABORT, run.exitCode());
    assertTrue(run.err().startsWith("ABORT: file not found"));
  }
}
