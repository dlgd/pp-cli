// SPDX-License-Identifier: Apache-2.0
package ppcli.output;

import java.math.BigDecimal;

/**
 * Converts PP's fixed-point values to exact decimals. PP stores amounts in cents and shares and prices scaled by
 * 10^8 ({@code name.abuchen.portfolio.money.Values}).
 */
public final class Numbers {
  /** Decimal places of an amount (cents). */
  public static final int AMOUNT_SCALE = 2;
  /** Decimal places of shares and prices. */
  public static final int SHARE_SCALE = 8;

  private Numbers() {}

  /** An amount in cents as a decimal with 2 places. */
  public static BigDecimal amount(final long cents) {
    return BigDecimal.valueOf(cents, AMOUNT_SCALE);
  }

  /** Shares (scaled by 10^8) as an exact decimal without trailing zeros. */
  public static BigDecimal shares(final long raw) {
    return BigDecimal.valueOf(raw, SHARE_SCALE).stripTrailingZeros();
  }

  /** A price (scaled by 10^8) as an exact decimal without trailing zeros. */
  public static BigDecimal price(final long raw) {
    return BigDecimal.valueOf(raw, SHARE_SCALE).stripTrailingZeros();
  }
}
