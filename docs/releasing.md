# Building a release

PureFX versions follow `<upstream>-pure.<revision>`. The initial release
candidate is `27.0.1.1-pure.1`. Development builds append `-SNAPSHOT`.
Change the upstream version and revision in `gradle.properties` when
preparing another release.

Use the Gradle wrapper and JDK 25. On Windows replace `bash gradlew`
with `.\gradlew`.

```sh
bash gradlew check --configuration-cache
bash gradlew :purefx-arch-checks:headlessSmoke :purefx-arch-checks:classpathSmoke
bash gradlew publishToMavenLocal assembleSDK assembleJMODs
bash gradlew -p internal/migration-tests check
mvn -B -f internal/migration-tests/pom.xml verify
```

The SDK contains `lib/` and `legal/`. The JMOD ZIP has eight entries.
To link a custom runtime, unpack it to `purefx-jmods/` and use the target
JDK's JMODs alongside the PureFX modules.

```sh
jlink --module-path "$TARGET_JDK/jmods:purefx-jmods" --add-modules javafx.controls,javafx.fxml --output runtime
```

The [cross-link job](../.github/workflows/cross-jlink.yml) downloads
checksum-verified Temurin JMODs and inspects Linux x64, Windows x64 and
macOS ARM64 images built on Linux.

## Central and GitHub

The [release workflow](../.github/workflows/release.yml) runs manually
from `main`. It checks the requested version against the project, runs
the verification workflow, signs the Maven artifacts, verifies the
archives and uploads a user-managed deployment to the Central Publisher
Portal. It creates a GitHub draft with the two archives and SHA-256 sums.
Review the validation result, publish the deployment in the portal, then
publish the corresponding draft.

Configure the `release` environment with `PUREFX_SIGNING_KEY` (ASCII-armored
private signing key), `PUREFX_SIGNING_PASSWORD` and `CENTRAL_TOKEN` (the
Base64-encoded portal token username and password joined with a colon).
Keep the signing key out of project files and configuration caches.

To build the signed ZIP locally without uploading, set the two signing
variables and use a fresh checkout.

```sh
bash gradlew --no-configuration-cache --no-daemon -Ppurefx.release=true -Ppurefx.sign=true centralBundle assembleSDK assembleJMODs
python3 .github/scripts/verify-release.py 27.0.1.1-pure.1
```

The bundle is under `build/distributions/`. Check the PGP signatures with
the intended release key before distributing any locally staged build.
