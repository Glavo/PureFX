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
