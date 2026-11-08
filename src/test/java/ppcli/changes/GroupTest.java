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
import ppcli.portfolio.Groups;
import ppcli.portfolio.Labels;
import ppcli.portfolio.PortfolioFiles;
import ppcli.portfolio.Resolver;
import ppcli.testing.CliRunner;
import ppcli.testing.Fixtures;

/** {@code Group} and {@code SetGroup} rows of the changes CSV, and groups in {@code pp cmp} and {@code pp report}. */
class GroupTest {
  static final String HEADER = "Type,Owner,Cash,Date,Security,ISIN,Ticker,Shares,Value,Fees,Taxes,Note,Feed,Target\n";

  @TempDir
  Path dir;
  Path base;
  Path out;

  /**
   * The fixture client plus groups {@code Mixed, (A)} (Cash A weighted 50%, Depot 2) and {@code Last} (Depot 2). As
   * substring filters, neither name matches any account.
   */
  @BeforeEach
  void setUp() throws IOException {
    final var client = Fixtures.client();
    final var definitions = Groups.definitions(client);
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
    return CliRunner.run("apply", base, out, Fixtures.write(dir, "changes.csv", HEADER + rows));
  }

  private static List<String> memberNames(final Client client, final String group) {
    return Groups.members(client, Resolver.group(client, group)).stream().map(Labels::owner).toList();
  }

  @Test
  void createsGroupsAfterAnotherOrLast() throws IOException {
    final var run = apply("""
        Group,Depots,,,,,,,,,,"after=Mixed, (A)",,Depot;Depot 2
        Group,Others,,,,,,,,,,,,Cash B ; Depot
        """);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().startsWith("""
        + group Depots: Depot, Depot 2 (after Mixed, (A))
        + group Others: Cash B, Depot
        """), run.out());

    final var c = PortfolioFiles.load(out);
    assertAll(
        () -> assertEquals(List.of("Mixed, (A)", "Depots", "Last", "Others"),
            Groups.all(c).stream().map(Configuration::getName).toList()),
        () -> assertEquals(List.of("Depot", "Depot 2"), memberNames(c, "Depots")),
        () -> assertEquals(List.of("Cash B", "Depot"), memberNames(c, "Others")),
        () -> assertEquals(uuid(c, "Depot") + "," + uuid(c, "Depot 2"), Resolver.group(c, "Depots").getData()));

