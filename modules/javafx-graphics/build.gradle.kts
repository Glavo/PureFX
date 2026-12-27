import purefx.ModuleArguments
import purefx.configureCssMetadataTest

plugins {
    id("purefx.java-module")
}

val decora = sourceSets.create("decora") {
    java.srcDir("src/main/jsl-decora")
}
val prism = sourceSets.create("prism") {
    java.srcDir("src/main/jsl-prism")
    resources.srcDir("src/main/jsl-prism")
    resources.include("*.stg")
}

dependencies {
    api(project(":javafx-base"))
    for (compiler in listOf(decora, prism)) {
        add(compiler.implementationConfigurationName, project(":purefx-jslc"))
        add(compiler.implementationConfigurationName, libs.antlr4)
    }
}

val graphicsClasses = files(tasks.compileJava.flatMap { it.destinationDirectory }, configurations.compileClasspath)
val decoraModules = ModuleArguments(graphicsClasses, exports = listOf(
    "--add-exports=javafx.graphics/com.sun.scenario.effect=ALL-UNNAMED",
    "--add-exports=javafx.graphics/com.sun.scenario.effect.light=ALL-UNNAMED",
    "--add-exports=javafx.graphics/com.sun.scenario.effect.impl.state=ALL-UNNAMED"
))

tasks.named<JavaCompile>(decora.compileJavaTaskName) {
    options.compilerArgumentProviders.add(decoraModules)
}

tasks.named(prism.compileJavaTaskName) {
    dependsOn(tasks.compileJava)
}

val shaderGenerators = listOf(decora, prism).map { compiler ->
    val name = compiler.name.replaceFirstChar { it.uppercase() }
    val sourceDir = file("src/main/jsl-${compiler.name}")
    val output = layout.buildDirectory.dir("generated/sources/jsl-${compiler.name}/java")
    tasks.register<JavaExec>("generate${name}Shaders") {
        inputs.dir(sourceDir)
        outputs.dir(output)
        javaLauncher.set(javaToolchains.launcherFor(java.toolchain))
        classpath = compiler.runtimeClasspath
        args("-i", sourceDir, "-o", output.get().asFile, "-t")
        // The generators' timestamp checks cannot detect changed backend templates.
        doFirst {
            output.get().asFile.deleteRecursively()
        }
        if (compiler == decora) {
            mainClass.set("GenAllDecoraShaders")
            // Keep bundled JavaFX modules from shadowing this build's classes.
            jvmArgs("--limit-modules=java.se,jdk.jfr")
            classpath(graphicsClasses)
            args("-pkg", "com/sun/scenario/effect", "-all", "GenAllDecoraShaders")
        } else {
            mainClass.set("CompileJSL")
            args("-pkg", "com/sun/prism")
        }
    }
}

val shaders = sourceSets.create("shaders") {
    java.setSrcDirs(shaderGenerators)
    compileClasspath = graphicsClasses
}

tasks.jar {
    from(shaders.output)
}

configureCssMetadataTest()
tasks.test {
    systemProperty("javafx.toolkit", "test.com.sun.javafx.pgstub.StubToolkit")
}
