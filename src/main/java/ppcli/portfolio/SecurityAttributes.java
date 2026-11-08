// SPDX-License-Identifier: Apache-2.0
package ppcli.portfolio;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import name.abuchen.portfolio.model.AttributeType;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Security;
import ppcli.cli.CliException;

/**
 * A security's attributes (PP's "Attributes" columns: TER, fees, vendor, custom ones) keyed by a readable name:
 * the attribute id for PP's built-in types ({@code ter}, {@code managementFee}, {@code acquisitionFee}...), the
 * type's name for user-defined types, whose id is a UUID. Logos are left out.
 */
public final class SecurityAttributes {
  /** Id of PP's built-in "Total Expense Ratio (TER)" attribute. */
  public static final String TER = "ter";
  private static final Pattern UUID = Pattern.compile("\\p{XDigit}{8}(-\\p{XDigit}{4}){3}-\\p{XDigit}{12}");
  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

  private SecurityAttributes() {}

  /**
   * The security's attribute values in the order of the file's attribute types. Percentages and other doubles are
   * exact decimals (a percentage as a fraction: 0.0029 for 0.29%), strings and booleans as they are, other values as
   * PP's converter prints them.
   */
  public static Map<String, Object> of(final Client client, final Security security) {
    final var attributes = security.getAttributes();
    return client.getSettings().getAttributeTypes()
        .filter(t -> t.supports(Security.class) && !isImage(t) && attributes.exists(t))
        .filter(t -> attributes.get(t) != null)
        .collect(Collectors.toMap(SecurityAttributes::key, t -> value(t, attributes.get(t)), (a, b) -> a,
            LinkedHashMap::new));
  }

  /** The value of the percentage attribute with this id (e.g. {@link #TER}) as a fraction, if set. */
  public static Optional<BigDecimal> fraction(final Client client, final Security security, final String id) {
    return client.getSettings().getAttributeTypes()
        .filter(t -> id.equals(t.getId()))
        .findFirst()
        .map(t -> security.getAttributes().get(t))
        .filter(Double.class::isInstance)
        .map(v -> BigDecimal.valueOf((Double) v));
  }

  /**
   * The security attribute type (logos excluded) whose key, as {@link #of} prints it, is {@code key}
   * (case-insensitive).
   */
  public static Optional<AttributeType> type(final Client client, final String key) {
    return client.getSettings().getAttributeTypes()
        .filter(t -> t.supports(Security.class) && !isImage(t) && key.equalsIgnoreCase(key(t)))
        .findFirst();
  }

  /** The keys of all security attribute types (logos excluded), in file order. */
  public static List<String> keys(final Client client) {
    return client.getSettings().getAttributeTypes().filter(t -> t.supports(Security.class) && !isImage(t))
        .map(SecurityAttributes::key).toList();
  }

  /**
   * Sets the attribute from text, or removes it when {@code text} is null: a percentage needs a {@code %} sign
   * ({@code 0.29%}, stored as the fraction 0.0029), booleans are {@code true}/{@code false}, strings are kept as
   * they are, other types go through PP's converter.
   *
   * @return the old and the new value as {@link #format} prints them
   * @throws CliException (abort) on a value the type cannot take
   */
  public static String set(final Client client, final Security security, final AttributeType type,
      final String text) {
    final var attributes = security.getAttributes();
    final var before = display(client, type, attributes.get(type));
    if (text == null) {
      attributes.remove(type);
    } else {
      attributes.put(type, parse(type, text));
    }
    return before + " -> " + display(client, type, attributes.get(type));
  }

  /** Parses {@code text} for {@code type} as {@link #set} does. */
  static Object parse(final AttributeType type, final String text) {
    if (type.getConverter() instanceof AttributeType.PercentConverter) {
      if (!text.endsWith("%")) {
        throw CliException.abort(key(type) + " is a percentage: write it with a % sign, e.g. 0.29%");
      }
      try {
        return new BigDecimal(text.substring(0, text.length() - 1).strip()).movePointLeft(2).doubleValue();
      } catch (final NumberFormatException e) {
        throw CliException.abort("bad percentage '" + text + "' for " + key(type));
      }
    }
    if (type.getType() == String.class) {
      return text;
    }
    if (type.getType() == Boolean.class) {
      if (!"true".equalsIgnoreCase(text) && !"false".equalsIgnoreCase(text)) {
        throw CliException.abort(key(type) + " must be true or false");
      }
      return Boolean.parseBoolean(text);
    }
    try {
      return type.getConverter().fromString(text);
    } catch (final RuntimeException e) {
      throw CliException.abort("bad value '" + text + "' for " + key(type) + ": " + e.getMessage());
    }
  }

  /** A stored value as {@link #format} prints it, empty for null. */
  static String display(final Client client, final AttributeType type, final Object value) {
    if (value == null) {
      return "";
    }
    return format(Map.of(key(type), value(type, value)), client).substring(key(type).length() + 1);
  }

  /** {@code key=value} pairs separated by {@code ; } for text output, percentages as {@code 0.29%}. */
  public static String format(final Map<String, Object> attributes, final Client client) {
    final var percentKeys = client.getSettings().getAttributeTypes()
        .filter(t -> t.getConverter() instanceof AttributeType.PercentConverter)
        .map(SecurityAttributes::key)
        .collect(Collectors.toSet());
    return attributes.entrySet().stream()
        .map(e -> e.getKey() + "=" + (e.getValue() instanceof BigDecimal b && percentKeys.contains(e.getKey())
            ? percent(b) : e.getValue().toString()))
        .collect(Collectors.joining("; "));
  }

  /** A fraction as a percentage without trailing zeros, e.g. {@code 0.29%}. */
  public static String percent(final BigDecimal fraction) {
    return fraction.multiply(HUNDRED).stripTrailingZeros().toPlainString() + "%";
  }

  /** The attribute id for PP's built-in types, the type's name for user-defined ones (whose id is a UUID). */
  static String key(final AttributeType type) {
    return UUID.matcher(type.getId()).matches() ? type.getName() : type.getId();
  }

  static boolean isImage(final AttributeType type) {
    return type.getConverter() instanceof AttributeType.ImageConverter;
  }

  private static Object value(final AttributeType type, final Object value) {
    return switch (value) {
      case Double d -> BigDecimal.valueOf(d);
      case String s -> s;
      case Boolean b -> b;
      default -> type.getConverter().toString(value);
    };
  }
}
