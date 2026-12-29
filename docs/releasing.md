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

The manual [release workflow](../.github/workflows/release.yml) runs on `main`: it validates the version against `gradle.properties`, runs [verify.yml](../.github/workflows/verify.yml), builds and signs the Central bundle and SDK/JMOD archives, validates them with `.github/scripts/verify-release.py`, uploads a user-managed deployment to the Central Publisher Portal, and creates a draft GitHub Release with SHA-256 checksums. Review and publish the portal deployment, then publish the draft release.

Configure the `release` GitHub environment with `PUREFX_SIGNING_KEY` (ASCII-armored PGP private key), `PUREFX_SIGNING_PASSWORD`, and `CENTRAL_TOKEN` (Base64-encoded `username:password`).

To build and verify a signed bundle locally without uploading:

```sh
./gradlew --no-configuration-cache --no-daemon -Ppurefx.release=true -Ppurefx.sign=true centralBundle assembleSDK assembleJMODs
python3 .github/scripts/verify-release.py 27.0.1.1-pure.1
```

Archives are written under `build/distributions/`.
