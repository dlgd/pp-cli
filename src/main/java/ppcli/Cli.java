// SPDX-License-Identifier: Apache-2.0
package ppcli;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import name.abuchen.portfolio.model.Client;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.command.Command;

/** Dispatches {@code pp <command> ...} to a {@link Command} and maps failures to exit codes. */
public final class Cli {
  private final RunContext context;
  private final Map<String, Command> commands = new LinkedHashMap<>();

  /** A CLI with all production commands. */
  public Cli(final RunContext context) {
    this(context, Command.all());
  }

  /** A CLI with the given commands (tests may replace some). */
  public Cli(final RunContext context, final List<Command> commands) {
    this.context = context;
    commands.forEach(c -> this.commands.put(c.name(), c));
  }

  /** Runs one command line and returns its exit code. */
  public ExitCode run(final List<String> argv) {
    if (argv.isEmpty()) {
      printHelp();
      return ExitCode.USAGE;
    }
    final var name = argv.getFirst();
    final var rest = argv.subList(1, argv.size());
    try {
      return switch (name) {
        case "--version", "version" -> {
          context.out().println(version());
          yield ExitCode.OK;
        }
        case "help", "--help", "-h" -> {
          help(rest.isEmpty() ? null : rest.getFirst());
          yield ExitCode.OK;
        }
        default -> {
          final var command = Optional.ofNullable(commands.get(name))
              .orElseThrow(() -> CliException.usage("unknown command '" + name + "' (see pp help)"));
          yield command.run(Args.parse(rest, command.flags(), command.options()), context);
        }
      };
    } catch (final CliException e) {
      context.out().flush();
      final var usage = e.exitCode() == ExitCode.USAGE;
      context.err().println((usage ? "usage error: " : "ABORT: ") + e.getMessage());
      if (usage && commands.containsKey(name)) {
        context.err().println("see: pp help " + name);
      }
      return e.exitCode();
    }
  }

  /** {@code pp-cli <version> (PP core <jar>)}. */
  static String version() {
    final var own = Optional.ofNullable(Cli.class.getPackage().getImplementationVersion()).orElse("dev");
    final var core = Optional.ofNullable(Client.class.getProtectionDomain().getCodeSource())
        .map(source -> Path.of(toUri(source.getLocation())).getFileName().toString().replaceFirst("\\.jar$", ""))
        .orElse("?");
    return "pp-cli " + own + " (PP core " + core + ")";
  }

  private static URI toUri(final URL url) {
    try {
      return url.toURI();
    } catch (final URISyntaxException e) {
      throw new IllegalStateException(e);
    }
  }

  private void help(final String commandName) {
    final var out = context.out();
    if (commandName != null) {
      final var command = Optional.ofNullable(commands.get(commandName))
          .orElseThrow(() -> CliException.usage("unknown command '" + commandName + "'"));
      out.println("pp " + command.name() + " " + command.synopsis());
      out.println("  " + command.description());
      if (!command.details().isEmpty()) {
        command.details().lines().forEach(l -> out.println("  " + l));
      }
      return;
    }
    printHelp();
  }

  private void printHelp() {
    final var out = context.out();
    out.println("pp — inspect, change and verify Portfolio Performance XML files headlessly");
    out.println();
    commands.values().forEach(c -> {
      out.println("  pp " + c.name() + " " + c.synopsis());
      out.println("      " + c.description());
    });
    out.println("""

        <filter>: comma-separated, case-insensitive substrings of account / portfolio / security names.
        Exit codes: 0 ok, 1 usage error, 2 aborted (nothing written), 3 check found problems.
        PP jars: $PP_PLUGINS, else found in the usual install folders. pp help <command> for details.""");
  }
}
