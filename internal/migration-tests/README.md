# Migrating a modular FormsFX application

FormsFX 11.6.0 depends on OpenJFX controls and FXML. Gradle substitutes the
transitive modules. Maven excludes OpenJFX from FormsFX and adds the PureFX
modules managed by the BOM. Both builds run the same headless JPMS application.
It checks the module path for duplicate JavaFX modules, confirms the PureFX
graphics implementation and inspects a text field rendered by FormsFX.

Run from the repository root with JDK 25 and Maven 3.9:

```sh
./gradlew publishToMavenLocal
./gradlew -p internal/migration-tests check
mvn -f internal/migration-tests/pom.xml verify
```

To isolate the repository, pass `-Dmaven.repo.local=/absolute/path` to all
three commands. To test a different published version, use
`-PpurefxVersion=...` on the Gradle check and `-DpurefxVersion=...` on Maven.
