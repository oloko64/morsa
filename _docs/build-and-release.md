# Build and release

## Requirements

- JDK 21
- Android SDK with NDK `30.0.16248370`, and CMake 3.22.1 or later
- The 7-Zip submodule: `git submodule update --init`

Library versions are in [`gradle/libs.versions.toml`](../gradle/libs.versions.toml). The SDK and NDK versions are in the `build.gradle.kts` file of each module, so change both.

| Command | Result |
|---|---|
| `./gradlew assembleDebug` | Debug APK in `app/build/outputs/apk/debug` |
| `./gradlew assembleRelease` | Optimized APK, unsigned unless the signing variables are set |

The app only includes `arm64-v8a` and `x86_64`.

## CI

[`.github/workflows/ci.yml`](../.github/workflows/ci.yml) runs on every push to every branch, and on pull requests from forks:

| Job | Work |
|---|---|
| `build` | Unit tests, lint, debug and release builds, and the 16 KB alignment check |
| `device-tests` | All device tests on Android 10, Android 16, and Android 16 with 16 KB pages, then the desktop check |
| `release` | Only on `main`, after the other jobs pass |

A run takes about 20 minutes, including the release. Failed jobs upload their reports as artifacts. A new push cancels an older run of the same branch, except on `main`.

## Releases

> [!WARNING]
> Every push or merge to `main` that passes CI publishes a public release. This includes changes that only affect documentation.

- The version is `0.2.N`. The first release is `0.2.0`, and every later one is one higher than the highest `v0.2.N` tag.
- To start a new series such as `0.3`, change `VERSION_SERIES` in the workflow. The next release is then `0.3.0`.
- Android compares the `versionCode`, not this version. It is the number of the CI run, so it always increases.
- The job creates the tag `v0.2.N` and a GitHub release with the signed APK and its SHA-256 checksum.
- Local builds have the version `dev`.

## Signing

- The repository secrets `MORSA_KEYSTORE_BASE64` and `MORSA_KEYSTORE_PASSWORD` hold the key and its password.
- [`scripts/setup-signing.sh`](../scripts/setup-signing.sh) created them. It runs only once and refuses to replace an existing key file.
- Android only installs an update that has the same signature. If the key is lost, installed copies cannot be updated, so keep a backup of the key file and the password outside GitHub.
- A run only sees the secrets that existed when it was queued. After adding secrets, start a new run.
