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
 * ({@code --x value} or {@code --x=value}). Unknown options are usage errors.
 */
public final class Args {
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
    for (var i = 0; i < argv.size(); i++) {
      final var arg = argv.get(i);
      if (!arg.startsWith("--") || arg.equals("--")) {
        positionals.add(arg);
        continue;
      }
      final var body = arg.substring(2);
      final var eq = body.indexOf('=');
      final var name = eq < 0 ? body : body.substring(0, eq);
      if (eq < 0 && allowedFlags.contains(name)) {
        flags.add(name);
      } else if (allowedOptions.contains(name)) {
        if (eq >= 0) {
          options.put(name, body.substring(eq + 1));
        } else if (i + 1 < argv.size()) {
          options.put(name, argv.get(++i));
        } else {
          throw CliException.usage("option --" + name + " needs a value");
        }
      } else {
        throw CliException.usage("unknown option --" + name);
      }
    }
    return new Args(positionals, flags, options);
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
      throw CliException.usage("unexpected argument '" + positionals.get(max) + "'");
    }
    return this;
  }
}
