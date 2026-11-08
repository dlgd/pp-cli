// SPDX-License-Identifier: Apache-2.0
package ppcli;

import java.util.List;
import ppcli.cli.RunContext;

/** Entry point of the {@code pp} command. */
public final class Main {
  private Main() {}

  /** Runs {@code pp} with the process arguments and exits with the command's exit code. */
  public static void main(final String[] args) {
    final var context = RunContext.system();
    final var exitCode = new Cli(context).run(List.of(args));
    context.out().flush();
    context.err().flush();
    System.exit(exitCode.code());
  }
}
