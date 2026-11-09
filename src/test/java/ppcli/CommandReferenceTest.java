// SPDX-License-Identifier: Apache-2.0
package ppcli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import ppcli.command.Command;

class CommandReferenceTest {

  @Test
  void theCommittedReferenceMatchesTheHelp() throws IOException {
    final var committed = Files.readString(Path.of(CommandReference.PATH), StandardCharsets.UTF_8);
    assertEquals(CommandReference.markdown(Command.all()), committed,
        CommandReference.PATH + " is out of date: run ./gradlew generateDocs");
  }

  @Test
  void everyCommandHasASection() {
    final var md = CommandReference.markdown(Command.all());
    Command.all().forEach(c -> assertTrue(md.contains("\n### pp " + c.name() + "\n"), c.name()));
  }

  @Test
  void helpTextBecomesCodeAndEscapedMarkdown() {
    final var names = List.of("check", "apply");
    assertEquals("see `pp check --feeds`, `--from` and `-o` before `<out.xml>`.",
        CommandReference.inline("see pp check --feeds, --from and -o before <out.xml>.", names));
    assertEquals("backup `<name>.<yyyy-mm-dd>.pre-<slug>.xml` (-2, 1 &lt; 2, x \\* y, `$PP_FILE`)",
        CommandReference.inline("backup <name>.<yyyy-mm-dd>.pre-<slug>.xml (-2, 1 < 2, x * y, $PP_FILE)", names));
    assertEquals("`pp apply` store them, not pp applying", CommandReference.inline("pp apply store them, not pp "
        + "applying", names));
  }
}
