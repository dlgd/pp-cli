// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.util.List;
import java.util.Set;
import ppcli.cli.Args;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.portfolio.AppProcess;

/** A {@code pp} sub-command. */
public sealed interface Command permits AllocCommand, ApplyCommand, BackfillCommand, CheckCommand, CmpCommand,
    FeedTestCommand, FeesCommand, FlowsCommand, GroupsCommand, IncomeCommand, InstallCommand, LookupCommand,
    PerfCommand, PricesCommand, ReportCommand, RiskCommand, SecuritiesCommand, SolveCommand, TxnsCommand {

  /** The name typed after {@code pp}. */
  String name();

  /** Arguments and options, for help. */
  String synopsis();

  /** One-line description, for help. */
  String description();

  /** Additional help text (may be empty). */
  default String details() {
    return "";
  }

  /** Boolean flags this command accepts (without {@code --}). */
  default Set<String> flags() {
    return Set.of();
  }

  /** Valued options this command accepts (without {@code --}). */
  default Set<String> options() {
    return Set.of();
  }

  /**
   * Runs the command.
   *
   * @throws ppcli.cli.CliException for expected failures (usage errors, aborts)
   */
  ExitCode run(Args args, RunContext context);

  /** All commands in help order, wired for production use. */
  static List<Command> all() {
    return List.of(new ReportCommand(), new AllocCommand(), new TxnsCommand(), new SecuritiesCommand(),
        new GroupsCommand(), new FeesCommand(), new PerfCommand(), new FlowsCommand(), new IncomeCommand(), new RiskCommand(), new PricesCommand(), new SolveCommand(), new ApplyCommand(), new CmpCommand(),
        new BackfillCommand(), new FeedTestCommand(), new LookupCommand(),
        new InstallCommand(AppProcess.fromEnvironment()), new CheckCommand());
  }
}
