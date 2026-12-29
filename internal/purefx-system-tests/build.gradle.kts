/*
 * Copyright (c) 2026 Glavo
 *
 * This code is free software; you can redistribute it and/or modify it
 * under the terms of the GNU General Public License version 2 only, as
 * published by the Free Software Foundation. Glavo designates this
 * particular file as subject to the "Classpath" exception as provided
 * in the LICENSE file that accompanied this code.
 *
 * This code is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU General Public License
 * version 2 for more details (a copy is included in the LICENSE file that
 * accompanied this code).
 *
 * You should have received a copy of the GNU General Public License version
 * 2 along with this work; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
 */

import purefx.ModuleArguments
import purefx.ModulePatch

plugins {
    id("purefx.java-plain")
}

// The AWT integration tests use sun.awt.datatransfer.
purefxJava.useReleaseFlag.set(false)
tasks.withType<JavaCompile>().configureEach {
    sourceCompatibility = "25"
    targetCompatibility = "25"
    options.compilerArgs.add("-Xlint:-options")
}

val modules = files()
val fixtures = files()
val patches = listOf("javafx-base", "javafx-graphics", "javafx-controls", "javafx-fxml",
    "javafx-swing", "jfx-incubator-input", "jfx-incubator-richtext").map { name ->
    fun output(configuration: String) = configurations.detachedConfiguration(
        dependencies.project(mapOf("path" to ":$name", "configuration" to configuration))
    ).apply { isTransitive = false }
    modules.from(output("runtimeElements"))
    fixtures.from(output("testOutput"))
    ModulePatch(name.replace('-', '.'), output("shimsOutput"))
}

val exports = providers.fileContents(layout.projectDirectory.file("src/test/addExports")).asText.get()
    .lineSequence().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }
    .map { it.replace(Regex("\\s+"), "=") }.toList()

tasks.compileTestJava {
    classpath = configurations.testCompileClasspath.get() + fixtures
    options.compilerArgumentProviders.add(ModuleArguments(modules, patches, exports.filterNot { it.startsWith("--add-opens") }))
}

abstract class ChildPaths : CommandLineArgumentProvider {
    @get:Classpath abstract val modules: ConfigurableFileCollection
    @get:Classpath abstract val classes: ConfigurableFileCollection

    override fun asArguments() = listOf(
        "-Dpurefx.system.modulePath=${modules.asPath}",
        "-Dpurefx.system.classpath=${classes.asPath}"
    )
}

val tests = sourceSets.test.get()
val paths = objects.newInstance<ChildPaths>()
paths.modules.from(modules)
paths.classes.from(tests.runtimeClasspath, fixtures)
val backend = providers.gradleProperty("purefx.gpu.backend").orElse("sw")
val xdg = providers.systemProperty("purefx.xdg.backend")
val systemTests = providers.gradleProperty("purefx.system.test").orNull == "true"
val robotTests = providers.gradleProperty("purefx.robot.test").orNull == "true"

fun systemTest(name: String, configure: Test.() -> Unit) = tasks.register<Test>(name) {
    group = "verification"
    useJUnitPlatform()
    if (providers.environmentVariable("GITHUB_ACTIONS").orNull == "true") {
        // Each class has its own VM. Keep the last test visible if a native loop stalls.
        testLogging {
            events("started", "failed")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
        systemProperty("junit.jupiter.execution.timeout.default", "3m")
        systemProperty("junit.jupiter.execution.timeout.threaddump.enabled", "true")
    }
    testClassesDirs = tests.output.classesDirs
    classpath = paths.classes
    jvmArgumentProviders.add(ModuleArguments(modules, patches, exports))
    jvmArgumentProviders.add(paths)
    jvmArgs("--enable-native-access=javafx.graphics,ALL-UNNAMED")
    systemProperty("prism.order", backend.get())
    systemProperty("purefx.robot.waylandCapture",
        providers.gradleProperty("purefx.robot.waylandCapture").orElse("false").get())
    if (providers.gradleProperty("purefx.system.screenshots").orNull == "true") {
        systemProperty("junit.jupiter.extensions.autodetection.enabled", "true")
        systemProperty("purefx.system.screenshots", "true")
    }
    xdg.orNull?.let { systemProperty("purefx.xdg.backend", it) }
    workingDir = layout.buildDirectory.dir("work/$name").get().asFile
    doFirst { workingDir.mkdirs() }
    maxHeapSize = "1000m"
    forkEvery = 1
    maxParallelForks = 1
    outputs.upToDateWhen { false }
    configure()
}

val coreSystemTest = systemTest("coreSystemTest") {
    include("**/*Test.class", "**/MaximizeUndecorated.class", "**/SwingNoExit.class")
    exclude("test/launchertest/**", "test/robot/**")
}
val launcherSystemTest = systemTest("launcherSystemTest") {
    include("test/launchertest/*Test.class")
    mustRunAfter(coreSystemTest)
}
val robotTest = systemTest("robotTest") {
    include("test/robot/**/*Test.class", "test/robot/**/TestThreadingRestrictions.class")
    enabled = robotTests
    mustRunAfter(coreSystemTest, launcherSystemTest)
}

tasks.test {
    // Aggregate the selected suites without running them a second time.
    enabled = false
    if (systemTests) dependsOn(coreSystemTest, launcherSystemTest)
    if (robotTests) dependsOn(robotTest)
}

// The legacy launcher resolves jar2.jar relative to the application JAR.
val testapp1 = sourceSets.create("testapp1") { compileClasspath = modules }
val testapp1Jar = tasks.register<Jar>("testapp1Jar") {
    from(testapp1.output)
    include("testapp/**", "com/javafx/main/**")
    archiveFileName.set("testapp1.jar")
    manifest.attributes(mapOf(
        "Main-Class" to "com.javafx.main.Main",
        "JavaFX-Version" to "2.2",
        "JavaFX-Application-Class" to "testapp.HelloWorld",
        "JavaFX-Class-Path" to "jar2.jar"
    ))
}
val testapp1Library = tasks.register<Jar>("testapp1Library") {
    from(testapp1.output)
    include("pkg2/**")
    archiveFileName.set("jar2.jar")
}
launcherSystemTest.configure {
    inputs.files(testapp1Jar, testapp1Library)
    systemProperty("launchertest.testapp1.jar", testapp1Jar.get().archiveFile.get().asFile.absolutePath)
}

// Each fixture defines a different module named mymod. Keep their module paths disjoint.
for (app in listOf("testapp2", "testapp3", "testapp4", "testapp6", "testscriptapp1", "testscriptapp2")) {
    val fixture = sourceSets.create(app) {
        java.setSrcDirs(listOf("src/$app/java/mymod"))
        resources.setSrcDirs(listOf("src/$app/resources/mymod"))
        compileClasspath = modules
    }
    val jar = tasks.register<Jar>("${app}Jar") {
        from(fixture.output)
        archiveFileName.set("$app.jar")
    }
    launcherSystemTest.configure {
        inputs.file(jar.flatMap { it.archiveFile })
        systemProperty("launchertest.$app.module.path", jar.get().archiveFile.get().asFile.absolutePath)
    }
}
