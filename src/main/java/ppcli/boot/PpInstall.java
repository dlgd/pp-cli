// SPDX-License-Identifier: Apache-2.0
package ppcli.boot;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The local Portfolio Performance installation: where its {@code plugins} folder is and which of its jars pp-cli runs
 * against. Uses only the JDK, so it can run before PP's jars are on the class path.
 *
 * <p>The jar selection mirrors {@code ppClasspath} in {@code build.gradle.kts}; keep both in sync.
 */
public final class PpInstall {
  /** Environment variable naming the {@code plugins} folder explicitly. */
  public static final String PLUGINS_ENV = "PP_PLUGINS";

  private static final Pattern CORE = Pattern.compile("name\\.abuchen\\.portfolio_(\\d+(?:\\.\\d+)*)\\.jar");

  private PpInstall() {}

  /**
   * The {@code plugins} folder: {@value #PLUGINS_ENV} if set, else the one of the PP whose bundled Java runs this
   * process, else the first default location of the platform that holds PP's core jar.
   *
   * @param env environment variables
   * @param javaHome {@code java.home} of the running JVM
   * @param os {@code os.name}
   * @param home {@code user.home}
   * @throws IllegalStateException with a message listing what was tried, when nothing is found
   */
  public static Path locate(final Map<String, String> env, final Path javaHome, final String os, final Path home) {
    final var explicit = env.get(PLUGINS_ENV);
    if (explicit != null && !explicit.isBlank()) {
      final var dir = Path.of(explicit);
      if (!isPlugins(dir)) {
        throw new IllegalStateException(PLUGINS_ENV + "=" + explicit + " is not a Portfolio Performance plugins folder "
            + "(no name.abuchen.portfolio_<version>.jar in it)");
      }
      return dir;
    }
    final var bundled = bundledPlugins(javaHome);
    if (bundled.isPresent()) {
      return bundled.get();
    }
    final var candidates = candidates(env, os, home);
    return candidates.stream().filter(PpInstall::isPlugins).findFirst().orElseThrow(() -> new IllegalStateException(
        "Portfolio Performance not found. Install it, or set " + PLUGINS_ENV + " to the 'plugins' folder of your "
            + "installation. Looked in:\n  " + String.join("\n  ", candidates.stream().map(Path::toString).toList())));
  }

  /** Default {@code plugins} folders of the platform, most likely first. */
  static List<Path> candidates(final Map<String, String> env, final String os, final Path home) {
    final var name = os.toLowerCase(Locale.ROOT);
    final var dirs = new ArrayList<Path>();
    final Function<String, Optional<Path>> var = key -> Optional.ofNullable(env.get(key))
        .filter(v -> !v.isBlank()).map(Path::of);
    if (name.startsWith("windows")) {
      // The installer's default (LOCALAPPDATA\Programs\PortfolioPerformance), older installs, an unpacked zip.
      var.apply("LOCALAPPDATA").ifPresent(d -> dirs.add(d.resolve("Programs").resolve("PortfolioPerformance")));
      var.apply("ProgramFiles").ifPresent(d -> {
        dirs.add(d.resolve("PortfolioPerformance"));
        dirs.add(d.resolve("Portfolio Performance"));
      });
      dirs.add(home.resolve("PortfolioPerformance"));
      dirs.add(home.resolve("portfolio"));
      return dirs.stream().map(d -> d.resolve("plugins")).toList();
    }
    if (name.startsWith("mac")) {
      for (final var apps : List.of(Path.of("/Applications"), home.resolve("Applications"))) {
        dirs.add(apps.resolve("PortfolioPerformance.app").resolve("Contents").resolve("Eclipse").resolve("plugins"));
        dirs.add(apps.resolve("Portfolio Performance.app").resolve("Contents").resolve("Eclipse").resolve("plugins"));
      }
      return dirs;
    }
    for (final var dir : List.of(home.resolve(".local/share/portfolio"), Path.of("/opt/portfolio"),
        Path.of("/opt/PortfolioPerformance"), Path.of("/opt/portfolio-performance-bin"), Path.of("/usr/lib/portfolio"),
        home.resolve("portfolio"), home.resolve("PortfolioPerformance"))) {
      dirs.add(dir.resolve("plugins"));
    }
    return dirs;
  }

  /**
   * The {@code plugins} folder holding {@code javaHome}, when the JVM is the one PP bundles
   * ({@code plugins/name.abuchen.zulu.jre.<platform>_<version>/jre}).
   */
  static Optional<Path> bundledPlugins(final Path javaHome) {
    for (var dir = javaHome.toAbsolutePath().normalize(); dir != null; dir = dir.getParent()) {
      if (dir.getFileName() != null && dir.getFileName().toString().equals("plugins") && isPlugins(dir)) {
        return Optional.of(dir);
      }
    }
    return Optional.empty();
  }

  /** Whether {@code dir} holds PP's core jar. */
  static boolean isPlugins(final Path dir) {
    return Files.isDirectory(dir) && core(dir).isPresent();
  }

  /** The jars pp-cli runs against: PP's highest core version plus every other plugin jar, minus UI and launcher. */
  public static List<Path> classpath(final Path plugins) {
    final var core = core(plugins).orElseThrow(() -> new IllegalStateException(
        "no name.abuchen.portfolio_<version>.jar in " + plugins));
    try (Stream<Path> files = Files.list(plugins)) {
      final var others = files
          .filter(Files::isRegularFile)
          .filter(f -> {
            final var n = f.getFileName().toString();
            return n.endsWith(".jar") && !CORE.matcher(n).matches() && !n.contains(".ui_") && !n.contains("bootstrap")
                && !n.contains("pdfbox");
          })
          .sorted(Comparator.comparing(f -> f.getFileName().toString()))
          .toList();
      final var all = new ArrayList<Path>();
      all.add(core);
      all.addAll(others);
      return all;
    } catch (final IOException e) {
      throw new IllegalStateException("cannot list " + plugins + ": " + e.getMessage(), e);
    }
  }

  /** The version of PP's core jar in {@code plugins} (e.g. {@code 0.90.0}), if any. */
  public static Optional<String> coreVersion(final Path plugins) {
    return core(plugins).map(PpInstall::version);
  }

  private static Optional<Path> core(final Path plugins) {
    try (Stream<Path> files = Files.list(plugins)) {
      return files.filter(f -> CORE.matcher(f.getFileName().toString()).matches() && Files.isRegularFile(f))
          .max(Comparator.comparing(PpInstall::version, PpInstall::compareVersions));
    } catch (final IOException e) {
      return Optional.empty();
    }
  }

  private static String version(final Path coreJar) {
    final var m = CORE.matcher(coreJar.getFileName().toString());
    return m.matches() ? m.group(1) : "";
  }

  static int compareVersions(final String a, final String b) {
    final var x = a.split("\\.");
    final var y = b.split("\\.");
    for (var i = 0; i < Math.min(x.length, y.length); i++) {
      final var c = Integer.compare(Integer.parseInt(x[i]), Integer.parseInt(y[i]));
      if (c != 0) {
        return c;
      }
    }
    return Integer.compare(x.length, y.length);
  }
}
