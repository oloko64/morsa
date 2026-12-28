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
| `./gradlew bundleRelease` | App bundle for Google Play in `app/build/outputs/bundle/release`, with the same signing rule |

The app only includes `arm64-v8a` and `x86_64`.

## CI

[`.github/workflows/ci.yml`](../.github/workflows/ci.yml) runs on every push to every branch, and on pull requests from forks:

| Job | Work |
|---|---|
| `build` | Unit tests, lint, debug and release builds, the app bundle, and the 16 KB alignment check |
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

## Google Play

Google Play takes an app bundle (`.aab`) instead of an APK. The release job builds and signs it with the same version as the APK. It is not part of the public release. Download it from the page of the CI run, as the artifact `play-store-bundle`, or with:

```bash
gh run download <run id> --name play-store-bundle
```

GitHub deletes the artifact after 90 days.

### Uploading a version

Merging does not publish to Google Play. Upload a version with the workflow, or by hand in Play Console.

#### With the workflow

Run it in **Actions > Publish to Google Play > Run workflow**, or with:

```bash
gh workflow run play.yml -f track=internal
```

- `tag` is the release to upload. Leave it empty for the latest one.
- `internal` publishes to the internal testers. `production` creates a draft, which you review and send in Play Console.
- The release notes are the `changelogs/default.txt` files in `fastlane/metadata/android`, as they are at the tag. Update them before merging the version you want to publish.
- Google Play accepts each version once. To move a version from internal testing to production, promote it in Play Console.

The workflow needs a service account, set up once:

1. In Google Cloud, create a project and enable the **Google Play Android Developer API**.
2. Create a service account and a JSON key for it.
3. In Play Console, under **Users and permissions**, invite the address of the service account. Give it access to Morsa only, with the permissions to release to testing tracks and to production.
4. Save the key as a secret, then delete the file:

```bash
gh secret set PLAY_SERVICE_ACCOUNT_JSON < key.json
```

#### By hand in Play Console

This needs no service account.

1. Download the bundle of the version. Take the run id from the address of the CI run on `main` that released it:

   ```bash
   gh run download <run id> --name play-store-bundle
   ```

2. In [Play Console](https://play.google.com/console), open Morsa, then **Test and release > Testing > Internal testing** or **Test and release > Production**.
3. Select **Create new release** and upload the `.aab` file.
4. Write the release notes of each language inside its tags:

   ```
   <en-US>
   What is new.
   </en-US>
   <pt-BR>
   O que há de novo.
   </pt-BR>
   ```

5. Select **Next** and check the warnings. On internal testing, select **Save and publish**: the testers get the release, and you are done.
6. On production, select **Save**, then open **Publishing overview** and send the changes for review.

To move a version from internal testing to production, do not upload it again. Open the release in **Internal testing**, select **Promote release > Production** and continue from step 4.

With managed publishing off, a production release goes live as soon as Google approves it.

### Other notes

- Give Google the existing signing key when you create the app in Play Console. With a key made by Google, the copies from GitHub and from Google Play could not update each other.
- Google Play only accepts a `versionCode` that it has not seen before. Every CI run has a new one, but a repeated run keeps its number.
- The bundle always contains both languages, because the language of the app can differ from the languages of the phone.
- The store texts and images are in [`fastlane/metadata/android`](../fastlane/metadata/android), one folder for each language. They are copied to Play Console by hand, except the release notes. The limits are 30 characters for the title, 80 for the short description and 4,000 for the full description.
- The icon comes from `design/icon.svg`, and the feature graphic from `design/feature-graphic.svg`.
- The [privacy policy](../PRIVACY.md) must stay at the same address, because the app and Google Play link to it. Update it when the app stores something new or gets another permission.

## Signing

- The repository secrets `MORSA_KEYSTORE_BASE64` and `MORSA_KEYSTORE_PASSWORD` hold the key and its password.
- [`scripts/setup-signing.sh`](../scripts/setup-signing.sh) created them. It runs only once and refuses to replace an existing key file.
- Android only installs an update that has the same signature. If the key is lost, installed copies cannot be updated, so keep a backup of the key file and the password outside GitHub.
- A run only sees the secrets that existed when it was queued. After adding secrets, start a new run.
