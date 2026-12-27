import org.gradle.language.jvm.tasks.ProcessResources
import purefx.CompileCssToBss
import purefx.configureCssMetadataTest

plugins {
    id("purefx.java-module")
    id("purefx.publish")
}

dependencies {
    api(project(":javafx-base"))
    api(project(":javafx-graphics"))
}

val skinPath = "com/sun/javafx/scene/control/skin"
val compileCssToBss = tasks.register<CompileCssToBss>("compileCssToBss") {
    skinDirectory.set(layout.projectDirectory.dir("src/main/resources/$skinPath"))
    compilerClasspath.from(configurations.runtimeClasspath)
    javaLauncher.set(javaToolchains.launcherFor(java.toolchain))
    outputDirectory.set(layout.buildDirectory.dir("generated/bss"))
}

tasks.processResources {
    from(compileCssToBss) { into(skinPath) }
}

tasks.named<ProcessResources>("processShimsResources") {
    from(compileCssToBss) { into(skinPath) }
}

configureCssMetadataTest()
tasks.test {
    systemProperty("javafx.toolkit", "test.com.sun.javafx.pgstub.StubToolkit")
}

// JDK 25's property doclet can crash while resolving synthetic @see links.
tasks.javadoc {
    (options as StandardJavadocDocletOptions).tags("see:X")
}
