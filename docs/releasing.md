# Building and Releasing

PureFX versions use `<upstream>-pure.<revision>` (for example `27.0.1.1-pure.1`, with `-SNAPSHOT` for development builds). Update `purefx.upstream.version` and `purefx.revision` in `gradle.properties` when preparing a release.

## Local Build and Verification

Use JDK 25 without bundled JavaFX and the Gradle wrapper (on Windows, replace `./gradlew` with `.\gradlew`):

```sh
./gradlew check --configuration-cache
./gradlew :purefx-arch-checks:headlessSmoke :purefx-arch-checks:classpathSmoke
./gradlew publishToMavenLocal assembleSDK assembleJMODs
./gradlew -p internal/migration-tests check
mvn -B -f internal/migration-tests/pom.xml verify
```

### Optional Verification Suites

Desktop, GPU, browser, and module smoke tasks are opt-in:

```sh
./gradlew :purefx-system-tests:test -Ppurefx.system.test=true -Ppurefx.gpu.backend=d3d11
./gradlew :purefx-system-tests:robotTest -Ppurefx.robot.test=true
./gradlew :purefx-smoke:gpuSmoke :purefx-smoke:desktopSmoke -Ppurefx.gpu.backend=d3d11
./gradlew :purefx-smoke:webPlatformSmoke
./gradlew :javafx-web:webSmoke -Ppurefx.web.backend=webview2-osr
./gradlew :javafx-media:mediaSmoke -Ppurefx.media.backend=synthetic -Ppurefx.media.audio=null -Ppurefx.media.headless=true
```

## SDK and JMOD Archives

- `purefx-sdk-<version>.zip` contains `lib/` (11 modular JARs) and `legal/`.
- `purefx-jmods-<version>.zip` contains all 11 platform-independent `.jmod` files.

To link a custom runtime for any target OS, unpack `purefx-jmods-<version>.zip` and combine it with that target's JDK JMODs:

```sh
jlink --module-path "$TARGET_JDK/jmods:purefx-jmods" --add-modules javafx.controls,javafx.fxml --output runtime
```

The [cross-link workflow](../.github/workflows/cross-jlink.yml) verifies Linux x64, Windows x64, and macOS ARM64 `jlink` images built on Linux.

## Maven Central and GitHub Releases

Configure these secrets in the `release` GitHub environment.

- `CENTRAL_USERNAME` and `CENTRAL_PASSWORD` hold the username and password from a [Central Portal user token](https://central.sonatype.com/usertoken). Paste both values directly. The workflow handles Base64 encoding.
- `PUREFX_SIGNING_KEY` and `PUREFX_SIGNING_PASSWORD` hold the ASCII-armored PGP private key and its passphrase.

Allow deployments from `v*` tags. Restrict tag creation and updates to release maintainers and configure required reviewers if approval is needed.

Push a tag matching `v<upstream>-pure.<revision>` on a commit already merged into `main`. The version must match the tagged `gradle.properties`.

```sh
git tag -a v27.0.1.1-pure.1 -m "PureFX 27.0.1.1-pure.1"
git push origin v27.0.1.1-pure.1
```

The [release workflow](../.github/workflows/release.yml) runs independently of [CI](../.github/workflows/verify.yml). It validates the tag, signs the Central bundle, and checks the archives. It stages the SDK, JMODs, and SHA-256 checksums in a GitHub draft, publishes automatically to Maven Central, then makes the draft public once Central reports `PUBLISHED`.

### Recovering a release

- Before any upload, retry with `gh workflow run release.yml --ref v27.0.1.1-pure.1`. Remove any incomplete draft first, keeping the tag.
- If the upload started, check the Publisher Portal before retrying. Resume polling and publish the existing draft with `gh workflow run release.yml --ref v27.0.1.1-pure.1 -f deployment_id=DEPLOYMENT_ID` using the deployment ID from the run summary or Portal. This skips rebuilding and uploading.
- If Central reports `FAILED`, inspect the validation errors. Use a new revision and tag for source changes.

To build and verify a signed bundle locally without uploading:

```sh
./gradlew --no-configuration-cache --no-daemon -Ppurefx.release=true -Ppurefx.sign=true centralBundle assembleSDK assembleJMODs
python3 .github/scripts/verify-release.py 27.0.1.1-pure.1
```

Archives are written under `build/distributions/`.
