// SPDX-License-Identifier: Apache-2.0
package ppcli.portfolio;

import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.Transaction;
import name.abuchen.portfolio.model.TransactionOwner;

/** Display names of PP objects. */
public final class Labels {
  private Labels() {}

  /** Name of a deposit account or securities account. */
  public static String owner(final TransactionOwner<?> owner) {
    return switch (owner) {
      case Account a -> a.getName();
      case Portfolio p -> p.getName();
      case null -> "";
      default -> owner.toString();
    };
  }

  /** {@code DEPOSIT ACCOUNT} or {@code SECURITIES ACCOUNT}. */
  public static String ownerKind(final TransactionOwner<?> owner) {
    return owner instanceof Account ? "DEPOSIT ACCOUNT" : "SECURITIES ACCOUNT";
  }

  /** PP's transaction type name, e.g. {@code BUY} or {@code DEPOSIT}. */
  public static String type(final Transaction t) {
    return switch (t) {
      case AccountTransaction at -> at.getType().name();
      case PortfolioTransaction pt -> pt.getType().name();
      default -> t.getClass().getSimpleName();
    };
  }

  /** Trimmed security name (real files contain trailing spaces); empty for null. */
  public static String security(final Security s) {
    return s == null ? "" : s.getName().strip();
  }

  /** {@code s}, or empty for null. */
  public static String orEmpty(final String s) {
    return s == null ? "" : s;
  }
}
