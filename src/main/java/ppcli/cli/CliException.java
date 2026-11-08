// SPDX-License-Identifier: Apache-2.0
package ppcli.cli;

/**
 * An expected failure that ends a command with a message for the user and a non-zero {@link ExitCode}. Messages
 * contain names, amounts and line numbers only, never file contents.
 */
public final class CliException extends RuntimeException {
  private static final long serialVersionUID = 1L;

  private final ExitCode exitCode;

  private CliException(final ExitCode exitCode, final String message) {
    super(message);
    this.exitCode = exitCode;
  }

  /** A command-line usage error ({@link ExitCode#USAGE}). */
  public static CliException usage(final String message) {
    return new CliException(ExitCode.USAGE, message);
  }

  /** A validation error or abort; nothing was written ({@link ExitCode#ABORT}). */
  public static CliException abort(final String message) {
    return new CliException(ExitCode.ABORT, message);
  }

  /** The exit code the process should end with. */
  public ExitCode exitCode() {
    return exitCode;
  }
}
