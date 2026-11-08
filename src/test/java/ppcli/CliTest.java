// SPDX-License-Identifier: Apache-2.0
package ppcli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ppcli.cli.ExitCode;
import ppcli.command.Command;
import ppcli.testing.CliRunner;
import ppcli.testing.Fixtures;

class CliTest {

  @Test
  void helpListsEveryCommandUnderItsSection() {
    final var run = CliRunner.run("help");
    assertEquals(ExitCode.OK, run.exitCode());
    Command.all().forEach(c -> assertTrue(run.out().contains("\n  " + c.name() + " "), c.name()));
    for (final var section : Command.Section.values()) {
      assertTrue(run.out().contains("\n" + section.title() + ":\n"), section.title());
    }
    assertEquals(run.out(), CliRunner.run("--help").out());
    assertEquals(run.out(), CliRunner.run("-h").out());
  }

  @Test
  void everyCommandHasHelpWithUsageAndExamples() {
    for (final var command : Command.all()) {
      final var run = CliRunner.run("help", command.name());
      assertEquals(ExitCode.OK, run.exitCode(), command.name());
      assertTrue(run.out().startsWith("Usage: pp " + command.name() + " "), run.out());
      assertTrue(run.out().contains("\nExamples:\n  pp " + command.name()), run.out());
      assertTrue(run.out().lines().allMatch(l -> l.length() <= 120), command.name() + ": line over 120 columns");
      assertEquals(run.out(), CliRunner.run(command.name(), "--help").out(), command.name());
    }
  }

  @Test
  void helpOptionWorksAnywhereAndBeatsOtherErrors() {
    final var run = CliRunner.run("apply", "--nope", "-h");
    assertEquals(ExitCode.OK, run.exitCode());
    assertTrue(run.out().contains("CSV columns (any order, missing ones empty): Type, Cash Account"), run.out());
    assertTrue(run.out().contains("  -o, --output <out.xml>"), run.out());
  }

  @Test
  void versionNamesThePortfolioPerformanceCore() {
    for (final var arg : new String[] {"--version", "-V", "version"}) {
      assertTrue(CliRunner.run(arg).out().matches("pp-cli \\S+ \\(PP core name\\.abuchen\\.portfolio.*\\)\\R"), arg);
    }
  }

  @Test
  void usageErrorsSuggestTheRightName() {
    final var none = CliRunner.run();
    assertEquals(ExitCode.USAGE, none.exitCode());
    assertTrue(none.out().contains("  statement "));

    final var unknown = CliRunner.run("bogus");
    assertEquals(ExitCode.USAGE, unknown.exitCode());
    assertTrue(unknown.err().contains("unknown command 'bogus'"));
    assertFalse(unknown.err().contains("see: pp bogus"));

    assertTrue(CliRunner.run("statment").err().contains("did you mean 'statement'?"));
    final var renamed = CliRunner.run("report");
    assertEquals(ExitCode.USAGE, renamed.exitCode());
    assertTrue(renamed.err().contains("'pp report' was renamed to 'pp statement'"), renamed.err());
    assertTrue(CliRunner.run("feed-test").err().contains("'pp quotes --test-feeds'"));

    final var badOption = CliRunner.run("statement", "-f", "x.xml", "--acounts", "f");
    assertEquals(ExitCode.USAGE, badOption.exitCode());
    assertTrue(badOption.err().contains("unknown option --acounts (did you mean --accounts?)"), badOption.err());
    assertTrue(badOption.err().contains("see: pp statement --help"));
    assertTrue(CliRunner.run("performance", "--by", "year").err().contains("--by (replaced by --per)"));
    assertTrue(CliRunner.run("statement", "--json").err().contains("--json (replaced by --format json)"));
    assertTrue(CliRunner.run("statement", "-x").err().contains("unknown option -x"));
    assertTrue(CliRunner.run("statement", "--format", "csv", "-f", "x.xml").err()
        .contains("bad --format 'csv' (expected table, json)"));
  }

  @Test
  void theFileComesFromTheOptionOrTheEnvironment(@TempDir final Path dir) throws IOException {
    final var missing = CliRunner.run("statement");
    assertEquals(ExitCode.USAGE, missing.exitCode());
    assertTrue(missing.err().contains("no portfolio file: give -f <file.xml> or set PP_FILE"), missing.err());

    final var xml = Fixtures.baseFile(dir);
    final var fromEnv = CliRunner.runWithEnv(Map.of("PP_FILE", xml.toString()), "statement", "--totals");
    assertEquals(ExitCode.OK, fromEnv.exitCode(), fromEnv.err());
    assertEquals(CliRunner.run("statement", "--totals", "--file", xml).out(), fromEnv.out());
    assertEquals(fromEnv.out(), CliRunner.run("statement", "--totals", "--file=" + xml).out());
    assertEquals(fromEnv.out(), CliRunner.run("-f", xml, "statement", "--totals").out(), "-f before the command");
    assertEquals(fromEnv.out(), CliRunner.run("--file=" + xml, "statement", "--totals").out());

    final var oldStyle = CliRunner.run("statement", xml);
    assertEquals(ExitCode.USAGE, oldStyle.exitCode());
    assertTrue(oldStyle.err().contains("set PP_FILE (the portfolio file is no longer an argument)"), oldStyle.err());
  }

  @Test
  void missingFileAborts() {
    final var run = CliRunner.run("statement", "-f", "/nonexistent/x.xml", "--accounts", "f");
    assertEquals(ExitCode.ABORT, run.exitCode());
    assertTrue(run.err().startsWith("ABORT: file not found"), run.err());
  }
}
