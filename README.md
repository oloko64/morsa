<div align="center">
  <img src="design/logo.svg" width="144" alt="Morsa icon: a walrus with a zipper on its forehead">
  <h1>Morsa</h1>
  <p>Compress and extract archives on Android, with full control over formats, methods and encryption.</p>
</div>

> [!NOTE]
> Morsa is in early development. The archive engines work, but there are no compress or extract screens yet. The features below describe the goal. See the [implementation plan](PLAN.md) for details.

*Morsa* is Portuguese for both "walrus" and "vise", the tool that squeezes things.

## Planned features

- **Many formats:** create 7z, zip, tar and compressed tar archives, and extract those plus RAR, ISO, CAB and more.
- **Detailed options:** choose the method, level, dictionary size, solid blocks and threads, depending on the format.
- **Strong encryption:** AES-256 for 7z and zip, with optional header encryption in 7z to hide file names.
- **Saved defaults:** each format remembers its own settings. Passwords are never saved.
- **Archive viewer:** look inside an archive and extract only what you need.
- **Works with your file app:** pick files with the Android picker or another installed file app, or share them to Morsa.
- **Minimal permissions:** no "All files access" permission.

## Formats

| Format | Create | Extract | Encryption |
|---|:---:|:---:|---|
| 7z | ✓ | ✓ | AES-256, optional encrypted headers |
| zip | ✓ | ✓ | AES-256, AES-192, AES-128, ZipCrypto |
| tar, tar.gz, tar.xz, tar.zst, tar.bz2, tar.lz4 | ✓ | ✓ | None |
| .gz, .xz, .zst (single file) | ✓ | ✓ | None |
| rar, rar5 | | ✓ | Extract only |
| iso, cab, lha, cpio, xar, ar/deb, rpm | | ✓ | None |

Creating RAR archives is not possible because the format is proprietary.

## Technology

- Kotlin, Jetpack Compose and Material 3
- Android 10 (API 29) or later
- [7-Zip](https://github.com/ip7z/7zip) for 7z, zip, RAR and XAR
- [libarchive](https://github.com/libarchive/libarchive), through [libarchive-android](https://github.com/zhanghai/libarchive-android), for the other formats

## Roadmap

- [x] Project setup and archive engines
- [x] Extract
- [ ] Compress
- [ ] Saved defaults and settings
- [ ] Archive viewer
- [ ] Split archives, Portuguese and English

## Building

You need JDK 21 and the Android SDK with NDK `30.0.16248370`. Clone with the 7-Zip submodule:

```bash
git clone --recurse-submodules https://github.com/oloko64/morsa.git
```

Build the debug app:

```bash
./gradlew :app:assembleDebug
```

Run the engine and screen tests on a connected, unlocked device or emulator:

```bash
./gradlew connectedDebugAndroidTest
```

Check the archives created by those tests with desktop tools (7-Zip, unzip, GNU tar, bsdtar, gzip, bzip2, xz, zstd and lz4):

```bash
scripts/verify-interop.sh "$(dirname "$(find engine/build/outputs/connected_android_test_additional_output -name SHA256SUMS | head -1)")"
```

### Releases

GitHub Actions runs all of these checks on every branch. Every merge to `main` that passes them publishes a new version with a signed APK on the [releases page](https://github.com/oloko64/morsa/releases). The signing key is created once with `scripts/setup-signing.sh`.

## License

Morsa's own code is available under the [MIT License](LICENSE).

The third-party engines keep their own licenses. 7-Zip is licensed mainly under the GNU LGPL, and its RAR code carries the additional unRAR license restriction. libarchive-android is licensed under Apache-2.0. Some test archives in `engine/src/androidTest/assets` come from the [libarchive](https://github.com/libarchive/libarchive) test suite, which uses the BSD license.
