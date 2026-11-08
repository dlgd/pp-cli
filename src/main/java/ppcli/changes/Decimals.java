// SPDX-License-Identifier: Apache-2.0
package ppcli.changes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import ppcli.cli.CliException;
import ppcli.output.Numbers;

/** Parses CSV decimals into PP's fixed-point longs, exactly ({@link BigDecimal}, round half-up, never double). */
public final class Decimals {
  private Decimals() {}

  /** An amount in cents. */
  public static long amount(final String text) {
    return scaled(text, Numbers.AMOUNT_SCALE, "amount");
  }

  /** Shares scaled by 10^8. */
  public static long shares(final String text) {
    return scaled(text, Numbers.SHARE_SCALE, "shares");
  }

  /** A unit price scaled by 10^8. */
  public static long price(final String text) {
    return scaled(text, Numbers.SHARE_SCALE, "price");
  }

  /**
   * A taxonomy weight given in percent ({@code 60} or {@code 60%}, at most 2 decimals) in hundredths of a percent, as
   * PP stores it.
   *
   * @throws CliException (abort) when malformed, finer than 0.01% or outside 0..100%
   */
  public static int weight(final String text) {
    final var raw = text.strip();
    final var value = parse(raw.endsWith("%") ? raw.substring(0, raw.length() - 1) : raw, "weight");
    if (value.signum() < 0 || value.compareTo(BigDecimal.valueOf(100)) > 0 || value.stripTrailingZeros().scale() > 2) {
      throw CliException.abort("bad weight '" + text + "' (a percentage from 0 to 100, at most 2 decimals)");
    }
    return value.movePointRight(2).intValueExact();
  }

  /**
   * A split ratio, written {@code new:old} (new shares per old share, e.g. {@code 100:1}, or {@code 1:10} for a reverse
   * split) or as a bare decimal {@code n} meaning {@code n:1}.
   *
   * @throws CliException (abort) when malformed, when a term is not positive, or when the ratio is 1:1
   */
  public static Ratio ratio(final String text) {
    final var terms = text.strip().split(":", -1);
    if (terms.length > 2) {
      throw CliException.abort("bad ratio '" + text + "' (expected new:old, e.g. 100:1, or a decimal)");
    }
    final var newShares = parse(terms[0], "ratio");
    final var oldShares = terms.length == 2 ? parse(terms[1], "ratio") : BigDecimal.ONE;
    if (newShares.signum() <= 0 || oldShares.signum() <= 0) {
      throw CliException.abort("ratio terms must be positive: " + text);
    }
    if (newShares.compareTo(oldShares) == 0) {
      throw CliException.abort("ratio " + text + " changes nothing");
    }
    return new Ratio(newShares, oldShares);
  }

  /**
   * A stock split of {@code newShares} for {@code oldShares}. Conversions are exact and round half-up to PP's fixed
   * point (10^8 for shares and prices).
   *
   * @param newShares shares after the split
   * @param oldShares shares before the split
   */
  public record Ratio(BigDecimal newShares, BigDecimal oldShares) {
    /** Scaled shares × new / old. */
    public long shares(final long shares) {
      return divide(BigDecimal.valueOf(shares).multiply(newShares), oldShares);
    }

    /** Scaled price × old / new. */
    public long price(final long price) {
      return divide(BigDecimal.valueOf(price).multiply(oldShares), newShares);
    }

    /**
     * Whether a price series going from {@code before} to {@code after} across the split date looks already adjusted:
     * the jump {@code before / after} is closer to 1 than to new/old (compared on a log scale, so
     * {@code (before / after)^2} against new/old).
     */
    public boolean looksApplied(final long before, final long after) {
      final var jumpSquared = BigDecimal.valueOf(before).pow(2).multiply(oldShares);
      final var expected = BigDecimal.valueOf(after).pow(2).multiply(newShares);
      final var forward = newShares.compareTo(oldShares) > 0;
      return forward ? jumpSquared.compareTo(expected) < 0 : jumpSquared.compareTo(expected) > 0;
    }

    /** {@code new:old}, as PP writes it in the security's split event. */
    public String label() {
      return newShares.stripTrailingZeros().toPlainString() + ":" + oldShares.stripTrailingZeros().toPlainString();
    }

    private static long divide(final BigDecimal dividend, final BigDecimal divisor) {
      try {
        return dividend.divide(divisor, 0, RoundingMode.HALF_UP).longValueExact();
      } catch (final ArithmeticException e) {
        throw CliException.abort("split result out of range");
      }
    }
  }

  /**
   * {@code text} × 10^scale, rounded half-up.
   *
   * @throws CliException (abort) when not a plain non-negative decimal with '.' as separator
   */
  static long scaled(final String text, final int scale, final String what) {
    final var value = parse(text, what);
    if (value.signum() < 0) {
      throw CliException.abort(what + " must not be negative: " + text);
    }
    try {
      return value.movePointRight(scale).setScale(0, RoundingMode.HALF_UP).longValueExact();
    } catch (final ArithmeticException e) {
      throw CliException.abort(what + " out of range: " + text);
    }
  }

  private static BigDecimal parse(final String text, final String what) {
    try {
      return new BigDecimal(text.strip());
    } catch (final NumberFormatException e) {
      throw CliException.abort("bad " + what + " '" + text + "' (use digits with '.' as decimal separator)");
    }
  }
}
