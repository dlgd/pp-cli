// SPDX-License-Identifier: Apache-2.0
package ppcli.boot;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class BootTest {
  @Test
  void stderrFilterDropsNoiseLinesOnly() throws IOException {
    final var out = new ByteArrayOutputStream();
    final var filter = new Boot.LineFilter(out);
    filter.write(("WARNING: org.eclipse noise\nwarning: Fund: no price on 2025-01-02\nStatus INFO: x\n"
        + "ABORT: not found").getBytes(StandardCharsets.UTF_8));
    filter.flush();
    assertEquals("warning: Fund: no price on 2025-01-02\n", out.toString(StandardCharsets.UTF_8),
        "a partial line waits for its end");
    filter.drain();
    assertEquals("warning: Fund: no price on 2025-01-02\nABORT: not found", out.toString(StandardCharsets.UTF_8));
  }
}
