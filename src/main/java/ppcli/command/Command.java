// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.util.List;
import java.util.Set;
import ppcli.cli.Args;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.portfolio.AppProcess;

/** A {@code pp} sub-command. */
public sealed interface Command permits TaxonomyCommand, ApplyCommand, BackfillCommand, CheckCommand, DiffCommand,
    TerCommand, NetDepositsCommand, FiltersCommand, PaymentsCommand, PromoteCommand, SearchCommand,
    PerformanceCommand, QuotesCommand, StatementCommand, RiskCommand, SecuritiesCommand, RebalanceCommand,
    TransactionsCommand {

  /** The headings commands are listed under in {@code pp help}. */
  enum Section {
    /** Reading the file as it is. */
    INSPECT("Inspect"),
    /** Figures over a reporting period. */
    ANALYZE("Analyze"),
    /** Historical quotes and quote feeds. */
    QUOTES("Quotes"),
    /** Preparing and installing changes. */
    CHANGE("Change"),
    /** Consistency checks. */
    VERIFY("Verify");

    private final String title;

    Section(final String title) {
      this.title = title;
    }

    /** The heading shown in the help. */
    public String title() {
      return title;
    }
  }

  /** The name typed after {@code pp}. */
  String name();

  /** The heading the command is listed under. */
  Section section();

  /** Arguments and options after the name, for the usage line. */
  String synopsis();

  /** One-line description, for help. */
  String description();

  /** What the command does and its options, for {@code pp <command> --help} (may be empty). */
  default String details() {
    return "";
  }

  /** Example command lines (without explanation), for help. */
  default List<String> examples() {
    return List.of();
  }

  /** Whether the command reads the portfolio file of {@code -f} or {@code PP_FILE}. */
  default boolean usesFile() {
    return true;
  }

  /** Boolean flags this command accepts (without {@code --}). */
  default Set<String> flags() {
    return Set.of();
  }

  /** Valued options this command accepts (without {@code --}), besides {@code --file}. */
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
    return List.of(new StatementCommand(), new TransactionsCommand(), new SecuritiesCommand(), new FiltersCommand(),
        new TaxonomyCommand(), new PerformanceCommand(), new NetDepositsCommand(), new PaymentsCommand(),
        new RiskCommand(), new TerCommand(), new QuotesCommand(), new BackfillCommand(), new SearchCommand(),
        new RebalanceCommand(), new ApplyCommand(), new DiffCommand(), new PromoteCommand(AppProcess.fromEnvironment()),
        new CheckCommand());
  }
}
