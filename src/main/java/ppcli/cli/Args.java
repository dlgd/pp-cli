// SPDX-License-Identifier: Apache-2.0
package ppcli.cli;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Parsed command-line arguments of one command: positionals, boolean flags ({@code --x}) and valued options
 * ({@code --x value} or {@code --x=value}). The short forms {@code -f}, {@code -o}, {@code -n} and {@code -y} stand for
 * {@code --file}, {@code --output}, {@code --dry-run} and {@code --yes} where the command has them; {@code --} ends the
 * options, and other arguments starting with a single {@code -} (such as {@code -1}) are positionals. Unknown options
 * are usage errors, with a suggestion when the name is close to a known one or was renamed.
 */
public final class Args {
  /** Short options and the long option each one stands for. */
  public static final Map<String, String> SHORT = Map.of("f", "file", "o", "output", "n", "dry-run", "y", "yes");

  /** Options of earlier versions: old name to its replacements, as (new option name, how to write it) pairs. */
  private static final Map<String, List<List<String>>> RENAMED = Map.ofEntries(
      Map.entry("by", List.of(List.of("per", "--per"))),
      Map.entry("every", List.of(List.of("per", "--per"))),
      Map.entry("json", List.of(List.of("format", "--format json"))),
      Map.entry("csv", List.of(List.of("format", "--format csv"))),
      Map.entry("as-changes", List.of(List.of("format", "--format changes"))),
      Map.entry("changes", List.of(List.of("format", "--format changes"))),
      Map.entry("as-of", List.of(List.of("date", "--date"))),
      Map.entry("min-negative", List.of(List.of("negative-tolerance", "--negative-tolerance"))),
      Map.entry("security", List.of(List.of("securities", "--securities"))),
      Map.entry("securities", List.of(List.of("per-security", "--per-security"))),
      Map.entry("unassigned", List.of(List.of("without-classification", "--without-classification"))),
      Map.entry("taxonomy", List.of(List.of("", "the taxonomy argument: pp taxonomy <name>"))));

  private final List<String> positionals;
  private final Set<String> flags;
  private final Map<String, String> options;

  private Args(final List<String> positionals, final Set<String> flags, final Map<String, String> options) {
    this.positionals = List.copyOf(positionals);
    this.flags = Set.copyOf(flags);
    this.options = Map.copyOf(options);
  }

  /**
   * Parses {@code argv}.
   *
   * @param argv the arguments after the command name
   * @param allowedFlags names (without {@code --}) of boolean flags
   * @param allowedOptions names (without {@code --}) of options taking a value
   * @throws CliException (usage) on an unknown option or a missing option value
   */
  public static Args parse(final List<String> argv, final Set<String> allowedFlags, final Set<String> allowedOptions) {
    final var positionals = new ArrayList<String>();
    final var flags = new HashSet<String>();
    final var options = new HashMap<String, String>();
    var optionsEnded = false;
    for (var i = 0; i < argv.size(); i++) {
      final var arg = argv.get(i);
      if (optionsEnded || !arg.startsWith("--") && !arg.matches("-[A-Za-z]")) {
        positionals.add(arg);
        continue;
      }
      if (arg.equals("--")) {
        optionsEnded = true;
        continue;
      }
      final String name;
      final String value;
      if (arg.startsWith("--")) {
        final var body = arg.substring(2);
        final var eq = body.indexOf('=');
        name = eq < 0 ? body : body.substring(0, eq);
        value = eq < 0 ? null : body.substring(eq + 1);
      } else {
        final var longName = SHORT.get(arg.substring(1));
        if (longName == null || !allowedFlags.contains(longName) && !allowedOptions.contains(longName)) {
          throw CliException.usage("unknown option " + arg);
        }
        name = longName;
        value = null;
      }
      if (value == null && allowedFlags.contains(name)) {
        flags.add(name);
      } else if (allowedOptions.contains(name)) {
        if (options.containsKey(name)) {
          throw CliException.usage("option --" + name + " given twice");
        }
        if (value != null) {
          options.put(name, value);
        } else if (i + 1 < argv.size()) {
          options.put(name, argv.get(++i));
        } else {
          throw CliException.usage("option --" + name + " needs a value");
        }
      } else if (allowedFlags.contains(name)) {
        throw CliException.usage("option --" + name + " takes no value");
      } else {
        throw CliException.usage(unknown(name, allowedFlags, allowedOptions));
      }
    }
    return new Args(positionals, flags, options);
  }

  /** The message for an unknown option: its replacement when it was renamed, else a close known option. */
  private static String unknown(final String name, final Set<String> allowedFlags, final Set<String> allowedOptions) {
    final var known = new HashSet<String>(allowedFlags);
    known.addAll(allowedOptions);
    final var message = "unknown option --" + name;
    final var renamed = RENAMED.getOrDefault(name, List.of()).stream()
        .filter(r -> r.getFirst().isEmpty() || known.contains(r.getFirst()))
        .findFirst();
    if (renamed.isPresent()) {
      return message + " (replaced by " + renamed.get().get(1) + ")";
    }
    return Suggest.closest(name, known).map(c -> message + " (did you mean --" + c + "?)").orElse(message);
  }

  /** Parses a {@code yyyy-mm-dd} date. */
  public static LocalDate parseDate(final String text) {
    try {
      return LocalDate.parse(text.strip());
    } catch (final DateTimeParseException e) {
      throw CliException.usage("bad date '" + text + "' (expected yyyy-mm-dd)");
    }
  }

  /** Whether the boolean flag was given. */
  public boolean flag(final String name) {
    return flags.contains(name);
  }

  /** The value of an option, if given. */
  public Optional<String> option(final String name) {
    return Optional.ofNullable(options.get(name));
  }

  /** The date value of an option, if given. */
  public Optional<LocalDate> dateOption(final String name) {
    return option(name).map(Args::parseDate);
  }

  /** The required positional argument at {@code index}; {@code name} is used in the error message. */
  public String positional(final int index, final String name) {
    if (index >= positionals.size()) {
      throw CliException.usage("missing argument <" + name + ">");
    }
    return positionals.get(index);
  }

  /** The optional positional argument at {@code index}. */
  public Optional<String> optionalPositional(final int index) {
    return index < positionals.size() ? Optional.of(positionals.get(index)) : Optional.empty();
  }

  /** All positionals from {@code index} on (possibly empty). */
  public List<String> positionalsFrom(final int index) {
    return index >= positionals.size() ? List.of() : positionals.subList(index, positionals.size());
  }

  /** Fails with a usage error when more than {@code max} positionals were given. */
  public Args requireAtMost(final int max) {
    if (positionals.size() > max) {
      final var extra = positionals.get(max);
      throw CliException.usage("unexpected argument '" + extra + "'"
          + (extra.endsWith(".xml") ? " (give the portfolio file with -f, or set PP_FILE)" : ""));
    }
    return this;
  }
}
