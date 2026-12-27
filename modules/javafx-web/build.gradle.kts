import java.time.Duration

plugins {
    id("purefx.java-module")
    id("purefx.publish")
}

// Compile the optional dependency until javafx.media is available.
val mediaStub = sourceSets.create("mediaStub")
val mediaDescriptor = tasks.register<Jar>("mediaDescriptor") {
    from(mediaStub.output)
    destinationDirectory.set(layout.buildDirectory.dir("tmp/media"))
    archiveFileName.set("javafx.media.jar")
}

dependencies {
    api(project(":javafx-base"))
    api(project(":javafx-graphics"))
    api(project(":javafx-controls"))
    api(project(":jdk-jsobject"))
    compileOnly(files(mediaDescriptor))
}

abstract class UpgradeJSObject : CommandLineArgumentProvider {
    @get:Classpath
    abstract val path: ConfigurableFileCollection

    override fun asArguments() = listOf("--upgrade-module-path", path.asPath)
}

val upgrade = objects.newInstance<UpgradeJSObject>()
upgrade.path.from(configurations.detachedConfiguration(
    dependencies.project(mapOf("path" to ":jdk-jsobject", "configuration" to "runtimeElements"))
))
purefxJava.useReleaseFlag.set(false)
tasks.compileJava { options.compilerArgumentProviders.add(upgrade) }
tasks.compileTestJava { options.compilerArgumentProviders.add(upgrade) }
tasks.test {
    jvmArgumentProviders.add(upgrade)
    jvmArgs("--enable-native-access=javafx.graphics,javafx.web")
    systemProperty("glass.platform", "headless")
    systemProperty("prism.order", "sw")
    systemProperty("purefx.web.backend", "mock")
}

tasks.register<JavaExec>("webSmoke") {
    group = "verification"
    description = "Exercise a desktop browser using an inline HTML document."
    dependsOn(":createSDK")
    val modules = rootProject.layout.buildDirectory.dir("sdk/lib")
    inputs.dir(modules)
    javaLauncher.set(javaToolchains.launcherFor(java.toolchain))
    val backend = providers.gradleProperty("purefx.web.backend").getOrElse("auto")
    jvmArgs("--module-path", modules.get().asFile.absolutePath, "--add-modules=javafx.web",
        "--enable-native-access=javafx.graphics,javafx.web")
    systemProperty("purefx.web.backend", backend)
    systemProperty("purefx.test.osr", backend == "webview2-osr" || backend == "jcef")
    systemProperty("purefx.test.dialogs", "true")
    systemProperty("prism.order", providers.gradleProperty("purefx.gpu.backend").getOrElse("sw"))
    val source = layout.projectDirectory.file("src/smoke/java/WebSmoke.java")
    inputs.file(source)
    mainClass.set(source.asFile.absolutePath)
    timeout.set(Duration.ofSeconds(60))
}
