// SPDX-License-Identifier: Apache-2.0
package ppcli.changes;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongConsumer;
import java.util.stream.Stream;
import name.abuchen.portfolio.model.Account;
import name.abuchen.portfolio.model.AccountTransaction;
import name.abuchen.portfolio.model.AccountTransferEntry;
import name.abuchen.portfolio.model.BuySellEntry;
import name.abuchen.portfolio.model.Classification;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.ConfigurationSet;
import name.abuchen.portfolio.model.InvestmentVehicle;
import name.abuchen.portfolio.model.Portfolio;
import name.abuchen.portfolio.model.PortfolioTransaction;
import name.abuchen.portfolio.model.PortfolioTransferEntry;
import name.abuchen.portfolio.model.Security;
import name.abuchen.portfolio.model.SecurityEvent;
import name.abuchen.portfolio.model.SecurityPrice;
import name.abuchen.portfolio.model.Transaction;
import name.abuchen.portfolio.model.TransactionOwner;
import name.abuchen.portfolio.model.TransactionPair;
import name.abuchen.portfolio.money.CurrencyUnit;
import name.abuchen.portfolio.money.Money;
import name.abuchen.portfolio.online.Factory;
import name.abuchen.portfolio.online.QuoteFeed;
import ppcli.cli.CliException;
import ppcli.output.NumberStyle;
import ppcli.output.Numbers;
import ppcli.portfolio.AccountAttributes;
import ppcli.portfolio.Filters;
import ppcli.portfolio.Labels;
import ppcli.portfolio.Resolver;
import ppcli.portfolio.SecurityAttributes;
import ppcli.portfolio.Taxonomies;
import ppcli.portfolio.Valuation;

/**
 * Applies the rows of a changes CSV to a {@link Client} in memory: first the {@code Account} and {@code Portfolio}
 * rows, then all others, each filter in file order (so a {@code Security} row can be used by later rows, and one CSV
 * can open an account and fill it). Any invalid row aborts with its line number; the caller saves only when every
 * row applied.
 */
public final class ChangeApplier {
  private static final Set<AccountTransaction.Type> SECURITY_ALLOWED = Set.of(AccountTransaction.Type.DIVIDENDS,
      AccountTransaction.Type.FEES, AccountTransaction.Type.FEES_REFUND, AccountTransaction.Type.TAXES,
      AccountTransaction.Type.TAX_REFUND);
  private static final Set<AccountTransaction.Type> UNITS_ALLOWED =
      Set.of(AccountTransaction.Type.DIVIDENDS, AccountTransaction.Type.INTEREST);
  private static final NumberStyle STYLE = NumberStyle.DEFAULT;
  /** A {@code DeleteQuote} row lists the removed quotes one by one up to this count, else a summary. */
  private static final int MAX_LISTED_QUOTES = 20;

  private final Client client;
  private final Options options;
  private final Set<DuplicateKey> existing = new HashSet<>();
  private final Set<String> touched = new LinkedHashSet<>();
  private final List<String> log = new ArrayList<>();

  /**
   * Options of {@code pp apply}.
   *
   * @param allowDuplicates skip the duplicate guard
   * @param currency currency of new securities without one in the Note column (null: client base currency)
   */
  public record Options(boolean allowDuplicates, String currency) {}

  /**
   * Outcome of applying all rows.
   *
   * @param log one human-readable line per change ({@code +} added, {@code ~} changed, {@code -} deleted)
   * @param touched names of the accounts and portfolios that changed
   * @param lastDate latest date found in the rows
   */
  public record Result(List<String> log, Set<String> touched, Optional<LocalDate> lastDate) {}

  /** Identity of a transaction for the duplicate guard. */
  private record DuplicateKey(String owner, LocalDate date, String type, String security, long shares, long amount) {
    static DuplicateKey of(final TransactionOwner<?> owner, final Transaction t) {
      return new DuplicateKey(owner.getUUID(), t.getDateTime().toLocalDate(), Labels.type(t),
          t.getSecurity() == null ? "" : t.getSecurity().getUUID(), t.getShares(), t.getAmount());
    }
  }

  /** Requested changes of an {@code Edit} row; null components stay unchanged. */
  private record Patch(LocalDateTime dateTime, Long amount, Long shares, String note) {
    boolean isEmpty() {
      return dateTime == null && amount == null && shares == null && note == null;
    }

    void applyTo(final Consumer<LocalDateTime> setDate, final LongConsumer setAmount, final LongConsumer setShares,
        final Consumer<String> setNote) {
      if (dateTime != null) {
        setDate.accept(dateTime);
      }
      if (amount != null) {
        setAmount.accept(amount);
      }
      if (shares != null) {
        setShares.accept(shares);
      }
      if (note != null) {
        setNote.accept(note);
      }
    }
  }

  /** An applier for {@code client}; the duplicate guard compares with the transactions present now. */
  public ChangeApplier(final Client client, final Options options) {
    this.client = client;
    this.options = options;
    client.getAllTransactions().forEach(p -> existing.add(DuplicateKey.of(p.getOwner(), p.getTransaction())));
  }

  /**
   * Applies the {@code Account} and {@code Portfolio} rows, then every other row, each in file order.
   *
   * @param fileName CSV file name, for error messages
   * @throws CliException (abort) naming the file, line and type of the first invalid row
   */
  public Result applyAll(final String fileName, final List<ChangeRow> rows) {
    final var accountsFirst = Stream.concat(rows.stream().filter(ChangeApplier::opensAccount),
        rows.stream().filter(r -> !opensAccount(r))).toList();
    for (final var row : accountsFirst) {
      try {
        log.add(apply(row));
      } catch (final CliException e) {
        throw CliException.abort(location(fileName, row) + e.getMessage());
      } catch (final RuntimeException e) {
        throw CliException.abort(location(fileName, row) + e);
      }
    }
    final var lastDate = rows.stream()
        .filter(r -> r.has(ChangeCsv.DATE))
        .map(ChangeApplier::date)
        .max(Comparator.naturalOrder());
    return new Result(List.copyOf(log), Set.copyOf(touched), lastDate);
  }

  private static boolean opensAccount(final ChangeRow row) {
    return ChangeType.fromLabel(row.get(ChangeCsv.TYPE)).map(ChangeType::opensAccount).orElse(false);
  }

