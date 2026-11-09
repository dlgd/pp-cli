// SPDX-License-Identifier: Apache-2.0
package ppcli.analysis;

import java.io.PrintStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Predicate;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.SecurityEvent;
import name.abuchen.portfolio.model.SecurityPrice;
import name.abuchen.portfolio.money.CurrencyConverter;
import name.abuchen.portfolio.online.QuoteFeed;
import name.abuchen.portfolio.snapshot.AccountSnapshot;
import ppcli.changes.ChangeCsv;
import ppcli.changes.ChangeType;
import ppcli.output.NumberStyle;
import ppcli.output.Numbers;
import ppcli.output.TextTable;
import ppcli.portfolio.CrossEntries;
import ppcli.portfolio.Labels;
import ppcli.portfolio.Valuation;

/** Consistency checks of a PP file ({@code pp check}). */
public final class ConsistencyCheck {
  private static final NumberStyle STYLE = NumberStyle.DEFAULT;
  /** Quotes dated before this are certainly wrong. */
  public static final LocalDate FIRST_VALID_DATE = LocalDate.of(1900, 1, 1);
  /** Quote jumps and gaps of a security are listed one by one up to this count, else only the first and last. */
  private static final int MAX_LISTED = 5;
  /** Split ratios a quote jump is compared with. */
  private static final List<Integer> SPLIT_RATIOS = List.of(2, 3, 4, 5, 8, 10, 20, 25, 50, 100, 200, 250, 500, 1000);
  /** A jump within this factor of a split ratio looks like that split. */
  private static final double SPLIT_TOLERANCE = 1.05;

  private ConsistencyCheck() {}

  /** Kinds of findings. */
  public enum Kind {
    /** A deposit account was negative on some date. */
    NEGATIVE_CASH,
    /** A security position was negative on some date. */
    NEGATIVE_SHARES,
    /** A held security has no quote at all. */
    NO_QUOTE,
    /** A held security's last quote is older than the allowed number of days. */
    STALE_QUOTE,
    /** A held security has no online feed (none or MANUAL). */
    NO_LIVE_QUOTE,
    /** A held security has no ISIN. */
    NO_ISIN,
    /** Quotes dated before 1900 or after the as-of date. */
    QUOTE_DATE,
    /** A quote differs from the previous one by more than the allowed factor, without a split in between. */
    QUOTE_JUMP,
    /** Consecutive quotes with more than the allowed number of days held in between. */
    QUOTE_GAP,
    /** A cross-entry is broken. */
    CROSS_ENTRY,
    /** The online feed of a held security fails. */
    FEED_FAILING;

    /** Lower-case, dash-separated name as printed, e.g. {@code stale-quote}. */
    public String label() {
      return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
  }

  /**
   * One problem.
   *
   * @param kind what kind of problem
   * @param subject account, portfolio or security concerned
   * @param detail explanation with dates and amounts
   */
  public record Finding(Kind kind, String subject, String detail) {}

  /**
   * Result of the offline checks.
   *
   * @param findings problems found
   * @param heldWithFeed held securities with an online feed (candidates for {@code --feeds})
   */
  public record Result(List<Finding> findings, List<Security> heldWithFeed) {}

  /**
   * Limits of the checks.
   *
   * @param staleDays a held security's last quote may be at most this many days old
   * @param maxJump two consecutive quotes may differ by at most this factor (up or down)
   * @param maxGapDays two consecutive quotes may be further apart only if the security was held for at most this
   *     many days in between
   * @param minNegative a deposit account is reported only when its balance fell below minus this many cents
   */
  public record Limits(int staleDays, BigDecimal maxJump, int maxGapDays, long minNegative) {}

