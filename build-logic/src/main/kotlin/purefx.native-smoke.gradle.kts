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

val windows = File.separatorChar == '\\'
val nativeHome = providers.environmentVariable("GRAALVM_HOME").orElse(providers.environmentVariable("JAVA_HOME"))
val output = layout.buildDirectory.dir("native")
val appClasspath = extensions.getByType<SourceSetContainer>().named("main").get().runtimeClasspath
val binary = output.map { it.file(if (windows) "purefx-smoke.exe" else "purefx-smoke") }
val buildNativeImage = tasks.register<Exec>("buildNativeImage") {
    group = "build"
    inputs.files(appClasspath).withNormalizer(ClasspathNormalizer::class)
    inputs.property("graalHome", nativeHome)
    outputs.file(binary)
    val runtime = appClasspath
    val target = output.get().file("purefx-smoke").asFile
    executable(nativeHome.map { "$it/bin/native-image" + if (windows) ".cmd" else "" }.get())
    doFirst {
        args("-Ob", "--enable-native-access=ALL-UNNAMED", "-cp", runtime.asPath,
            "-o", target, "org.glavo.purefx.smoke.NativeProbe")
    }
}

fun smoke(name: String, vararg arguments: Any) = tasks.register<Exec>(name) {
    group = "verification"
    dependsOn(buildNativeImage)
    executable(binary.get().asFile)
    providers.systemProperty("purefx.xdg.backend").orNull?.let { args("-Dpurefx.xdg.backend=$it") }
    args(*arguments)
    timeout.set(Duration.ofSeconds(100))
}

val backend = providers.gradleProperty("purefx.gpu.backend")
val reference = output.get().dir("reference").asFile
smoke("nativeHeadlessSmoke", output.get().dir("headless").asFile)
smoke("nativeDesktopSmoke", "--desktop").configure {
    backend.orNull?.let { setArgs(listOf("-Dprism.order=$it") + args.orEmpty()) }
}
val baseline = smoke("nativeReference", "-Dprism.order=sw", "--gpu", reference)
smoke("nativeGPUSmoke", "-Dprism.order=" + backend.orElse("gl").get(), "--gpu",
    output.get().dir("gpu").asFile, reference).configure { dependsOn(baseline) }
