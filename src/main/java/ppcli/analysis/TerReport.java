// SPDX-License-Identifier: Apache-2.0
package ppcli.analysis;

import java.io.PrintStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Stream;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.TransactionOwner;
import name.abuchen.portfolio.snapshot.AccountSnapshot;
import name.abuchen.portfolio.snapshot.PortfolioSnapshot;
import name.abuchen.portfolio.snapshot.SecurityPosition;
import ppcli.changes.ChangeCsv;
import ppcli.changes.ChangeType;
import ppcli.output.NumberStyle;
import ppcli.output.Numbers;
import ppcli.output.TextTable;
import ppcli.portfolio.Labels;
import ppcli.portfolio.SecurityAttributes;
import ppcli.portfolio.Valuation;

/**
 * Value-weighted TER of the securities held per securities account and overall ({@code pp ter}), plus contract fees
 * (e.g. an assurance-vie's yearly management fee on its unit-linked value or on its euro fund) per securities or
 * deposit account.
 */
public final class TerReport {
  private static final int TER_SCALE = 6;

  private TerReport() {}

  /**
   * One held security in one securities account.
   *
   * @param securitiesAccount securities account name
   * @param security security name
   * @param isin ISIN (may be null)
   * @param value market value
   * @param quoteDate date of the quote used
   * @param ter TER as a fraction (0.0029 = 0.29%), null when the security has none
   */
  public record Line(String securitiesAccount, String security, String isin, BigDecimal value, LocalDate quoteDate,
      BigDecimal ter) {}

  /**
   * Totals over a set of lines.
   *
   * @param value value of all lines (and, in the total, of the deposit accounts with a contract fee)
   * @param withTer value of the lines with a TER
   * @param ter TER weighted by value over the lines with a TER, as a fraction (null when no line has one)
   * @param yearlyCost Σ value × TER over the lines with a TER, rounded to cents
   * @param withoutTer number of lines without a TER
   * @param contractCost Σ value × contract fee over the accounts with one, rounded to cents
   * @param totalCost yearlyCost + contractCost
   */
  public record Summary(BigDecimal value, BigDecimal withTer, BigDecimal ter, BigDecimal yearlyCost, int withoutTer,
      BigDecimal contractCost, BigDecimal totalCost) {}

  /**
   * One securities account.
   *
   * @param name securities account name
   * @param contractFee yearly contract fee on its value as a fraction, null when none was given
   * @param summary totals of its lines
   * @param lines its held securities, largest first
   */
  public record Holdings(String name, BigDecimal contractFee, Summary summary, List<Line> lines) {}

  /**
   * A deposit account with a contract fee (e.g. an assurance-vie's euro fund).
   *
   * @param name deposit account name
   * @param value balance
   * @param contractFee yearly contract fee on its balance as a fraction
   * @param contractCost value × contract fee, rounded to cents
   */
  public record Deposit(String name, BigDecimal value, BigDecimal contractFee, BigDecimal contractCost) {}

