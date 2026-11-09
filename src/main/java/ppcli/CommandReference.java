// SPDX-License-Identifier: Apache-2.0
package ppcli;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import ppcli.command.Command;
import ppcli.command.Common;

/**
 * The command reference {@code docs/commands.md}, generated from the same text as {@code pp <command> --help}
 * ({@link Command#synopsis}, {@link Command#description}, {@link Command#details}, {@link Command#examples}), so the
 * terminal help and the published reference never disagree. {@code ./gradlew generateDocs} rewrites the file; a test
 * fails while the committed file differs from {@link #markdown}.
 *
 * <p>The details of a command are prose paragraphs, then {@code Arguments:} and {@code Options:} blocks of
 * {@code "  <term>  <text>"} entries whose text continues on lines indented further. Paragraphs become Markdown
 * paragraphs and blocks become tables; options, placeholders and {@code pp <command>} references become code.
 */
public final class CommandReference {
  /** Where the reference is published. */
  public static final String PATH = "docs/commands.md";

  private static final Pattern BLOCK = Pattern.compile("([A-Z][a-z]+):");
  private static final Pattern ENTRY = Pattern.compile(" {2}(\\S.*?)(?: {2,}(\\S.*))?");

  private CommandReference() {}

  /** Writes the reference of all commands to the file given as the only argument. */
  public static void main(final String[] args) throws IOException {
    if (args.length != 1) {
      throw new IllegalArgumentException("usage: CommandReference <out.md>");
    }
    Files.writeString(Path.of(args[0]), markdown(Command.all()), StandardCharsets.UTF_8);
  }

  /** The reference of {@code commands}, in their order, grouped by section. */
  public static String markdown(final List<Command> commands) {
    final var names = commands.stream().map(Command::name).toList();
    final var md = new StringBuilder();
    md.append("""
        <!-- Generated from the help of each command by ./gradlew generateDocs: do not edit by hand. -->

        # Command reference

        Every `pp` command with its arguments, options and examples, as `pp <command> --help` prints them. For the \
        words `pp` uses, how accounts and securities are selected, dates, output formats and exit codes, read the \
        [guide](guide.md) first. The changes CSV read by `pp apply` has its own reference: \
        [changes-csv.md](changes-csv.md).

        """);
    for (final var section : Command.Section.values()) {
      final var listed = commands.stream().filter(c -> c.section() == section).toList();
      if (listed.isEmpty()) {
        continue;
      }
      md.append("- ").append(section.title()).append(": ")
          .append(listed.stream().map(c -> "[" + c.name() + "](#pp-" + c.name() + ")").collect(Collectors.joining(", ")))
          .append('\n');
    }
    md.append("""

        ## Global options

        | Option | Meaning |
        |---|---|
        | `-f, --file <file.xml>` | the portfolio file (default: the `PP_FILE` environment variable); may come before \
        the command |
        | `-h, --help` | the help of `pp` or of a command, wherever it appears on the command line |
        | `-V, --version` | the versions of `pp` and of Portfolio Performance |
        """);
    for (final var section : Command.Section.values()) {
      final var listed = commands.stream().filter(c -> c.section() == section).toList();
      if (listed.isEmpty()) {
        continue;
      }
      md.append("\n## ").append(section.title()).append('\n');
      listed.forEach(c -> command(md, c, names));
    }
    return md.toString();
  }

  private static void command(final StringBuilder md, final Command command, final List<String> names) {
    md.append("\n### pp ").append(command.name()).append("\n\n");
    md.append(sentence(inline(command.description(), names))).append("\n\n");
    md.append("```\npp ").append(command.name()).append(' ').append(command.synopsis()).append("\n```\n");
    final var paragraph = new ArrayList<String>();
    String block = null;
    final var entries = new ArrayList<String[]>();
    for (final var line : command.details().lines().toList()) {
      final var heading = BLOCK.matcher(line);
      if (line.isBlank()) {
        flush(md, paragraph, names);
      } else if (heading.matches()) {
        flush(md, paragraph, names);
        table(md, block, entries, command, names);
        block = heading.group(1);
      } else if (block != null && line.startsWith("    ")) {
        entries.getLast()[1] += " " + line.strip();
      } else if (block != null) {
        final var entry = ENTRY.matcher(line);
        if (!entry.matches()) {
          throw new IllegalStateException("pp " + command.name() + ": cannot read help line '" + line + "'");
        }
        entries.add(new String[] {entry.group(1), entry.group(2) == null ? "" : entry.group(2)});
      } else {
        paragraph.add(line.strip());
      }
    }
    flush(md, paragraph, names);
    if (block == null && command.usesFile()) {
      block = "Options";
    }
    table(md, block, entries, command, names);
    if (!command.examples().isEmpty()) {
      md.append("\nExamples:\n\n```sh\n");
      command.examples().forEach(e -> md.append(e).append('\n'));
      md.append("```\n");
    }
  }

  private static void flush(final StringBuilder md, final List<String> paragraph, final List<String> names) {
    if (!paragraph.isEmpty()) {
      md.append('\n').append(inline(String.join(" ", paragraph), names)).append('\n');
      paragraph.clear();
    }
  }

  /** Prints the entries of a block as a table; the Options table also gets {@code -f} when the command reads it. */
  private static void table(final StringBuilder md, final String block, final List<String[]> entries,
      final Command command, final List<String> names) {
    if (block == null) {
      return;
    }
    if (block.equals("Options") && command.usesFile()) {
      entries.add(new String[] {"-f, --file <file.xml>", "the portfolio file (default: $" + Common.FILE_ENV + ")"});
    }
    md.append('\n').append(block).append(":\n\n");
    md.append("| ").append(block.equals("Arguments") ? "Argument" : "Option").append(" | Meaning |\n|---|---|\n");
    for (final var entry : entries) {
      md.append("| `").append(entry[0].replace("|", "\\|")).append("` | ")
          .append(inline(entry[1], names).replace("|", "\\|")).append(" |\n");
    }
    entries.clear();
  }

  /**
   * Plain help text as Markdown: {@code pp <command>} (with a following option), options, placeholders such as
   * {@code <file.csv>} and the words around them become code; elsewhere {@code <} and {@code *} are escaped.
   */
  static String inline(final String text, final List<String> names) {
    final var code = Pattern.compile("\\bpp (?:" + String.join("|", names) + ")\\b(?: --[a-z][a-z-]*)?"
        + "|[^\\s(]*<[^>\\s]+>[^\\s,;)]*"
        + "|(?<![\\w-])--?[a-zA-Z][a-zA-Z-]*"
        + "|\\$" + Common.FILE_ENV);
    final var out = new StringBuilder();
    final var matcher = code.matcher(text);
    var last = 0;
    while (matcher.find()) {
      var end = matcher.end();
      while (end > matcher.start() + 1 && ".:".indexOf(text.charAt(end - 1)) >= 0) {
        end--;
      }
      out.append(escape(text.substring(last, matcher.start())));
      out.append('`').append(text, matcher.start(), end).append('`');
      last = end;
    }
    return out.append(escape(text.substring(last))).toString();
  }

  private static String escape(final String text) {
    return text.replace("<", "&lt;").replace("*", "\\*")
        .replace("docs/changes-csv.md", "[docs/changes-csv.md](changes-csv.md)");
  }

  private static String sentence(final String text) {
    return text.isEmpty() ? text : text.substring(0, 1).toUpperCase(Locale.ROOT) + text.substring(1) + ".";
  }
}