  /**
   * Runs all offline checks.
   *
   * @param owners selects accounts and portfolios by name
   * @param asOf date of the check (later transactions are ignored)
   */
  public static Result run(final Client client, final Predicate<String> owners, final LocalDate asOf,
      final Limits limits) {
    final var staleDays = limits.staleDays();
    final var converter = Valuation.converter(client);
    final var findings = new ArrayList<Finding>();
    client.getAccounts().stream().filter(a -> owners.test(a.getName()))
        .forEach(a -> negativeCash(a, converter, asOf, limits.minNegative(), findings));
    client.getPortfolios().stream().filter(p -> owners.test(p.getName()))
        .forEach(p -> negativeShares(p, asOf, findings));

    final var heldWithFeed = new ArrayList<Security>();
    for (final var security : Valuation.heldShares(client, converter, asOf, owners).keySet()) {
      final var name = Labels.security(security);
      final var last = lastQuote(security, asOf);
      if (last == null) {
        findings.add(new Finding(Kind.NO_QUOTE, name, "held but has no quote"));
      } else {
        final var age = ChronoUnit.DAYS.between(last.getDate(), asOf);
        if (age > staleDays) {
          findings.add(new Finding(Kind.STALE_QUOTE, name, "last quote " + last.getDate() + " "
              + STYLE.quote(Numbers.quote(last.getValue())) + " (" + age + " days old)"));
        }
      }
      if (security.getFeed() == null || QuoteFeed.MANUAL.equals(security.getFeed())) {
        findings.add(new Finding(Kind.NO_LIVE_QUOTE, name,
            "feed " + (security.getFeed() == null ? "none" : security.getFeed())));
      } else {
        heldWithFeed.add(security);
      }
      if (security.getIsin() == null || security.getIsin().isBlank()) {
        findings.add(new Finding(Kind.NO_ISIN, name, "held security without ISIN"));
      }
    }
    final var portfolios = client.getPortfolios().stream().filter(p -> owners.test(p.getName())).toList();
    for (final var security : traded(portfolios, asOf)) {
      quoteHistory(security, positions(portfolios, security, asOf), asOf, limits, findings);
    }
    CrossEntries.mismatches(client).forEach(m -> findings.add(new Finding(Kind.CROSS_ENTRY, m.owner(), m.describe())));
    return new Result(List.copyOf(findings), List.copyOf(heldWithFeed));
  }

  /** Securities with a transaction on or before {@code asOf} in one of {@code portfolios}, in file order. */
  private static List<Security> traded(final List<Portfolio> portfolios, final LocalDate asOf) {
    final var securities = new LinkedHashSet<Security>();
    portfolios.forEach(p -> p.getTransactions().stream()
        .filter(t -> !t.getDateTime().toLocalDate().isAfter(asOf))
        .forEach(t -> securities.add(t.getSecurity())));
    return List.copyOf(securities);
  }

  /** Shares of {@code security} held in {@code portfolios} after each transaction date up to {@code asOf}. */
  private static NavigableMap<LocalDate, Long> positions(final List<Portfolio> portfolios, final Security security,
      final LocalDate asOf) {
    final var deltas = new TreeMap<LocalDate, Long>();
    portfolios.forEach(p -> p.getTransactions().stream()
        .filter(t -> t.getSecurity() == security && !t.getDateTime().toLocalDate().isAfter(asOf))
        .forEach(t -> deltas.merge(t.getDateTime().toLocalDate(),
            t.getType().isPurchase() ? t.getShares() : -t.getShares(), Long::sum)));
    final var positions = new TreeMap<LocalDate, Long>();
    var shares = 0L;
    for (final var e : deltas.entrySet()) {
      shares += e.getValue();
      positions.put(e.getKey(), shares);
    }
    return positions;
  }

  /** Number of days from {@code from} (inclusive) to {@code to} (exclusive) with an open position. */
  private static long heldDays(final NavigableMap<LocalDate, Long> positions, final LocalDate from,
      final LocalDate to) {
    var days = 0L;
    var start = from;
    var held = Optional.ofNullable(positions.floorEntry(from)).map(e -> e.getValue() > 0).orElse(false);
    for (final var e : positions.subMap(from, false, to, false).entrySet()) {
      if (held) {
        days += ChronoUnit.DAYS.between(start, e.getKey());
      }
      start = e.getKey();
      held = e.getValue() > 0;
    }
    return held ? days + ChronoUnit.DAYS.between(start, to) : days;
  }