  private static String location(final String fileName, final ChangeRow row) {
    return fileName + " line " + row.line() + " (" + row.get(ChangeCsv.TYPE) + "): ";
  }

  /** Applies one row and returns its log line. */
  String apply(final ChangeRow row) {
    final var label = row.require(ChangeCsv.TYPE);
    final var type = ChangeType.fromLabel(label)
        .orElseThrow(() -> CliException.abort("unknown Type '" + label + "'"));
    return switch (type) {
      case BUY, SELL -> buySell(row, type == ChangeType.BUY);
      case DEPOSIT, REMOVAL, INTEREST, FEES, TAXES, FEE_REFUND, TAX_REFUND, DIVIDEND ->
          accountTransaction(row, type.accountType().orElseThrow());
      case DELIVERY_IN, DELIVERY_OUT -> delivery(row, type == ChangeType.DELIVERY_IN);
      case TRANSFER_CASH -> transferCash(row);
      case TRANSFER_SECURITY -> transferSecurity(row);
      case ACCOUNT -> newAccount(row);
      case PORTFOLIO -> newPortfolio(row);
      case SET_ACCOUNT -> setAccount(row);
      case FILTER -> newFilter(row);
      case SET_FILTER -> setFilter(row);
      case QUOTE -> quote(row);
      case DELETE_QUOTE -> deleteQuote(row);
      case SPLIT -> split(row);
      case SECURITY -> newSecurity(row);
      case SET_SECURITY -> setSecurity(row);
      case SET_CLASSIFICATION -> setClassification(row);
      case EDIT -> edit(row);
      case DELETE -> delete(row);
    };
  }

  // ---------------------------------------------------------------- transaction rows

  private String buySell(final ChangeRow row, final boolean buy) {
    final var portfolio = Resolver.portfolio(client, row.require(ChangeCsv.OWNER));
    final var account = row.has(ChangeCsv.CASH_ACCOUNT)
        ? Resolver.account(client, row.get(ChangeCsv.CASH_ACCOUNT))
        : Optional.ofNullable(portfolio.getReferenceAccount()).orElseThrow(() -> CliException.abort("no "
            + row.column(ChangeCsv.CASH_ACCOUNT) + " and '" + portfolio.getName() + "' has no reference account"));
    final var security = security(row);
    final var currency = account.getCurrencyCode();
    requireCurrency(security, currency);
    final var entry = new BuySellEntry(portfolio, account);
    entry.setType(buy ? PortfolioTransaction.Type.BUY : PortfolioTransaction.Type.SELL);
    entry.setDate(date(row).atStartOfDay());
    entry.setSecurity(security);
    entry.setShares(Decimals.shares(row.require(ChangeCsv.SHARES)));
    entry.setCurrencyCode(currency);
    entry.setAmount(Decimals.amount(row.require(ChangeCsv.VALUE)));
    entry.setNote(row.note());
    addUnits(row, entry.getPortfolioTransaction(), currency);
    guardDuplicate(portfolio, entry.getPortfolioTransaction());
    entry.insert();
    touch(portfolio.getName(), account.getName());
    return "+ " + describe(portfolio, entry.getPortfolioTransaction()) + " x:" + account.getName();
  }

  private String accountTransaction(final ChangeRow row, final AccountTransaction.Type type) {
    final var account = Resolver.account(client, row.require(ChangeCsv.OWNER));
    final var currency = account.getCurrencyCode();
    final var t = new AccountTransaction(type);
    t.setDateTime(date(row).atStartOfDay());
    t.setCurrencyCode(currency);
    t.setAmount(Decimals.amount(row.require(ChangeCsv.VALUE)));
    t.setNote(row.note());
    if (type == AccountTransaction.Type.DIVIDENDS && !row.hasSecurity()) {
      throw CliException.abort("Dividend needs a security");
    }
    if (row.hasSecurity()) {
      if (!SECURITY_ALLOWED.contains(type)) {
        throw CliException.abort(row.get(ChangeCsv.TYPE) + " cannot reference a security");
      }
      t.setSecurity(security(row));
      if (row.has(ChangeCsv.SHARES)) {
        t.setShares(Decimals.shares(row.get(ChangeCsv.SHARES)));
      }
    } else if (row.has(ChangeCsv.SHARES)) {
      throw CliException.abort("Shares given without a security");
    }
    if (UNITS_ALLOWED.contains(type)) {
      addUnits(row, t, currency);
    } else {
      rejectUnits(row);
    }
    guardDuplicate(account, t);
    account.addTransaction(t);
    touch(account.getName());
    return "+ " + describe(account, t);
  }

  private String delivery(final ChangeRow row, final boolean inbound) {
    final var portfolio = Resolver.portfolio(client, row.require(ChangeCsv.OWNER));
    final var security = security(row);
    final var currency = currencyOf(portfolio);
    requireCurrency(security, currency);
    final var t = new PortfolioTransaction();
    t.setType(inbound ? PortfolioTransaction.Type.DELIVERY_INBOUND : PortfolioTransaction.Type.DELIVERY_OUTBOUND);
    t.setDateTime(date(row).atStartOfDay());
    t.setSecurity(security);
    t.setShares(Decimals.shares(row.require(ChangeCsv.SHARES)));
    t.setCurrencyCode(currency);
    t.setAmount(Decimals.amount(row.require(ChangeCsv.VALUE)));
    t.setNote(row.note());
    addUnits(row, t, currency);
    guardDuplicate(portfolio, t);
    portfolio.addTransaction(t);
    touch(portfolio.getName());
    return "+ " + describe(portfolio, t);
  }

  private String transferCash(final ChangeRow row) {
    final var from = Resolver.account(client, row.require(ChangeCsv.OWNER));
    final var to = Resolver.account(client, row.require(ChangeCsv.TARGET));
    if (from == to) {
      throw CliException.abort(row.column(ChangeCsv.OWNER) + " and " + row.column(ChangeCsv.TARGET)
          + " are the same deposit account");
    }
    if (!from.getCurrencyCode().equals(to.getCurrencyCode())) {
      throw CliException.abort("accounts have different currencies (" + from.getCurrencyCode() + "/"
          + to.getCurrencyCode() + "), forex transfers are not supported");
    }
    rejectUnits(row);
    final var entry = new AccountTransferEntry(from, to);
    entry.setDate(date(row).atStartOfDay());
    entry.setCurrencyCode(from.getCurrencyCode());
    entry.setAmount(Decimals.amount(row.require(ChangeCsv.VALUE)));
    entry.setNote(row.note());
    guardDuplicate(from, entry.getSourceTransaction());
    entry.insert();
    touch(from.getName(), to.getName());
    return "+ " + describe(from, entry.getSourceTransaction()) + " x:" + to.getName();
  }

