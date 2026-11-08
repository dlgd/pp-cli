// SPDX-License-Identifier: Apache-2.0
package ppcli.portfolio;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Consumer;
import name.abuchen.portfolio.model.Client;
import name.abuchen.portfolio.model.ClientFactory;
import ppcli.cli.CliException;

/** Loads and saves PP files exactly like PP does, through {@link ClientFactory}. Plain {@code .xml} files only. */
public final class PortfolioFiles {
  private PortfolioFiles() {}

  /** Loads a PP XML file. */
  public static Client load(final Path file) {
    if (!Files.isRegularFile(file)) {
      throw CliException.abort("file not found: " + file);
    }
    if (!file.getFileName().toString().endsWith(".xml")) {
      throw CliException.abort("only plain .xml PP files are supported: " + file.getFileName());
    }
    try (InputStream in = Files.newInputStream(file)) {
      return ClientFactory.load(in);
    } catch (final IOException e) {
      throw CliException.abort("cannot load " + file.getFileName() + ": " + e.getMessage());
    }
  }

  /**
   * Saves {@code client} to {@code out} safely: writes a temporary file in the same directory, reloads it and passes
   * the reloaded client to {@code verify} (which may throw to abort), then atomically renames it to {@code out}.
   */
  public static void save(final Client client, final Path out, final Consumer<Client> verify) {
    final var dir = out.toAbsolutePath().getParent();
    final var tmp = dir.resolve("." + out.getFileName() + ".pp-tmp.xml");
    try {
      ClientFactory.save(client, tmp.toFile());
      verify.accept(load(tmp));
      Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } catch (final IOException e) {
      throw CliException.abort("cannot write " + out.getFileName() + ": " + e.getMessage());
    } finally {
      deleteQuietly(tmp);
    }
  }

  /** The canonical path of {@code file}, which may not exist yet (its directory must). */
  public static Path canonical(final Path file) {
    try {
      final var abs = file.toAbsolutePath().normalize();
      return Files.exists(abs) ? abs.toRealPath() : abs.getParent().toRealPath().resolve(abs.getFileName());
    } catch (final IOException e) {
      throw CliException.abort("bad path " + file + ": " + e.getMessage());
    }
  }

  /** Whether both paths denote the same file (after resolving links). */
  public static boolean sameFile(final Path a, final Path b) {
    return canonical(a).equals(canonical(b));
  }

  private static void deleteQuietly(final Path file) {
    try {
      Files.deleteIfExists(file);
    } catch (final IOException ignored) {
      // best effort: a stale temp file is harmless and overwritten next time
    }
  }
}
