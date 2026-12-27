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
    compileOnly(libs.jetbrains.annotations)
    add("testModules", libs.jetbrains.annotations)
    for (compiler in listOf(decora, prism)) {
        add(compiler.implementationConfigurationName, project(":purefx-jslc"))
        add(compiler.implementationConfigurationName, libs.antlr4)
    }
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
            args("-pkg", "com/sun/scenario/effect")
        } else {
            mainClass.set("CompileJSL")
            args("-pkg", "com/sun/prism")
        }
    }
}

// Decora renderers and generated peer factories refer to each other.
sourceSets.main {
    shaderGenerators.forEach { java.srcDir(it) }
}

configureCssMetadataTest()
tasks.test {
    jvmArgs("--enable-native-access=javafx.graphics,ALL-UNNAMED")
    systemProperty("javafx.toolkit", "test.com.sun.javafx.pgstub.StubToolkit")
}

tasks.jar {
    from("src/main/legal") { into("META-INF/legal") }
}