  private String transferSecurity(final ChangeRow row) {
    final var from = Resolver.portfolio(client, row.require(ChangeCsv.OWNER));
    final var to = Resolver.portfolio(client, row.require(ChangeCsv.TARGET));
    if (from == to) {
      throw CliException.abort(row.column(ChangeCsv.OWNER) + " and " + row.column(ChangeCsv.TARGET)
          + " are the same securities account");
    }
    rejectUnits(row);
    final var entry = new PortfolioTransferEntry(from, to);
    entry.setDate(date(row).atStartOfDay());
    entry.setSecurity(security(row));
    entry.setShares(Decimals.shares(row.require(ChangeCsv.SHARES)));
    entry.setCurrencyCode(currencyOf(from));
    entry.setAmount(Decimals.amount(row.require(ChangeCsv.VALUE)));
    entry.setNote(row.note());
    guardDuplicate(from, entry.getSourceTransaction());
    entry.insert();
    touch(from.getName(), to.getName());
    return "+ " + describe(from, entry.getSourceTransaction()) + " x:" + to.getName();
  }

  // ---------------------------------------------------------------- accounts

  /** Creates a deposit account named {@code Owner}, in the currency given in {@code Note} (default: base currency). */
  private String newAccount(final ChangeRow row) {
    rejectColumns(row, ChangeCsv.CASH_ACCOUNT, ChangeCsv.DATE, ChangeCsv.SECURITY_NAME, ChangeCsv.ISIN,
        ChangeCsv.TICKER_SYMBOL, ChangeCsv.SHARES, ChangeCsv.VALUE, ChangeCsv.FEES, ChangeCsv.TAXES,
        ChangeCsv.QUOTE_FEED, ChangeCsv.TARGET);
    final var name = newOwnerName(row);
    final var currency = row.has(ChangeCsv.NOTE) ? row.get(ChangeCsv.NOTE) : client.getBaseCurrency();
    if (!currency.matches("[A-Z]{3}") || CurrencyUnit.getInstance(currency) == null) {
      throw CliException.abort("unknown currency '" + currency + "' in Note (3-letter code such as EUR)");
    }
    final var account = new Account(name);
    account.setCurrencyCode(currency);
    client.addAccount(account);
    touch(name);
    return "+ deposit account " + name + " " + currency;
  }

  /** Creates a securities account named {@code Owner} whose reference account is {@code Cash}. */
  private String newPortfolio(final ChangeRow row) {
    rejectColumns(row, ChangeCsv.DATE, ChangeCsv.SECURITY_NAME, ChangeCsv.ISIN, ChangeCsv.TICKER_SYMBOL,
        ChangeCsv.SHARES, ChangeCsv.VALUE, ChangeCsv.FEES, ChangeCsv.TAXES, ChangeCsv.NOTE, ChangeCsv.QUOTE_FEED,
        ChangeCsv.TARGET);
    final var name = newOwnerName(row);
    final var reference = Resolver.account(client, row.require(ChangeCsv.CASH_ACCOUNT));
    final var portfolio = new Portfolio(name);
    portfolio.setReferenceAccount(reference);
    client.addPortfolio(portfolio);
    touch(name);
    return "+ securities account " + name + " reference account=" + reference.getName();
  }

  /** The trimmed {@code Owner} name, which no account or securities account may use yet. */
  private String newOwnerName(final ChangeRow row) {
    final var name = row.require(ChangeCsv.OWNER);
    Stream.concat(client.getAccounts().stream().map(Account::getName),
            client.getPortfolios().stream().map(Portfolio::getName))
        .filter(other -> name.equals(Labels.orEmpty(other).strip()))
        .findFirst()
        .ifPresent(other -> {
          throw CliException.abort("name '" + name + "' is already used by an account or securities account");
        });
    return name;
  }

  // ---------------------------------------------------------------- filters

  /**
   * Sets attributes of the deposit or securities account named {@code Owner}: {@code Target} =
   * {@code contractFee=0.6%} (a yearly rate on its value, read by {@code pp ter}); an empty value clears it.
   */
  private String setAccount(final ChangeRow row) {
    rejectColumns(row, ChangeCsv.CASH_ACCOUNT, ChangeCsv.DATE, ChangeCsv.SECURITY_NAME, ChangeCsv.ISIN,
        ChangeCsv.TICKER_SYMBOL, ChangeCsv.SHARES, ChangeCsv.VALUE, ChangeCsv.FEES, ChangeCsv.TAXES, ChangeCsv.NOTE,
        ChangeCsv.QUOTE_FEED);
    final var owner = Resolver.owner(client, row.require(ChangeCsv.OWNER));
    final var keys = keyValues(row.require(ChangeCsv.TARGET),
        List.of(AccountAttributes.CONTRACT_FEE.toLowerCase(Locale.ROOT)));
    if (keys.isEmpty()) {
      throw CliException.abort("Target must be " + AccountAttributes.CONTRACT_FEE + "=0.6% (empty to clear)");
    }
    final var value = keys.values().iterator().next();
    final var change = AccountAttributes.setContractFee(client, owner, value.isEmpty() ? null : value);
    final var text = Labels.ownerKind(owner).toLowerCase(Locale.ROOT) + " " + Labels.owner(owner).strip() + ": "
        + AccountAttributes.CONTRACT_FEE + " ";
    return change.before().equals(change.after()) ? "  " + text + change.after() + " (unchanged)"
        : "~ " + text + change.before() + " -> " + change.after();
  }