  /**
   * Sanity of the stored quotes: dates outside 1900..asOf, jumps beyond {@code maxJump} between consecutive quotes
   * not explained by a stock split event in between, and gaps with more than {@code maxGapDays} days held. Jumps and
   * gaps
   * are looked for among the quotes with a plausible date only.
   */
  private static void quoteHistory(final Security security, final NavigableMap<LocalDate, Long> positions,
      final LocalDate asOf, final Limits limits, final List<Finding> findings) {
    final var name = Labels.security(security);
    final var badDates = security.getPrices().stream()
        .filter(p -> p.getDate().isBefore(FIRST_VALID_DATE) || p.getDate().isAfter(asOf))
        .toList();
    if (!badDates.isEmpty()) {
      findings.add(new Finding(Kind.QUOTE_DATE, name, badDates.size() + " quotes dated before " + FIRST_VALID_DATE
          + " or after " + asOf + ": first " + quote(badDates.getFirst()) + ", last " + quote(badDates.getLast())));
    }

    final var quotes = security.getPrices().stream()
        .filter(p -> !p.getDate().isBefore(FIRST_VALID_DATE) && !p.getDate().isAfter(asOf))
        .toList();
    final var splits = security.getEvents().stream()
        .filter(e -> e.getType() == SecurityEvent.Type.STOCK_SPLIT && e.getDate() != null)
        .map(SecurityEvent::getDate)
        .toList();
    final var jumps = new ArrayList<String>();
    final var gaps = new ArrayList<String>();
    for (var i = 1; i < quotes.size(); i++) {
      final var before = quotes.get(i - 1);
      final var after = quotes.get(i);
      final var split = splits.stream()
          .anyMatch(d -> d.isAfter(before.getDate()) && !d.isAfter(after.getDate()));
      if (!split && isJump(before.getValue(), after.getValue(), limits.maxJump())) {
        final var next = i + 1 < quotes.size() ? quotes.get(i + 1) : null;
        jumps.add(range(before, after) + splitHint(security, before, after, next, limits.maxJump()));
      }
      final var days = ChronoUnit.DAYS.between(before.getDate(), after.getDate());
      if (days > limits.maxGapDays()
          && heldDays(positions, before.getDate(), after.getDate()) > limits.maxGapDays()) {
        gaps.add(range(before, after) + " (" + days + " days)");
      }
    }
    if (!jumps.isEmpty()) {
      findings.add(new Finding(Kind.QUOTE_JUMP, name, summary(jumps, "jump",
          "over x" + limits.maxJump().stripTrailingZeros().toPlainString() + " without a split")));
    }
    if (!gaps.isEmpty()) {
      findings.add(new Finding(Kind.QUOTE_GAP, name, summary(gaps, "gap",
          "over " + limits.maxGapDays() + " days while held")));
    }
  }

  /**
   * {@code " (looks like a 100:1 split: <Split row>)"} when the jump is close to a usual split ratio and the next quote
   * does not jump back, else empty.
   */
  private static String splitHint(final Security security, final SecurityPrice before, final SecurityPrice after,
      final SecurityPrice next, final BigDecimal maxJump) {
    if (before.getValue() <= 0 || after.getValue() <= 0
        || next != null && isJump(after.getValue(), next.getValue(), maxJump)) {
      return "";
    }
    final var factor = (double) before.getValue() / after.getValue();
    final var forward = factor >= 1;
    final var size = forward ? factor : 1 / factor;
    return SPLIT_RATIOS.stream()
        .filter(r -> Math.abs(Math.log(size / r)) < Math.log(SPLIT_TOLERANCE))
        .findFirst()
        .map(r -> {
          final var ratio = forward ? r + ":1" : "1:" + r;
          final var row = new HashMap<String, String>();
          row.put(ChangeCsv.TYPE, ChangeType.SPLIT.label());
          row.put(ChangeCsv.DATE, after.getDate().toString());
          if (security.getIsin() != null && !security.getIsin().isBlank()) {
            row.put(ChangeCsv.ISIN, security.getIsin().strip());
          } else {
            row.put(ChangeCsv.SECURITY_NAME, Labels.security(security));
          }
          row.put(ChangeCsv.VALUE, ratio);
          return " (looks like a " + ratio + " split: " + ChangeCsv.line(row) + ")";
        })
        .orElse("");
  }

  /** Whether {@code after} is more than {@code factor} times {@code before}, or less than its 1/factor-th. */
  private static boolean isJump(final long before, final long after, final BigDecimal factor) {
    if (before <= 0 || after <= 0) {
      return before != after;
    }
    final var b = BigDecimal.valueOf(before);
    final var a = BigDecimal.valueOf(after);
    return a.compareTo(b.multiply(factor)) > 0 || b.compareTo(a.multiply(factor)) > 0;
  }

  /** {@code date value}. */
  private static String quote(final SecurityPrice p) {
    return p.getDate() + " " + STYLE.quote(Numbers.quote(p.getValue()));
  }

