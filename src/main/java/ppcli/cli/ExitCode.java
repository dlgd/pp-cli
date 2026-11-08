// SPDX-License-Identifier: Apache-2.0
package ppcli.cli;

/** Process exit codes of {@code pp}. */
public enum ExitCode {
  /** Success. */
  OK(0),
  /** Bad command line. */
  USAGE(1),
  /** Validation failed or the operation was aborted; nothing was written. */
  ABORT(2),
  /** {@code pp check} found problems, or {@code pp backfill} got no history for a security. */
  FINDINGS(3);

  private final int code;

  ExitCode(final int code) {
    this.code = code;
  }

  /** The numeric process exit code. */
  public int code() {
    return code;
  }
}