  /**
   * Creates a filter (PP client filter) named {@code Owner} whose members are the accounts and securities accounts
   * listed in {@code Target} ({@code name;name}), placed after the filter named by {@code Note} = {@code after=name},
   * or last.
   */
  private String newFilter(final ChangeRow row) {
    rejectColumns(row, ChangeCsv.CASH_ACCOUNT, ChangeCsv.DATE, ChangeCsv.SECURITY_NAME, ChangeCsv.ISIN,
        ChangeCsv.TICKER_SYMBOL, ChangeCsv.SHARES, ChangeCsv.VALUE, ChangeCsv.FEES, ChangeCsv.TAXES,
        ChangeCsv.QUOTE_FEED);
    final var name = row.require(ChangeCsv.OWNER);
    if (!Filters.named(client, name).isEmpty()) {
      throw CliException.abort("filter '" + name + "' already exists");
    }
    final var members = owners(memberNames(row.require(ChangeCsv.TARGET)));
    if (members.isEmpty()) {
      throw CliException.abort("Target lists no account (name;name)");
    }
    final var definitions = Filters.definitions(client);
    var index = (int) definitions.getConfigurations().count();
    var position = "";
    if (row.has(ChangeCsv.NOTE)) {
      final var note = row.get(ChangeCsv.NOTE);
      if (!note.toLowerCase(Locale.ROOT).startsWith("after=")) {
        throw CliException.abort("Note must be after=<filter name>, got '" + note + "'");
      }
      final var after = Resolver.filter(client, note.substring("after=".length()));
      index = definitions.indexOf(after) + 1;
      position = " (after " + after.getName().strip() + ")";
    }
    final var data = String.join(",", members.stream().map(TransactionOwner::getUUID).toList());
    definitions.add(index, new ConfigurationSet.Configuration(UUID.randomUUID().toString(), name, data));
    return "+ filter " + name + ": " + names(members) + position;
  }

  /**
   * Edits the members of the filter named {@code Owner}: {@code Target} = {@code add=name;name;remove=name;name}. A
   * member to add must not be in the filter yet, a member to remove must be in it. Weights of the other members are
   * kept.
   */
  private String setFilter(final ChangeRow row) {
    rejectColumns(row, ChangeCsv.CASH_ACCOUNT, ChangeCsv.DATE, ChangeCsv.SECURITY_NAME, ChangeCsv.ISIN,
        ChangeCsv.TICKER_SYMBOL, ChangeCsv.SHARES, ChangeCsv.VALUE, ChangeCsv.FEES, ChangeCsv.TAXES, ChangeCsv.NOTE,
        ChangeCsv.QUOTE_FEED);
    final var filter = Resolver.filter(client, row.require(ChangeCsv.OWNER));
    final var toAdd = new ArrayList<String>();
    final var toRemove = new ArrayList<String>();
    List<String> current = null;
    for (final var part : row.require(ChangeCsv.TARGET).split(";")) {
      var name = part.strip();
      final var key = name.toLowerCase(Locale.ROOT);
      if (key.startsWith("add=")) {
        current = toAdd;
        name = name.substring("add=".length()).strip();
      } else if (key.startsWith("remove=")) {
        current = toRemove;
        name = name.substring("remove=".length()).strip();
      }
      if (current == null) {
        throw CliException.abort("Target must be add=name;name;remove=name;name, got '" + part.strip() + "'");
      }
      if (!name.isEmpty()) {
        current.add(name);
      }
    }
    if (toAdd.isEmpty() && toRemove.isEmpty()) {
      throw CliException.abort("SetFilter changes nothing (give add=name;name and/or remove=name;name)");
    }
    // Resolved together, so a name both added and removed aborts as listed twice.
    final var all = owners(Stream.concat(toAdd.stream(), toRemove.stream()).toList());
    final var added = all.subList(0, toAdd.size());
    final var removed = all.subList(toAdd.size(), all.size());
    final var entries = new ArrayList<>(Filters.entries(filter));
    final var uuids = entries.stream().map(Filters::uuid).toList();
    final var changes = new ArrayList<String>();
    for (final var owner : removed) {
      if (!uuids.contains(owner.getUUID())) {
        throw CliException.abort("'" + Labels.owner(owner).strip() + "' is not in filter '" + filter.getName().strip()
            + "'");
      }
      entries.removeIf(e -> Filters.uuid(e).equals(owner.getUUID()));
      changes.add("- " + Labels.owner(owner).strip());
    }
    for (final var owner : added) {
      if (uuids.contains(owner.getUUID())) {
        throw CliException.abort("'" + Labels.owner(owner).strip() + "' is already in filter '"
            + filter.getName().strip() + "'");
      }
      entries.add(owner.getUUID());
      changes.add("+ " + Labels.owner(owner).strip());
    }
    if (entries.isEmpty()) {
      throw CliException.abort("filter '" + filter.getName().strip() + "' would have no member left (PP hides it)");
    }
    filter.setData(String.join(",", entries));
    return "~ filter " + filter.getName().strip() + ": " + String.join(", ", changes);
  }

  /** Splits {@code name;name} into trimmed names. */
  private static List<String> memberNames(final String list) {
    return Arrays.stream(list.split(";")).map(String::strip).filter(n -> !n.isEmpty()).toList();
  }

  /** Resolves each name to exactly one account or securities account; a name listed twice aborts. */
  private List<TransactionOwner<?>> owners(final List<String> names) {
    final var owners = new ArrayList<TransactionOwner<?>>();
    for (final var name : names) {
      final var owner = Resolver.owner(client, name);
      if (owners.contains(owner)) {
        throw CliException.abort("'" + name + "' is listed twice");
      }
      owners.add(owner);
    }
    return owners;
  }

  private static String names(final List<TransactionOwner<?>> owners) {
    return String.join(", ", owners.stream().map(o -> Labels.owner(o).strip()).toList());
  }

  // ---------------------------------------------------------------- securities and quotes

  private String quote(final ChangeRow row) {
    final var security = security(row);
    final var date = date(row);
    final var value = Decimals.quote(row.require(ChangeCsv.VALUE));
    final var old = Valuation.storedQuote(security, date);
    old.ifPresent(security::removePrice);
    security.addPrice(new SecurityPrice(date, value));
    final var text = Labels.security(security) + " " + date + " " + STYLE.quote(Numbers.quote(value));
    return old.map(o -> "~ quote " + text + " (was " + STYLE.quote(Numbers.quote(o.getValue())) + ")")
        .orElse("+ quote " + text);
  }

