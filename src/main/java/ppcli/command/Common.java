// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import name.abuchen.portfolio.model.Client;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.RunContext;
import ppcli.portfolio.PortfolioFiles;
import ppcli.portfolio.Selection;

/** Options shared by several commands: the portfolio file, the account selection, the output format. */
public final class Common {
  /** Environment variable naming the default portfolio file. */
  public static final String FILE_ENV = "PP_FILE";

  /** {@code -f, --file <file.xml>}: the portfolio file. */
  public static final String FILE = "file";
  /** {@code -o, --output <file.xml>}: the file a command writes. */
  public static final String OUTPUT = "output";
  /** {@code --format <format>}: the output format. */
  public static final String FORMAT = "format";
  /** {@code --per <period>}: split by calendar period. */
  public static final String PER = "per";
  /** The account selection options. */
  public static final Set<String> SELECTION = Set.of("accounts", "filter");

  /** Help lines of the account selection options, to append to a command's option list. */
  public static final String SELECTION_HELP = """
        --accounts <text,...>  only the deposit and securities accounts whose name contains one of the texts
                               (case-insensitive)
        --filter <name>        only the accounts of this PP filter (exact name, see pp filters)
      """;

  private Common() {}

  /** The output formats. */
  public enum Format {
    /** Aligned text for people (the default). */
    TABLE,
    /** JSON with exact numbers. */
    JSON,
    /** CSV with exact numbers. */
    CSV,
    /** Rows of a changes CSV for {@code pp apply}. */
    CHANGES;

    /** The name typed after {@code --format}. */
    public String label() {
      return name().toLowerCase(Locale.ROOT);
    }
  }

  /** {@code names} plus the given option names. */
  public static Set<String> with(final Set<String> names, final String... more) {
    final var all = new HashSet<String>(names);
    all.addAll(Arrays.asList(more));
    return Set.copyOf(all);
  }

  /**
   * The portfolio file: {@code --file}, else {@value #FILE_ENV}.
   *
   * @throws CliException (usage) when neither is given
   */
  public static Path file(final Args args, final RunContext context) {
    final var hint = args.positionalsFrom(0).stream().anyMatch(p -> p.endsWith(".xml"))
        ? " (the portfolio file is no longer an argument)" : "";
    return args.option(FILE).or(() -> context.env(FILE_ENV)).map(Path::of)
        .orElseThrow(() -> CliException.usage("no portfolio file: give -f <file.xml> or set " + FILE_ENV + hint));
  }

  /** Loads the portfolio file (see {@link #file}). */
  public static Client load(final Args args, final RunContext context) {
    return PortfolioFiles.load(file(args, context));
  }

  /**
   * The accounts selected by {@code --accounts} or {@code --filter} (all without them).
   *
   * @throws CliException when both are given, the filter does not exist or nothing matches
   */
  public static Selection select(final Args args, final Client client) {
    return Selection.of(client, args.option("accounts").orElse(null), args.option("filter").orElse(null))
        .requireAny(client);
  }

  /**
   * The {@code --format} value, {@link Format#TABLE} by default.
   *
   * @throws CliException (usage) for a format the command does not offer
   */
  public static Format format(final Args args, final Format... allowed) {
    final var offered = List.of(allowed);
    final var text = args.option(FORMAT).orElse("table").strip().toLowerCase(Locale.ROOT);
    final var all = Stream.concat(Stream.of(Format.TABLE), offered.stream()).distinct().toList();
    return all.stream().filter(f -> f.label().equals(text)).findFirst()
        .orElseThrow(() -> CliException.usage("bad --format '" + text + "' (expected "
            + all.stream().map(Format::label).collect(Collectors.joining(", ")) + ")"));
  }

  /**
   * The {@code -o} file of a command writing a copy of the portfolio file.
   *
   * @throws CliException when it is missing, does not end in .xml or is the input file itself
   */
  public static Path output(final Args args, final Path in) {
    final var out = Path.of(args.option(OUTPUT)
        .orElseThrow(() -> CliException.usage("missing -o <out.xml> (the copy to write)")));
    if (!out.getFileName().toString().endsWith(".xml")) {
      throw CliException.usage("-o <out.xml> must end in .xml");
    }
    if (PortfolioFiles.sameFile(in, out)) {
      throw CliException.abort("-o <out.xml> must differ from the portfolio file (-f)");
    }
    return out;
  }
}
