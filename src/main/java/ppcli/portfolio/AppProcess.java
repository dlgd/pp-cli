// SPDX-License-Identifier: Apache-2.0
package ppcli.portfolio;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Detects a running Portfolio Performance application: any process whose command line contains {@code pattern},
 * other than this process and its ancestors (so {@code pp} never detects itself).
 *
 * @param pattern substring of the command line, normally {@code PortfolioPerformance}
 */
public record AppProcess(String pattern) {
  /** Default pattern: PP's launcher name. */
  public static final String DEFAULT_PATTERN = "PortfolioPerformance";
  /** Environment variable overriding the pattern (for tests run while the real PP is open). */
  public static final String PATTERN_ENV = "PP_CLI_PROC_PATTERN";

  /** The pattern from {@value #PATTERN_ENV}, or {@value #DEFAULT_PATTERN}. */
  public static AppProcess fromEnvironment() {
    return new AppProcess(Optional.ofNullable(System.getenv(PATTERN_ENV))
        .filter(s -> !s.isBlank())
        .orElse(DEFAULT_PATTERN));
  }

  /** The first matching process, if any. */
  public Optional<ProcessHandle> findRunning() {
    final var own = Stream.iterate(Optional.of(ProcessHandle.current()), Optional::isPresent,
            h -> h.flatMap(ProcessHandle::parent))
        .map(h -> h.orElseThrow().pid())
        .collect(Collectors.toSet());
    return ProcessHandle.allProcesses()
        .filter(h -> !own.contains(h.pid()))
        .filter(h -> commandLine(h).contains(pattern))
        .findFirst();
  }

  private static final boolean PROC = Files.isDirectory(Path.of("/proc/self"));

  private static String commandLine(final ProcessHandle process) {
    // Linux: /proc/<pid>/cmdline shows argv[0] as the process set it; ProcessHandle.Info only knows the executable.
    // Windows and macOS: the executable's path (...\PortfolioPerformance.exe,
    // PortfolioPerformance.app/Contents/MacOS/PortfolioPerformance).
    if (PROC) {
      try {
        return new String(Files.readAllBytes(Path.of("/proc", Long.toString(process.pid()), "cmdline")),
            StandardCharsets.UTF_8).replace('\0', ' ');
      } catch (final IOException | RuntimeException e) {
        // process gone or not readable: fall back to what the JDK knows
      }
    }
    final var info = process.info();
    return info.commandLine().orElse("") + " " + info.command().orElse("");
  }
}
