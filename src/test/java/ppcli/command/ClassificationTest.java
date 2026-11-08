// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Function;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.ClientFactory;
import name.abuchen.portfolio.model.InvestmentVehicle;
import name.abuchen.portfolio.model.Taxonomy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ppcli.cli.ExitCode;
import ppcli.portfolio.PortfolioFiles;
import ppcli.portfolio.Resolver;
import ppcli.portfolio.Taxonomies;
import ppcli.testing.CliRunner;
import ppcli.testing.Fixtures;

/**
 * {@code SetClassification} rows, {@code pp alloc --unassigned} and taxonomy changes in {@code pp cmp}, on the
 * taxonomy of {@link AllocCommandTest} (Alpha 60% Equity / 40% Bonds > Government, Cash A in Cash, Beta unassigned).
 */
class ClassificationTest {
  static final String HEADER = "Type,Owner,Cash,Date,Security,ISIN,Ticker,Shares,Value,Fees,Taxes,Note,Feed,Target\n";

  @TempDir
  Path dir;
  Path file;
  Path out;
  String taxonomyId;

  @BeforeEach
  void setUp() throws IOException {
    final var base = Fixtures.baseFile(dir);
    final var applied = dir.resolve("applied.xml");
    assertEquals(ExitCode.OK, CliRunner.run("apply", base, applied,
        Fixtures.write(dir, "all.csv", ApplyCommandTest.ALL_TYPES)).exitCode());
    final var client = PortfolioFiles.load(applied);
    final var taxonomy = AllocCommandTest.assetClasses(client);
    taxonomyId = taxonomy.getId();
    // a second taxonomy of the same name without assignments does not make the name ambiguous
    client.addTaxonomy(new Taxonomy("Asset Classes"));
    file = dir.resolve("taxonomy.xml");
    ClientFactory.save(client, file.toFile());
    out = dir.resolve("out.xml");
  }

  private CliRunner.Result apply(final String rows) throws IOException {
    return CliRunner.run("apply", file, out, Fixtures.write(dir, "changes.csv", HEADER + rows));
  }

  private static String assignments(final Path xml, final Function<Client, InvestmentVehicle> lookup) {
    final var client = PortfolioFiles.load(xml);
    return Taxonomies.describe(Taxonomies.assignments(Resolver.taxonomy(client, "Asset Classes"),
        lookup.apply(client)));
  }

  @Test
  void replacesAllAssignmentsWithoutAWeight() throws IOException {
    final var run = apply("SetClassification,,,,,XX0000000001,,,,,,,,taxonomy=Asset Classes;category=Bonds\n"
        + "SetClassification,,,,,XX0000000002,,,,,,,,taxonomy=" + taxonomyId + ";category=eq\n");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains("~ classification Alpha Fund in Asset Classes: Equity 60%, Bonds > Government 40%"
        + " -> Bonds 100%"), run.out());
    assertEquals("Bonds 100%", assignments(out, c -> Resolver.security(c, Fixtures.ALPHA_ISIN, null, null)));
    assertEquals("Equity 100%", assignments(out, c -> Resolver.security(c, "XX0000000002", null, null)));
    final var cmp = CliRunner.run("cmp", file, out);
    assertTrue(cmp.out().contains("~ TAXONOMY Asset Classes: Beta: (unassigned) -> Equity 100%"), cmp.out());
    final var alloc = CliRunner.run("alloc", out, "cash a,depot", "--taxonomy", taxonomyId, "--unassigned", "--json");
    assertEquals("[]", alloc.out().strip(), alloc.out());
  }

  @Test
  void aWeightSetsOneCategoryAndKeepsTheOthersWithinOneHundredPercent() throws IOException {
    final var run = apply("SetClassification,,,,,XX0000000001,,,,,,,,category=Equity;weight=50%;taxonomy="
        + taxonomyId + "\n");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertEquals("Equity 50%, Bonds > Government 40%",
        assignments(out, c -> Resolver.security(c, Fixtures.ALPHA_ISIN, null, null)));
    final var account = apply("SetClassification,Cash A,,,,,,,,,,,,taxonomy=Asset Classes;category=bonds > government\n");
    assertEquals(ExitCode.OK, account.exitCode(), account.err());
    assertEquals("Bonds > Government 100%", assignments(out, c -> Resolver.account(c, "Cash A")));
    final var cash = apply("SetClassification,Cash A,,,,,,,,,,,,taxonomy=Asset Classes;category=Bonds;weight=25\n");
    assertEquals(ExitCode.ABORT, cash.exitCode(), "Cash A is 100% in Cash already");
    final var over = apply("SetClassification,,,,,XX0000000001,,,,,,,,taxonomy=Asset Classes;category=Equity;"
        + "weight=70\n");
    assertEquals(ExitCode.ABORT, over.exitCode());
    assertTrue(over.err().contains("assignments would total 110% (> 100%)"), over.err());
    final var removed = apply("SetClassification,,,,,XX0000000001,,,,,,,,taxonomy=Asset Classes;category=Equity;"
        + "weight=0\n");
    assertEquals(ExitCode.OK, removed.exitCode(), removed.err());
    assertEquals("Bonds > Government 40%", assignments(out, c -> Resolver.security(c, Fixtures.ALPHA_ISIN, null, null)));
  }

  @Test
  void badRowsAbort() throws IOException {
    for (final var row : new String[] {
        "SetClassification,Cash A,,,,XX0000000001,,,,,,,,taxonomy=Asset Classes;category=Cash",
        "SetClassification,,,,,XX0000000001,,,,,,,,taxonomy=Asset Classes;category=",
        "SetClassification,,,,,XX0000000001,,,,,,,,taxonomy=Asset Classes;category=Nothing",
        "SetClassification,,,,,XX0000000001,,,,,,,,taxonomy=Nothing;category=Cash",
        "SetClassification,,,,,XX0000000001,,,,,,,,taxonomy=Asset Classes;category=Cash;weight=12.345",
        "SetClassification,,,,,XX0000000001,,,,,,,,taxonomy=Asset Classes;category=Cash;colour=red",
        "SetClassification,Depot,,,,,,,,,,,,taxonomy=Asset Classes;category=Cash"}) {
      assertEquals(ExitCode.ABORT, apply(row + "\n").exitCode(), row);
    }
    assertTrue(apply("SetClassification,,,,,XX0000000001,,,,,,,,taxonomy=Asset Classes;category=Nothing\n").err()
        .contains("categories: 'Equity', 'Bonds', 'Bonds > Government', 'Cash'"));
  }

  @Test
  void unassignedLinesAsChangesRows() {
    final var text = CliRunner.run("alloc", file, "", "--taxonomy", taxonomyId, "--unassigned");
    assertEquals(ExitCode.OK, text.exitCode(), text.err());
    assertTrue(text.out().matches("(?s).*\\[sec ]\\s+Beta\\s+XX0000000002\\s+100\\.0%\\s+31\\.23.*"), text.out());
    final var csv = CliRunner.run("alloc", file, "", "--taxonomy", taxonomyId, "--unassigned", "--as-changes");
    assertTrue(csv.out().contains("SetClassification,,,,,XX0000000002,,,,,,,,taxonomy=" + taxonomyId + ";category=\n"),
        csv.out());
    assertEquals(ExitCode.USAGE, CliRunner.run("alloc", file, "", "--taxonomy", taxonomyId, "--as-changes").exitCode());
  }
}
