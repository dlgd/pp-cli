// SPDX-License-Identifier: Apache-2.0
package ppcli.testing;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import ppcli.Cli;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.cli.Streams;
import ppcli.command.Command;

/** Runs the CLI in-process with captured output and a fixed clock ({@link #TODAY}). */
public final class CliRunner {
  /** "Today" for every test run. */
  public static final LocalDate TODAY = LocalDate.of(2025, 2, 1);

  private CliRunner() {}

  /**
   * Captured outcome of one run.
   *
   * @param exitCode exit code
   * @param out standard output
   * @param err standard error
   */
  public record Result(ExitCode exitCode, String out, String err) {}

  /** Runs {@code pp args...} with all production commands; arguments are converted with {@code toString()}. */
  public static Result run(final Object... args) {
    return run(Command.all(), args);
  }

  /** Runs {@code pp args...} with the given commands. */
  public static Result run(final List<Command> commands, final Object... args) {
    return run(commands, Map.of(), args);
  }

  /** Runs {@code pp args...} with all production commands and the given environment variables. */
  public static Result runWithEnv(final Map<String, String> env, final Object... args) {
    return run(Command.all(), env, args);
  }

  private static Result run(final List<Command> commands, final Map<String, String> env, final Object... args) {
    final var out = new ByteArrayOutputStream();
    final var err = new ByteArrayOutputStream();
    final var clock = Clock.fixed(TODAY.atStartOfDay().toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
    final var context = new RunContext(Streams.lf(out, StandardCharsets.UTF_8), Streams.lf(err, StandardCharsets.UTF_8),
        clock, env);
    final var exitCode = new Cli(context, commands).run(Arrays.stream(args).map(Object::toString).toList());
    return new Result(exitCode, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
  }
}
