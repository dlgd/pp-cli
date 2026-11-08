// SPDX-License-Identifier: Apache-2.0
package ppcli;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import name.abuchen.portfolio.model.Client;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.cli.Suggest;
import ppcli.command.Common;
import ppcli.command.Command;

/** Dispatches {@code pp <command> ...} to a {@link Command}, prints help and maps failures to exit codes. */
public final class Cli {
  /** Where the full usage guide is published. */
  public static final String USAGE_GUIDE = "https://github.com/dlgd/pp-cli/blob/main/docs/usage.md";

  /** Commands of earlier versions and what replaced them. */
  static final Map<String, String> RENAMED = Map.ofEntries(
      Map.entry("report", "statement"), Map.entry("alloc", "taxonomy"), Map.entry("txns", "transactions"),
      Map.entry("groups", "filters"), Map.entry("fees", "ter"), Map.entry("perf", "performance"),
      Map.entry("flows", "net-deposits"), Map.entry("income", "payments"), Map.entry("prices", "quotes"),
      Map.entry("lookup", "search"), Map.entry("solve", "rebalance"), Map.entry("cmp", "diff"),
      Map.entry("install", "promote"), Map.entry("feed-test", "quotes --test-feeds"));

  private static final Set<String> HELP = Set.of("-h", "--help");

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
  public ExitCode run(final List<String> commandLine) {
    final var argv = fileFirst(commandLine);
    if (argv.isEmpty()) {
      printOverview();
      return ExitCode.USAGE;
    }
    final var name = argv.getFirst();
    final var rest = argv.subList(1, argv.size());
    try {
      return switch (name) {
        case "--version", "-V", "version" -> {
          context.out().println(version());
          yield ExitCode.OK;
        }
        case "help", "--help", "-h" -> {
          if (rest.isEmpty()) {
            printOverview();
          } else {
            printHelp(command(rest.getFirst()));
          }
          yield ExitCode.OK;
        }
        default -> {
          final var command = command(name);
          final var end = rest.indexOf("--");
          if ((end < 0 ? rest : rest.subList(0, end)).stream().anyMatch(HELP::contains)) {
            printHelp(command);
            yield ExitCode.OK;
          }
          final var options = command.usesFile() ? Common.with(command.options(), Common.FILE) : command.options();
          yield command.run(Args.parse(rest, command.flags(), options), context);
        }
      };
    } catch (final CliException e) {
      context.out().flush();
      final var usage = e.exitCode() == ExitCode.USAGE;
      context.err().println((usage ? "usage error: " : "ABORT: ") + e.getMessage());
      if (usage && commands.containsKey(name)) {
        context.err().println("see: pp " + name + " --help");
      }
      return e.exitCode();
    }
  }

  /**
   * The command line with a leading {@code -f <file>}, {@code --file <file>} or {@code --file=<file>} moved after the
   * command name, so the portfolio file may come first like other global options.
   */
  private static List<String> fileFirst(final List<String> argv) {
    if (argv.isEmpty()) {
      return argv;
    }
    final var first = argv.getFirst();
    final var width = first.startsWith("--file=") ? 1 : first.equals("-f") || first.equals("--file") ? 2 : 0;
    if (width == 0 || argv.size() <= width) {
      return argv;
    }
    final var moved = new ArrayList<String>();
    moved.add(argv.get(width));
    moved.addAll(argv.subList(0, width));
    moved.addAll(argv.subList(width + 1, argv.size()));
    return moved;
  }

  /** The command named {@code name}, or a usage error naming its replacement or a close command. */
  private Command command(final String name) {
    final var command = commands.get(name);
    if (command != null) {
      return command;
    }
    if (RENAMED.containsKey(name)) {
      throw CliException.usage("'pp " + name + "' was renamed to 'pp " + RENAMED.get(name) + "' (see pp help)");
    }
    final var hint = Suggest.closest(name, commands.keySet()).map(c -> "; did you mean '" + c + "'?").orElse("");
    throw CliException.usage("unknown command '" + name + "'" + hint + " (see pp help)");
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

  private void printHelp(final Command command) {
    final var out = context.out();
    out.println("Usage: pp " + command.name() + " " + command.synopsis());
    out.println();
    out.println(command.description());
    if (!command.details().isEmpty()) {
      out.println();
      command.details().lines().forEach(out::println);
    }
    if (!command.examples().isEmpty()) {
      out.println();
      out.println("Examples:");
      command.examples().forEach(e -> out.println("  " + e));
    }
    out.println();
    out.println("Global options:");
    if (command.usesFile()) {
      out.println("  -f, --file <file.xml>  the portfolio file (default: $" + Common.FILE_ENV + ")");
    }
    out.println("  -h, --help             show this help");
  }

  private void printOverview() {
    final var out = context.out();
    out.println("pp - inspect, change and verify Portfolio Performance files from the command line");
    out.println();
    out.println("Usage: pp <command> [arguments] [options]");
    out.println("       pp <command> --help    the arguments and options of a command");
    final var width = commands.keySet().stream().mapToInt(String::length).max().orElse(0) + 2;
    for (final var section : Command.Section.values()) {
      final var listed = commands.values().stream().filter(c -> c.section() == section).toList();
      if (listed.isEmpty()) {
        continue;
      }
      out.println();
      out.println(section.title() + ":");
      listed.forEach(c -> out.println("  " + c.name() + " ".repeat(width - c.name().length()) + c.description()));
    }
    out.println("""

        Global options:
          -f, --file <file.xml>  the portfolio file (default: $PP_FILE)
          -h, --help             help of pp or of a command
          -V, --version          versions of pp and of Portfolio Performance

        Selecting accounts (statement, transactions, taxonomy, performance, net-deposits, payments, risk, ter, check):
          --accounts <text,...>  deposit and securities accounts whose name contains one of the texts
          --filter <name>        the accounts of a PP filter (see pp filters)
          neither                all accounts

        Exit codes: 0 ok, 1 usage error, 2 aborted (nothing written), 3 problems found (check, backfill).
        Portfolio Performance is found in its usual install folder, else set PP_PLUGINS to its plugins folder.""");
    out.println("Guide: " + USAGE_GUIDE);
  }
}
