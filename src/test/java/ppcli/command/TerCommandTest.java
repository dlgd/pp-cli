// SPDX-License-Identifier: Apache-2.0
package ppcli.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import name.abuchen.portfolio.model.AttributeType;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.ClientFactory;
import name.abuchen.portfolio.model.Security;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import ppcli.cli.ExitCode;
import ppcli.portfolio.AccountAttributes;
import ppcli.portfolio.PortfolioFiles;
import ppcli.portfolio.Resolver;
import ppcli.portfolio.SecurityAttributes;
import ppcli.testing.CliRunner;
import ppcli.testing.Fixtures;

/**
 * {@code pp securities --attributes} and {@code pp ter} on the applied fixture (Alpha 440.99 and Beta 21.23 in
 * Depot, Beta 10.00 in Depot 2), with a TER of 0.2% and a user-defined "Domicile" on Alpha and no TER on Beta.
 */
class TerCommandTest {
  @TempDir
  Path dir;
  Path file;

  @BeforeEach
  void setUp() throws IOException {
    final var base = Fixtures.baseFile(dir);
    final var applied = dir.resolve("applied.xml");
    final var run = CliRunner.run("apply", Fixtures.write(dir, "all.csv", ApplyCommandTest.ALL_TYPES), "-f", base, "-o",
        applied);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());

