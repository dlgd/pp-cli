// SPDX-License-Identifier: Apache-2.0
package ppcli.cli;

import java.util.Collection;
import java.util.Comparator;
import java.util.Optional;

/** "Did you mean" suggestions for mistyped command and option names. */
public final class Suggest {
  private Suggest() {}

  /**
   * The candidate closest to {@code typed}: a candidate starting with it, else one within a small edit distance
   * (at most 2, and at most a third of the typed length rounded up).
   */
  public static Optional<String> closest(final String typed, final Collection<String> candidates) {
    final var prefixed = candidates.stream().filter(c -> !typed.isEmpty() && c.startsWith(typed)).sorted().toList();
    if (prefixed.size() == 1) {
      return Optional.of(prefixed.getFirst());
    }
    final var limit = Math.min(2, (typed.length() + 2) / 3);
    return candidates.stream()
        .filter(c -> distance(typed, c) <= limit)
        .min(Comparator.comparingInt((final String c) -> distance(typed, c)).thenComparing(c -> c));
  }

  /** The Levenshtein distance between two strings. */
  static int distance(final String a, final String b) {
    var previous = new int[b.length() + 1];
    var current = new int[b.length() + 1];
    for (var j = 0; j <= b.length(); j++) {
      previous[j] = j;
    }
    for (var i = 1; i <= a.length(); i++) {
      current[0] = i;
      for (var j = 1; j <= b.length(); j++) {
        final var cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
        current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost);
      }
      final var swap = previous;
      previous = current;
      current = swap;
    }
    return previous[b.length()];
  }
}
