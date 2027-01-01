// SPDX-License-Identifier: Apache-2.0
package ppcli.boot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PpInstallTest {
  @TempDir
  Path dir;

  private Path plugins(final Path install, final String... jars) throws IOException {
    final var plugins = Files.createDirectories(install.resolve("plugins"));
    for (final var jar : jars) {
      Files.createFile(plugins.resolve(jar));
    }
    return plugins;
  }

  @Test
  void picksTheHighestCoreAndDropsUiAndLauncherJars() throws IOException {
    final var plugins = plugins(dir, "name.abuchen.portfolio_0.9.0.jar", "name.abuchen.portfolio_0.10.0.jar",
        "name.abuchen.portfolio.ui_0.10.0.jar", "org.eclipse.equinox.launcher_1.jar", "osgi.bootstrap_1.jar",
        "pdfbox_3.jar", "com.google.gson_2.14.0.jar", "notes.txt");
    Files.createDirectories(plugins.resolve("name.abuchen.zulu.jre.win32.x86_64_21.0.5"));
    assertEquals(List.of("name.abuchen.portfolio_0.10.0.jar", "com.google.gson_2.14.0.jar",
            "org.eclipse.equinox.launcher_1.jar"),
        PpInstall.classpath(plugins).stream().map(p -> p.getFileName().toString()).toList());
    assertEquals(Optional.of("0.10.0"), PpInstall.coreVersion(plugins));
  }

  @Test
  void ppPluginsWins() throws IOException {
    final var plugins = plugins(dir, "name.abuchen.portfolio_0.90.0.jar");
    assertEquals(plugins, PpInstall.locate(Map.of("PP_PLUGINS", plugins.toString()), dir, "Linux", dir));
    final var e = assertThrows(IllegalStateException.class,
        () -> PpInstall.locate(Map.of("PP_PLUGINS", dir.toString()), dir, "Linux", dir));
    assertTrue(e.getMessage().startsWith("PP_PLUGINS=" + dir + " is not a Portfolio Performance plugins folder"),
        e.getMessage());
  }

  @Test
  void findsThePluginsOfTheBundledJava() throws IOException {
    final var plugins = plugins(dir.resolve("PortfolioPerformance"), "name.abuchen.portfolio_0.90.0.jar");
    final var javaHome = Files.createDirectories(plugins.resolve("name.abuchen.zulu.jre.win32.x86_64_21.0.5/jre"));
    assertEquals(plugins, PpInstall.locate(Map.of(), javaHome, "Windows 11", dir.resolve("home")));
  }

  @Test
  void searchesThePlatformsInstallFolders() throws IOException {
    final var home = dir.resolve("home");
    final var local = dir.resolve("local");
    final var plugins = plugins(local.resolve("Programs/PortfolioPerformance"), "name.abuchen.portfolio_0.90.0.jar");
    assertEquals(plugins, PpInstall.locate(Map.of("LOCALAPPDATA", local.toString()), dir, "Windows 11", home));

    final var linux = plugins(home.resolve(".local/share/portfolio"), "name.abuchen.portfolio_0.90.0.jar");
    assertEquals(linux, PpInstall.locate(Map.of(), dir, "Linux", home));

    assertTrue(PpInstall.candidates(Map.of(), "Mac OS X", home)
        .contains(Path.of("/Applications/PortfolioPerformance.app/Contents/Eclipse/plugins")));
    assertTrue(PpInstall.candidates(Map.of(), "Linux", home)
        .contains(Path.of("/opt/portfolio-performance-bin/plugins")));
  }

  @Test
  void notFoundListsWhereItLooked() {
    // Windows without environment variables: only folders below home, so a PP installed on this machine is not found.
    final var e = assertThrows(IllegalStateException.class,
        () -> PpInstall.locate(Map.of(), dir, "Windows 11", dir.resolve("home")));
    assertTrue(e.getMessage().startsWith("Portfolio Performance not found. Install it, or set PP_PLUGINS"),
        e.getMessage());
    assertTrue(e.getMessage().contains(dir.resolve("home/PortfolioPerformance/plugins").toString()), e.getMessage());
  }
}
