// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Path;
import name.abuchen.portfolio.model.Classification;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.ClientFactory;
import name.abuchen.portfolio.model.Taxonomy;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ppcli.cli.ExitCode;
import ppcli.portfolio.PortfolioFiles;
import ppcli.portfolio.Resolver;
import ppcli.testing.CliRunner;
import ppcli.testing.Fixtures;

/**
 * {@code pp taxonomy} on the applied fixture (Cash A 517.96, Alpha 440.99 in Depot, Beta 31.23 in Depot and Depot 2)
 * with a taxonomy assigning Alpha 60% Equity / 40% Bonds (through a sub-category) and Cash A to Cash.
 */
class TaxonomyCommandTest {
  @TempDir
  Path dir;
  Path file;
  String taxonomyId;

  @BeforeEach
  void setUp() throws IOException {
    final var base = Fixtures.baseFile(dir);
    final var applied = dir.resolve("applied.xml");
    final var run = CliRunner.run("apply", Fixtures.write(dir, "all.csv", ApplyCommandTest.ALL_TYPES), "-f", base, "-o",
        applied);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());

    final var client = PortfolioFiles.load(applied);
    taxonomyId = assetClasses(client).getId();
    client.addTaxonomy(new Taxonomy("Regions"));
    client.addTaxonomy(new Taxonomy("Regions"));
    file = dir.resolve("taxonomy.xml");
    ClientFactory.save(client, file.toFile());
  }

  /** Adds the "Asset Classes" taxonomy described above to {@code client}. */
  static Taxonomy assetClasses(final Client client) {
    final var alpha = Resolver.security(client, Fixtures.ALPHA_ISIN, null, null);
    final var taxonomy = new Taxonomy("Asset Classes");
    final var root = new Classification("root", "Asset Classes");
    taxonomy.setRootNode(root);
    final var equity = new Classification(root, "eq", "Equity");
    final var bonds = new Classification(root, "bd", "Bonds");
    final var government = new Classification(bonds, "gov", "Government");
    final var cash = new Classification(root, "cash", "Cash");
    root.addChild(equity);
    root.addChild(bonds);
    bonds.addChild(government);
    root.addChild(cash);
    equity.addAssignment(new Classification.Assignment(alpha, 6000));
    government.addAssignment(new Classification.Assignment(alpha, 4000));
    cash.addAssignment(new Classification.Assignment(Resolver.account(client, "Cash A")));
    client.addTaxonomy(taxonomy);
    return taxonomy;
  }

  @Test
  void filtersByTopLevelCategoryWithPartialAssignmentsAndCash() {
    final var run = CliRunner.run("taxonomy", "asset classes", "-f", file, "--accounts", "cash a,depot", "--date",
        "2025-02-01");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    final var out = run.out();
    assertTrue(out.contains("== 2025-02-01  Asset Classes  (EUR)"), out);
    assertTrue(out.matches("(?s).*\\n  Cash\\s+517\\.96\\s+52\\.3%.*"), out);
    assertTrue(out.matches("(?s).*\\n  Equity\\s+264\\.59\\s+26\\.7%.*"), out);
    assertTrue(out.matches("(?s).*\\n  Bonds\\s+176\\.40\\s+17\\.8%.*"), out);
    assertTrue(out.matches("(?s).*\\n  \\(without classification\\)\\s+31\\.23\\s+3\\.2%.*"), out);
    assertTrue(out.matches("(?s).*\\n  TOTAL\\s+990\\.18\\s+100\\.0%.*"), out);
    assertTrue(out.matches("(?s).*\\[sec ]\\s+Alpha Fund\\s+60\\.0%\\s+\\(2025-01-10\\)\\s+264\\.59.*"), out);
    assertTrue(out.contains("quote dates: 2025-01-10 (1), 2025-01-02 (1)"), out);
    assertTrue(run.err().contains("warning: 1 line(s) not fully assigned in 'Asset Classes': Beta"), run.err());
  }

  @Test
  void jsonHasExactValuesAndUnassignedLines() {
    final var run = CliRunner.run("taxonomy", taxonomyId, "-f", file, "--date", "2025-02-01", "--format", "json");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    final var json = JsonParser.parseString(run.out()).getAsJsonObject();
    assertEquals("1050.18", json.get("total").getAsBigDecimal().toPlainString(), "includes Cash B");
    final var unassigned = json.getAsJsonArray("withoutClassification");
    assertEquals(2, unassigned.size(), run.out());
    assertEquals("Cash B", unassigned.get(0).getAsJsonObject().get("name").getAsString());
    assertEquals("account", unassigned.get(0).getAsJsonObject().get("kind").getAsString());
  }

  @Test
  void rejectsMissingUnknownOrAmbiguousTaxonomy() {
    assertEquals(ExitCode.USAGE, CliRunner.run("taxonomy", "-f", file).exitCode());
    final var unknown = CliRunner.run("taxonomy", "Sectors", "-f", file);
    assertEquals(ExitCode.ABORT, unknown.exitCode());
    assertTrue(unknown.err().contains("taxonomies: 'Asset Classes' (id " + taxonomyId + ")"), unknown.err());
    final var ambiguous = CliRunner.run("taxonomy", "Regions", "-f", file);
    assertEquals(ExitCode.ABORT, ambiguous.exitCode());
    assertTrue(ambiguous.err().contains("give its id"), ambiguous.err());
    assertEquals(ExitCode.ABORT, CliRunner.run("taxonomy", taxonomyId, "-f", file, "--accounts", "nothing").exitCode());
  }
}
