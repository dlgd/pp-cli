// SPDX-License-Identifier: Apache-2.0
package ppcli.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class StreamsTest {
  @Test
  void printlnEndsLinesWithLfOnEveryPlatform() {
    final var bytes = new ByteArrayOutputStream();
    final var out = Streams.lf(bytes, StandardCharsets.UTF_8);
    out.println("Épargne €");
    out.println(42);
    out.println((Object) null);
    out.println();
    assertEquals("Épargne €\n42\nnull\n\n", bytes.toString(StandardCharsets.UTF_8));
  }
}
