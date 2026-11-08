// SPDX-License-Identifier: Apache-2.0
package ppcli.portfolio;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Locale;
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
    if (!file.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".xml")) {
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
      replace(tmp, out);
    } catch (final IOException e) {
      throw CliException.abort("cannot write " + out.getFileName() + ": " + e.getMessage());
    } finally {
      deleteQuietly(tmp);
    }
  }

  /** How long {@link #replace} retries while another program holds the target open. */
  static final Duration LOCK_WAIT = Duration.ofSeconds(5);

  /**
   * Moves {@code tmp} over {@code target}: atomically where the file system supports it, else a plain replacing move.
   * On Windows a file open in another program (antivirus, search indexer, OneDrive or Dropbox client) cannot be
   * replaced for a moment: retries for {@link #LOCK_WAIT}, then fails naming the likely cause.
   *
   * @param tmp a file in the same directory as {@code target}
   * @param target the file to create or replace
   * @throws IOException when the move fails ({@code tmp} is left in place)
   */
  public static void replace(final Path tmp, final Path target) throws IOException {
    final var deadline = System.nanoTime() + LOCK_WAIT.toNanos();
    while (true) {
      try {
        try {
          Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (final AtomicMoveNotSupportedException e) {
          Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return;
      } catch (final FileSystemException e) {
        final var locked = e instanceof AccessDeniedException || e.getClass() == FileSystemException.class;
        if (!locked) {
          throw e;
        }
        if (System.nanoTime() > deadline) {
          throw new IOException(target.getFileName() + " is in use by another program (Portfolio Performance, a sync "
              + "client such as OneDrive or Dropbox, an antivirus?): " + e.getMessage(), e);
        }
        try {
          Thread.sleep(250);
        } catch (final InterruptedException interrupted) {
          Thread.currentThread().interrupt();
          throw e;
        }
      }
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
