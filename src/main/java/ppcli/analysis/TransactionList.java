// SPDX-License-Identifier: Apache-2.0
package ppcli.analysis;

import java.io.PrintStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Transaction;
import name.abuchen.portfolio.model.TransactionPair;
import ppcli.output.NumberStyle;
import ppcli.output.Numbers;
import ppcli.output.TextTable;
import ppcli.portfolio.CrossEntries;
import ppcli.portfolio.Labels;

/**
 * The transactions of selected accounts, sorted by date ({@code pp txns}): each account's own side of a cross-entry,
 * so a deposit account lists the cash side of buys and sells and both accounts of a transfer list their side.
 */
public final class TransactionList {
  private TransactionList() {}

  /**
   * One transaction.
   *
   * @param uuid PP's transaction UUID (target of {@code Edit}/{@code Delete} rows)
   * @param date transaction date
   * @param account deposit account or securities account
   * @param type PP transaction type
   * @param security security name, or null
   * @param shares shares (0 when none)
   * @param amount amount
   * @param currency currency of the amount
   * @param fees fee units included in the amount
   * @param taxes tax units included in the amount
   * @param offsetAccount account of the other side of the cross-entry, or null
   * @param note note, or null
   */
  public record Entry(String uuid, LocalDate date, String account, String type, String security, BigDecimal shares,
      BigDecimal amount, String currency, BigDecimal fees, BigDecimal taxes, String offsetAccount, String note) {}

  /**
   * Selection criteria.
   *
   * @param accounts test on account names
   * @param from first date (inclusive)
   * @param to last date (inclusive)
   * @param security filter on security names
   */
  public record Query(Predicate<String> accounts, LocalDate from, LocalDate to, Predicate<String> security) {}

  /** The matching transactions sorted by date, then account. */
  public static List<Entry> list(final Client client, final Query query) {
    return CrossEntries.everySide(client).stream()
        .filter(p -> query.accounts().test(Labels.owner(p.getOwner())))
        .filter(p -> {
          final var date = p.getTransaction().getDateTime().toLocalDate();
          return !date.isBefore(query.from()) && !date.isAfter(query.to());
        })
        .filter(p -> query.security().test(Labels.security(p.getTransaction().getSecurity())))
        .map(TransactionList::entry)
        .sorted(Comparator.comparing(Entry::date).thenComparing(Entry::account))
        .toList();
  }

  private static Entry entry(final TransactionPair<?> pair) {
    final var t = pair.getTransaction();
    final var offsetAccount = Optional.ofNullable(t.getCrossEntry()).map(e -> e.getCrossOwner(t)).map(Labels::owner);
    return new Entry(t.getUUID(), t.getDateTime().toLocalDate(), Labels.owner(pair.getOwner()), Labels.type(t),
        t.getSecurity() == null ? null : Labels.security(t.getSecurity()), Numbers.shares(t.getShares()),
        Numbers.amount(t.getAmount()), t.getCurrencyCode(),
        Numbers.amount(t.getUnitSum(Transaction.Unit.Type.FEE).getAmount()),
        Numbers.amount(t.getUnitSum(Transaction.Unit.Type.TAX).getAmount()), offsetAccount.orElse(null), t.getNote());
  }

  /** Prints one aligned line per transaction plus a count. */
  public static void print(final List<Entry> entries, final PrintStream out, final NumberStyle style) {
    final var table = TextTable.create().left("date").left("account").left("type").left("security").right("shares")
        .right("amount").left("cur").left("cross").left("uuid").left("note");
    entries.forEach(e -> table.row(e.date(), e.account(), e.type(), e.security(),
        e.shares().signum() == 0 ? "" : style.shares(e.shares()), style.money(e.amount()), e.currency(),
        e.offsetAccount() == null ? "-" : "x:" + e.offsetAccount(), e.uuid(),
        Labels.orEmpty(e.note()).replace('\n', ' ')));
    table.print(out, true);
    out.println(entries.size() + " transactions");
  }
}
