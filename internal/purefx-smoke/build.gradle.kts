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
}

dependencies {
    implementation(project(":javafx-controls"))
}

val app = sourceSets.main.get()
app.resources.apply {
    srcDir(rootProject.layout.projectDirectory.dir("modules/javafx-graphics/src/test/resources"))
    include("test/com/sun/javafx/iio/jpeg/prog.jpg", "test/com/sun/javafx/sg/prism/test-opaque.png",
        "test/org/glavo/purefx/font/slice.ttf")
}

val probe = "org.glavo.purefx.smoke.SnapshotProbe"
val flags = listOf("-Djavafx.toolkit=quantum", "-Dglass.platform=headless", "-Dprism.order=sw")
val snapshots = layout.buildDirectory.dir("snapshots")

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
