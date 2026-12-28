import java.time.Duration

plugins {
    id("purefx.java-plain")
}

// Scan the published bytecode, including shaders generated after compileJava.
val publishedJARs = configurations.create("publishedJARs") {
    isCanBeConsumed = false
    isTransitive = false
}

dependencies {
    testImplementation("com.google.code.gson:gson:2.14.0")
    for (module in rootProject.subprojects) {
        if (module.projectDir.parentFile.name == "modules" && module.name != "purefx-bom") {
            publishedJARs(project(path = module.path, configuration = "runtimeElements"))
        }
    }
}

abstract class ArchitectureInputs : CommandLineArgumentProvider {
    @get:Classpath
    abstract val jars: ConfigurableFileCollection

    override fun asArguments() = listOf("-Dpurefx.jars=${jars.asPath}")
}

val architectureInputs = objects.newInstance<ArchitectureInputs>()
architectureInputs.jars.from(publishedJARs)

tasks.test {
    val sources = rootProject.file("modules/javafx-graphics/src/main/java/org/glavo/purefx/internal")
    inputs.files(fileTree(sources) { include("**/*.java") })
    systemProperty("purefx.sources", sources.absolutePath)
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    jvmArgumentProviders.add(architectureInputs)
}

val smoke = sourceSets.create("smoke") {
    resources.srcDir(rootProject.layout.projectDirectory.dir("modules/javafx-graphics/src/test/resources"))
    resources.include("test/org/glavo/purefx/font/slice.ttf", "test/com/sun/javafx/iio/jpeg/prog.jpg")
}
val smokeModules = listOf("javafx.base", "javafx.graphics", "javafx.controls", "javafx.fxml", "javafx.web")
val smokeWithMediaModules = smokeModules + "javafx.media"
dependencies {
    for (mode in smokeWithMediaModules) {
        add(smoke.compileOnlyConfigurationName, project(":" + mode.replace('.', '-')))
    }
    for (module in smokeModules) {
        add(smoke.implementationConfigurationName, project(":" + module.replace('.', '-')))
    }
}

val runtime = rootProject.layout.buildDirectory.dir("test-jlink-no-desktop")
val runtimeWithMedia = rootProject.layout.buildDirectory.dir("test-jlink-with-media")
val jmods = rootProject.layout.buildDirectory.dir("jmods")
val jdk = javaToolchains.launcherFor(java.toolchain).get().metadata.installationPath
val suffix = if (File.separatorChar == '\\') ".exe" else ""

val linkHeadless = tasks.register<Exec>("linkHeadless") {
    dependsOn(":assembleJMODs")
    inputs.dir(jmods)
    outputs.dir(runtime)
    val destination = runtime.get().asFile
    commandLine(jdk.file("bin/jlink$suffix").asFile,
        "--module-path", jmods.get().asFile.path + File.pathSeparator + jdk.dir("jmods").asFile,
        "--add-modules", smokeModules.joinToString(","), "--output", destination)
    doFirst { destination.deleteRecursively() }
}

val linkHeadlessMedia = tasks.register<Exec>("linkHeadlessMedia") {
    dependsOn(":assembleJMODs")
    inputs.dir(jmods)
    outputs.dir(runtimeWithMedia)
    val destination = runtimeWithMedia.get().asFile
    commandLine(jdk.file("bin/jlink$suffix").asFile,
        "--module-path", jmods.get().asFile.path + File.pathSeparator + jdk.dir("jmods").asFile,
        "--add-modules", smokeWithMediaModules.joinToString(","), "--output", destination)
    doFirst { destination.deleteRecursively() }
}

val headlessMediaSmoke = tasks.register<Exec>("headlessMediaSmoke") {
    group = "verification"
    dependsOn(linkHeadlessMedia, smoke.classesTaskName)
    timeout.set(Duration.ofSeconds(45))
    commandLine(runtimeWithMedia.get().file("bin/java$suffix").asFile, "-Dglass.platform=headless",
        "-Dprism.order=sw", "-Dpurefx.media.backend=synthetic", "-Dpurefx.media.audio=null",
        "-cp", smoke.output.asPath, "HeadlessSmoke")
}

tasks.register<Exec>("headlessSmoke") {
    group = "verification"
    dependsOn(linkHeadless, smoke.classesTaskName, ":purefx-smoke:jlinkSmoke", headlessMediaSmoke)
    timeout.set(Duration.ofSeconds(45))
    commandLine(runtime.get().file("bin/java$suffix").asFile, "-Dglass.platform=headless",
        "-Dprism.order=sw", "-cp", smoke.output.asPath, "HeadlessSmoke")
}

tasks.register<JavaExec>("classpathSmoke") {
    group = "verification"
    timeout.set(Duration.ofSeconds(45))
    classpath = smoke.runtimeClasspath
    mainClass.set("HeadlessSmoke")
    jvmArgs("--limit-modules=java.base,java.xml", "-Dglass.platform=headless", "-Dprism.order=sw")
}
