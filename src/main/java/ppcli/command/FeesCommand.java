// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.TransactionOwner;
import ppcli.analysis.FeeReport;
import ppcli.cli.Args;
import ppcli.cli.CliException;
import ppcli.cli.ExitCode;
import ppcli.cli.RunContext;
import ppcli.output.Json;
import ppcli.output.NumberStyle;
import ppcli.portfolio.AccountAttributes;
import ppcli.portfolio.NameFilter;
import ppcli.portfolio.PortfolioFiles;
import ppcli.portfolio.Resolver;

/** {@code pp fees <xml> [filter]}: value-weighted TER per securities account and overall. */
public final class FeesCommand implements Command {

  @Override
  public String name() {
    return "fees";
  }

  @Override
  public String synopsis() {
    return "<xml> [filter] [--date d] [--contract-fees \"name=0.6%;name=0.5%\"] [--json|--as-changes]";
  }

  @Override
  public String description() {
    return "value-weighted TER of held securities per securities account and overall, and lines without a TER";
  }

  @Override
  public String details() {
    return """
        Values the securities held in the matching securities accounts (all with an empty filter) at the end of the
        date (default today) and weights each security's TER attribute (PP's "Total Expense Ratio (TER)") by value.
        The TER is averaged over the lines that have one ("with TER"); cost/year is the sum of value x TER. Lines
        without a TER are listed, largest first, with a warning on stderr. Contract fees (yearly rates on an
        account's value, e.g. an assurance-vie's management fee) are read from the file (SetAccount rows of pp apply
        store them) and add the contract rate, its yearly cost and the total. Deposit accounts (cash, euro funds)
        matching the filter are included only when they have a contract fee: their balance and its cost. In JSON,
        TERs and rates are fractions (0.0029 = 0.29%).
        --contract-fees  yearly contract fees per deposit or securities account, exact names; they replace the
                         rates stored in the file for these accounts (0% drops one)
        --as-changes     the securities without a TER as SetSecurity rows with ter=?% to replace by the KID's TER
                         (pp apply aborts on a placeholder left as is)""";
  }

  @Override
  public Set<String> flags() {
    return Set.of("json", "as-changes");
  }

  @Override
  public Set<String> options() {
    return Set.of("date", "contract-fees");
  }

  @Override
  public ExitCode run(final Args args, final RunContext context) {
    args.requireAtMost(2);
    final var client = PortfolioFiles.load(Path.of(args.positional(0, "xml")));
    final var filterText = args.optionalPositional(1).orElse(null);
    final var filter = NameFilter.parse(filterText);
    if (client.getPortfolios().stream().noneMatch(p -> filter.test(p.getName()))) {
      throw CliException.abort("filter '" + filterText + "' matches no securities account");
    }
    if (args.flag("json") && args.flag("as-changes")) {
      throw CliException.usage("--json and --as-changes are exclusive");
    }
    final var result = FeeReport.compute(client, filter, args.dateOption("date").orElse(context.today()),
        contractFees(client, args.option("contract-fees").orElse("")));
    if (args.flag("as-changes")) {
      FeeReport.printMissingTerChanges(result, context.out());
    } else if (args.flag("json")) {
      Json.print(context.out(), result);
    } else {
      FeeReport.print(result, context.out(), NumberStyle.DEFAULT);
    }
    if (!result.withoutTer().isEmpty()) {
      context.err().println("warning: " + result.withoutTer().size() + " held line(s) without a TER, "
          + result.withoutTerValue() + " " + result.currency()
          + " not in the weighted TER");
    }
    return ExitCode.OK;
  }

  /**
   * The contract fees stored in the file, replaced for the accounts listed in {@code text} = {@code name=0.6%;...}:
   * exact deposit or securities account names, percentages with a % sign.
   */
  private static Map<TransactionOwner<?>, BigDecimal> contractFees(final Client client, final String text) {
    final var fees = new LinkedHashMap<TransactionOwner<?>, BigDecimal>();
    Stream.<TransactionOwner<?>>concat(client.getPortfolios().stream(), client.getAccounts().stream())
        .forEach(o -> AccountAttributes.contractFee(client, o).ifPresent(fee -> fees.put(o, fee)));
    final var given = new HashSet<TransactionOwner<?>>();
    for (final var pair : text.split(";")) {
      if (pair.isBlank()) {
        continue;
      }
      final var eq = pair.lastIndexOf('=');
      final var rate = eq < 0 ? "" : pair.substring(eq + 1).strip();
      if (!rate.endsWith("%")) {
        throw CliException.usage("--contract-fees must be name=0.6%;name=0.5%, got '" + pair.strip() + "'");
      }
      try {
        final var fraction = new BigDecimal(rate.substring(0, rate.length() - 1).strip()).movePointLeft(2);
        final var owner = Resolver.owner(client, pair.substring(0, eq));
        if (fraction.signum() < 0 || !given.add(owner)) {
          throw CliException.usage("--contract-fees: negative or repeated '" + pair.strip() + "'");
        }
        if (fraction.signum() == 0) {
          fees.remove(owner);
        } else {
          fees.put(owner, fraction);
        }
      } catch (final NumberFormatException e) {
        throw CliException.usage("--contract-fees: bad percentage '" + rate + "'");
      }
    }
    return fees;
  }
}
