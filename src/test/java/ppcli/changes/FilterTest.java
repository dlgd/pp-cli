// SPDX-License-Identifier: Apache-2.0
package ppcli.changes;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.ClientFactory;
import name.abuchen.portfolio.model.ConfigurationSet.Configuration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import ppcli.cli.ExitCode;
import ppcli.portfolio.Filters;
import ppcli.portfolio.Labels;
import ppcli.portfolio.PortfolioFiles;
import ppcli.portfolio.Resolver;
import ppcli.testing.CliRunner;
import ppcli.testing.Fixtures;

/** {@code Filter} and {@code SetFilter} rows of the changes CSV,
    and filters in {@code pp diff} and {@code pp statement}. */
class FilterTest {
  static final String HEADER = "Type,Cash Account,Securities Account,Offset Account,Filter,Date,Security "
      + "Name,ISIN,Ticker Symbol,Shares,Value,Fees,Taxes,Note,Quote Feed,Target\n";

  @TempDir
  Path dir;
  Path base;
  Path out;

  /**
   * The fixture client plus filters {@code Mixed, (A)} (Cash A weighted 50%, Depot 2) and {@code Last} (Depot 2). As
   * substring filters, neither name matches any account.
   */
  @BeforeEach
  void setUp() throws IOException {
    final var client = Fixtures.client();
    final var definitions = Filters.definitions(client);
    definitions.add(new Configuration("g-mixed", "Mixed, (A)",
        uuid(client, "Cash A") + ":5000," + uuid(client, "Depot 2")));
    definitions.add(new Configuration("g-last", "Last", uuid(client, "Depot 2")));
    base = dir.resolve("base.xml");
    ClientFactory.save(client, base.toFile());
    out = dir.resolve("out.xml");
  }

  private static String uuid(final Client client, final String name) {
    return Resolver.owner(client, name).getUUID();
  }

  private CliRunner.Result apply(final String rows) throws IOException {
    return CliRunner.run("apply", Fixtures.write(dir, "changes.csv", HEADER + rows), "-f", base, "-o", out);
  }

  private static List<String> memberNames(final Client client, final String filter) {
    return Filters.members(client, Resolver.filter(client, filter)).stream().map(Labels::owner).toList();
  }

  @Test
  void createsFiltersAfterAnotherOrLast() throws IOException {
    final var run = apply("""
        Filter,,,,Depots,,,,,,,,,"after=Mixed, (A)",,Depot;Depot 2
        Filter,,,,Others,,,,,,,,,,,Cash B ; Depot
        """);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().startsWith("""
        + filter Depots: Depot, Depot 2 (after Mixed, (A))
        + filter Others: Cash B, Depot
        """), run.out());

    final var c = PortfolioFiles.load(out);
    assertAll(
        () -> assertEquals(List.of("Mixed, (A)", "Depots", "Last", "Others"),
            Filters.all(c).stream().map(Configuration::getName).toList()),
        () -> assertEquals(List.of("Depot", "Depot 2"), memberNames(c, "Depots")),
        () -> assertEquals(List.of("Cash B", "Depot"), memberNames(c, "Others")),
        () -> assertEquals(uuid(c, "Depot") + "," + uuid(c, "Depot 2"), Resolver.filter(c, "Depots").getData()));