  /**
   * Removes the stored quotes of a security at {@code Date}, or within the inclusive range {@code Target} =
   * {@code from=yyyy-mm-dd;to=yyyy-mm-dd} (either bound may be omitted). A single date must match a stored quote; a
   * range may match none. The latest quote is left alone.
   */
  private String deleteQuote(final ChangeRow row) {
    rejectColumns(row, ChangeCsv.OWNER, ChangeCsv.CASH_ACCOUNT, ChangeCsv.SHARES, ChangeCsv.VALUE, ChangeCsv.FEES,
        ChangeCsv.TAXES, ChangeCsv.QUOTE_FEED);
    if (row.has(ChangeCsv.DATE) == row.has(ChangeCsv.TARGET)) {
      throw CliException.abort("give either Date or Target = from=yyyy-mm-dd;to=yyyy-mm-dd");
    }
    final var security = security(row);
    final var name = Labels.security(security);
    if (row.has(ChangeCsv.DATE)) {
      final var date = date(row);
      final var quote = Valuation.storedQuote(security, date)
          .orElseThrow(() -> CliException.abort("'" + name + "' has no quote on " + date));
      security.removePrice(quote);
      return "- quote " + name + " " + date + " " + STYLE.quote(Numbers.quote(quote.getValue()));
    }
    final var range = dateRange(row.get(ChangeCsv.TARGET));
    final var quotes = security.getPrices().stream()
        .filter(p -> !p.getDate().isBefore(range.from()) && !p.getDate().isAfter(range.to()))
        .toList();
    quotes.forEach(security::removePrice);
    final var text = name + " " + range.label();
    if (quotes.isEmpty()) {
      return "  quote " + text + ": no quote to delete";
    }
    if (quotes.size() <= MAX_LISTED_QUOTES) {
      return String.join("\n", quotes.stream()
          .map(p -> "- quote " + name + " " + p.getDate() + " " + STYLE.quote(Numbers.quote(p.getValue())))
          .toList());
    }
    final var first = quotes.getFirst();
    final var last = quotes.getLast();
    return "- quote " + text + ": " + quotes.size() + " rows, first " + first.getDate() + " "
        + STYLE.quote(Numbers.quote(first.getValue())) + ", last " + last.getDate() + " "
        + STYLE.quote(Numbers.quote(last.getValue()));
  }

  /** An inclusive date range; open bounds are {@link LocalDate#MIN} / {@link LocalDate#MAX}. */
  private record DateRange(LocalDate from, LocalDate to) {
    String label() {
      return (from.equals(LocalDate.MIN) ? "" : from.toString()) + ".." + (to.equals(LocalDate.MAX) ? "" : to);
    }
  }

  /** Parses {@code from=yyyy-mm-dd;to=yyyy-mm-dd}, at least one bound. */
  private static DateRange dateRange(final String target) {
    var from = LocalDate.MIN;
    var to = LocalDate.MAX;
    for (final var pair : target.split(";")) {
      if (pair.isBlank()) {
        continue;
      }
      final var eq = pair.indexOf('=');
      if (eq < 0) {
        throw CliException.abort("Target must be from=yyyy-mm-dd;to=yyyy-mm-dd, got '" + pair + "'");
      }
      final var key = pair.substring(0, eq).strip().toLowerCase(Locale.ROOT);
      final var value = parseDate(pair.substring(eq + 1));
      switch (key) {
        case "from" -> from = value;
        case "to" -> to = value;
        default -> throw CliException.abort("unknown key '" + key + "' (from, to)");
      }
    }
    if (from.equals(LocalDate.MIN) && to.equals(LocalDate.MAX)) {
      throw CliException.abort("Target needs from= and/or to=");
    }
    if (from.isAfter(to)) {
      throw CliException.abort("empty range: from " + from + " is after to " + to);
    }
    return new DateRange(from, to);
  }

  /**
   * Same effect as PP's stock split wizard ({@code StockSplitModel.applyChanges}): every transaction of the security
   * dated before the ex-date (portfolio transactions in all securities accounts, and the dividend/interest/fee/tax
   * rows that reference it) gets shares × ratio with unchanged amounts, every stored quote before the ex-date is
   * divided by the ratio, the latest quote is left alone, and a split event is recorded on the security.
   */
  private String split(final ChangeRow row) {
    rejectColumns(row, ChangeCsv.OWNER, ChangeCsv.CASH_ACCOUNT, ChangeCsv.SHARES, ChangeCsv.FEES, ChangeCsv.TAXES,
        ChangeCsv.QUOTE_FEED, ChangeCsv.TARGET);
    final var security = security(row);
    final var exDate = date(row);
    final var ratio = Decimals.ratio(row.require(ChangeCsv.VALUE));
    final var name = Labels.security(security);
    final var pairs = security.getTransactions(client).stream()
        .filter(p -> p.getTransaction().getDateTime().toLocalDate().isBefore(exDate))
        .sorted(Comparator.comparing(p -> p.getTransaction().getDateTime()))
        .toList();
    final var quotes = security.getPrices().stream().filter(p -> p.getDate().isBefore(exDate)).toList();
    if (pairs.isEmpty()) {
      throw CliException.abort("'" + name + "' has no transactions before " + exDate);
    }
    if (quotes.isEmpty()) {
      throw CliException.abort("'" + name + "' has no quotes before " + exDate);
    }
    final var lines = new ArrayList<String>();
    lines.add("~ split  " + name + " " + exDate + " " + ratio.label());
    final var after = firstQuoteOnOrAfter(security, exDate);
    if (!options.allowDuplicates()) {
      guardSplitTwice(security, exDate, ratio, quotes.getLast(), after.orElse(null));
    }
    if (after.isEmpty()) {
      lines.add("      (no quote on or after " + exDate + ": cannot check that the quotes are not already split)");
    }

    // Both sides of a security transfer are in the list; the entry setter scales both at once.
    final var done = Collections.newSetFromMap(new IdentityHashMap<Transaction, Boolean>());
    for (final var pair : pairs) {
      final var t = pair.getTransaction();
      if (!done.add(t)) {
        continue;
      }
      final var before = describe(pair);
      final var shares = ratio.shares(t.getShares());
      switch (t.getCrossEntry()) {
        case BuySellEntry e -> e.setShares(shares);
        case PortfolioTransferEntry e -> {
          e.setShares(shares);
          done.add(e.getCrossTransaction(t));
          crossOwner(t).ifPresent(this::touch);
        }
        case null, default -> t.setShares(shares);
      }
      touch(Labels.owner(pair.getOwner()));
      lines.add("      " + before + " -> sh=" + STYLE.shares(Numbers.shares(shares)));
    }

    final var first = quotes.getFirst();
    final var last = quotes.getLast();
    final var firstOld = first.getValue();
    final var lastOld = last.getValue();
    quotes.forEach(p -> p.setValue(ratio.quote(p.getValue())));
    lines.add("      " + quotes.size() + " quote rows before " + exDate + ": " + first.getDate() + " "
        + STYLE.quote(Numbers.quote(firstOld)) + " -> " + STYLE.quote(Numbers.quote(first.getValue())) + " ... "
        + last.getDate() + " " + STYLE.quote(Numbers.quote(lastOld)) + " -> "
        + STYLE.quote(Numbers.quote(last.getValue())));
    security.addEvent(new SecurityEvent(exDate, SecurityEvent.Type.STOCK_SPLIT, ratio.label()));
    return String.join("\n", lines);
  }

