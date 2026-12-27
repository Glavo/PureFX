plugins {
    id("purefx.java-plain")
}

// Scan the published bytecode, including shaders generated after compileJava.
val publishedJars = configurations.create("publishedJars") {
    isCanBeConsumed = false
    isTransitive = false
}

dependencies {
    for (module in rootProject.subprojects) {
        if (module.projectDir.parentFile.name == "modules" && module.name != "purefx-bom") {
            publishedJars(project(path = module.path, configuration = "runtimeElements"))
        }
    }
}

abstract class ArchitectureInputs : CommandLineArgumentProvider {
    @get:Classpath
    abstract val jars: ConfigurableFileCollection

    override fun asArguments() = listOf("-Dpurefx.jars=${jars.asPath}")
}

val architectureInputs = objects.newInstance<ArchitectureInputs>()
architectureInputs.jars.from(publishedJars)

tasks.test {
    jvmArgumentProviders.add(architectureInputs)
}
