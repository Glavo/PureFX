import purefx.ModuleArguments

plugins {
    id("purefx.java-module")
    id("purefx.publish")
}

dependencies {
    implementation(project(":javafx-base"))
    api(project(":javafx-graphics"))
    compileOnly(libs.swt) { isTransitive = false }
    testImplementation(libs.hostSWT) { isTransitive = false }
}

val readSWT = "--add-reads=javafx.swt=ALL-UNNAMED"
val swtClasspath = configurations.resolvable("swtClasspath") {
    extendsFrom(configurations.compileOnly.get())
}

tasks.compileJava {
    modularity.inferModulePath.set(false)
    classpath = swtClasspath.get()
    options.compilerArgumentProviders.add(ModuleArguments(configurations.runtimeClasspath.get(), exports = listOf(readSWT), resolveAll = false))
}

tasks.javadoc {
    modularity.inferModulePath.set(false)
    exclude("module-info.java")
    classpath = sourceSets.main.get().compileClasspath
}

tasks.test {
    if (providers.systemProperty("os.name").get().startsWith("Mac")) jvmArgs("-XstartOnFirstThread")
    jvmArgs("--enable-native-access=javafx.graphics,ALL-UNNAMED")
    enabled = providers.gradleProperty("purefx.swt.test").orNull == "true"
}