  /** The first stored quote on or after {@code date}, else the latest quote if it is not older. */
  private static Optional<SecurityPrice> firstQuoteOnOrAfter(final Security security, final LocalDate date) {
    return security.getPrices().stream()
        .filter(p -> !p.getDate().isBefore(date))
        .findFirst()
        .or(() -> Optional.<SecurityPrice>ofNullable(security.getLatest()).filter(p -> !p.getDate().isBefore(date)));
  }

  /**
   * Aborts when the split looks booked already: a split event on the same date, or quotes that do not jump across the
   * ex-date (the duplicate guard cannot see this, nothing is added).
   */
  private static void guardSplitTwice(final Security security, final LocalDate exDate, final Decimals.Ratio ratio,
      final SecurityPrice lastBefore, final SecurityPrice firstAfter) {
    security.getEvents().stream()
        .filter(e -> e.getType() == SecurityEvent.Type.STOCK_SPLIT && exDate.equals(e.getDate()))
        .findFirst()
        .ifPresent(e -> {
          throw CliException.abort("a split " + e.getDetails() + " is already recorded on " + exDate
              + " (use --allow-duplicates to book another one)");
        });
    if (firstAfter != null && firstAfter.getValue() > 0
        && ratio.looksApplied(lastBefore.getValue(), firstAfter.getValue())) {
      throw CliException.abort("quotes already look split: " + lastBefore.getDate() + " "
          + STYLE.quote(Numbers.quote(lastBefore.getValue())) + ", " + firstAfter.getDate() + " "
          + STYLE.quote(Numbers.quote(firstAfter.getValue())) + " (a " + ratio.label()
          + " split should show a jump of that size; use --allow-duplicates if this is right)");
    }
  }

  private String newSecurity(final ChangeRow row) {
    final var name = row.require(ChangeCsv.SECURITY_NAME);
    for (final var other : client.getSecurities()) {
      if (name.equals(Labels.security(other))) {
        throw CliException.abort("security '" + name + "' already exists");
      }
      if (row.has(ChangeCsv.ISIN) && row.get(ChangeCsv.ISIN).equals(other.getIsin())) {
        throw CliException.abort("ISIN " + row.get(ChangeCsv.ISIN) + " already used by "
            + "'" + Labels.security(other) + "'");
      }
      if (row.has(ChangeCsv.TICKER_SYMBOL) && row.get(ChangeCsv.TICKER_SYMBOL).equals(other.getTickerSymbol())) {
        throw CliException.abort("ticker " + row.get(ChangeCsv.TICKER_SYMBOL) + " already used by "
            + "'" + Labels.security(other) + "'");
      }
    }
    final var note = row.get(ChangeCsv.NOTE);
    final var currency = note.matches("[A-Z]{3}") ? note
        : Optional.ofNullable(options.currency()).orElse(client.getBaseCurrency());
    final var security = new Security(name, currency);
    if (row.has(ChangeCsv.ISIN)) {
      security.setIsin(row.get(ChangeCsv.ISIN));
    }
    if (row.has(ChangeCsv.TICKER_SYMBOL)) {
      security.setTickerSymbol(row.get(ChangeCsv.TICKER_SYMBOL));
    }
    security.setFeed(feed(row.has(ChangeCsv.QUOTE_FEED) ? row.get(ChangeCsv.QUOTE_FEED) : QuoteFeed.MANUAL));
    client.addSecurity(security);
    return "+ security " + name + " isin=" + Labels.orEmpty(security.getIsin()) + " ticker="
        + Labels.orEmpty(security.getTickerSymbol()) + " feed=" + security.getFeed() + " " + currency;
  }

  private String setSecurity(final ChangeRow row) {
    final var security = security(row);
    final var changes = new ArrayList<String>();
    for (final var pair : row.require(ChangeCsv.TARGET).split(";")) {
      if (pair.isBlank()) {
        continue;
      }
      final var eq = pair.indexOf('=');
      if (eq < 0) {
        throw CliException.abort("Target must be key=value;key=value, got '" + pair + "'");
      }
      final var key = pair.substring(0, eq).strip().toLowerCase(Locale.ROOT);
      final var raw = pair.substring(eq + 1).strip();
      final var value = raw.isEmpty() ? null : raw;
      switch (key) {
        case "name" -> {
          if (value == null) {
            throw CliException.abort("name cannot be empty");
          }
          requireUnique(security, Security::getName, value, "name");
          changes.add(change(key, security.getName(), value));
          security.setName(value);
        }
        case "isin" -> {
          requireUnique(security, Security::getIsin, value, "ISIN");
          changes.add(change(key, security.getIsin(), value));
          security.setIsin(value);
        }
        case "ticker" -> {
          requireUnique(security, Security::getTickerSymbol, value, "ticker");
          changes.add(change(key, security.getTickerSymbol(), value));
          security.setTickerSymbol(value);
        }
        case "wkn" -> {
          changes.add(change(key, security.getWkn(), value));
          security.setWkn(value);
        }
        case "feed" -> {
          final var feed = feed(value == null ? QuoteFeed.MANUAL : value);
          changes.add(change(key, security.getFeed(), feed));
          security.setFeed(feed);
        }
        case "retired" -> {
          if (!"true".equalsIgnoreCase(raw) && !"false".equalsIgnoreCase(raw)) {
            throw CliException.abort("retired must be true or false");
          }
          changes.add(change(key, Boolean.toString(security.isRetired()), raw.toLowerCase(Locale.ROOT)));
          security.setRetired(Boolean.parseBoolean(raw));
        }
        default -> {
          final var type = SecurityAttributes.type(client, key).orElseThrow(() -> CliException.abort("unknown key '"
              + key + "' (name, isin, ticker, wkn, feed, retired, or an attribute: "
              + String.join(", ", SecurityAttributes.keys(client)) + ")"));
          changes.add(key + " " + SecurityAttributes.set(client, security, type, value));
        }
      }
    }
    return "~ security " + Labels.security(security) + ": " + String.join(", ", changes);
  }