  /**
   * The report.
   *
   * @param date valuation date
   * @param currency base currency of all values
   * @param securitiesAccounts securities accounts with at least one held security
   * @param deposits deposit accounts with a contract fee and a balance
   * @param total totals over all of them
   * @param withoutTer lines without a TER, largest first
   */
  public record Result(LocalDate date, String currency, List<Holdings> securitiesAccounts, List<Deposit> deposits,
      Summary total, List<Line> withoutTer) {

    /** Value of the lines without a TER. */
    public BigDecimal withoutTerValue() {
      return withoutTer.stream().map(Line::value).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
  }

  /**
   * The TER report of the securities accounts whose name passes {@code select}, at the end of {@code date}, with the
   * contract fees (fractions) of some of them and of the deposit accounts passing {@code select}.
   */
  public static Result compute(final Client client, final Predicate<String> select, final LocalDate date,
      final Map<TransactionOwner<?>, BigDecimal> contractFees) {
    final var converter = Valuation.converter(client);
    final var byValue = Comparator.comparing(Line::value).reversed().thenComparing(Line::security);
    final var portfolios = client.getPortfolios().stream()
        .filter(p -> select.test(p.getName()))
        .map(p -> {
          final var lines = PortfolioSnapshot.create(p, converter, date).getPositions().stream()
              .filter(position -> position.getShares() != 0)
              .map(position -> line(client, p.getName(), position))
              .sorted(byValue)
              .toList();
          final var fee = contractFees.get(p);
          return new Holdings(p.getName(), fee, summary(lines, fee == null ? BigDecimal.ZERO
              : lines.stream().map(Line::value).reduce(BigDecimal.ZERO, BigDecimal::add).multiply(fee)), lines);
        })
        .filter(h -> !h.lines().isEmpty())
        .toList();
    final var deposits = client.getAccounts().stream()
        .filter(a -> select.test(a.getName()) && contractFees.containsKey(a))
        .map(a -> {
          final var value = Numbers.amount(AccountSnapshot.create(a, converter, date).getFunds().getAmount());
          final var fee = contractFees.get(a);
          return new Deposit(a.getName(), value, fee,
              value.multiply(fee).setScale(Numbers.AMOUNT_SCALE, RoundingMode.HALF_UP));
        })
        .filter(d -> d.value().signum() != 0)
        .toList();
    final var all = portfolios.stream().flatMap(h -> h.lines().stream()).toList();
    final var contractCost = Stream.concat(portfolios.stream().map(h -> h.summary().contractCost()),
        deposits.stream().map(Deposit::contractCost)).reduce(BigDecimal.ZERO, BigDecimal::add);
    final var securities = summary(all, contractCost);
    final var depositValue = deposits.stream().map(Deposit::value).reduce(BigDecimal.ZERO, BigDecimal::add);
    final var total = new Summary(securities.value().add(depositValue), securities.withTer(), securities.ter(),
        securities.yearlyCost(), securities.withoutTer(), securities.contractCost(), securities.totalCost());
    return new Result(date, client.getBaseCurrency(), portfolios, deposits, total,
        all.stream().filter(l -> l.ter() == null).sorted(byValue).toList());
  }

  private static Line line(final Client client, final String portfolio, final SecurityPosition position) {
    final var security = position.getSecurity();
    final var quote = position.getPrice();
    return new Line(portfolio, Labels.security(security), security.getIsin(),
        Numbers.amount(position.calculateValue().getAmount()), quote == null ? null : quote.getDate(),
        SecurityAttributes.fraction(client, security, SecurityAttributes.TER).orElse(null));
  }

  private static Summary summary(final List<Line> lines, final BigDecimal contractCost) {
    final var value = lines.stream().map(Line::value).reduce(BigDecimal.ZERO, BigDecimal::add);
    final var quoted = lines.stream().filter(l -> l.ter() != null).toList();
    final var withTer = quoted.stream().map(Line::value).reduce(BigDecimal.ZERO, BigDecimal::add);
    final var cost = quoted.stream().map(l -> l.value().multiply(l.ter())).reduce(BigDecimal.ZERO, BigDecimal::add);
    final var ter = withTer.signum() == 0 ? null : cost.divide(withTer, TER_SCALE, RoundingMode.HALF_UP);
    final var yearly = cost.setScale(Numbers.AMOUNT_SCALE, RoundingMode.HALF_UP);
    final var contract = contractCost.setScale(Numbers.AMOUNT_SCALE, RoundingMode.HALF_UP);
    return new Summary(value, withTer, ter, yearly, lines.size() - quoted.size(), contract, yearly.add(contract));
  }

  /**
   * Prints one row per securities account, then per deposit account with a contract fee, and the total, then the
   * lines without a TER.
   */
  public static void print(final Result r, final PrintStream out, final NumberStyle style) {
    out.println("== " + r.date() + "  TER weighted by value  (" + r.currency() + ")");
    final var contracts = !r.deposits().isEmpty()
        || r.securitiesAccounts().stream().anyMatch(h -> h.contractFee() != null);
    final var table = TextTable.indented("  ").left("account").right("value").right("with TER")
        .right("TER").right("cost/year").right("no TER");
    if (contracts) {
      table.right("contract").right("contract/year").right("total/year");
    }
    r.securitiesAccounts().forEach(h -> row(table, h.name(), h.contractFee(), h.summary(), style, contracts));
    r.deposits().forEach(d -> table.row(d.name(), style.money(d.value()), "", "", "", "", percent(d.contractFee()),
        style.money(d.contractCost()), style.money(d.contractCost())));
    row(table, "TOTAL", null, r.total(), style, contracts);
    table.print(out, true);
    if (!r.withoutTer().isEmpty()) {
      out.println();
      out.println("  without TER: " + r.withoutTer().size() + " lines, "
          + style.money(r.withoutTerValue()));
      final var missing = TextTable.indented("    ").left("securities account").left("security").left("isin")
          .right("value");
      r.withoutTer().forEach(l -> missing.row(l.securitiesAccount(), l.security(), Labels.orEmpty(l.isin()),
          style.money(l.value())));
      missing.print(out, false);
    }
  }

  private static void row(final TextTable table, final String name, final BigDecimal contractFee, final Summary s,
      final NumberStyle style, final boolean contracts) {
    final var cells = new ArrayList<Object>(List.of(name, style.money(s.value()), style.money(s.withTer()),
        s.ter() == null ? "-" : percent(s.ter()), style.money(s.yearlyCost()),
        s.withoutTer() == 0 ? "" : s.withoutTer()));
    if (contracts) {
      cells.addAll(List.of(contractFee == null ? "" : percent(contractFee), style.money(s.contractCost()),
          style.money(s.totalCost())));
    }
    table.row(cells.toArray());
  }

  /**
   * Prints the lines without a TER as {@code SetSecurity} rows of a changes CSV with a placeholder TER
   * ({@code ter=?%}, which aborts {@code pp apply} until it is replaced by a percentage).
   */
  public static void printMissingTerChanges(final Result r, final PrintStream out) {
    final var seen = new HashSet<String>();
    ChangeCsv.write(out, r.withoutTer().stream()
        .filter(l -> seen.add(l.security() + "|" + l.isin()))
        .map(l -> {
          final var row = new HashMap<String, String>();
          row.put(ChangeCsv.TYPE, ChangeType.SET_SECURITY.label());
          row.put(l.isin() == null || l.isin().isBlank() ? ChangeCsv.SECURITY_NAME : ChangeCsv.ISIN,
              l.isin() == null || l.isin().isBlank() ? l.security() : l.isin().strip());
          row.put(ChangeCsv.TARGET, SecurityAttributes.TER + "=?%");
          return (Map<String, String>) row;
        })
        .toList());
  }

  private static String percent(final BigDecimal fraction) {
    return fraction.movePointRight(2).setScale(2, RoundingMode.HALF_UP).toPlainString() + "%";
  }
}
