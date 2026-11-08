// SPDX-License-Identifier: Apache-2.0
package ppcli.cli;

import java.io.PrintStream;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Objects;

/**
 * What a command may use from its environment: output streams and the clock (injected so tests are deterministic).
 *
 * @param out standard output
 * @param err standard error
 * @param clock source of "today"
 */
public record RunContext(PrintStream out, PrintStream err, Clock clock) {

  public RunContext {
    Objects.requireNonNull(out, "out");
    Objects.requireNonNull(err, "err");
    Objects.requireNonNull(clock, "clock");
  }

  /** The process's standard streams (see {@link Streams}) and the system clock. */
  public static RunContext system() {
    return new RunContext(Streams.stdout(), Streams.stderr(), Clock.systemDefaultZone());
  }

  /** Today's date according to {@link #clock()}. */
  public LocalDate today() {
    return LocalDate.now(clock);
  }
}