  // ---------------------------------------------------------------- taxonomies

  /**
   * Assigns the security (security columns) or deposit account ({@code Owner}) to a category: {@code Target} =
   * {@code taxonomy=<name|id>;category=<id|name|path>[;weight=<percent>]}. Without a weight the vehicle's assignments
   * in the taxonomy are replaced by 100% in the category; with one, only its assignment to that category is set
   * (0 removes it) and the vehicle's total may not exceed 100%.
   */
  private String setClassification(final ChangeRow row) {
    rejectColumns(row, ChangeCsv.CASH_ACCOUNT, ChangeCsv.DATE, ChangeCsv.SHARES, ChangeCsv.VALUE, ChangeCsv.FEES,
        ChangeCsv.TAXES, ChangeCsv.NOTE, ChangeCsv.QUOTE_FEED);
    if (row.has(ChangeCsv.OWNER) == row.hasSecurity()) {
      throw CliException.abort("give either " + row.column(ChangeCsv.OWNER) + " (a deposit account) or a security");
    }
    final InvestmentVehicle vehicle = row.has(ChangeCsv.OWNER) ? Resolver.account(client, row.get(ChangeCsv.OWNER))
        : security(row);
    final var keys = keyValues(row.require(ChangeCsv.TARGET), List.of("taxonomy", "category", "weight"));
    final var taxonomy = Resolver.taxonomy(client, required(keys, "taxonomy"));
    final var category = Taxonomies.category(taxonomy, required(keys, "category"));
    final var assigned = Taxonomies.assignments(taxonomy, vehicle);
    final var before = Taxonomies.describe(assigned);
    if (keys.containsKey("weight")) {
      final var weight = Decimals.weight(keys.get("weight"));
      final var others = assigned.stream().filter(a -> a.category() != category)
          .mapToInt(a -> a.assignment().getWeight()).sum();
      if (others + weight > Classification.ONE_HUNDRED_PERCENT) {
        throw CliException.abort("assignments would total " + Taxonomies.percent(others + weight) + " (> 100%): "
            + before);
      }
      assigned.stream().filter(a -> a.category() == category)
          .forEach(a -> category.removeAssignment(a.assignment()));
      if (weight > 0) {
        category.addAssignment(new Classification.Assignment(vehicle, weight));
      }
    } else {
      assigned.forEach(a -> a.category().removeAssignment(a.assignment()));
      category.addAssignment(new Classification.Assignment(vehicle, Classification.ONE_HUNDRED_PERCENT));
    }
    final var after = Taxonomies.describe(Taxonomies.assignments(taxonomy, vehicle));
    final var text = vehicle.getName().strip() + " in " + Labels.orEmpty(taxonomy.getName()).strip() + ": ";
    return before.equals(after) ? "  classification " + text + after + " (unchanged)"
        : "~ classification " + text + before + " -> " + after;
  }

  /** Parses {@code key=value;key=value} with keys from {@code allowed} (case-insensitive), each at most once. */
  private static Map<String, String> keyValues(final String target, final List<String> allowed) {
    final var values = new LinkedHashMap<String, String>();
    for (final var pair : target.split(";")) {
      if (pair.isBlank()) {
        continue;
      }
      final var eq = pair.indexOf('=');
      if (eq < 0) {
        throw CliException.abort("Target must be key=value;key=value, got '" + pair.strip() + "'");
      }
      final var key = pair.substring(0, eq).strip().toLowerCase(Locale.ROOT);
      if (!allowed.contains(key)) {
        throw CliException.abort("unknown key '" + key + "' (" + String.join(", ", allowed) + ")");
      }
      if (values.put(key, pair.substring(eq + 1).strip()) != null) {
        throw CliException.abort("key '" + key + "' given twice");
      }
    }
    return values;
  }

  private static String required(final Map<String, String> keys, final String key) {
    final var value = keys.getOrDefault(key, "");
    if (value.isEmpty()) {
      throw CliException.abort("Target needs " + key + "=");
    }
    return value;
  }

  // ---------------------------------------------------------------- edit and delete

  private String edit(final ChangeRow row) {
    final var pair = Resolver.transaction(client, row.get(ChangeCsv.TARGET));
    final var t = pair.getTransaction();
    final var before = describe(pair);
    final var patch = new Patch(
        row.has(ChangeCsv.DATE) ? date(row).atTime(t.getDateTime().toLocalTime()) : null,
        row.has(ChangeCsv.VALUE) ? Decimals.amount(row.get(ChangeCsv.VALUE)) : null,
        row.has(ChangeCsv.SHARES) ? Decimals.shares(row.get(ChangeCsv.SHARES)) : null,
        row.note());
    if (patch.isEmpty()) {
      throw CliException.abort("Edit changes nothing (give Date, Value, Shares or Note)");
    }
    if (patch.amount() != null && t.getUnit(Transaction.Unit.Type.GROSS_VALUE).isPresent()) {
      throw CliException.abort("transaction has a forex gross value; editing its amount is not supported");
    }
    if (patch.shares() != null && t.getSecurity() == null) {
      throw CliException.abort("transaction has no security, cannot set Shares");
    }
    // CrossEntry.updateFrom only copies date/security/note, so changes go through the entry setters, which update
    // both sides.
    switch (t.getCrossEntry()) {
      case null -> patch.applyTo(t::setDateTime, t::setAmount, t::setShares, t::setNote);
      case BuySellEntry e -> patch.applyTo(e::setDate, e::setAmount, e::setShares, e::setNote);
      case PortfolioTransferEntry e -> patch.applyTo(e::setDate, e::setAmount, e::setShares, e::setNote);
      case AccountTransferEntry e -> {
        if (patch.shares() != null) {
          throw CliException.abort("a cash transfer has no shares");
        }
        patch.applyTo(e::setDate, e::setAmount, shares -> { }, e::setNote);
      }
      default -> throw CliException.abort("unsupported cross-entry " + t.getCrossEntry().getClass().getSimpleName());
    }
    touch(Labels.owner(pair.getOwner()));
    crossOwner(t).ifPresent(this::touch);
    return "~ edit   " + before + "\n      -> " + describe(pair);
  }

