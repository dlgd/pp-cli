// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import ppcli.cli.ExitCode;
import ppcli.portfolio.AppProcess;
import ppcli.testing.CliRunner;
import ppcli.testing.Fixtures;

class PromoteCommandTest {
  @TempDir
  Path dir;
  Path real;
  Path changed;
  /** Unique per test so a real running PP never interferes. */
  final String fakeApp = "PpCliFakeApp-" + UUID.randomUUID();

  @BeforeEach
  void setUp() throws IOException {
    real = Fixtures.baseFile(dir).resolveSibling("portfolio.xml");
    Files.move(dir.resolve("base.xml"), real);
    changed = dir.resolve("changed.xml");
    final var run = CliRunner.run("apply", Fixtures.write(dir, "dep.csv",
        "Type,Cash Account,Date,Value\nDeposit,Cash A,2025-01-01,10\n"), "-f", real, "-o", changed);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
  }

  private CliRunner.Result install() {
    return CliRunner.run(List.of(new PromoteCommand(new AppProcess(fakeApp))), "promote", changed, "-f", real,
        "--topic", "test-topic");
  }

  @Test
  void backsUpAndReplaces() throws IOException {
    final var original = Files.readAllBytes(real);
    final var run = install();
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    final var backup = dir.resolve("portfolio." + CliRunner.TODAY + ".pre-test-topic.xml");
    assertArrayEquals(original, Files.readAllBytes(backup));
    assertArrayEquals(Files.readAllBytes(changed), Files.readAllBytes(real));
    assertTrue(run.out().contains("DEPOSIT ACCOUNT    Cash A: 0 -> 1"), run.out());
    assertTrue(run.out().contains("backup: " + backup), run.out());
    assertTrue(Files.notExists(dir.resolve(".portfolio.xml.pp-install.xml")), "temporary copy removed");

    assertEquals(ExitCode.OK, install().exitCode());
    assertTrue(Files.exists(dir.resolve("portfolio." + CliRunner.TODAY + ".pre-test-topic-2.xml")));
  }

  @Test
  @EnabledOnOs(OS.LINUX)
  void refusesWhilePortfolioPerformanceRuns() throws IOException, InterruptedException {
    final var original = Files.readAllBytes(real);
    final var fake = new ProcessBuilder("bash", "-c", "exec -a " + fakeApp + " sleep 30").start();
    try {
      Thread.sleep(300);
      final var run = install();
      assertEquals(ExitCode.ABORT, run.exitCode());
      assertTrue(run.err().contains("Portfolio Performance is running"), run.err());
      assertArrayEquals(original, Files.readAllBytes(real));
    } finally {
      fake.destroyForcibly();
    }
  }

  @Test
  void validatesArguments() {
    assertEquals(ExitCode.USAGE, CliRunner.run("promote", changed, "-f", real).exitCode(), "--topic required");
    assertEquals(ExitCode.USAGE, CliRunner.run("promote", changed, "-f", real, "--topic", "Not A Slug").exitCode());
    assertEquals(ExitCode.ABORT, install(real, real).exitCode(), "same file");
  }

  private CliRunner.Result install(final Path from, final Path to) {
    return CliRunner.run(List.of(new PromoteCommand(new AppProcess(fakeApp))), "promote", from, "-f", to, "--topic",
        "x");
  }

  @Test
  void backupNamesNeverOverwrite() throws IOException {
    final var date = LocalDate.of(2026, 1, 2);
    assertEquals(dir.resolve("portfolio.2026-01-02.pre-t.xml"), PromoteCommand.backupPath(real, "t", date));
    Files.createFile(dir.resolve("portfolio.2026-01-02.pre-t.xml"));
    Files.createFile(dir.resolve("portfolio.2026-01-02.pre-t-2.xml"));
    assertEquals(dir.resolve("portfolio.2026-01-02.pre-t-3.xml"), PromoteCommand.backupPath(real, "t", date));
  }
}
