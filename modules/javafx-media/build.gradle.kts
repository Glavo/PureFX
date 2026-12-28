import java.time.Duration

plugins {
    id("purefx.java-module")
    id("purefx.publish")
}

dependencies {
    api(project(":javafx-base"))
    api(project(":javafx-graphics"))
}

tasks.test {
    jvmArgs("--enable-native-access=javafx.graphics,javafx.media")
    systemProperty("glass.platform", "headless")
    systemProperty("prism.order", "sw")
    systemProperty("purefx.media.audio", "null")
    providers.systemProperty("purefx.media.test.mp4").orNull?.let { systemProperty("purefx.media.test.mp4", it) }
    providers.systemProperty("purefx.media.test.mp3").orNull?.let { systemProperty("purefx.media.test.mp3", it) }
    providers.systemProperty("purefx.media.test.m4a").orNull?.let { systemProperty("purefx.media.test.m4a", it) }
    providers.systemProperty("purefx.media.test.jar").orNull?.let { systemProperty("purefx.media.test.jar", it) }
    providers.systemProperty("purefx.media.test.audio").orNull?.let { systemProperty("purefx.media.test.audio", it) }
}

tasks.register<JavaExec>("mediaSmoke") {
    group = "verification"
    description = "Exercise JavaFX Media playback, seeking, AudioClip, and MediaView rendering."
    dependsOn(":createSDK")
    val modules = rootProject.layout.buildDirectory.dir("sdk/lib")
    inputs.dir(modules)
    javaLauncher.set(javaToolchains.launcherFor(java.toolchain))
    val backend = providers.gradleProperty("purefx.media.backend").getOrElse("auto")
    val audio = providers.gradleProperty("purefx.media.audio").getOrElse("auto")
    val gpu = providers.gradleProperty("purefx.gpu.backend").getOrElse("sw")
    val headless = providers.gradleProperty("purefx.media.headless").getOrElse("false").toBoolean()
    jvmArgs(
        "--module-path", modules.get().asFile.absolutePath,
        "--add-modules=javafx.media,javafx.controls",
        "--enable-native-access=javafx.graphics,javafx.media"
    )
    if (headless) {
        systemProperty("glass.platform", "headless")
    }
    systemProperty("prism.order", gpu)
    systemProperty("purefx.media.backend", backend)
    systemProperty("purefx.media.audio", audio)
    providers.gradleProperty("purefx.media.file").orNull?.let { systemProperty("purefx.media.file", it) }
    providers.gradleProperty("purefx.media.wav").orNull?.let { systemProperty("purefx.media.wav", it) }
    val source = layout.projectDirectory.file("src/smoke/java/MediaSmoke.java")
    inputs.file(source)
    mainClass.set(source.asFile.absolutePath)
    timeout.set(Duration.ofSeconds(60))
}

val windows = File.separatorChar == '\\'
val nativeHome = providers.environmentVariable("GRAALVM_HOME").orElse(providers.environmentVariable("JAVA_HOME"))
val nativeOut = layout.buildDirectory.dir("native-smoke")
val nativeBinary = nativeOut.map { it.file(if (windows) "media-smoke.exe" else "media-smoke") }
val smokeSrc = layout.projectDirectory.file("src/smoke/java/MediaSmoke.java")
val sdkLibs = rootProject.layout.buildDirectory.dir("sdk/lib")

val compileNativeMediaSmoke = tasks.register<JavaCompile>("compileNativeMediaSmoke") {
    dependsOn(":createSDK")
    source(smokeSrc)
    classpath = files(sdkLibs.map { it.asFileTree.matching { include("*.jar") } })
    destinationDirectory.set(layout.buildDirectory.dir("classes/nativeSmoke"))
    options.release.set(25)
}

val buildNativeMediaSmoke = tasks.register<Exec>("buildNativeMediaSmoke") {
    group = "build"
    dependsOn(compileNativeMediaSmoke, ":createSDK")
    inputs.files(compileNativeMediaSmoke.map { it.destinationDirectory })
    inputs.dir(sdkLibs)
    inputs.property("graalHome", nativeHome)
    outputs.file(nativeBinary)
    val classesDir = compileNativeMediaSmoke.get().destinationDirectory.get().asFile
    val jars = sdkLibs.get().asFile
    val target = nativeOut.get().file("media-smoke").asFile
    executable(nativeHome.map { "$it/bin/native-image" + if (windows) ".cmd" else "" }.get())
    doFirst {
        target.parentFile.mkdirs()
        val cp = listOf(classesDir.absolutePath) + (jars.listFiles { f -> f.name.endsWith(".jar") } ?: emptyArray())
            .sortedBy { it.name }.map { it.absolutePath }
        args(
            "-Ob", "--enable-native-access=ALL-UNNAMED",
            "-cp", cp.joinToString(File.pathSeparator),
            "-o", target.absolutePath,
            "MediaSmoke"
        )
    }
}

tasks.register<Exec>("nativeMediaSmoke") {
    group = "verification"
    dependsOn(buildNativeMediaSmoke)
    executable(nativeBinary.get().asFile)
    args("-Dglass.platform=headless", "-Dprism.order=sw", "-Dpurefx.media.backend=synthetic", "-Dpurefx.media.audio=null")
    providers.gradleProperty("purefx.media.file").orNull?.let { args("-Dpurefx.media.file=$it") }
    timeout.set(Duration.ofSeconds(60))
}
