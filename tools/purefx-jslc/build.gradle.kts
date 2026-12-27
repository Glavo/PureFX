plugins {
    id("purefx.java-plain")
}

dependencies {
    implementation(libs.antlr4)
    compileOnly(libs.jetbrains.annotations)
}

val generateJslGrammar = tasks.register<JavaExec>("generateJslGrammar") {
    val grammar = file("src/main/antlr/com/sun/scenario/effect/compiler/JSL.g4")
    val output = layout.buildDirectory.dir("generated/sources/antlr/java/com/sun/scenario/effect/compiler")
    inputs.file(grammar)
    outputs.dir(output)

    javaLauncher.set(javaToolchains.launcherFor(java.toolchain))
    mainClass.set("org.antlr.v4.Tool")
    classpath = configurations.compileClasspath.get()
    workingDir(grammar.parentFile)
    args("-o", output.get().asFile, "-package", "com.sun.scenario.effect.compiler", "-visitor", grammar.name)
}

// SymbolTest still uses OUT_ALL. Restrict that alias and GenAllDecoraShaders' -all
// to the two Java backends, since upstream OUT_ALL_PEERS also emits native SSE code.
val prepareJslc = tasks.register<Sync>("prepareJslc") {
    from("src/main/java")
    into(layout.buildDirectory.dir("generated/sources/jslc/java"))
    filteringCharset = "UTF-8"
    filesMatching("**/JSLC.java") {
        filter { line: String ->
            line.replace("outTypes |= OUT_ALL_PEERS;", "outTypes |= OUT_ALL;")
                .replace("public static final int OUT_ALL_PEERS",
                    "public static final int OUT_ALL = OUT_JAVA | OUT_PRISM;\n    public static final int OUT_ALL_PEERS")
        }
    }
}

sourceSets.main {
    java.setSrcDirs(listOf(prepareJslc, generateJslGrammar))
}

// The upstream JSLC tests contain incomplete ANTLR 4 and JUnit Jupiter migrations.
val prepareJslcTests = tasks.register<Sync>("prepareJslcTests") {
    from("src/test/java")
    into(layout.buildDirectory.dir("generated/sources/jslcTest/java"))
    filteringCharset = "UTF-8"
    val imports = mapOf(
        "AssignmentExprTest" to listOf(
            "com.sun.scenario.effect.compiler.model.BinaryOpType",
            "com.sun.scenario.effect.compiler.model.Qualifier",
            "com.sun.scenario.effect.compiler.tree.Expr",
            "com.sun.scenario.effect.compiler.tree.FieldSelectExpr"
        ),
        "SelectionStatementTest" to listOf("com.sun.scenario.effect.compiler.tree.JSLVisitor"),
        "LexerBase" to listOf("static org.junit.jupiter.api.Assertions.assertFalse"),
        "ParserBase" to listOf("org.antlr.v4.runtime.CharStreams"),
        "FieldSelectTest" to listOf("org.opentest4j.AssertionFailedError")
    )
    for ((name, missing) in imports) {
        filesMatching("**/$name.java") {
            filter { line: String ->
                if (line.startsWith("package ")) line + missing.joinToString("") { "\nimport $it;" } else line
            }
        }
    }
    filesMatching(listOf("**/ParserBase.java", "**/LexerBase.java")) {
        filter { line: String ->
            if ("InputStream stream =" in line) null else line
                .replace(" throws IOException", "")
                .replace("CharStreams.fromStream(stream, StandardCharsets.UTF_8)", "CharStreams.fromString(text)")
        }
    }
    filesMatching("**/PrimaryExprTest.java") {
        filter { line: String -> line.replace("@Before", "@BeforeEach") }
    }
    filesMatching("**/FullySpecifiedTypeTest.java") {
        filter { line: String -> line.replace("fully_specified_type_return", "JSLVisitor.FullySpecifiedTypeExpr") }
    }
    filesMatching("**/FieldSelectTest.java") {
        filter { line: String -> line.replace("Assert.fail(", "org.junit.jupiter.api.Assertions.fail(") }
    }
}

sourceSets.test {
    java.setSrcDirs(listOf(prepareJslcTests))
}
