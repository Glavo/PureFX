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

import java.time.Duration

plugins {
    id("purefx.java-plain")
    id("purefx.native-smoke")
}

val webSmoke = sourceSets.create("webSmoke")

dependencies {
    implementation(project(":javafx-controls"))
    compileOnly(project(":javafx-swing"))
    compileOnly(project(":javafx-swt"))
    compileOnly(libs.swt) { isTransitive = false }

    add(webSmoke.implementationConfigurationName, project(":javafx-controls"))
    add(webSmoke.implementationConfigurationName, project(":javafx-web"))
    add(webSmoke.implementationConfigurationName, project(":javafx-media"))
}

val app = sourceSets.main.get()
app.resources.apply {
    srcDir(rootProject.layout.projectDirectory.dir("modules/javafx-graphics/src/test/resources"))
    include("META-INF/native-image/**", "test/com/sun/javafx/iio/jpeg/prog.jpg", "test/com/sun/javafx/sg/prism/test-opaque.png",
        "test/org/glavo/purefx/font/slice.ttf")
}

val probe = "org.glavo.purefx.smoke.SnapshotProbe"
val flags = listOf("-Djavafx.toolkit=quantum", "-Dglass.platform=headless", "-Dprism.order=sw")
val snapshots = layout.buildDirectory.dir("snapshots")

tasks.register<Exec>("webPlatformSmoke") {
    group = "verification"
    description = "Exercise the web host in headless Chromium using Node.js"
    dependsOn(app.runtimeClasspath, webSmoke.runtimeClasspath)
    val launcher = javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(25)) }
    executable("node")
    args("src/webSmoke/web-platform.mjs", launcher.get().executablePath.asFile,
        app.runtimeClasspath.asPath, layout.buildDirectory.dir("webSmoke").get().asFile, webSmoke.runtimeClasspath.asPath)
    timeout.set(Duration.ofMinutes(4))
}

for (threads in listOf(1, 4)) {
    val directory = snapshots.map { it.dir("threads-$threads") }
    val render = tasks.register<JavaExec>("render$threads") {
        group = "verification"
        classpath = app.runtimeClasspath
        mainClass.set(probe)
        jvmArgs(flags)
        systemProperty("purefx.sw.threads", threads)
        args(directory.get().asFile)
        timeout.set(Duration.ofSeconds(90))
    }
    tasks.test {
        dependsOn(render)
        inputs.dir(directory)
        systemProperty("purefx.snapshot.$threads", directory.get().asFile)
    }
}

val runtime = rootProject.layout.buildDirectory.dir("test-jlink-no-desktop")
val javaBinary = if (File.separatorChar == '\\') "java.exe" else "java"
tasks.register<Exec>("jlinkSmoke") {
    group = "verification"
    dependsOn(":purefx-arch-checks:linkHeadless", app.classesTaskName)
    executable(runtime.get().file("bin/$javaBinary").asFile)
    args(flags)
    args("-Dpurefx.sw.threads=4", "-cp", app.output.asPath, probe, snapshots.get().dir("jlink").asFile, "--jlink")
    timeout.set(Duration.ofSeconds(90))
}

val gpuBackend = providers.gradleProperty("purefx.gpu.backend").orElse("gl")
val gpuReference = tasks.register<JavaExec>("gpuReference") {
    group = "verification"
    classpath = app.runtimeClasspath
    mainClass.set("org.glavo.purefx.smoke.GPUProbe")
    jvmArgs("--enable-native-access=ALL-UNNAMED", "-Dprism.order=sw")
    providers.systemProperty("purefx.xdg.backend").orNull?.let { systemProperty("purefx.xdg.backend", it) }
    args(snapshots.get().dir("gpu-reference").asFile)
    timeout.set(Duration.ofSeconds(100))
}

tasks.register<JavaExec>("gpuSmoke") {
    group = "verification"
    dependsOn(gpuReference)
    classpath = app.runtimeClasspath
    mainClass.set("org.glavo.purefx.smoke.GPUProbe")
    val backend = gpuBackend.get()
    require(backend in listOf("gl", "gles", "d3d11", "vk", "mtl"))
    jvmArgs("--enable-native-access=ALL-UNNAMED", "-Dprism.order=$backend", "-Dprism.verbose=true",
        "-Dpurefx.gl.debug=true")
    providers.systemProperty("purefx.xdg.backend").orNull?.let { systemProperty("purefx.xdg.backend", it) }
    args(snapshots.get().dir(backend).asFile, snapshots.get().dir("gpu-reference").asFile)
    timeout.set(Duration.ofSeconds(100))
}

for (name in listOf("desktopGallery", "desktopSmoke")) {
    tasks.register<JavaExec>(name) {
        group = "verification"
        classpath = app.runtimeClasspath
        mainClass.set("org.glavo.purefx.smoke.DesktopGallery")
        jvmArgs("--enable-native-access=ALL-UNNAMED", "-Djavafx.toolkit=quantum")
        providers.gradleProperty("purefx.gpu.backend").orNull?.let { systemProperty("prism.order", it) }
        providers.systemProperty("purefx.xdg.backend").orNull?.let { systemProperty("purefx.xdg.backend", it) }
        if (name == "desktopSmoke") {
            args("--verify")
            timeout.set(Duration.ofSeconds(55))
        }
    }
}

val swingRuntime = configurations.create("swingRuntime") { isCanBeConsumed = false }
val swtRuntime = configurations.create("swtRuntime") { isCanBeConsumed = false }
dependencies {
    add(swingRuntime.name, project(":javafx-swing"))
    add(swtRuntime.name, project(":javafx-swt"))
    add(swtRuntime.name, libs.hostSWT.get().copy().apply { isTransitive = false })
}

for ((name, runtimeFiles) in mapOf("swing" to swingRuntime, "swt" to swtRuntime)) {
    val gallery = if (name == "swt") "SWTGallery" else "SwingGallery"
    for (mode in listOf("Gallery", "Smoke")) {
        tasks.register<JavaExec>(name + mode) {
            group = "verification"
            classpath = app.runtimeClasspath + runtimeFiles
            mainClass.set("org.glavo.purefx.smoke.$gallery")
            jvmArgs("--enable-native-access=ALL-UNNAMED", "-Dprism.order=sw")
            if (name == "swt" && providers.systemProperty("os.name").get().startsWith("Mac")) {
                jvmArgs("-XstartOnFirstThread")
            }
            if (name == "swing") jvmArgs("--add-opens=jdk.unsupported.desktop/jdk.swing.interop=ALL-UNNAMED")
            if (mode == "Smoke") {
                args("--verify")
                timeout.set(Duration.ofSeconds(45))
            }
        }
    }
}
