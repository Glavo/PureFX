import purefx.ModuleArguments

plugins {
    id("purefx.java-plain")
}

dependencies {
    implementation(project(":javafx-base"))
    implementation(project(":javafx-graphics"))
    compileOnly(libs.swt) { isTransitive = false }
    testImplementation(libs.swt) { isTransitive = false }
}

val exports = listOf("glass.ui", "javafx.cursor", "javafx.embed", "javafx.stage", "javafx.tk").map {
    "--add-exports=javafx.graphics/com.sun.$it=ALL-UNNAMED"
}
val swtClasspath = configurations.resolvable("swtClasspath") {
    extendsFrom(configurations.compileOnly.get())
}

tasks.compileJava {
    classpath = swtClasspath.get()
    options.compilerArgumentProviders.add(ModuleArguments(configurations.runtimeClasspath.get(), exports = exports))
}

tasks.test {
    jvmArgs("--enable-native-access=ALL-UNNAMED")
    enabled = providers.gradleProperty("purefx.swt.test").orNull == "true"
}