    final var client = PortfolioFiles.load(applied);
    final var alpha = Resolver.security(client, Fixtures.ALPHA_ISIN, null, null);
    alpha.getAttributes().put(type(client, "ter", "Total Expense Ratio (TER)", Double.class,
        AttributeType.PercentConverter.class), 0.002);
    alpha.getAttributes().put(type(client, "479728b2-aa52-489c-af89-31cce2e3c769", "Domicile", String.class,
        AttributeType.StringConverter.class), "IE");
    file = dir.resolve("fees.xml");
    ClientFactory.save(client, file.toFile());
  }

  private static AttributeType type(final Client client, final String id, final String name, final Class<?> type,
      final Class<? extends AttributeType.Converter> converter) {
    return client.getSettings().getAttributeTypes().filter(t -> id.equals(t.getId())).findFirst().orElseGet(() -> {
      final var created = new AttributeType(id);
      created.setName(name);
      created.setType(type);
      created.setConverter(converter);
      created.setTarget(Security.class);
      client.getSettings().addAttributeType(created);
      return created;
    });
  }

  @Test
  void securitiesListsAttributesByReadableKey() {
    final var text = CliRunner.run("securities", "-f", file, "alpha", "--attributes");
    assertEquals(ExitCode.OK, text.exitCode(), text.err());
    assertTrue(text.out().contains("ter=0.2%; Domicile=IE"), text.out());

    final var json = JsonParser.parseString(CliRunner.run("securities", "-f", file, "--attributes", "--format",
        "json").out())
        .getAsJsonArray();
    final var attributes = json.get(0).getAsJsonObject().getAsJsonObject("attributes");
    assertEquals("0.002", attributes.get("ter").getAsBigDecimal().toPlainString());
    assertEquals("IE", attributes.get("Domicile").getAsString());
    assertTrue(json.get(1).getAsJsonObject().getAsJsonObject("attributes").isEmpty(), "Beta has none");
    assertTrue(JsonParser.parseString(CliRunner.run("securities", "-f", file, "--format",
        "json").out()).getAsJsonArray()
        .get(0).getAsJsonObject().get("attributes").isJsonNull(), "only with --attributes");
  }

  @Test
  void terWeightsByValuePerAccountAndOverall() {
    final var run = CliRunner.run("ter", "-f", file, "--date", "2025-02-01");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    final var out = run.out();
    assertTrue(out.matches("(?s).*\\n  Depot\\s+462\\.22\\s+440\\.99\\s+0\\.20%\\s+0\\.88\\s+1\\n.*"), out);
    assertTrue(out.matches("(?s).*\\n  Depot 2\\s+10\\.00\\s+0\\.00\\s+-\\s+0\\.00\\s+1\\n.*"), out);
    assertTrue(out.matches("(?s).*\\n  TOTAL\\s+472\\.22\\s+440\\.99\\s+0\\.20%\\s+0\\.88\\s+2\\n.*"), out);
    assertTrue(out.contains("without TER: 2 lines, 31.23"), out);
    assertTrue(out.matches("(?s).*Depot\\s+Beta\\s+XX0000000002\\s+21\\.23.*"), out);
    assertTrue(run.err().contains("warning: 2 held line(s) without a TER"), run.err());
  }

  @Test
  void terJsonAndSelection() {
    final var run = CliRunner.run("ter", "-f", file, "--accounts", "depot 2", "--date", "2025-02-01", "--format",
        "json");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    final var json = JsonParser.parseString(run.out()).getAsJsonObject();
    assertEquals(1, json.getAsJsonArray("securitiesAccounts").size());
    assertTrue(json.getAsJsonObject("total").get("ter").isJsonNull());

    final var all = JsonParser.parseString(CliRunner.run("ter", "-f", file, "--date", "2025-02-01", "--format",
        "json").out())
        .getAsJsonObject().getAsJsonObject("total");
    assertEquals("0.002000", all.get("ter").getAsBigDecimal().toPlainString());
    assertEquals(ExitCode.ABORT, CliRunner.run("ter", "-f", file, "--accounts", "cash").exitCode());
  }

  @Test
  void setSecuritySetsAndClearsAttributesByKey() throws IOException {
    final var out = dir.resolve("out.xml");
    final var csv = Fixtures.write(dir, "ter.csv", """
        Type,Cash Account,Securities Account,Offset Account,Filter,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,\
        Fees,Taxes,Note,Quote Feed,Target
        SetSecurity,,,,,,,XX0000000002,,,,,,,,ter=0.35%;domicile=LU
        SetSecurity,,,,,,,XX0000000001,,,,,,,,TER=;Domicile=FR
        """);
    final var run = CliRunner.run("apply", csv, "-f", file, "-o", out);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains("~ security Beta: ter  -> 0.35%, domicile  -> LU"), run.out());
    assertTrue(run.out().contains("~ security Alpha Fund: ter 0.2% -> , domicile IE -> FR"), run.out());
    final var client = PortfolioFiles.load(out);
    assertEquals("0.0035", SecurityAttributes.fraction(client, Resolver.security(client, "XX0000000002", null, null),
        SecurityAttributes.TER).orElseThrow().toPlainString());
    assertTrue(SecurityAttributes.fraction(client, Resolver.security(client, Fixtures.ALPHA_ISIN, null, null),
        SecurityAttributes.TER).isEmpty());
    final var cmp = CliRunner.run("diff", file, out);
    assertTrue(cmp.out().contains("~ Beta: ter  -> 0.35%, Domicile  -> LU"), cmp.out());

    for (final var target : new String[] {"ter=0.35", "ter=abc%", "colour=red"}) {
      final var bad = CliRunner.run("apply", Fixtures.write(dir, "bad.csv",
          "Type,ISIN,Target\nSetSecurity,XX0000000002," + target + "\n"), "-f", file, "-o", out);
      assertEquals(ExitCode.ABORT, bad.exitCode(), target);
    }
    assertTrue(CliRunner.run("apply", Fixtures.write(dir, "bad.csv",
        "Type,ISIN,Target\nSetSecurity,XX0000000002,colour=red\n"), "-f", file, "-o", out).err().contains("ter, "),
            "lists the keys");
  }

  @Test
  void contractFeesAddToTheFundCostsAndMissingTersBecomeRows() {
    final var run = CliRunner.run("ter", "-f", file, "--contract-fees", "Depot=0.5%", "--format", "json");
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    final var root = JsonParser.parseString(run.out()).getAsJsonObject();
    final var depot = root.getAsJsonArray("securitiesAccounts").get(0).getAsJsonObject();
    assertEquals("0.005", depot.get("contractFee").getAsBigDecimal().toPlainString());
    // 0.5% of 440.99 + 21.23
    assertEquals("2.31", depot.getAsJsonObject("summary").get("contractCost").getAsBigDecimal().toPlainString());
    final var total = root.getAsJsonObject("total");
    assertEquals(0, total.get("totalCost").getAsBigDecimal()
        .compareTo(total.get("yearlyCost").getAsBigDecimal().add(new java.math.BigDecimal("2.31"))), total.toString());
    assertTrue(CliRunner.run("ter", "-f", file, "--contract-fees", "Depot=0.5%").out().contains("total/year"));
    assertEquals(ExitCode.USAGE, CliRunner.run("ter", "-f", file, "--contract-fees", "Depot=0.5").exitCode());
    assertEquals(ExitCode.ABORT, CliRunner.run("ter", "-f", file, "--contract-fees", "Nowhere=0.5%").exitCode());

    final var changes = CliRunner.run("ter", "-f", file, "--format", "changes");
    assertEquals("""
        Type,Cash Account,Securities Account,Offset Account,Filter,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,\
        Fees,Taxes,Note,Quote Feed,Target
        SetSecurity,,,,,,,XX0000000002,,,,,,,,ter=?%
        """, changes.out());
  }

  @Test
  void setAccountStoresContractFeesThatTerReadsAndTheOptionOverrides() throws IOException {
    final var out = dir.resolve("out.xml");
    final var run = CliRunner.run("apply", Fixtures.write(dir, "fees.csv", """
        Type,Cash Account,Securities Account,Offset Account,Filter,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,\
        Fees,Taxes,Note,Quote Feed,Target
        SetAccount,,Depot,,,,,,,,,,,,,contractFee=0.5%
        SetAccount, Cash B ,,,,,,,,,,,,,,ContractFee=0.75%
        """), "-f", file, "-o", out);
    assertEquals(ExitCode.OK, run.exitCode(), run.err());
    assertTrue(run.out().contains("~ securities account Depot: contractFee  -> 0.5%\n~ deposit account Cash B: "
        + "contractFee  -> 0.75%"),
        run.out());
    final var client = PortfolioFiles.load(out);
    assertEquals(2, client.getSettings().getAttributeTypes()
        .filter(t -> AccountAttributes.CONTRACT_FEE_NAME.equals(t.getName())).count(), "one per kind of account");
    assertEquals("0.005", AccountAttributes.contractFee(client, Resolver.portfolio(client, "Depot")).orElseThrow()
        .toPlainString());

    // Depot: 0.5% of 461.22... (2.31); Cash B: 0.75% of its 60.00 balance
    final var root = JsonParser.parseString(CliRunner.run("ter", "-f", out, "--format",
        "json").out()).getAsJsonObject();
    assertEquals("0.005", root.getAsJsonArray("securitiesAccounts").get(0).getAsJsonObject().get("contractFee")
        .getAsBigDecimal().toPlainString());
    final var cashB = root.getAsJsonArray("deposits").get(0).getAsJsonObject();
    assertEquals("Cash B", cashB.get("name").getAsString());
    assertEquals("60.00", cashB.get("value").getAsBigDecimal().toPlainString());
    assertEquals("0.45", cashB.get("contractCost").getAsBigDecimal().toPlainString());
    assertEquals("2.76", root.getAsJsonObject("total").get("contractCost").getAsBigDecimal().toPlainString());
    assertEquals("532.22", root.getAsJsonObject("total").get("value").getAsBigDecimal().toPlainString());
    final var text = CliRunner.run("ter", "-f", out);
    assertTrue(text.out().matches("(?s).*\\n  Cash B\\s+60\\.00\\s+0\\.75%\\s+0\\.45\\s+0\\.45\\n.*"), text.out());
    assertTrue(text.err().contains("2 held line(s) without a TER, 31.23 EUR"), text.err());

    final var overridden = JsonParser.parseString(CliRunner.run("ter", "-f", out, "--contract-fees",
        "Depot=0.6%;Cash B=0%", "--format", "json").out()).getAsJsonObject();
    assertEquals("0.006", overridden.getAsJsonArray("securitiesAccounts").get(0).getAsJsonObject().get("contractFee")
        .getAsBigDecimal().toPlainString());
    assertTrue(overridden.getAsJsonArray("deposits").isEmpty());

    final var cmp = CliRunner.run("diff", file, out).out();
    assertTrue(cmp.contains("~ SECURITIES ACCOUNT Depot: contractFee  -> 0.5%\n"), cmp);
    assertTrue(cmp.contains("~ DEPOSIT ACCOUNT Cash B: contractFee  -> 0.75%\n"), cmp);

    final var again = CliRunner.run("apply", Fixtures.write(dir, "clear.csv", """
        Type,Cash Account,Securities Account,Offset Account,Filter,Date,Security Name,ISIN,Ticker Symbol,Shares,Value,\
        Fees,Taxes,Note,Quote Feed,Target
        SetAccount,,Depot,,,,,,,,,,,,,contractFee=
        SetAccount,Cash B,,,,,,,,,,,,,,contractFee=0.75%
        SetAccount,,Depot 2,,,,,,,,,,,,,contractFee=
        """), "-f", out, "-o", dir.resolve("again.xml"));
    assertEquals(ExitCode.OK, again.exitCode(), again.err());
    assertTrue(again.out().contains("~ securities account Depot: contractFee 0.5% -> \n"), again.out());
    assertTrue(again.out().contains("  deposit account Cash B: contractFee 0.75% (unchanged)\n"), again.out());
    assertTrue(again.out().contains("  securities account Depot 2: contractFee  (unchanged)\n"), again.out());
    final var cleared = PortfolioFiles.load(dir.resolve("again.xml"));
    assertTrue(AccountAttributes.contractFee(cleared, Resolver.portfolio(cleared, "Depot")).isEmpty());
  }

  @ParameterizedTest(name = "{0}")
  @CsvSource(delimiter = '|', textBlock = """
      no percent sign  | SetAccount,Depot,,contractFee=0.5     | contractFee is a percentage: write it with a % sign,\
       e.g. 0.6%
      bad percentage   | SetAccount,Depot,,contractFee=abc%    | bad percentage 'abc%'
      negative         | SetAccount,Depot,,contractFee=-1%     | cannot be negative
      unknown key      | SetAccount,Depot,,colour=red          | unknown key 'colour' (contractfee)
      unknown account  | SetAccount,Nowhere,,contractFee=1%    | no deposit account or securities account 'Nowhere'
      no target        | SetAccount,Depot,,                    | column Target is required
      unused column    | SetAccount,Depot,2025-01-01,contractFee=1% | column Date is not used by SetAccount
      """)
  void setAccountAborts(final String name, final String row, final String message) throws IOException {
    final var out = dir.resolve("bad.xml");
    final var run = CliRunner.run("apply", Fixtures.write(dir, "bad.csv", "Type,Cash Account,Date,Target\n"
        + row + "\n"), "-f", file, "-o", out);
    assertEquals(ExitCode.ABORT, run.exitCode(), run.out());
    assertTrue(run.err().contains(message), run.err());
    assertFalse(Files.exists(out));
  }
}
