// SPDX-License-Identifier: Apache-2.0
package ppcli.cli;

import java.io.Console;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * Output streams that behave the same on every platform: lines end with {@code \n} (never {@code \r\n}), and text is
 * UTF-8 unless it goes to an interactive terminal, which gets the terminal's own encoding (e.g. the Windows console
 * code page) so accents display correctly. Piped or redirected output, which an AI agent or a script reads, is UTF-8.
 */
public final class Streams {
  private Streams() {}

  /** A {@link PrintStream} on {@code out} whose {@code println} writes {@code \n}, auto-flushing. */
  public static PrintStream lf(final OutputStream out, final Charset charset) {
    return new LfPrintStream(out, charset);
  }

  /** Standard output. */
  public static PrintStream stdout() {
    return lf(new FileOutputStream(FileDescriptor.out), charset("stdout.encoding"));
  }

  /** Standard error (through {@link System#err}, which the launcher may have filtered). */
  public static PrintStream stderr() {
    return lf(System.err, charset("stderr.encoding"));
  }

  private static Charset charset(final String property) {
    if (!isTerminal()) {
      return StandardCharsets.UTF_8;
    }
    return Optional.ofNullable(System.getProperty(property))
        .flatMap(name -> {
          try {
            return Optional.of(Charset.forName(name));
          } catch (final IllegalArgumentException e) {
            return Optional.empty();
          }
        })
        .orElse(StandardCharsets.UTF_8);
  }

  /** Whether the process talks to an interactive terminal (Java 22+ also returns a console when redirected). */
  private static boolean isTerminal() {
    final Console console = System.console();
    if (console == null) {
      return false;
    }
    try {
      return (Boolean) Console.class.getMethod("isTerminal").invoke(console);
    } catch (final ReflectiveOperationException e) {
      return true; // Java 21: a console exists only for a terminal
    }
  }

  /** {@code println} variants end lines with {@code \n} instead of the platform's line separator. */
  private static final class LfPrintStream extends PrintStream {
    LfPrintStream(final OutputStream out, final Charset charset) {
      super(out, true, charset);
    }

    @Override
    public void println() {
      print('\n');
    }

    @Override
    public void println(final boolean x) {
      synchronized (this) {
        print(x);
        print('\n');
      }
    }

    @Override
    public void println(final char x) {
      synchronized (this) {
        print(x);
        print('\n');
      }
    }

    @Override
    public void println(final int x) {
      synchronized (this) {
        print(x);
        print('\n');
      }
    }

    @Override
    public void println(final long x) {
      synchronized (this) {
        print(x);
        print('\n');
      }
    }

    @Override
    public void println(final float x) {
      synchronized (this) {
        print(x);
        print('\n');
      }
    }

    @Override
    public void println(final double x) {
      synchronized (this) {
        print(x);
        print('\n');
      }
    }

    @Override
    public void println(final char[] x) {
      synchronized (this) {
        print(x);
        print('\n');
      }
    }

    @Override
    public void println(final String x) {
      synchronized (this) {
        print(x);
        print('\n');
      }
    }

    @Override
    public void println(final Object x) {
      final var s = String.valueOf(x);
      synchronized (this) {
        print(s);
        print('\n');
      }
    }
  }
}
