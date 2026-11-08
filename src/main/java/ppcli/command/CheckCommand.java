// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import ppcli.analysis.HealthCheck;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.feed.FeedProbe;
import ppcli.output.Json;
import ppcli.portfolio.NameFilter;
import ppcli.portfolio.PortfolioFiles;

/** {@code pp check <xml> [filter]}: health check; exit code 3 when problems are found. */
public final class CheckCommand implements Command {
  private static final int DEFAULT_STALE_DAYS = 10;
  private static final BigDecimal DEFAULT_MAX_JUMP = BigDecimal.valueOf(5);
  private static final int DEFAULT_MAX_GAP_DAYS = 30;

  /**
   * JSON output.
   *
   * @param asOf date of the check
   * @param findings problems found
   */
  public record Report(LocalDate asOf, List<HealthCheck.Finding> findings) {}

  @Override
  public String name() {
    return "check";
  }

  @Override
  public String synopsis() {
    return "<xml> [filter] [--as-of d] [--stale-days n] [--max-jump x] [--max-gap-days n] [--min-negative x] [--feeds] [--json]";
  }

  @Override
  public String description() {
    return "health check (negative cash/shares, stale, manual or implausible prices, missing ISIN, cross-entries); "
        + "exit 3 on findings";
  }

  @Override
  public String details() {
    return """
        --as-of d        check as of this date (default today)
        --stale-days n   a held security's last price may be at most n days old (default %d)
        --max-jump x     flag consecutive prices differing by more than a factor x, up or down, unless a stock
                         split event lies between them (default %s)
        --max-gap-days n flag consecutive prices with more than n days in between while the security is held
                         (default %d)
        --min-negative x report a deposit account only when its balance fell below -x (default 0: any negative
                         balance; e.g. 2 hides rounding blips of a few cents)
        --feeds          also fetch quotes of held securities with PP's feeds and report failing ones
        Price history checks cover every security traded in a matching securities account; prices dated before
        1900 or after the as-of date are reported and left out of the jump and gap checks. A jump close to a usual
        split ratio (2:1 .. 1000:1 or reverse, within 5%%) that the next price confirms comes with the Split row
        that would book it (check the split with the issuer before applying it)."""
        .formatted(DEFAULT_STALE_DAYS, DEFAULT_MAX_JUMP, DEFAULT_MAX_GAP_DAYS);
  }

  @Override
  public Set<String> flags() {
    return Set.of("json", "feeds");
  }

  @Override
  public Set<String> options() {
    return Set.of("as-of", "stale-days", "max-jump", "max-gap-days", "min-negative");
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(2);
    final var client = PortfolioFiles.load(Path.of(args.positional(0, "xml")));
    final var filter = NameFilter.parse(args.optionalPositional(1).orElse(null));
    final var asOf = args.dateOption("as-of").orElse(context.today());
    final var limits = new HealthCheck.Limits(
        args.option("stale-days").map(v -> parseDays("stale-days", v)).orElse(DEFAULT_STALE_DAYS),
        args.option("max-jump").map(CheckCommand::parseJump).orElse(DEFAULT_MAX_JUMP),
        args.option("max-gap-days").map(v -> parseDays("max-gap-days", v)).orElse(DEFAULT_MAX_GAP_DAYS),
        args.option("min-negative").map(CheckCommand::parseAmount).orElse(0L));
    final var json = args.flag("json");

    final var result = HealthCheck.run(client, filter, asOf, limits);
    final var findings = new ArrayList<>(result.findings());
    if (args.flag("feeds") && !result.heldWithFeed().isEmpty()) {
      if (!json) {
        context.out().println("-- testing " + result.heldWithFeed().size() + " feeds");
      }
      new FeedProbe(FeedTestCommand.PAUSE).probeAll(result.heldWithFeed(), r -> {
        if (!json) {
          FeedTestCommand.printLine(r, context.out());
        }
        if (!r.ok()) {
          findings.add(new HealthCheck.Finding(HealthCheck.Kind.FEED_FAILING, r.security(),
              r.feed() + " " + r.ticker() + " " + r.errors()));
        }
      });
    }

    if (json) {
      Json.print(context.out(), new Report(asOf, findings));
    } else {
      HealthCheck.print(findings, asOf, context.out());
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
        throw CliException.usage("--min-negative must not be negative");
      }
      return amount.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact();
    } catch (final NumberFormatException | ArithmeticException e) {
      throw CliException.usage("--min-negative must be an amount");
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
