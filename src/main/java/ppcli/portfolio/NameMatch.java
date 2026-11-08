// SPDX-License-Identifier: Apache-2.0
package ppcli.portfolio;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * A name match ({@code --accounts}, {@code --securities}, the securities argument): comma-separated, case-insensitive
 * substrings matched against names. An empty match accepts everything.
 *
 * @param needles lower-case substrings
 */
public record NameMatch(List<String> needles) implements Predicate<String> {
  /** Matches every name. */
  public static final NameMatch ALL = new NameMatch(List.of());

  public NameMatch {
    needles = List.copyOf(needles);
  }

  /** Parses {@code a,b,c}; null or blank gives {@link #ALL}. */
  public static NameMatch parse(final String text) {
    if (text == null || text.isBlank()) {
      return ALL;
    }
    return new NameMatch(Arrays.stream(text.split(","))
        .map(String::strip)
        .filter(s -> !s.isEmpty())
        .map(s -> s.toLowerCase(Locale.ROOT))
        .toList());
  }

  /** Whether {@code name} contains one of the substrings (null names never match a non-empty match). */
  @Override
  public boolean test(final String name) {
    if (needles.isEmpty()) {
      return true;
    }
    if (name == null) {
      return false;
    }
    final var lower = name.toLowerCase(Locale.ROOT);
    return needles.stream().anyMatch(lower::contains);
  }

  /** Whether any of the names matches. */
  public boolean testAny(final String... names) {
    return Arrays.stream(names).anyMatch(this);
  }
}
