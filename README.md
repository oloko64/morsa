<div align="center">
  <img src="design/logo.svg" width="144" alt="Morsa icon: a walrus with a zipper on its forehead">
  <h1>Morsa</h1>
  <p>Compress and extract archives on Android, with full control over formats, methods and encryption.</p>
</div>

> [!NOTE]
> Morsa is in early development. There is no installable version yet, and the features below describe the goal. See the [implementation plan](PLAN.md) for details.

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
- [7-Zip](https://github.com/ip7z/7zip) for 7z, zip and RAR
- [libarchive](https://github.com/libarchive/libarchive), through [libarchive-android](https://github.com/zhanghai/libarchive-android), for the other formats

## Roadmap

- [ ] Project setup and archive engines
- [ ] Extract
- [ ] Compress
- [ ] Saved defaults and settings
- [ ] Archive viewer
- [ ] Split archives, Portuguese and English

## License

Morsa's own code is available under the [MIT License](LICENSE).

The third-party engines keep their own licenses. 7-Zip is licensed mainly under the GNU LGPL, and its RAR code carries the additional unRAR license restriction. libarchive-android is licensed under Apache-2.0.
