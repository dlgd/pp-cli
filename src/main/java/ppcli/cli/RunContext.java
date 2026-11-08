// SPDX-License-Identifier: Apache-2.0
package ppcli.cli;

import java.io.PrintStream;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * What a command may use from its environment: output streams, the clock and the environment variables (injected so
 * tests are deterministic).
 *
 * @param out standard output
 * @param err standard error
 * @param clock source of "today"
 * @param env environment variables (such as {@code PP_FILE})
 */
public record RunContext(PrintStream out, PrintStream err, Clock clock, Map<String, String> env) {

  public RunContext {
    Objects.requireNonNull(out, "out");
    Objects.requireNonNull(err, "err");
    Objects.requireNonNull(clock, "clock");
    env = Map.copyOf(env);
  }

  /** A context without environment variables. */
  public RunContext(final PrintStream out, final PrintStream err, final Clock clock) {
    this(out, err, clock, Map.of());
  }

  /** The process's standard streams (see {@link Streams}), the system clock and the process environment. */
  public static RunContext system() {
    return new RunContext(Streams.stdout(), Streams.stderr(), Clock.systemDefaultZone(), System.getenv());
  }

  /** The value of an environment variable, if set and not blank. */
  public Optional<String> env(final String name) {
    return Optional.ofNullable(env.get(name)).filter(v -> !v.isBlank());
  }

  /** Today's date according to {@link #clock()}. */
  public LocalDate today() {
    return LocalDate.now(clock);
  }
}
