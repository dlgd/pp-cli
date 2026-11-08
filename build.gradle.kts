// SPDX-License-Identifier: Apache-2.0
// pp-cli build.
//
// Portfolio Performance (PP) is not published to Maven Central: the code compiles and runs against the jars of the
// local PP installation (directory PP_PLUGINS, default ~/.local/share/portfolio/plugins). They are never copied or
// redistributed. Gson and commons-csv are taken from that same directory.

plugins {
    java
}

group = "ppcli"
version = "0.1.0-SNAPSHOT"

val junitVersion = "6.1.3"

val ppPluginsDir: File = file(
    providers.environmentVariable("PP_PLUGINS")
        .getOrElse("${System.getProperty("user.home")}/.local/share/portfolio/plugins")
)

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
            "Main-Class" to "ppcli.Main",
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
    useJUnitPlatform {
        excludeTags("network")
    }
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

/** Writes PP's runtime classpath for the `pp` launcher script (build/pp-cli.classpath). */
val launcherClasspath = tasks.register("launcherClasspath") {
    description = "Writes the runtime classpath used by the pp launcher."
    val out = layout.buildDirectory.file("pp-cli.classpath")
    val classpath: FileCollection = portfolioPerformance
    inputs.files(classpath)
    outputs.file(out)
    doLast {
        out.get().asFile.writeText(classpath.files.joinToString(File.pathSeparator) + "\n")
    }
}

tasks.assemble {
    dependsOn(launcherClasspath)
}
