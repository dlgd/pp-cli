// SPDX-License-Identifier: Apache-2.0
package ppcli.portfolio;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.Attributable;
import name.abuchen.portfolio.model.AttributeType;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.TransactionOwner;
import ppcli.cli.CliException;

/**
 * Attributes of deposit and securities accounts (PP's attribute types for accounts and for securities accounts), in
 * particular the contract fee: a yearly rate on the account's value (e.g. an assurance-vie's management fee), stored
 * in a user-defined percentage attribute type named {@value #CONTRACT_FEE_NAME}, one per kind of account.
 */
public final class AccountAttributes {
  /** Key of the contract fee in {@code SetAccount} rows and in {@code pp diff}. */
  public static final String CONTRACT_FEE = "contractFee";
  /** Name of the attribute type holding the contract fee, as PP's settings show it. */
  public static final String CONTRACT_FEE_NAME = "Contract fee";

  private AccountAttributes() {}

  /**
   * A value change.
   *
   * @param before old value as text, empty when unset
   * @param after new value as text, empty when unset
   */
  public record Change(String before, String after) {}

  /**
   * The owner's attribute values as text, by key: {@link #CONTRACT_FEE} for the contract fee, else as
   * {@link SecurityAttributes} keys them (id for PP's built-in types, name for user-defined ones). Logos are left out.
   */
  public static Map<String, String> of(final Client client, final TransactionOwner<?> owner) {
    final var attributes = attributable(owner).getAttributes();
    final var values = new LinkedHashMap<String, String>();
    client.getSettings().getAttributeTypes()
        .filter(t -> t.supports(target(owner)) && !SecurityAttributes.isImage(t) && attributes.get(t) != null)
        .forEach(t -> values.putIfAbsent(isContractFee(t) ? CONTRACT_FEE : SecurityAttributes.key(t),
            SecurityAttributes.display(client, t, attributes.get(t))));
    return values;
  }

  /** The owner's stored contract fee as a fraction (0.006 = 0.6%), if set. */
  public static Optional<BigDecimal> contractFee(final Client client, final TransactionOwner<?> owner) {
    return contractFeeType(client, owner)
        .map(t -> attributable(owner).getAttributes().get(t))
        .filter(Double.class::isInstance)
        .map(v -> BigDecimal.valueOf((Double) v));
  }

  /**
   * Sets the owner's contract fee from text with a {@code %} sign ({@code 0.6%}), or removes it when {@code text} is
   * null. The attribute type is created when missing (not to clear).
   *
   * @return the old and the new value, e.g. {@code 0.5%} and {@code 0.6%}
   * @throws CliException (abort) on a value without {@code %}, a negative one, or a type of that name that is not a
   *     percentage
   */
  public static Change setContractFee(final Client client, final TransactionOwner<?> owner, final String text) {
    if (text != null && !text.endsWith("%")) {
      throw CliException.abort(CONTRACT_FEE + " is a percentage: write it with a % sign, e.g. 0.6%");
    }
    final var existing = contractFeeType(client, owner);
    if (text == null && existing.isEmpty()) {
      return new Change("", "");
    }
    final var type = existing.orElseGet(() -> createContractFeeType(client, target(owner)));
    final var attributes = attributable(owner).getAttributes();
    final var before = SecurityAttributes.display(client, type, attributes.get(type));
    if (text == null) {
      attributes.remove(type);
    } else {
      final var value = (Double) SecurityAttributes.parse(type, text);
      if (value < 0) {
        throw CliException.abort(CONTRACT_FEE + " cannot be negative, got " + text);
      }
      attributes.put(type, value);
    }
    return new Change(before, SecurityAttributes.display(client, type, attributes.get(type)));
  }

  private static Optional<AttributeType> contractFeeType(final Client client, final TransactionOwner<?> owner) {
    final var target = target(owner);
    final var found = client.getSettings().getAttributeTypes()
        .filter(t -> t.supports(target) && CONTRACT_FEE_NAME.equalsIgnoreCase(Labels.orEmpty(t.getName()).strip()))
        .findFirst();
    found.filter(t -> !(t.getConverter() instanceof AttributeType.PercentConverter)).ifPresent(t -> {
      throw CliException.abort("attribute '" + t.getName().strip() + "' of " + kind(target)
          + " is not a percentage; rename it in PP to let pp store contract fees");
    });
    return found;
  }

  private static boolean isContractFee(final AttributeType type) {
    return CONTRACT_FEE_NAME.equalsIgnoreCase(Labels.orEmpty(type.getName()).strip())
        && type.getConverter() instanceof AttributeType.PercentConverter;
  }

  /** A user-defined percentage type, as PP's settings dialog creates one (UUID id, name as column label). */
  private static AttributeType createContractFeeType(final Client client,
      final Class<? extends Attributable> target) {
    final var type = new AttributeType(UUID.randomUUID().toString());
    type.setName(CONTRACT_FEE_NAME);
    type.setColumnLabel(CONTRACT_FEE_NAME);
    type.setTarget(target);
    type.setType(Double.class);
    type.setConverter(AttributeType.PercentConverter.class);
    client.getSettings().addAttributeType(type);
    return type;
  }

  private static Attributable attributable(final TransactionOwner<?> owner) {
    return (Attributable) owner;
  }

  private static Class<? extends Attributable> target(final TransactionOwner<?> owner) {
    return owner instanceof Account ? Account.class : Portfolio.class;
  }

  private static String kind(final Class<? extends Attributable> target) {
    return target == Account.class ? "deposit accounts" : "securities accounts";
  }
}