  /** {@code date value -> date value}. */
  private static String range(final SecurityPrice first, final SecurityPrice last) {
    return quote(first) + " -> " + quote(last);
  }

  /** {@code n jumps <qualifier>: a; b; c}, or {@code …: first a, last z} beyond {@link #MAX_LISTED} items. */
  private static String summary(final List<String> items, final String noun, final String qualifier) {
    final var head = items.size() + " " + noun + (items.size() == 1 ? "" : "s") + " " + qualifier + ": ";
    return items.size() <= MAX_LISTED
        ? head + String.join("; ", items)
        : head + "first " + items.getFirst() + ", last " + items.getLast();
  }

  /** The newest of the last stored quote and the latest quote, on or before {@code asOf}. */
  private static SecurityPrice lastQuote(final Security security, final LocalDate asOf) {
    final var stored = Valuation.quoteOnOrBefore(security, asOf).orElse(null);
    final var latest = security.getLatest();
    final var latestUsable = latest != null && latest.getDate() != null && !latest.getDate().isAfter(asOf);
    return latestUsable && (stored == null || latest.getDate().isAfter(stored.getDate())) ? latest : stored;
  }

  /** Balance after each transaction date (PP snapshot): first negative date and the minimum. */
  private static void negativeCash(final Account account, final CurrencyConverter converter, final LocalDate asOf,
      final long minNegative, final List<Finding> findings) {
    record Balance(LocalDate date, long cents) {}
    final var balances = account.getTransactions().stream()
        .map(t -> t.getDateTime().toLocalDate())
        .filter(d -> !d.isAfter(asOf))
        .distinct()
        .sorted()
        .map(d -> new Balance(d, AccountSnapshot.create(account, converter, d).getUnconvertedFunds().getAmount()))
        .toList();
    final var firstNegative = balances.stream().filter(b -> b.cents() < 0).findFirst();
    if (firstNegative.isEmpty()) {
      return;
    }
    final var min = balances.stream().min(Comparator.comparingLong(Balance::cents)).orElseThrow();
    if (min.cents() >= -minNegative) {
      return;
    }
    final var now = AccountSnapshot.create(account, converter, asOf).getUnconvertedFunds().getAmount();
    findings.add(new Finding(Kind.NEGATIVE_CASH, account.getName(), "first negative " + firstNegative.get().date()
        + ", min " + STYLE.money(Numbers.amount(min.cents())) + " on " + min.date() + ", balance "
        + STYLE.money(Numbers.amount(now)) + " on " + asOf));
  }

  /** Running share count per security, all transactions of a day applied together. */
  private static void negativeShares(final Portfolio portfolio, final LocalDate asOf, final List<Finding> findings) {
    final var byDate = new TreeMap<LocalDate, List<PortfolioTransaction>>();
    portfolio.getTransactions().stream()
        .filter(t -> !t.getDateTime().toLocalDate().isAfter(asOf))
        .forEach(t -> byDate.computeIfAbsent(t.getDateTime().toLocalDate(), d -> new ArrayList<>()).add(t));
    final var position = new HashMap<Security, Long>();
    final var reported = new LinkedHashMap<Security, String>();
    byDate.forEach((date, transactions) -> {
      transactions.forEach(t -> position.merge(t.getSecurity(),
          t.getType().isPurchase() ? t.getShares() : -t.getShares(), Long::sum));
      position.forEach((security, shares) -> {
        if (shares < 0) {
          reported.putIfAbsent(security,
              "negative from " + date + " (" + STYLE.shares(Numbers.shares(shares)) + " shares)");
        }
      });
    });
    reported.forEach((security, detail) -> findings.add(
        new Finding(Kind.NEGATIVE_SHARES, portfolio.getName() + " / " + Labels.security(security), detail)));
  }

  /** Prints one aligned line per finding plus a summary line. */
  public static void print(final List<Finding> findings, final LocalDate asOf, final PrintStream out) {
    final var table = TextTable.create().left("kind").left("subject").left("detail");
    findings.forEach(f -> table.row(f.kind().label(), f.subject(), f.detail()));
    table.print(out, false);
    out.println(findings.isEmpty()
        ? "check OK (as of " + asOf + ")"
        : findings.size() + " findings (as of " + asOf + ")");
  }
}
