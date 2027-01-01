// SPDX-License-Identifier: Apache-2.0
// pp-cli build.
//
// Portfolio Performance (PP) is not published to Maven Central: the code compiles and runs against the jars of the
// local PP installation (directory PP_PLUGINS, else the platform's usual install folder). They are never copied or
// redistributed. Gson and commons-csv are taken from that same directory. At run time ppcli.boot.Boot finds them the
// same way (ppcli.boot.PpInstall): keep the folder list and the jar selection below in sync with it.

plugins {
    java
}

group = "ppcli"
version = providers.gradleProperty("ppCliVersion").getOrElse("0.1.0-SNAPSHOT")

val junitVersion = "6.1.3"

/** PP_PLUGINS, else the first usual install folder holding PP's core jar (as ppcli.boot.PpInstall.candidates). */
fun defaultPluginsDir(): File {
    val home = System.getProperty("user.home")
    val os = System.getProperty("os.name").lowercase()
    val candidates = when {
        os.startsWith("windows") -> listOfNotNull(
            System.getenv("LOCALAPPDATA")?.let { "$it/Programs/PortfolioPerformance" },
            System.getenv("ProgramFiles")?.let { "$it/PortfolioPerformance" },
            System.getenv("ProgramFiles")?.let { "$it/Portfolio Performance" },
            "$home/PortfolioPerformance", "$home/portfolio",
        ).map { "$it/plugins" }
        os.startsWith("mac") -> listOf("/Applications", "$home/Applications").flatMap {
            listOf("$it/PortfolioPerformance.app/Contents/Eclipse/plugins",
                "$it/Portfolio Performance.app/Contents/Eclipse/plugins")
        }
        else -> listOf("$home/.local/share/portfolio", "/opt/portfolio", "/opt/PortfolioPerformance",
            "/opt/portfolio-performance-bin", "/usr/lib/portfolio", "$home/portfolio", "$home/PortfolioPerformance")
            .map { "$it/plugins" }
    }.map(::file)
    return candidates.firstOrNull { dir -> dir.listFiles()?.any { coreVersion(it) != null } == true }
        ?: candidates.first()
}

val ppPluginsDir: File = providers.environmentVariable("PP_PLUGINS").map(::file).getOrElse(defaultPluginsDir())

/** Version of a `name.abuchen.portfolio_<version>.jar`, or null for any other file. */
fun coreVersion(jar: File): List<Int>? =
    Regex("""name\.abuchen\.portfolio_(\d+(?:\.\d+)*)\.jar""").matchEntire(jar.name)
        ?.groupValues?.get(1)?.split('.')?.map(String::toInt)

/**
 * PP's classpath: the highest core version plus every other plugin jar, except other core versions, UI bundles and the
 * OSGi launcher bits (same rules as PP's own headless use).
 */
fun ppClasspath(dir: File): List<File> {
    require(dir.isDirectory) {
        "Portfolio Performance plugins not found in $dir (install PP or set PP_PLUGINS)"
    }
    val jars = dir.listFiles { f -> f.isFile && f.name.endsWith(".jar") }.orEmpty().sortedBy { it.name }
    val versionOrder = Comparator<List<Int>> { a, b ->
        a.zip(b).map { (x, y) -> x.compareTo(y) }.firstOrNull { it != 0 } ?: a.size.compareTo(b.size)
    }
    val core = jars.filter { coreVersion(it) != null }.maxWithOrNull(compareBy(versionOrder) { coreVersion(it)!! })
        ?: error("no name.abuchen.portfolio_<version>.jar in $dir")
    val others = jars.filter {
        coreVersion(it) == null && !it.name.contains(".ui_") && !it.name.contains("bootstrap") && !it.name.contains("pdfbox")
    }
    return listOf(core) + others
}

val portfolioPerformance = files(provider { ppClasspath(ppPluginsDir) })

/** The PP core version compiled against, recorded in the manifest so Boot can name it on a mismatch. */
val ppCoreVersion: String = ppPluginsDir.listFiles().orEmpty().mapNotNull(::coreVersion)
    .maxWithOrNull { a, b ->
        a.zip(b).map { (x, y) -> x.compareTo(y) }.firstOrNull { it != 0 } ?: a.size.compareTo(b.size)
    }
    ?.joinToString(".") ?: "?"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation(portfolioPerformance)

    testImplementation(platform("org.junit:junit-bom:$junitVersion"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(listOf("-Xlint:all,-serial,-processing,-classfile,-options", "-Werror"))
}

tasks.jar {
    archiveFileName = "pp-cli.jar"
    into("META-INF") {
        from("LICENSE", "NOTICE")
    }
    manifest {
        attributes(
            "Main-Class" to "ppcli.boot.Boot",
            "PP-Core-Version" to ppCoreVersion,
            "Implementation-Title" to "pp-cli",
            "Implementation-Version" to project.version,
            "Bundle-License" to "Apache-2.0",
        )
    }
}

tasks.javadoc {
    (options as StandardJavadocDocletOptions).apply {
        encoding = "UTF-8"
        addStringOption("Xdoclint:all,-missing", "-quiet")
    }
}

tasks.test {
    // CommandReferenceTest compares this file with the help of the commands.
    inputs.file("docs/commands.md").withPathSensitivity(PathSensitivity.RELATIVE)
    useJUnitPlatform {
        excludeTags("network")
    }
}

val generateDocs = tasks.register<JavaExec>("generateDocs") {
    description = "Writes docs/commands.md from the help of each command (checked by CommandReferenceTest)."
    group = "documentation"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = "ppcli.CommandReference"
    args("docs/commands.md")
}

val networkTest = tasks.register<Test>("networkTest") {
    description = "Runs the tests that call online quote services (Yahoo)."
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform {
        includeTags("network")
    }
}

/**
 * The release archive build/distributions/pp-cli-<version>.zip: the jar, both launchers, docs and skills in a
 * pp-cli/ folder. Unzip anywhere and run pp (Linux, macOS) or pp.cmd (Windows).
 */
val distZip = tasks.register<Zip>("distZip") {
    description = "Builds the release archive with the jar, the launchers, the docs and the skills."
    group = "distribution"
    archiveFileName = "pp-cli-${project.version}.zip"
    destinationDirectory = layout.buildDirectory.dir("distributions")
    into("pp-cli") {
        from(tasks.jar)
        from("pp") { filePermissions { unix("rwxr-xr-x") } }
        from("pp.cmd", "LICENSE", "NOTICE", "README.md", "CHANGELOG.md")
        into("docs") { from("docs") }
        into("skills") { from("skills") }
    }
}