    final var cmp = CliRunner.run("cmp", base, out).out();
    assertTrue(cmp.contains("+ GROUP Depots: Depot, Depot 2\n+ GROUP Others: Cash B, Depot\n"), cmp);
  }

  @Test
  void setGroupAddsAndRemovesMembersAndKeepsWeights() throws IOException {
    final var run = apply("""
        SetGroup,"Mixed, (A)",,,,,,,,,,,,add=Depot;Cash B;remove=Depot 2
        SetGroup,Last,,,,,,,,,,,,remove=Depot 2;add=Cash A
        """);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().startsWith("""
        ~ group Mixed, (A): - Depot 2, + Depot, + Cash B
        ~ group Last: - Depot 2, + Cash A
        """), run.out());

    final var c = PortfolioFiles.load(out);
    assertAll(
        () -> assertEquals(uuid(c, "Cash A") + ":5000," + uuid(c, "Depot") + "," + uuid(c, "Cash B"),
            Resolver.group(c, "Mixed, (A)").getData()),
        () -> assertEquals(List.of("Cash A"), memberNames(c, "Last")));

    final var cmp = CliRunner.run("cmp", base, out).out();
    assertTrue(cmp.contains("~ GROUP Mixed, (A): + Depot, + Cash B, - Depot 2\n"), cmp);
    assertTrue(cmp.contains("~ GROUP Last: + Cash A, - Depot 2\n"), cmp);
  }

  @Test
  void setGroupCanEditAGroupCreatedEarlierInTheCsv() throws IOException {
    final var run = apply("""
        Group,New,,,,,,,,,,,,Cash A
        SetGroup,New,,,,,,,,,,,,add=Cash B
        """);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertEquals(List.of("Cash A", "Cash B"), memberNames(PortfolioFiles.load(out), "New"));
  }

  @Test
  void reportAcceptsAGroupName() {
    final var group = CliRunner.run("report", base, "Last", "2025-02-01");
    assertEquals(ExitCode.OK, group.exitCode(), group.err());
    assertTrue(group.out().contains("[sec ]  Depot 2"), group.out());
    assertFalse(group.out().contains("Cash A"), group.out());

    final var commas = CliRunner.run("report", base, " Mixed, (A) ", "2025-02-01");
    assertEquals(ExitCode.OK, commas.exitCode(), commas.err());
    assertTrue(commas.out().contains("[cash]  Cash A") && commas.out().contains("[sec ]  Depot 2"), commas.out());
    assertFalse(commas.out().contains("Cash B"), commas.out());

    final var substring = CliRunner.run("report", base, "depot", "2025-02-01");
    assertTrue(substring.out().contains("Depot 2") && substring.out().contains("[sec ]  Depot "), substring.out());
  }

  @Test
  void groupsListsMembersInMenuOrderWithWeightsAndMissingUuids() throws IOException {
    final var client = PortfolioFiles.load(base);
    Groups.definitions(client).add(new Configuration("g-stale", " Stale ", "gone-uuid," + uuid(client, "Cash B")));
    final var file = dir.resolve("stale.xml");
    ClientFactory.save(client, file.toFile());

    final var run = CliRunner.run("groups", file);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().matches("""
        Mixed, \\(A\\)  \\(2 members\\)
          ACCOUNT +Cash A +50%
          PORTFOLIO +Depot 2 *
        Last  \\(1 member\\)
          PORTFOLIO +Depot 2 *
        Stale  \\(2 members\\)
          MISSING +gone-uuid *
          ACCOUNT +Cash B *
        """), run.out());

    final var json = JsonParser.parseString(CliRunner.run("groups", file, "--json").out()).getAsJsonArray();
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
    assertEquals("no groups\n", CliRunner.run("groups", empty).out());
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(delimiter = '|', quoteCharacter = '"', textBlock = """
      group exists             | Group,Last,,,,,,,,,,,,Cash A                         | group 'Last' already exists
      unknown member           | Group,X,,,,,,,,,,,,Cash A;Nope                       | no account or securities account 'Nope'
      member listed twice      | Group,X,,,,,,,,,,,,Cash A;Cash A                     | 'Cash A' is listed twice
      no members               | Group,X,,,,,,,,,,,,;                                 | Target lists no account
      missing members          | Group,X,,,,,,,,,,,,                                  | column Target is required
      unknown after group      | Group,X,,,,,,,,,,after=Nope,,Cash A                  | no group 'Nope'
      bad note                 | Group,X,,,,,,,,,,first,,Cash A                       | Note must be after=<group name>
      unused column            | Group,X,,2025-01-01,,,,,,,,,,Cash A                  | column Date is not used by Group
      missing group            | SetGroup,Nope,,,,,,,,,,,,add=Cash A                  | no group 'Nope'
      member already present   | SetGroup,Last,,,,,,,,,,,,add=Depot 2                 | 'Depot 2' is already in group 'Last'
      member to remove absent  | SetGroup,Last,,,,,,,,,,,,remove=Depot                | 'Depot' is not in group 'Last'
      added and removed        | SetGroup,Last,,,,,,,,,,,,add=Depot;remove=Depot      | 'Depot' is listed twice
      no key                   | SetGroup,Last,,,,,,,,,,,,Depot                       | Target must be add=name;name;remove=name;name
      nothing to do            | SetGroup,Last,,,,,,,,,,,,add=;remove=                | SetGroup changes nothing
      last member removed      | SetGroup,Last,,,,,,,,,,,,remove=Depot 2              | would have no member left
      """)
  void abortsWithoutWriting(final String name, final String row, final String message) throws IOException {
    final var run = apply(row + "\n");
    assertEquals(ExitCode.ABORT, run.exitCode(), run.out());
    assertTrue(run.err().contains(message), run.err());
    assertFalse(Files.exists(out));
  }
}
