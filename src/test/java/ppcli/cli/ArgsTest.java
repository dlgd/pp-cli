// SPDX-License-Identifier: Apache-2.0
package ppcli.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ArgsTest {
  private static Args parse(final String... argv) {
    return Args.parse(List.of(argv), Set.of("json", "yes"), Set.of("from", "topic", "file", "per"));
  }

  @Test
  void separatesPositionalsFlagsAndOptions() {
    final var args = parse("a.xml", "--json", "--from", "2025-01-01", "b", "--topic=x");
    assertEquals(List.of("a.xml", "b"), args.positionalsFrom(0));
    assertTrue(args.flag("json"));
    assertFalse(args.flag("yes"));
    assertEquals(Optional.of(LocalDate.of(2025, 1, 1)), args.dateOption("from"));
    assertEquals(Optional.of("x"), args.option("topic"));
  }

  @Test
  void doubleDashEndsTheOptionsAndNegativeLookingValuesArePositionals() {
    assertEquals(List.of("-1", "--json"), parse("--", "-1", "--json").positionalsFrom(0));
    assertEquals(List.of("-1", "-"), parse("-1", "-").positionalsFrom(0));
  }

  @Test
  void shortOptionsStandForTheLongOnesTheCommandHas() {
    final var args = parse("-f", "a.xml", "-y");
    assertEquals(Optional.of("a.xml"), args.option("file"));
    assertTrue(args.flag("yes"));
    assertEquals("unknown option -n", assertThrows(CliException.class, () -> parse("-n")).getMessage());
    assertEquals("unknown option -q", assertThrows(CliException.class, () -> parse("-q")).getMessage());
  }

  @Test
  void unknownOptionsNameTheirReplacementOrAKnownOneClose() {
    assertEquals("unknown option --by (replaced by --per)", message("--by", "year"));
    assertEquals("unknown option --fro (did you mean --from?)", message("--fro", "x"));
    assertEquals("unknown option --topc (did you mean --topic?)", message("--topc"));
    assertEquals("unknown option --zzz", message("--zzz"));
    assertEquals("option --from given twice", message("--from", "2025-01-01", "--from=2025-01-02"));
  }

  private static String message(final String... argv) {
    return assertThrows(CliException.class, () -> parse(argv)).getMessage();
  }

  @Test
  void rejectsUnknownOptionsAndMissingValues() {
    assertEquals(ExitCode.USAGE, assertThrows(CliException.class, () -> parse("--nope")).exitCode());
    assertEquals(ExitCode.USAGE, assertThrows(CliException.class, () -> parse("--from")).exitCode());
    assertThrows(CliException.class, () -> parse("--json=1"), "a flag takes no value");
  }

  @Test
  void positionalAccessors() {
    final var args = parse("a", "b");
    assertEquals("b", args.positional(1, "second"));
    assertEquals(Optional.empty(), args.optionalPositional(2));
    assertEquals(List.of(), args.positionalsFrom(5));
    final var e = assertThrows(CliException.class, () -> args.positional(2, "third"));
    assertTrue(e.getMessage().contains("<third>"));
    assertThrows(CliException.class, () -> args.requireAtMost(1));
  }

  @Test
  void parsesDates() {
    assertEquals(LocalDate.of(2026, 10, 28), Args.parseDate(" 2026-10-28 "));
    assertEquals(ExitCode.USAGE, assertThrows(CliException.class, () -> Args.parseDate("28/10/2026")).exitCode());
  }
}
