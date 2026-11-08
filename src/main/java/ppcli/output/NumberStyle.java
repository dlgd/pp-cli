// SPDX-License-Identifier: Apache-2.0
package ppcli.output;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * How numbers are printed in text output: money with 2 decimals, quotes with 4, shares with 4 (or 8 with
 * {@code --precise}). JSON output always carries the exact values.
 *
 * @param shareDecimals decimal places used for shares
 */
public record NumberStyle(int shareDecimals) {
  /** Default style: shares with 4 decimals. */
  public static final NumberStyle DEFAULT = new NumberStyle(4);
  /** Style for {@code --precise}: shares with all 8 decimals. */
  public static final NumberStyle PRECISE = new NumberStyle(Numbers.SHARE_SCALE);

  /** {@link #PRECISE} or {@link #DEFAULT}. */
  public static NumberStyle of(final boolean precise) {
    return precise ? PRECISE : DEFAULT;
  }

  /** Money with 2 decimals ({@code -} for null). */
  public String money(final BigDecimal value) {
    return format(value, 2);
  }

  /** Shares with {@link #shareDecimals()} decimals ({@code -} for null). */
  public String shares(final BigDecimal value) {
    return format(value, shareDecimals);
  }

  /** A unit quote with 4 decimals ({@code -} for null). */
  public String quote(final BigDecimal value) {
    return format(value, 4);
  }

  private static String format(final BigDecimal value, final int scale) {
    return value == null ? "-" : value.setScale(scale, RoundingMode.HALF_UP).toPlainString();
  }
}