  private String delete(final ChangeRow row) {
    final var pair = Resolver.transaction(client, row.get(ChangeCsv.TARGET));
    final var other = crossOwner(pair.getTransaction());
    final var line = "- delete " + describe(pair) + other.map(o -> " (and its cross-entry in " + o + ")").orElse("");
    pair.deleteTransaction(client); // removes the cross-entry side too
    touch(Labels.owner(pair.getOwner()));
    other.ifPresent(this::touch);
    return line;
  }

  // ---------------------------------------------------------------- helpers

  private Security security(final ChangeRow row) {
    return Resolver.security(client, row.get(ChangeCsv.ISIN), row.get(ChangeCsv.TICKER_SYMBOL),
        row.get(ChangeCsv.SECURITY_NAME));
  }

  private static LocalDate date(final ChangeRow row) {
    return parseDate(row.require(ChangeCsv.DATE));
  }

  private static LocalDate parseDate(final String raw) {
    final var text = raw.strip();
    if (!text.matches("\\d{4}-\\d{2}-\\d{2}")) {
      throw CliException.abort("bad Date '" + text + "' (expected yyyy-mm-dd)");
    }
    try {
      return LocalDate.parse(text);
    } catch (final DateTimeParseException e) {
      throw CliException.abort("bad Date '" + text + "'");
    }
  }

  private static void rejectColumns(final ChangeRow row, final String... columns) {
    for (final var column : columns) {
      if (row.has(column)) {
        throw CliException.abort("column " + row.column(column) + " is not used by " + row.get(ChangeCsv.TYPE));
      }
    }
  }

  private String currencyOf(final Portfolio portfolio) {
    return portfolio.getReferenceAccount() != null
        ? portfolio.getReferenceAccount().getCurrencyCode()
        : client.getBaseCurrency();
  }

  private static void requireCurrency(final Security security, final String currency) {
    if (security.getCurrencyCode() != null && !security.getCurrencyCode().equals(currency)) {
      throw CliException.abort("security '" + Labels.security(security) + "' is in " + security.getCurrencyCode()
          + " but the account is in " + currency + " (forex is not supported)");
    }
  }

  private static void addUnits(final ChangeRow row, final Transaction t, final String currency) {
    unit(row, ChangeCsv.FEES).ifPresent(cents ->
        t.addUnit(new Transaction.Unit(Transaction.Unit.Type.FEE, Money.of(currency, cents))));
    unit(row, ChangeCsv.TAXES).ifPresent(cents ->
        t.addUnit(new Transaction.Unit(Transaction.Unit.Type.TAX, Money.of(currency, cents))));
  }

  private static Optional<Long> unit(final ChangeRow row, final String column) {
    return row.has(column) ? Optional.of(Decimals.amount(row.get(column))).filter(c -> c != 0) : Optional.empty();
  }

  private static void rejectUnits(final ChangeRow row) {
    if (row.has(ChangeCsv.FEES) || row.has(ChangeCsv.TAXES)) {
      throw CliException.abort("Fees/Taxes columns are not supported for " + row.get(ChangeCsv.TYPE));
    }
  }

  private static String feed(final String id) {
    if (Factory.getQuoteFeedProvider(id) == null) {
      throw CliException.abort("unknown feed '" + id + "'");
    }
    return id;
  }

  private void requireUnique(final Security self, final Function<Security, String> key, final String value,
      final String what) {
    if (value == null) {
      return;
    }
    client.getSecurities().stream()
        .filter(s -> s != self && value.equals(Labels.orEmpty(key.apply(s)).strip()))
        .findFirst()
        .ifPresent(s -> {
          throw CliException.abort(what + " '" + value + "' already used by '" + Labels.security(s) + "'");
        });
  }

  private static String change(final String key, final String from, final String to) {
    return key + " " + Labels.orEmpty(from).strip() + " -> " + Labels.orEmpty(to);
  }

  private void guardDuplicate(final TransactionOwner<?> owner, final Transaction t) {
    if (!options.allowDuplicates() && existing.contains(DuplicateKey.of(owner, t))) {
      throw CliException.abort("identical transaction already in file: " + describe(owner, t)
          + " (use --allow-duplicates)");
    }
  }

  private static Optional<String> crossOwner(final Transaction t) {
    return Optional.ofNullable(t.getCrossEntry())
        .map(e -> e.getCrossOwner(t))
        .map(Labels::owner);
  }

  private void touch(final String... names) {
    touched.addAll(Arrays.asList(names));
  }

  /** One-line description of a transaction, used in logs and errors. */
  public static String describe(final TransactionPair<?> pair) {
    return describe(pair.getOwner(), pair.getTransaction());
  }

  /** One-line description of a transaction, used in logs and errors. */
  public static String describe(final TransactionOwner<?> owner, final Transaction t) {
    final var parts = new ArrayList<String>();
    parts.add(t.getDateTime().toLocalDate().toString());
    parts.add(Labels.owner(owner));
    parts.add(Labels.type(t));
    if (t.getSecurity() != null) {
      parts.add(Labels.security(t.getSecurity()));
    }
    if (t.getShares() != 0) {
      parts.add("sh=" + STYLE.shares(Numbers.shares(t.getShares())));
    }
    parts.add("amt=" + STYLE.money(Numbers.amount(t.getAmount())));
    if (t.getNote() != null && !t.getNote().isBlank()) {
      parts.add("\"" + t.getNote() + "\"");
    }
    return String.join(" ", parts);
  }
}
