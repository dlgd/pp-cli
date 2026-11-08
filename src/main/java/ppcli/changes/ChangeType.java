// SPDX-License-Identifier: Apache-2.0
package ppcli.changes;

import java.util.Arrays;
import java.util.Optional;
import name.abuchen.portfolio.model.AccountTransaction;

/** The values of the {@code Type} column of a changes CSV. */
public enum ChangeType {
  /** Purchase with cross-entry in the cash account. */
  BUY("Buy"),
  /** Sale with cross-entry in the cash account. */
  SELL("Sell"),
  /** Cash deposit. */
  DEPOSIT("Deposit", AccountTransaction.Type.DEPOSIT),
  /** Cash removal. */
  REMOVAL("Removal", AccountTransaction.Type.REMOVAL),
  /** Interest. */
  INTEREST("Interest", AccountTransaction.Type.INTEREST),
  /** Fees. */
  FEES("Fees", AccountTransaction.Type.FEES),
  /** Taxes. */
  TAXES("Taxes", AccountTransaction.Type.TAXES),
  /** Fee refund. */
  FEE_REFUND("FeeRefund", AccountTransaction.Type.FEES_REFUND),
  /** Tax refund. */
  TAX_REFUND("TaxRefund", AccountTransaction.Type.TAX_REFUND),
  /** Dividend (with security). */
  DIVIDEND("Dividend", AccountTransaction.Type.DIVIDENDS),
  /** Inbound delivery (no cash). */
  DELIVERY_IN("DeliveryIn"),
  /** Outbound delivery (no cash). */
  DELIVERY_OUT("DeliveryOut"),
  /** Cash transfer between two deposit accounts. */
  TRANSFER_CASH("TransferCash"),
  /** Security transfer between two securities accounts. */
  TRANSFER_SECURITY("TransferSecurity"),
  /** Create a deposit (cash) account. */
  ACCOUNT("Account"),
  /** Create a securities account with its reference account. */
  PORTFOLIO("Portfolio"),
  /** Change attributes of a deposit or securities account (contract fee). */
  SET_ACCOUNT("SetAccount"),
  /** Create a group of accounts (a PP client filter). */
  GROUP("Group"),
  /** Add or remove members of a group. */
  SET_GROUP("SetGroup"),
  /** Add or replace a security price. */
  PRICE("Price"),
  /** Delete the security prices at one date or in a date range. */
  DELETE_PRICE("DeletePrice"),
  /** Stock split: scales shares and earlier prices of a security, like PP's stock split wizard. */
  SPLIT("Split"),
  /** Create a security. */
  SECURITY("Security"),
  /** Change security attributes. */
  SET_SECURITY("SetSecurity"),
  /** Assign a security or a deposit account to a category of a taxonomy. */
  SET_CLASSIFICATION("SetClassification"),
  /** Edit an existing transaction (by UUID). */
  EDIT("Edit"),
  /** Delete an existing transaction (by UUID). */
  DELETE("Delete");

  private final String label;
  private final AccountTransaction.Type accountType;

  ChangeType(final String label) {
    this(label, null);
  }

  ChangeType(final String label, final AccountTransaction.Type accountType) {
    this.label = label;
    this.accountType = accountType;
  }

  /** The type for a CSV value (exact, case-sensitive). */
  public static Optional<ChangeType> fromLabel(final String label) {
    return Arrays.stream(values()).filter(t -> t.label.equals(label)).findFirst();
  }

  /** The value written in the CSV. */
  public String label() {
    return label;
  }

  /** The PP account transaction type for plain cash rows. */
  public Optional<AccountTransaction.Type> accountType() {
    return Optional.ofNullable(accountType);
  }

  /** Whether the row creates an account or a securities account; these rows run before all others. */
  public boolean opensAccount() {
    return this == ACCOUNT || this == PORTFOLIO;
  }

  /** Whether the row changes or removes existing data and therefore needs {@code --yes}. */
  public boolean isDestructive() {
    return this == EDIT || this == DELETE || this == SPLIT || this == DELETE_PRICE;
  }
}
