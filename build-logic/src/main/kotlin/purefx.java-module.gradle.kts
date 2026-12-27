import purefx.ModuleArguments
import purefx.ModulePatch

plugins {
    id("purefx.java-plain")
}

val moduleName = project.name.replace('-', '.')
val main = sourceSets.getByName("main")
val shims = sourceSets.create("shims")
val tests = sourceSets.getByName("test")

for (source in listOf(shims, tests)) {
    configurations.consumable("${source.name}Output") {
        outgoing.artifact(tasks.named<JavaCompile>(source.compileJavaTaskName).flatMap { it.destinationDirectory })
    }
}

val testModules = configurations.create("testModules") {
    isCanBeConsumed = false
    isTransitive = false
}
val patches = mutableListOf<ModulePatch>()
val fixtures = files()
val modules = files(tasks.jar, testModules)

val fixtureDependencies = configurations.dependencyScope("fixtureDependencies") {
    extendsFrom(configurations.implementation.get())
}
fixtureDependencies.get().allDependencies.withType<ProjectDependency>().all {
    val path = this.path
    val dependency = name.replace('-', '.')
    fun output(name: String) = configurations.detachedConfiguration(
        dependencies.project(mapOf("path" to path, "configuration" to name))
    )
    dependencies.add(testModules.name, dependencies.project(mapOf("path" to path, "configuration" to "runtimeElements")))
    patches.add(ModulePatch(dependency, output("shimsOutput")))
    fixtures.from(output("testOutput"))
}

tasks.named<JavaCompile>(shims.compileJavaTaskName) {
    val patch = ModulePatch(moduleName, files(main.output.classesDirs, shims.java.sourceDirectories))
    options.compilerArgumentProviders.add(ModuleArguments(modules, patches + patch))
}

val exportsFile = file("src/test/addExports")
val exports = if (exportsFile.exists()) {
    providers.fileContents(layout.projectDirectory.file("src/test/addExports")).asText.get()
        .lines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }
        .map { it.replace(Regex("\\s+"), "=") }
} else emptyList()

fun testPatches() = patches + ModulePatch(moduleName, shims.output)
// Keep JavaFX on the module path and JUnit and test fixtures on the class path.
configurations.testImplementation.get().setExtendsFrom(emptyList())
tasks.compileTestJava {
    classpath = configurations.testCompileClasspath.get() + fixtures
    options.compilerArgumentProviders.add(ModuleArguments(modules, testPatches(), exports.filterNot { it.startsWith("--add-opens") }))
}
tasks.test {
    // Do not pick up native JavaFX libraries from another SDK on PATH.
    systemProperty("java.library.path", "")
    classpath = tests.output + configurations.testRuntimeClasspath.get() + fixtures
    jvmArgumentProviders.add(ModuleArguments(modules, testPatches(), exports))
}

val prepareLegal = tasks.register<Sync>("prepareLegal") {
    from("src/main/legal")
    from(rootProject.files("LICENSE", "ADDITIONAL_LICENSE_INFO", "ASSEMBLY_EXCEPTION"))
    into(layout.buildDirectory.dir("jmod-legal"))
}

val launcher = javaToolchains.launcherFor(java.toolchain)
val jmodFile = rootProject.layout.buildDirectory.file("jmods/$moduleName.jmod")
val moduleJAR = tasks.jar.flatMap { it.archiveFile }
tasks.register<Exec>("createJMOD") {
    group = "build"
    inputs.file(moduleJAR)
    inputs.files(prepareLegal)
    outputs.file(jmodFile)
    val executableName = if (File.separatorChar == '\\') "jmod.exe" else "jmod"
    val tool = launcher.get().metadata.installationPath.file("bin/$executableName")
    val output = jmodFile.get().asFile
    val timestamp = providers.gradleProperty("purefx.upstream.timestamp").get()
    commandLine(tool.asFile, "create", "--date", timestamp, "--class-path", moduleJAR.get().asFile,
        "--legal-notices", prepareLegal.get().destinationDir, output)
    doFirst { output.delete() }
}