    final var cmp = CliRunner.run("diff", base, out).out();
    assertTrue(cmp.contains("+ FILTER Depots: Depot, Depot 2\n+ FILTER Others: Cash B, Depot\n"), cmp);
  }

  @Test
  void setFilterAddsAndRemovesMembersAndKeepsWeights() throws IOException {
    final var run = apply("""
        SetFilter,,,,"Mixed, (A)",,,,,,,,,,,add=Depot;Cash B;remove=Depot 2
        SetFilter,,,,Last,,,,,,,,,,,remove=Depot 2;add=Cash A
        """);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().startsWith("""
        ~ filter Mixed, (A): - Depot 2, + Depot, + Cash B
        ~ filter Last: - Depot 2, + Cash A
        """), run.out());

    final var c = PortfolioFiles.load(out);
    assertAll(
        () -> assertEquals(uuid(c, "Cash A") + ":5000," + uuid(c, "Depot") + "," + uuid(c, "Cash B"),
            Resolver.filter(c, "Mixed, (A)").getData()),
        () -> assertEquals(List.of("Cash A"), memberNames(c, "Last")));

    final var cmp = CliRunner.run("diff", base, out).out();
    assertTrue(cmp.contains("~ FILTER Mixed, (A): + Depot, + Cash B, - Depot 2\n"), cmp);
    assertTrue(cmp.contains("~ FILTER Last: + Cash A, - Depot 2\n"), cmp);
  }

  @Test
  void setFilterCanEditAFilterCreatedEarlierInTheCsv() throws IOException {
    final var run = apply("""
        Filter,,,,New,,,,,,,,,,,Cash A
        SetFilter,,,,New,,,,,,,,,,,add=Cash B
        """);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertEquals(List.of("Cash A", "Cash B"), memberNames(PortfolioFiles.load(out), "New"));
  }

  @Test
  void statementAcceptsAFilterName() {
    final var filter = CliRunner.run("statement", "-f", base, "--filter", "Last", "2025-02-01");
    assertEquals(ExitCode.OK, filter.exitCode(), filter.err());
    assertTrue(filter.out().contains("[sec ]  Depot 2"), filter.out());
    assertFalse(filter.out().contains("Cash A"), filter.out());

    final var commas = CliRunner.run("statement", "-f", base, "--filter", " Mixed, (A) ", "2025-02-01");
    assertEquals(ExitCode.OK, commas.exitCode(), commas.err());
    assertTrue(commas.out().contains("[cash]  Cash A") && commas.out().contains("[sec ]  Depot 2"), commas.out());
    assertFalse(commas.out().contains("Cash B"), commas.out());

    final var substring = CliRunner.run("statement", "-f", base, "--accounts", "depot", "2025-02-01");
    assertTrue(substring.out().contains("Depot 2") && substring.out().contains("[sec ]  Depot "), substring.out());

    final var unknown = CliRunner.run("statement", "-f", base, "--filter", "Nope");
    assertEquals(ExitCode.ABORT, unknown.exitCode());
    assertTrue(unknown.err().contains("no filter named 'Nope' (see pp filters)"), unknown.err());
    assertEquals(ExitCode.USAGE, CliRunner.run("statement", "-f", base, "--filter", "Last", "--accounts", "x")
        .exitCode());
  }

  @Test
  void filtersListsMembersInMenuOrderWithWeightsAndMissingUuids() throws IOException {
    final var client = PortfolioFiles.load(base);
    Filters.definitions(client).add(new Configuration("g-stale", " Stale ", "gone-uuid," + uuid(client, "Cash B")));
    final var file = dir.resolve("stale.xml");
    ClientFactory.save(client, file.toFile());

    final var run = CliRunner.run("filters", "-f", file);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().matches("""
        Mixed, \\(A\\)  \\(2 members\\)
          DEPOSIT ACCOUNT +Cash A +50%
          SECURITIES ACCOUNT +Depot 2 *
        Last  \\(1 member\\)
          SECURITIES ACCOUNT +Depot 2 *
        Stale  \\(2 members\\)
          MISSING +gone-uuid *
          DEPOSIT ACCOUNT +Cash B *
        """), run.out());

    final var json = JsonParser.parseString(CliRunner.run("filters", "-f", file, "--format",
        "json").out()).getAsJsonArray();
    assertEquals(3, json.size());
    final var mixed = json.get(0).getAsJsonObject();
    assertEquals("g-mixed", mixed.get("uuid").getAsString());
    final var cashA = mixed.getAsJsonArray("members").get(0).getAsJsonObject();
    assertEquals("0.5", cashA.get("weight").getAsBigDecimal().toPlainString());
    assertEquals(uuid(client, "Cash A"), cashA.get("uuid").getAsString());
    assertTrue(mixed.getAsJsonArray("members").get(1).getAsJsonObject().get("weight").isJsonNull());
    final var stale = json.get(2).getAsJsonObject();
    assertEquals("Stale", stale.get("name").getAsString());
    assertEquals("MISSING", stale.getAsJsonArray("members").get(0).getAsJsonObject().get("kind").getAsString());

    final var empty = dir.resolve("empty.xml");
    ClientFactory.save(Fixtures.client(), empty.toFile());
    assertEquals("no filters\n", CliRunner.run("filters", "-f", empty).out());
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(delimiter = '|', quoteCharacter = '"', textBlock = """
      filter exists             | Filter,,,,Last,,,,,,,,,,,Cash A                         | filter 'Last' already exists
      unknown member           | Filter,,,,X,,,,,,,,,,,\
      Cash A;Nope                       | no deposit account or securities account 'Nope'
      member listed twice      | Filter,,,,X,,,,,,,,,,,Cash A;Cash A                     | 'Cash A' is listed twice
      no members               | Filter,,,,X,,,,,,,,,,,;                                 | Target lists no account
      missing members          | Filter,,,,X,,,,,,,,,,,                                  | column Target is required
      unknown after filter      | Filter,,,,X,,,,,,,,,after=Nope,,Cash A                  | no filter 'Nope'
      bad note                 | Filter,,,,X,,,,,,,,,first,,\
      Cash A                       | Note must be after=<filter name>
      unused column            | Filter,,,,X,2025-01-01,,,,,,,,,,\
      Cash A                  | column Date is not used by Filter
      missing filter            | SetFilter,,,,Nope,,,,,,,,,,,add=Cash A                  | no filter 'Nope'
      member already present   | SetFilter,,,,Last,,,,,,,,,,,\
      add=Depot 2                 | 'Depot 2' is already in filter 'Last'
      member to remove absent  | SetFilter,,,,Last,,,,,,,,,,,\
      remove=Depot                | 'Depot' is not in filter 'Last'
      added and removed        | SetFilter,,,,Last,,,,,,,,,,,add=Depot;remove=Depot      | 'Depot' is listed twice
      no key                   | SetFilter,,,,Last,,,,,,,,,,,\
      Depot                       | Target must be add=name;name;remove=name;name
      nothing to do            | SetFilter,,,,Last,,,,,,,,,,,add=;remove=                | SetFilter changes nothing
      last member removed      | SetFilter,,,,Last,,,,,,,,,,,remove=Depot 2              | would have no member left
      """)
  void abortsWithoutWriting(final String name, final String row, final String message) throws IOException {
    final var run = apply(row + "\n");
    assertEquals(ExitCode.ABORT, run.exitCode(), run.out());
    assertTrue(run.err().contains(message), run.err());
    assertFalse(Files.exists(out));
  }
}
