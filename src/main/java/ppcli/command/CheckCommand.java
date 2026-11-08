// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import ppcli.analysis.ConsistencyCheck;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.feed.QuoteFeedProbe;
import ppcli.output.Json;

/** {@code pp check}: consistency checks of the selected accounts; exit code 3 when problems are found. */
public final class CheckCommand implements Command {
  private static final int DEFAULT_STALE_DAYS = 10;
  private static final BigDecimal DEFAULT_MAX_JUMP = BigDecimal.valueOf(5);
  private static final int DEFAULT_MAX_GAP_DAYS = 30;

  /**
   * JSON output.
   *
   * @param date date of the check
   * @param findings problems found
   */
  public record Report(LocalDate date, List<ConsistencyCheck.Finding> findings) {}

  @Override
  public String name() {
    return "check";
  }

  @Override
  public Section section() {
    return Section.VERIFY;
  }

  @Override
  public String synopsis() {
    return "[options]";
  }

  @Override
  public String description() {
    return "consistency checks: negative balances and holdings, stale or implausible quotes, cross-entries...";
  }

  @Override
  public String details() {
    return """
        Reports negative deposit account balances and holdings, held securities with stale, manual or missing
        quotes, quotes dated before 1900 or after the date (quote-date), jumps and gaps in the historical quotes,
        securities without ISIN, and broken cross-entries. Exit code 3 when something is found.

        The quote checks cover every security traded in a selected securities account; quotes dated before 1900
        or after the date are reported and left out of the jump and gap checks. A jump close to a usual split
        ratio (2:1 .. 1000:1 or reverse, within 5%) that the next quote confirms comes with the Split row that
        would book it (check the split with the issuer before applying it).

        Options:
        """ + Common.SELECTION_HELP + """
          --date <date>          check as of this date (default today)
          --stale-days <n>       a held security's latest quote may be at most n days old (default 10)
          --max-jump <factor>    flag consecutive quotes differing by more than this factor, up or down, unless a
                                 stock split lies between them (default 5)
          --max-gap-days <n>     flag consecutive quotes more than n days apart while the security is held
                                 (default 30)
          --negative-tolerance <amount>  report a deposit account only when its balance fell below -amount
                                 (default 0: any negative balance; e.g. 2 hides rounding blips of a few cents)
          --feeds                also fetch quotes of held securities with PP's quote feeds and report failing ones
          --format table|json    output format (default table)
        """.stripTrailing();
  }

  @Override
  public List<String> examples() {
    return List.of("pp check", "pp check --filter \"Retirement\" --feeds", "pp check --negative-tolerance 2");
  }

  @Override
  public Set<String> flags() {
    return Set.of("feeds");
  }

  @Override
  public Set<String> options() {
    return Common.with(Common.SELECTION, "date", "stale-days", "max-jump", "max-gap-days", "negative-tolerance",
        Common.FORMAT);
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(0);
    final var format = Common.format(args, Common.Format.JSON);
    final var client = Common.load(args, context);
    final var select = Common.select(args, client).names();
    final var date = args.dateOption("date").orElse(context.today());
    final var limits = new ConsistencyCheck.Limits(
        args.option("stale-days").map(v -> parseDays("stale-days", v)).orElse(DEFAULT_STALE_DAYS),
        args.option("max-jump").map(CheckCommand::parseJump).orElse(DEFAULT_MAX_JUMP),
        args.option("max-gap-days").map(v -> parseDays("max-gap-days", v)).orElse(DEFAULT_MAX_GAP_DAYS),
        args.option("negative-tolerance").map(CheckCommand::parseAmount).orElse(0L));
    final var json = format == Common.Format.JSON;

    final var result = ConsistencyCheck.run(client, select, date, limits);
    final var findings = new ArrayList<>(result.findings());
    if (args.flag("feeds") && !result.heldWithFeed().isEmpty()) {
      if (!json) {
        context.out().println("-- testing " + result.heldWithFeed().size() + " quote feeds");
      }
      new QuoteFeedProbe(QuotesCommand.FEED_PAUSE).probeAll(result.heldWithFeed(), r -> {
        if (!json) {
          QuotesCommand.printFeedLine(r, context.out());
        }
        if (!r.ok()) {
          findings.add(new ConsistencyCheck.Finding(ConsistencyCheck.Kind.FEED_FAILING, r.security(),
              r.feed() + " " + r.ticker() + " " + r.errors()));
        }
      });
    }

    if (json) {
      Json.print(context.out(), new Report(date, findings));
    } else {
      ConsistencyCheck.print(findings, date, context.out());
    }
    return findings.isEmpty() ? ExitCode.OK : ExitCode.FINDINGS;
  }

  private static int parseDays(final String option, final String text) {
    try {
      return Integer.parseInt(text.strip());
    } catch (final NumberFormatException e) {
      throw CliException.usage("--" + option + " must be a number");
    }
  }

  private static long parseAmount(final String text) {
    try {
      final var amount = new BigDecimal(text.strip());
      if (amount.signum() < 0) {
        throw CliException.usage("--negative-tolerance must not be negative");
      }
      return amount.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact();
    } catch (final NumberFormatException | ArithmeticException e) {
      throw CliException.usage("--negative-tolerance must be an amount");
    }
  }

  private static BigDecimal parseJump(final String text) {
    try {
      final var factor = new BigDecimal(text.strip());
      if (factor.compareTo(BigDecimal.ONE) <= 0) {
        throw CliException.usage("--max-jump must be greater than 1");
      }
      return factor;
    } catch (final NumberFormatException e) {
      throw CliException.usage("--max-jump must be a number");
    }
  }
}
