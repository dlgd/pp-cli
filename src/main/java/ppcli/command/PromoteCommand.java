// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import ppcli.analysis.ClientDiff;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.portfolio.AppProcess;
import ppcli.portfolio.PortfolioFiles;

/**
 * {@code pp promote <new.xml> --topic <slug>}: the only command that writes the portfolio file itself. Refuses while
 * PP is running, backs the portfolio file up, replaces it with the new file and prints the diff.
 */
public final class PromoteCommand implements Command {
  private final AppProcess app;

  /** A promote command detecting the running PP application with {@code app}. */
  public PromoteCommand(final AppProcess app) {
    this.app = app;
  }

  @Override
  public String name() {
    return "promote";
  }

  @Override
  public Section section() {
    return Section.CHANGE;
  }

  @Override
  public String synopsis() {
    return "<new.xml> --topic <slug>";
  }

  @Override
  public String description() {
    return "back up the portfolio file and replace it with a checked copy (PP must be closed)";
  }

  @Override
  public String details() {
    return """
        The only command that writes the portfolio file (-f or PP_FILE) itself. Refuses while Portfolio
        Performance is running, checks that <new.xml> loads, copies the portfolio file to
        <name>.<yyyy-mm-dd>.pre-<slug>.xml next to it (-2, -3... when that exists), replaces it with <new.xml> in
        one step and prints the brief diff.

        Arguments:
          <new.xml>              the copy to install, e.g. the -o output of pp apply

        Options:
          --topic <slug>         what the change is about, for the backup name (lower case, digits and -)
        """.stripTrailing();
  }

  @Override
  public List<String> examples() {
    return List.of("pp promote new.xml --topic broker-2025-10");
  }

  @Override
  public Set<String> options() {
    return Set.of("topic");
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(1);
    final var source = Path.of(args.positional(0, "new.xml"));
    final var real = Common.file(args, context);
    final var topic = args.option("topic").orElseThrow(() -> CliException.usage("--topic <slug> is required"));
    if (!topic.matches("[a-z0-9][a-z0-9-]*")) {
      throw CliException.usage("--topic must be a slug like pee-reconcile");
    }
    if (!Files.isRegularFile(real)) {
      throw CliException.abort("file not found: " + real);
    }
    if (PortfolioFiles.sameFile(source, real)) {
      throw CliException.abort("<new.xml> is the portfolio file itself");
    }
    app.findRunning().ifPresent(p -> {
      throw CliException.abort("Portfolio Performance is running (pid " + p.pid() + "); close it first");
    });

    PortfolioFiles.load(source); // must load with PP's ClientFactory
    final var backup = backupPath(real, topic, context.today());
    // Copy next to the real file first, then move it over in one step: the real file is never half-written.
    final var tmp = real.toAbsolutePath().getParent().resolve("." + real.getFileName() + ".pp-promote.xml");
    try {
      Files.copy(real, backup, StandardCopyOption.COPY_ATTRIBUTES);
      Files.copy(source, tmp, StandardCopyOption.REPLACE_EXISTING);
      PortfolioFiles.replace(tmp, real);
    } catch (final IOException e) {
      throw CliException.abort("promote failed, " + real.getFileName() + " is unchanged: " + e.getMessage());
    } finally {
      try {
        Files.deleteIfExists(tmp);
      } catch (final IOException ignored) {
        // best effort: a stale temp file is harmless and overwritten next time
      }
    }
    ClientDiff.compare(PortfolioFiles.load(backup), PortfolioFiles.load(real)).print(context.out(), true);
    context.out().println("backup: " + backup);
    context.out().println("promoted " + source + " -> " + real);
    return ExitCode.OK;
  }

  /** {@code <dir>/<base>.<yyyy-mm-dd>.pre-<topic>.xml}, with {@code -2}, {@code -3}… when it already exists. */
  static Path backupPath(final Path real, final String topic, final LocalDate date) {
    final var base = real.getFileName().toString().replaceFirst("\\.xml$", "");
    final var dir = real.toAbsolutePath().getParent();
    final var stem = base + "." + date + ".pre-" + topic;
    final var first = dir.resolve(stem + ".xml");
    if (!Files.exists(first)) {
      return first;
    }
    return Stream.iterate(2, i -> i + 1)
        .map(i -> dir.resolve(stem + "-" + i + ".xml"))
        .filter(candidate -> !Files.exists(candidate))
        .findFirst()
        .orElseThrow();
  }
}
