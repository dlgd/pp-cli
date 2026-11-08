// SPDX-License-Identifier: Apache-2.0
package ppcli.boot;

import java.io.ByteArrayOutputStream;
import java.io.FileDescriptor;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.reflect.InvocationTargetException;
import java.net.MalformedURLException;
import java.net.URISyntaxException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.jar.JarFile;
import java.util.regex.Pattern;

/**
 * Entry point of {@code pp-cli.jar} ({@code java -jar pp-cli.jar ...}): finds the local Portfolio Performance
 * installation ({@link PpInstall}), loads pp-cli and PP's jars in a class loader of their own and runs
 * {@code ppcli.Main}. Touches no PP class itself, so it works before PP is on the class path.
 */
public final class Boot {
  /** Manifest attribute: the PP core version pp-cli was compiled against. */
  public static final String BUILT_FOR = "PP-Core-Version";

  /** PP's harmless noise on stderr (missing OSGi platform). */
  static final Pattern NOISE = Pattern.compile("WARNING|Status INFO");

  /** Set in the restarted JVM (see {@link #quietUnsafe}). */
  static final String CHILD_ENV = "PP_CLI_RESTARTED";

  /** Silences the JDK's sun.misc.Unsafe warnings; Java 21 rejects it as unknown, so it is only passed to 24+. */
  static final String UNSAFE_OPTION = "--sun-misc-unsafe-memory-access=allow";

  private Boot() {}

  /** Runs {@code pp args...}; exits with 1 when PP cannot be found or does not match this build. */
  public static void main(final String[] args) throws Throwable {
    quietUnsafe(args);
    final var filter = new LineFilter(new FileOutputStream(FileDescriptor.err));
    Runtime.getRuntime().addShutdownHook(new Thread(filter::drain));
    System.setErr(new PrintStream(filter, true,
        Optional.ofNullable(System.getProperty("stderr.encoding")).map(Charset::forName)
            .orElse(Charset.defaultCharset())));
    final Path plugins;
    final ClassLoader loader;
    final Path self = self();
    try {
      plugins = PpInstall.locate(System.getenv(), Path.of(System.getProperty("java.home")),
          System.getProperty("os.name", ""), Path.of(System.getProperty("user.home")));
      final var urls = new ArrayList<URL>();
      urls.add(url(self));
      for (final var jar : PpInstall.classpath(plugins)) {
        urls.add(url(jar));
      }
      if (args.length == 1 && args[0].equals("--classpath")) {
        // For one-off programs against PP's API: java -cp "<this>" Fix.java
        System.out.println(String.join(File.pathSeparator, PpInstall.classpath(plugins).stream()
            .map(Path::toString).toList()));
        System.exit(0);
      }
      loader = new URLClassLoader("pp-cli", urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader());
    } catch (final IllegalStateException e) {
      System.err.println("pp: " + e.getMessage());
      System.exit(1);
      return;
    }
    Thread.currentThread().setContextClassLoader(loader);
    try {
      loader.loadClass("ppcli.Main").getMethod("main", String[].class).invoke(null, (Object) args);
    } catch (final InvocationTargetException e) {
      if (e.getCause() instanceof LinkageError linkage) {
        System.err.println("pp: this pp-cli build does not work with your Portfolio Performance ("
            + mismatch(self, plugins) + "): " + linkage);
        System.err.println("pp: update pp-cli, or rebuild it from source against your installation "
            + "(./gradlew assemble)");
        System.exit(1);
      }
      throw e.getCause();
    } catch (final LinkageError e) {
      System.err.println("pp: cannot start pp-cli (" + mismatch(self, plugins) + "): " + e);
      System.exit(1);
    }
  }

  /**
   * On Java 24+, PP's XStream makes the JDK print four {@code sun.misc.Unsafe} warnings straight to the process's
   * stderr, which no in-process filter can catch. The option that silences them is unknown to Java 21 (the one PP
   * bundles), so a launcher cannot always pass it: restart once with it instead and exit with the child's code.
   */
  private static void quietUnsafe(final String[] args) throws IOException, InterruptedException {
    if (Runtime.version().feature() < 24 || System.getenv(CHILD_ENV) != null) {
      return;
    }
    final var exe = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")
        ? "java.exe" : "java";
    final var command = new ArrayList<String>();
    command.add(Path.of(System.getProperty("java.home"), "bin", exe).toString());
    command.add(UNSAFE_OPTION);
    command.add("-jar");
    command.add(self().toString());
    command.addAll(List.of(args));
    final var builder = new ProcessBuilder(command).inheritIO();
    builder.environment().put(CHILD_ENV, "1");
    System.exit(builder.start().waitFor());
  }

  private static String mismatch(final Path self, final Path plugins) {
    return "built for PP " + builtFor(self).orElse("?") + ", found PP " + PpInstall.coreVersion(plugins).orElse("?")
        + " in " + plugins;
  }

  /** The PP core version recorded in the jar's manifest at build time. */
  static Optional<String> builtFor(final Path jar) {
    try (var file = new JarFile(jar.toFile())) {
      return Optional.ofNullable(file.getManifest()).map(m -> m.getMainAttributes().getValue(BUILT_FOR));
    } catch (final IOException e) {
      return Optional.empty();
    }
  }

  private static Path self() {
    try {
      return Path.of(Boot.class.getProtectionDomain().getCodeSource().getLocation().toURI());
    } catch (final URISyntaxException e) {
      throw new IllegalStateException(e);
    }
  }

  private static URL url(final Path path) {
    try {
      return path.toUri().toURL();
    } catch (final MalformedURLException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Passes complete lines through, dropping those matching {@link #NOISE}. */
  static final class LineFilter extends OutputStream {
    private final OutputStream out;
    private final ByteArrayOutputStream line = new ByteArrayOutputStream();

    LineFilter(final OutputStream out) {
      this.out = out;
    }

    @Override
    public synchronized void write(final int b) throws IOException {
      line.write(b);
      if (b == '\n') {
        emit();
      }
    }

    @Override
    public synchronized void write(final byte[] b, final int off, final int len) throws IOException {
      for (var i = off; i < off + len; i++) {
        write(b[i]);
      }
    }

    @Override
    public synchronized void flush() throws IOException {
      // Keep a partial line until its end: its content decides whether it is noise.
      out.flush();
    }

    @Override
    public synchronized void close() throws IOException {
      emit();
      out.close();
    }

    /** Writes a pending partial line (at exit). */
    synchronized void drain() {
      try {
        emit();
      } catch (final IOException e) {
        // stderr is gone: nothing left to report to
      }
    }

    private void emit() throws IOException {
      if (line.size() > 0 && !NOISE.matcher(line.toString(Charset.defaultCharset())).find()) {
        line.writeTo(out);
        out.flush();
      }
      line.reset();
    }
  }
}
