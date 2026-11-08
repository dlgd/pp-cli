// SPDX-License-Identifier: Apache-2.0
package ppcli.portfolio;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.CrossEntry;
import name.abuchen.portfolio.model.PortfolioTransferEntry;
import name.abuchen.portfolio.model.Transaction;
import name.abuchen.portfolio.model.TransactionPair;
import ppcli.output.Numbers;

/**
 * Integrity of cross-entries (buy/sell, cash transfers, security transfers): both sides exist in their owners and
 * have the same date and amount (and the same shares for security transfers).
 */
public final class CrossEntries {
  private CrossEntries() {}

  /**
   * Every transaction of every deposit and securities account, both sides of a cross-entry included (the cash side
   * of a buy or sell, the inbound side of a transfer), unlike {@code Client.getAllTransactions()}, which lists each
   * cross-entry once.
   */
  public static List<TransactionPair<?>> everySide(final Client client) {
    return Stream.concat(
        client.getAccounts().stream()
            .flatMap(a -> a.getTransactions().stream().<TransactionPair<?>>map(t -> new TransactionPair<>(a, t))),
        client.getPortfolios().stream()
            .flatMap(p -> p.getTransactions().stream().<TransactionPair<?>>map(t -> new TransactionPair<>(p, t))))
        .toList();
  }

  /**
   * One broken cross-entry.
   *
   * @param date date of the side found
   * @param owner owner of the side found
   * @param type transaction type of the side found
   * @param amount amount of the side found
   * @param uuid UUID of the side found
   * @param problem what is wrong
   */
  public record Mismatch(LocalDate date, String owner, String type, BigDecimal amount, String uuid, String problem) {
    /** One-line description. */
    public String describe() {
      return date + " " + owner + " " + type + " " + amount.toPlainString() + " [" + uuid + "]: " + problem;
    }
  }

  /** All broken cross-entries of {@code client} (each entry reported once). */
  public static List<Mismatch> mismatches(final Client client) {
    final var found = new ArrayList<Mismatch>();
    final var seen = Collections.newSetFromMap(new IdentityHashMap<CrossEntry, Boolean>());
    for (final var pair : client.getAllTransactions()) {
      final var t = pair.getTransaction();
      final var entry = t.getCrossEntry();
      if (entry == null || !seen.add(entry)) {
        continue;
      }
      problem(entry, t).ifPresent(problem -> found.add(new Mismatch(t.getDateTime().toLocalDate(),
          Labels.owner(pair.getOwner()), Labels.type(t), Numbers.amount(t.getAmount()), t.getUUID(), problem)));
    }
    return found;
  }

  private static Optional<String> problem(final CrossEntry entry, final Transaction t) {
    final var other = entry.getCrossTransaction(t);
    final var otherOwner = entry.getCrossOwner(t);
    if (other == null || otherOwner == null) {
      return Optional.of("other side missing");
    }
    final var where = Labels.owner(otherOwner);
    if (!otherOwner.getTransactions().contains(other)) {
      return Optional.of("other side not in " + where);
    }
    if (other.getAmount() != t.getAmount()) {
      return Optional.of("amount differs in " + where + " (" + Numbers.amount(other.getAmount()) + ")");
    }
    if (!other.getDateTime().equals(t.getDateTime())) {
      return Optional.of("date differs in " + where + " (" + other.getDateTime().toLocalDate() + ")");
    }
    if (entry instanceof PortfolioTransferEntry && other.getShares() != t.getShares()) {
      return Optional.of("shares differ in " + where);
    }
    return Optional.empty();
  }
}
